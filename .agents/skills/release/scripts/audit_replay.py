"""Read-only cross-check of SpaceTraveler QA windows and command receipts.

Usage: python -X utf8 audit_replay.py SUITE_DIR RUN_DIR > coverage.csv
Exit 0 means receipts present, 1 means review needed. Never certifies a Release.
"""

import argparse
import csv
import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path


BATCHES = {"clean": "cases", "profile": "profile", "retest": "retest",
           "control": "control", "unmodified": "unmodified"}
POLL = {"restart": "status", "dock": "landing status", "finish": "route status"}
ALERTS = re.compile(r"FATAL EXCEPTION|Fatal signal|ANR in com\.spacetraveler|NO_ENTRY")


def review(suite, run, batch, source):
    folder = run / batch
    marks = defaultdict(list)
    replies = defaultdict(list)
    alerts = defaultdict(Counter)
    current = None
    log = folder / "log.txt"
    if log.is_file():
        with log.open(encoding="utf-8", errors="replace") as stream:
            for line in stream:
                match = re.search(r" QAWindow: (begin|end)_(\S+)", line)
                if match:
                    marks[match[2]].append(match[1])
                    current = match[2] if match[1] == "begin" else None
                alert = ALERTS.search(line)
                if alert:
                    alerts[current][alert[0]] += 1
    raw = folder / "responses.jsonl"
    if raw.is_file():
        with raw.open(encoding="utf-8") as stream:
            for n, line in enumerate(stream, 1):
                try:
                    case, command, code, _, reply = json.loads(line)
                except (ValueError, TypeError) as exc:
                    raise ValueError(f"{raw}:{n}: incomplete receipt") from exc
                replies[case].append((command, code, reply))
    seen = set()
    for line in (suite / (source + ".txt")).read_text(encoding="utf-8-sig").splitlines():
        if not line or line.startswith("#"):
            continue
        case, name, commands = line.split("|", 2)
        if not case or case in seen:
            raise ValueError(f"{source}: duplicate or empty case ID {case!r}")
        seen.add(case)
        issues = []
        if marks[case] != ["begin", "end"]:
            issues.append("window missing/interrupted/duplicate")
        issues.extend(f"{alert} x{n}" for alert, n in alerts[case].items())
        pending = Counter()
        for command in commands.split(";"):
            if command == "shot":
                shot = folder / (case + ".png")
                if not shot.is_file() or not shot.stat().st_size:
                    issues.append("missing screenshot")
            elif not re.fullmatch(r"[0-9.]+", command):
                pending[POLL.get(command, command)] += 1
        rows = replies[case]
        pending.subtract(command for command, _, _ in rows)
        if +pending:
            issues.append("missing " + ", ".join((+pending).elements()))
        errors = sum(code != 200 for _, code, _ in rows)
        queued = sum("已排队" in reply for _, _, reply in rows)
        if errors or queued:
            issues.append("check retries, rejection or execution log")
        for token, expected in (("dock", "DOCKED"), ("finish", "运行=false"),
                                ("restart", "档位=")):
            if token in commands.split(";") and not any(
                cmd == POLL[token] and code == 200 and expected in reply
                for cmd, code, reply in rows
            ):
                issues.append(f"check {token} timeout")
        yield [batch, case, name, len(rows), errors, queued,
               "REVIEW" if issues else "RECORDED", " | ".join(issues)]
    if not seen:
        raise ValueError(f"empty suite: {source}")
    for case in sorted((marks.keys() | replies.keys()) - seen):
        yield [batch, case, "", len(replies[case]), "", "", "REVIEW", "unexpected case"]
    if alerts[None]:
        notes = " | ".join(f"{alert} x{n}" for alert, n in alerts[None].items())
        yield [batch, "-", "outside windows", 0, "", "", "REVIEW", notes]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("suite", type=Path)
    parser.add_argument("run", type=Path)
    args = parser.parse_args()
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(["batch", "id", "scenario", "receipts", "errors", "queued",
                     "coverage", "notes"])
    counts = Counter()
    for batch, source in BATCHES.items():
        for row in review(args.suite, args.run, batch, source):
            writer.writerow(row)
            counts[row[6]] += 1
    print(f"Recorded {counts['RECORDED']}, review {counts['REVIEW']}. "
          "Check actual outcomes and the original APK separately.", file=sys.stderr)
    return int(bool(counts["REVIEW"]))


if __name__ == "__main__":
    sys.exit(main())
