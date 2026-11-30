"""按两张正交参考视图放样生成悬浮载具机体（hover car）的 GLB。

为什么不用 Tripo 生成这个形状：单张俯视图重建要靠模型**猜体积**，实测把
俯视轮廓的四个瓣鼓成了四角星、厚度填到参考的 1.95 倍（`vehicle/hover_car/v1`，
见 `docs/bugs/`）。多视图重建也试过两轮（v2 / v3）：**它只能复现输入里已有的
细节**，四视图由粗放样体投影而来时，出来的还是同样粗的形体（见
`tools/asset/out/vehicle/hover_car/SOURCE.md`）。而本项目已经有俯视 + 侧视两张
正交视图，平放向的轮廓与竖直向的轮廓已经完整确定了外形 ——
这属于 [asset-sourcing] 的第 1 档「自建 / 程序化」，不该交给 AI 猜。

算法（两视图放样 / loft）：
    1. 从俯视图逐列取横向半宽 `halfWidth(u)`，u 为归一化前后位置（0=尾，1=头）；
    2. 从侧视图逐列取上轮廓 `topY(u)` 与下轮廓 `bottomY(u)`（已换算成 y 向上）；
    3. 每个站位生成一个横截面：`x = halfWidth * sin(phi)`，
       `y = yMid + (上/下) * (1 - |sin(phi)|^n)^(1/n)`，n 由该截面的厚宽比给出
       （机身 2.4、翼展薄处降到 2.05，翅膀才有刀刃感），phi 扫一圈闭合；
    4. 座舱：俯视暗椭圆给出横向半宽 `canopyHalfWidth(u)`，侧视上轮廓相对重平滑基线
       的凸起量给出舱盖高度 `canopyRise(u)`，顶面叠加椭圆衰减凸包；
    5. 推进器：侧视蓝光簇心给出前后位置，腹面对称叠加余弦钟形凸包；
    6. **细节层**（`--plain` 可关）：环向拼缝凹槽、推进器井（凸包中间挖回去）、
       1024² UV 图集（座舱玻璃 / 板缝线 / 喷口发光）。

坐标系：本地 **y 向上、z 前后（长轴）、x 左右**；左右对称由构造保证
（x 恒为 ±halfWidth 的对称采样），最终缩放成 `--length` 米长、底面 y=0。

预算：1 材质 / 1 张 1024² 反照率 + 1 张 1024² 自发光 / ≤ 8000 三角面。

用法：
    python tools/asset/build_hover_car.py                      # 细节版 → body_v4.glb
    python tools/asset/build_hover_car.py --plain              # 素模 → body_v1.glb
    python tools/asset/build_hover_car.py --stations 84 --segments 46
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
import trimesh

REPO_ROOT = Path(__file__).resolve().parents[2]

DEFAULT_TOP = REPO_ROOT / "docs/resources/vehicle/refs/hover_top_clean.png"
DEFAULT_SIDE = REPO_ROOT / "docs/resources/vehicle/refs/hover_left_clean.png"
DEFAULT_DETAIL_OUT = REPO_ROOT / "tools/asset/out/vehicle/hover_car/body_v4.glb"
DEFAULT_PLAIN_OUT = REPO_ROOT / "tools/asset/out/vehicle/hover_car/body_v1.glb"

# 参考图里的绿幕判据：G 明显高于 R/B 即背景
GREEN_MARGIN_R = 20
GREEN_MARGIN_B = 15
# 座舱暗椭圆判据：三通道最大值低于它算"座舱玻璃"（实测车身最亮 ≈ 240）
CANOPY_DARK_MAX = 110

# 截面饱满度：2.0 = 椭圆截面，越大侧面越"方"。2.4 让机身像整体铸件而不是香肠；
# 薄截面（翼展）降到 2.05，否则翅膀边会鼓成"D"形，失掉参考图里的刀刃感。
SECTION_FULLNESS_FULL = 2.40
SECTION_FULLNESS_THIN = 2.05
# 厚宽比（截面高 / 截面宽）低于它就开始往"薄"那档插值；0.10 ≈ 高 10 cm 对半宽 1 m
SECTION_THIN_ASPECT = 0.10
# 座舱横截面衰减指数：1.5 接近半球，偏大会变成"梯形鼓包"
CANOPY_FALLOFF = 1.5
# 推进器凸包衰减：用余弦钟形 `0.5*(1+cos(pi*d))`，中心正好等于实测凸出量、边缘斜率 0
POD_RIM_SCALE = 1.20
# 推进器井：在凸包中间按这个半径比例挖回去，形成"环形喷口 + 凹底"
POD_DISH_SCALE = 0.70
POD_DISH_DEPTH_SCALE = 0.95  # 井深 / 凸包深度：挖到几乎回到平滑腹线，留下环形唇口
# 凸包增益：实测凸出量 = "0.05 L 平滑基线 − 实测下轮廓"，那条基线为压掉辉光尖刺而抹得较平，
# 顺带把仓体本身也抹平了（只剩 45 mm）。放大到 ~2 倍才还原侧视图里"吊在腹下的两个仓"。
# 只放大凸包、井深按同比例放大，所以井仍是"环形唇口 + 凹底"。
POD_BULGE_GAIN = 4.2

# 环向拼缝：沿机长的位置（u=0 尾 / 1 头），取自参考图可见的横缝间距关系
SEAM_POSITIONS = (0.205, 0.4525, 0.698, 0.852)
# 缝宽（u 的半宽）：0.005 L ≈ 2.3 cm 半宽。放样站位间距约 0.012 L，
# 所以每条缝要额外插 2 个站位才能在几何上真的凹下去
SEAM_HALF_WIDTH_U = 0.005
SEAM_DEPTH_FRAC = 0.0009  # 4 mm 级凹槽：太深邃会像台阶，太浅看不出来
SEAM_EXTRA_STATIONS = 2

# 纵向肩线（从机顶起算的角度，左右对称）：只画在贴图上，几何上做不出 2 cm 宽的槽
SHOULDER_PHI_DEG = (58.0, 122.0)
# 贴图线宽（纹理像素）
SEAM_LINE_PX = 1.8
SHOULDER_LINE_PX = 1.4
# 相邻蒙皮块的亮度差：板缝之外最有效的"分板"线索
PANEL_TONE_STEP = 0.018
# 舱口 / 进气缝（u 区间 + 绕机身角度区间，贴图里画成描边矩形，左右各一份）
PANEL_HATCHES = (
    (0.585, 0.650, 20.0, 40.0),
    (0.700, 0.752, 26.0, 44.0),
)
PANEL_VENTS = (
    (0.795, 0.855, 10.0, 26.0),
)

ATLAS_PX = 1024
# 座舱玻璃在俯视遮罩里是深色椭圆，几何上舱盖边界按它收缩一点，留出一圈唇口
CANOPY_GLASS_INSET = 0.94


def load_mask(path: Path) -> tuple[np.ndarray, np.ndarray]:
    """读图并返回 (RGB 数组, 绿幕判据下的实体掩膜)。"""
    from PIL import Image

    image = Image.open(path).convert("RGB")
    array = np.asarray(image).astype(np.int16)
    r, g, b = array[:, :, 0], array[:, :, 1], array[:, :, 2]
    solid = ~((g > r + GREEN_MARGIN_R) & (g > b + GREEN_MARGIN_B))
    return array, solid


def column_profiles(mask: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """逐列取上/下边界与像素数；空列填 NaN。

    返回 (top_row, bottom_row, count)，行号向下增大。
    """
    width = mask.shape[1]
    top = np.full(width, np.nan)
    bottom = np.full(width, np.nan)
    count = np.zeros(width)
    for column in range(width):
        rows = np.where(mask[:, column])[0]
        if rows.size:
            top[column] = rows.min()
            bottom[column] = rows.max()
            count[column] = rows.size
    return top, bottom, count


def mask_bbox(mask: np.ndarray) -> tuple[int, int, int, int]:
    ys, xs = np.where(mask)
    return int(ys.min()), int(ys.max()) + 1, int(xs.min()), int(xs.max()) + 1


def gaussian_kernel(sigma_samples: float) -> np.ndarray:
    radius = max(1, int(round(3 * sigma_samples)))
    offsets = np.arange(-radius, radius + 1, dtype=float)
    kernel = np.exp(-0.5 * (offsets / sigma_samples) ** 2)
    return kernel / kernel.sum()


def smooth(values: np.ndarray, sigma_frac: float, samples: int) -> np.ndarray:
    """按"长度分数"给的高斯平滑；两端用边缘复制，避免端点被拉向 0。"""
    filled = values.copy()
    missing = np.isnan(filled)
    if missing.any():
        # 缺列（理论上不该有）用最近有效值填，避免 NaN 扩散到整条剖面
        index = np.arange(filled.size)
        filled[missing] = np.interp(index[missing], index[~missing], filled[~missing])
    kernel = gaussian_kernel(max(1.0, sigma_frac * samples))
    padded = np.pad(filled, (kernel.size // 2, kernel.size // 2), mode="edge")
    return np.convolve(padded, kernel, mode="valid")


def resample(values: np.ndarray, count: int) -> np.ndarray:
    """把按列给的剖面重采样到 count 个等距样本（u 从 0 到 1）。"""
    positions = np.linspace(0.0, values.size - 1, count)
    return np.interp(positions, np.arange(values.size), values)


def glow_clusters(
    side_rgb: np.ndarray,
    side_mask: np.ndarray,
    x0: int,
    x1: int,
    length_px: int,
) -> list[dict]:
    """在侧视图里找蓝色辉光簇（推进器的自发光面），返回归一化中心与宽度。

    为什么用辉光定位推进器而不是用轮廓凹陷：辉光是推进器唯一的可见标记，
    它直接给出前后位置与直径；轮廓凹陷会被机身腹线和辉光渗色同时干扰。
    判据：B 通道明显高于 R 且足够亮（白瓷车身的 B 不会比 R 高 25 级）。
    """
    region = side_rgb[:, x0:x1]
    mask = side_mask[:, x0:x1]
    red = region[:, :, 0]
    blue = region[:, :, 2]
    glow = (blue > 170) & (blue > red + 25) & mask
    columns = np.where(glow.any(axis=0))[0]
    if columns.size == 0:
        return []

    # 按列聚类：中间断开超过 20 px 视为两处推进器
    splits = np.where(np.diff(columns) > 20)[0]
    clusters = []
    for group in np.split(columns, splits + 1):
        if group.size < 20:
            continue
        clusters.append(
            {
                "center": (group.min() + group.max()) / 2 / length_px,
                "width": (group.max() - group.min() + 1) / length_px,
            }
        )
    return clusters


def build_profiles(top_path: Path, side_path: Path, resolution: int = 1000) -> dict:
    """把两张参考图解析成放样需要的剖面函数（全部用"长度分数"为单位）。

    返回的数组等距铺在 u ∈ [0, 1] 上，供 `sample()` 按任意站位取值 ——
    细节层需要非均匀站位（拼缝处加密），不能在建剖面时就把站位定死。
    """
    top_rgb, top_mask = load_mask(top_path)
    side_rgb, side_mask = load_mask(side_path)

    ty0, ty1, tx0, tx1 = mask_bbox(top_mask)
    sy0, sy1, sx0, sx1 = mask_bbox(side_mask)
    length_top = tx1 - tx0
    length_side = sx1 - sx0

    # 俯视：前后向 = 图像 x；座舱暗椭圆给出横向半宽
    plan_top, plan_bottom, _ = column_profiles(top_mask[ty0:ty1, tx0:tx1])
    plan_half_width = (plan_bottom - plan_top + 1) / 2 / length_top

    canopy = top_rgb[ty0:ty1, tx0:tx1].max(axis=2) < CANOPY_DARK_MAX
    canopy &= top_mask[ty0:ty1, tx0:tx1]
    canopy_top, canopy_bottom, canopy_count = column_profiles(canopy)
    canopy_half = np.where(canopy_count > 0, (canopy_bottom - canopy_top + 1) / 2 / length_top, 0.0)
    canopy_half = np.where(np.isnan(canopy_half), 0.0, canopy_half)
    canopy_half = smooth(canopy_half, 0.02, length_top)

    # 侧视：前后向 = 图像 x，**方向与俯视一致**（两张参考图里左端同为细尖的机首）。
    # 判据：侧视轮廓镜像后对自身的 IoU 只有 0.794，不翻转时放样体与参考侧视吻合度远高于翻转（见
    # `.tmp-vehicle/verify_model.py`）。
    # 注意座舱并不完全对齐（俯视暗椭圆中心 0.544 L、侧视脊线峰 0.470 L，差 0.07 L）：
    # 两张参考图是分别生成的，轮廓是硬约束、座舱位置是软的，以轮廓为准。
    side_top, side_bottom, _ = column_profiles(side_mask[sy0:sy1, sx0:sx1])
    lowest = side_bottom.max()
    top_up = (lowest - side_top) / length_side
    bottom_up = (lowest - side_bottom) / length_side
    # 辉光会侵入实体轮廓：用中等平滑基线兜住（0.05 L ≈ 23 cm），
    # 既能盖掉辉光尖刺，又保留腹部真实的隆起；再小会把辉光当机身、再大就把腹部抹平。
    top_used = smooth(top_up, 0.006, length_side)
    bottom_raw = smooth(bottom_up, 0.004, length_side)
    bottom_used = smooth(bottom_up, 0.05, length_side)

    clusters = glow_clusters(side_rgb, side_mask, sx0, sx1 + 1, length_side)

    grid = np.linspace(0.0, 1.0, resolution)
    half_width = resample(plan_half_width, resolution)
    canopy_w = resample(canopy_half, resolution)
    top_y = resample(top_used, resolution)
    bottom_y = resample(bottom_used, resolution)
    bottom_detail = resample(bottom_raw, resolution)

    # 推进器：位置与直径来自侧视辉光；凸出量 = 同一条平滑基准与实测下轮廓之差。
    # 这样 "平滑腹面 − 凸出量" 正好回到参考轮廓，总高不会凭空多出一截。
    pods = []
    for cluster in clusters:
        u = cluster["center"]
        radius = max(0.5 * cluster["width"], 0.02)
        depth = float(np.interp(u, grid, bottom_y - bottom_detail))
        if depth <= 1e-5:
            continue
        pods.append({"u": u, "depth": depth, "radius": radius})

    # 机身基面（抹掉舱盖隆起）与舱盖高度
    body_top = smooth(top_y, 0.10, resolution)
    canopy_rise = np.clip(top_y - body_top, 0.0, None)
    # 舱盖只允许出现在俯视暗椭圆的横向范围内，避免整条中线都鼓起来
    canopy_rise = np.where(canopy_w > 1e-4, canopy_rise, 0.0)

    # 端部收尖：掩膜两端各只占几列，直接归零保证放样闭合成尖点
    ramp = np.clip(np.minimum(grid, 1.0 - grid) / 0.012, 0.0, 1.0)
    half_width = half_width * ramp
    # 竖直方向也要收：只收横向会在端部留下一条竖边（参考图两端是 1 px 级的刀口）
    tip_taper = np.clip(np.minimum(grid, 1.0 - grid) / 0.022, 0.0, 1.0) ** 0.7

    return {
        "u": grid,
        "half_width": half_width,
        "canopy_half_width": canopy_w,
        "top_y": top_y,
        "body_top_y": body_top,
        "canopy_rise": canopy_rise,
        "bottom_y": bottom_y,
        "bottom_detail_y": bottom_detail,
        "tip_taper": tip_taper,
        "pods": pods,
        "plan_half_width_px": plan_half_width,
        "length_px": {"plan": length_top, "side": length_side},
    }


def station_grid(profiles: dict, stations: int, detailed: bool) -> np.ndarray:
    """生成站位 u 列表：等距铺底，再在每条拼缝处加密两档。

    为什么必须非均匀：拼缝槽宽 2.3 cm，等距 84 站时站距 ≈ 5.5 cm，
    槽会跨 3 个站位而变成一段宽凹坡；加密后槽才有"窄缝"的斜率。
    """
    base = np.linspace(0.0, 1.0, stations)
    if not detailed:
        return base
    extra = []
    for seam in SEAM_POSITIONS:
        for step in range(1, SEAM_EXTRA_STATIONS + 1):
            offset = SEAM_HALF_WIDTH_U * 0.55 * step
            extra.extend([seam - offset, seam + offset])
    merged = np.unique(np.clip(np.concatenate([base, np.array(extra)]), 0.0, 1.0))
    return merged


def sample(profiles: dict, u: np.ndarray) -> dict:
    """把连续剖面重采样到任意站位数组上。"""
    grid = profiles["u"]
    return {
        "half_width": np.interp(u, grid, profiles["half_width"]),
        "canopy_w": np.interp(u, grid, profiles["canopy_half_width"]),
        "canopy_rise": np.interp(u, grid, profiles["canopy_rise"]),
        "top_y": np.interp(u, grid, profiles["top_y"]),
        "body_top": np.interp(u, grid, profiles["body_top_y"]),
        "bottom_y": np.interp(u, grid, profiles["bottom_y"]),
        "tip_taper": np.interp(u, grid, profiles["tip_taper"]),
    }


def section_points(profile: dict, u: np.ndarray, phi: np.ndarray) -> np.ndarray:
    """按 (站位 × 角度) 生成曲面点阵，形状 [N, M, 3]。

    截面公式：`x = w·sinφ`；上半个用 `(1-|sinφ|^n)^(1/n)` 收口，n 越大越"方"。
    n 随该截面的厚宽比在 2.40 → 2.05 之间插值，薄翼展处得到刀刃状边缘。
    """
    sin_phi = np.sin(phi)
    cos_phi = np.cos(phi)
    height = profile["top_y"] - profile["bottom_y"]
    aspect = np.divide(height, 2.0 * np.maximum(profile["half_width"], 1e-6))
    blend = np.clip((SECTION_THIN_ASPECT - aspect) / SECTION_THIN_ASPECT, 0.0, 1.0)
    fullness = SECTION_FULLNESS_FULL + (SECTION_FULLNESS_THIN - SECTION_FULLNESS_FULL) * blend

    points = np.zeros((u.size, phi.size, 3), dtype=float)
    for i in range(u.size):
        width = profile["half_width"][i]
        mid = 0.5 * (profile["top_y"][i] + profile["bottom_y"][i])
        upper = (profile["body_top"][i] - mid) * profile["tip_taper"][i]
        lower = (mid - profile["bottom_y"][i]) * profile["tip_taper"][i]
        exponent = fullness[i]
        lateral = (1.0 - np.abs(sin_phi) ** exponent) ** (1.0 / exponent)

        x = width * sin_phi
        y = np.where(cos_phi >= 0, mid + upper * lateral, mid - lower * lateral)

        # 舱盖：顶面叠加椭圆衰减凸包，中线处正好抬到参考上轮廓
        if profile["canopy_w"][i] > 1e-4 and profile["canopy_rise"][i] > 1e-6:
            ratio = np.clip(np.abs(x) / profile["canopy_w"][i], 0.0, 1.0)
            bump = profile["canopy_rise"][i] * (1.0 - ratio**2) ** CANOPY_FALLOFF
            y = np.where(cos_phi >= 0, y + bump, y)

        # 推进器：腹面对称叠加余弦钟形凸包（x 方向按镜像各来一个）
        for pod in profile["pods"]:
            du = (u[i] - pod["u"]) / (pod["radius"] * POD_RIM_SCALE)
            if abs(du) >= 1.0:
                continue
            for side in (-1.0, 1.0):
                offset = side * max(0.0, width - pod["radius"] * POD_RIM_SCALE)
                dx = (x - offset) / (pod["radius"] * POD_RIM_SCALE)
                distance = np.clip(np.sqrt(du**2 + dx**2), 0.0, 1.0)
                bulge = pod["depth"] * POD_BULGE_GAIN * 0.5 * (1.0 + np.cos(np.pi * distance))
                y = np.where(cos_phi < 0, y - bulge, y)

        points[i, :, 0] = x
        points[i, :, 1] = y
        points[i, :, 2] = u[i]
    return points


def grid_normals(points: np.ndarray) -> np.ndarray:
    """由点阵算单位法线（外法线），形状 [N, M, 3]。

    沿站位与角度各取一次差分再叉乘；角度方向按周期边界回绕，避免接缝处法线塌掉。
    """
    along = np.gradient(points, axis=0)
    around = np.roll(points, -1, axis=1) - np.roll(points, 1, axis=1)
    normals = np.cross(along, around)
    length = np.linalg.norm(normals, axis=2, keepdims=True)
    normals = normals / np.maximum(length, 1e-12)

    # 朝向修正：截面的外法线必须远离截面中轴
    mid = 0.5 * (points[:, :, 1].max(axis=1, keepdims=True) + points[:, :, 1].min(axis=1, keepdims=True))
    radial = np.stack([points[:, :, 0], points[:, :, 1] - mid, np.zeros_like(points[:, :, 2])], axis=2)
    sign = np.sign((normals * radial).sum(axis=2, keepdims=True))
    return normals * np.where(sign == 0, 1.0, sign)


def detail_offsets(profile: dict, u: np.ndarray, segments: int, detailed: bool) -> np.ndarray:
    """细节层的法向位移（负数 = 往里凹），形状 [N, M]。

    三种细节都做成"沿法线方向的亚厘米级位移"，不新增拓扑：
      1. 环向拼缝——按 u 的高斯槽，深度 4 mm；
      2. 推进器井——凸包中间按余弦钟形挖回去，留下环形唇口；
      3. 座舱边缘——舱盖边界处一圈浅槽，让玻璃读起来是嵌进去的。
    """
    if not detailed:
        return np.zeros((u.size, segments))

    phi = 2 * np.pi * np.arange(segments) / segments
    offsets = np.zeros((u.size, segments))

    # 1. 环向拼缝
    for seam in SEAM_POSITIONS:
        t = np.abs(u - seam) / SEAM_HALF_WIDTH_U
        groove = np.clip(1.0 - t**2, 0.0, None) ** 2
        offsets -= SEAM_DEPTH_FRAC * groove[:, None]

    # 2. 推进器井（只挖腹面，且只挖凸包中间，唇口留给凸包自己）
    for pod in profile["pods"]:
        du = (u - pod["u"]) / (pod["radius"] * POD_RIM_SCALE)
        for side in (-1.0, 1.0):
            for j in range(segments):
                if np.cos(phi[j]) >= 0:
                    continue  # 只动腹面
                width = profile["half_width"]
                offset_x = side * np.maximum(0.0, width - pod["radius"] * POD_RIM_SCALE)
                x = width * np.sin(phi[j])
                dx = (x - offset_x) / (pod["radius"] * POD_RIM_SCALE)
                distance = np.sqrt(du**2 + dx**2)
                t = np.clip(distance / POD_DISH_SCALE, 0.0, 1.0)
                well = np.clip(1.0 - t**2, 0.0, None) ** 0.9
                offsets[:, j] -= pod["depth"] * POD_BULGE_GAIN * POD_DISH_DEPTH_SCALE * well

    # 3. 座舱边缘浅槽：在舱盖横向边界 ±1 个角步长附近压一道 2 mm 的槽
    if segments >= 8:
        for i, uu in enumerate(u):
            if profile["canopy_w"][i] <= 1e-4 or profile["half_width"][i] <= 1e-6:
                continue
            ratio = min(1.0, profile["canopy_w"][i] / profile["half_width"][i])
            edge = np.arcsin(ratio)
            for j in range(segments):
                delta = min(abs(phi[j] - edge), abs(phi[j] - (np.pi - edge)))
                band = np.clip(1.0 - (delta / (2 * np.pi / segments * 1.35)) ** 2, 0.0, None)
                offsets[i, j] -= 0.0018 * (band**2)
    return offsets


def loft(points: np.ndarray, u: np.ndarray, segments: int) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """把 [N, M, 3] 点阵连成四边形再三角化，两端用截面质心收口成尖点。

    同时给出 UV：横向 = 机长，纵向 = 绕机身一圈，机顶落在 v=0.25。
    **UV 接缝要复制一列顶点**：绕一圈的最后一格把 v 从 ≈1.23 跳回 0.25，
    若共用顶点，光栅化会在这一条带上横跨整张贴图（实测表现为机身上一条斜向
    深色宽带）。所以 j=0 复制一份、v=1.25，只给最后一格用。
    """
    stations = points.shape[0]
    flat = points.reshape(-1, 3)
    faces = []
    # 非接缝格：s = 0 … segments-2（接缝那一格留到复制列之后单独补）
    for i in range(stations - 1):
        for s in range(segments - 1):
            a = i * segments + s
            b = a + 1
            c = b + segments
            d = a + segments
            faces.append([a, b, c])
            faces.append([a, c, d])

    # 接缝复制列（j=0 → v=1.25），只被最后一格使用
    seam_offset = len(flat)
    flat = np.vstack([flat, points[:, 0, :]])
    for i in range(stations - 1):
        a = i * segments + (segments - 1)
        b = seam_offset + i
        c = seam_offset + i + 1
        d = (i + 1) * segments + (segments - 1)
        faces.append([a, b, c])
        faces.append([a, c, d])

    faces = np.array(faces, dtype=np.int64)

    tip_front = len(flat)
    front_center = flat[(stations - 1) * segments : stations * segments].mean(axis=0)
    flat = np.vstack([flat, front_center.reshape(1, 3)])
    tip_rear = len(flat)
    rear_center = flat[0:segments].mean(axis=0)
    flat = np.vstack([flat, rear_center.reshape(1, 3)])

    front_faces = []
    rear_faces = []
    for s in range(segments):
        s_next = (s + 1) % segments
        front_faces.append([(stations - 1) * segments + s, (stations - 1) * segments + s_next, tip_front])
        rear_faces.append([s_next, s, tip_rear])
    faces = np.vstack([faces, np.array(front_faces, dtype=np.int64), np.array(rear_faces, dtype=np.int64)])

    v = 0.25 + np.arange(segments) / segments
    uv = np.zeros((len(flat), 2))
    uv[: stations * segments, 0] = np.repeat(u, segments)
    uv[: stations * segments, 1] = np.tile(v, stations)
    uv[seam_offset : seam_offset + stations, 0] = u
    uv[seam_offset : seam_offset + stations, 1] = 0.25 + 1.0
    uv[tip_front] = (1.0, 0.5)
    uv[tip_rear] = (0.0, 0.5)
    return flat, faces, uv


def paint_atlas(profile: dict, u: np.ndarray, detailed: bool) -> tuple[np.ndarray, np.ndarray]:
    """在 (u, φ) 参数域里直接画 1024² 反照率与自发光图集。

    这块曲面本身就是矩形参数域，所以不需要 UV 展开工具：每一列对应一个站位，
    每一行对应绕机身一圈的角度，画出来的线天然贴着几何走。

    画的东西：白瓷底 + 机顶/腹部明暗渐变、座舱深色玻璃 + 亮唇口、
    环向拼缝细线、纵向肩线、推进器井的深色内壁与自发光环。
    """
    from PIL import Image

    px = ATLAS_PX
    grid = profile["u"]
    columns = ((np.arange(px) + 0.5) / px)[None, :]
    rows = ((np.arange(px) + 0.5) / px)[:, None]
    phi = (rows - 0.25) * 2.0 * np.pi
    phi_mod = np.mod(phi, 2.0 * np.pi)
    sin_phi = np.sin(phi_mod)
    cos_phi = np.cos(phi_mod)
    degrees = np.degrees(phi_mod)

    half = np.interp(columns, grid, profile["half_width"])
    canopy_w = np.interp(columns, grid, profile["canopy_half_width"])
    x = half * sin_phi

    body_color = np.array([0.935, 0.935, 0.950])
    glass_color = np.array([0.045, 0.058, 0.075])
    rim_color = np.array([0.70, 0.72, 0.75])
    glow_color = np.array([0.42, 0.78, 1.00])

    # 底色：机顶略亮、腹部略暗（读作环境遮蔽）；翼展最外侧再压一点，读作翼缘转折
    shade = 0.90 + 0.11 * np.clip(cos_phi, 0.0, 1.0) - 0.06 * np.clip(-cos_phi, 0.0, 1.0)
    shade = shade - 0.07 * np.clip(np.abs(sin_phi) - 0.86, 0.0, 0.14) / 0.14

    # 分块色调：相邻两块蒙皮差 ±1.8% 的亮度，比任何贴图细节都更能读出"这是一块块板"
    panel_index = np.zeros_like(columns)
    for seam in SEAM_POSITIONS:
        panel_index = panel_index + (columns > seam).astype(float)
    tone = 1.0 + PANEL_TONE_STEP * (np.mod(panel_index, 2.0) * 2.0 - 1.0)

    color = body_color[None, None, :] * (shade * tone)[:, :, None]

    # 座舱玻璃：深色 + 边缘亮唇口 + 唇口内侧一道细暗线
    glass_half = canopy_w * CANOPY_GLASS_INSET
    upper = cos_phi >= 0
    inside = upper & (np.abs(x) <= glass_half)
    lip = upper & (np.abs(x) > glass_half) & (np.abs(x) <= canopy_w)
    glass_tone = np.broadcast_to(0.90 + 0.50 * np.clip(cos_phi, 0.0, 1.0), (px, px))
    color[inside] = glass_color[None, None, :] * glass_tone[inside][:, None]
    color[lip] = rim_color

    # 环向拼缝：暗线 + 紧邻高光，读作板缝两侧壁；接缝处再压 1 px 的深线
    for seam in SEAM_POSITIONS:
        distance = np.abs(columns - seam) * px
        color = np.where((distance < SEAM_LINE_PX)[:, :, None], color * 0.52, color)
        color = np.where(
            ((distance >= SEAM_LINE_PX) & (distance < SEAM_LINE_PX * 2.6))[:, :, None],
            color * 1.06,
            color,
        )

    # 纵向肩线：只在中段，前后收尖处不上线
    if detailed:
        body_mid = (columns > 0.14) & (columns < 0.88)
        for target in (SHOULDER_PHI_DEG[0], 360.0 - SHOULDER_PHI_DEG[0],
                       SHOULDER_PHI_DEG[1], 360.0 - SHOULDER_PHI_DEG[1]):
            delta = np.abs(degrees - target) * px / 360.0
            color = np.where(((delta < SHOULDER_LINE_PX) & body_mid)[:, :, None], color * 0.62, color)
            color = np.where(
                ((delta >= SHOULDER_LINE_PX) & (delta < SHOULDER_LINE_PX * 2.4) & body_mid)[:, :, None],
                color * 1.05,
                color,
            )

    # 舱口 / 进气缝：UV 域里就是矩形，画成"描边 + 内凹填充"，两侧各一份
    def rectangle(u0, u1, phi0, phi1, width_px):
        inside_u = (columns >= u0) & (columns <= u1)
        inside_phi = (degrees >= phi0) & (degrees <= phi1)
        border = (
            (np.minimum(np.abs(columns - u0), np.abs(columns - u1)) * px < width_px)
            | (np.minimum(np.abs(degrees - phi0), np.abs(degrees - phi1)) * px / 360.0 < width_px)
        )
        return inside_u & inside_phi, inside_u & inside_phi & border

    for u0, u1, phi0, phi1 in PANEL_HATCHES:
        for mirror in (phi0, 360.0 - phi1):
            area, border = rectangle(u0, u1, mirror, mirror + (phi1 - phi0), SEAM_LINE_PX * 1.1)
            color = np.where(area[:, :, None], color * 0.975, color)
            color = np.where(border[:, :, None], color * 0.60, color)

    for u0, u1, phi0, phi1 in PANEL_VENTS:
        for mirror in (phi0, 360.0 - phi1):
            area, border = rectangle(u0, u1, mirror, mirror + (phi1 - phi0), SEAM_LINE_PX)
            slit = area & (np.mod((degrees - mirror) / max(phi1 - phi0, 1e-6) * 4.0, 1.0) < 0.45)
            color = np.where(border[:, :, None], color * 0.45, color)
            color = np.where(slit[:, :, None], color * 0.30, color)

    # 推进器井：内壁压暗，井口一圈自发光
    emissive = np.zeros((px, px, 3), dtype=float)
    for pod in profile["pods"]:
        for side in (-1.0, 1.0):
            offset = side * np.maximum(0.0, half - pod["radius"] * POD_RIM_SCALE)
            inner_r = max(pod["radius"] * POD_RIM_SCALE * POD_DISH_SCALE, 1e-6)
            distance = np.sqrt((columns - pod["u"]) ** 2 + (x - offset) ** 2) / inner_r
            well = (cos_phi < 0) & (distance < 1.0)
            wall = np.clip(1.0 - distance**2, 0.0, 1.0) ** 0.7
            color = np.where(well[:, :, None], color * (0.16 + 0.34 * wall)[:, :, None], color)
            ring = well & (distance > 0.58) & (distance < 0.86)
            core = well & (distance <= 0.58)
            emissive[ring] = glow_color
            emissive[core] = glow_color * 0.12

    return (
        Image.fromarray((np.clip(color, 0.0, 1.0) * 255).astype(np.uint8)),
        Image.fromarray((np.clip(emissive, 0.0, 1.0) * 255).astype(np.uint8)),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="按俯视 + 侧视正交图放样生成悬浮载具机体")
    parser.add_argument("--top", default=str(DEFAULT_TOP), help="俯视参考图（已去水印、绿幕）")
    parser.add_argument("--side", default=str(DEFAULT_SIDE), help="侧视参考图（已去水印、绿幕）")
    parser.add_argument("--output", default=None, help="输出 GLB 路径（默认按细节档位取名）")
    parser.add_argument("--length", type=float, default=4.6, help="机长（米），沿本地 z")
    parser.add_argument("--stations", type=int, default=None, help="等距站位基数（拼缝处再加密）")
    parser.add_argument("--segments", type=int, default=None, help="每个截面的采样数")
    parser.add_argument("--plain", action="store_true", help="只出素模：无细节层、无贴图")
    args = parser.parse_args(argv)

    detailed = not args.plain
    output = Path(args.output) if args.output else (DEFAULT_DETAIL_OUT if detailed else DEFAULT_PLAIN_OUT)
    # 素模沿用第一版的分辨率，便于与 body_v1 逐面比对；细节版靠拼缝加密站位
    stations = args.stations if args.stations else (64 if detailed else 76)
    segments = args.segments if args.segments else (46 if detailed else 52)

    profiles = build_profiles(Path(args.top), Path(args.side))
    u = station_grid(profiles, stations, detailed)
    profile = sample(profiles, u)
    profile["pods"] = profiles["pods"]

    phi = 2 * np.pi * np.arange(segments) / segments
    points = section_points(profile, u, phi)

    if detailed:
        offsets = detail_offsets(profile, u, segments, detailed)
        normals = grid_normals(points)
        # 位移沿外法线：负偏移 = 往机身里凹（拼缝、井、舱盖唇槽）
        points = points + normals * offsets[:, :, None]

    vertices, faces, uv = loft(points, u, segments)

    # 归一化：长轴缩放成 --length，左右居中、底面贴 y=0
    span = vertices[:, 2].max() - vertices[:, 2].min()
    scale = args.length / span
    vertices = vertices * scale
    vertices[:, 2] -= (vertices[:, 2].max() + vertices[:, 2].min()) / 2
    vertices[:, 0] -= (vertices[:, 0].max() + vertices[:, 0].min()) / 2
    vertices[:, 1] -= vertices[:, 1].min()

    # 统一朝向：按有向体积判断内外，反了就翻面（否则渲染出来是内壁）
    mesh = trimesh.Trimesh(vertices=vertices, faces=faces, process=False)
    if mesh.volume < 0:
        mesh.invert()

    if detailed:
        base_image, emissive_image = paint_atlas(profiles, u, detailed)
        mesh.visual = trimesh.visual.TextureVisuals(
            uv=uv,
            material=trimesh.visual.material.PBRMaterial(
                name="vehicle_hull",
                baseColorFactor=[255, 255, 255, 255],
                baseColorTexture=base_image,
                emissiveFactor=[255, 255, 255],
                emissiveTexture=emissive_image,
                metallicFactor=0.06,
                roughnessFactor=0.42,
            ),
        )
    else:
        mesh.visual = trimesh.visual.TextureVisuals(
            material=trimesh.visual.material.PBRMaterial(
                name="ceramic_white",
                baseColorFactor=[0.93, 0.93, 0.95, 1.0],
                metallicFactor=0.0,
                roughnessFactor=0.55,
            )
        )

    output.parent.mkdir(parents=True, exist_ok=True)
    mesh.export(output, file_type="glb")

    size = vertices.max(axis=0) - vertices.min(axis=0)
    print(f"[ok  ] {output}")
    print(f"       三角面 {len(faces)}  顶点 {len(vertices)}  站位 {u.size}  截面采样 {segments}")
    print(f"       尺寸 x={size[0]:.3f} y={size[1]:.3f} z={size[2]:.3f} m（长/宽 {size[2]/size[0]:.3f}，长/高 {size[2]/size[1]:.3f}）")
    print("       参考：长/宽 1.950 · 长/高 4.357")
    for pod in profiles["pods"]:
        print(f"       推进器 u={pod['u']:.3f} 凸出 {pod['depth']:.4f}L 半径 {pod['radius']:.4f}L（左右各一）")
    print(json.dumps({"pods": profiles["pods"]}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
