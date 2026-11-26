#!/usr/bin/env python3
"""黑洞预览图的**量化读数**：阴影多大、盘多亮、两侧差多少、几个像素被打爆。

## 为什么需要它

`BlackHoleVisualPreviewTest` 出的 PNG 只能靠眼睛看，而眼睛对"曝光高一点"到底高了多少
没有刻度：调参时最容易的错误是"这一张看着更亮就定它"，结果盘心被打爆、次级像被压黑。
这个脚本把同一批判据打成数字，调参才有方向。

## 判据（与 `BlackHoleLensPixelsTest` 同一套物理口径）

| 读数 | 含义 | 健康区间（经验值） |
| --- | --- | --- |
| `shadow_radius_px` | 中心连成一片的近黑区半径 | ≈ `0.28 × 半边` |
| `ring_peak_radius_px / shadow_radius_px` | 最亮那一圈的半径比 | 1.0–1.15（贴着阴影） |
| `disk_mean` | 盘环带（阴影外到 1.6 倍阴影半径）平均亮度 | 40–120 |
| `disk_max` | 盘环带最亮像素 | 200–255 |
| `saturated_fraction` | 任一通道 = 255 的像素占比 | < 2% |
| `asymmetry` | 左右两侧平均亮度差 / 平均 | 0.15–0.6（多普勒） |
| `blue_side_ratio` | 亮的一侧 `B/R` 与暗的一侧之比 | > 1.05（蓝移侧更蓝） |
| `outer_disk_fraction` | 阴影外 1.6 倍半径以外仍 > 20 的像素占比 | 小（盘收敛，板边不露直边） |

## 用法

```powershell
python tools/blackhole/inspect_preview.py .tmp-shots/bh-async/*.png
```

只依赖 numpy + Pillow（本机已有），不引入其它依赖。
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
from PIL import Image


def load_luminance(path: Path) -> np.ndarray:
    """读 PNG 并返回 `(h, w)` 的 Rec.709 亮度（0..255）。"""
    with Image.open(path) as image:
        rgb = np.asarray(image.convert("RGB"), dtype=np.float64)
    return rgb @ np.array([0.2126, 0.7152, 0.0722])


def shadow_radius_px(luminance: np.ndarray, threshold: float = 6.0) -> float:
    """从中心沿"最暗的四个方向"量到第一处大于阈值的距离，取中位数。

    只取四条轴而不是整圈：盘是扁的，整圈量法会被盘面所在的方位带偏。
    """
    height, width = luminance.shape
    cy, cx = height // 2, width // 2
    distances = []
    for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1)):
        step = 0
        while True:
            y = cy + dy * step
            x = cx + dx * step
            if not (0 <= y < height and 0 <= x < width):
                break
            if luminance[y, x] > threshold:
                break
            step += 1
        distances.append(step)
    return float(np.median(distances))


def radial_profile(luminance: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """按半径分箱给出平均亮度与最大亮度（只用数据，不假设对称）。"""
    height, width = luminance.shape
    cy, cx = (height - 1) / 2.0, (width - 1) / 2.0
    ys, xs = np.mgrid[0:height, 0:width]
    radius = np.hypot(ys - cy, xs - cx).astype(np.int32)
    max_radius = radius.max()
    mean = np.zeros(max_radius + 1)
    peak = np.zeros(max_radius + 1)
    count = np.bincount(radius.ravel(), minlength=max_radius + 1).astype(np.float64)
    np.add.at(mean, radius.ravel(), luminance.ravel())
    np.maximum.at(peak, radius.ravel(), luminance.ravel())
    mean = np.divide(mean, count, out=np.zeros_like(mean), where=count > 0)
    return mean, peak


def describe(path: Path) -> None:
    """打出一张图的一行多字段读数。"""
    with Image.open(path) as image:
        rgb = np.asarray(image.convert("RGB"), dtype=np.float64)
    luminance = load_luminance(path)
    height, width = luminance.shape
    cy, cx = (height - 1) / 2.0, (width - 1) / 2.0
    ys, xs = np.mgrid[0:height, 0:width]
    radius = np.hypot(ys - cy, xs - cx)

    shadow = shadow_radius_px(luminance)
    mean_profile, peak_profile = radial_profile(luminance)
    # 只在阴影外找"最亮那一圈"：阴影内按定义是黑的，找进去没有意义
    outside = np.arange(len(peak_profile))
    outside = outside[outside > max(shadow * 0.9, 1.0)]
    ring_radius = float(outside[np.argmax(peak_profile[outside])]) if len(outside) else 0.0

    band = (radius >= shadow * 1.02) & (radius <= shadow * 1.6)
    disk = luminance[band]
    disk_mean = float(disk.mean()) if disk.size else 0.0
    disk_max = float(disk.max()) if disk.size else 0.0

    saturated = float((rgb.max(axis=2) >= 255.0).mean() * 100.0)

    # 多普勒：盘的长轴在屏幕上水平（right 方向就是盘面投影长轴），比左右两半
    left = band & (xs < cx)
    right = band & (xs > cx)
    left_mean = float(luminance[left].mean()) if left.any() else 0.0
    right_mean = float(luminance[right].mean()) if right.any() else 0.0
    brighter, dimmer = (left_mean, right_mean) if left_mean >= right_mean else (right_mean, left_mean)
    asymmetry = (brighter - dimmer) / brighter if brighter > 0 else 0.0

    def colour_ratio(mask: np.ndarray) -> float:
        """该区域的平均 B/R（蓝移侧应更大）。"""
        if not mask.any():
            return 0.0
        red = float(rgb[..., 0][mask].mean())
        blue = float(rgb[..., 2][mask].mean())
        return blue / max(red, 1e-6)

    bright_mask = band & ((xs < cx) if left_mean >= right_mean else (xs > cx))
    dim_mask = band & ((xs > cx) if left_mean >= right_mean else (xs < cx))
    blue_ratio = colour_ratio(bright_mask) / max(colour_ratio(dim_mask), 1e-6)

    outer = radius > shadow * 1.6
    outer_fraction = float((luminance[outer] > 20.0).mean() * 100.0) if outer.any() else 0.0

    # 暗金判据（2026-11-26 负责人定调）：盘环带的平均颜色必须是 R > G > B 的暖金色，
    # 即 B/R 明显小于 1（中性白盘约为 1，蓝盘大于 1）。同时看红移侧是否更红。
    def mean_rgb(mask: np.ndarray) -> tuple[float, float, float]:
        """该区域的平均 (R, G, B)。"""
        if not mask.any():
            return 0.0, 0.0, 0.0
        return (
            float(rgb[..., 0][mask].mean()),
            float(rgb[..., 1][mask].mean()),
            float(rgb[..., 2][mask].mean()),
        )

    disk_r, disk_g, disk_b = mean_rgb(band)
    bright_r, bright_g, bright_b = mean_rgb(bright_mask)
    dim_r, dim_g, dim_b = mean_rgb(dim_mask)

    print(
        f"{path.name}\n"
        f"  阴影半径={shadow:.1f}px（半边 {min(height, width) / 2:.0f}px，比例 {shadow / (min(height, width) / 2):.3f}）"
        f"  最亮圈={ring_radius:.1f}px（/阴影 {ring_radius / max(shadow, 1e-6):.2f}）\n"
        f"  盘环带 mean={disk_mean:.1f} max={disk_max:.0f}  饱和(任一通道255)={saturated:.2f}%"
        f"  外侧>20 占比={outer_fraction:.2f}%\n"
        f"  左右 mean={left_mean:.1f} / {right_mean:.1f}  不对称={asymmetry:.3f}"
        f"  亮侧 B/R 比暗侧={blue_ratio:.3f}\n"
        f"  盘环带 RGB=({disk_r:.0f}, {disk_g:.0f}, {disk_b:.0f}) B/R={disk_b / max(disk_r, 1e-6):.3f}"
        f"  亮侧 RGB=({bright_r:.0f}, {bright_g:.0f}, {bright_b:.0f}) B/R={bright_b / max(bright_r, 1e-6):.3f}"
        f"  暗侧 RGB=({dim_r:.0f}, {dim_g:.0f}, {dim_b:.0f}) B/R={dim_b / max(dim_r, 1e-6):.3f}\n"
        f"  整图 mean={luminance.mean():.1f} p99={np.percentile(luminance, 99):.0f}",
    )


def main(argv: list[str]) -> int:
    """对每个文件打一行读数；没有参数时给出用法。"""
    paths = [Path(item) for item in argv[1:]]
    if not paths:
        print(__doc__)
        return 2
    for path in paths:
        describe(path)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
