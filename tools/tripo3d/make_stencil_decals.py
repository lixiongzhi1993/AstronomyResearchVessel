"""生成用于 Blender 模板笔刷（Stencil）的「贴纸」PNG：金色/银色细直线 + 银边暗红船名。

为什么不用笔刷直接画
--------------------
Blender 的画笔涂不出「金属细线」：笔刷只有一个平涂色 + 笔尖衰减，画的线要么毛边、
要么中间一截比两头粗，而且手抖 1 px 在 4096 贴图上就是 1 cm 的偏差。
模板笔刷（Stencil）则是把一张图当透明卡片，按图像素采样 —— 线宽、对称、金属渐变
全部由图片决定，与手抖无关。

本脚本输出的三张图都是 **RGBA / 直通 alpha / sRGB**，透明区 alpha=0
（模板笔刷只画 alpha>0 的像素，所以留白就是「不画」）。

线的长边对应飞船长度
--------------------
默认长边 4096 px = 贴图边长。把模板卡片的宽度对齐到船体全长时，
线在贴图上的粗细正好等于 `--line-width` 像素（默认 10 px ≈ 12 m 船上的 3 cm）。
想要更细的舷线就重新生成一张 `--line-width 4`，不要靠缩放卡片 —— 缩放会让线宽失控。

用法：
    python tools/tripo3d/make_stencil_decals.py                       # 生成全部三张
    python tools/tripo3d/make_stencil_decals.py --line-width 6        # 更细的金/银线
    python tools/tripo3d/make_stencil_decals.py --text SpaceTraveler --font-weight 800
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

try:
    import numpy as np
    from PIL import Image, ImageDraw, ImageFont
except ImportError:  # pragma: no cover - 环境问题直接说清楚
    raise SystemExit("需要 numpy 与 Pillow：pip install numpy pillow")


# ---------------------------------------------------------------------------
# 金属色带
# ---------------------------------------------------------------------------
# 每条色带是「亮度位置 → sRGB 颜色」的锚点，按线性插值取色。
# 为什么用多段而不是两端插值：真金属的高光是一条窄带（粗糙度低），
# 两端线性插值只会得到「塑料渐变」，看不出金属。
GOLD_RAMP = [
    (0.00, (74, 56, 24)),
    (0.30, (138, 106, 50)),
    (0.62, (196, 160, 92)),
    (0.86, (232, 205, 145)),
    (1.00, (255, 246, 214)),
]
SILVER_RAMP = [
    (0.00, (56, 62, 68)),
    (0.30, (124, 133, 141)),
    (0.62, (176, 185, 194)),
    (0.86, (216, 223, 230)),
    (1.00, (255, 255, 255)),
]

# 横截面亮度分布：u=0 是线的上边缘、u=1 是下边缘（假定光从上方偏斜照下来）。
# 0.12 处的 1.0 是镜面高光带，1.0 处的 0.18 是下边缘的自阴影 ——
# 这两处是「圆棒金属」和「平贴色条」的唯一区别。
LINE_PROFILE = [
    (0.00, 0.34),
    (0.12, 1.00),
    (0.30, 0.72),
    (0.55, 0.47),
    (0.80, 0.28),
    (1.00, 0.18),
]


def _ramp_lookup(ramp: list[tuple[float, tuple[int, int, int]]], values: np.ndarray) -> np.ndarray:
    """按亮度取色带颜色。values 是 0–1 的 float 数组，返回 (...,3) 的 0–255 float。"""
    positions = np.array([p for p, _ in ramp], dtype=np.float32)
    colors = np.array([c for _, c in ramp], dtype=np.float32)
    flat = np.clip(values, 0.0, 1.0).reshape(-1)
    out = np.stack([np.interp(flat, positions, colors[:, i]) for i in range(3)], axis=-1)
    return out.reshape(values.shape + (3,))


def _profile_lookup(values: np.ndarray) -> np.ndarray:
    """按横截面的 u 位置取亮度系数。"""
    positions = np.array([p for p, _ in LINE_PROFILE], dtype=np.float32)
    levels = np.array([v for _, v in LINE_PROFILE], dtype=np.float32)
    return np.interp(np.clip(values, 0.0, 1.0), positions, levels)


def make_metal_line(
    length_px: int,
    line_width_px: int,
    ramp: list[tuple[float, tuple[int, int, int]]],
    *,
    taper_px: int = 28,
    padding_ratio: float = 6.0,
) -> Image.Image:
    """画一条水平金属细线，返回 RGBA 图（上下留白供模板卡片抓取）。

    length_px    : 线的长度（= 图像宽度）
    line_width_px: 线在贴图上的实际像素宽（不要靠缩放改变它）
    taper_px     : 两端 alpha 渐隐长度。0 = 硬切口；留一点渐隐，
                   相邻两次盖章接续时不会出现「一个方头」
    padding_ratio: 画布高度 = line_width * 该系数，留出的透明边便于在视口里抓取
    """
    height = max(int(round(line_width_px * padding_ratio)), line_width_px + 8)
    center_y = (height - 1) / 2.0
    half_width = line_width_px / 2.0

    ys = np.arange(height, dtype=np.float32)
    distance = np.abs(ys - center_y)

    # 覆盖率：像素中心到线边缘的距离决定 alpha（±0.5 px 的软过渡即抗锯齿）
    coverage = np.clip(half_width + 0.5 - distance, 0.0, 1.0)

    # 横截面位置 u：0 = 上边缘，1 = 下边缘
    u = np.clip((ys - (center_y - half_width)) / max(line_width_px, 1), 0.0, 1.0)
    shade = _profile_lookup(u)
    colors = _ramp_lookup(ramp, shade)

    rgba = np.zeros((height, length_px, 4), dtype=np.float32)
    rgba[..., :3] = colors[:, None, :]
    rgba[..., 3] = coverage[:, None] * 255.0

    if taper_px > 0 and length_px > 2 * taper_px:
        # 平滑渐变（smoothstep）而不是线性：线性渐隐的端点在深色船体上会留下可见的"鬼影"
        t = np.linspace(0.0, 1.0, taper_px, dtype=np.float32)
        fade = t * t * (3.0 - 2.0 * t)
        rgba[:, :taper_px, 3] *= fade[None, :]
        rgba[:, -taper_px:, 3] *= fade[::-1][None, :]

    return Image.fromarray(np.clip(rgba, 0, 255).astype(np.uint8), mode="RGBA")


def _layout(
    text: str, font: ImageFont.FreeTypeFont, tracking: int
) -> tuple[list[float], tuple[float, float, float, float], float]:
    """计算逐字偏移与整行**墨迹**边界。

    不能直接用 `font.getlength()` 累加当宽度：字形有左右侧边距，
    Cinzel 的 "r" 在 389 px 字号下 `getlength=260` 但实际墨迹宽 280 ——
    按 advance 宽度开画布，最后一个字母的右半边会被切掉（第一版就切了）。

    返回 (逐字 x 偏移, (墨迹 min_x, min_y, max_x, max_y), 整行 advance)。
    """
    offsets: list[float] = []
    x = 0.0
    min_x = min_y = float("inf")
    max_x = max_y = float("-inf")
    for index, char in enumerate(text):
        offsets.append(x)
        bbox = font.getbbox(char)  # 相对文本原点（anchor="la"）
        if bbox and bbox[2] > bbox[0]:
            min_x = min(min_x, x + bbox[0])
            max_x = max(max_x, x + bbox[2])
            min_y = min(min_y, bbox[1])
            max_y = max(max_y, bbox[3])
        x += font.getlength(char)
        if index != len(text) - 1:
            x += tracking
    if min_x == float("inf"):  # 全是空白字符
        return offsets, (0.0, 0.0, 0.0, 0.0), x
    return offsets, (min_x, min_y, max_x, max_y), x


def _draw_tracked(
    text: str,
    font: ImageFont.FreeTypeFont,
    tracking: int,
    *,
    stroke_width: int = 0,
    canvas_size: tuple[int, int],
    origin: tuple[float, float],
) -> Image.Image:
    """逐字绘制以支持字距（PIL 的 text() 没有 tracking 参数），返回 L 模式蒙版。

    所有蒙版共用同一张画布尺寸与同一个起点 —— 描边宽度不同的两张蒙版必须像素对齐，
    否则相减求「边线环带」时会错位（第一版就踩了这个坑）。
    """
    offsets, _, _ = _layout(text, font, tracking)
    canvas = Image.new("L", canvas_size, 0)
    draw = ImageDraw.Draw(canvas)
    for offset, char in zip(offsets, text):
        draw.text(
            (origin[0] + offset, origin[1]),
            char,
            font=font,
            fill=255,
            stroke_width=stroke_width,
            stroke_fill=255,
            anchor="la",
        )
    return canvas


def _vertical_gradient(size: tuple[int, int], ramp: list[tuple[float, tuple[int, int, int]]]) -> Image.Image:
    """生成一张自上而下的色带渐变图（RGB），用于给银色边线 / 暗红字体上金属光。"""
    width, height = size
    ys = np.linspace(0.0, 1.0, height, dtype=np.float32)
    # 银色需要"自下而上"的镜面：这里只是把色带按高度铺满，具体高光位置由色带锚点决定
    colors = _ramp_lookup(ramp, ys)
    band = np.repeat(colors[:, None, :], width, axis=1)
    return Image.fromarray(np.clip(band, 0, 255).astype(np.uint8), mode="RGB")


def make_text_decal(
    text: str,
    font_path: Path,
    *,
    target_width: int = 2600,
    font_weight: int = 800,
    tracking_ratio: float = 0.16,
    rim_ratio: float = 0.022,
    fill_ramp: list[tuple[float, tuple[int, int, int]]] | None = None,
    rim_ramp: list[tuple[float, tuple[int, int, int]]] | None = None,
    padding_ratio: float = 0.10,
) -> Image.Image:
    """画「暗红字体 + 银色金属描边」的透明贴纸，返回 RGBA 图。

    target_width : 输出宽度（像素）。字号由它反推，保证不同文字长度都不溢出
    rim_ratio    : 银色边线宽度 / 字号。0.022 让银边只占笔画宽度的约 1/3，
                   字体本体（暗红）仍占多数 —— 调大到 0.075 时细笔画会被银边吃光
    tracking_ratio: 字距 / 字号。加宽字距是"奢华感"的主要来源（奢侈品牌几乎都用宽字距）
    """
    # 暗红字体：上亮下暗，模拟被上方光打亮的凸起铭牌
    fill_ramp = fill_ramp or [
        (0.00, (176, 54, 62)),
        (0.45, (122, 34, 40)),
        (1.00, (70, 14, 20)),
    ]
    # 银色边线：多段高光 = 抛光金属
    rim_ramp = rim_ramp or SILVER_RAMP

    # 二分出「最宽但仍放得下 target_width」的字号（从大往小收，避免溢出画布）
    font_size = 1200
    while font_size > 20:
        font = ImageFont.truetype(str(font_path), font_size)
        if font_weight:
            try:
                font.set_variation_by_axes([font_weight])
            except Exception:  # 静态字体会抛，退回默认字重即可
                pass
        tracking = int(round(font_size * tracking_ratio))
        rim = max(2, int(round(font_size * rim_ratio)))
        _offsets, (min_x, _min_y, max_x, _max_y), _advance = _layout(text, font, tracking)
        if (max_x - min_x) + rim * 4 <= target_width:
            break
        font_size = int(font_size * 0.94)

    rim = max(2, int(round(font_size * rim_ratio)))
    outer_rim = rim + max(1, rim // 4)

    offsets, (min_x, min_y, max_x, max_y), _advance = _layout(text, font, tracking)
    pad = outer_rim * 2 + 8
    # 画布按墨迹边界开，起点把 min_x / min_y 抵消掉 —— 否则侧边距会把字切掉
    canvas_size = (
        int(round(max_x - min_x)) + pad * 2,
        int(round(max_y - min_y)) + pad * 2,
    )
    origin = (pad - min_x, pad - min_y)

    # 三层蒙版（同一画布、同一原点）：最外暗边 / 银色轮廓 / 字体本体
    edge_mask = _draw_tracked(
        text, font, tracking, stroke_width=outer_rim, canvas_size=canvas_size, origin=origin
    )
    silver_mask = _draw_tracked(
        text, font, tracking, stroke_width=rim, canvas_size=canvas_size, origin=origin
    )
    body_mask = _draw_tracked(
        text, font, tracking, stroke_width=0, canvas_size=canvas_size, origin=origin
    )

    # 银色底：整块轮廓铺金属渐变
    silver = _vertical_gradient(canvas_size, rim_ramp)
    # 暗红字体：同样铺渐变，再按 body 蒙版盖上去
    red = _vertical_gradient(canvas_size, fill_ramp)

    layer = Image.new("RGBA", canvas_size, (0, 0, 0, 0))
    # 最外一圈极细暗边：银边直接压在灰白船体上会糊成一团，加 1–2 px 暗边才有轮廓
    layer.paste(Image.new("RGBA", canvas_size, (28, 24, 20, 255)), (0, 0), edge_mask)
    layer.paste(silver, (0, 0), silver_mask)
    layer.paste(red, (0, 0), body_mask)

    # 字体内部的上缘高光：把 body 往下移几像素后取差集，做一条更亮的边
    shift = max(2, rim // 2)
    shifted = Image.new("L", canvas_size, 0)
    shifted.paste(body_mask, (0, shift))
    highlight_mask = Image.fromarray(
        np.clip(
            np.asarray(body_mask, dtype=np.int16) - np.asarray(shifted, dtype=np.int16), 0, 255
        ).astype(np.uint8)
    ).point(lambda value: int(value * 0.55))
    layer.paste(Image.new("RGBA", canvas_size, (214, 96, 104, 255)), (0, 0), highlight_mask)

    # alpha 只由轮廓决定（内部完全实心）
    layer.putalpha(Image.eval(edge_mask, lambda value: 255 if value > 8 else 0))

    bbox = layer.getbbox()
    if bbox is None:
        raise SystemExit("文字渲染为空，检查字体是否包含这些字符")
    pad_x = int(round(font_size * padding_ratio))
    pad_y = int(round(font_size * padding_ratio * 0.6))
    bbox = (
        max(0, bbox[0] - pad_x),
        max(0, bbox[1] - pad_y),
        min(layer.width, bbox[2] + pad_x),
        min(layer.height, bbox[3] + pad_y),
    )
    return layer.crop(bbox)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="生成 Blender 模板笔刷用的贴纸 PNG（透明背景）")
    parser.add_argument(
        "--out-dir",
        default="docs/resources/starship/decals",
        help="输出目录（默认 docs/resources/starship/decals）",
    )
    parser.add_argument("--line-length", type=int, default=4096, help="线长像素（= 贴图边长）")
    parser.add_argument(
        "--line-width", type=int, default=10, help="细线宽像素（≈ 船长的 1/410，12 m 船上约 3 cm）"
    )
    parser.add_argument(
        "--bold-width", type=int, default=26, help="粗线宽像素（≈ 船长的 1/158，做分区线用）"
    )
    parser.add_argument("--text", default="SpaceTraveler", help="船名文字")
    parser.add_argument(
        "--font",
        action="append",
        default=None,
        help="字体文件（OFL 开源字体，见 fonts/SOURCE.md）。可重复；"
        "不传则两套风格各出一张：Cinzel（奢华罗马体）与 Orbitron（科幻）",
    )
    parser.add_argument("--font-weight", type=int, default=800, help="可变字体字重 400–900")
    parser.add_argument("--text-width", type=int, default=4096, help="文字贴纸输出宽度")
    args = parser.parse_args(argv)

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    # 每个颜色两条粗细：细线画舷线，粗线画分区 / 中轴。两种都不需要重新生成就能试
    outputs: list[tuple[Path, Image.Image]] = []
    for label, ramp in (("gold", GOLD_RAMP), ("silver", SILVER_RAMP)):
        outputs.append(
            (
                out_dir / f"line-{label}-fine.png",
                make_metal_line(args.line_length, args.line_width, ramp),
            )
        )
        outputs.append(
            (
                out_dir / f"line-{label}-bold.png",
                make_metal_line(args.line_length, args.bold_width, ramp),
            )
        )

    # 不给 --font 时两套风格各出一张，让人眼挑；字体名进文件名，避免互相覆盖
    font_paths = [Path(p) for p in (args.font or [
        "tools/tripo3d/fonts/Cinzel.ttf",
        "tools/tripo3d/fonts/Orbitron.ttf",
    ])]
    for font_path in font_paths:
        if not font_path.is_file():
            raise SystemExit(f"找不到字体：{font_path}")
        suffix = "" if len(font_paths) == 1 else f"-{font_path.stem.lower()}"
        outputs.append(
            (
                out_dir / f"text-spacetraveler{suffix}.png",
                make_text_decal(
                    args.text,
                    font_path,
                    target_width=args.text_width,
                    font_weight=args.font_weight,
                ),
            )
        )

    for path, image in outputs:
        image.save(path, format="PNG", optimize=True)
        bbox = image.getbbox() or (0, 0, 0, 0)
        print(
            f"[ok  ] {path}  {image.width}x{image.height}  "
            f"内容 {bbox[2]-bbox[0]}x{bbox[3]-bbox[1]}  "
            f"{path.stat().st_size/1024:.0f} KB"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())

