"""Put each syllable's single characters in order of how common they are (app/data/rime_ice_8105_weights.tsv.gz).

他 2026-12-08：「每个字的默认权重和顺序是按常用频率排列的吗？如果没有调整顺序」。The chat blend
(chat_base_weights.py --dict 8105) counts a character only where chat segments it as a word of its own, so
characters that are mostly part of words sank under ones chat writes alone: guo 果 over 国, yu 雨 over 于,
zuo 坐 over 作, he 喝 over 合/何, shi 湿 over 使/世, chuo 龊 first.

Three witnesses, none of them the shipped table:
  W  wordfreq 3.1.1 'zh' large list (Robyn Speer; Wikipedia, subtitles incl. SUBTLEX-CH/OpenSubtitles, news,
     books, web, social media). Every word's count goes to its characters; the reading of each character comes
     from pypinyin 0.55.0 in the word's context (one reading in the table: that one; pypinyin's reading when the
     table has it; otherwise split by the table's weights). Code Apache-2.0, data CC-BY-SA-4.0: used only here to
     decide an order, nothing of it is shipped.
  R  rime-ice 8105.dict.yaml as pinned in tasks-chinese.gradle.kts (BLCU 25亿字语料汉字字频表, split per reading).
  C  the same LCCC chat word counts the blend reads (chat_word_counts.py output, --chat), but every word's count goes
     to its characters the way W does, so 国 counts in 中国 too.

A pair is out of order when A is among the first TOP characters of a syllable, B is below it, W(B) >= RATIO x W(A),
W(B) >= 1 per million, R(B) > R(A) and C(B) > C(A) (C has no say for a character it never saw, such as 戳). B then
moves up to just above A, but never past a character between them that W does not rank below B; its weight becomes
STEP x A (or the geometric mean of its two new neighbours). Nothing is lowered and nothing moves unless all three
agree: 吧 stays over 把 (W ratio 1.6), 洗 over 西 and 果 over 国 (chat writes 如果 more than 中国). Cross-syllable
order on merged keys (14 键 BU 你/不) is left to the engine.

Why chat must agree: the same weights build sentences. With only W and R, 案 岸 went over 俺 and 客 科 over 课, and
in the 6457-sentence chat set 俺俩快到了 became 安利啊快到了 and 明天有很多课 明天有很多可 (26 键 3 fixed / 10 broken,
14 键 1 / 9; with C: 26 键 2 / 4, 14 键 1 / 0).
Sentence-final particles (app/data/sentence_final_particles.txt: 吧 呗 呢 喽 …) also keep their place and nothing
passes them, so 背 does not go over 呗 (先吃饭呗 had turned into 先吃翻倍).

Usage (needs `pip install wordfreq==3.1.1 pypinyin==0.55.0`):
  python char_order.py RIME_ICE_DIR app/data/rime_ice_8105_weights.tsv.gz OUT.tsv.gz CHANGES.tsv --chat COUNTS.tsv
RIME_ICE_DIR is the pinned rime-ice checkout (the zip in .gradle/chinese-data, unpacked).
"""
import argparse
import collections
import gzip
import math
import os
import re

RATIO, MINW, TOP, STEP = 2.0, 1.0, 8, 1.05
HAN = re.compile(r"^[一-鿿㐀-䶿]+$")


def load_table(path):
    table = collections.defaultdict(dict)
    body = False
    for line in open(path, encoding="utf-8"):
        if line.strip() == "...":
            body = True
            continue
        if not body or line.startswith("#"):
            continue
        fields = line.rstrip("\n").split("\t")
        if len(fields) >= 3 and re.fullmatch(r"[a-z]+", fields[1]) and fields[2].isdigit():
            table[fields[0]][fields[1]] = int(fields[2])
    return table


def witness(items, table):
    """Per million (character, reading) counts from (word, count) pairs; see the module docstring."""
    from pypinyin import Style, lazy_pinyin
    out = collections.defaultdict(float)
    for word, count in items:
        if not HAN.match(word):
            continue
        spelled = lazy_pinyin(word, style=Style.NORMAL, v_to_u=False, errors="ignore")
        spelled = [p.replace("ü", "v") for p in spelled] if len(spelled) == len(word) else [None] * len(word)
        for char, reading in zip(word, spelled):
            readings = table.get(char)
            if not readings:
                continue
            if len(readings) == 1:
                out[char, next(iter(readings))] += count
            elif reading in readings:
                out[char, reading] += count
            else:
                total = sum(readings.values()) or 1
                for r, w in readings.items():
                    out[char, r] += count * w / total
    scale = sum(out.values()) / 1e6
    return {key: value / scale for key, value in out.items()}


