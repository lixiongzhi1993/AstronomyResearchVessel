"""PICO 模拟器截图取证：一条命令拿到「真的含空间画面」的那张图。

## 为什么需要这个工具

模拟器截图有三条路，只有一条是常路：

| 方式 | 结果 | 依据 |
| --- | --- | --- |
| **`adb shell screencap -p`** | ✅ 2064×2208，含空间层 | KB C11 / C12，2026-11-04 复核 |
| **`adb emu screenrecord screenshot <绝对目录>`** | ✅ 内容与上一条一致（模拟器自带 API） | 2026-11-04 实测 |
| 宿主抓窗口（`ImageGrab` / `CopyFromScreen`） | ❌ 白屏（GPU 合成层挡住） | 2026-11-04 实测均值 243/255 |
| `adb shell screencap --spatial` | ❌ 本机 `screencap` 不认这个参数 | 2026-11-04 实测 `unrecognized option` |

还有一条硬约束：**空间层不一定进每一张截图**（KB C20）——
所以"要拿来做判断"的截图必须连拍 + 逐帧筛，单张不能用来断言"没渲染出来"。

连拍的挑帧判据**不是方差最大**：空间层偶尔只合成上半幅、下半幅纯黑，这类半帧的方差
比正常帧更大（2026-11-28 实测 96.2 vs 68.6），按方差挑恰好会挑中它，再拿去做开云/关云
相减就会把下半幅全判成云。现在按"**最长纯黑横带占比**"先剔除半帧，再在可用帧里取方差最大。

## 用法

    python tools/emulator/shot.py                            # 一帧 -> .tmp-shots/shot.png
    python tools/emulator/shot.py out.png --ascii 70         # 顺手打一张 ASCII 预览
    python tools/emulator/shot.py --burst 8 --hide-panels    # 连拍取证，挑最佳帧（收面板 + 平板 + 沙盘）
    python tools/emulator/shot.py --method emu out.png       # 走模拟器自带截图 API
    python tools/emulator/shot.py --diff a.png b.png         # 两帧逐块求差（A/B 用）
    python tools/emulator/shot.py --crop 700,600,600,600 out.png

退出码：0 = 拿到可用画面；2 = 画面不可用（全黑 / 全白 / 连拍没有一帧合格）。
"""

from __future__ import annotations

import ctypes
import pathlib
import subprocess
import sys
import time
from ctypes import wintypes

import numpy as np
from PIL import Image

# 模拟器窗口标题（宿主侧抓窗口时用来找句柄）
EMULATOR_WINDOW_TITLE = "PICO Emulator"

# 整个画面亮度的判据。低于下限 = 全黑（KB C21：采样通道坏了）；
# 高于上限且方差很小 = 全白（GPU 合成层挡住，宿主抓屏的典型失败）
BLACK_MEAN_THRESHOLD = 2.0
WHITE_MEAN_THRESHOLD = 235.0
WHITE_STD_THRESHOLD = 12.0

# 连拍间隔。太快会拿到同一帧，太慢又会错过动态场景（与 capture-burst.ps1 一致）
BURST_INTERVAL_SECONDS = 0.30

# 半帧判据：最长纯黑横带超过整幅高度的这个比例就判"不可用"。
#
# 8% ≈ 176 行（2064×2208）。正常帧的纯黑行只有顶部/底部的 UI 留白（实测 0–26 行），
# 而半帧是成片的 1000+ 行；取 8% 是为了不把"底部一条黑边"当半帧，同时抓住半帧。
INCOMPLETE_BLACK_RUN_FRACTION = 0.08

# 舷窗取证的「挡视野三件套」：2D 首页面板悬在正前方 1.5 m、模拟平板浮在眼前、
# 房间沙盘（星图）占了桌子一大块，任何一件不收起都会盖住窗内画面。
# 沙盘没有"整体隐藏"指令，只有逐层显隐（`StarMapSandboxHost.debugSetLayerVisible`），
# 所以这里把 5 层全列出来 —— 层名取自 `StarMapRig.debugSetLayerVisible` 的 key。
STARMAP_LAYERS = ("table", "ring", "dots", "shell", "ship")


# --------------------------------------------------------------------------- #
# 采集后端
# --------------------------------------------------------------------------- #

