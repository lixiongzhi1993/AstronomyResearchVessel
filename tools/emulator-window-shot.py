"""【已废弃】抓模拟器窗口当截图 —— 会拿到白屏，不要再新写代码调它。

2026-11-04 实测：宿主 `ImageGrab` / `CopyFromScreen` 抓 PICO Emulator 窗口得到的是
**近白图**（均值 243/255、方差 27），因为窗口画面在 GPU 合成层里，抓不到。

正确做法见 [`.cursor/skills/emulator-screenshot/SKILL.md`](../../.cursor/skills/emulator-screenshot/SKILL.md)：

    python tools/emulator/shot.py out.png                  # adb screencap（默认）
    python tools/emulator/shot.py out.png --method window   # 确实需要窗口时才用 PrintWindow

本文件只保留成一层转发，避免历史脚本/文档里的旧路径直接失效。
"""

import pathlib
import subprocess
import sys


def main() -> int:
    """把旧的调用方式（<输出> [张数] [间隔]）翻译成 `shot.py` 的一次调用。"""
    output = sys.argv[1] if len(sys.argv) > 1 else ".tmp-shots/emulator.png"
    repository_root = pathlib.Path(__file__).resolve().parents[1]
    command = [
        sys.executable,
        str(repository_root / "tools" / "emulator" / "shot.py"),
        output,
        "--method",
        "window",
    ]
    print("⚠ tools/emulator-window-shot.py 已废弃，转发到 tools/emulator/shot.py --method window")
    return subprocess.run(command, check=False).returncode


if __name__ == "__main__":
    raise SystemExit(main())
