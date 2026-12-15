"""学习门禁：带真实学习记录回放，首选不能比新装差。

2026-12-14 P0「学了以后越打越差」：以前所有评测都用空的学习记录，学习把整句带偏（26 键 650 句首选 544 → 507）
一直没人看见。这个门禁把「带学习 ≥ 新装」变成发版前必须有的回执。

两步，分开跑：

1. score（Linux 本地引擎，见 tools/ime_lab/host_replay/README.md）：同一份语料、同一个引擎，每种布局各回放两遍
   （空学习记录、真实学习记录），把两份 ChatReplay 输出交给本脚本打分，写回执 scripts/learning_gate_receipt.json：

     python scripts/learning_gate.py score --corpus corpus.json --user-dict-sha <学习记录的 sha256> \
         --layout 26键=fresh26.jsonl,learned26.jsonl --layout 14键=fresh14.jsonl,learned14.jsonl \
         --layout 九键=fresh9.jsonl,learned9.jsonl

   学习记录是私人数据：只在回放时读，回执里只记它的 sha256 和汇总数字，丢掉的句子只记公开语料里的原句。

2. check（任何系统，p0_gate.py 的 learning 一步调它）：回执必须存在、通过、三种布局都在，而且回执记下的引擎指纹
   和现在的源码一致。排序相关的源码或方案配置一改，指纹就变，必须重新回放。

通过条件（每种布局）：带学习的首选句数 ≥ 新装 − ALLOWED_LOST，前 4 名加权分 ≥ 新装 − ALLOWED_SCORE。
留这点余量是因为单字同音会跟着本人的习惯走（公开语料的「约」，学习记录里「月」选得多），那不是学坏。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path

RECEIPT = "scripts/learning_gate_receipt.json"
GATE_VERSION = 1
REQUIRED_LAYOUTS = ("26键", "14键", "九键")
ALLOWED_LOST = 3        # 句
ALLOWED_SCORE = 0.5     # 前 4 名加权分（百分制）
RANK_WEIGHT = {1: 1.0, 2: 0.5, 3: 0.25, 4: 0.125}

# 决定「学过的词怎么排」的源码和配置：改了任何一个，旧回执作废。
FINGERPRINT_GLOBS = (
    "app/src/main/jni/cmake/RimeDictionary.patch",
    "app/src/main/jni/cyime_rime/*.cc",
    "app/src/main/jni/cyime_rime/*.h",
    "app/src/main/jni/librime-t9/src/learned_*.h",
    "app/src/main/jni/librime_jni/candidate_policy.cc",
    "app/build-logic/tasks-chinese.gradle.kts",
    "app/src/main/assets/rime_chinese/*.schema.yaml",
)


class GateError(Exception):
    pass


def fingerprint(root: Path) -> str:
    digest = hashlib.sha256()
    files = sorted({p for pattern in FINGERPRINT_GLOBS for p in root.glob(pattern) if p.is_file()})
    if not files:
        raise GateError("找不到引擎源码，指纹算不出来")
    for path in files:
        digest.update(path.relative_to(root).as_posix().encode("utf-8") + b"\0")
        digest.update(path.read_bytes().replace(b"\r\n", b"\n") + b"\0")  # Windows 检出的换行不算改动
    return digest.hexdigest()


def load_ranks(path: Path) -> dict[str, int]:
    """每句停稳后的目标名次（ChatReplay 的 clause_settled 行）；不在候选里记 99。"""
    ranks = {}
    with path.open(encoding="utf-8") as stream:
        for line in stream:
            row = json.loads(line)
            if row.get("stage") != "clause_settled":
                continue
            rank = row.get("target_prefix_rank")
            ranks[row["id"]] = rank if isinstance(rank, int) and rank > 0 else 99
    return ranks


def score_layout(cases: dict[str, dict], fresh: dict[str, int], learned: dict[str, int]) -> dict:
    missing = [i for i in cases if i not in fresh or i not in learned]
    if missing:
        raise GateError(f"{len(missing)} 句没回放完（如 {missing[0]}），不能打分")

    def summary(ranks):
        return {"first": sum(ranks[i] == 1 for i in cases),
                "score4": round(100.0 * sum(RANK_WEIGHT.get(ranks[i], 0.0) for i in cases) / len(cases), 2)}

    lost = [cases[i]["text"] for i in cases if fresh[i] == 1 and learned[i] != 1]
    won = [cases[i]["text"] for i in cases if fresh[i] != 1 and learned[i] == 1]
    f, l = summary(fresh), summary(learned)
    passed = l["first"] >= f["first"] - ALLOWED_LOST and l["score4"] >= f["score4"] - ALLOWED_SCORE
    return {"sentences": len(cases), "fresh": f, "learned": l, "lost": lost, "won": won, "passed": passed}


def score(root: Path, corpus: Path, layouts: dict[str, tuple[Path, Path]], user_dict_sha: str, out: Path) -> dict:
    cases = {c["id"]: c for c in json.loads(corpus.read_text(encoding="utf-8"))["cases"]}
    if len(cases) < 200:
        raise GateError(f"语料只有 {len(cases)} 句，至少 200 句才算数")
    if not user_dict_sha or len(user_dict_sha) != 64:
        raise GateError("要给学习记录的 sha256（--user-dict-sha），回执靠它说明用的是哪份真实记录")
    results = {name: score_layout(cases, load_ranks(fresh), load_ranks(learned))
               for name, (fresh, learned) in layouts.items()}
    absent = [name for name in REQUIRED_LAYOUTS if name not in results]
    receipt = {"gateVersion": GATE_VERSION, "fingerprint": fingerprint(root),
               "corpusSha256": hashlib.sha256(corpus.read_bytes()).hexdigest(), "userDictSha256": user_dict_sha,
               "allowedLost": ALLOWED_LOST, "allowedScore": ALLOWED_SCORE, "layouts": results,
               "passed": not absent and all(r["passed"] for r in results.values())}
    out.write_text(json.dumps(receipt, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if absent:
        raise GateError("缺布局：" + "、".join(absent))
    return receipt


def check(root: Path) -> dict:
    path = root / RECEIPT
    if not path.is_file():
        raise GateError(f"没有学习回放回执（{RECEIPT}）：带真实学习记录回放后用 learning_gate.py score 生成")
    receipt = json.loads(path.read_text(encoding="utf-8"))
    if receipt.get("gateVersion") != GATE_VERSION:
        raise GateError("学习回放回执是旧版门禁出的，重新回放")
    if receipt.get("fingerprint") != fingerprint(root):
        raise GateError("排序相关的源码或方案配置在上次学习回放之后改过：带真实学习记录重新回放，更新回执")
    layouts = receipt.get("layouts", {})
    absent = [name for name in REQUIRED_LAYOUTS if name not in layouts]
    if absent:
        raise GateError("学习回放回执缺布局：" + "、".join(absent))
    for name, r in layouts.items():
        if r["learned"]["first"] < r["fresh"]["first"] - ALLOWED_LOST:
            raise GateError(f"{name} 带学习首选 {r['learned']['first']} 句，新装 {r['fresh']['first']} 句：学习把打字带差了")
        if r["learned"]["score4"] < r["fresh"]["score4"] - ALLOWED_SCORE:
            raise GateError(f"{name} 带学习前 4 名加权分 {r['learned']['score4']}，新装 {r['fresh']['score4']}")
    if receipt.get("passed") is not True:
        raise GateError("学习回放回执没过")
    return receipt


def describe(receipt: dict) -> str:
    return "；".join(f"{name} 新装 {r['fresh']['first']} 带学习 {r['learned']['first']}/{r['sentences']}"
                    for name, r in receipt["layouts"].items())


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parent.parent)
    sub = parser.add_subparsers(dest="command", required=True)
    s = sub.add_parser("score")
    s.add_argument("--corpus", type=Path, required=True)
    s.add_argument("--layout", action="append", default=[], metavar="名字=新装.jsonl,带学习.jsonl")
    s.add_argument("--user-dict-sha", required=True)
    s.add_argument("--out", type=Path)
    sub.add_parser("check")
    sub.add_parser("fingerprint")
    args = parser.parse_args(argv)
    try:
        if args.command == "fingerprint":
            print(fingerprint(args.root))
            return 0
        if args.command == "score":
            layouts = {}
            for item in args.layout:
                name, _, files = item.partition("=")
                fresh, _, learned = files.partition(",")
                if not name or not fresh or not learned:
                    raise GateError(f"--layout 写法不对：{item}")
                layouts[name] = (Path(fresh), Path(learned))
            receipt = score(args.root, args.corpus, layouts, args.user_dict_sha, args.out or args.root / RECEIPT)
        else:
            receipt = check(args.root)
    except GateError as exc:
        print(f"[学习门禁] 没过：{exc}", file=sys.stderr)
        return 1
    print(f"[学习门禁] {'通过' if receipt['passed'] else '没过'}：{describe(receipt)}")
    return 0 if receipt["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
