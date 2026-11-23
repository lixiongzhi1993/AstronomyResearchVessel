# -*- coding: utf-8 -*-
"""统计整张截图里若干标记色的像素数与包围盒（不依赖窗口检测）。

用法：python color_bbox.py <png> [tolerance]
"""
import sys

from PIL import Image

path = sys.argv[1]
tolerance = int(sys.argv[2]) if len(sys.argv) > 2 else 40

image = Image.open(path).convert("RGB")
pixels = list(image.getdata())
width, height = image.size

targets = {
    "纯绿 00ff00": (0, 255, 0),
    "纯红 ff0000": (255, 0, 0),
    "深蓝 0505 5a": (5, 5, 90),
    "洋红 ff00ff": (255, 0, 255),
    "纯蓝 0000ff": (0, 0, 255),
}

for label, (target_r, target_g, target_b) in targets.items():
    count = 0
    min_x, min_y, max_x, max_y = width, height, -1, -1
    for index, (red, green, blue) in enumerate(pixels):
        if (
            abs(red - target_r) <= tolerance
            and abs(green - target_g) <= tolerance
            and abs(blue - target_b) <= tolerance
        ):
            count += 1
            x, y = index % width, index // width
            min_x, max_x = min(min_x, x), max(max_x, x)
            min_y, max_y = min(min_y, y), max(max_y, y)
    bbox = "无" if count == 0 else "[%d,%d]-[%d,%d]" % (min_x, min_y, max_x, max_y)
    print("%s  命中 %8d 像素 (%.3f%%)  包围盒 %s" % (label, count, 100.0 * count / (width * height), bbox))
