"""Read HUD-5 over a trusted LAN or analyse a downloaded performance.jsonl."""

import argparse
import getpass
import http.client
import json
import math
import os
from pathlib import Path
import shutil
import sys
import tempfile


def summarize(path):
    """Report each stage session separately, including full-log Low values."""
    sessions = {}
    with path.open(encoding="utf-8") as stream:
        for line_number, line in enumerate(stream, 1):
            try:
                row = json.loads(line)
            except json.JSONDecodeError:
                print(f"Skipping incomplete line {line_number}", file=sys.stderr)
                continue
            if row["version"] != 1:
                raise ValueError("Unsupported telemetry version")
            key = (row["session"], row["stage"])
            intervals, worst, last, gaps = sessions.get(key, ([], None, 0, 0))
            batch = row["samples_ns"]
            gaps += row["frames"] - last - len(batch)
            for end_ns, dt_ns, body_ns in batch:
                intervals.append(dt_ns)
                worst = max(worst or (0, 0, 0), (dt_ns, end_ns, body_ns))
            sessions[key] = intervals, worst, row["frames"], gaps

    for (session, stage), (intervals, worst, _, gaps) in sessions.items():
        intervals.sort()
        count = len(intervals)
        if not count:
            continue

        def low(divisor):
            if count < divisor:
                return None
            take = math.ceil(count / divisor)
            return round(1e9 * take / sum(intervals[-take:]), 2)

        yield {
            "session": session,
            "stage": stage,
            "frames": count,
            "missing_frames": gaps,
            "seconds": round(sum(intervals) / 1e9, 3),
            "avg_fps": round(1e9 * count / sum(intervals), 2),
            "low_1": low(100),
            "low_01": low(1000),
            "p95_ms": intervals[math.ceil(0.95 * count) - 1] / 1e6,
            "p99_ms": intervals[math.ceil(0.99 * count) - 1] / 1e6,
            "over_50ms": sum(x > 50_000_000 for x in intervals),
            "over_100ms": sum(x > 100_000_000 for x in intervals),
            "worst_ms": worst[0] / 1e6,
            "worst_end_ns": worst[1],
            "worst_previous_body_ms": worst[2] / 1e6,
        }


def fetch(address, destination):
    """Direct HTTP connection, with no proxy, credential in URL or redirects."""
    code = os.getenv("SPACETRAVELER_PERF_CODE") or getpass.getpass("HUD-5 access code: ")
    connection = http.client.HTTPConnection(address, timeout=30)
    try:
        path = "/v1/log" if destination else "/v1/status"
        connection.request("GET", path, headers={"Authorization": f"Bearer {code.strip()}"})
        response = connection.getresponse()
        if response.status != 200:
            raise ValueError(f"HTTP {response.status} {response.reason}")
        if not destination:
            print(json.dumps(json.load(response), indent=2))
            return
        size = int(response.getheader("Content-Length"))
        if size == 0:
            raise ValueError("No complete samples yet")
        with tempfile.NamedTemporaryFile(dir=destination.parent, delete=False) as temp:
            try:
                shutil.copyfileobj(response, temp)
                if temp.tell() != size:
                    raise ValueError("Incomplete download")
                temp.close()
                Path(temp.name).replace(destination)
            finally:
                temp.close()
                Path(temp.name).unlink(missing_ok=True)
    finally:
        connection.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--address", help="Device IP:port shown in Other settings")
    source.add_argument("--file", type=Path, help="Previously downloaded JSONL")
    parser.add_argument("--save", type=Path, help="Download and analyse instead of reading status")
    args = parser.parse_args()
    if args.file and args.save:
        parser.error("--save requires --address")
    if args.address:
        fetch(args.address, args.save)
    path = args.file or args.save
    if path:
        for report in summarize(path):
            print(json.dumps(report, indent=2))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, http.client.HTTPException) as error:
        sys.exit(str(error))
