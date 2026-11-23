"""把入库的深空形态图集（`deep_sky_atlas.bin`）导出成一张供人眼评审的 PNG 网格。

## 为什么需要它

图集是"一行 32 格"的裸 RGB 条带，直接看是一条 2048×64 的细线；
而它到底长什么样，只能在**放大 8 倍、排成 8×4 网格**之后判断
（椭圆 E0–E7 是否逐格变扁、旋臂是否逐格变松、有没有一格糊成白斑）。

## 用法

```powershell
python tools/deep-sky/export_atlas_preview.py
python tools/deep-sky/export_atlas_preview.py --scale 8
```

输出：`docs/art/deep-sky-atlas/baked-after.png`（默认），
与 `analytic-before.png`（解析函数的旧图集，由 `DeepSkyAtlasPreviewTest` 生成）并排对比。

## 格式

见 `app/src/main/java/com/spacetraveler/universe/DeepSkyAtlasFile.kt`：
`DSAT` + 版本(1) + 保留(1) + 宽(u16 小端) + 高(u16 小端) + 行优先 RGB。
"""

import argparse
import os
import struct

from PIL import Image

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SOURCE = os.path.join(REPO, "app", "src", "main", "assets", "deepsky", "deep_sky_atlas.bin")
DEFAULT_OUTPUT = os.path.join(REPO, "docs", "art", "deep-sky-atlas", "baked-after.png")

MAGIC = b"DSAT"
VERSION = 1
HEADER_BYTES = 10
COLUMNS = 8


def read_atlas(path):
    """读裸 RGB 图集，返回 (width, height, Image)。"""
    with open(path, "rb") as handle:
        data = handle.read()
    if data[:4] != MAGIC:
        raise SystemExit(f"魔数不是 DSAT：{path}")
    if data[4] != VERSION:
        raise SystemExit(f"格式版本 {data[4]} 与脚本的 {VERSION} 不符")
    width, height = struct.unpack_from("<HH", data, 6)
    expected = HEADER_BYTES + width * height * 3
    if len(data) != expected:
        raise SystemExit(f"长度 {len(data)} 与头部声明的 {expected} 不符")
    image = Image.frombytes("RGB", (width, height), data[HEADER_BYTES:])
    return width, height, image


def build_grid(image, tile_px, scale, gap):
    """把一行 32 格拆成 8×4 网格，每格放大 scale 倍。"""
    count = image.width // tile_px
    rows = (count + COLUMNS - 1) // COLUMNS
    cell = tile_px * scale
    grid = Image.new(
        "RGB",
        (COLUMNS * cell + gap * (COLUMNS + 1), rows * cell + gap * (rows + 1)),
        (12, 12, 14),
    )
    for index in range(count):
        tile = image.crop((index * tile_px, 0, (index + 1) * tile_px, tile_px))
        tile = tile.resize((cell, cell), Image.NEAREST)
        row, column = divmod(index, COLUMNS)
        grid.paste(tile, (gap + column * (cell + gap), gap + row * (cell + gap)))
    return grid


def main():
    parser = argparse.ArgumentParser(description="导出深空形态图集的评审 PNG")
    parser.add_argument("--source", default=SOURCE)
    parser.add_argument("--output", default=DEFAULT_OUTPUT)
    parser.add_argument("--scale", type=int, default=4, help="每格放大倍数（默认 4）")
    parser.add_argument("--gap", type=int, default=6, help="格间距（像素）")
    args = parser.parse_args()

    width, height, image = read_atlas(args.source)
    grid = build_grid(image, height, args.scale, args.gap)
    os.makedirs(os.path.dirname(os.path.abspath(args.output)), exist_ok=True)
    grid.save(args.output)
    print(f"图集 {width}×{height} → {args.output}（{grid.width}×{grid.height}，每格放大 {args.scale} 倍）")


if __name__ == "__main__":
    main()
