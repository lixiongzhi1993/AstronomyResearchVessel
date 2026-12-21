"""Replay QA cases only on an explicitly chosen, isolated PICO emulator."""

import argparse
import json
import os
import re
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ap = argparse.ArgumentParser()
ap.add_argument("cases", type=Path)
ap.add_argument("output", type=Path)
ap.add_argument("--serial", required=True)
ap.add_argument("--intro", action="store_true", help="Run the actual launch sequence and press Enter via TEST_INTRO")
ap.add_argument("--adb", default="adb")
ap.add_argument("--port", type=int, default=18766)
a = ap.parse_args()
if not re.fullmatch("emulator-[0-9]+", a.serial):
    raise SystemExit("Use an isolated emulator only")
a.output.mkdir(exist_ok=False, parents=True)
adb = [a.adb, "-s", a.serial]


def run(*args):
    return subprocess.check_output(
        adb + list(args), encoding="utf8", errors="replace", timeout=25
    ).strip()


if "pico" not in run("shell", "getprop", "ro.product.device").lower():
    raise SystemExit("Expected PICO")
pkg = "com.spacetraveler"
run("forward", "tcp:" + str(a.port), "tcp:8766")
log = (a.output / "log.txt").open("wb")
capture = subprocess.Popen(
    adb
    + [
        "logcat",
        "-v",
        "epoch",
        "-T",
        "1",
        "QAIntervals:I",
        "QAWindow:I",
        "SpaceTraveler:I",
        "AndroidRuntime:E",
        "ActivityManager:W",
        "libc:F",
        "art:I",
        "com.spacetraveler:I",
        "*:S",
    ],
    stdout=log,
)
raw = (a.output / "responses.jsonl").open("w", encoding="utf8")
urllib.request.install_opener(
    urllib.request.build_opener(urllib.request.ProxyHandler({}))
)


def command(c):
    start = time.monotonic()
    try:
        with urllib.request.urlopen(
            f"http://127.0.0.1:{a.port}/cmd?c=" + urllib.parse.quote(c), timeout=12
        ) as r:
            code = r.status
            txt = r.read().decode()
    except urllib.error.HTTPError as e:
        code, txt = e.code, e.read().decode()
    except OSError as e:
        code, txt = 0, str(e)
    raw.write(
        json.dumps(
            [case, c, code, round(time.monotonic() - start, 3), txt], ensure_ascii=False
        )
        + "\n"
    )
    raw.flush()
    if not code or code >= 400:
        print(case, c, code, txt[:120], flush=True)
    return txt


def mark(label):
    run("shell", "log", "-t", "QAWindow", label)


def start():
    run("shell", "am", "force-stop", pkg)
    run(
        "shell",
        "am",
        "start",
        "-n",
        pkg + "/.platform.LaunchActivity",
        "--ez",
        pkg + (".extra.TEST_INTRO" if a.intro else ".extra.OPEN_STAGE"),
        "true",
    )
    time.sleep(13)
    for _ in range(20):
        if "档位=" in command("status"):
            break
        time.sleep(2)
    else:
        raise RuntimeError("stage not available")
    time.sleep(4)


try:
    for line in a.cases.read_text(encoding="utf-8-sig").splitlines():
        if not line or line.startswith("#"):
            continue
        case, title, cmds = line.split("|", 2)
        print(time.strftime("%X"), case, title, flush=True)
        mark("begin_" + case)
        for c in cmds.split(";"):
            if re.fullmatch(r"[0-9.]+", c):
                time.sleep(float(c))
            elif c == "restart":
                start()
            elif c in ["dock", "finish"]:
                for i in range(38 if c == "dock" else 125):
                    time.sleep(2 if c == "dock" else 5)
                    s = command("landing status" if c == "dock" else "route status")
                    if ("DOCKED" if c == "dock" else "运行=false") in s:
                        break
                else:
                    print(case, c, "timeout; verify final state", flush=True)
            elif c == "shot":
                subprocess.run(
                    [
                        "python",
                        "tools/emulator/shot.py",
                        str(a.output / (case + ".png")),
                        "--burst",
                        "3",
                    ],
                    env=dict(os.environ, ANDROID_SERIAL=a.serial),
                    check=True,
                    timeout=50,
                )
            else:
                command(c)
        mark("end_" + case)
    time.sleep(3)
finally:
    capture.terminate()
    capture.wait(timeout=8)
    log.close()
    raw.close()