# adb 优先用仓库内 platform-tools（2026-11-10 起模拟器随仓库携带，新机器 PATH 上通常没有 adb）
_REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
_REPO_ADB = _REPO_ROOT / "docs" / "emulator" / "pico-sdk" / "platform-tools" / "adb.exe"
ADB = str(_REPO_ADB) if _REPO_ADB.exists() else "adb"


def capture_with_adb(output: pathlib.Path) -> None:
    """设备侧截图：`adb exec-out screencap -p`。

    不走 `adb shell screencap` + 重定向，是因为在 PowerShell 里重定向会破坏二进制；
    在 Python 里 `exec-out` 直接把字节读进内存，最省事也最快。
    """
    result = subprocess.run(
        [ADB, "exec-out", "screencap", "-p"],
        check=False,
        capture_output=True,
    )
    data = result.stdout
    if result.returncode != 0 or not data.startswith(b"\x89PNG"):
        # 老设备 / 受限机型上 exec-out 可能拿不到干净字节，退回「设备内落盘 + pull」
        remote = "/sdcard/st-shot.png"
        subprocess.run([ADB, "shell", "screencap", "-p", remote], check=True)
        subprocess.run([ADB, "pull", remote, str(output)], check=True, capture_output=True)
        subprocess.run([ADB, "shell", "rm", "-f", remote], check=True)
        return
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(data)


def capture_with_emulator_api(output: pathlib.Path) -> None:
    """模拟器自带截图 API：`adb emu screenrecord screenshot <目录>`。

    两个必须知道的点（2026-11-04 实测）：
    1. **目录必须是宿主的绝对路径，且必须已经存在**——相对路径与不存在的目录都静默失败
       （返回 OK，但不产出文件）。
    2. 文件名由模拟器决定（`Screenshot_<epoch>.png`），所以只能"取目录里最新的那张"。
    """
    staging = pathlib.Path(output).parent / "_emu-shot"
    staging.mkdir(parents=True, exist_ok=True)
    before = {path.name for path in staging.glob("*.png")}

    subprocess.run(
        [ADB, "emu", f"screenrecord screenshot {staging.resolve()}"],
        check=True,
        capture_output=True,
    )
    # 模拟器在自己的线程里写盘，给它一点时间
    deadline = time.time() + 5.0
    newest = None
    while time.time() < deadline:
        candidates = [path for path in staging.glob("*.png") if path.name not in before]
        if candidates:
            newest = max(candidates, key=lambda path: path.stat().st_mtime)
            break
        time.sleep(0.15)
    if newest is None:
        raise RuntimeError(f"模拟器截图 API 没有产出文件（目录：{staging.resolve()}）")

    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(newest.read_bytes())
    newest.unlink(missing_ok=True)


def capture_with_printwindow(output: pathlib.Path) -> None:
    """宿主侧抓模拟器窗口（`PrintWindow` + `PW_RENDERFULLCONTENT`）。

    **只作兜底**：adb 不在、模拟器没连上、或需要连宿主工具栏一起看时才用。
    普通 `ImageGrab` / `CopyFromScreen` 会拿到白屏 —— 2026-11-04 实测均值 243/255；
    同一时刻 `PrintWindow` 拿到的是真画面（均值约 130）。
    分辨率只有窗口尺寸（约 682×761），远低于设备的 2064×2208。
    """
    user32 = ctypes.windll.user32
    gdi32 = ctypes.windll.gdi32

    hwnd = find_window_by_title_prefix(EMULATOR_WINDOW_TITLE)
    if not hwnd:
        raise RuntimeError(f"找不到标题以「{EMULATOR_WINDOW_TITLE}」开头的窗口")

    rect = wintypes.RECT()
    user32.GetClientRect(hwnd, ctypes.byref(rect))
    width, height = rect.right, rect.bottom
    if width <= 0 or height <= 0:
        raise RuntimeError("模拟器窗口尺寸为 0，可能已最小化")

    window_dc = user32.GetWindowDC(hwnd)
    memory_dc = gdi32.CreateCompatibleDC(window_dc)
    bitmap = gdi32.CreateCompatibleBitmap(window_dc, width, height)
    gdi32.SelectObject(memory_dc, bitmap)
    try:
        # 0x00000002 = PW_RENDERFULLCONTENT，缺了它 GPU 合成的窗口只能拿到白屏
        if not user32.PrintWindow(hwnd, memory_dc, 2):
            raise RuntimeError("PrintWindow 返回 0，窗口拒绝了重绘请求")

        class BitmapInfoHeader(ctypes.Structure):
            _fields_ = [
                ("biSize", wintypes.DWORD),
                ("biWidth", wintypes.LONG),
                ("biHeight", wintypes.LONG),
                ("biPlanes", wintypes.WORD),
                ("biBitCount", wintypes.WORD),
                ("biCompression", wintypes.DWORD),
                ("biSizeImage", wintypes.DWORD),
                ("biXPelsPerMeter", wintypes.LONG),
                ("biYPelsPerMeter", wintypes.LONG),
                ("biClrUsed", wintypes.DWORD),
                ("biClrImportant", wintypes.DWORD),
            ]

        header = BitmapInfoHeader()
        header.biSize = ctypes.sizeof(BitmapInfoHeader)
        header.biWidth = width
        header.biHeight = -height  # 负值 = 自上而下，省一次翻转
        header.biPlanes = 1
        header.biBitCount = 32
        header.biCompression = 0

        buffer = ctypes.create_string_buffer(width * height * 4)
        gdi32.GetDIBits(memory_dc, bitmap, 0, height, buffer, ctypes.byref(header), 0)
        image = Image.frombuffer("RGBA", (width, height), buffer, "raw", "BGRA", 0, 1)
        output.parent.mkdir(parents=True, exist_ok=True)
        image.convert("RGB").save(output)
    finally:
        gdi32.DeleteObject(bitmap)
        gdi32.DeleteDC(memory_dc)
        user32.ReleaseDC(hwnd, window_dc)


