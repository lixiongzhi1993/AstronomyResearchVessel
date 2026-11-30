"""把地形贴图候选预览拼成带标签的对照页（选型用，不进产品）。

输入：``.tmp-shots/survey/`` 下的预览图（由 ``fetch_texture_candidates.py`` 抓取）
      与 ``.tmp-shots/`` 下的实机截图。
输出：``.tmp-shots/survey/sheet-01…06.png``，每类地形一行、每行 2–3 个候选。

每格标注「资产名 / 来源 / 物理边长 / 生成方式」，因为**平铺边长不匹配会把石子拉长**，
这一点比图本身更容易出错。

用法::

    python tools/asset/make_texture_sheets.py
"""

import os

from PIL import Image, ImageDraw, ImageFont

SURVEY_DIR = os.path.join(".tmp-shots", "survey")
SHOTS_DIR = ".tmp-shots"

# 中文字体：Windows 自带；换机器时改这里。
FONT_REGULAR = "C:/Windows/Fonts/msyh.ttc"
FONT_BOLD = "C:/Windows/Fonts/msyhbd.ttc"

# 实机截图里「贴图开/关差异最大」的 512×512 窗口（2026-11-29 由 on/off 差分定位）。
GROUND_WINDOW = (1408, 1520, 1920, 2032)


def survey_path(name: str) -> str:
    """返回 survey 目录下的绝对/相对路径。"""
    return os.path.join(SURVEY_DIR, name)


