"""正面（face-on）银河图的极坐标剖面：确认"旋臂到底有没有画出来"。

只适用于几乎正对盘面的渲染（--inclination 89）。把以图心为圆心的若干圆环
按方位角展开，打印每个半径处的亮度起伏。2 条主臂应该在 360° 内出现两个峰。

用法：
    python tools/polar_profile.py out/xxx.png --center 350,350 --scale 0.0485
"""

import argparse
import math

import numpy as np
from PIL import Image


def luminance(rgb: np.ndarray) -> np.ndarray:
    return 0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]


def sample(image: np.ndarray, x: float, y: float) -> float:
    height, width = image.shape
    ix = int(round(x))
    iy = int(round(y))
    if ix < 0 or iy < 0 or ix >= width or iy >= height:
        return 0.0
    return float(image[iy, ix])


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("image")
    parser.add_argument("--center", default=None, help="图心像素 x,y（默认图正中）")
    parser.add_argument("--scale", type=float, default=1.0, help="每像素多少 kpc")
    parser.add_argument("--radii", default="4,6,8,10,12", help="要检查的半径（kpc，逗号分隔）")
    parser.add_argument("--bins", type=int, default=72, help="方位角分箱数")
    arguments = parser.parse_args()

    image = Image.open(arguments.image).convert("RGB")
    rgb = np.asarray(image, dtype=np.float64) / 255.0
    heights = luminance(rgb)

    if arguments.center:
        center_x, center_y = (float(value) for value in arguments.center.split(","))
    else:
        center_x = rgb.shape[1] / 2.0 - 0.5
        center_y = rgb.shape[0] / 2.0 - 0.5

    radii = [float(value) for value in arguments.radii.split(",")]
    for radius_kpc in radii:
        radius_pixels = radius_kpc / arguments.scale
        bins = []
        for index in range(arguments.bins):
            angle = 2.0 * math.pi * index / arguments.bins
            x = center_x + radius_pixels * math.cos(angle)
            y = center_y + radius_pixels * math.sin(angle)
            bins.append(sample(heights, x, y))
        mean = float(np.mean(bins))
        maximum = float(np.max(bins))
        minimum = float(np.min(bins))
        contrast = (maximum - minimum) / max(mean, 1e-6)
        print(
            f"R={radius_kpc:4.1f} kpc  均值={mean:.4f}  最大={maximum:.4f}  最小={minimum:.4f}  "
            f"峰谷/均值={contrast:.2f}"
        )
        # 展开的方位角亮度条：每 3° 一个字符，能直接看出有几个峰。
        ramp = " .:-=+*#%@"
        scaled = [min(len(ramp) - 1, int((value / max(maximum, 1e-6)) ** 0.5 * (len(ramp) - 1))) for value in bins]
        print("    " + "".join(ramp[index] for index in scaled))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
