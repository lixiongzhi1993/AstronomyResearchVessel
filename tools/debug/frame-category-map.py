"""把一帧截图降成类别网格，用文字判断"地面 / 天空 / 暖黄线"各在什么位置。

用法：python tools/debug/frame-category-map.py <png> [cols] [rows]

类别：`.` 近黑 / `S` 天空（偏蓝暗） / `G` 地面（暖灰褐） / `Y` 暖黄（轨道线一类） / `W` 亮白
每格取中心区域的均值；`Y` 只要格内出现 1 个暖黄像素就标出来（细线很容易被均值稀释）。
"""

import sys
from pathlib import Path

import numpy as np
from PIL import Image


def classify_block(mean_rgb: np.ndarray, has_warm: bool) -> str:
    red, green, blue = mean_rgb
    if red < 12 and green < 12 and blue < 12:
        return "."
    if has_warm:
        return "Y"
    if red > 200 and green > 200 and blue > 200:
        return "W"
    if blue >= red + 6:
        return "S"
    if red > green + 8:
        return "G"
    return "g"


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print("用法：python tools/debug/frame-category-map.py <png> [cols] [rows]")
        return 2
    path = Path(argv[1])
    cols = int(argv[2]) if len(argv) > 2 else 48
    rows = int(argv[3]) if len(argv) > 3 else 36
    image = np.asarray(Image.open(path).convert("RGB")).astype(np.int16)
    height, width, _ = image.shape
    red = image[..., 0]
    green = image[..., 1]
    blue = image[..., 2]
    warm = (red > 130) & (green > 105) & (blue < 100) & ((red - blue) > 60)
    for row in range(rows):
        y0 = row * height // rows
        y1 = max(y0 + 1, (row + 1) * height // rows)
        line = []
        for col in range(cols):
            x0 = col * width // cols
            x1 = max(x0 + 1, (col + 1) * width // cols)
            block = image[y0:y1, x0:x1]
            mean = block.reshape(-1, 3).mean(axis=0)
            line.append(classify_block(mean, bool(warm[y0:y1, x0:x1].any())))
        print(f"{y0:5d} " + "".join(line))
    print("      0" + " " * (cols - 1) + str(width))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
