"""Cold entry regression on an isolated PICO emulator. Requires a debug APK."""

import argparse
import csv
import os
import re
import subprocess
import time
import urllib.request
from pathlib import Path

PKG = "com.spacetraveler"
parser = argparse.ArgumentParser()
parser.add_argument("output", type=Path)
parser.add_argument("--adb", default="adb")
parser.add_argument("--serial", required=True)
parser.add_argument("--rounds", type=int, default=10)
parser.add_argument("--port", type=int, default=18766)
args = parser.parse_args()
if not re.fullmatch(r"emulator-\d+", args.serial) or args.rounds < 1:
    parser.error("Use an isolated emulator and at least one pair of launches")
adb = [args.adb, "-s", args.serial]


def run(*cmd):
    return subprocess.check_output(
        adb + list(cmd), encoding="utf8", errors="replace", timeout=25
    ).strip()


def status():
    try:
        with client.open(
            f"http://127.0.0.1:{args.port}/cmd?c=status", timeout=6
        ) as resp:
            return resp.read().decode()
    except OSError as error:
        return str(error)


def events():
    return run(
        "logcat", "-b", "events", "-d", "-v", "epoch", "am_anr:I", "am_crash:I", "*:S"
    )


def launch(name, extra, first):
    run("shell", "am", "force-stop", PKG)
    before = set(events().splitlines())
    path = args.output / (name + ".log")
    with path.open("wb") as log:
        capture = subprocess.Popen(
            adb
            + [
                "logcat",
                "-T",
                "1",
                "-v",
                "epoch",
                "SpaceTraveler:I",
                "EARTH-DEM-TEX:I",
                "EARTH-ALBEDO-TEX:I",
                "AndroidRuntime:E",
                "ActivityManager:W",
                "*:S",
            ],
            stdout=log,
        )
        try:
            time.sleep(0.25)
            start = time.monotonic()
            run(
                "shell",
                "am",
                "start",
                "-n",
                PKG + "/.platform.LaunchActivity",
                "--ez",
                PKG + ".extra." + extra,
                "true",
            )
            response = ""
            while time.monotonic() - start < 100:
                time.sleep(1)
                data = path.read_text(encoding="utf8", errors="replace")
                if "FATAL EXCEPTION" in data:
                    break
                if "反照率贴图已绑" in data and (
                    extra == "OPEN_STAGE" or "揭幕完成" in data
                ):
                    response = status()
                    if "档位=" in response:
                        break
            elapsed = round(time.monotonic() - start, 2)
            (args.output / (name + ".txt")).write_text(response, encoding="utf8")
            time.sleep(4)
            if first and "档位=" in response:
                # Sample the same visual stage across launches. This wait is outside
                # until_bound_status_s. During a long bake keep the actual fallback.
                limit = time.monotonic() + 45
                while time.monotonic() < limit:
                    if "HD4K bound 地球" in path.read_text(
                        encoding="utf8", errors="replace"
                    ):
                        time.sleep(1)
                        break
                    time.sleep(1)
                subprocess.run(
                    [
                        "python",
                        "tools/emulator/shot.py",
                        str(args.output / (name + ".png")),
                        "--burst",
                        "4",
                        "--burst-dir",
                        str(args.output / (name + "-burst")),
                    ],
                    env={
                        **os.environ,
                        "ANDROID_SERIAL": args.serial,
                        "PATH": str(Path(args.adb).resolve().parent)
                        + os.pathsep
                        + os.environ["PATH"],
                    },
                    timeout=60,
                    check=False,
                )
        finally:
            capture.terminate()
            capture.wait(timeout=5)
    data = path.read_text(encoding="utf8", errors="replace")
    new = [s for s in events().splitlines() if PKG in s and s not in before]
    (args.output / (name + ".events")).write_text("\n".join(new), encoding="utf8")
    frames = re.findall(r"FRAME: 间隔=(\d+) ms 帧体=(\d+) ms", data)
    sky = re.findall(r"MILKYWAY: 贴图已注册 .*? (\d+x\d+) 线程=(\S+)", data)
    earth = re.findall(
        r"EARTH-(DEM|ALBEDO)-TEX: 贴图已建件 2048×1024 注册=(\d+)ms 线程=EarthTexture",
        data,
    )
    binds = [
        "DEM 贴图已绑",
        "DEM 预览贴图已绑",
        "DEM 四向邻域贴图已绑",
        "反照率贴图已绑",
    ]
    return {
        "case": name,
        "entry": extra,
        "until_bound_status_s": elapsed,
        "status_ok": int("档位=" in response),
        "sky_count": len(sky),
        "sky_size": sky[0][0] if sky else "",
        "sky_worker": sky[0][1] if sky else "",
        "earth_count": len(earth),
        "dem_ms": dict(earth).get("DEM", ""),
        "albedo_ms": dict(earth).get("ALBEDO", ""),
        "bind_groups": sum(s in data for s in binds),
        "intro_done": int("揭幕完成 ready=true" in data),
        "anr": sum("am_anr" in s for s in new),
        "crash": sum("am_crash" in s for s in new),
        "sampled_max_body_ms": max((int(b) for _, b in frames), default=0),
        "sampled_max_interval_ms": max((int(a) for a, _ in frames), default=0),
    }


if "pico" not in run("shell", "getprop", "ro.product.device").lower():
    parser.error("Expected PICO")
args.output.mkdir(parents=True, exist_ok=False)
client = urllib.request.build_opener(urllib.request.ProxyHandler({}))
run("forward", f"tcp:{args.port}", "tcp:8766")
failed = []
with (args.output / "cold.csv").open("w", encoding="utf8", newline="") as output:
    writer = None
    for number in range(1, args.rounds + 1):
        for prefix, extra in (("D", "OPEN_STAGE"), ("I", "TEST_INTRO")):
            row = launch(f"{prefix}{number:02}", extra, number == 1)
            if writer is None:
                writer = csv.DictWriter(output, fieldnames=list(row))
                writer.writeheader()
            writer.writerow(row)
            output.flush()
            print(time.strftime("%X"), row, flush=True)
            if (
                row["anr"]
                or row["crash"]
                or not row["status_ok"]
                or row["sky_count"] != 1
                or row["sky_worker"] == "main"
                or row["earth_count"] != 2
                or row["bind_groups"] != 4
                or not row["dem_ms"]
                or not row["albedo_ms"]
                or (prefix == "I" and not row["intro_done"])
            ):
                failed.append(row["case"])
if failed:
    raise SystemExit(f"Inspect failing entries {failed}")
