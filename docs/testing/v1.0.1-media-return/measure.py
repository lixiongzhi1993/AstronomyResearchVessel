"""从仓库根目录运行。以实际退出日志为零点，按进程匹配各阶段，不把命令回执当作画面已恢复。"""
import csv
import json
import re
import sys
from pathlib import Path

root = Path("artifacts/opt121")
here = Path(__file__).resolve().parent
runs = sys.argv[1:] or ["returnBase", "returnOne", "returnTwo", "returnThree", "returnFinal", "returnVerify",
                      "returnWarm", "returnWarmVerify"]
data = []
failed = []
for run in runs:
    if (root / f"{run}.exit").read_text().strip() != "0":
        raise SystemExit(f"回放失败 {run}")
    folder = root / run
    log = (folder / "log.txt").read_text(encoding="utf-8")
    responses = list(map(json.loads, (folder / "responses.jsonl").read_text(encoding="utf-8").splitlines()))
    mem = (root / f"{run}-memory.txt").read_text(encoding="utf-8")
    pss = int(re.search(r"TOTAL PSS:\s+(\d+)", mem)[1])
    system_events = (root / f"{run}-events.txt").read_text(encoding="utf-8")
    failures = ("Fatal signal", "FATAL EXCEPTION", "ANR in com.spacetraveler", "closed TextureResource",
                "closed MeshResource", "GeckoRuntime 初始化失败", "内容进程被系统回收")
    def command(case, key):
        return [resp for c, cmd, code, _, resp in responses if c == case and cmd == key and code == 200]
    def stopped(case):
        return re.search(r"档位=SUBLIGHT 速度=0\.0km/s .*?船头=(\([^)]+\)) .*?船位=(\([^)]+\))AU", command(case, "status")[-1])
    original = stopped("W01")
    cases = ["W04", "W05", "W06"]
    if run.endswith("Verify") or any(row[0] == "W08" for row in responses):
        cases.append("W08")
    if run in {"returnFinal", "returnVerify", "returnWarm", "returnWarmVerify"} or any(row[0] == "W09" for row in responses):
        probes = command("W09", "chart probe")
        switches = command("W09", "hud item star_map")
        chart_ok = (len(switches) == 2 and "已放出" in switches[0] and "已收起" in switches[1]
                    and len(probes) == 2 and all("整块可见=true" in p for p in probes)
                    and "immersive:cmb" in command("W09", "chart select id cmb")[-1]
                    and "微波背景 → 内容层" in command("W09", "chart expand")[-1]
                    and "重置星图 完成" in command("W09", "chart reset")[-1]
                    and "实体层就绪=true 请求=true → 显示=沉浸" in log.split("QAWindow: begin_W09")[-1])
        if not chart_ok:
            failed.append((run, "W09", "星图"))
    for case in cases:
        projection = "全球 360" if case == "W08" else "半球 180 3D"
        chunk = log.split("QAWindow: begin_" + case)[1].split("QAWindow: end_")[0]
        lines = chunk.splitlines()
        start = next(i for i, l in enumerate(lines) if "退出沉浸，先关沉浸 Stage" in l)
        t0, pid = lines[start].split()[:2]
        events = [l for l in lines[start:] if len(l.split()) > 2 and l.split()[1] == pid]
        def when(marker):
            return next((round(float(l.split()[0]) - float(t0), 3) for l in events if marker in l), None)
        def has(marker):
            return when(marker) is not None
        media = command(case, "media status")
        now = stopped(case)
        parked = re.findall(r"暂存银河带 identity=(\d+)", chunk)
        resumed = re.findall(r"复用银河带 (.+?) identity=(\d+)", chunk)
        checks = {
            "play": len(media) == 2 and "phase=PLAYING" in media[0] and f"投影={projection}" in media[0],
            "web": all(k in media[-1] for k in ("模式=网页", "/page.html", "进度=100%", "可接管=1")),
            "position": bool(now and original and now.groups() == original.groups() and has("SAVE: Sol 船位=")),
            "window": "#1 REAL" in command(case, "porthole list")[-1] and has("窗面形态 -> UNIVERSE"),
            "anchor": has("stable=3") and has("MESH-SCAN: got"),
            "input": has("CABIN-HAND: 手部数据源已启动") and has("HUD: 四面板就绪 已挂=4/4"),
            "clean": not any(x in log for x in failures) and not any(
                re.search(r"am_(?:anr|crash).*?\b" + pid + r"\b.*?com\.spacetraveler", line)
                for line in system_events.splitlines()),
            "next_page": all(k in command("W07", "media browser state")[-1] for k in ("进度=100%", "/text.html")),
        }
        timings = {field: when(mark) for field, mark in (
            ("opened_s", "已打开 UniverseStage"), ("chart_s", "CHART-PRESENTATION:"),
            ("hud_s", "HUD: 四面板就绪"), ("nav_s", "NAV: 就绪"), ("mapped_s", "stable=3"),
            ("mesh_s", "MESH-SCAN: got"), ("scene_s", "重建场景（"), ("ship_s", "SAVE: Sol"),
            ("hand_s", "CABIN-HAND: 手部数据源已启动"), ("tree_s", "分帧建窗 阶段=建树"),
            ("window_s", "分帧建窗 阶段=灌窗面"))}
        if timings["window_s"] is None:
            raise SystemExit(f"缺少灌窗面记录 {run} {case}")
        # 两个阶段的实际工作量与退出起算的累计时间分开记录。帧日志节流，采不到的材质耗时留空。
        def phase_cost(phase):
            line = next(l for l in events if f"分帧建窗 阶段={phase}" in l)
            return int(re.search(r"耗时=(\d+)ms", line)[1])
        bands = [int(ms) for l in events for ms in re.findall(r"(\d+)ms@ST/windowBandMaterial", l)]
        # 灌窗之后同一帧还有巡航计算。只在确实捕获该帧的慢帧记录时列出主线程帧体结束点。
        # 毫秒日志及四舍五入的帧体长度允许 5 ms 的记录误差。没有记录时不以随后的帧替代。
        frame_end = frame_ms = orbit_ms = light_ms = sky_ms = None
        filled = next(i for i, l in enumerate(events) if "分帧建窗 阶段=灌窗面" in l)
        frame = next((l for l in events[filled:] if "FRAME: 间隔=" in l), None)
        if frame and "@ST/portholeBuild" in frame:
            elapsed = round(float(frame.split()[0]) - float(t0), 3)
            body = int(re.search(r"帧体=(\d+) ms", frame)[1])
            if 0 <= elapsed - timings["window_s"] <= (body + 5) / 1000:
                frame_end, frame_ms = elapsed, body
                samples = {k: int(ms) for ms, k in re.findall(r"(\d+)ms@ST/(\w+)", frame)}
                orbit_ms = samples.get("cruiseOrbitRings")
                light_ms = samples.get("cruiseLight")
                sky_ms = samples.get("cruiseSkyUpdate")
        data.append(dict(run=run, case=case, pid=pid, **timings,
                         frame_end_s=frame_end, frame_body_ms=frame_ms, orbit_sample_ms=orbit_ms,
                         light_sample_ms=light_ms, sky_sample_ms=sky_ms,
                         tree_ms=phase_cost("建树"), fill_ms=phase_cost("灌窗面"), band_sample_ms=max(bands, default=None),
                         sky_ready_s=when("MEDIA-RETURN: 复用银河带") or when("MILKYWAY: 贴图已注册"),
                         sky_reused=int(bool(parked and resumed and parked[0] == resumed[0][1])),
                         chart_reused=int(has("复用星表")), mesh_reused=sum("复用网格" in l for l in events),
                         web_reopen=int(has("已请求重新挂接网页窗口")), end_pss_kb=pss,
                         **{k: int(v) for k, v in checks.items()}))
        errors = [k for k, v in checks.items() if not v]
        if run in {"returnWarm", "returnWarmVerify"}:
            last = data[-1]
            if not (last["sky_reused"] and last["chart_reused"] and last["mesh_reused"] == 2):
                errors.append("单窗资源未完整复用")
        if errors:
            failed.append((run, case, errors))
        print(run, case, timings["window_s"], errors)
with (here / "results.csv").open("w", encoding="utf-8-sig", newline="") as out:
    writer = csv.DictWriter(out, fieldnames=list(data[0]), lineterminator="\n")
    writer.writeheader()
    writer.writerows(data)

if failed:
    raise SystemExit(f"回舱检查未通过 {failed}")