def find_window_by_title_prefix(prefix: str) -> int:
    """按标题前缀枚举顶层窗口，返回第一个命中的句柄（0 = 没找到）。"""
    user32 = ctypes.windll.user32
    found = []

    @ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
    def callback(hwnd, _lparam):
        if not user32.IsWindowVisible(hwnd):
            return True
        length = user32.GetWindowTextLengthW(hwnd)
        if length <= 0:
            return True
        text = ctypes.create_unicode_buffer(length + 1)
        user32.GetWindowTextW(hwnd, text, length + 1)
        if text.value.startswith(prefix):
            found.append(hwnd)
            return False
        return True

    user32.EnumWindows(callback, 0)
    return found[0] if found else 0


CAPTURE_METHODS = {
    "adb": capture_with_adb,
    "emu": capture_with_emulator_api,
    "window": capture_with_printwindow,
}


# --------------------------------------------------------------------------- #
# 检查与展示
# --------------------------------------------------------------------------- #


def describe(path: pathlib.Path) -> dict[str, float]:
    """读一帧算统计量，并给出「这张图能不能用」的判定。

    除了全局亮度与方差，还要量**最长纯黑横带占整幅高度的比例**（`black_run`）：

    * 空间层截图会拿到「只合成了上半部分」的半帧（2026-11-28 实测：整幅 2064×2208，
      y≥1018 全为 0，方差 96 比正常帧还大）。这类帧看上去"有内容"，
      但拿去做开云/关云相减会把下半幅全判成云（area 0.509 / 0.589 这类假读数）。
    * 纯黑横带必须是**成片的**才算坏帧：夜空帧是低亮度但不等于 0，测出来 `black_run`
      只有 0–2 行，不会被误判。
    """
    with Image.open(path) as raw:
        pixels = np.asarray(raw.convert("RGB")).astype(np.float32)
    luminance = pixels.mean(axis=2)
    row_means = luminance.mean(axis=1)
    longest_dark_run = 0
    current_dark_run = 0
    for row_mean in row_means:
        if row_mean < BLACK_MEAN_THRESHOLD:
            current_dark_run += 1
            longest_dark_run = max(longest_dark_run, current_dark_run)
        else:
            current_dark_run = 0
    return {
        "width": float(pixels.shape[1]),
        "height": float(pixels.shape[0]),
        "mean": float(luminance.mean()),
        "std": float(luminance.std()),
        "black_run": float(longest_dark_run),
    }


def verdict(stats: dict[str, float]) -> str:
    """把统计量翻成一句人话结论。"""
    if stats["mean"] < BLACK_MEAN_THRESHOLD:
        return "全黑：截图通道没拿到内容（KB C21），先做 2D 首页对照，再怀疑渲染"
    if stats["mean"] > WHITE_MEAN_THRESHOLD and stats["std"] < WHITE_STD_THRESHOLD:
        return "全白：多半是宿主抓屏被 GPU 合成层挡住，改用 --method adb"
    if stats["height"] > 0 and stats["black_run"] > INCOMPLETE_BLACK_RUN_FRACTION * stats["height"]:
        return (
            f"半帧：纯黑横带 {int(stats['black_run'])} 行"
            f"（>{INCOMPLETE_BLACK_RUN_FRACTION:.0%} 幅高），空间层只合成了一部分"
        )
    return "可用"


