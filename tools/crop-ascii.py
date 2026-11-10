"""把截图的某个矩形区域画成「颜色分类」ASCII 图，用来在没有图像显示时判断形状。

分类字符：
  `#` 很亮（>200 全通道均值）   `Y` 黄（准星 / 门框线）   `W` 偏白   `.` 暗（深空）   `-` 中灰（房间）

用法：
    python tools/crop-ascii.py shot.png 1080 840 1280 1000 60
"""

import sys

from PIL import Image

RAMP = " .-=+*#%@"


def classify(r: int, g: int, b: int) -> str:
    """单个像素 → 一个字符（判据与 `shot-colors.py` 的 yellow 一致）。"""
    if r > 170 and g > 140 and b < 130 and (r - b) > 90:
        return "Y"
    brightness = (r + g + b) / 3
    if brightness < 30:
        return "."
    if brightness < 90:
        return "-"
    if brightness < 160:
        return "+"
    if brightness < 220:
        return "*"
    return "%"


def main() -> int:
    if len(sys.argv) < 6:
        print(__doc__)
        return 2
    path = sys.argv[1]
    left, top, right, bottom = (int(value) for value in sys.argv[2:6])
    columns = int(sys.argv[6]) if len(sys.argv) > 6 else 60
    image = Image.open(path).convert("RGB").crop((left, top, right, bottom))
    width, height = image.size
    rows = max(1, int(columns * height / width * 0.5))
    small = image.resize((columns, rows), Image.NEAREST)
    print(f"{path} 区域 {left},{top}-{right},{bottom}（{width}x{height}）")
    for row in range(rows):
        line = "".join(classify(*small.getpixel((column, row))) for column in range(columns))
        print(f"{row:02d}|{line}|")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
