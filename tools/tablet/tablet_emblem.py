"""绘制设置平板背面的「被咬了一口的红葡萄」徽记（RGBA 贴图）。

为什么画成贴图而不是做成几何：
- 徽记只承担"看见图案"的作用，做成 0.2 mm 的浮雕会引入几百个三角面与一堆
  布尔运算，收益只有掠射角下的一点立体感；
- 贴在平板背中心的小四边形（2 个三角面）配 1024 分辨率，
  纹素密度约 0.14 mm/像素 —— 比把徽记画进壳体大贴图（0.6 mm/像素）清晰 4 倍以上。

画法：每颗葡萄按**球面法线**做假光照（n·L 明暗 + 高光 + 边缘暗环），
再整体叠一条自上而下的反射渐变，让红色看起来像"上过漆的金属"而不是平涂。
所有元素先按 [SUPERSAMPLE] 倍画，最后 LANCZOS 缩到目标尺寸做抗锯齿。

坐标约定：本模块内部一律用**画布像素**，y 轴向下（PIL 约定），
画布边长由 `canvas` 传入；`BASE_CANVAS` 是各尺寸常量的定义基准，按 `canvas / BASE_CANVAS` 缩放。
"""

from __future__ import annotations

import numpy as np
from PIL import Image, ImageDraw

# 输出边长（像素）。1024 在 0.14 m 的徽记上约 0.14 mm/像素，近距离看不出像素块。
TEXTURE_SIZE = 1024

# 先按 2 倍画再缩：PIL 的图元没有抗锯齿，超采样是最省事又不糊的办法。
SUPERSAMPLE = 2

# 下面这些尺寸常量都以 2048 px 画布为基准定义，实际使用时按 canvas / BASE_CANVAS 缩放
BASE_CANVAS = 2048

# 葡萄球体半径（基准画布像素）
GRAPE_RADIUS = 152.0

# 行间距 / 列间距（半径倍数）：1.50 / 1.72 是试出来的"能看出是一串、又不糊成一团"的比例
# （1.42 / 1.62 时果子重叠过多，整串读起来像一个红色块）
ROW_STEP = 1.50
COLUMN_STEP = 1.72

# 每行颗数：4-3-2-1 的倒三角，最容易被认成"一串葡萄"
ROW_COUNTS = (4, 3, 2, 1)

# 果串第一行中心的高度（基准画布比例）
BUNCH_TOP = 0.375

# 葡萄本体基色（sRGB 0–1）：偏冷的暗红，避免看起来像塑料
GRAPE_BASE_RGB = np.array([0.60, 0.09, 0.12])

# 主光方向（画布坐标，y 向下，所以"左上"是 (-0.45, -0.55)）
KEY_LIGHT = np.array([-0.45, -0.55, 0.70])
KEY_LIGHT = KEY_LIGHT / np.linalg.norm(KEY_LIGHT)

# 补光方向（右下）：金属感主要来自这一侧的反光边
FILL_LIGHT = np.array([0.55, 0.65, 0.52])
FILL_LIGHT = FILL_LIGHT / np.linalg.norm(FILL_LIGHT)

# 描边：每颗葡萄先画一个略大的暗红圆，再画本体 —— 果子之间与轮廓外都会留下暗缝，
# 缩到几十像素时图形仍然清楚（不做描边时红色贴在银白背板上会"发糊"）
OUTLINE_SCALE = 1.07
OUTLINE_RGB = np.array([0.15, 0.02, 0.03])

# 咬痕：圆心（画布比例）与半径（半径倍数）
BITE_CENTER = (0.715, 0.525)
BITE_RADIUS = 1.50

# 果柄 / 叶片颜色（比果肉更暗，读起来像同一种红色金属的阴影面）
STEM_RGB = np.array([0.28, 0.05, 0.06])
LEAF_RGB = np.array([0.40, 0.06, 0.07])


def _scaled(canvas: int) -> float:
    """基准画布 → 实际画布的缩放系数。"""
    return canvas / BASE_CANVAS


def grape_centers(canvas: int) -> list[tuple[float, float]]:
    """算出一串葡萄每颗的中心（画布像素，y 向下）。"""
    unit = _scaled(canvas)
    radius = GRAPE_RADIUS * unit
    cx = canvas * 0.5
    top_y = canvas * BUNCH_TOP
    centers: list[tuple[float, float]] = []
    for row, count in enumerate(ROW_COUNTS):
        row_width = (count - 1) * COLUMN_STEP * radius
        for index in range(count):
            x = cx - row_width * 0.5 + index * COLUMN_STEP * radius
            y = top_y + row * ROW_STEP * radius
            centers.append((x, y))
    return centers


