"""Extract main stage frames. Compare an interval to the body of the preceding callback."""

import csv
import math
import statistics as st
import sys
from collections import Counter, defaultdict
from pathlib import Path


def parse(path):
    marks = {}
    rows = {}
    for line in (
        (path / "log.txt").read_text(encoding="utf8", errors="replace").splitlines()
    ):
        if " QAWindow: " in line:
            key = line.split()[-1]
            assert key not in marks
            marks[key] = float(line.split()[0]) * 1000
        if " QAIntervals: " not in line:
            continue
        pid = int(line.split()[1])
        for x in line.split(" QAIntervals: ")[1].strip(";").split(";"):
            d = x.split(",")
            seq, wall, frame, dt, start, body = map(int, d[:6])
            slices = {
                k.removeprefix("ST/"): int(v) / 1e6
                for k, v in (q.split("=") for q in d[6:])
            }
            assert (pid, seq) not in rows
            rows[pid, seq] = (wall, frame, dt, start, body, slices)
    zones = [
        (k[6:], v, marks["end_" + k[6:]])
        for k, v in marks.items()
        if k.startswith("begin_") and "end_" + k[6:] in marks
    ]
    gaps = 0
    for (pid, i), (wall, f, d, start, body, slices) in rows.items():
        if not d:
            continue
        if (pid, i - 1) not in rows:
            gaps += 1
            continue
        _w0, f0, _, s0, b0, sec = rows[pid, i - 1]
        if f - f0 != d or d <= 0:
            continue
        # Estimate wall time of each frame timestamp. Keep only intervals fully inside one marked case.
        e = wall - (start + body - f) / 1e6
        t = e - d / 1e6
        for case, lo, hi in zones:
            if t >= lo and e < hi:
                yield [
                    case,
                    pid,
                    i,
                    wall,
                    d / 1e6,
                    b0 / 1e6,
                    (start - s0) / 1e6,
                    (start - s0 - b0) / 1e6,
                    sec,
                ]
                break
    print(
        path.name,
        "rows",
        len(rows),
        "unpaired samples",
        gaps,
        "pid ranges",
        Counter(k[0] for k in rows),
    )


def metrics(rows):
    d = sorted(x[4] for x in rows)
    b = sorted(x[5] for x in rows)
    n = len(d)

    def p(v, q):
        return v[math.ceil(q * n) - 1]

    def low(q):
        return 1000 / st.mean(d[-math.ceil(q * n) :]) if n * q >= 1 else None

    slow = [x for x in rows if x[4] > 20]
    heavy = [x for x in slow if x[5] > 20]
    lead = Counter()
    for x in heavy:
        # Rank the largest non-wrapper slice independently of the total.
        s = {
            k: v
            for k, v in x[-1].items()
            if k
            not in {"systemCruise", "cruiseSkyUpdate", "starDustBake", "starDustSwap"}
        }
        k = max(s, key=s.get, default="other")
        lead[k if s.get(k, 0) > x[5] * 0.25 else "mixed"] += 1
    return [
        n,
        sum(d) / 1000,
        1000 / st.mean(d),
        low(0.01),
        low(0.001),
        p(d, 0.5),
        p(d, 0.95),
        p(d, 0.99),
        max(d),
        len(slow),
        100 * len(slow) / n,
        sum(i > 50 for i in d),
        sum(i > 100 for i in d),
        st.mean(b),
        p(b, 0.95),
        max(b),
        len(heavy),
        sum(x[7] > 20 for x in slow),
        " ".join(f"{k}={v}" for k, v in lead.most_common(4)),
    ]


if __name__ == "__main__":
    out = Path(sys.argv[1])
    out.mkdir(exist_ok=True, parents=True)
    groups = defaultdict(list)
    with (out / "frames.csv").open("w", encoding="utf-8", newline="") as file:
        cw = csv.writer(file)
        cw.writerow(
            [
                "case",
                "pid",
                "seq",
                "wallEndMs",
                "intervalMs",
                "priorBodyMs",
                "callbackDeltaMs",
                "outsidePriorBodyMs",
                "priorSlicesMs",
            ]
        )
        for path in sys.argv[2:]:
            for row in parse(Path(path)):
                groups[row[0]].append(row)
                cw.writerow(
                    row[:4]
                    + [round(x, 5) for x in row[4:8]]
                    + [" ".join(f"{k}={v:.2f}" for k, v in row[-1].items())]
                )
    with (out / "stats.csv").open("w", encoding="utf8", newline="") as file:
        cw = csv.writer(file)
        cw.writerow(
            [
                "case",
                "n",
                "seconds",
                "avgFPS",
                "low1FPS",
                "low0.1FPS",
                "p50ms",
                "p95ms",
                "p99ms",
                "maxMs",
                "nOver20",
                "pctOver20",
                "nOver50",
                "nOver100",
                "priorBodyAvgMs",
                "priorBodyP95Ms",
                "priorBodyMaxMs",
                "nSlowPriorBodyOver20",
                "nSlowGapOver20",
                "dominantSlices",
            ]
        )
        for k, r in groups.items():
            cw.writerow(
                [k] + [round(x, 3) if isinstance(x, float) else x for x in metrics(r)]
            )
