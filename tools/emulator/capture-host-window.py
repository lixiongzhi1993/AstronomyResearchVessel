"""用 PrintWindow 抓宿主上的模拟器窗口，用来判断「模拟器窗口里到底画了什么」。

## 为什么要这一步
`adb screencap` / `screencap --spatial` 都看不到应用内容，但系统对话框和房间能看见。
只有抓宿主窗口，才能区分「应用真的没画」还是「截屏通道漏了应用那一层」。
抓的是宿主合成后的窗口像素，与应用侧渲染无关。

用法：python .tmp-shots\capture_host_window.py <窗口标题子串> <输出png>
"""

from __future__ import annotations

import ctypes
import ctypes.wintypes as wintypes
import sys

import numpy as np
from PIL import Image

user32 = ctypes.windll.user32
gdi32 = ctypes.windll.gdi32
# PER_MONITOR_AWARE_V2：不设置会拿到被 DPI 缩放过的坐标，抓出来只有一小条
user32.SetProcessDpiAwarenessContext(-4)

PW_RENDERFULLCONTENT = 0x00000002
SRCCOPY = 0x00CC0020


def find_window(title_part: str) -> tuple[int, str, int, int]:
    matches: list[tuple[int, str, int, int]] = []

    @ctypes.WINFUNCTYPE(ctypes.c_bool, wintypes.HWND, wintypes.LPARAM)
    def visit(hwnd, _):
        length = user32.GetWindowTextLengthW(hwnd)
        if length == 0:
            return True
        buffer = ctypes.create_unicode_buffer(length + 1)
        user32.GetWindowTextW(hwnd, buffer, length + 1)
        if title_part not in buffer.value:
            return True
        rect = wintypes.RECT()
        user32.GetWindowRect(hwnd, ctypes.byref(rect))
        matches.append((hwnd, buffer.value, rect.right - rect.left, rect.bottom - rect.top))
        return True

    user32.EnumWindows(visit, 0)
    if not matches:
        raise SystemExit(f"找不到标题含 {title_part!r} 的窗口")
    # 同一个标题可能有好几个（隐藏的托盘 / 幽灵窗口），取面积最大的那个才是真正的显示窗口
    return max(matches, key=lambda item: item[2] * item[3])


def main(argv: list[str]) -> int:
    title_part, output = argv[0], argv[1]
    hwnd, title, width, height = find_window(title_part)
    print(f"窗口 {title!r} hwnd={hwnd} 尺寸={width}x{height}")
    if width <= 0 or height <= 0:
        raise SystemExit("窗口尺寸非法（可能已最小化）")

    window_dc = user32.GetWindowDC(hwnd)
    memory_dc = gdi32.CreateCompatibleDC(window_dc)
    bitmap = gdi32.CreateCompatibleBitmap(window_dc, width, height)
    gdi32.SelectObject(memory_dc, bitmap)
    ok = user32.PrintWindow(hwnd, memory_dc, PW_RENDERFULLCONTENT)
    print(f"PrintWindow 返回 {ok}")

    class BITMAPINFOHEADER(ctypes.Structure):
        _fields_ = [
            ("biSize", wintypes.DWORD), ("biWidth", wintypes.LONG), ("biHeight", wintypes.LONG),
            ("biPlanes", wintypes.WORD), ("biBitCount", wintypes.WORD), ("biCompression", wintypes.DWORD),
            ("biSizeImage", wintypes.DWORD), ("biXPelsPerMeter", wintypes.LONG),
            ("biYPelsPerMeter", wintypes.LONG), ("biClrUsed", wintypes.DWORD), ("biClrImportant", wintypes.DWORD),
        ]

    header = BITMAPINFOHEADER()
    header.biSize = ctypes.sizeof(BITMAPINFOHEADER)
    header.biWidth = width
    header.biHeight = -height  # 负高度 = 自上而下的行序，省掉翻转
    header.biPlanes = 1
    header.biBitCount = 32
    header.biCompression = 0
    buffer = ctypes.create_string_buffer(width * height * 4)
    gdi32.GetDIBits(memory_dc, bitmap, 0, height, buffer, ctypes.byref(header), 0)

    pixels = np.frombuffer(buffer, dtype=np.uint8).reshape(height, width, 4)[:, :, 2::-1]
    print(f"像素均值={pixels.mean():.2f} 最大值={pixels.max()} 非黑占比={(pixels.max(axis=2) > 4).mean() * 100:.2f}%")
    Image.fromarray(pixels).save(output)
    print(f"已保存 {output}")

    gdi32.DeleteObject(bitmap)
    gdi32.DeleteDC(memory_dc)
    user32.ReleaseDC(hwnd, window_dc)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