def paste_contained(canvas: Image.Image, image: Image.Image, box: tuple) -> None:
    """等比缩放进 box 并居中，留黑边；避免宽图被拉成立方体。"""
    left, top, width, height = box
    scale = min(width / image.size[0], height / image.size[1])
    target = (max(1, int(image.size[0] * scale)), max(1, int(image.size[1] * scale)))
    scaled = image.resize(target, Image.LANCZOS)
    canvas.paste(
        scaled,
        (left + (width - target[0]) // 2, top + (height - target[1]) // 2),
    )


def draw_sheet(title: str, subtitle: str, rows: list, out_name: str,
               cell: int = 330, gap: int = 16) -> None:
    """画一张对照页。

    ``rows`` 形如 ``[(行标题, [(标注, 图片路径), ...]), ...]``，
    标注里允许用 ``\\n`` 换行，最多三行。
    """
    columns = max(len(items) for _, items in rows)
    top = 118
    row_height = cell + 74
    width = gap + columns * (cell + gap)
    height = top + len(rows) * row_height + gap

    canvas = Image.new("RGB", (width, height), (22, 24, 28))
    draw = ImageDraw.Draw(canvas)
    draw.text((gap, 16), title, font=ImageFont.truetype(FONT_BOLD, 30), fill=(255, 238, 196))
    draw.text((gap, 58), subtitle, font=ImageFont.truetype(FONT_REGULAR, 18), fill=(150, 160, 175))
    font_row = ImageFont.truetype(FONT_BOLD, 21)
    font_cell = ImageFont.truetype(FONT_REGULAR, 16)

    y = top
    for row_title, items in rows:
        if row_title:
            draw.text((gap, y), row_title, font=font_row, fill=(120, 205, 255))
        y += 30
        x = gap
        for label, path in items:
            if path and os.path.exists(path):
                paste_contained(canvas, Image.open(path).convert("RGB"), (x, y, cell, cell))
            else:
                draw.rectangle([x, y, x + cell, y + cell], fill=(58, 30, 30))
                draw.text((x + 10, y + 10), "缺图", font=font_cell, fill=(200, 120, 120))
            for line_index, line in enumerate(label.split("\n")):
                draw.text((x + 4, y + cell + 8 + line_index * 21), line, font=font_cell, fill=(222, 222, 222))
            x += cell + gap
        y += row_height

    canvas.save(survey_path(out_name))
    print(f"saved {survey_path(out_name)} {canvas.size}")


def crop_reference_frames() -> tuple:
    """从实机 on/off 截图裁同一块地面，作为「当前状态」参照。

    注意：这两个姿态下地面几乎是平的（反照率只有约 ±5 级摆动），
    所以这张参照本身也说明了「光换图不够」。
    """
    on_src = os.path.join(SHOTS_DIR, "t4-11-on.png")
    off_src = os.path.join(SHOTS_DIR, "t4-12-off.png")
    tuned_src = os.path.join(SHOTS_DIR, "near-tuned2.png")

    on_path = off_path = tuned_path = None
    if os.path.exists(on_src):
        on_path = survey_path("game-nearfield.png")
        Image.open(on_src).convert("RGB").crop(GROUND_WINDOW).resize((512, 512), Image.LANCZOS).save(on_path)
    if os.path.exists(off_src):
        off_path = survey_path("game-nearfield-off.png")
        Image.open(off_src).convert("RGB").crop(GROUND_WINDOW).resize((512, 512), Image.LANCZOS).save(off_path)
    if os.path.exists(tuned_src):
        tuned_path = survey_path("game-tuned.png")
        image = Image.open(tuned_src).convert("RGB")
        width, height = image.size
        side = min(width, height)
        image.crop(
            ((width - side) // 2, (height - side) // 2, (width + side) // 2, (height + side) // 2)
        ).resize((512, 512), Image.LANCZOS).save(tuned_path)
    return on_path, off_path, tuned_path


def sheet_scan() -> None:
    """① 实拍 / 扫描 PBR 候选，按地形类型分行。"""
    draw_sheet(
        "① 实拍 / 扫描 PBR 地面材质（CC0）候选",
        "ambientCG 全部 CC0；Poly Haven 为 8K 实拍扫描 CC0。「物理边长」= 这张图真实覆盖多大，决定平铺尺寸。",
        [
            ("细砾石 / 碎石（当前使用 Gravel022）", [
                ("Gravel022　ambientCG\n1.5m｜合成(非扫描)｜现用", survey_path("acg-Gravel022.png")),
                ("gravel_floor　Poly Haven\n2.25m｜实拍扫描", survey_path("ph-gravel_floor.png")),
                ("clean_pebbles　Poly Haven\n2.0m｜实拍扫描", survey_path("ph-clean_pebbles.png")),
            ]),
            ("砾石 · 颗粒更大 / 明暗更强", [
                ("Gravel023　ambientCG\n1.5m｜扫描砾石重制(亮)", survey_path("acg-Gravel023.png")),
                ("Gravel024　ambientCG\n1.5m｜扫描砾石重制(暗)", survey_path("acg-Gravel024.png")),
                ("bicolour_gravel　Poly Haven\n1.9m｜实拍扫描", survey_path("ph-bicolour_gravel.png")),
            ]),
            ("沙 / 沙砾", [
                ("coast_sand_03　Poly Haven\n3.0m｜实拍扫描", survey_path("ph-coast_sand_03.png")),
                ("sandy_gravel　Poly Haven\n2.1m｜实拍扫描", survey_path("ph-sandy_gravel.png")),
                ("（可选补：纯细沙 1.5m）", None),
            ]),
            ("干土 / 土夹石（火星、荒漠更贴）", [
                ("Ground103　ambientCG\n~3m｜实拍扫描｜棕土", survey_path("acg-Ground103.png")),
                ("Ground068　ambientCG\n~3m｜实拍扫描｜土+苔+石", survey_path("acg-Ground068.png")),
                ("brown_mud　Poly Haven\n1.3m｜实拍扫描", survey_path("ph-brown_mud.png")),
            ]),
            ("岩石 / 坡积 / 植被土", [
                ("Rocks011　ambientCG\n~3m｜合成岩坡", survey_path("acg-Rocks011.png")),
                ("cliff_side　Poly Haven\n1.83m｜实拍扫描", survey_path("ph-cliff_side.png")),
                ("aerial_grass_rock　Poly Haven\n15m｜实拍扫描（远景）", survey_path("ph-aerial_grass_rock.png")),
            ]),
        ],
        "sheet-01-scan.png",
    )


def sheet_procedural() -> None:
    """② 程序化节点材质（Material Maker）。"""
    draw_sheet(
        "② 程序化节点材质（Material Maker，工具 MIT / 材质 CC0 或 CC-BY）",
        "可从节点图重生成、参数可调（颗粒尺度 / 石缝宽 / 侵蚀强度），且能顺带导出高度图给视差用。",
        [
            ("土 / 碎石类", [
                ("#82 Dirt 01　CC0\n土 + 碎石 + 沙", survey_path("mm-82.png")),
                ("#228 Rocky ground　CC0\n岩 + 土", survey_path("mm-228.png")),
                ("#74 Forest Ground　CC0\n林地表土", survey_path("mm-74.png")),
            ]),
            ("沙 / 岩石类", [
                ("#153 Desert Sand　CC0\n沙丘", survey_path("mm-153.png")),
                ("#73 Interesting Rock　CC0\n岩面", survey_path("mm-73.png")),
                ("#107 Simple Red Rock　CC0\n红岩（火星感）", survey_path("mm-107.png")),
            ]),
            ("可复用的「侵蚀」节点（做法本身）", [
                ("#127 Hydraulic Erosion　CC0\n水力侵蚀节点", survey_path("mm-127.png")),
                ("（留空）", None),
                ("（留空）", None),
            ]),
        ],
        "sheet-02-procedural.png",
    )


def sheet_ai() -> None:
    """③ AI 生成 PBR（StableMaterials）。"""
    draw_sheet(
        "③ AI 生成 PBR（StableMaterials，CVPR 2026，权重 openrail）",
        "文本或图片提示 → 一次出 basecolor + normal + height + roughness + metallic，可指定无缝（tileable）。",
        [
            ("论文样例（生成结果渲染）", [
                ("teaser：多材质总览", survey_path("sm-teaser.png")),
                ("batch 045 渲染", survey_path("sm-b045.png")),
                ("batch 093 渲染", survey_path("sm-b093.png")),
            ]),
            ("", [
                ("batch 046 渲染", survey_path("sm-b046.png")),
                ("（留空）", None),
                ("（留空）", None),
            ]),
        ],
        "sheet-03-ai.png",
        cell=360,
    )


def sheet_usage() -> None:
    """④ 用法层：宏观变异与视差。"""
    draw_sheet(
        "④ 用法层：同一张贴图，用法不同观感差一个量级",
        "左：只平铺一次（我们现在就是这样）；中：宏观变异打散重复；右：视差按高度图偏移 UV，接缝处真的「有厚度」。",
        [
            ("宏观变异（UE 官方教程：单张草地贴图 前 / 后）", [
                ("同一张图，未做 vs 做了宏观变异\n（左半 / 右半）", survey_path("ue-macro.png")),
                ("视差映射：按高度图偏移 UV，\n砖缝看起来「有深度」", survey_path("parallax_mapping.png")),
                ("陡视差 / POM：多步步进，\n掠射角不再穿帮", survey_path("parallax_mapping_steep_parallax_mapping.png")),
            ]),
        ],
        "sheet-04-usage.png",
        cell=360,
    )


def sheet_current(on_path: str, off_path: str, tuned_path: str) -> None:
    """⑤ 本项目当前实机参照。"""
    if not on_path:
        return
    draw_sheet(
        "⑤ 本项目当前实机（参照）",
        "同一落点、俯角 18° 的 512×512 裁切（由 on/off 差分定位差异最大的地面窗口）。"
        "这张姿态下地面几乎无起伏，反照率只有约 ±5 级摆动。",
        [("现在", [
            ("贴图开（Gravel022，权重 1.0）", on_path),
            ("贴图关（surface texture 0）", off_path),
            ("此前调参中间态（对照）", tuned_path),
        ])],
        "sheet-05-current.png",
        cell=420,
    )


# 项目内出现过的「更细石子感」中间态：文件名 + 时间即追溯标识。
PROJECT_HISTORY = [
    ("near-tuned2.png\n04:43 近场调优（B1+B2 参数）", "near-tuned2.png"),
    ("near-tuned2-zoom.png\n05:45 同一版放大裁切", "near-tuned2-zoom.png"),
    ("near-ripple.png\n05:14 叠加波纹试验", "near-ripple.png"),
    ("near-b1b2-crop.png\n04:23 B1+B2 裁切", "near-b1b2-crop.png"),
    ("near-tuned2-small.png\n05:45 缩略", "near-tuned2-small.png"),
    ("crop-near-ground-near.png\n23:34 换贴图前的地面近景", "crop-near-ground-near.png"),
]


def sheet_history() -> None:
    """⑥ 项目内已出现过的中间态，供指认。"""
    cell, gap, columns = 420, 18, 3
    rows = (len(PROJECT_HISTORY) + columns - 1) // columns
    width = gap + columns * (cell + gap)
    height = 96 + rows * (cell + 62)
    canvas = Image.new("RGB", (width, height), (22, 24, 28))
    draw = ImageDraw.Draw(canvas)
    draw.text((gap, 16), "⑥ 项目内已出现过的「更细石子感」中间态（请指认）",
              font=ImageFont.truetype(FONT_BOLD, 28), fill=(255, 238, 196))
    draw.text((gap, 56), "文件名 + 时间即为可追溯标识；若你记得的是其中某张，请指出编号。",
              font=ImageFont.truetype(FONT_REGULAR, 17), fill=(150, 160, 175))
    font_cell = ImageFont.truetype(FONT_REGULAR, 15)

    for index, (label, file_name) in enumerate(PROJECT_HISTORY):
        x = gap + (index % columns) * (cell + gap)
        y = 96 + (index // columns) * (cell + 62)
        path = os.path.join(SHOTS_DIR, file_name)
        if os.path.exists(path):
            paste_contained(canvas, Image.open(path).convert("RGB"), (x, y, cell, cell))
        else:
            draw.rectangle([x, y, x + cell, y + cell], fill=(58, 30, 30))
            draw.text((x + 10, y + 10), "缺图", font=font_cell, fill=(200, 120, 120))
        for line_index, line in enumerate(label.split("\n")):
            draw.text((x + 4, y + cell + 6 + line_index * 21), line, font=font_cell, fill=(222, 222, 222))

    canvas.save(survey_path("sheet-06-project-history.png"))
    print(f"saved {survey_path('sheet-06-project-history.png')} {canvas.size}")


def main() -> None:
    os.makedirs(SURVEY_DIR, exist_ok=True)
    on_path, off_path, tuned_path = crop_reference_frames()
    sheet_scan()
    sheet_procedural()
    sheet_ai()
    sheet_usage()
    sheet_current(on_path, off_path, tuned_path)
    sheet_history()


if __name__ == "__main__":
    main()
