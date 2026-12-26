"""Aggregate thread-state intersections from trace.sql over each case 12."""
import csv
import math
from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent
DATA = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE.parents[2] / "artifacts/curtain-1225"
DEST = Path(sys.argv[2]) if len(sys.argv) > 2 else HERE
TAGS = sys.argv[3] if len(sys.argv) > 3 else "ADGKNTUYZJV"
TP = Path(sys.argv[4]) if len(sys.argv) > 4 else DATA.parent / "flow-1224/tp.exe"


def load(tag):
    cache = DATA / (tag + "-s.csv")
    if not cache.exists() or cache.stat().st_mtime < (HERE / "trace.sql").stat().st_mtime:
        trace = DATA / "perf" / tag / (tag + "12.pftrace")
        run = subprocess.run([TP, "-q", HERE / "trace.sql", trace], stdout=subprocess.PIPE, check=True)
        cache.write_bytes(run.stdout)
    with cache.open(encoding="utf-8-sig") as source:
        rows = list(csv.DictReader(source))
    for row in rows:
        for column in ["ts", "dur", "cpu", "runnable", "sleeping", "covered"]:
            row[column] = int(row[column])
        if row["dur"] >= 8_000_000:
            assert row["covered"] == row["dur"], (tag, row)
    return rows


def pct(numbers, percentile):
    return round(sorted(numbers)[math.ceil(percentile * len(numbers)) - 1] / 1e6, 3)


def export(name, data):
    with (DEST / name).open("w", encoding="utf-8", newline="") as out:
        writer = csv.DictWriter(out, fieldnames=data[0], lineterminator="\n")
        writer.writeheader()
        writer.writerows(data)


summary, handoffs = [], []
for tag in TAGS:
    events = load(tag)
    for name, who in sorted({(r["name"], r["who"]) for r in events}):
        group = [r for r in events if r["name"] == name and r["who"] == who]
        peak = max(group, key=lambda r: r["dur"])
        wall = [g["dur"] for g in group]
        slow = [r for r in group if r["dur"] >= 8_000_000]
        total = sum(r["dur"] for r in slow)
        summary.append(dict(case=tag, name=name, thread=who, count=len(group), ge8=len(slow),
                            gt50=sum(n > 50_000_000 for n in wall),
                            mean=round(sum(wall) / (1e6 * len(wall)), 3),
                            p99=pct(wall, .99), peak=pct(wall, 1),
                            peak_cpu=round(peak["cpu"]/1e6, 3) if slow else "",
                            peak_wait_S=round(peak["sleeping"]/1e6, 3) if slow else "",
                            peak_runnable=round(peak["runnable"]/1e6, 3) if slow else "",
                            ge8_sleep_pct=round(sum(r["sleeping"] for r in slow)*100/total, 2) if slow else ""))
    # At most one request. Each successful publication must follow the most recent completed write.
    reads, starts, delay = [], [], []
    for event in events:
        if event["name"] == "ST/prepare/Curtain":
            starts.append(event)
        if event["name"] == "ST/publish/Curtain":
            candidate = starts[-1]
            assert candidate["ts"] + candidate["dur"] <= event["ts"]
            delay.append(event["ts"] - candidate["ts"])
            reads.append(candidate["ts"])
    if not starts:
        assert tag in "ADZ"
        continue
    assert reads and len(set(reads)) == len(reads)
    handoffs.append(dict(case=tag, preparations=len(starts), first_work_ms=round(starts[0]["dur"]/1e6, 3),
                         published=len(reads), first_bind_ms=round((reads[0]+delay[0]-starts[0]["ts"])/1e6, 3),
                         lag_p50=pct(delay, .5), lag_p95=pct(delay, .95), lag_max=pct(delay, 1)))
export("trace-summary.csv", summary)
export("handoffs.csv", handoffs)
