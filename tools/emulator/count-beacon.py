"""数三块信标的纯色像素：品红 / 绿 / 黄。

## 为什么按颜色数而不是"看有没有变化"
信标是 `UnlitMaterial` + 关色调映射的纯色，画面里不会自然出现 `(255,0,255)` 这类高饱和组合。
直接数饱和色像素，既能判"画没画出来"，也能判"看到的是哪一块"（颜色即原点）。

用法：python .tmp-shots/beacon_count.py <png> [<png> ...]
"""

from __future__ import annotations

import sys

import numpy as np
from PIL import Image

# 判据：通道差足够大且亮，容许 40/255 的偏差（模拟器的色彩空间转换会漂一点）
SATURATION_MARGIN = 40


def count(pixels: np.ndarray, high: tuple[int, int, int], low: tuple[int, int, int]) -> int:
    """数「high 通道都亮、low 通道都暗」的像素个数。"""
    matches = np.ones(pixels.shape[:2], dtype=bool)
    for channel in high:
        matches &= pixels[:, :, channel] > 255 - SATURATION_MARGIN
    for channel in low:
        matches &= pixels[:, :, channel] < SATURATION_MARGIN
    return int(matches.sum())


def main(argv: list[str]) -> int:
    for path in argv:
        with Image.open(path) as raw:
            pixels = np.asarray(raw.convert("RGB")).astype(np.int16)
        magenta = count(pixels, (0, 2), (1,))
        green = count(pixels, (1,), (0, 2))
        yellow = count(pixels, (0, 1), (2,))
        print(
            f"{path:40} 品红={magenta:8d}  绿={green:8d}  黄={yellow:8d}"
            f"  合计饱和色={magenta + green + yellow}"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
