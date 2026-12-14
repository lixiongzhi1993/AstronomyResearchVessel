"""BUG-0373 取证：统计截图里"轨道线暖黄像素"落在多少行区间、是否还压在地形上。

判据（真机 2026-12-12 + 模拟器复刻）：
- 轨道线是暖黄细线（UniverseOrbitArcs*），贴地时若没被推远就会画在地形**前面**；
- 修好后它要么完全不可见（被地形遮掉），要么只出现在地平线以上的天空区域。

用法：python tools/debug/orbit-line-stats.py <png> [<png> ...]
"""

import sys
from pathlib import Path

import numpy as np
from PIL import Image


def stats(path: Path) -> None:
    image = np.asarray(Image.open(path).convert("RGB")).astype(np.int16)
    red = image[..., 0]
    green = image[..., 1]
    blue = image[..., 2]
    # 暖黄：R 高、G 中高、B 低（轨道线基色约 (1.0, 0.82, 0.35) 线性）
    warm = (red > 130) & (green > 105) & (blue < 100) & ((red - blue) > 60)
    # 地形：低饱和的棕 / 灰（R≥G≥B，且不是很暗）
    terrain = (red > 40) & (red < 200) & (abs(red - green) < 45) & (green >= blue - 10) & (red >= green)

    warm_count = int(warm.sum())
    print(f"{path.name}: 尺寸={image.shape[1]}x{image.shape[0]} 暖黄={warm_count}")
    if warm_count == 0:
        print("  ⇒ 没有轨道线暖黄像素（被地形遮掉或本来不画）")
        return
    ys, xs = np.nonzero(warm)
    rows = np.unique(ys)
    print(f"  行范围 {ys.min()}–{ys.max()}，列范围 {xs.min()}–{xs.max()}")
    # 逐行判定：该行暖黄像素附近是否有地形（左右各 12 px 内）
    inside = 0
    height, width = terrain.shape
    for y, x in zip(ys, xs):
        x0 = max(0, x - 12)
        x1 = min(width, x + 13)
        if terrain[y, x0:x1].any():
            inside += 1
    print(f"  邻居是地形的暖黄像素 = {inside}（{100.0 * inside / warm_count:.1f}%）")
    print(f"  暖黄像素均值 RGB = {image[warm].mean(axis=0).round(1)}")


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print("用法：python tools/debug/orbit-line-stats.py <png> [<png> ...]")
        return 2
    for text in argv[1:]:
        stats(Path(text))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
