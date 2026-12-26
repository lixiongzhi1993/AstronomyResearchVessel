"""Summarize the early A/C near-Earth traces. Requires Perfetto trace_processor_shell."""
from pathlib import Path
import csv
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SOURCE = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "artifacts/adaptive-1224"
TOOL = Path(sys.argv[2]) if len(sys.argv) > 2 else ROOT / "artifacts/flow-1224/tp.exe"
SQL = HERE.parent / "performance-audit-1224"


def query(tag, sql, file):
    path = SOURCE / file
    if "--reuse" not in sys.argv:
        trace = SOURCE / "perf" / tag / (tag + "03.pftrace")
        with path.open("wb") as sink:
            subprocess.run([TOOL, "-q", SQL / (sql + ".sql"), trace], stdout=sink, check=True)
    with path.open(encoding="utf-8-sig") as stream:
        return list(csv.DictReader(stream))


with (HERE / "trace.csv").open("w", encoding="utf-8", newline="") as sink:
    writer = csv.writer(sink, lineterminator="\n")
    writer.writerow(["case", "slice", "n", "ge50", "peak_wall_ms", "peak_running_ms",
                     "peak_runnable_ms", "peak_sleeping_ms", "ge50_sleep_pct"])
    for case in "AC":
        waits = query(case, "wait", case + "03-w.csv")
        spans = query(case, "work", case + "03-s.csv")
        for name in ("endFrame", "ST/systemCruise", "ST/skyProxy", "ST/proxyUpload", "ST/orbitCommit"):
            frames = ([r for r in waits if r["role"] == "app"] if name == "endFrame"
                      else [r for r in spans if r["label"] == name])
            assert all(r["dur"] == r["covered"] for r in frames)
            slow = [r for r in frames if int(r["dur"]) >= 50_000_000]
            peak = max(frames, key=lambda r: int(r["dur"]))
            sleep = sum(int(r["sleeping"]) for r in slow)
            total = sum(int(r["dur"]) for r in slow)
            writer.writerow([case + "03", name, len(frames), len(slow),
                             *(round(int(peak[k]) / 1e6, 3) for k in
                               ("dur", "running" if name == "endFrame" else "cpu", "runnable", "sleeping")),
                             round(100 * sleep / total, 2) if total else ""])
