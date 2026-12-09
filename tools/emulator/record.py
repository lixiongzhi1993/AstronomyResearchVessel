"""PICO 模拟器屏幕录像：一条命令拿到「真的含空间画面」的 mp4。

## 它做什么

1. （默认）先收起挡视野的虚拟物件：2D 首页面板、模拟平板、HUD、房间沙盘（星图）；
   **导航球的球面线条（准星 / 逃逸圈 / 目标标记）默认保留** —— 录像正是验收它的场合
   （`--hide-nav` 才连它一起收，见 BUG-0162）；
2. 用 `adb shell screenrecord` 录一段（原生 2064×2208、H.264、8 Mbps）；
3. `adb pull` 到宿主、删掉设备侧文件、打印体积与时长；
4. 结束时恢复第 1 步收起的那些东西。

## 它**不**做什么

**不读视频帧、不解码、不做任何画面判断。** 这不是偷懒，是纪律：

- 录像的用途是**给开发人员看**，不是给 AI 下结论；
- 视频里空间层的帧率与真实观感无法从单帧统计量推出（KB C20 同理）；
- AI 看几帧就断言"画出来了 / 没画出来"是本项目反复踩过的误判源。

所以本文件**不 import PIL / numpy**，也不提供 `--analyze`。
需要单帧取证请用 `tools/emulator/shot.py`（那里有筛帧与 A/B 判据）。

## 用法

    python tools/emulator/record.py                          # 10 s -> .tmp-record/record.mp4
    python tools/emulator/record.py 30 out.mp4               # 30 s
    python tools/emulator/record.py 20 --keep-panels         # 不收起面板（对照用）
    python tools/emulator/record.py 20 --hide-nav            # 连导航球线条一起收（干净场景图用）
    python tools/emulator/record.py 15 --bit-rate 12M        # 提高码率

退出码：0 = 拿到非空 mp4；2 = 采集失败（设备未连上 / 录完是空文件）。

## 实测事实（2026-11-18）

- 输出尺寸与 `screencap` 一致（2064×2208），空间层与 2D 合成层一起进视频；
- 帧率约 12 fps（跟宿主渲染循环走，不是 60）；
- 单帧与 screencap 逐像素平均差约 3.3/255 —— 够看观感，不够做像素级回归。
"""

from __future__ import annotations

import argparse
import pathlib
import subprocess
import sys
import time

# 仓库内的 platform-tools（2026-11-10 起模拟器随仓库携带，新机器 PATH 上通常没有 adb）
_REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
_REPO_ADB = _REPO_ROOT / "docs" / "emulator" / "pico-sdk" / "platform-tools" / "adb.exe"
ADB = str(_REPO_ADB) if _REPO_ADB.exists() else "adb"

# 录音时长上限（秒）。180 s × 8 Mbps ≈ 180 MB，再长既占盘又超出"看一段操作"的用途。
MAX_DURATION_SECONDS = 180

# 码率默认 8 Mbps：模拟器原生 2064×2208、约 12 fps，8 Mbps 下星空噪点与文字都还清楚；
# 再低文字开始糊，再高只是给静态画面塞无用字节。
DEFAULT_BIT_RATE = "8M"

# 挡视野的虚拟物件（与 `shot.py` 的 `--hide-panels` 同一套理由）：
# 2D 首页面板悬在正前方约 1.5 m、模拟平板浮在眼前、HUD 挡窗心、沙盘占桌子一大块。
STARMAP_LAYERS = ("table", "ring", "dots", "shell", "ship")


def run_adb(arguments: list[str]) -> subprocess.CompletedProcess:
    """执行一条 adb 命令（不抛异常，错误由调用方判 returncode）。"""
    return subprocess.run([ADB, *arguments], check=False, capture_output=True, text=True)


