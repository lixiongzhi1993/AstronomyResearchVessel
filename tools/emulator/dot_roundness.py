"""量星图光点的"扁不扁"：连通域的长宽比与填充率。

## 为什么需要它

拖转星图后圆面变扁（BUG-0082 第 3 次）在截图上是**几像素级**的差别，人眼看一眼
"是不是扁的"不可靠，也留不下可追溯的判据。这里把"圆面"变成两个数：

- `aspect` = 连通域外接框宽 / 高。正对眼睛的圆面 ≈ 1.0；被转到侧面按 cos 收窄。
- `fill`   = 前景像素数 / 外接框面积。圆 ≈ 0.785，细长条远低于它。

## 用法

```powershell
python tools/emulator/dot_roundness.py .tmp-shots/rot-before.png .tmp-shots/rot-after.png `
    --crop 560,1150,940,800 --threshold 110 --min-px 4 --max-px 200
```

只统计**孤立的小亮块**：大块（桌面高光、窗帘纹理）会被 `--max-px` 排除。

## 判读

| 结果 | 含义 |
| --- | --- |
| 两图 `aspect` 中位数都在 0.85–1.18 | 圆面正对眼睛，拖转没有把它们转扁 |
| 后一张中位数明显偏离 1 | 仍有光点被转到侧面，重算没跟上 |

## 不要做

- ❌ 用它判断"光点是不是渲染出来了"（那是连通域数量的事，而且会被别的高光污染）
- ❌ 在没有星图（或光点层被隐藏）的截图上跑，结论没有意义
"""

import argparse
import sys

import numpy as np
from PIL import Image
from scipy import ndimage


def measure(path, crop, threshold, min_px, max_px):
    """返回 (连通域数量, aspect 列表, fill 列表)。"""
    image = Image.open(path).convert("L")
    if crop:
        left, top, width, height = crop
        image = image.crop((left, top, left + width, top + height))
    gray = np.asarray(image, dtype=np.int16)
    # 光点是加法混合的亮点：整体亮度高于阈值才算前景。
    mask = gray >= threshold
    labels, count = ndimage.label(mask)
    aspects = []
    fills = []
    for index in range(1, count + 1):
        ys, xs = np.where(labels == index)
        pixels = xs.size
        if pixels < min_px or pixels > max_px:
            continue
        width = xs.max() - xs.min() + 1
        height = ys.max() - ys.min() + 1
        if height <= 0 or width <= 0:
            continue
        aspects.append(width / height)
        fills.append(pixels / (width * height))
    return len(aspects), aspects, fills


def describe(name, aspects, fills):
    if not aspects:
        print(f"{name}: 没有符合条件的亮块（阈值或裁剪区可能不对）")
        return None
    aspect = np.array(aspects)
    fill = np.array(fills)
    print(
        f"{name}: 亮块={aspect.size} "
        f"aspect 中位数={np.median(aspect):.3f} "
        f"P10={np.percentile(aspect, 10):.3f} P90={np.percentile(aspect, 90):.3f} "
        f"fill 中位数={np.median(fill):.3f}",
    )
    return float(np.median(aspect))


def main(argv):
    parser = argparse.ArgumentParser(description="量星图光点圆面的长宽比")
    parser.add_argument("images", nargs="+", help="截图路径（≥1 张）")
    parser.add_argument("--crop", default="", help="裁剪 left,top,width,height（设备像素）")
    parser.add_argument("--threshold", type=int, default=110, help="亮度阈值 0–255")
    parser.add_argument("--min-px", type=int, default=4, help="连通域最少像素数")
    parser.add_argument("--max-px", type=int, default=200, help="连通域最多像素数")
    args = parser.parse_args(argv)

    crop = None
    if args.crop:
        parts = [int(value) for value in args.crop.split(",")]
        if len(parts) != 4:
            print("--crop 需要四个整数：left,top,width,height", file=sys.stderr)
            return 2
        crop = tuple(parts)

    medians = {}
    for path in args.images:
        count, aspects, fills = measure(path, crop, args.threshold, args.min_px, args.max_px)
        median = describe(path, aspects, fills)
        if median is not None:
            medians[path] = median

    if len(medians) >= 2:
        values = list(medians.values())
        spread = max(values) - min(values)
        print(f"长宽比中位数的最大差 = {spread:.3f}（<0.15 视为没有变扁）")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
