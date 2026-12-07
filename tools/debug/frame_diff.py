"""同一机位两帧求差：报告"有多少像素、在画面的哪一块"不同。

用途见 `.cursor/skills/emulator-screenshot`：判断某个开关到底有没有改变画面。
默认输出总量 + 4x4 网格的差异像素占比 + 差异包围盒，便于判断"差异是不是一整块
局部区域"（局部遮挡）还是"整帧都变了"（相机移动 / 重新加载）。

用法：
    python tools/debug/frame_diff.py <a.png> <b.png> [阈值=8]
"""

import sys

from PIL import Image, ImageChops

GRID = 4


def main() -> None:
    path_a, path_b = sys.argv[1], sys.argv[2]
    threshold = int(sys.argv[3]) if len(sys.argv) > 3 else 8
    a = Image.open(path_a).convert("RGB")
    b = Image.open(path_b).convert("RGB")
    if a.size != b.size:
        raise SystemExit(f"尺寸不同：{a.size} vs {b.size}（相机移动过，不能直接求差）")
    width, height = a.size
    diff = ImageChops.difference(a, b).convert("L")
    mask = diff.point(lambda v: 255 if v > threshold else 0)
    total = width * height
    changed = sum(1 for v in mask.getdata() if v)
    bbox = mask.getbbox()
    print(f"# 尺寸 {width}x{height} 阈值 {threshold}")
    print(f"变化像素 {changed} / {total} = {changed * 100.0 / total:.2f}%")
    if bbox:
        print(f"包围盒 {bbox}（宽 {bbox[2] - bbox[0]} 高 {bbox[3] - bbox[1]}）")
    else:
        print("包围盒 无（两帧逐像素一致）")
    print("# 4x4 网格变化占比（%）")
    for row in range(GRID):
        cells = []
        for col in range(GRID):
            box = (
                col * width // GRID,
                row * height // GRID,
                (col + 1) * width // GRID,
                (row + 1) * height // GRID,
            )
            cell = mask.crop(box)
            data = list(cell.getdata())
            hit = sum(1 for v in data if v)
            cells.append(f"{hit * 100.0 / len(data):5.1f}")
        print("  " + " ".join(cells))


if __name__ == "__main__":
    main()