def run_debug_command(repository_root: pathlib.Path, command: str) -> None:
    """走项目调试通道给应用发一条指令（收起 / 恢复面板）。失败不阻断录像。"""
    subprocess.run(
        [
            "powershell",
            "-NoProfile",
            "-File",
            str(repository_root / "tools" / "debug" / "send-command.ps1"),
            command,
        ],
        check=False,
        capture_output=True,
    )


def query_debug_command(repository_root: pathlib.Path, command: str) -> str:
    """发一条查询指令并**取回响应文本**（录制前读 `nav status` 用）。失败返回空串。"""
    result = subprocess.run(
        [
            "powershell",
            "-NoProfile",
            "-File",
            str(repository_root / "tools" / "debug" / "send-command.ps1"),
            command,
        ],
        check=False,
        capture_output=True,
    )
    return decode_console_output(result.stdout)


def decode_console_output(raw: bytes) -> str:
    """把 PowerShell 的输出解成文本。

    2026-11-21 实测：Windows PowerShell 的控制台编码与调试通道回包的 UTF-8 混在一起，
    `text=True` 按 GBK 解会抛 `UnicodeDecodeError`（调用方拿到 `None` 再抛 `TypeError`）。
    这里先试 UTF-8（调试通道本身是 UTF-8），再退 GBK（PS 自己的中文输出），
    两样都失败就替换坏字节 —— 录像流程不该因为一行中文读不出来就中断。

    @param raw 子进程的原始字节
    @return 解码后的文本；输入为空时返回空串
    """
    if not raw:
        return ""
    for codec in ("utf-8", "gbk"):
        try:
            return raw.decode(codec)
        except UnicodeDecodeError:
            continue
    return raw.decode("utf-8", errors="replace")


def hide_occluders(repository_root: pathlib.Path, keep_nav: bool) -> bool:
    """收起挡视野的四类虚拟物件；返回"录制前锚点模型是否被隐藏"（供恢复用）。"""
    # 先读一次导航球状态：锚点模型是**持久化设置**，录像不该永久改掉它（BUG-0162 根因 B）
    nav_status_before = query_debug_command(repository_root, "nav status")
    anchor_hidden_before = "锚点模型(GLB)=隐藏" in nav_status_before
    run_debug_command(repository_root, "panel hide")
    run_debug_command(repository_root, "tablet hide")
    run_debug_command(repository_root, "hud hide")
    # 2026-12-08 起 `hud hide` **只收四块面板**，不再连带球面线条（BUG-0301）。
    # 需要准星 / 逃逸圈时仍然显式开一次；要"干净场景"则显式关一次 —— 一个开关一个后果。
    run_debug_command(repository_root, "nav lines on" if keep_nav else "nav lines off")
    if keep_nav and anchor_hidden_before:
        run_debug_command(repository_root, "nav anchor show")
    for layer in STARMAP_LAYERS:
        run_debug_command(repository_root, f"starmap layer {layer} off")
    # 指令在下一帧执行，给平台一点时间完成收起（与 shot.py 同一取值）
    time.sleep(0.4)
    return anchor_hidden_before


def restore_occluders(repository_root: pathlib.Path, keep_nav: bool, anchor_hidden_before: bool) -> None:
    """恢复收起过的物件（与 [hide_occluders] 一一对应）。"""
    run_debug_command(repository_root, "panel show")
    run_debug_command(repository_root, "tablet show")
    # HUD 恢复成**展开态**：调试前若是收起态（只有图标），这里会把它展开。
    # 这是有意的取舍 —— 宁可多显示一块，也不要在录像里留一个"看不见读数"的坑。
    run_debug_command(repository_root, "hud show")
    # 线条开关无论在哪个分支改过都要还原（`nav lines auto` = 默认常显，不覆盖用户选择）
    run_debug_command(repository_root, "nav lines auto")
    if keep_nav and anchor_hidden_before:
        run_debug_command(repository_root, "nav anchor hide")
    for layer in STARMAP_LAYERS:
        run_debug_command(repository_root, f"starmap layer {layer} on")


