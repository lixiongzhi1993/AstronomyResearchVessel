"""Offline replay of the 1224 simulator archive. Run with Python 3.10+ from any directory."""
import argparse
import csv
import io
import json
import math
from pathlib import Path
import statistics
import subprocess

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
REF = HERE.parent / "nonblocking-1224"
MS = 1_000_000


def read(path):
    return path.read_text(encoding="utf-8-sig", errors="replace")


def write(folder, filename, rows):
    with (folder / filename).open("w", encoding="utf-8", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=rows[0], lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def flight(folder, os_samples, ref):
    tag = ref["case"]
    lines = read(folder / tag / "log.txt").splitlines()
    start_line, end_line = [next(x.split() for x in lines if token in x)
                            for token in ("ROUTE: 开始", "ROUTE: 航线完成")]
    start, end = float(start_line[0]), float(end_line[0])
    pid = start_line[1]
    assert pid == end_line[1] and end > start
    offset = statistics.median(float(x["epoch"]) - float(x["uptime"]) for x in os_samples
                               if x["pid"] == pid and start - 8 < float(x["epoch"]) < end + 8)
    frames, seen = [], set()
    for line in read(folder / (tag + ".jsonl")).splitlines():
        if not line.strip():
            continue
        w = json.loads(line)
        if w.get("stage") != "cabin" or not start - 4 < w["time_ms"] / 1000 < end + 7:
            continue
        key = (w["session"], w["frames"])
        if key in seen:
            continue
        seen.add(key)
        for t, gap, body in w["samples_ns"]:
            if gap > 0 and (t - gap) / 1e9 + offset >= start and t / 1e9 + offset <= end:
                frames.append((t, gap, body, w["session"]))
    frames.sort()
    assert len({f[3] for f in frames}) == 1 and len(frames) == int(ref["frames"]), tag
    assert all(b[0] - a[0] == b[1] for a, b in zip(frames, frames[1:])), tag
    assert sum(f[1] > 100 * MS for f in frames) == int(ref["long100"]), tag
    assert sum(f[2] > 100 * MS for f in frames) == int(ref["body_over100"]), tag
    low = 1e9 / statistics.mean(sorted((f[1] for f in frames), reverse=True)[:math.ceil(.01 * len(frames))])
    assert abs(low - float(ref["low1"])) < .0051, tag
    # Markers are log timestamps, not display times. Exclude the initial Earth proxy.
    def event(pattern):
        return next(float(x.split()[0]) for x in lines if pattern in x and x.split()[1] == pid
                    and start <= float(x.split()[0]) <= end)
    proxy = event("球面代理建网格 天体=" + ("谷神星" if ref["system"] == "Sol" else "chart:group/1014/g0/s4"))
    atlas = event("SKIN-ATLAS: 天体远景")
    assert abs(end - atlas - float(ref["ready_s"])) < .0011
    near = [f for f in frames if abs(f[0] / 1e9 + offset - proxy) <= .5]
    def over100_in_window(shift):
        return sum(f[2] > 100 * MS and abs(f[0] / 1e9 + offset - proxy - shift) <= .5 for f in frames)

    release = next((float(x.split()[0]) for x in lines if "SKIN-PLAN: release" in x and
                    x.split()[1] == pid and start <= float(x.split()[0]) <= end), None)
    markers = dict(case=tag, system=ref["system"], atlas_to_end_s=round(end - atlas, 3),
                   atlas_to_proxy_s=round(proxy - atlas, 3), proxy_to_end_s=round(end - proxy, 3),
                   release_to_atlas_s=round(atlas - release, 3) if release else "",
                   before_over100=over100_in_window(-1), after_over100=over100_in_window(1),
                   near_samples=len(near), near_max_body_ms=round(max(f[2] for f in near) / MS, 2),
                   near_over100=sum(f[2] > 100 * MS for f in near),
                   near_gap_over100=sum(f[1] > 100 * MS for f in near),
                   near_excess_ms=round(sum(max(0, f[1] - 100 * MS) for f in near) / MS, 3),
                   max_body_near=int(max(f[2] for f in near) == max(f[2] for f in frames)))
    return frames, markers


def distribution(tag, frames):
    pairs = [(f[1], f[2]) for f in frames]
    long = [(g, b) for g, b in pairs if g > 100 * MS]
    duration = sum(g for g, b in pairs) / 1e9
    excess = sum(g - 100 * MS for g, b in long) / MS
    return dict(case=tag, frames=len(pairs), seconds=round(duration, 3), gt100=len(long),
                gt100_5=sum(g > 100.5 * MS for g, b in pairs),
                near100=sum(abs(g - 100 * MS) <= .5 * MS for g, b in pairs),
                gt200=sum(g > 200 * MS for g, b in pairs),
                long_body_le33=sum(3 * b <= 100 * MS for g, b in long),
                long_body_le50=sum(b <= 50 * MS for g, b in long),
                long_body_gt100=sum(b > 100 * MS for g, b in long),
                all_body_gt_gap=sum(b > g for g, b in pairs),
                all_body_gt100=sum(b > 100 * MS for g, b in pairs),
                excess_ms=round(excess, 2), excess_ms_per_min=round(excess * 60 / duration, 2),
                long_per_min=round(len(long) * 60 / duration, 2))


def trace(tag, folder, processor):
    tracefile = folder / tag / (tag + "03.pftrace")
    raw = subprocess.check_output([processor, "-q", HERE / "wait.sql", tracefile], encoding="utf-8")
    frames = {}
    for row in csv.DictReader(io.StringIO(raw)):
        role = row.pop("role")
        data = {k: int(v) for k, v in row.items()}
        group = frames.setdefault(data["frame"], {})
        assert role not in group and data["covered"] <= data["dur"]
        group[role] = data
    items = sorted(frames.values(), key=lambda g: g["app"]["ts"])
    assert len(items) == {"D": 616, "E": 798, "C": 187}[tag]
    assert all(a["app"]["ts"] + a["app"]["dur"] <= b["app"]["ts"] for a, b in zip(items, items[1:]))
    for threshold in (0, 50, 100):
        group = [g for g in items if g["app"]["dur"] > threshold * MS]
        if not group:
            continue
        dur = sorted(g["app"]["dur"] for g in group)
        out = dict(trace=tag + "03", gt_ms=threshold, n=len(group), total_ms=round(sum(dur) / MS, 2),
                   p95_ms=round(dur[math.ceil(.95 * len(dur)) - 1] / MS, 3), max_ms=round(dur[-1] / MS, 3))
        for role in ("app", "Spatial_Main", "Thread-5", "compositor"):
            valid = [g[role] for g in group if role in g and g[role]["covered"] == g[role]["dur"]]
            out[role + "_n"] = len(valid)
            for metric in (("sleeping", "running", "runnable") if role == "app" else ("runnable",)):
                out[role + "_" + metric + "_pct"] = round(
                    100 * sum(v[metric] for v in valid) / sum(v["dur"] for v in valid), 2)
        out["app_asleep_half"] = sum(2 * g["app"]["sleeping"] >= g["app"]["dur"] for g in group)
        yield out


def workload(tag, folder, processor):
    tracefile = folder / tag / (tag + "03.pftrace")
    raw = subprocess.check_output([processor, "-q", HERE / "work.sql", tracefile], encoding="utf-8")
    groups = {}
    last_end = {}
    for row in csv.DictReader(io.StringIO(raw)):
        label = row.pop("label")
        enclosing = row.pop("enclosing")
        r = {k: int(v) for k, v in row.items()}
        if label == "CreateTextureFromBitmap":
            label += " in " + enclosing
        assert r["threads"] == 1 and 0 <= r["covered"] <= r["dur"], (tag, label, r)
        assert last_end.get(label, 0) <= r["ts"]
        last_end[label] = r["ts"] + r["dur"]
        if label.startswith("ST/publish/"):
            label = "ST/publish/*"
        groups.setdefault(label, []).append(r)
    for label, group in groups.items():
        group.sort(key=lambda r: r["ts"])
        assert all(a["ts"] + a["dur"] <= b["ts"] for a, b in zip(group, group[1:]))
        dur = sorted(r["dur"] for r in group)
        peak = max(group, key=lambda r: r["dur"])
        out = dict(trace=tag + "03", label=label, n=len(group), gt100=sum(x > 100 * MS for x in dur),
                   total_ms=round(sum(dur) / MS, 3), p95_ms=round(dur[math.ceil(.95 * len(dur)) - 1] / MS, 3),
                   max_ms=round(dur[-1] / MS, 3))
        out["coverage_pct"] = round(100 * sum(r["covered"] for r in group) / sum(dur), 3)
        assert peak["covered"] == peak["dur"]
        for key in ("cpu", "runnable", "sleeping"):
            out[key + "_pct"] = round(100 * sum(r[key] for r in group) / sum(dur), 2)
            out["peak_" + key + "_ms"] = round(peak[key] / MS, 3)
        yield out


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path, default=ROOT / "artifacts/nonblocking-1224/perf")
    parser.add_argument("--processor", type=Path, default=ROOT / "artifacts/flow-1224/tp.exe")
    parser.add_argument("--output", type=Path, default=HERE)
    parser.add_argument("--flights-only", action="store_true")
    args = parser.parse_args()
    os_samples = list(csv.DictReader(read(args.archive / "reboot.csv").splitlines()))
    flights, markers = {}, []
    for ref in csv.DictReader(read(REF / "metrics.csv").splitlines()):
        flights[ref["case"]], marker = flight(args.archive, os_samples, ref)
        markers.append(marker)
    rows = [distribution(k, v) for k, v in flights.items()]
    for name, tags in [("N+M", "NM"), ("R+S+F", "RSF"), ("retained", "NMRSF"), ("all", flights)]:
        rows.append(distribution(name, [f for k in tags for f in flights[k]]))
    args.output.mkdir(exist_ok=True, parents=True)
    write(args.output, "intervals.csv", rows)
    write(args.output, "markers.csv", markers)
    if not args.flights_only:
        write(args.output, "work.csv", [r for k in "DEC" for r in workload(k, args.archive, args.processor)])
        write(args.output, "wait.csv", [r for k in "DEC" for r in trace(k, args.archive, args.processor)])


if __name__ == "__main__":
    main()
