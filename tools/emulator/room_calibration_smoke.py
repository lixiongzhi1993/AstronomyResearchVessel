"""Run against an idle, populated PICO AVD. See ADR-0035 for setup and physical test limits."""
import argparse
import re
import subprocess
import time
import urllib.parse
import urllib.request


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--repeat", type=int, default=10)
    args = parser.parse_args()
    require(args.serial.startswith("emulator-") and args.repeat > 0, "Use a test AVD and a positive count")

    def adb(*items):
        return subprocess.check_output(["adb", "-s", args.serial, *items], timeout=15).decode("utf8").strip()

    def command(name):
        url = f"http://127.0.0.1:{port}/cmd?" + urllib.parse.urlencode({"c": name}, quote_via=urllib.parse.quote)
        with urllib.request.urlopen(url, timeout=10) as response:
            result = response.read().decode("utf8")
        require(result.startswith("ok:"), name + " rejected")
        return result

    def match(name, pattern):
        found = re.search(pattern, command(name))
        require(found, "Missing fixture or changed diagnostic for " + name)
        return found[0]

    def snapshot():
        match("room status", r"相位=READY")
        hashes = adb("shell", "run-as", "com.spacetraveler", "sha256sum", *(
            "shared_prefs/" + key + ".xml" for key in
            ["cabin_layout", "cabin_head_poses_v1", "cabin_room_reference_v1", "porthole_layout"]))
        return {
            "windows": match("porthole list", r"#.*REAL.*"),
            "tablet": match("tablet status", r"背板=显示中.*位置=.*四元数=\([^)]+\)"),
            "music": match("music info", r"center=\([^)]+\)"),
            "perch": match("bird perch", r"栖位 \([^)]+\)"),
            "chart": match("chart status", r"球壳实体=可见"),
            "preferences": hashes,
        }

    def logs():
        return adb("logcat", "-d", "--pid", pid, "-s", "SpaceTraveler:I")

    def calibrate(manual=False):
        reason = "manual" if manual else "debug-recenter"
        request = f"request={reason} "
        previous = logs().count(request)
        command("room calibrate" if manual else "recenter")
        deadline = time.monotonic() + 8
        while time.monotonic() < deadline:
            time.sleep(.25)
            log = logs()
            if log.count(request) <= previous:
                continue
            tail = log.rsplit(request, 1)[-1]
            require("keepLast=true" not in tail, "Localization timeout")
            if "stable=3" in tail and ("controls recalled" in tail or manual):
                require("applied=false" in tail, "Unexpected motion in a stationary AVD")
                if manual:
                    require("controls recalled" not in tail, "Manual check moved controls")
                return
        raise RuntimeError("No completed calibration for " + reason)

    pid = adb("shell", "pidof", "com.spacetraveler")
    port = adb("forward", "tcp:0", "tcp:8766")
    try:
        before = snapshot()
        ship = match("nav status", r"位置=\([^)]+\)")
        calibrate(manual=True)
        require(ship == match("nav status", r"位置=\([^)]+\)"), "Manual check moved the ship")
        for _ in range(args.repeat):
            calibrate()
        match("nav status", r"锚点模型\(GLB\)=显示")
        time.sleep(1.5)
        after = snapshot()
        for key in before:
            require(before[key] == after[key], key + " changed")
        print(f"PASS manual + {args.repeat} recalls, five fixed objects and four preference files stable")
    finally:
        adb("forward", "--remove", "tcp:" + port)


if __name__ == "__main__":
    main()
