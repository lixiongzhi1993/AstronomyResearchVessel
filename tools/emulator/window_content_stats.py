r"""舷窗像素判据：把「窗内到底是天空还是地形」量成可断言的数字（BUG-0127 §6 第 6 条）。

## 为什么需要这个工具

BUG-0127 的验收里有一条「截图只裁舷窗矩形：暗像素占比 ≥ 90%，不得有连续的地形色块」。
它有两个坑，都已在知识库里记过：

1. **舷窗成像矩形不是常量**：KB C72 / C75 / C81 实测同一套代码在不同落点、不同高度下
   矩形的 bbox 差别很大，硬编码 `x 321–2063 / y 618–1709` 会把房间墙皮算进窗内。
   本工具用 C72 的取法现算：同机位 `porthole force room` 与 `porthole force back`
   两帧的差分就是窗面膜。
2. **「暗」不是常量**：2026-11-25 / 26 给舷窗补了程序化星点、气辉、星层与星系带之后，
   同一扇窗在不同朝向下「暗像素占比」可以从 99% 掉到几十个百分点 —— 那不是地形残留，
   是天空本来就亮。所以本工具同时报**旋转不变（turn-invariant）**份额：
   船艏转 45° 后窗内不跟着变的像素，才是「不随天空走」的东西（地形残留会落在这里，
   窗框倒角也会落在这里，所以还要看它是不是贴边、是不是连通成片）。

## 用法

```powershell
# 1) 同机位取窗面膜（两帧只差窗面呈现，房间不动）
.\tools\debug\send-command.ps1 "porthole force room"
python tools\emulator\shot.py .tmp-shots/x/room.png --burst 3
.\tools\debug\send-command.ps1 "porthole force back"
python tools\emulator\shot.py .tmp-shots/x/back.png --burst 3
.\tools\debug\send-command.ps1 "porthole force auto"

# 2) 量一帧窗内内容（可选再加一帧转过船艏的，做旋转不变判据）
python tools\emulator\window_content_stats.py --window .tmp-shots/x/room.png .tmp-shots/x/back.png --measure .tmp-shots/x/auto.png [--rotated .tmp-shots/x/turn.png]
```

## 读数怎么用

| 读数 | 什么情况下是缺陷 |
| --- | --- |
| `暗像素(<20)` | 只在「天空本该是深空」的朝向下才有意义；被星系带穿过时低是正常的 |
| `最大亮连通块` | 占比大（成片）且色相接近地表族 ⇒ 疑似地形残留；占比小且贴窗边 ⇒ 多半是窗框倒角 |
| `旋转不变` | 窗内大块像素不随船艏旋转 ⇒ 不是天空（天空一定跟着转），是残留或固定几何 |
"""

from __future__ import annotations

import argparse

import numpy as np
from PIL import Image
from scipy import ndimage

# 两帧差分的阈值（每通道最大差，0–255）。20 与 KB C72 的取法一致：
# 低于它的差异多半是抗锯齿 / 抖动，不构成「窗面呈现不同」的证据。
WINDOW_DIFF_THRESHOLD = 20

# 「旋转不变」的阈值（每通道最大差）。4 与 BUG-0024 的往返像素判据同量级，
# 用来把「同一帧内容的量化噪声」与「内容真的跟着转了」分开。
ROTATION_INVARIANT_THRESHOLD = 4

# 判「暗」的三档阈值。20 是 BUG-0127 旧判据用的；32 / 48 用来区分
# 「深空黑」与「有雾 / 有星系带底色的天空」。
DARK_THRESHOLDS = (20, 32, 48)

# 判「亮连通块」的三档阈值。48 以上已经明显高于深空底色，
# 80 / 120 用来把「亮星与星系带」和「被照亮的实心地形」分开。
BRIGHT_THRESHOLDS = (48, 80, 120)


def load_rgb(path: str) -> np.ndarray:
    """读一帧为 float64 RGB 数组（H×W×3），不做任何缩放或色彩变换。"""
    return np.asarray(Image.open(path).convert("RGB")).astype(np.float64)