def _shade_grape(size: int, radius: float) -> np.ndarray:
    """画一颗葡萄，返回 (size, size, 4) 的浮点 RGBA（0–1）。

    用球面法线的假光照而不是径向渐变：径向渐变只能画出同心圆，
    真实葡萄的高光偏离几何中心、边缘还有一圈反光 —— 那才是"有质感"的来源。
    """
    axis = (np.arange(size) + 0.5 - size * 0.5) / radius
    nx, ny = np.meshgrid(axis, axis)
    radius_sq = nx * nx + ny * ny
    nz = np.sqrt(np.clip(1.0 - radius_sq, 0.0, 1.0))

    diffuse = np.clip(nx * KEY_LIGHT[0] + ny * KEY_LIGHT[1] + nz * KEY_LIGHT[2], 0.0, 1.0)
    fill = np.clip(nx * FILL_LIGHT[0] + ny * FILL_LIGHT[1] + nz * FILL_LIGHT[2], 0.0, 1.0)
    # 主光高光：指数越高越锐（40 ≈ 湿润果皮的亮斑大小）
    specular = np.power(diffuse, 40.0)

    color = GRAPE_BASE_RGB[None, None, :] * (0.30 + 0.95 * diffuse)[..., None]
    color = color + np.array([1.00, 0.62, 0.60])[None, None, :] * (0.50 * np.power(fill, 12.0))[..., None]
    color = color + np.array([1.00, 0.90, 0.88])[None, None, :] * (0.80 * specular)[..., None]
    # 边缘暗环 + 极边缘反光：球体轮廓在背景上才不会"贴纸感"
    rim = np.clip((radius_sq - 0.86) / 0.14, 0.0, 1.0)
    color = color * (1.0 - 0.45 * rim)[..., None]
    color = color + np.array([0.55, 0.10, 0.10])[None, None, :] * (0.25 * rim)[..., None]

    alpha = np.clip((1.0 - np.sqrt(radius_sq)) * radius * 1.5, 0.0, 1.0)
    rgba = np.concatenate([np.clip(color, 0.0, 1.0), alpha[..., None]], axis=2)
    return rgba


def _solid_disc(size: int, rgb: np.ndarray) -> np.ndarray:
    """画一个实心圆（带 1 px 抗锯齿），用于描边底。"""
    axis = (np.arange(size) + 0.5 - size * 0.5) / (size * 0.5 - 0.5)
    nx, ny = np.meshgrid(axis, axis)
    distance = np.hypot(nx, ny)
    alpha = np.clip((1.0 - distance) * size * 0.5, 0.0, 1.0)
    rgba = np.zeros((size, size, 4), dtype=np.float32)
    rgba[..., :3] = rgb[None, None, :]
    rgba[..., 3] = alpha
    return rgba


def _paste(dst: np.ndarray, sprite: np.ndarray, cx: float, cy: float) -> None:
    """把 sprite 以中心 (cx, cy) 叠到 dst 上（标准 source-over）。"""
    height, width = sprite.shape[:2]
    x0 = int(round(cx - width * 0.5))
    y0 = int(round(cy - height * 0.5))
    canvas = dst.shape[0]
    # 裁掉越界部分（叶子 / 果柄可能贴边）
    sx0, sy0 = max(0, -x0), max(0, -y0)
    x0, y0 = max(0, x0), max(0, y0)
    x1, y1 = min(canvas, int(round(cx + width * 0.5))), min(canvas, int(round(cy + height * 0.5)))
    if x1 <= x0 or y1 <= y0:
        return
    piece = sprite[sy0 : sy0 + (y1 - y0), sx0 : sx0 + (x1 - x0)]
    target = dst[y0:y1, x0:x1]
    src_alpha = piece[..., 3:4]
    dst_alpha = target[..., 3:4]
    out_alpha = src_alpha + dst_alpha * (1.0 - src_alpha)
    safe = np.maximum(out_alpha, 1e-6)
    rgb = (piece[..., :3] * src_alpha + target[..., :3] * dst_alpha * (1.0 - src_alpha)) / safe
    target[..., :3] = rgb
    target[..., 3:4] = out_alpha


