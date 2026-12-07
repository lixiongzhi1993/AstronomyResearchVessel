"""把一帧模拟器截图降采样成 ASCII，用来在没有视觉通道时判断画面结构。

用法：
    python tools/debug/ascii_preview.py <png> [宽=56]

输出两段：
1. 亮度 ASCII（空白=暗，@=亮）；
2. 9 宫格平均亮度（判断"光在哪里"）。
"""

import sys

from PIL import Image

CHARS = " .:-=+*#%@"


def main() -> None:
    path = sys.argv[1]
    width = int(sys.argv[2]) if len(sys.argv) > 2 else 56
    image = Image.open(path).convert("L")
    src_w, src_h = image.size
    # 字符是 2:1 高宽比，纵向按一半采样，避免画面被拉长
    height = max(1, int(width * src_h / src_w / 2))
    thumb = image.resize((width, height), Image.BILINEAR)
    pixels = list(thumb.getdata())
    print(f"# {path} {src_w}x{src_h} -> {width}x{height}")
    for row in range(height):
        line = "".join(CHARS[min(len(CHARS) - 1, pixels[row * width + col] * len(CHARS) // 256)] for col in range(width))
        print(line)
    print("# 9 宫格平均亮度")
    for row in range(3):
        cells = []
        for col in range(3):
            box = (
                col * src_w // 3,
                row * src_h // 3,
                (col + 1) * src_w // 3,
                (row + 1) * src_h // 3,
            )
            cell = image.crop(box)
            data = list(cell.getdata())
            cells.append(f"{sum(data) / len(data):6.1f}")
        print("  " + " ".join(cells))


if __name__ == "__main__":
    main()
