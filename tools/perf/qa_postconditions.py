"""Verify feature postconditions from QA replay folders, independent of HTTP success."""

import csv
import json
import re
import sys
from collections import defaultdict
from pathlib import Path

readings = defaultdict(list)
for folder in sys.argv[1:]:
    for line in (
        (Path(folder) / "responses.jsonl").read_text(encoding="utf8").splitlines()
    ):
        case, cmd, code, elapsed, response = json.loads(line)
        if code == 200 and "已排队" not in response:
            readings[case, cmd].append(response.partition("\n")[2].strip())
writer = csv.writer(sys.stdout, lineterminator="\n")
writer.writerow(["case", "command", "expected_in_order", "result", "matched_readbacks"])
failures = []


def check(case, cmd, *patterns):
    it = iter(readings[case, cmd])
    hits = []
    for p in patterns:
        hit = next((x for x in it if re.search(p, x)), None)
        if hit is None:
            break
        hits.append(hit.replace("\n", " ")[:175])
    passed = len(hits) == len(patterns)
    if not passed:
        failures.append(case)
    writer.writerow(
        [
            case,
            cmd,
            " -> ".join(patterns),
            "PASS" if passed else "REVIEW",
            " / ".join(hits),
        ]
    )


check("A1", "room status", "READY.*演示=否")
check("A2", "room status", "READY")
check("A3", "porthole save", "跳过")
check("B2", "porthole stack 8", "上限 6")
check("B3", "porthole undo", "撤销 1 步")
check("C2", "textscale large", "1.15")
check("C3", "preset fine", "4K")
check("D6", "cockpit screen status", "页=驾驶")
check("E1", "hud pointer gaze", "gaze.*4/4")
# Validate the player-facing cabin inventory, independent of the deployed state.
check("E1", "hud pointer gaze", r"语境=舱内 \| 平板电脑=[^|\]]+ \| 星图=[^|\]]+ \| 驾驶组件=[^|\]]+\]")
check("G6", "chart list", "160 个")
check("G7", "route draft", "航点=1 .*5064336", "航点=1 .*5064336")
check("S04", "chart slider release", "归中.*缩放保留")
# S06 opens the PGC 1014 search result. "已聚焦" belongs to the local-system button.
check("S06", "chart open 0", r"已锁定 星系群 PGC 1014\b")
check("H1", "route draft", "航点=1 .*火星")
check("S02", "route remove 1", "先停止自动驾驶")
for case in ("R3", "R4", "R6", "S02", "S03"):
    check(case, "route status", "运行=true 阶段=SEEKING", "运行=false")
check("S03", "status", "杆位=0\\.61", "速度=0\\.0km/s.*杆位=0\\.50")
check("I6", "bh", "黑洞.*中子星.*白矮星")
check("J2", "landing cancel", "已取消")
check("J9", "landing status", "DOCKED.*锁存=true.*离地=5\\.000m")
check("J11", "shipops tier jump_stellar", "拒绝")
check("K1", "egress", "已关闭出舱")
check("S10", "landing status", "DOCKED", "阶段=IDLE.*锁存=false.*离地=100\\.000m")
check("L1", "store buy pet_hummingbird", "已购买", "已经购买过")
check("U03", "bird status", "在场=true.*状态=盛开")
check("U03", "bird say 啾啾，来吃饭", "去花上采蜜")
check("M1", "music info", "instrument=piano", "instrument=pipa")
check("M8", "media browser state", "进度=100%")
check("N1", "locale", "English")
check("N1", "route draft", "航点=1 .*火星")
check("S11", "route draft", "航点=1 .*PGC 1014")
check(
    "S12",
    "route status",
    "运行=true.*PGC 1014",
    "运行=false 阶段=FINISHED 航点=1/1 .*跳过=0",
)
check("S12", "route draft", "航点=0 .*上次结束=true 跳过=0")
check("S14", "res", "帧 样本=")
if failures:
    sys.exit("Review missing postconditions: " + ",".join(failures))