def _draw_stem(draw: ImageDraw.ImageDraw, canvas: int) -> None:
    """画果柄：从果串顶部中间向上、再向右弯，末端接叶子根部。"""
    unit = _scaled(canvas)
    cx = canvas * 0.5
    top = canvas * BUNCH_TOP - GRAPE_RADIUS * unit * 0.35
    width = max(4, int(canvas * 0.011))
    points = []
    for step in range(21):
        t = step / 20.0
        # 二次贝塞尔：起点（果串顶心）→ 控制点（偏右）→ 终点（右上方，接叶子根部）
        px = (1 - t) ** 2 * cx + 2 * (1 - t) * t * (cx + canvas * 0.070) + t**2 * (cx + canvas * 0.105)
        py = (1 - t) ** 2 * top + 2 * (1 - t) * t * (top - canvas * 0.080) + t**2 * (top - canvas * 0.120)
        points.append((px, py))
    draw.line(points, fill=tuple(int(v * 255) for v in STEM_RGB) + (255,), width=width, joint="curve")


def _draw_leaf(draw: ImageDraw.ImageDraw, canvas: int) -> None:
    """在果柄末端画一片小叶子（叶脉用一条亮线暗示）。

    只为了让图形能被认成"葡萄"而不是"一堆红球"，所以做得很克制：
    单色深红、没有细节，长度约为果串宽度的 1/4。
    """
    unit = _scaled(canvas)
    cx = canvas * 0.605
    cy = canvas * BUNCH_TOP - canvas * 0.120
    length = canvas * 0.190
    width = canvas * 0.062
    outline = []
    for step in range(25):
        t = step / 24.0
        outline.append((cx + length * t, cy - width * np.sin(np.pi * t) ** 0.85))
    for step in range(25):
        t = 1.0 - step / 24.0
        outline.append((cx + length * t, cy + width * np.sin(np.pi * t) ** 0.85 * 0.72))
    draw.polygon(outline, fill=tuple(int(v * 255) for v in LEAF_RGB) + (255,))
    vein = tuple(int(min(1.0, v * 1.6) * 255) for v in LEAF_RGB) + (220,)
    draw.line(
        [(cx, cy), (cx + length * 0.92, cy - width * 0.06)],
        fill=vein,
        width=max(2, int(canvas * 0.0032)),
    )


def build_emblem_texture(size: int = TEXTURE_SIZE) -> Image.Image:
    """生成徽记贴图（RGBA，图案外透明）。"""
    canvas = size * SUPERSAMPLE
    unit = _scaled(canvas)
    radius = GRAPE_RADIUS * unit
    layer = np.zeros((canvas, canvas, 4), dtype=np.float32)

    # 1) 果柄与叶子先画：让果串的前两颗压住果柄根部，看起来才是"长在果串后面"
    props = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    props_draw = ImageDraw.Draw(props)
    _draw_stem(props_draw, canvas)
    _draw_leaf(props_draw, canvas)
    layer[..., :] = np.asarray(props, dtype=np.float32) / 255.0

    # 2) 每颗葡萄：先铺略大的暗圆做描边，再画本体（后画的压住前一颗的边，形成果间暗缝）
    outline_size = int(radius * 2 * OUTLINE_SCALE) + 4
    outline_disc = _solid_disc(outline_size, OUTLINE_RGB)
    grape_size = int(radius * 2) + 4
    grape_sprite = _shade_grape(grape_size, radius)
    for cx, cy in grape_centers(canvas):
        _paste(layer, outline_disc, cx, cy)
        _paste(layer, grape_sprite, cx, cy)

    # 3) 咬痕：从 alpha 上挖掉一个圆，再在切口边缘补一圈暗红
    #    （只挖 alpha 不补边时，看起来像"被裁掉一角"而不是"被咬了一口"）
    grid = np.arange(canvas) + 0.5
    gx, gy = np.meshgrid(grid, grid)
    bite_r = BITE_RADIUS * radius
    distance = np.hypot(gx - canvas * BITE_CENTER[0], gy - canvas * BITE_CENTER[1])
    bite_alpha = np.clip((bite_r - distance) * 1.5, 0.0, 1.0)
    layer[..., 3:4] = layer[..., 3:4] * (1.0 - bite_alpha[..., None])
    bite_edge = np.clip(1.0 - np.abs(distance - bite_r) / max(2.0, radius * 0.045), 0.0, 1.0)
    edge_mask = (bite_edge * (layer[..., 3] > 0.02))[..., None]
    layer[..., :3] = layer[..., :3] * (1.0 - edge_mask) + OUTLINE_RGB[None, None, :] * edge_mask

    image = Image.fromarray((np.clip(layer, 0.0, 1.0) * 255).astype(np.uint8), mode="RGBA")
    return image.resize((size, size), Image.LANCZOS)


def save_preview(texture: Image.Image, path) -> None:
    """把贴图铺在深色底上另存一张预览（只为人工检查形状是否可读）。"""
    background = Image.new("RGBA", texture.size, (28, 30, 34, 255))
    background.alpha_composite(texture)
    background.convert("RGB").save(path)
