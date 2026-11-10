"""渲染结果的快速体检：亮度分布、色相分布、结构粗览。

用途是在没有图形界面的环境里判断"这张图到底画出来了什么"：
- 方形网格的亮度字符图（能看到盘面、核球、尘埃带的大致形状）；
- 每个区域的平均亮度 / 饱和度，用来定位过曝；
- 100% 裁切拼图，用来看星点是不是真的点。

不参与渲染，也不写入 `out/` 之外的任何东西。

用法：
    python tools/inspect_render.py out/galaxy-scene-seed7-960x540.png
    python tools/inspect_render.py out/xxx.png --ascii 120 --crops 3
"""

import argparse
import os
import sys

import numpy as np
from PIL import Image


def luminance(rgb: np.ndarray) -> np.ndarray:
    """Rec.709 亮度（输入为 0–1 的 sRGB 显示值）。"""
    return 0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]


def print_ascii(luminance_map: np.ndarray, columns: int) -> None:
    """把亮度降到字符网格；每格取块内均值。"""
    height, width = luminance_map.shape
    rows = max(1, int(round(columns * height / width * 0.5)))
    ramp = " .:-=+*#%@"
    for row in range(rows):
        y0 = row * height // rows
        y1 = max(y0 + 1, (row + 1) * height // rows)
        line = []
        for column in range(columns):
            x0 = column * width // columns
            x1 = max(x0 + 1, (column + 1) * width // columns)
            block = luminance_map[y0:y1, x0:x1].mean()
            index = int(min(len(ramp) - 1, max(0, block ** 0.5 * (len(ramp) - 1))))
            line.append(ramp[index])
        print("".join(line))


def region_table(rgb: np.ndarray, rows: int = 3, columns: int = 3) -> None:
    """3×3 区域的平均亮度 / 最大亮度 / 饱和像素比。"""
    height, width = rgb.shape[:2]
    print("区域统计（平均亮度 / 最大亮度 / 饱和比）:")
    for row in range(rows):
        y0 = row * height // rows
        y1 = (row + 1) * height // rows
        cells = []
        for column in range(columns):
            x0 = column * width // columns
            x1 = (column + 1) * width // columns
            block = rgb[y0:y1, x0:x1]
            block_luminance = luminance(block)
            saturated = np.mean(np.max(block, axis=-1) >= 0.98)
            cells.append(f"{block_luminance.mean():.3f}/{block_luminance.max():.3f}/{saturated:.3f}")
        print("  " + "  ".join(cells))


def hue_histogram(rgb: np.ndarray) -> None:
    """色相直方图（只在饱和度足够时计）。"""
    import colorsys

    sample = rgb[::4, ::4]
    flat = sample.reshape(-1, 3)
    maximum = flat.max(axis=1)
    minimum = flat.min(axis=1)
    mask = (maximum > 0.05) & ((maximum - minimum) / np.maximum(maximum, 1e-6) > 0.15)
    selected = flat[mask]
    if len(selected) == 0:
        print("色相：没有足够饱和的像素")
        return
    hues = []
    for red, green, blue in selected[:: max(1, len(selected) // 20000)]:
        hues.append(colorsys.rgb_to_hsv(red, green, blue)[0] * 360.0)
    counts, _ = np.histogram(hues, bins=12, range=(0, 360))
    print("色相（12 桶，0° 起）:", " ".join(f"{count:5d}" for count in counts))


def write_crops(path: str, rgb: np.ndarray, count: int, size: int = 360) -> str:
    """从图上取 count 个 100% 裁切，拼成一张图，用来看星点颗粒。"""
    image = Image.fromarray((rgb * 255.0 + 0.5).astype(np.uint8))
    width, height = image.size
    side = min(size, width, height)
    positions = [
        (int(width * 0.5 - side / 2), int(height * 0.5 - side / 2)),  # 核球
        (int(width * 0.30 - side / 2), int(height * 0.42 - side / 2)),  # 左臂
        (int(width * 0.68 - side / 2), int(height * 0.60 - side / 2)),  # 右臂
        (int(width * 0.20 - side / 2), int(height * 0.78 - side / 2)),  # 外盘 / 背景
    ]
    crops = []
    for index in range(count):
        x, y = positions[index % len(positions)]
        x = max(0, min(width - side, x))
        y = max(0, min(height - side, y))
        crops.append(image.crop((x, y, x + side, y + side)))
    sheet = Image.new("RGB", (side * len(crops), side), (0, 0, 0))
    for index, crop in enumerate(crops):
        sheet.paste(crop, (index * side, 0))
    output = os.path.splitext(path)[0] + "-crops.png"
    sheet.save(output)
    return output


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("image")
    parser.add_argument("--ascii", type=int, default=96, help="字符图列数（0 = 不打印）")
    parser.add_argument("--crops", type=int, default=0, help="裁切张数（0 = 不生成）")
    arguments = parser.parse_args()

    image = Image.open(arguments.image).convert("RGB")
    rgb = np.asarray(image, dtype=np.float64) / 255.0
    height, width = rgb.shape[:2]
    print(f"尺寸: {width}x{height}")
    print(f"平均亮度: {luminance(rgb).mean():.4f}")
    print(f"亮度标准差: {luminance(rgb).std():.4f}")
    print(f"饱和像素比: {np.mean(np.max(rgb, axis=-1) >= 0.98):.4f}")
    region_table(rgb)
    hue_histogram(rgb)
    if arguments.ascii > 0:
        print("\n亮度字符图:")
        print_ascii(luminance(rgb), arguments.ascii)
    if arguments.crops > 0:
        print("\n裁切:", write_crops(arguments.image, rgb, arguments.crops))
    return 0


if __name__ == "__main__":
    sys.exit(main())