def reorder(weights, w, r, t, fixed=frozenset()):
    """weights: syllable -> {char: weight}, changed in place. w, r, t: (char, syllable) -> witness value.
    fixed: characters that stay where they are and that nothing passes."""
    def wrong(s, a, b):
        if a in fixed:
            return False
        wa, wb = w.get((a, s), 0), w.get((b, s), 0)
        return (wb >= RATIO * max(wa, 0.05) and wb >= MINW and r.get((b, s), 0) > r.get((a, s), 0)
                and ((b, s) not in t or t[b, s] > t.get((a, s), 0)))

    for s, chars in weights.items():
        for _ in range(500):
            order = sorted(chars, key=lambda c: -chars[c])
            moved = False
            for j, b in enumerate(order):
                above = [i for i, a in enumerate(order[:min(j, TOP)]) if wrong(s, a, b)]
                if not above:
                    continue
                i = above[0]
                for k in range(j - 1, i - 1, -1):
                    c = order[k]
                    if c in fixed or (not wrong(s, c, b) and w.get((c, s), 0) >= w.get((b, s), 0)):
                        i = k + 1
                        break
                if i >= j:
                    continue
                target = math.ceil(chars[order[i]] * STEP)
                if i > 0 and target >= chars[order[i - 1]]:
                    target = int(math.sqrt(chars[order[i]] * chars[order[i - 1]]))
                    if target <= chars[order[i]]:
                        continue
                chars[b] = target
                moved = True
                break
            if not moved:
                break


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("rime_ice")
    parser.add_argument("weights")
    parser.add_argument("output")
    parser.add_argument("changes")
    parser.add_argument("--chat", required=True, help="word<TAB>count chat counts (chat_word_counts.py output, .gz ok)")
    parser.add_argument("--particles", default=os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "data", "sentence_final_particles.txt"))
    args = parser.parse_args()
    from wordfreq import get_frequency_dict
    upstream = load_table(f"{args.rime_ice}/cn_dicts/8105.dict.yaml")
    rows = [line.rstrip("\n").split("\t") for line in gzip.open(args.weights, "rt", encoding="utf-8")]
    weights = collections.defaultdict(dict)
    for char, code, weight in rows:
        weights[code][char] = int(weight)
    before = {(c, s): w for s, chars in weights.items() for c, w in chars.items()}
    w = witness(get_frequency_dict("zh", wordlist="large").items(), upstream)
    r = {(c, s): weight for c, readings in upstream.items() for s, weight in readings.items()}
    fixed = frozenset(line.strip() for line in open(args.particles, encoding="utf-8")
                      if line.strip() and not line.startswith("#"))
    opener = gzip.open if args.chat.endswith(".gz") else open
    with opener(args.chat, "rt", encoding="utf-8") as counts:
        chat = [(word, int(count)) for word, count in (line.rstrip("\n").split("\t") for line in counts)]
    t = witness(chat, upstream)
    reorder(weights, w, r, t, fixed)
    with gzip.open(args.output, "wt", encoding="utf-8", newline="\n", compresslevel=9) as out:
        for char, code, _ in rows:
            out.write(f"{char}\t{code}\t{weights[code][char]}\n")
    changed = sorted({s for (c, s), weight in before.items() if weights[s][c] != weight})
    with open(args.changes, "w", encoding="utf-8", newline="\n") as out:
        out.write("# syllable\tfirst 8 before\tfirst 8 after\n")
        for s in changed:
            old = sorted(weights[s], key=lambda c: -before[c, s])[:8]
            new = sorted(weights[s], key=lambda c: -weights[s][c])[:8]
            out.write(f"{s}\t{''.join(old)}\t{''.join(new)}\n")
    print(f"{sum(1 for k, v in before.items() if weights[k[1]][k[0]] != v)} weights raised in {len(changed)} syllables")


if __name__ == "__main__":
    main()