def record(
    output: pathlib.Path,
    duration_seconds: int,
    bit_rate: str,
) -> int:
    """录一段并拉到宿主；返回退出码（0 = 成功）。"""
    remote = f"/sdcard/st-record-{int(time.time())}.mp4"
    # screenrecord 是**前台阻塞**命令，跑满 time-limit 才返回；给一点额外余量等设备落盘
    command = [
        "shell",
        "screenrecord",
        "--time-limit",
        str(duration_seconds),
        "--bit-rate",
        bit_rate,
        remote,
    ]
    print(f"录像中：{duration_seconds} s @ {bit_rate} -> 设备 {remote}")
    result = run_adb(command)
    if result.returncode != 0:
        print(f"失败：screenrecord 返回 {result.returncode}\n{result.stderr.strip()}", file=sys.stderr)
        run_adb(["shell", "rm", "-f", remote])
        return 2

    output.parent.mkdir(parents=True, exist_ok=True)
    pulled = subprocess.run(
        [ADB, "pull", remote, str(output)],
        check=False,
        capture_output=True,
        text=True,
    )
    # 无论拉取成功与否都清掉设备侧文件：空间有限，残留的几十 MB 会让下一次录不进去
    run_adb(["shell", "rm", "-f", remote])
    if pulled.returncode != 0:
        print(f"失败：adb pull 返回 {pulled.returncode}\n{pulled.stderr.strip()}", file=sys.stderr)
        return 2
    if not output.exists() or output.stat().st_size == 0:
        print("失败：拉回来的文件为空（先确认 adb devices 里模拟器在线）", file=sys.stderr)
        return 2
    megabytes = output.stat().st_size / (1024 * 1024)
    print(
        f"完成：{output}  {megabytes:.1f} MB  时长上限 {duration_seconds} s  码率 {bit_rate}\n"
        "提示：视频供人工观看。按 `emulator-video` 技能的纪律，AI 不得直接读取视频帧做判断；"
        "需要单帧判据请用 `tools/emulator/shot.py`。"
    )
    return 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("duration", nargs="?", type=int, default=10,
                        help=f"录像时长（秒，1–{MAX_DURATION_SECONDS}，默认 10）")
    parser.add_argument("output", nargs="?", default=".tmp-record/record.mp4",
                        help="输出文件（默认 .tmp-record/record.mp4）")
    parser.add_argument("--bit-rate", default=DEFAULT_BIT_RATE,
                        help=f"码率（默认 {DEFAULT_BIT_RATE}；设备接受 4M / 8M / 12M 这类写法）")
    parser.add_argument("--keep-panels", action="store_true",
                        help="不收起面板 / 平板 / HUD / 沙盘（默认会收起，录完恢复）")
    parser.add_argument("--hide-nav", action="store_true",
                        help="连导航球球面线条一起收掉（默认保留准星 / 逃逸圈 / 目标标记，见 BUG-0162）")
    parser.add_argument("--no-restore", action="store_true",
                        help="录完不恢复面板（要接着拍干净画面时用）")
    arguments = parser.parse_args(argv)

    if arguments.duration < 1 or arguments.duration > MAX_DURATION_SECONDS:
        print(f"时长必须在 1–{MAX_DURATION_SECONDS} 秒之间（收到 {arguments.duration}）", file=sys.stderr)
        return 2

    repository_root = _REPO_ROOT
    hid = not arguments.keep_panels
    keep_nav = not arguments.hide_nav
    anchor_hidden_before = False
    if hid:
        print("收起挡视野的物件：panel / tablet / hud / starmap 五层" +
              ("（保留导航球线条）" if keep_nav else "（连导航球一起收）"))
        anchor_hidden_before = hide_occluders(repository_root, keep_nav)
    try:
        return record(pathlib.Path(arguments.output), arguments.duration, arguments.bit_rate)
    finally:
        if hid and not arguments.no_restore:
            restore_occluders(repository_root, keep_nav, anchor_hidden_before)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
