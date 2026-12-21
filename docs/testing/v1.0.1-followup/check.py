"""复核本地回放，不改动签名包的报告。运行位置为仓库根目录。"""
import csv
import json
import re
import sys
import zipfile
from pathlib import Path

root = Path(sys.argv[1] if len(sys.argv) > 1 else "artifacts/rc101-fix")
rows = []


def check(key, name, passed, evidence):
    rows.append([key, name, "PASS" if passed else "REVIEW", evidence])


def load(path):
    return path.read_text(encoding="utf-8-sig")


def controls(path):
    page = json.loads(load(path))["data"]
    return {item["name"]: item.get("state", [])
            for item in page["controls"] + page.get("content", [])}


def includes_key(version):
    apk, = Path("artifacts/release", version).glob("*.apk")
    with zipfile.ZipFile(apk) as package:
        dex = [p for p in package.namelist() if re.fullmatch(r"classes\d*\.dex", p)]
        if not dex:
            raise ValueError(apk)
        return any(b"launch.startWithTutorial" in package.read(p) for p in dex)


def receipts(group, case, command="status"):
    records = load(root / group / "responses.jsonl").splitlines()
    return [v for c, k, code, _, v in map(json.loads, records)
            if c == case and k == command and code == 200 and v.startswith("ok:")]


def stopped(v):
    return "档位=SUBLIGHT 速度=0.0km/s" in v and "杆位=0.50" in v


upgrade = Path("artifacts/rc101/upgrade")
states = [controls(upgrade / (scene + "-ui.json"))["从新手教程开始"]
          for scene in ("unchecked", "postUpdateStart", "verifyRestart")]
check("R23", "旧版无偏好键，升级默认勾选，新版取消后冷启保持",
      not includes_key("v1.0.0-warp3") and includes_key("v1.0.1")
      and all(want in state for want, state in
              zip(("unchecked", "checked", "unchecked"), states)),
      str(states))
check("R22", "升级前后保留两扇舷窗",
      all(any("舷窗 2" in name for name in controls(upgrade / (scene + "-ui.json")))
          for scene in ("windowAfter", "postUpgrade")), "rc101/upgrade")

stop = receipts("stop", "F01")
check("F01", "无干扰超巡全停后 2、12、25 秒静止",
      len(stop) == 4 and "档位=SUPERCRUISE" in stop[0] and "干扰=否" in stop[0]
      and all(map(stopped, stop[1:])), "stop/responses.jsonl")
action = json.loads(load(root / "beforeStop-act.json"))["data"]
reads = [v for _, k, v in map(json.loads, load(root / "extra.jsonl").splitlines()) if k == "status"]
check("F02", "驾驶页全停后遥测与 UI 一致",
      action["performed"] and "行星系超巡" in controls(root / "beforeStop-ui.json")
      and len(reads) == 3 and all(map(stopped, reads))
      and all({"已悬停", "0 km/s", "亚光速", "油门 100%", "杆位 50%"}
              <= controls(root / f"result{n}-ui.json").keys() for n in (12, 25)),
      "beforeStop / result12 / result25 / extra.jsonl")
manual = receipts("route", "F04")
control = receipts("route", "F04", "route status")
check("F04", "手动接管后全停", len(control) == len(manual) == 2
      and "运行=true" in control[0] and "运行=false" in control[1]
      and "档位=SUPERCRUISE" in manual[0] and "杆位=0.61" in manual[0]
      and stopped(manual[1]), "route/responses.jsonl")

