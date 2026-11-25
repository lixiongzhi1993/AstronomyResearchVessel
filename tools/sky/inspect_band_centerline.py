"""体检：等距柱面天图在**银道面中心线**（`b = 0°`）有没有一条窄暗槽。

用法：python tools/sky/inspect_band_centerline.py <图> [--label 名称] [--tilt 32] [--roll 18]

判据与 JVM 回归锁 `SkyBandCenterlineTest` 一致，只是换成对**最终出图**做检查：
1. 用 `GalacticFrame` 同一套旋转建立银道坐标，对每个 `(l, b)` 反投影到图上的 `(u, v)` 双线性采样；
2. 对每条银经取 `|b| ≤ 8°` 的亮度剖面，峰值 = 这条经线上的带脊；
3. 中心线亮度比 = `min(|b| ≤ 0.5° 的亮度) / 峰值`。

为什么不在图上"找最亮的一行再往两边看"：带脊本身沿经度起伏 ±1–2°（盘面翘曲 +
真实的暗带偏移），那种找法会把**真实的暗带**误判成缺陷。这里把 `b = 0` 固定住，
问的是"几何中心的这一条线是不是被单独压暗了"。

为什么用反投影采样而不是"把像素分桶"：桶的空间分辨率取决于源图，1024 宽时
0.5° 只有 1.4 px，分桶会让大多数桶是空的，统计量变成采样噪声。
"""

from __future__ import annotations

import argparse
import math
from pathlib import Path

import numpy as np
from PIL import Image


def rotate_tilt_roll(vector: np.ndarray, tilt_degrees: float, roll_degrees: float) -> np.ndarray:
    """与 `GalacticFrame.rotate` 相同的两步旋转：先绕 X 倾斜，再绕 Y 滚转。"""
    tilt = math.radians(tilt_degrees)
    roll = math.radians(roll_degrees)
    x, y, z = vector
    x1 = x
    y1 = y * math.cos(tilt) - z * math.sin(tilt)
    z1 = y * math.sin(tilt) + z * math.cos(tilt)
    return np.array(
        [
            x1 * math.cos(roll) + z1 * math.sin(roll),
            y1,
            -x1 * math.sin(roll) + z1 * math.cos(roll),
        ],
        dtype=np.float64,
    )


def bilinear(image: np.ndarray, x: np.ndarray, y: np.ndarray) -> np.ndarray:
    """按像素坐标双线性采样；经度方向环绕，纬度方向夹到边缘。"""
    height, width = image.shape
    x0 = np.floor(x).astype(np.int64)
    y0 = np.floor(y).astype(np.int64)
    fx = x - x0
    fy = y - y0
    x0m = np.mod(x0, width)
    x1m = np.mod(x0 + 1, width)
    y0m = np.clip(y0, 0, height - 1)
    y1m = np.clip(y0 + 1, 0, height - 1)
    top = image[y0m, x0m] * (1.0 - fx) + image[y0m, x1m] * fx
    bottom = image[y1m, x0m] * (1.0 - fx) + image[y1m, x1m] * fx
    return top * (1.0 - fy) + bottom * fy


