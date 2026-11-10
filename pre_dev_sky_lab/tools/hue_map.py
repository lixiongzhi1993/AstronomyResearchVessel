"""色相分区字符图：用字母"看"出旋臂是蓝的、核球是黄的、HII 是粉的。

每格取块内**平均颜色的饱和度加权**结果，按主色分类打印：
    b 偏蓝（年轻旋臂）  o 偏暖（老盘 / 核球）  p 偏粉（HII 区）
    w 接近白（过曝核心 / 亮星）  . 暗（背景 / 尘埃）  ~ 灰（无明显色偏）

    python tools/hue_map.py out/galaxy-scene-seed7-2560x1440-hero.png --cols 84
"""

import argparse
import colorsys
import sys

import numpy as np
from PIL import Image


def classify(red: float, green: float, blue: float) -> str:
    """把一块的平均颜色归成暗 / 白 / 蓝 / 粉 / 暖 / 灰。"""
    luminance = 0.2126 * red + 0.7152 * green + 0.0722 * blue
    if luminance < 0.02:
        return "."
    maximum = max(red, green, blue)
    minimum = min(red, green, blue)
    if maximum <= 0:
        return "."
    saturation = (maximum - minimum) / maximum
    if saturation < 0.12:
        return "w" if luminance > 0.5 else "~"
    hue = colorsys.rgb_to_hsv(red, green, blue)[0] * 360.0
    if 190.0 <= hue <= 260.0:
        return "b"
    if hue >= 300.0 or hue < 15.0:
        return "p"
    return "o"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("image")
    parser.add_argument("--cols", type=int, default=84)
    arguments = parser.parse_args()

    rgb = np.asarray(Image.open(arguments.image).convert("RGB"), dtype=np.float64) / 255.0
    height, width = rgb.shape[:2]
    columns = arguments.cols
    rows = max(1, int(round(columns * height / width * 0.5)))
    for row in range(rows):
        y0, y1 = row * height // rows, max((row + 1) * height // rows, row * height // rows + 1)
        line = []
        for column in range(columns):
            x0, x1 = column * width // columns, max((column + 1) * width // columns, column * width // columns + 1)
            block = rgb[y0:y1, x0:x1].reshape(-1, 3)
            mean = block.mean(axis=0)
            line.append(classify(float(mean[0]), float(mean[1]), float(mean[2])))
        print("".join(line))
    return 0


if __name__ == "__main__":
    sys.exit(main())
