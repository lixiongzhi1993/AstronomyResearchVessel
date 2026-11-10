"""把几张渲染图拼成一张对照表 / 细节表。

用法：
    # 三机位横向对照
    python tools/make_sheet.py --out out/sheet-views.png --cell 900x506 a.png b.png c.png
    # 从一张图取 2×2 个 100% 裁切（看星点颗粒）
    python tools/make_sheet.py --out out/sheet-detail.png --crops hero.png --cell 480x480

`--crops` 模式的取点顺序：核球、盘面旋臂、外盘、背景，坐标按画面比例给，
换分辨率也能落在同样的位置。
"""

import argparse
import sys

from PIL import Image

# 四个裁切中心（相对画面的比例）：核球、左侧旋臂、右下方盘面、外圈背景。
CROP_CENTERS = [
    (0.50, 0.52),
    (0.33, 0.46),
    (0.66, 0.62),
    (0.20, 0.80),
]


def load(path: str, size: tuple[int, int]) -> Image.Image:
    """按给定尺寸等比缩放并居中裁切（不拉伸）。"""
    image = Image.open(path).convert("RGB")
    scale = max(size[0] / image.width, size[1] / image.height)
    resized = image.resize((round(image.width * scale), round(image.height * scale)), Image.LANCZOS)
    left = (resized.width - size[0]) // 2
    top = (resized.height - size[1]) // 2
    return resized.crop((left, top, left + size[0], top + size[1]))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("images", nargs="*")
    parser.add_argument("--out", required=True)
    parser.add_argument("--cell", default="900x506", help="单元格尺寸，如 900x506")
    parser.add_argument("--crops", help="改为从这张图取 2×2 个 100%% 裁切")
    arguments = parser.parse_args()

    width, height = (int(value) for value in arguments.cell.lower().split("x"))

    if arguments.crops:
        source = Image.open(arguments.crops).convert("RGB")
        crops = []
        for center_x, center_y in CROP_CENTERS:
            left = int(source.width * center_x - width / 2)
            top = int(source.height * center_y - height / 2)
            left = max(0, min(source.width - width, left))
            top = max(0, min(source.height - height, top))
            crops.append(source.crop((left, top, left + width, top + height)))
        sheet = Image.new("RGB", (width * 2 + 8, height * 2 + 8), (8, 8, 10))
        for index, crop in enumerate(crops):
            sheet.paste(crop, ((index % 2) * (width + 8), (index // 2) * (height + 8)))
        sheet.save(arguments.out)
        print(sheet.size, arguments.out)
        return 0

    if not arguments.images:
        print("需要至少一张图，或用 --crops")
        return 2
    cell_images = [load(path, (width, height)) for path in arguments.images]
    sheet = Image.new("RGB", (width * len(cell_images) + 8 * (len(cell_images) - 1), height), (8, 8, 10))
    for index, cell in enumerate(cell_images):
        sheet.paste(cell, (index * (width + 8), 0))
    sheet.save(arguments.out)
    print(sheet.size, arguments.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
