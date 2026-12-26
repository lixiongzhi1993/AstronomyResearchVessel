"""Replay the isolated CacheLab0710 archive. See report.md for groups and limitations."""
from pathlib import Path
import csv
import json
import math
import re
from statistics import mean, median
import sys


HERE = Path(__file__).resolve().parent
SOURCE = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE.parents[2] / "artifacts/curtain-1225/perf"
DEST = Path(sys.argv[2]) if len(sys.argv) > 2 else HERE
DEST.mkdir(parents=True, exist_ok=True)


def read(path):
    return path.read_text(encoding="utf-8-sig", errors="replace").splitlines()


def export(filename, rows):
    with (DEST / filename).open("w", encoding="utf-8", newline="") as stream:
        table = csv.DictWriter(stream, fieldnames=rows[0], lineterminator="\n")
        table.writeheader()
        table.writerows(rows)


samples = list(csv.DictReader(read(SOURCE / "reboot.csv")))
results, skies, checks, windows, durations = [], [], [], [], []
assets, predictions, spikes, warps, pressures = [], [], [], [], []
warp_flights, departures, transitions, warp_pressure = [], [], [], []
for tag in (sys.argv[3] if len(sys.argv) > 3 else "BACDFGHKLNMTWUXYZJEVO13245"):
    lines = read(SOURCE / tag / "log.txt")
    responses = [json.loads(line) for line in read(SOURCE / tag / "responses.jsonl")]

    def find(token):
        return [line for line in lines if token in line]

    def timestamp(token):
        return float(find(token)[0].split()[0])

    def last_number(pattern):
        hits = [m[1] for x in lines if (m := re.search(pattern, x))]
        return hits[-1] if hits else ""

    warnings = [float(m[1]) for x in lines if (m := re.search(r"遮罩单次上载 ([.0-9]+)", x))]
    checks.append(dict(case=tag, requests=len(responses), non200=sum(r[2] != 200 for r in responses),
                       hand26=len(find("手部追踪可用（26 关节）")), eye_ok=len(find("可用=true 间隔=")),
                       hand_pending=len(find("手部追踪 start=PENDING")), hud_eye=len(find("眼追 起点=")),
                       errors=sum(len(find(t)) for t in ["FATAL EXCEPTION", "ANR in com.spacetraveler",
                                  "SIGSEGV", "TEXTURE-GUARD:", "绑定当场失败", "update failed",
                                  "prepare failed", "回退完整网格", "圆面预备失败", "GALAXY-SKY: 生成失败"]),
                       warp_in=len(find("WARP-SHEAR: 进入")), warp_out=len(find("WARP-SHEAR: 退出")),
                       warp_warnings=len(warnings), warp_max_ms=max(warnings, default=""), warp_500ms=0, chart_deviations="",
                       window_normal=next((m[1] for r in responses if r[1] == "nav face window"
                                         and (m := re.search(r"窗外=\(([^)]+)\)", r[4]))), "")))
    for line in find("SKIN-STORE: limit="):
        entry = re.search(r"limit=(\d+) released=(\d+) heap=(\d+) swap=(\d+|null)", line)
        transitions.append(dict(case=tag, epoch=line.split()[0], limit=entry[1], released=entry[2],
                                heap=entry[3], vm_swap=entry[4]))
    if tag in "ADGKNTUYZJV34":
        checks[-1]["warp_500ms"] = sum(x >= 500 for x in warnings)
        enter, leave = timestamp("WARP-SHEAR: 进入"), timestamp("WARP-SHEAR: 退出")
        pid = find("WARP-SHEAR: 进入")[0].split()[1]
        began = timestamp("GALAXY-DEPARTURE: 开始")
        ready = timestamp("GALAXY-DEPARTURE: 模型就绪")
        ended = timestamp("GALAXY-DEPARTURE: 结束")
        updates = find("GALAXY-DEPARTURE: 星系=")
        assert len(updates) > 0 and "世界=true" in find("GALAXY-DEPARTURE: 模型就绪")[0]
        assert not any(find(t) for t in ("GALAXY-DEPARTURE: 放弃", "GALAXY-DEPARTURE: 建件失败",
                                         "GALAXY-DEPARTURE: 后台上传失败", "着色器底盘建件失败"))
        departures.append(dict(case=tag, star_count=last_number(r"点云完成 .* / (\d+) 星"),
                               ready_ms=round((ready-began)*1000, 2),
                               shown_ms=round((ended-ready)*1000, 2), progress_records=len(updates),
                               first_time_s=re.search(r"t=([.0-9]+) s", updates[0])[1],
                               shader_ms=last_number(r"着色器底盘建件 (\d+) ms"),
                               first_visible="可见=true" in updates[0],
                               time_s=last_number(r"结束 星系=.* 用时=([.0-9]+) s")))

        os = [x for x in samples if x["pid"] == pid and enter-5 < float(x["epoch"]) < leave+5]
        offset = median(float(x["epoch"]) - float(x["uptime"]) for x in os)
        for sample in os:
            warp_pressure.append(dict(case=tag, entry_s=round(float(sample["epoch"]) - enter, 3),
                                      pss=sample["pss_mib"], swap_pss=sample["swap_pss_mib"],
                                      cpu=sample["cpu_pct_one_core"]))
        active = []
        for line in read(SOURCE / (tag + ".jsonl")):
            w = json.loads(line)
            if w.get("stage") == "cabin" and enter-5 < w["time_ms"] / 1000 < leave+8:
                active.extend((t/1e9+offset, gap/1e6, body/1e6) for t, gap, body in w["samples_ns"])
        # Include visible start-up just before transit and the exit fade.
        first = timestamp("WARP-SHEAR: 红移壳装好")
        last = leave + 0.5
        span = sorted((t, g, b) for t, g, b in active if t-g/1000 >= first and t <= last)
        assert span and all(abs((v[0]-u[0])*1000-v[1]) < .002 for u,v in zip(span,span[1:]))
        gaps = sorted(g for _,g,b in span)
        bodies = sorted(b for _,g,b in span)
        assert abs(sum(gaps)/1000 - (last-first)) < 1
        def pct99(values):
            return round(values[math.ceil(len(values)*.99)-1], 3)
        hidden = find("CURTAIN: hidden")
        if tag in "GKNTUYJV3":
            assert hidden and not find("CURTAIN: 回退原路径"), tag
        warp_flights.append(dict(case=tag, traced=tag not in "34", seconds=round(last-first, 3), samples=len(span),
             avg_hz=round(1000/mean(gaps),2), low1=round(1000/mean(gaps[-math.ceil(len(gaps)*.01):]),2),
             long100=sum(g>100 for g in gaps), p99=pct99(gaps), maximum=round(max(gaps),3),
             body_p99=pct99(bodies), body_max=round(max(bodies),3), body_gt100=sum(x>100 for x in bodies),
             commits=last_number(r"hidden paired=(\d+)"), stale=last_number(r"hidden paired=\d+ dropped=(\d+)"),
             cpu=round(mean(float(x["cpu_pct_one_core"]) for x in os if x["cpu_pct_one_core"]),2),
             pss=round(mean(float(x["pss_mib"]) for x in os),2)))
        for line in find("遮罩单次上载 "):
            m = re.search(r"遮罩单次上载 ([.0-9]+) ms .*片=(.)", line)
            at = float(line.split()[0])
            nearby = [(g, b) for t, g, b in active if abs(t-at) < .5]
            warps.append(dict(case=tag, after_entry_s=round(at-enter, 3), side=m[2],
                              upload_ms=float(m[1]), peak_gap_ms=round(max(g for g, _ in nearby), 3),
                              peak_body_ms=round(max(b for _, b in nearby), 3)))
        sequence = [("hud item star_map", "星图已放出"), ("chart open 0", "已锁定 星系群 PGC 1014"),
                    ("chart select 0", "PGC 5064336"), ("chart cancel", "取消选中 完成"),
                    ("hud item star_map", "星图已收起")]
        missing = [cmd for cmd, expected in sequence
                   if not any(r[1] == cmd and expected in r[4] for r in responses)]
        checks[-1]["chart_deviations"] = " / ".join(missing)
        if tag == "G":
            # This run started with the search result locked. The button toggles the lock.
            assert missing == ["chart open 0", "chart select 0"]
            sequence[1:3] = [("chart open 0", "已解除锁定 星系群 PGC 1014"),
                             ("chart select 0", "ic:system:1014:0:0")]
        commands = iter(responses)
        for cmd, expected in sequence:
            assert any(r[1] == cmd and expected in r[4] for r in commands), (tag, cmd)
        assert checks[-1]["warp_in"] == checks[-1]["warp_out"] == 1
    if tag in "BDFKLTWYZJE12":
        assert find("等待目标底图"), tag
        bound = find("GALAXY-SKY: bind ok")
        assert bound, tag
        key = bound[0].split("键=")[1].split()[0]
        assert key == "chart:group/1014/g0|r7.56|h-0.19|a271.75"
        skies.append(dict(case=tag, key=key,
                          weights=last_number(r"SKIN-STORE: (\w+) .*key=sky:stars") or "generated",
                          detail=last_number(r"SKIN-STORE: (\w+) .*key=sky:1/") or "original",
                          image_ms=last_number(r"底图完成 .*elapsedMs=(\d+)") or
                                   last_number(r"天图已生成 .*合计=(\d+)ms"),
                          sdk_ms=round(float(last_number(r"SUBMIT: Galaxy .*createUs=(\d+)")) / 1000, 3),
                          wait_to_bind_s=round(timestamp("GALAXY-SKY: bind ok") - timestamp("等待目标底图"), 3)))
    assert not checks[-1]["non200"] and not checks[-1]["errors"], (tag, checks[-1])
    if tag in "AGNUV34":
        continue
    start = timestamp("ROUTE: 开始")
    stop = timestamp("ROUTE: 航线完成")
    assert "跳过=0" in find("ROUTE: 航线完成")[0]
    pid = find("ROUTE: 开始")[0].split()[1]
    os = [x for x in samples if x["pid"] == pid and start - 8 < float(x["epoch"]) < stop + 8]
    offset = median(float(x["epoch"]) - float(x["uptime"]) for x in os)
    os = [x for x in os if start <= float(x["epoch"]) <= stop]
    for row in os:
        pressures.append(dict(case=tag, second=round(float(row["epoch"])-start, 3),
                              pss_mib=row["pss_mib"], swap_pss_mib=row["swap_pss_mib"],
                              cpu_one_core_pct=row["cpu_pct_one_core"]))
    frames, seen = [], set()
    previous = SOURCE / (tag + ".previous.jsonl")
    lines_before_rollover = read(previous) if previous.exists() else []
    for line in lines_before_rollover + read(SOURCE / (tag + ".jsonl")):
        if not line.strip():
            continue
        w = json.loads(line)
        if w.get("stage") != "cabin" or not start - 4 < w["time_ms"] / 1000 < stop + 7:
            continue
        key = w["session"], w["frames"]
        if key in seen:
            continue
        seen.add(key)
        for t, delta, body in w["samples_ns"]:
            if delta > 0 and start <= (t - delta) / 1e9 + offset and t / 1e9 + offset <= stop:
                frames.append((t, delta, body, key[0]))
    frames.sort()
    assert len({f[3] for f in frames}) == 1 and all(
        b[0] - a[0] == b[1] for a, b in zip(frames, frames[1:]))
    gaps = sorted(x[1] / 1e6 for x in frames)
    bodies = sorted(x[2] / 1e6 for x in frames)
    assert len(gaps) >= 1000 and pid == find("ROUTE: 航线完成")[0].split()[1]
    assert abs(sum(gaps) / 1000 - (stop - start)) < 1

    def low(p):
        return round(1000 / mean(gaps[-math.ceil(p * len(gaps)):]), 2)

    def average(k):
        return round(mean(float(x[k]) for x in os if x[k]), 2)

    target = "谷神星" if tag in "CHMXO5" else "chart:group/1014/g0/s4 c"
    proxy = timestamp("球面代理建网格 天体=" + target)
    atlas = timestamp("SKIN-ATLAS: 天体远景")
    for line in find("PROXY-READY:"):
        if (m := re.search(r"body=(.*?) atlas=(\w+) beforeUploadUs=(\d+) sdkPersistUs=(\d+)", line)):
            at = float(line.split()[0])
            if start <= at <= stop:
                assets.append(dict(case=tag, body=m[1], seconds=round(at-start, 3),
                                   has_texture=m[2], before_upload_ms=int(m[3])/1000,
                                   sdk_and_persist_ms=int(m[4])/1000))
    for line in find("SKIN-ETA:"):
        m = re.search(r" eta=([^ ]+) slack=([^ ]+)", line)
        at = float(line.split()[0])
        predictions.append(dict(case=tag, sec=round(at-start, 3), base_eta_s=round(float(m[1]), 3),
                                slack_s=round(float(m[2]), 3), atlas_ready_in_s=round(atlas-at, 3),
                                proxy_built_in_s=round(proxy-at, 3)))
    for t, gap, body, _ in sorted(frames, key=lambda x: -x[1])[:6]:
        spikes.append(dict(case=tag, seconds=round(t / 1e9 + offset - start, 3),
                           gap_ms=round(gap/1e6, 3), body_ms=round(body/1e6, 3)))
    near = [b / 1e6 for t, g, b, _ in frames if abs(t / 1e9 + offset - proxy) <= .5]
    for first in range(0, math.ceil(stop-start), 5):
        segment = [(g / 1e6, b / 1e6) for t, g, b, _ in frames
                   if first < (t / 1e9 + offset - start) <= first + 5]
        if not segment:
            continue
        durations.append(dict(case=tag, second=first, count=len(segment),
                              gap_ms=round(max(g for g, _ in segment), 3),
                              body_ms=round(max(b for _, b in segment), 3),
                              long100=sum(g > 100 for g, _ in segment)))
    for moment, relative in (("departure", (0, 15)), ("enroute", (15, stop-start-15)),
                             ("arrival", (stop-start-15, stop-start))):
        subset = [(g / 1e6, b / 1e6) for t, g, b, _ in frames
                  if relative[0] < (t / 1e9 + offset - start) <= relative[1]]
        windows.append(dict(case=tag, phase=moment, count=len(subset),
                            long100=sum(g > 100 for g, _ in subset),
                            gap_max=round(max(g for g, _ in subset), 2),
                            body_max=round(max(b for _, b in subset), 2),
                            body_gt100=sum(b > 100 for _, b in subset)))
    results.append(dict(case=tag, target=target, seconds=round(stop-start, 3), frames=len(frames),
                        avg_Hz=round(1000/mean(gaps), 2), low1=low(.01), low01=low(.001),
                        p95_ms=round(gaps[math.ceil(.95 * len(gaps))-1], 2), p99_ms=round(gaps[math.ceil(.99 * len(gaps))-1], 2), max_ms=round(max(gaps), 2),
                        long100=sum(g > 100 for g in gaps),
                        excess_s_per_min=round(60 * sum(max(0, g - 100) for g in gaps) / sum(gaps), 3),
                        pct100=round(100 * sum(g > 100 for g in gaps) / len(gaps), 2),
                        peak_pss_mib=max(float(x["pss_mib"]) for x in os),
                        body_gt100=sum(b > 100 for b in bodies), body_max=round(max(bodies), 2),
                        near_proxy_body_max=round(max(near), 2),
                        atlas_to_proxy_s=round(proxy - atlas, 3),
                        cpu_one_core_pct=average("cpu_pct_one_core"), pss_mib=average("pss_mib"),
                        swap_peak_mib=max(float(x["swap_pss_mib"]) for x in os)))
export("flight.csv", results)
export("sky.csv", skies)
export("checks.csv", checks)
export("phase.csv", windows)
export("proxies.csv", assets)
export("forecast.csv", predictions)
export("spikes.csv", spikes)
export("intervals.csv", durations)
export("warnings.csv", warps)
export("warp.csv", warp_flights)
export("warp-pressure.csv", warp_pressure)
export("pressure.csv", pressures)
export("departure.csv", departures)
if transitions:
    export("cache-changes.csv", transitions)