log = load(root / "route/log.txt")
for case, dest in (("F06", "PGC 1014"), ("F08", "Sol")):
    segment = log.partition("QAWindow: begin_" + case)[2].partition("QAWindow: end_" + case)[0]

    def times(pattern):
        return [float(line.split()[0]) for line in segment.splitlines() if re.search(pattern, line)]

    arrivals = times("WARP-PHASE: TRANSIT → IDLE")
    shifts = times("FLIGHT-TIER: .* → SUBLIGHT")
    speech = times(r"FLIGHT-VOICE: slow stream=[1-9]")
    states = receipts("route", case)
    finished = receipts("route", case, "route status")
    stamp = re.search(r"(\d+\.\d+)\s+\d+\s+\d+\s+I QAWindow: end_" + case, log)
    check(case, dest + " 正常结束并持续静止",
          finished and "阶段=FINISHED" in finished[-1] and "跳过=0" in finished[-1]
          and len(states) == 3 and all(map(stopped, states)), "route/responses.jsonl")
    check(case + "V", dest + " 实际退档只播一次退入亚光速",
          len(arrivals) == len(shifts) == len(speech) == 1
          and not times("FLIGHT-VOICE: down0 ")
          and abs(speech[0] - shifts[0]) < 1 and abs(arrivals[0] - shifts[0]) < 2
          and stamp and float(stamp[1]) - speech[0] >= 35,
          f"捕获 {arrivals} / 退档 {shifts} / 播报 {speech}")

for group, video in (("longFinal", "clip.mp4"), ("shortFinal", "short.mp4")):
    if not (root / group / "log.txt").exists():
        check(group, "视频对照组完整", False, "缺少记录")
        continue
    media = load(root / group / "log.txt")
    crashes = re.findall(r"Fatal signal .*?pid (\d+) \(([^)]+)\)", media)
    check(group + "-gpu", "网页视频播放无原生崩溃", "Fatal signal" not in media,
          str(crashes) if crashes else group + "/log.txt")
    for case, target in (("Y02", 4.2), ("Y04", 6.0), ("Q12", 7.2), ("Q14", 0)):
        matches = [re.search(r"phase=(\w+) 源=(\S+) .*?进度=([\d.]+)/12\.0s", v)
                   for v in receipts(group, case, "media status")]
        data = [(m[1], float(m[3])) for m in matches if m and m[2] == video]
        if case == "Q12":
            passed = (len(data) == 3 and [phase for phase, _ in data] == ["PLAYING", "PAUSED", "PLAYING"]
                      and abs(data[0][1] - target - 2) <= 0.8 and data[-1][1] > data[0][1])
        elif case == "Q14":
            passed = (len(data) == 2 and data[0] == ("ENDED", 12.0)
                      and data[1][0] == "PLAYING" and 0 < data[1][1] <= 3)
        else:
            passed = (len(data) == 2 and data[0] == ("PAUSED", target)
                      and data[1][0] == "PLAYING" and abs(data[1][1] - target - 2) <= 0.8)
        check(case + "-" + video, "定位并续播" if target else "片尾重播", passed, str(data))

for case, target in (("D02", 4.2), ("D03", 6.0), ("D04", 7.2),
                     ("D06", 4.2), ("D07", 6.0), ("D08", 7.2)):
    video = "short.mp4" if case < "D05" else "clip.mp4"
    readings = [re.search(r"phase=(\w+) 源=(\S+) .*?进度=([\d.]+)/12\.0s", v)
                for v in receipts("direct", case, "media status")]
    values = [(m[1], float(m[3])) for m in readings if m and m[2] == video]
    playing = [x for phase, x in values if phase == "PLAYING"]
    paused = target != 7.2
    passed = (not paused or values[1:2] == [("PAUSED", target)])
    passed = passed and len(playing) == (4 if paused else 3)
    passed = passed and all(abs(pos - target - n) <= 0.8 for n, pos in enumerate(playing, 1))
    check(case, video + " 离线续播逐秒读数", passed, f"目标 {target} / {playing}")

for scene in ("P02", "P03"):
    a, b = (receipts(folder, scene, "porthole side") for folder in ("windowBefore", "windowAfter"))
    def pose(v):
        return re.findall(r"窗心=.*?半高=[0-9.]+m", v)
    check(scene, "对照窗的中心、朝向与尺寸相同",
          bool(a and b and pose(a[0]) and pose(a[0]) == pose(b[0])),
          f"windowBefore/{scene}.png / windowAfter/{scene}.png")

with (root / "results.csv").open("w", encoding="utf-8-sig", newline="") as f:
    writer = csv.writer(f, lineterminator="\n")
    writer.writerow(["case", "expected", "result", "evidence"])
    writer.writerows(rows)
for row in rows:
    print(*row)
sys.exit(int(any(row[2] != "PASS" for row in rows)))
