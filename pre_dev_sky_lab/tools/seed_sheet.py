"""把同一形态、不同 seed 的渲染图拼成一张带标注的联系表（contact sheet）。

## 为什么需要

「同一形态的星系会不会又变成同一个模板」不能靠看一两张图判断：需要把 6–12 个 seed
并排放，一眼看出旋臂条数、环的有无、臂刺形态、核球形状是否真的各不相同。
`flight-frames` 自带 `--sheet`，但 `galaxy-scene` 一次只出一张，所以单独有这个脚本。

## 用法

```powershell
python tools/seed_sheet.py `
  --pattern "out/galaxy-scene-barred_spiral-seed*-720x720-sheet2.png" `
  --labels tools/seed_labels_barred_spiral.txt `
  --out out/galaxy-scene-barred-spiral-seeds-sheet.png `
  --columns 3
```

<!-- 上面的 12 张图由 `galaxy-scene --width 720 --height 720 --inclination 55 --fov 24 --tag sheet2`
     逐 seed 生成；标注文件放 `tools/` 而不是 `out/`，因为 `out/` 是可重建产物目录。 -->

## 标注文件格式

每行 `SEED <序号> :: <说明>`；`::` 之后原样画在缩略图下方。没有标注也能跑（只写 seed）。

## 产物

一张 RGB PNG。缩略图之间留缝、底部压一条深色说明带，避免亮星系互相"糊"在一起。
"""

import argparse
import glob
import re

from PIL import Image, ImageDraw, ImageFont

# Windows 自带的中文字体；找不到时退回 PIL 默认位图字体（中文会变方框，但不会崩）。
FONT_CANDIDATES = (
    "C:/Windows/Fonts/msyh.ttc",
    "C:/Windows/Fonts/msyhl.ttc",
    "C:/Windows/Fonts/simhei.ttf",
)

LABEL_LINE = re.compile(r"SEED\s+(\d+)\s*::\s*(.*)")
SEED_IN_PATH = re.compile(r"seed(\d+)")


def load_font(size):
    """按字号取一个能显示中文的字体；全都不存在时用默认字体。"""
    for path in FONT_CANDIDATES:
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    return ImageFont.load_default()


def load_labels(path):
    """解析标注文件 → {seed: 说明}。文件不存在时返回空表。"""
    labels = {}
    if not path:
        return labels
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            match = LABEL_LINE.search(line.strip())
            if match:
                labels[int(match.group(1))] = match.group(2).strip()
    return labels


def collect_images(pattern):
    """按文件名里的 seed 数字排序，保证联系表的顺序与 seed 一致。"""
    paths = []
    for path in glob.glob(pattern):
        match = SEED_IN_PATH.search(path)
        if match:
            paths.append((int(match.group(1)), path))
    if not paths:
        raise SystemExit(f"没有匹配到图片：{pattern}")
    paths.sort(key=lambda item: item[0])
    return paths


def wrap_text(text, font, max_width, draw):
    """按像素宽度折行——中文没有空格，只能逐字累加。"""
    lines = []
    current = ""
    for character in text:
        candidate = current + character
        if draw.textlength(candidate, font=font) <= max_width or not current:
            current = candidate
        else:
            lines.append(current)
            current = character
    if current:
        lines.append(current)
    return lines


def main():
    parser = argparse.ArgumentParser(description="把多 seed 渲染图拼成带标注的联系表")
    parser.add_argument("--pattern", required=True, help="图片 glob，文件名需含 seed<数字>")
    parser.add_argument("--labels", default=None, help="标注文件（每行 'SEED n :: 说明'）")
    parser.add_argument("--out", required=True, help="输出 PNG 路径")
    parser.add_argument("--columns", type=int, default=4, help="列数（默认 4）")
    parser.add_argument("--cell-width", type=int, default=560, help="单元格宽（默认 560）")
    parser.add_argument("--gap", type=int, default=10, help="缩略图之间的缝（默认 10 px）")
    args = parser.parse_args()

    labels = load_labels(args.labels)
    entries = collect_images(args.pattern)

    cell_width = args.cell_width
    # 缩略图按第一张的宽高比缩放，其余图同尺寸（同一批命令出图，比例一致）。
    with Image.open(entries[0][1]) as probe:
        aspect = probe.height / probe.width
    cell_height = round(cell_width * aspect)

    title_font = load_font(20)
    body_font = load_font(17)
    # 说明最多画三行；超出截断，避免某一行文字把整张表撑高。
    max_label_lines = 3
    label_height = 26 + max_label_lines * 22

    columns = max(1, args.columns)
    rows = (len(entries) + columns - 1) // columns
    sheet_width = columns * cell_width + (columns + 1) * args.gap
    sheet_height = rows * (cell_height + label_height) + (rows + 1) * args.gap
    sheet = Image.new("RGB", (sheet_width, sheet_height), (10, 11, 14))
    draw = ImageDraw.Draw(sheet)

    for index, (seed, path) in enumerate(entries):
        column = index % columns
        row = index // columns
        left = args.gap + column * (cell_width + args.gap)
        top = args.gap + row * (cell_height + label_height + args.gap)

        with Image.open(path) as image:
            thumbnail = image.convert("RGB").resize((cell_width, cell_height), Image.LANCZOS)
        sheet.paste(thumbnail, (left, top))

        draw.text((left + 2, top + cell_height + 4), f"seed {seed}", font=title_font, fill=(235, 238, 245))
        description = labels.get(seed, "")
        if description:
            y = top + cell_height + 28
            for line in wrap_text(description, body_font, cell_width - 4, draw)[:max_label_lines]:
                draw.text((left + 2, y), line, font=body_font, fill=(168, 176, 192))
                y += 22

    sheet.save(args.out, optimize=True)
    print(f"联系表：{args.out}（{len(entries)} 张，{columns} 列）")


if __name__ == "__main__":
    main()