def sample_galactic_profile(
    image_path: Path,
    tilt_degrees: float,
    roll_degrees: float,
    latitude_step: float = 0.1,
    longitude_step: float = 0.5,
) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """返回 (经度轴, 纬度轴, 亮度矩阵[纬度, 经度])，矩阵是"银河坐标下的切片"。"""
    rgb = np.asarray(Image.open(image_path).convert("RGB"), dtype=np.float64) / 255.0
    luminance = rgb @ np.array([0.2126, 0.7152, 0.0722])
    height, width = luminance.shape

    pole = rotate_tilt_roll(np.array([0.0, 1.0, 0.0]), tilt_degrees, roll_degrees)
    center = rotate_tilt_roll(np.array([-1.0, 0.0, 0.0]), tilt_degrees, roll_degrees)
    east = rotate_tilt_roll(np.array([0.0, 0.0, 1.0]), tilt_degrees, roll_degrees)

    latitude_axis = np.arange(-8.0, 8.0 + 1e-9, latitude_step)
    longitude_axis = np.arange(0.0, 360.0, longitude_step)
    latitude_grid = np.deg2rad(latitude_axis)[:, None]
    longitude_grid = np.deg2rad(longitude_axis)[None, :]
    cos_latitude = np.cos(latitude_grid)

    direction_x = (center[0] * cos_latitude * np.cos(longitude_grid)
                   + east[0] * cos_latitude * np.sin(longitude_grid)
                   + pole[0] * np.sin(latitude_grid))
    direction_y = (center[1] * cos_latitude * np.cos(longitude_grid)
                   + east[1] * cos_latitude * np.sin(longitude_grid)
                   + pole[1] * np.sin(latitude_grid))
    direction_z = (center[2] * cos_latitude * np.cos(longitude_grid)
                   + east[2] * cos_latitude * np.sin(longitude_grid)
                   + pole[2] * np.sin(latitude_grid))
    norm = np.sqrt(direction_x ** 2 + direction_y ** 2 + direction_z ** 2)
    direction_x, direction_y, direction_z = direction_x / norm, direction_y / norm, direction_z / norm

    # 与 `SkyRenderer.equirectUv` 同一约定：lon = atan2(x, z)，lat = asin(y)。
    longitude_sky = np.arctan2(direction_x, direction_z)
    latitude_sky = np.arcsin(np.clip(direction_y, -1.0, 1.0))
    u = longitude_sky / (2.0 * math.pi) + 0.5
    v = 0.5 - latitude_sky / math.pi
    grid = bilinear(luminance, u * width - 0.5, v * height - 0.5)
    return longitude_axis, latitude_axis, grid


def running_median_along_latitude(grid: np.ndarray, half_width: int) -> np.ndarray:
    """沿银纬方向做滑动中位数（窗口 2·half_width+1 个格子）。

    为什么要它：星点是单点脉冲，`max/min` 会被一颗星彻底带偏（实测：带星的图中心线
    比值被压到 0.08，去掉星点后同一张图的比值是 0.92）。中位数只认"这一段里半边像素
    的看法"，所以既留住 1–2° 宽的暗槽，又不会把一颗亮星当成带脊。
    """
    if half_width <= 0:
        return grid
    padded = np.pad(grid, ((half_width, half_width), (0, 0)), mode="edge")
    windows = np.lib.stride_tricks.sliding_window_view(padded, 2 * half_width + 1, axis=0)
    return np.median(windows, axis=-1)