def window_mask(room: np.ndarray, back: np.ndarray, threshold: int) -> np.ndarray:
    """由同机位 `force room` / `force back` 两帧求窗内掩膜。

    `force room` 把窗面按「眼在房间侧」渲染（Portal 打开、画窗外），
    `force back` 换成背面玻璃（Portal 关闭）。两者只在窗面区域不同，
    所以「变化超过阈值的像素」就是窗内，房间墙皮与家具不在其中。
    """
    return np.abs(room - back).max(axis=2) > threshold


def largest_blob_share(mask: np.ndarray, total: int) -> tuple[int, str]:
    """求连通块里最大的那一块：返回（像素数，bbox 描述）。

    为什么用连通块而不是总量：地形残留的形态是「成片」的，而亮星 / 星系带是
    零散或细长的。只看占比总量会把它俩混在一起。
    """
    labelled, count = ndimage.label(mask)
    if count == 0:
        return 0, "无"
    sizes = ndimage.sum(mask, labelled, range(1, count + 1))
    biggest = int(sizes.argmax()) + 1
    ys, xs = np.where(labelled == biggest)
    share = sizes.max() / max(1, total) * 100.0
    return int(sizes.max()), f"x {xs.min()}..{xs.max()} / y {ys.min()}..{ys.max()}（占窗内 {share:.2f}%）"


def main() -> None:
    parser = argparse.ArgumentParser(description="舷窗像素判据（BUG-0127）")
    parser.add_argument("--window", nargs=2, metavar=("ROOM", "BACK"), required=True)
    parser.add_argument("--measure", required=True, help="要量内容的那一帧（通常是 force auto）")
    parser.add_argument("--rotated", help="转过船艏后的同机位帧（做旋转不变判据）")
    parser.add_argument("--threshold", type=int, default=WINDOW_DIFF_THRESHOLD)
    args = parser.parse_args()

    mask = window_mask(load_rgb(args.window[0]), load_rgb(args.window[1]), args.threshold)
    total = int(mask.sum())
    if total == 0:
        print("窗内掩膜为空：两帧没有差异超过阈值的像素（检查窗面是否真的在画 / 两帧是否同机位）")
        raise SystemExit(2)

    ys, xs = np.where(mask)
    print(
        f"窗内掩膜 {total} px（占画幅 {mask.mean() * 100:.2f}%）"
        f" bbox x {xs.min()}..{xs.max()} / y {ys.min()}..{ys.max()}"
    )

    frame = load_rgb(args.measure)
    if frame.shape[:2] != mask.shape:
        print(f"尺寸不一致：测量帧 {frame.shape} / 掩膜 {mask.shape}")
        raise SystemExit(2)
    luminance = frame.mean(axis=2)
    values = luminance[mask]
    print(
        f"\n测量帧窗内：均值 RGB {frame[mask].mean(axis=0).round(1)}"
        f" 亮度 {values.mean():.1f} ± {values.std():.1f}"
    )
    for cut in DARK_THRESHOLDS:
        print(f"  暗像素(<{cut}) {(values < cut).mean() * 100:.1f}%")

    print()
    for cut in BRIGHT_THRESHOLDS:
        size, where = largest_blob_share((luminance >= cut) & mask, total)
        print(f"  亮连通块(>={cut}) 最大 {size} px {where}")

    if args.rotated:
        rotated = load_rgb(args.rotated)
        if rotated.shape[:2] != mask.shape:
            print(f"尺寸不一致：旋转帧 {rotated.shape} / 掩膜 {mask.shape}")
            raise SystemExit(2)
        invariant = (np.abs(frame - rotated).max(axis=2) < ROTATION_INVARIANT_THRESHOLD) & mask
        print(
            f"\n旋转不变（船艏转过之后窗内不跟着变的像素）："
            f"{invariant.sum() / total * 100:.1f}%"
        )
        size, where = largest_blob_share(invariant, total)
        print(f"  最大连通块 {size} px {where}")
        # 贴边占比：窗框倒角会贴着窗内掩膜的边界，地形残留通常落在中间。
        # 用「离掩膜边界 8 px 以内」近似，够区分这两种形态。
        inward = ndimage.binary_erosion(mask, iterations=8)
        near_edge = invariant & ~inward
        print(
            f"  其中贴窗边（8 px 内）{near_edge.sum() / max(1, invariant.sum()) * 100:.1f}%，"
            f"窗内中部 {(invariant & inward).sum()} px"
        )


if __name__ == "__main__":
    main()
