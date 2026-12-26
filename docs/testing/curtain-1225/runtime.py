"""Overlap >=50 ms app endFrame slices with runtime scheduler states. No CPU waits are inferred from overlap."""
import csv
from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent
DATA = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE.parents[2] / "artifacts/curtain-1225"
DEST = Path(sys.argv[2]) if len(sys.argv) > 2 else HERE
TAGS = sys.argv[3] if len(sys.argv) > 3 else "ADGKNTUYZJV"
SQL = HERE.parent / "performance-audit-1224/wait.sql"
TP = Path(sys.argv[4]) if len(sys.argv) > 4 else DATA.parent / "flow-1224/tp.exe"

rows = []
for case in TAGS:
    fname = DATA / (case + "-runtime.csv")
    if not fname.exists() or fname.stat().st_mtime < SQL.stat().st_mtime:
        trace = DATA / "perf" / case / (case + "12.pftrace")
        run = subprocess.run([TP, "-q", SQL, trace], check=True, stdout=subprocess.PIPE)
        fname.write_bytes(run.stdout)
    with fname.open(encoding="utf-8-sig") as source:
        parts = [row for row in csv.DictReader(source) if int(row["dur"]) >= 50_000_000]
    for role in sorted({row["role"] for row in parts}):
        group = [row for row in parts if row["role"] == role]
        assert len({x["frame"] for x in group}) == len(group)
        if role == "app":
            assert all(x["dur"] == x["covered"] for x in group)
        def total(column):
            return sum(int(x[column]) for x in group)
        def percent(column):
            return round(100 * total(column) / total("covered"), 3)
        rows.append(dict(case=case, role=role, frames=len(group), duration_ms=round(total("dur")/1e6, 3),
                         covered=round(100 * total("covered")/total("dur"), 2),
                         running_pct=percent("running"), runnable_pct=percent("runnable"),
                         sleep_S_pct=percent("sleeping")))
with (DEST / "runtime.csv").open("w", newline="", encoding="utf-8") as dest:
    w = csv.DictWriter(dest, fieldnames=rows[0], lineterminator="\n")
    w.writeheader()
    w.writerows(rows)