def running_median_along_longitude(grid: np.ndarray, half_width: int) -> np.ndarray:
    """沿银经方向做滑动中位数（窗口 2·half_width+1 个格子，经度 360° 环绕）。

    为什么要它：星点在像素上稀疏、在角度上密（2048 宽母图约每 20 px² 一颗），
    单看一条经线的像素剖面就是"这颗星多亮"，读不出带的结构。
    沿经度取中位数相当于"看一小段天区里多数像素的想法"：星点被剔除，
    只保留连续存在的弥散带与尘埃。
    """
    if half_width <= 0:
        return grid
    padded = np.concatenate([grid[:, -half_width:], grid, grid[:, :half_width]], axis=1)
    windows = np.lib.stride_tricks.sliding_window_view(padded, 2 * half_width + 1, axis=1)
    return np.median(windows, axis=-1)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("image", type=Path)
    parser.add_argument("--label", default="")
    parser.add_argument("--tilt", type=float, default=32.0)
    parser.add_argument("--roll", type=float, default=18.0)
    parser.add_argument("--profile", type=float, default=None,
                        help="额外打印这条银经的亮度剖面（相对峰值）")
    parser.add_argument("--longitude-median", type=int, default=4,
                        help="沿银经的中位数半窗（格子数，0.5°/格）；用于剔除点星")
    parser.add_argument("--ascii", action="store_true", help="打印 (银纬 × 银经) 的 ASCII 预览")
    args = parser.parse_args()

    longitude_axis, latitude_axis, grid = sample_galactic_profile(args.image, args.tilt, args.roll)
    smoothed = running_median_along_latitude(grid, half_width=3)
    smoothed = running_median_along_longitude(smoothed, half_width=args.longitude_median)
    label = args.label or args.image.name
    center_rows = np.abs(latitude_axis) <= 0.5 + 1e-9
    shoulder_rows = (np.abs(latitude_axis) >= 1.5 - 1e-9) & (np.abs(latitude_axis) <= 3.5 + 1e-9)

    # 主判据用"中心线 / 紧邻的两肩"，不用"中心线 / 全带峰值"：
    # 峰值是一个 max，几乎总落在某一颗亮星上（一条经线的 160 个纬度格子里至少有一颗星），
    # 于是带星点的图无论修没修都会被判成"有槽"。两肩与中心的星点密度相同，比值才对得上。
    peaks = smoothed.max(axis=0)
    centers = np.median(smoothed[center_rows, :], axis=0)
    shoulders = np.median(smoothed[shoulder_rows, :], axis=0)
    dips = smoothed[center_rows, :].min(axis=0)
    ratios = centers / np.maximum(shoulders, 1e-9)
    # 只统计"带真的在这条经线上"的方向：峰值高于全图带内峰值的中位数。
    on_band = peaks >= np.median(peaks[peaks > 0.0]) * 0.5
    values = ratios[on_band]

    print(f"== {label} ({args.image.name}, tilt={args.tilt:.0f}° roll={args.roll:.0f}°) ==")
    print(
        "  带内经度数={}  中心线/两肩：中位数={:.3f} p10={:.3f} 最小={:.3f}  "
        "低于 0.90 的经度占比={:.1%}".format(
            values.size,
            float(np.median(values)),
            float(np.quantile(values, 0.10)),
            float(values.min()),
            float((values < 0.90).mean()),
        )
    )
    center_to_peak = dips[on_band] / np.maximum(peaks[on_band], 1e-9)
    print(
        "  参考：中心线/峰值（含星点，会被亮星带偏）中位数={:.3f}".format(
            float(np.median(center_to_peak)))
    )
    blocks = []
    for index in range(12):
        start = int(index * values.size / 12)
        end = int((index + 1) * values.size / 12)
        blocks.append(float(np.median(values[start:end])) if end > start else float("nan"))
    print("  每 30° 银经的中位数：" + " ".join(f"{value:.3f}" for value in blocks))

    if args.ascii:
        # ASCII 预览：行 = 银纬（上北下南），列 = 银经；亮度按列归一后再分档。
        step = max(1, latitude_axis.size // 48)
        rows = list(range(0, latitude_axis.size, step))
        columns = list(range(0, longitude_axis.size, max(1, longitude_axis.size // 60)))
        trimmed = smoothed[np.ix_(rows, columns)]
        trimmed = trimmed / np.maximum(trimmed.max(axis=0, keepdims=True), 1e-9)
        blocks = " .:-=+*#%@"
        print("  ASCII 预览（每格 ≈ %.1f° × %.0f°，按列归一）:" % (
            latitude_axis[step] - latitude_axis[0], longitude_axis[columns[1]] - longitude_axis[0]))
        for index, row in enumerate(rows):
            line = "".join(blocks[min(int(value * 9.999), 9)] for value in trimmed[index])
            print(f"  b={latitude_axis[row]:+5.1f} |{line}|")

    if args.profile is not None:
        column = int(np.argmin(np.abs(longitude_axis - args.profile)))
        profile = smoothed[:, column]
        peak = profile.max()
        print(f"  l={longitude_axis[column]:.1f}° 的剖面（相对峰值）:")
        print("   " + " ".join(
            f"{latitude_axis[row]:+.1f}:{profile[row] / max(peak, 1e-9):.3f}"
            for row in range(0, latitude_axis.size, 5)
        ))


if __name__ == "__main__":
    main()
