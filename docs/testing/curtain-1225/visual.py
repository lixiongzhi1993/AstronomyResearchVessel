"""Validate fixed poses and visual-only runs separately from timed routes."""
import csv
import json
from pathlib import Path
import sys

import numpy as np
from PIL import Image

here = Path(__file__).resolve().parent
source = Path(sys.argv[1]) if len(sys.argv)>1 else here.parents[2] / "artifacts/curtain-1225/perf"
dest = Path(sys.argv[2]) if len(sys.argv)>2 else here
rows = []
for case in (sys.argv[3] if len(sys.argv)>3 else "PQIRS"):
    directory = source / case
    log = (directory / "log.txt").read_text(encoding="utf-8-sig", errors="replace")
    replies = [json.loads(s) for s in (directory / "responses.jsonl").read_text(encoding="utf-8-sig").splitlines()]
    assert all(r[2] == 200 for r in replies)
    assert not any(bad in log for bad in ("FATAL EXCEPTION", "SIGSEGV", "ANR in com.spacetraveler",
        "CURTAIN: 回退原路径", "GALAXY-DEPARTURE: 放弃", "GALAXY-DEPARTURE: 后台上传失败", "回退完整网格"))
    if case in "RS":
        assert all(any(r[1] == cmd and "疾驰档=是" in r[4] and "淡入=1.00" in r[4] for r in replies)
                   for cmd in ("shear curtain flip", "shear curtain normal"))
        assert "WARP-SHEAR: 退出" in log and "CURTAIN: paired=1 " in log
        assert any("速度=0.0km/s" in r[4] and r[0].endswith("15") for r in replies)
        captures = ("13","14")
    else:
        assert "GALAXY-SKY: bind ok 键=chart:group/1014/g0|r7.56|h-0.19|a271.75" in log
        assert any(r[1]=="sun phase 60" for r in replies)
        captures = ("08",)
    for shot in captures:
        with Image.open(directory / (case+shot+".png")) as picture:
            assert picture.size == (2064, 2208)
            rgb = np.asarray(picture.convert("RGB"))[930:1260,850:1530]
        red, green, blue = np.round(rgb.mean(axis=(0, 1)), 3)
        if shot == "13":
            assert blue > max(red,green)
        if shot == "14":
            assert red > max(green,blue)
        rows.append(dict(case=case, shot=shot, requests=len(replies), red=red, green=green, blue=blue,
                         flip=shot=="14", hand26=log.count("手部追踪可用（26 关节）"),
                         eye_hud=log.count("眼追 起点=")))
with (dest / "visual.csv").open("w", encoding="utf-8", newline="") as f:
    writer = csv.DictWriter(f, fieldnames=rows[0], lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