def print_ascii(path: pathlib.Path, columns: int) -> None:
    """把画面降采样成 ASCII 亮度图，用于"看不到图时"判断画面里有什么。"""
    ramp = " .:-=+*#%@"
    with Image.open(path) as raw:
        image = raw.convert("L")
        rows = max(1, int(columns * image.height / image.width * 0.5))
        small = image.resize((columns, rows))
        values = list(small.getdata())
    print(f"ASCII 预览（{columns} 列，亮度 0-255 映射到 `{ramp}`）")
    for row in range(rows):
        line = "".join(
            ramp[min(len(ramp) - 1, values[row * columns + column] * len(ramp) // 256)]
            for column in range(columns)
        )
        print(f"{row:02d}|{line}|")


def print_diff(left: pathlib.Path, right: pathlib.Path) -> int:
    """两帧逐块求差。用来回答"A/B 改动到底有没有出现在画面上"。

    先看整体均值差，再看 8×8 分块 —— 只改一块区域（比如舷窗）时整体均值会被稀释，
    分块表才能指出"变的是哪一块"。
    """
    with Image.open(left) as raw_left, Image.open(right) as raw_right:
        left_pixels = np.asarray(raw_left.convert("RGB")).astype(np.int16)
        right_pixels = np.asarray(raw_right.convert("RGB")).astype(np.int16)
    if left_pixels.shape != right_pixels.shape:
        print(f"尺寸不同，无法逐像素比较：{left_pixels.shape} vs {right_pixels.shape}")
        return 1

    difference = np.abs(left_pixels - right_pixels).mean(axis=2)
    print(f"A = {left}")
    print(f"B = {right}")
    print(f"逐像素平均差 = {difference.mean():.3f}  最大 = {difference.max():.0f}  "
          f"差异 > 8 的像素占比 = {(difference > 8).mean() * 100:.2f}%")

    height, width = difference.shape
    block_height, block_width = max(1, height // 8), max(1, width // 8)
    print("8×8 分块平均差（左上 → 右下）：")
    for row in range(8):
        cells = []
        for column in range(8):
            block = difference[
                row * block_height : (row + 1) * block_height,
                column * block_width : (column + 1) * block_width,
            ]
            cells.append(f"{block.mean():6.1f}")
        print("  " + " ".join(cells))
    return 0


def run_debug_command(repository_root: pathlib.Path, command: str) -> None:
    """走项目调试通道给应用发一条指令（收起面板之类）。"""
    subprocess.run(
        ["powershell", "-NoProfile", "-File",
         str(repository_root / "tools" / "debug" / "send-command.ps1"), command],
        check=False,
        capture_output=True,
    )


def burst(
    output_directory: pathlib.Path,
    count: int,
    method: str,
) -> list[pathlib.Path]:
    """连拍 count 张到指定目录，返回帧列表（失败帧会被跳过）。"""
    output_directory.mkdir(parents=True, exist_ok=True)
    for stale in output_directory.glob("*.png"):
        stale.unlink()

    frames: list[pathlib.Path] = []
    for index in range(1, count + 1):
        target = output_directory / f"f{index}.png"
        try:
            CAPTURE_METHODS[method](target)
            frames.append(target)
        except Exception as error:  # 单帧失败不影响整轮
            print(f"第 {index} 帧采集失败：{error}")
        time.sleep(BURST_INTERVAL_SECONDS)
    return frames


def pick_best(frames: list[pathlib.Path]) -> tuple[pathlib.Path, dict[str, float]] | None:
    """在连拍帧里挑「最不像黑/白屏、内容最多」的一帧。

    判据刻意做得通用：先排除全黑/全白，再取亮度方差最大的一帧
    （有内容 ↔ 有结构 ↔ 方差大）。舷窗星空的专项判据在
    `tools/emulator/analyze_frames.py`，那个只在验星空时用。
    """
    scored: list[tuple[pathlib.Path, dict[str, float]]] = []
    for frame in frames:
        try:
            stats = describe(frame)
        except Exception as error:
            print(f"{frame.name}: 读取失败 -> {error}")
            continue
        print(
            f"{frame.name:<10} {int(stats['width'])}x{int(stats['height'])} "
            f"均值={stats['mean']:6.2f} 方差={stats['std']:6.2f} "
            f"黑带={int(stats['black_run'])}行 -> {verdict(stats)}"
        )
        if verdict(stats) == "可用":
            scored.append((frame, stats))
    if not scored:
        return None
    return max(scored, key=lambda item: item[1]["std"])


# --------------------------------------------------------------------------- #
# 入口
# --------------------------------------------------------------------------- #


def main(argv: list[str]) -> int:
    import argparse

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", nargs="?", default=".tmp-shots/shot.png",
                        help="输出文件（连拍时是最佳帧的目标路径）")
    parser.add_argument("--method", choices=sorted(CAPTURE_METHODS), default="adb",
                        help="采集后端：adb（默认）/ emu（模拟器自带 API）/ window（宿主兜底）")
    parser.add_argument("--burst", type=int, default=0,
                        help="连拍张数（>0 时进入连拍取证模式，输出最佳帧）")
    parser.add_argument("--burst-dir", default=".tmp-shots/burst",
                        help="连拍的原始帧目录")
    parser.add_argument("--hide-panels", action="store_true",
                        help="拍前收起 2D 首页面板、模拟平板与房间沙盘（星图），拍完恢复（截图取证的默认姿势）")
    parser.add_argument("--no-restore", action="store_true",
                        help="配合 --hide-panels：拍完不恢复面板")
    parser.add_argument("--ascii", type=int, default=0, metavar="COLS",
                        help="打印 ASCII 预览，参数是列数（建议 64–80）")
    parser.add_argument("--diff", nargs=2, metavar=("A", "B"),
                        help="不采集，直接比较两张已有图片")
    parser.add_argument("--crop", default="",
                        help="裁剪 `左,上,宽,高`（像素），在保存前生效")
    arguments = parser.parse_args(argv)

    repository_root = pathlib.Path(__file__).resolve().parents[2]

    if arguments.diff:
        return print_diff(pathlib.Path(arguments.diff[0]), pathlib.Path(arguments.diff[1]))

    output = pathlib.Path(arguments.output)
    panel_commands_sent = False
    try:
        if arguments.hide_panels:
            run_debug_command(repository_root, "panel hide")
            run_debug_command(repository_root, "tablet hide")
            for layer in STARMAP_LAYERS:
                run_debug_command(repository_root, f"starmap layer {layer} off")
            panel_commands_sent = True
            time.sleep(0.4)  # 指令在下一帧执行，给平台一点时间完成收起

        if arguments.burst > 0:
            frames = burst(pathlib.Path(arguments.burst_dir), arguments.burst, arguments.method)
            if not frames:
                print("一张都没采到：先确认 adb devices 里模拟器在线", file=sys.stderr)
                return 2
            best = pick_best(frames)
            if best is None:
                print("连拍里没有一帧可用（全黑/全白）：按 KB C21 先做 2D 首页对照", file=sys.stderr)
                return 2
            best_frame, best_stats = best
            output.parent.mkdir(parents=True, exist_ok=True)
            output.write_bytes(best_frame.read_bytes())
            print(f"\n最佳帧：{best_frame}（方差 {best_stats['std']:.2f}）-> 已复制到 {output}")
        else:
            CAPTURE_METHODS[arguments.method](output)
            stats = describe(output)
            print(f"{output}  {int(stats['width'])}x{int(stats['height'])} "
                  f"均值={stats['mean']:.2f} 方差={stats['std']:.2f} "
                  f"黑带={int(stats['black_run'])}行 -> {verdict(stats)}")
            if verdict(stats) != "可用":
                return 2

        if arguments.crop:
            left, top, width, height = (int(value) for value in arguments.crop.split(","))
            with Image.open(output) as raw:
                raw.convert("RGB").crop((left, top, left + width, top + height)).save(output)
            print(f"已裁剪 {arguments.crop} -> {output}")

        if arguments.ascii:
            print_ascii(output, arguments.ascii)

        return 0
    finally:
        if panel_commands_sent and not arguments.no_restore:
            run_debug_command(repository_root, "panel show")
            run_debug_command(repository_root, "tablet show")
            for layer in STARMAP_LAYERS:
                run_debug_command(repository_root, f"starmap layer {layer} on")


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
