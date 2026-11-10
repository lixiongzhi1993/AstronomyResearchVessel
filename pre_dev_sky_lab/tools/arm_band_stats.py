"""按半径比较"亮带 vs 暗纹"的强度，判断旋臂是不是被压成黑线。

对每张图取若干半径的方位角剖面，报告：
- `p95/med`：亮带比整圈亮多少（旋臂的存在感）；
- `p5/med`：最暗的暗纹比整圈暗多少（暗纹的强度；过低说明暗纹接近纯黑）；
- `dark_fraction`：亮度低于「同圈中位数 55%」的像素占比。

用法：
    python tools/arm_band_stats.py out/before.png out/after.png --ppk 43.0 --radii 6,9,12
"""

import argparse
import math
import sys

import numpy as np
from PIL import Image


def luminance(path: str) -> np.ndarray:
    """读出 sRGB 图像并转 Rec.709 亮度。"""
    rgb = np.asarray(Image.open(path).convert("RGB"), dtype=np.float64) / 255.0
    return 0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]


def ring(luminance_map: np.ndarray, center: tuple[float, float], radius_pixels: float, bins: int) -> np.ndarray:
    """一圈方位角采样。"""
    height, width = luminance_map.shape
    values = np.zeros(bins)
    for index in range(bins):
        angle = 2.0 * math.pi * index / bins
        x = int(round(center[0] + radius_pixels * math.cos(angle)))
        y = int(round(center[1] + radius_pixels * math.sin(angle)))
        if 0 <= x < width and 0 <= y < height:
            values[index] = luminance_map[y, x]
    return values


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("images", nargs="+")
    parser.add_argument("--ppk", type=float, default=43.0, help="每 kpc 多少像素")
    parser.add_argument("--radii", default="6,9,12")
    parser.add_argument("--center", default=None)
    arguments = parser.parse_args()

    radii = [float(value) for value in arguments.radii.split(",")]
    for path in arguments.images:
        luminance_map = luminance(path)
        if arguments.center:
            center = tuple(float(value) for value in arguments.center.split(","))
        else:
            center = (luminance_map.shape[1] / 2.0 - 0.5, luminance_map.shape[0] / 2.0 - 0.5)
        print(f"== {path}")
        print(f"   {'R(kpc)':>7} {'median':>8} {'p5':>7} {'p95':>7} {'p95/med':>8} {'p5/med':>7} {'dark<55%':>9}")
        for radius_kpc in radii:
            values = ring(luminance_map, center, radius_kpc * arguments.ppk, 720)
            median = float(np.median(values))
            if median <= 1e-6:
                continue
            dark_fraction = float((values < 0.55 * median).mean() * 100.0)
            print(
                f"   {radius_kpc:7.1f} {median:8.4f} {np.percentile(values, 5):7.4f} {np.percentile(values, 95):7.4f} "
                f"{np.percentile(values, 95) / median:8.2f} {np.percentile(values, 5) / median:7.2f} {dark_fraction:8.1f}%"
            )
    return 0


if __name__ == "__main__":
    sys.exit(main())
