"""直接上屏的语言打完一个词时候选里给的表情：app/src/main/assets/emoji/emoji_candidates_<语言>.tsv。

    uv run python tools/emoji/build_emoji_candidates.py [--cldr <放 annotations-<语言>.xml 的目录>]

12-14：中文候选里有表情（雾凇表，最多一个、最早第三），英文、西德法意俄越马来韩没有，「中文有的英文没有」。
数据和表情面板搜索同一份：Unicode CLDR release-49 common/annotations/<语言>.xml（Unicode License v3）。
每个词最多给一个表情（同中文候选的规矩）：
- 有表情的读名（type="tts"）正好是这个词：取它（dog → 🐕）；几个都是时取 emoji-test 顺序里最前的。
- 只认读名，不认关键词：关键词表里 that、at、do、work 都挂着表情（🫹 🫵 📋 💦），打这些常用词出表情只会乱，
  宁可少出也不乱出（12-14 看过英文常用前 3000 词的结果后定）。
每行「词<TAB>表情」，词是小写。
"""
import argparse
import pathlib
import re
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT_DIR = ROOT / "app/src/main/assets/emoji"
EMOJI_TEST = ROOT / "tools/emoji/emoji-test-18.0.txt"
RELEASE = "release-49"
SOURCE = f"https://raw.githubusercontent.com/unicode-org/cldr/{RELEASE}/common/annotations/"
LANGUAGES = ["en", "es", "de", "fr", "it", "ru", "vi", "ms", "ko"]
ANNOTATION = re.compile(r'<annotation cp="([^"]+)"( type="tts")?(?: draft="[^"]*")?>([^<]*)</annotation>')


def unescape(text: str) -> str:
    return text.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", '"').replace("&apos;", "'")


def normalize(emoji: str) -> str:
    return emoji.replace("️", "").replace("︎", "")


def order() -> dict:
    rank = {}
    for line in EMOJI_TEST.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        codes = line.split("\t")[0].split()
        emoji = normalize("".join(chr(int(c, 16)) for c in codes))
        rank.setdefault(emoji, len(rank))
    return rank


def build(xml: str, rank: dict) -> dict:
    tts, keywords = {}, {}
    ok = lambda w: w and " " not in w and all(ch.isalpha() or ch in "'’-" for ch in w)
    for cp, is_tts, text in ANNOTATION.findall(xml):
        emoji = normalize(unescape(cp))
        if emoji not in rank:
            continue
        if is_tts:
            name = unescape(text).strip().lower()
            if ok(name):
                tts.setdefault(name, []).append(emoji)
        else:
            for word in (w.strip().lower() for w in unescape(text).split("|")):
                if ok(word):
                    keywords.setdefault(word, set()).add(emoji)
    out = {}
    for word in sorted(set(tts) | set(keywords)):
        if len(word) < 2:
            continue
        if word in tts:
            out[word] = min(tts[word], key=rank.get)
    return out


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--cldr", type=pathlib.Path)
    args = parser.parse_args()
    rank = order()
    for language in LANGUAGES:
        if args.cldr:
            xml = (args.cldr / f"annotations-{language}.xml").read_text(encoding="utf-8")
        else:
            with urllib.request.urlopen(SOURCE + f"{language}.xml", timeout=60) as response:
                xml = response.read().decode("utf-8")
        table = build(xml, rank)
        path = OUT_DIR / f"emoji_candidates_{language}.tsv"
        path.write_text("".join(f"{w}\t{e}\n" for w, e in table.items()), encoding="utf-8")
        print(language, len(table), path.stat().st_size)


if __name__ == "__main__":
    main()
