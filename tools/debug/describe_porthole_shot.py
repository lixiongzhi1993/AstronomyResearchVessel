"""舷窗截图判读：把"窗外是星空还是墙皮"变成可量化的数字。

我读不了图（只能拿到像素统计），所以用指标代替眼睛：
  1. 把截图切成 6 × 4 的网格，逐格算 平均亮度 / 亮像素占比 / 颜色数；
  2. 星空格子的特征是「整体很暗 + 有少量高亮像素 + 颜色种类少但对比强」，
     墙皮的格子是「整体偏亮且均匀」（模拟器房间是纯色材质）；
  3. 打印一张表，人一眼能看出哪块区域是窗、哪块是墙。

用法： python tools/debug/describe_porthole_shot.py <png>
"""

from __future__ import annotations

import sys

from PIL import Image

# 网格：横向 6 列、纵向 4 行。够粗才看得清趋势，够细才分得开窗与墙。
COLS = 6
ROWS = 4

# "亮像素"的亮度阈值（0–255）。星空里的恒星远高于这个值，墙皮均匀在 60–160。
BRIGHT_THRESHOLD = 200


def main(path: str) -> None:
    image = Image.open(path).convert("RGB")
    width, height = image.size
    pixels = image.load()
    print(f"{path}  {width}x{height}")

    cell_w = width // COLS
    cell_h = height // ROWS
    print(f"{'row/col':>7} " + " ".join(f"{c:>17}" for c in range(COLS)))
    for row in range(ROWS):
        cells = []
        for col in range(COLS):
            x0, x1 = col * cell_w, (col + 1) * cell_w
            y0, y1 = row * cell_h, (row + 1) * cell_h
            total = 0
            bright = 0
            colors = set()
            # 采样步长 4 px：判读不需要逐像素，快 16 倍
            for y in range(y0, y1, 4):
                for x in range(x0, x1, 4):
                    r, g, b = pixels[x, y]
                    luminance = (r * 299 + g * 587 + b * 114) // 1000
                    total += 1
                    if luminance >= BRIGHT_THRESHOLD:
                        bright += 1
                    if len(colors) < 4096:
                        colors.add((r >> 3, g >> 3, b >> 3))
            mean = sum(
                (sum(pixels[x, y]) / 3.0)
                for x in range(x0, x1, 32)
                for y in range(y0, y1, 32)
            ) / max(1, len(range(x0, x1, 32)) * len(range(y0, y1, 32)))
            cells.append(
                f"m{mean:5.1f} b{bright * 100 // max(1, total):3d}% c{len(colors):4d}"
            )
        print(f"{row:>7} " + " ".join(f"{cell:>17}" for cell in cells))


if __name__ == "__main__":
    main(sys.argv[1])
