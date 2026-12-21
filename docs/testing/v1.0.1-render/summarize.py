"""从仓库根目录运行。只统计完整落在单一窗口的相邻回调，切片不相加。"""
import csv
import json
import re
import sys
from pathlib import Path
from bisect import bisect_left
from collections import Counter

sys.path.insert(0, "tools/perf")
from qa_frame_stats import metrics, parse

here = Path(__file__).parent
root = Path(sys.argv[1] if len(sys.argv) > 1 else "artifacts/opt121")
starts = []
slices = []
stats = []
histograms = []
limits = [16.67, 33.34, 50, 66.67, 83.34, 100, 150, 250, 500, 1000]
names = ["ref1", "new1", "new2", "ref2", "ref3", "new3", "endA", "endB", "endD",
         "refX", "endX", "endY", "refY", "refZ", "endZ", "matX", "matY", "matZ"]
for name in names:
    folder = root / name
    log = (folder / "log.txt").read_text(encoding="utf8")
    times = {}
    for line in log.splitlines():
        for key in ("QAWindow: begin_B01", "LAUNCH: 进入游戏", "LAUNCH: 全黑", "LAUNCH: 揭幕完成 ready=true"):
            if key in line:
                times[key] = float(line.split()[0])
    start, enter, black, ready = [times[key] for key in (
        "QAWindow: begin_B01", "LAUNCH: 进入游戏", "LAUNCH: 全黑", "LAUNCH: 揭幕完成 ready=true"
    )]
    first_window = next((float(line.split()[0]) for line in log.splitlines()
                         if "分帧建窗" in line and ("阶段=完成窗框 " in line or "阶段=灌窗面 " in line)), None)
    delay = None if first_window is None else round(first_window - ready, 3)
    stages = re.findall(r"分帧建窗 阶段=(\S+).*?耗时=(\d+)ms", log.split("LAUNCH: 揭幕完成")[0])
    memory = (root / f"{name}-memory.txt").read_text(encoding="utf-8")
    pss = int(re.search(r"TOTAL PSS:\s+(\d+)", memory)[1])
    starts.append([name, pss, delay, round(ready-start, 3), round(ready-enter, 3), round(ready-black, 3),
                   max((int(x[1]) for x in stages), default=None), " ".join(f"{k}={v}" for k, v in stages),
                   log.count("遮罩单次上载"), log.count("回退完整网格")])
    data = list(parse(folder))
    assert any("档位=JUMP_GROUP" in message for case, command, _, _, message in
               map(json.loads, (folder / "responses.jsonl").read_text(encoding="utf8").splitlines())
               if case == "B05" and command == "status"), name
    for scene in ["B01", "B02", "B03", "B04", "B05", "B08", "B03-05", "all"]:
        rows = [r for r in data if scene in ("all", r[0]) or
                (scene == "B03-05" and r[0] in ("B03", "B04", "B05"))]
        assert rows
        counts = Counter(bisect_left(limits, r[4]) for r in rows)
        histograms.append([name, scene, len(rows), *[counts[k] for k in range(len(limits)+1)]])
        slow = [r for r in rows if r[4] > 50]
        longest = 0
        last = None
        run = 0
        for r in slow:
            run = (run + 1) if last == (r[0], r[1], r[2] - 1) else 1
            longest = max(longest, run)
            last = tuple(r[:3])
        stats.append([name, scene, *[round(x, 3) if isinstance(x, float) else x for x in metrics(rows)],
                      longest, sum(r[5] <= 20 and r[7] > 20 for r in slow)])
    for key in ["cruiseOrbitSwap", "starDustUpload", "redshiftCurtainUpload",
                "windowUpload", "windowModel", "windowEntity", "portholeBuild", "skyProxy", "warpShear",
                "windowSolid", "windowBandMaterial", "windowSphere", "windowTriangulate", "glareTexture"]:
        values = [row[-1][key] for row in data if key in row[-1]]
        slices.append([name, key, len(values), sum(x > 8 for x in values), sum(x > 20 for x in values),
                       round(max(values), 3) if values else None])
