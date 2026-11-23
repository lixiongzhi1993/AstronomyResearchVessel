"""按矩形区域量锐利度与颜色：判断这一帧里到底有没有那段 UI 文字。

## 为什么用区域而不是整帧
整帧平均值会被大片背景稀释（2064×2208 里一段文字只占几千像素）。
把已知控件的 bounds 圈出来单独算「强边缘像素数」，有字就会显著高于同尺寸的空白区域。

用法：python .tmp-shots/region_probe.py <png> x1 y1 x2 y2 [x1 y1 x2 y2 ...]
"""

from __future__ import annotations

import sys

import numpy as np
from PIL import Image


def probe(pixels: np.ndarray, box: tuple[int, int, int, int]) -> str:
    """报告一个矩形内的强边缘比例、平均颜色与饱和度。"""
    x1, y1, x2, y2 = box
    patch = pixels[y1:y2, x1:x2]
    if patch.size == 0:
        return f"{box} 空区域"
    luminance = patch @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    gradient = np.abs(np.diff(luminance, axis=1))
    strong = (gradient > 0.20).mean() * 100
    mean_color = patch.reshape(-1, 3).mean(axis=0) * 255
    spread = patch.reshape(-1, 3).std(axis=0).mean() * 255
    return (
        f"{box} 强边缘={strong:5.2f}%  均色=({mean_color[0]:3.0f},{mean_color[1]:3.0f},{mean_color[2]:3.0f})"
        f"  色散={spread:5.1f}  亮度={luminance.mean() * 255:5.1f}"
    )


def main(argv: list[str]) -> int:
    path = argv[0]
    numbers = [int(value) for value in argv[1:]]
    with Image.open(path) as raw:
        pixels = np.asarray(raw.convert("RGB")).astype(np.float32) / 255.0
    print(path, pixels.shape)
    for index in range(0, len(numbers) - 3, 4):
        print("  " + probe(pixels, tuple(numbers[index : index + 4])))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
