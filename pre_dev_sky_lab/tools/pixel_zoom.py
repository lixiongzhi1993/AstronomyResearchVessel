"""1:1 像素字符图：把一小块区域逐像素打成字符，用来肉眼判断"星点是不是点"。

用途：ASCII 全图会把 1–2 px 的星点平均掉，看不出颗粒；这里不做任何降采样。

    python tools/pixel_zoom.py out/xxx.png --x 640 --y 400 --w 100 --h 56
"""

import argparse
import sys

import numpy as np
from PIL import Image


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("image")
    parser.add_argument("--x", type=int, default=0)
    parser.add_argument("--y", type=int, default=0)
    parser.add_argument("--w", type=int, default=100)
    parser.add_argument("--h", type=int, default=56)
    parser.add_argument("--gamma", type=float, default=0.45, help="字符映射的 gamma；小 → 暗部更可见")
    arguments = parser.parse_args()

    rgb = np.asarray(Image.open(arguments.image).convert("RGB"), dtype=np.float64) / 255.0
    height, width = rgb.shape[:2]
    x0 = max(0, min(width - 1, arguments.x))
    y0 = max(0, min(height - 1, arguments.y))
    x1 = min(width, x0 + arguments.w)
    y1 = min(height, y0 + arguments.h)
    block = rgb[y0:y1, x0:x1]
    luminance = 0.2126 * block[..., 0] + 0.7152 * block[..., 1] + 0.0722 * block[..., 2]

    ramp = " .:-=+*#%@"
    print(f"区域 ({x0},{y0}) {x1 - x0}x{y1 - y0}  亮度 min={luminance.min():.3f} "
          f"max={luminance.max():.3f} mean={luminance.mean():.3f}")
    for row in range(luminance.shape[0]):
        line = []
        for column in range(luminance.shape[1]):
            value = luminance[row, column] ** arguments.gamma
            line.append(ramp[int(min(len(ramp) - 1, max(0, value * (len(ramp) - 1))))])
        print("".join(line))
    return 0


if __name__ == "__main__":
    sys.exit(main())