def save(file, fields, rows):
    with (here / (file + ".csv")).open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.writer(stream)
        writer.writerow(fields.split())
        writer.writerows(rows)
save("distribution", "run case n " + " ".join(f"le_{ms}" for ms in limits) + " gt_1000", histograms)
save("entry", "run end_pss_kb first_window_minus_ready_s start_to_ready_s enter_to_ready_s black_to_ready_s peak_stage_ms stages_ms curtain_over8 fallback", starts)
save("slices", "run section recorded gt8 gt20 peak_ms", slices)
save("frames", "run case n seconds meanHz low1 low01 p50 p95 p99 max gt20 pct20 gt50 gt100 "
     "prev_mean prev_p95 prev_max slow_body slow_gap lead longest_gt50 gap_gt20_brief_body", stats)


# 日志内只记录匿名的案例结果，设备环境与崩溃 PID 保存在本地原始证据中。
browser = []
for name in ("webB", "webC", "webLast", "webFinal", "webDiag", "webCheck"):
    folder = root / name
    if not (root / (name + ".exit")).exists():
        continue
    log = (folder / "log.txt").read_text(encoding="utf8")
    commands = [json.loads(line) for line in (folder / "responses.jsonl").read_text(encoding="utf8").splitlines()]
    for code in ("W01", "W02", "W03", "W04", "W05", "W06", "W07", "W08"):
        group = [(cmd, response) for case, cmd, _, _, response in commands if case == code]
        state = next((r for cmd, r in group if cmd == "media browser state"), "")
        status = [r for cmd, r in group if cmd == "media status"]
        values = [s for r in status for s in re.findall(r"进度=([0-9.]+)/12.0s", r)]
        browser.append([name, code, int("进度=100%" in state) if state else None,
                        int("可接管=1" in state) if state else None, int(any("phase=PLAYING" in s for s in status)) if status else None,
                        " ".join(values), int("模式=网页" in status[-1]) if status else None])
    browser.append([name, "total", None, None, None, None, None,
                    sum("Fatal signal" in line and ":gpu" in line for line in log.splitlines()),
                    log.count("已请求重新挂接网页窗口"), log.count("内容进程被系统回收"),
                    sum("GeckoRuntime 初始化失败 -> Failed to call observer method" in line for line in log.splitlines())])
save("browser", "run case loaded offer playing positions_s returned_web gpu_fatal reopen content_kill init_observer_fail",
     [r + [None] * (11 - len(r)) for r in browser])

# 正式 Perf 没有逐帧探针。使用启动与建窗日志验证首次揭幕顺序。
launches = []
for name in ("fullFinal", "coldFinal", "normal", "entryHost"):
    if not (root / (name + ".exit")).is_file():
        continue
    log = (root / name / "log.txt").read_text(encoding="utf8")
    for idx, section in enumerate(log.split("QAWindow: begin_")[1:]):
        section = section.split("QAWindow: end_")[0]
        black = ready = entered = completed = None
        stages = []
        for line in section.splitlines()[1:]:
            if "LAUNCH: 进入游戏" in line:
                entered = float(line.split()[0])
            if "LAUNCH: 全黑" in line:
                black = float(line.split()[0])
            if "LAUNCH: 揭幕完成" in line:
                assert "ready=true" in line, name
                ready = float(line.split()[0])
            stage = re.search(r"分帧建窗 阶段=(\S+).*?耗时=(\d+)ms", line)
            if stage:
                stages.append(stage[1] + "=" + stage[2])
                if stage[1] == "完成窗框":
                    completed = float(line.split()[0])
        if entered is not None:
            assert black and ready and completed, (name, idx)
            launches.append([name, section.split()[0], round(ready-entered, 3), round(ready-black, 3),
                             round(completed-ready, 3), " ".join(stages)])
