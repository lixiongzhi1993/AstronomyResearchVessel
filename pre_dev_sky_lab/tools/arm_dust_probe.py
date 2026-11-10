"""旋臂"缺口"探针：量化"旋臂被暗纹切成黑线"的程度。

只用于近正面（face-on）渲染。沿若干半径的圆环取方位角亮度剖面，做三件事：

1. `arm_contrast` = p90 / p50：旋臂比臂间亮多少（越大越像"亮带"）；
2. `notch` = 剖面里**窄而深**的局部极小：两侧 4° 内都比它亮 45% 以上。
   真实星系里尘埃暗纹也会有缺口，但一条"黑色旋臂"会给出大量深缺口；
3. `notch_depth` = 这些缺口的平均相对深度。

用法：
    python tools/arm_dust_probe.py out/xxx.png --ppk 43.0 --radii 7,9,11
"""

import argparse
import math
import sys

import numpy as np
from PIL import Image


def ring_profile(luminance: np.ndarray, center: tuple[float, float], radius_pixels: float, bins: int = 360) -> np.ndarray:
    """按方位角采样一圈，返回 `bins` 个亮度值。"""
    height, width = luminance.shape
    values = np.zeros(bins)
    for index in range(bins):
        angle = 2.0 * math.pi * index / bins
        x = int(round(center[0] + radius_pixels * math.cos(angle)))
        y = int(round(center[1] + radius_pixels * math.sin(angle)))
        if 0 <= x < width and 0 <= y < height:
            values[index] = luminance[y, x]
    return values


def analyse(profile: np.ndarray, window: int = 4, depth_threshold: float = 0.45) -> tuple[float, int, float]:
    """返回 (arm_contrast, notch_count, mean_notch_depth)。"""
    positive = profile[profile > 0]
    if positive.size == 0:
        return 0.0, 0, 0.0
    contrast = float(np.percentile(profile, 90) / max(np.percentile(profile, 50), 1e-6))
    bins = len(profile)
    depths = []
    for index in range(bins):
        value = profile[index]
        left = max(profile[(index - offset) % bins] for offset in range(1, window + 1))
        right = max(profile[(index + offset) % bins] for offset in range(1, window + 1))
        reference = min(left, right)
        if reference <= 1e-6:
            continue
        # 该点是"峡谷"：两侧都比它亮，且亮得足够多。
        if value < reference * (1.0 - depth_threshold):
            depths.append(1.0 - value / reference)
    return contrast, len(depths), float(np.mean(depths)) if depths else 0.0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("images", nargs="+")
    parser.add_argument("--ppk", type=float, default=43.0, help="每 kpc 多少像素")
    parser.add_argument("--radii", default="7,9,11")
    parser.add_argument("--center", default=None, help="图心像素 x,y（默认图正中）")
    arguments = parser.parse_args()

    radii = [float(value) for value in arguments.radii.split(",")]
    for path in arguments.images:
        rgb = np.asarray(Image.open(path).convert("RGB"), dtype=np.float64) / 255.0
        luminance = 0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]
        if arguments.center:
            center = tuple(float(value) for value in arguments.center.split(","))
        else:
            center = (luminance.shape[1] / 2.0 - 0.5, luminance.shape[0] / 2.0 - 0.5)
        print(f"== {path}")
        print(f"   {'R(kpc)':>7} {'p50':>7} {'p90':>7} {'arm_contrast':>12} {'notch':>6} {'depth':>6}")
        for radius_kpc in radii:
            profile = ring_profile(luminance, center, radius_kpc * arguments.ppk)
            contrast, notch_count, notch_depth = analyse(profile)
            print(
                f"   {radius_kpc:7.1f} {np.percentile(profile, 50):7.4f} {np.percentile(profile, 90):7.4f} "
                f"{contrast:12.2f} {notch_count:6d} {notch_depth:6.3f}"
            )
    return 0


if __name__ == "__main__":
    sys.exit(main())
