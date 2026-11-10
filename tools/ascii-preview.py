"""把一张截图降采样成 ASCII 亮度图，用于"看不见图时"判断画面里有什么。"""

import sys

from PIL import Image

RAMP = " .:-=+*#%@"


def main() -> int:
    path = sys.argv[1]
    columns = int(sys.argv[2]) if len(sys.argv) > 2 else 64
    image = Image.open(path).convert("L")
    width, height = image.size
    rows = max(1, int(columns * height / width * 0.5))
    small = image.resize((columns, rows))
    pixels = list(small.getdata())
    print(f"{path} {width}x{height} 均值={sum(pixels) / len(pixels):.1f}")
    for row in range(rows):
        line = "".join(RAMP[min(len(RAMP) - 1, pixels[row * columns + column] * len(RAMP) // 256)]
                       for column in range(columns))
        print(f"{row:02d}|{line}|")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