save("startup", "run case enter_to_ready_s black_to_ready_s first_window_minus_ready_s stages_ms", launches)

# 复位仅可出现在 B08。常态返航在不再发摆位命令的情况下复读两次。
arrivals = []
for name, case, target in (("fullFinal", "B06", "PGC 1014"), ("fullFinal", "B07", "Sol"),
                           ("normal", "N05", "PGC 1014"), ("normal", "N06", "Sol")):
    commands = [json.loads(line) for line in
                (root / name / "responses.jsonl").read_text(encoding="utf8").splitlines()]
    if name == "normal":
        assert not any(cmd == "shear curtain flip" or
                       (c >= "N03" and cmd.startswith("planet ")) for c, cmd, *_ in commands)
    else:
        assert any(c == "B08" and cmd == "planet 24 2" and "行星=地球" in body
                   for c, cmd, _, _, body in commands)
    group = [(cmd, body) for c, cmd, code, _, body in commands if c == case and code == 200]
    route = [body for cmd, body in group if cmd == "route status"][-1]
    assert "阶段=FINISHED" in route and "跳过=0" in route, (name, case)
    positions = [re.search(r"档位=(\w+) 速度=([0-9.]+)km/s.*?到主星=([0-9.]+)AU", body).groups()
                 for cmd, body in group if cmd == "status"]
    assert len(positions) == 2 and positions[0] == positions[1], (name, case, positions)
    assert positions[-1][:2] == ("SUBLIGHT", "0.0")
    arrivals.append([name, case, target, "FINISHED", 0, *positions[-1], len(positions)])
save("arrivals", "run case target route skipped gear km_per_s distance_AU readings", arrivals)

# 复现后即停的诊断尝试与预先约定的 8 次复测分开列出。
engines = []
for name in ("engine", "fixed"):
    for path in sorted(root.glob(name + "-[0-9].log")):
        lines = path.read_text(encoding="utf8").splitlines()
        engines.append([path.stem,
                        sum("BROWSER: GeckoRuntime 已就绪" in line for line in lines),
                        sum("BROWSER: GeckoRuntime 初始化失败" in line for line in lines),
                        sum("Fatal signal" in line or "FATAL EXCEPTION" in line for line in lines)])
save("gecko-cold", "run initialized init_failure fatal", engines)

# 退出沉浸到首扇原有舷窗建好。系统受理 openStage 不等于窗面已经可见。
back = []
for name in ("webLast", "webDiag", "webCheck"):
    if not (root / (name + ".exit")).is_file():
        continue
    log = (root / name / "log.txt").read_text(encoding="utf8")
    for case in ("W04", "W05", "W06"):
        lines = log.split("QAWindow: begin_" + case)[1].split("QAWindow: end_")[0].splitlines()[1:]
        start = next((i for i, line in enumerate(lines) if "退出沉浸，先关沉浸 Stage" in line), None)
        if start is None:
            continue
        tail = lines[start:]
        t0, pid = tail[0].split()[:2]
        def elapsed(key):
            line = next((line for line in tail if key in line and line.split()[1] == pid), None)
            return round(float(line.split()[0]) - float(t0), 3) if line else None
        distance = next((re.search(r"日距=([0-9.]+)AU", line)[1] for line in tail
                         if "SAVE: Sol 船位=" in line and "日距=" in line), None)
        back.append([name, case, pid, elapsed("已打开 UniverseStage"), elapsed("PORTHOLE-SCENE: 重建场景"),
                     elapsed("分帧建窗 阶段=灌窗面") or elapsed("分帧建窗 阶段=完成窗框"),
                     distance, int(any("已请求重新挂接网页窗口" in line for line in tail))])
save("media-return", "run case pid stage_open_s scene_rebuild_s first_window_s solar_distance_AU reopen", back)
