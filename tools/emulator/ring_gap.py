# -*- coding: utf-8 -*-
"""量「世界视界线」与「天体临边」的像素/角度间距（BUG-0146 的验收判据）。

## 为什么需要这条工具

`ring status` 只能证明"圈算出来的角半径是多少"，**证明不了它在画面上与天体临边分得开**。
BUG-0146 就是这么漏过去的：A/B 逐像素差证明"像素变了"，但圈与临边只差
0.0655°（≤1.3 px），人眼看不见。所以验收必须量两件事：

1. 圈在画面上的**实际半径**（黄线圆拟合）—— 与 `ring status` 的半角对得上，
   说明画出来的就是算出来的；
2. 圈与**太空 / 天体边界**的半径差 —— 这是"看不看得见"的直接判据。

## 用法

```powershell
# 1) 摆位并取读数（模拟器）
curl.exe -s "http://127.0.0.1:8766/cmd?c=land%2010000000"
curl.exe -s "http://127.0.0.1:8766/cmd?c=lever%200"
curl.exe -s "http://127.0.0.1:8766/cmd?c=surface%20attitude%200%20-90"
curl.exe -s "http://127.0.0.1:8766/cmd?c=hud%20hide"
curl.exe -s "http://127.0.0.1:8766/cmd?c=tablet%20hide"
curl.exe -s "http://127.0.0.1:8766/cmd?c=nav%20anchor%20hide"
# 2) 截图
python tools/emulator/shot.py .tmp-shots/ring.png --burst 6 --hide-panels
# 3) 量（把两个读数填进去：视界线半角、surface where 的本体半角）
python tools/emulator/ring_gap.py .tmp-shots/ring.png --ring 23.31 --body 22.91
```

退出码：0 = 量到（圈 / 临边都识别）；2 = 黄线太少或临边识别失败（先查 HUD 有没有收干净）。

## 判据（2026-11-19 实测档位）

| 量 | 本次实测 | 期望 |
| --- | --- | --- |
| 圈半径 / 本体临边半径 | 1.0149 | `R_h/R = 1.0166`（±0.005） |
| 像素差 | 8.8 px（`land 10000000`） | ≥ 6 px 才算"分得开" |
| 由圈半径反解的 px/deg | 25.73 | 与窗口 FOV 一致（55° 竖直） |
"""

import argparse

import numpy as np
from PIL import Image


def fit_circle(points_x, points_y):
    """Kasa 代数圆拟合：返回 (cx, cy, r)。点太少时抛 ValueError。"""
    if points_x.size < 16:
        raise ValueError("too few points for circle fit")
    matrix = np.stack([points_x, points_y, np.ones_like(points_x)], axis=1).astype(float)
    target = -(points_x.astype(float) ** 2 + points_y.astype(float) ** 2)
    solution, *_ = np.linalg.lstsq(matrix, target, rcond=None)
    center_x = -solution[0] / 2.0
    center_y = -solution[1] / 2.0
    radius = float(np.sqrt(max(1e-9, center_x * center_x + center_y * center_y - solution[2])))
    return center_x, center_y, radius


def robust_circle(points_x, points_y, iterations=5):
    """先拟合一次，再按残差剔离群（准星 / HUD 的杂黄），重复几次。"""
    center_x, center_y, radius = fit_circle(points_x, points_y)
    keep = np.ones(points_x.shape, dtype=bool)
    for _ in range(iterations):
        residual = np.abs(np.hypot(points_x - center_x, points_y - center_y) - radius)
        threshold = max(6.0, 2.5 * float(np.median(residual[keep])) if keep.any() else 6.0)
        keep = residual < threshold
        if keep.sum() < 100:
            break
        center_x, center_y, radius = fit_circle(points_x[keep], points_y[keep])
    return center_x, center_y, radius, keep


def main():
    parser = argparse.ArgumentParser(description="量世界视界线与天体临边的像素/角度间距")
    parser.add_argument("image", help="截图（2064x2208 的 adb screencap）")
    parser.add_argument("--ring", type=float, required=True, help="ring status 报的视界线半角（度）")
    parser.add_argument("--body", type=float, required=True, help="surface where 报的本体半角（度）")
    parser.add_argument("--ring-color-threshold", type=float, default=170.0, help="黄线 R 通道下限")
    parser.add_argument("--space-luma", type=float, default=22.0, help="判定为太空的亮度上限")
    arguments = parser.parse_args()

    image = Image.open(arguments.image).convert("RGB")
    pixels = np.asarray(image).astype(np.int32)
    red, green, blue = pixels[:, :, 0], pixels[:, :, 1], pixels[:, :, 2]
    luma = (red * 299 + green * 587 + blue * 114) / 1000.0

    # 去掉模拟器的上下黑边（letterbox），否则会把黑边当成"太空"
    rows_with_content = np.nonzero(luma.max(axis=1) > 12)[0]
    if rows_with_content.size == 0:
        raise SystemExit("画面全黑：先确认 Stage 真的开了")
    top, bottom = int(rows_with_content.min()), int(rows_with_content.max())

    limit = arguments.ring_color_threshold
    yellow = (red > limit) & (green > limit * 0.76) & (blue < 170) & (red - blue > 45) & (green - blue > 25)
    yellow[: top + 4, :] = False
    yellow[bottom - 3 :, :] = False
    yellow_y, yellow_x = np.nonzero(yellow)
    print(f"yellow px {yellow_x.size}")
    if yellow_x.size < 200:
        raise SystemExit(2)

    center_x, center_y, ring_radius, keep = robust_circle(yellow_x.astype(float), yellow_y.astype(float))
    residual = np.hypot(yellow_x[keep] - center_x, yellow_y[keep] - center_y) - ring_radius
    print(
        f"ring fit center=({center_x:.1f},{center_y:.1f}) radius={ring_radius:.1f}px "
        f"kept={int(keep.sum())}/{yellow_x.size} rms={float(np.sqrt((residual ** 2).mean())):.1f}px"
    )

    # 临边：离圈心最近的"太空"像素（2° 分箱取 2 分位，避开星点 / 天线）
    space = luma < arguments.space_luma
    space[: top + 4, :] = False
    space[bottom - 3 :, :] = False
    space_y, space_x = np.nonzero(space)
    space_radius = np.hypot(space_x - center_x, space_y - center_y)
    near_ring = (space_radius < ring_radius * 1.02) & (space_radius > ring_radius * 0.6)
    angles = np.degrees(np.arctan2(space_y - center_y, space_x - center_x))
    limb_samples = []
    for start in range(-180, 180, 2):
        in_bin = (angles >= start) & (angles < start + 2) & near_ring
        if in_bin.sum() < 20:
            continue
        limb_samples.append(float(np.percentile(space_radius[in_bin], 2)))
    if not limb_samples:
        raise SystemExit(2)
    limb_radius = float(np.median(limb_samples))

    gap = ring_radius - limb_radius
    pixels_per_degree = ring_radius / arguments.ring
    print(f"limb radius={limb_radius:.1f}px from {len(limb_samples)} bins")
    print(f"gap={gap:.1f}px ratio={ring_radius / limb_radius:.4f} (expect ~1.0166)")
    print(f"pixels/deg={pixels_per_degree:.2f} (from ring {arguments.ring}°)")
    print(f"expected limb={arguments.body * pixels_per_degree:.1f}px  gap={gap / pixels_per_degree:.3f}° "
          f"(expect {arguments.ring - arguments.body:.3f}°)")


if __name__ == "__main__":
    main()
