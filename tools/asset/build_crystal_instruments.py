"""程序化生成两件「透明水晶 + 折射」乐器：西方大钢琴 + 中国琵琶。

## 需求口径（2026-12-06，用户第三次修正）

- 乐器：**西方大钢琴**、**中国琵琶**；
- 材质：**透明**，并在透明基础上加**光线折射**（用户原话：「还是改回透明状吧，透明材质增加光线折射滤镜试试」）。

三次修正的轨迹（照实记，避免下次又反复）：

| 轮次 | 用户口径 | 本脚本的材质 |
| --- | --- | --- |
| 1 | 「晶莹剔透的水晶 / 钻石」 | 半透明 + 低粗糙度，但**没有**真折射 |
| 2 | 「不是要透明，而是像贝壳内壁 / 珍珠」 | 不透明贝母 + 法线分带晕彩 + 干涉扩展 |
| **3（当前）** | 「改回透明，增加光线折射滤镜」 | **透明 + `KHR_materials_transmission/volume/ior`** |

## 为什么走程序化，而不是 Tripo / 找现成模型

| 路径 | 为什么没选 |
| --- | --- |
| Tripo 生成 | 额度只有 65，单次文生模型实测 110（`balance` 已核对）；更关键的是 Tripo 的贴图是"木纹 / 黑漆"这类照片质感，**材质不是形体**，生成完仍要本地重做 |
| 公开 CC0 模型 | 检索到的钢琴 / 琵琶都是写实木纹件（钢琴 5 218–30 172 面、琵琶 19 534 面且长高比 6.7:1，与真实琵琶 3.2:1 不符）。许可可用，但**形体尺度与风格都要重做**，不能直接进包 |
| 程序化 | 造型全是常量（琴壳轮廓、88 键、品相数量、弦数）；水晶的"多面切割 + 每面独立朝向"正好是低模平面着色的强项，也是折射能读出方向的前提；零额度、可复跑、面数与朝向可控 |

这跟 `build_telescope.py` 是同一类判断（见 `model-generation` 技能路径 D++）：
**构造能写成常量时，不要用生成去掷骰子。**

## 造型依据

- **大钢琴**：琴壳平面轮廓 = 直边（spine）+ 弧尾（tail）；键盘在 −Z 前方，琴盖沿直边铰链
  掀开 30°；88 键 = 52 白键 + 36 黑键，按真实 MIDI 黑白键分布摆放（黑键骑在白键缝上）。
  三角面预算按乐器类（≤ 8 000）。
- **琵琶**：梨形音箱（最宽处在下 1/4）+ 向后仰的琴颈 + 4 弦 + 6 相（颈）+ 24 品（面）。
  真实琵琶全长约 1.03 m，**不是**检索到的那个 1.91 m 长条。

## 坐标与单位（全部是米）

| 资产 | 原点 | 朝向 | 尺寸（宽 × 高 × 深） |
| --- | --- | --- | --- |
| `crystal_piano_v2.glb` | 底面中心（`y = 0`） | 键盘朝 **−Z** | 1.52 × 1.78 × 2.08（含开盖与键盘） |
| `crystal_pipa_v2.glb` | 底面中心（`y = 0`） | 琴面朝 **−Z** | 0.32 × 1.02 × 0.13 |

## 材质（透明 + 折射）

**只写一套机制**：材质保持 `OPAQUE`，透明度全部由 `KHR_materials_transmission` 提供。

| 扩展 / 字段 | 值 | 作用 |
| --- | --- | --- |
| `KHR_materials_transmission` | `transmissionFactor = 0.68` | 光泽透射：把背后的画面弯折着透过来 |
| `KHR_materials_volume` | `thickness 0.15 m`、`attenuationColor` 淡冷青、`attenuationDistance 0.18 m` | 按厚度染色，做出"晶体有体积"的深浅 |
| `KHR_materials_ior` | `1.55` | 折射率，决定光线被弯折多少 |
| `KHR_materials_clearcoat` | `clearcoat 1.0`、`clearcoatRoughness 0.03` | 表面一层锐利镜面反射 —— **薄壳模型能读出形体的关键** |
| `KHR_materials_iridescence` | `factor 0.35` | 折射边缘的彩边 |

`roughness = 0.05`、`metallic = 0`、`doubleSided = true`。

### 三个必须知道的事实（都是实测踩出来的）

1. **不能再叠 `alphaMode = BLEND`**。第一版做过"alpha 0.62 兜底 + transmission 0.94"，
   结果两者把透明度**乘了两遍**：模型在格子背景上直接消失，只剩一圈淡边
   （2026-12-06，three.js r160 + 折射检验室实测）。glTF 规范同样要求 transmission 材质为 OPAQUE。
   **代价**：不认扩展的加载器会看到不透明件（白瓷感），不是半透明 —— 这一点不藏。
2. **没有 clearcoat 的水晶在暗环境里读不出形体**。薄壳模型只有一层表面，
   透射 100% 时没有任何明暗线索；加一层低粗糙度清漆后，切面各自反射出一条亮带，
   形体立刻成立。
3. **折射是屏幕空间的**：只能弯折**已经在画面上**的东西。背后是空场景（纯色 / 天空）时，
   弯折看不出来；对着舱壁、星球、仪表台时才有明显扭曲。
   查看器为此加了「折射检验室」（格子房间），这是**判断折射有没有生效的唯一可靠方式**。

### 平台支持（2026-12-06 实测，模拟器引擎二进制）

从运行中的模拟器拉出 `/system/lib64/libspatial.engine.so`（PICO Spatial 6.2.8，60 650 624 字节），
在二进制里按名字命中：

| 命中 | 未命中（0 次） |
| --- | --- |
| `KHR_materials_transmission`、`KHR_materials_volume`、`KHR_materials_ior`、`KHR_materials_clearcoat`、`KHR_materials_iridescence` | `KHR_materials_dispersion`（色散）、`screenSpaceRefraction` |
| `transmissionFactor`、`transmissionTexture`、`thicknessFactor`、`attenuationColor`、`attenuationDistance`、`clearcoatFactor`、`clearcoatRoughnessFactor` | — |

结论只到"导入器**认识**这些字段"：资产还没接进工程，设备观感仍记 `未验证`。
所有扩展只写 `extensionsUsed`、**不写** `extensionsRequired`，不支持的加载器不会崩。
没有色散 ⇒ "彩虹边"只能靠 `iridescence` 近似，不是真实波长分离。

用法：
    python tools/asset/build_crystal_instruments.py                # 两件全出 + 2×2 预览
    python tools/asset/build_crystal_instruments.py --out <目录>
"""

from __future__ import annotations

import argparse
import json
import struct
from pathlib import Path

import numpy as np
import trimesh
from PIL import Image, ImageDraw

from mesh_kit import (
    ATLAS_PX,
    TILE_COLUMNS,
    TILE_INSET_PX,
    TILE_PX,
    AtlasCanvas,
    Builder,
    render_preview,
    tile_uv,
)

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT_DIR = REPO_ROOT / "tools/asset/out/crystal_instruments"

# ---- 透明水晶参数 ----------------------------------------------------------
# `ALPHA_FALLBACK`：glTF baseColor 的 alpha。**必须是 1.0**（即 OPAQUE）。
#
# 为什么不做「alpha 混合兜底」：实测（2026-12-06，three.js r160 查看器 + 折射检验室）
# alpha 0.62 与 `KHR_materials_transmission` 会**双重透明**叠加 —— 模型在白背景上直接消失，
# 只剩一圈淡边。透射是「光泽透射比例」，alpha 是「像素覆盖率」，两者同时开等于把透明乘了两遍。
# glTF 规范也要求 transmission 材质为 OPAQUE。
# 代价：不认扩展的加载器看到的是不透明件（白瓷感），而不是半透明 —— 记在文档里，不藏。
ALPHA_FALLBACK = 1.0
# `TRANSMISSION_FACTOR`：光泽透射比例。0.68 是实测过的平衡点：
# - 1.0 时模型几乎"消失"（薄壳只有一层表面，透光 100% 后没有任何明暗线索）；
# - 0.68 时仍能看到背后格子被弯折，同时 32% 的漫反射 + 高光把形体撑住。
TRANSMISSION_FACTOR = 0.68
# `IOR`：折射率。玻璃 1.50–1.55、石英 1.54；1.55 让切面之间的弯折量足够肉眼可见，
# 又不至于像钻石（2.42）那样每个面都变成镜片、形体被拆碎。
IOR = 1.55
# 体积吸收：光线穿过晶体时按厚度被染色。`ATTENUATION_COLOR` 是**线性空间**值
# （≈ sRGB #a3dcff 的淡冷青），`ATTENUATION_DISTANCE_M` 是"颜色衰减到 1/e 的距离"。
# 0.18 m 让 2 m 长的琴壳远端明显加深，而短小的琵琶只轻微染色；
# 给到 0.08 时整件偏青黑（实测），给到 0.30 时又完全看不出体积。
ATTENUATION_COLOR = np.array([0.36, 0.72, 1.00])
ATTENUATION_DISTANCE_M = 0.18
# `THICKNESS_FACTOR`：体积厚度（米）。壳体是薄板（琴盖 35 mm、音箱壁更薄），
# 0.15 表示"平均光程 15 cm"—— 比真实壳壁厚，因为薄壳模型只有一层表面，
# 给薄了 `attenuation` 就完全不起作用（实测 0.05 时模型与背景同色，看不出体积）。
THICKNESS_FACTOR_M = 0.15
# 清漆层（`KHR_materials_clearcoat`）：水晶的关键是"表面一层锐利的镜面反射"。
# 没有它，透射件在暗环境里读不出形体（实测：只有 transmission 时模型与背景几乎同色）。
# `CLEARCOAT_ROUGHNESS` 0.03 给出很窄的反射亮带，像抛光过的冰雕表面。
CLEARCOAT_FACTOR = 1.0
CLEARCOAT_ROUGHNESS = 0.03
# 干涉强度：透明材质的彩边。0.35 是"看得出有彩、但不会抢掉折射"的量；
# 给 1.0 时切面会变成彩虹塑料片。
IRIDESCENCE_FACTOR = 0.35

# ---- 图集槽位 --------------------------------------------------------------
# 16 格：0–11 是冷色水晶带（按面法线取用），12 阴影腔、13 白键、14 黑键、15 冷银金属。
# 带子占 12 格而不是 4 格，是为了让色相**连续过渡**（每格只差 ~9°），
# 相邻切面才像同一块晶体上的不同部位，而不是 4 色卡通。
NACRE_BAND_COUNT = 12
TILE_SHADOW = 12
TILE_KEY_WHITE = 13
TILE_KEY_BLACK = 14
TILE_METAL = 15
# 建模时所有"会被重新分配色相"的壳体面先统一写 0 号格；
# 真正的格号由 `retint_to_crystal` 按法线算出来（0 号格在重分配后基本不再被引用）。
TILE_BODY_SHELL = 0

# 水晶基色：近白的冷色（透明材质的 albedo 不该有颜色，颜色来自吸收与折射）。
# 数值是线性空间的 albedo，不是屏幕色。
CRYSTAL_BASE = np.array([0.965, 0.982, 1.000])
# 冷色带的两端色相：t=0 偏淡青，t=1 偏淡蓝紫。透明介质里的"色"要非常淡 ——
# 真正的饱和度来自 `ATTENUATION_COLOR` 的体积吸收，albedo 一旦浓了就成了毛玻璃。
CRYSTAL_HUE_LOW = np.array([0.900, 0.980, 1.000])   # 淡青
CRYSTAL_HUE_MID = np.array([0.930, 0.960, 1.000])   # 淡蓝
CRYSTAL_HUE_HIGH = np.array([0.880, 0.900, 1.000])  # 淡蓝紫
# 键与金属件不走水晶带：白键是瓷白、黑键是黑曜石般的深色亮面、金属件是冷银。
KEY_WHITE = np.array([0.975, 0.980, 0.985])
KEY_BLACK = np.array([0.075, 0.085, 0.105])
METAL = np.array([0.880, 0.910, 0.950])
# 琴腔阴影面：冷灰，压出体积感。
SHADOW = np.array([0.300, 0.330, 0.380])

# ---- 大钢琴尺寸 -------------------------------------------------------------
# 三角钢琴常见 1.5 m 宽 × 1.9–2.1 m 长；这里取 1.50 × 2.06（含前伸的键盘），
# 与真实房间的家具尺度一致，不能做成桌面摆件。
PIANO_BODY_FRONT_Z = -0.86
PIANO_BODY_BOTTOM_Y = 0.60
PIANO_BODY_TOP_Y = 0.995
PIANO_BOTTOM_CHAMFER_Y = 0.64
PIANO_TOP_CHAMFER_Y = 0.965
PIANO_LEG_HEIGHT_M = 0.60
PIANO_LEG_TOP_RADIUS_M = 0.055
PIANO_LEG_BOTTOM_RADIUS_M = 0.034
PIANO_LID_THICKNESS_M = 0.035
PIANO_LID_OPEN_DEG = 30.0
PIANO_WHITE_KEY_COUNT = 52
PIANO_BLACK_KEY_COUNT = 36

# 琴壳平面轮廓（x, z），从键盘左前角起沿右侧 → 弧尾 → 直边回到起点。
# 直边在 x = −0.75（琴盖铰链侧），弧尾收在 z ≈ +1.02；前缘 z = −0.86（键盘从前面伸出）。
PIANO_OUTLINE = [
    (-0.75, PIANO_BODY_FRONT_Z),
    (0.75, PIANO_BODY_FRONT_Z),
    (0.75, -0.58),
    (0.76, 0.10),
    (0.70, 0.42),
    (0.58, 0.68),
    (0.42, 0.86),
    (0.22, 0.98),
    (0.02, 1.02),
    (-0.18, 1.01),
    (-0.42, 0.96),
    (-0.64, 0.86),
    (-0.75, 0.70),
]

# 琴盖沿直边铰链，前缘切在键盘后方（真实琴盖不盖住键盘）。
# 注意前缘要显式补两个点：直接筛掉 z < −0.80 的点会让前缘变成一条斜线。
PIANO_LID_OUTLINE = (
    [(-0.75, -0.78), (0.75, -0.78)]
    + [point for point in PIANO_OUTLINE if point[1] >= -0.58]
)

# ---- 琵琶尺寸 ---------------------------------------------------------------
# 真实琵琶全长 ≈ 1.03 m、最宽 ≈ 0.32 m（宽高比 ≈ 3.2:1）。检索到的 CC0 琵琶
# 长 1.91 m / 宽高比 6.7:1，形体不对，不能当参照。
PIPA_TOTAL_HEIGHT_M = 1.03
PIPA_STRING_COUNT = 4
PIPA_NECK_FRET_COUNT = 6
# 现代琵琶是「六相二十四品」：颈上 6 条相、面上 24 条品。旧文书写 6+14 是把
# 古典四相十品与清代六相十八品混淆了，按现行制式取 6+24。
PIPA_BODY_FRET_COUNT = 24
# 音板是平的：所有截面的前缘都落在同一个 z 平面上（真实琵琶就是平音板 + 圆弧背板）。
PIPA_FRONT_PLANE_Z = -0.042

# 音箱 + 琴颈的截面表：(y, 半宽, 半深, z 中心)。
# 半宽在 y≈0.20 达到最大（梨形音箱最宽处在下 1/4），之后向琴颈收窄；
# z 中心从 0.004 缓慢后移到 0.038，形成真实琵琶"琴颈向后仰"的轮廓。
PIPA_PROFILE = [
    (0.000, 0.100, 0.028, 0.004),
    (0.050, 0.140, 0.036, 0.004),
    (0.120, 0.158, 0.044, 0.004),
    (0.200, 0.160, 0.046, 0.004),
    (0.280, 0.152, 0.045, 0.004),
    (0.360, 0.138, 0.043, 0.004),
    (0.440, 0.120, 0.040, 0.004),
    (0.500, 0.102, 0.037, 0.004),
    (0.550, 0.085, 0.034, 0.006),
    (0.590, 0.068, 0.030, 0.010),
    (0.620, 0.058, 0.028, 0.012),
    (0.680, 0.052, 0.026, 0.016),
    (0.740, 0.046, 0.024, 0.020),
    (0.800, 0.040, 0.022, 0.024),
    (0.860, 0.036, 0.021, 0.028),
    (0.900, 0.034, 0.020, 0.030),
    (0.960, 0.032, 0.019, 0.034),
    (1.000, 0.028, 0.017, 0.038),
]

# 前半面是平的（真实琵琶的音板），平面宽度 = 半宽 × 0.55 × 2。
PIPA_FLAT_FRONT_RATIO = 0.55


# ---------------------------------------------------------------------------
# 几何工具
# ---------------------------------------------------------------------------
def outline_ring(outline, y: float, scale: float, center) -> list[np.ndarray]:
    """把平面轮廓缩放到某一圈：围绕 (cx, cz) 等比缩放，再放到高度 y。

    缩放是造型选择不是数学需要：琴壳上下各收 3%（倒角）、内壁收 10%（琴框厚度）。
    """
    center_x, center_z = center
    return [
        np.array([center_x + (x - center_x) * scale, y, center_z + (z - center_z) * scale])
        for x, z in outline
    ]


def loft_ring(
    builder: Builder,
    lower: list[np.ndarray],
    upper: list[np.ndarray],
    tile: int,
    center,
    fixed_normal=None,
    inward: bool = False,
    front_tile: int | None = None,
) -> None:
    """两层同拓扑环之间铺一圈面。

    - 竖直壁 / 侧面：外法线用"该面中点相对轴心"的方向近似；
    - 水平环带（琴框顶面、倒角）：必须给 `fixed_normal`，否则径向法线与真实法线近乎垂直，
      绕序会随机翻面；
    - 内壁（朝琴腔的面）：`inward=True`，否则从腔内看到的是背面。
    """
    center_x, center_z = center
    count = len(lower)
    for index in range(count):
        following = (index + 1) % count
        midpoint = (lower[index] + lower[following] + upper[index] + upper[following]) * 0.25
        if fixed_normal is not None:
            expected_normal = np.asarray(fixed_normal, dtype=float)
        else:
            outward = np.array([midpoint[0] - center_x, 0.0, midpoint[2] - center_z], dtype=float)
            if np.linalg.norm(outward) < 1e-9:
                outward = np.array([0.0, 0.0, 1.0])
            expected_normal = -outward if inward else outward
        # 琵琶音板是平的前半面：第 0 段（两个前缘点之间）单独换格，与侧面区分开。
        face_tile = front_tile if (front_tile is not None and index == 0) else tile
        builder.add_quad(
            [lower[index], lower[following], upper[following], upper[index]],
            face_tile,
            expected_normal,
        )


def fan_cap(builder: Builder, ring: list[np.ndarray], center_point, tile: int, normal) -> None:
    """用扇形封住一圈点；`normal` 决定绕序（朝外为正）。"""
    for index in range(len(ring)):
        following = (index + 1) % len(ring)
        builder.add_triangle([center_point, ring[index], ring[following]], tile, normal)


def ring_centroid(ring: list[np.ndarray]) -> np.ndarray:
    """环点的算术平均；只用作扇形封盖的中心，不要求是几何形心。"""
    return np.mean(np.asarray(ring, dtype=float), axis=0)


def rotate_about_z_at(points: np.ndarray, pivot_x: float, pivot_y: float, angle_rad: float) -> np.ndarray:
    """绕"过 (pivot_x, pivot_y)、方向 (0,0,1)"的轴旋转；琴盖铰链就是这条轴。"""
    result = np.array(points, dtype=float, copy=True)
    dx = result[:, 0] - pivot_x
    dy = result[:, 1] - pivot_y
    cos_a, sin_a = np.cos(angle_rad), np.sin(angle_rad)
    result[:, 0] = pivot_x + dx * cos_a - dy * sin_a
    result[:, 1] = pivot_y + dx * sin_a + dy * cos_a
    return result


# ---------------------------------------------------------------------------
# 水晶图集与切面色相分配
# ---------------------------------------------------------------------------
def crystal_color_at(position: np.ndarray | float) -> np.ndarray:
    """连续冷色函数：`position`（0…1，任意形状）→ 线性空间 albedo。

    透明介质的 albedo 必须**几乎无彩色**：真正的颜色来自体积吸收（`ATTENUATION_COLOR`）
    与折射。这里只给 ±3% 的冷色偏移，作用是让相邻切面在直射光下略有差异 ——
    一整块 crystals 全同色时，平面着色会读成"一个白塑料壳"而不是"多面切割"。

    为什么要连续函数而不是每格常数：每格常数会在切面之间出现硬色块，
    而透明材质的色块会被折射放大成"彩色贴纸"；连续过渡才像同一块晶体。
    """
    knots = np.array([CRYSTAL_HUE_LOW, CRYSTAL_HUE_MID, CRYSTAL_HUE_HIGH])
    values = np.clip(np.asarray(position, dtype=float), 0.0, 1.0) * (len(knots) - 1)
    lower = np.floor(values).astype(int)
    upper = np.minimum(lower + 1, len(knots) - 1)
    weight = (values - lower)[..., None]
    hue_color = knots[lower] * (1.0 - weight) + knots[upper] * weight
    # 0.25 的彩色权重：色相只当"切面编号"，主体仍是近白底。
    return CRYSTAL_BASE * 0.75 + hue_color * 0.25


def paint_crystal_atlas() -> Image.Image:
    """画 1024² 水晶图集：12 格连续冷色带 + 白键 + 黑键 + 冷银金属 + 阴影腔。

    每格除了色相，只叠一组很轻的**冷光条纹**（幅度 ±1.0%），模拟晶体内部分凝的
    生长纹 / 气泡层。透明材质不需要第 2 轮那套"生长纹 + 片层带"的贝壳纹理：
    那些细节在透明前提下会被折射拉花，看起来像脏污。
    """
    canvas = AtlasCanvas(seed=20261206)
    for tile in range(NACRE_BAND_COUNT):
        canvas.write(tile, _crystal_band_tile(tile, canvas.rng))
    canvas.write(TILE_KEY_WHITE, _crystal_tile(KEY_WHITE, canvas.rng, ridge=0.6))
    canvas.write(TILE_KEY_BLACK, _crystal_tile(KEY_BLACK, canvas.rng, ridge=0.3))
    canvas.write(TILE_METAL, _crystal_tile(METAL, canvas.rng, ridge=0.5))
    canvas.write(TILE_SHADOW, _crystal_tile(SHADOW, canvas.rng, ridge=0.3))
    albedo, _ = canvas.images()
    return albedo


def _relief_pattern(ridge: float) -> np.ndarray:
    """冷光条纹：沿对角线的高频亮度调制（形状 TILE_PX²×1，均值 1 附近）。

    幅度只 ±1%：透明材质上任何强纹理都会被折射放大成"杂质"。
    """
    grid = (np.arange(TILE_PX) + 0.5) / TILE_PX
    growth = np.sin((grid[:, None] + grid[None, :]) * TILE_PX * 0.22 * 2.0 * np.pi * 0.16)
    lamella = np.sin(grid[:, None] * 2.0 * np.pi * 3.0) * 0.5
    return ((growth * 0.010 + lamella * 0.004) * ridge)[:, :, None]


def _crystal_band_tile(tile: int, rng: np.random.Generator) -> np.ndarray:
    """冷色带第 `tile` 格：格内沿对角线继续走色相，与相邻格首尾相接。"""
    grid = (np.arange(TILE_PX) + 0.5) / TILE_PX
    # 用 u 与 v 的加权和做参数：纯 u 会让每块切面出现竖直色带，斜向更像天然晶体。
    diagonal = np.broadcast_to(grid[:, None] * 0.65 + grid[None, :] * 0.35, (TILE_PX, TILE_PX))
    position = (tile + diagonal) / NACRE_BAND_COUNT
    patch = crystal_color_at(position)
    patch *= 1.0 + _relief_pattern(1.0)
    patch *= 1.0 + rng.normal(0.0, 0.0018, size=(TILE_PX, TILE_PX, 1))
    return np.clip(patch, 0.0, 1.0)


def _crystal_tile(color: np.ndarray, rng: np.random.Generator, ridge: float = 1.0) -> np.ndarray:
    """纯色格（琴键 / 金属 / 阴影）：底色 + 冷光条纹 + 0.18% 噪声。"""
    patch = np.broadcast_to(color, (TILE_PX, TILE_PX, 3)).copy()
    patch *= 1.0 + _relief_pattern(ridge)
    patch *= 1.0 + rng.normal(0.0, 0.0018, size=(TILE_PX, TILE_PX, 1))
    return np.clip(patch, 0.0, 1.0)


def uv_to_tile_local(uv: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """UV → (所在图集格号, 格内 u, 格内 v)。

    是 `mesh_kit.tile_uv` 的逆运算；重贴图时靠它保住"面在格内的哪一块"，
    否则整面纹理会被拉伸成另一种样子。
    """
    columns = np.clip((uv[:, 0] * TILE_COLUMNS).astype(int), 0, TILE_COLUMNS - 1)
    rows = np.clip(((1.0 - uv[:, 1]) * TILE_COLUMNS).astype(int), 0, TILE_COLUMNS - 1)
    inset = TILE_INSET_PX / ATLAS_PX
    span = TILE_PX / ATLAS_PX - 2.0 * inset
    origin_v = 1.0 - (rows + 1) / TILE_COLUMNS
    local_u = (uv[:, 0] - columns / TILE_COLUMNS - inset) / span
    local_v = (uv[:, 1] - origin_v - inset) / span
    return rows * TILE_COLUMNS + columns, local_u, local_v


def retint_to_crystal(mesh: trimesh.Trimesh, uv: np.ndarray) -> np.ndarray:
    """按顶点法线把每个壳体面落到冷色带的某一格上，返回新的 UV。

    **为什么透明材质也要这一层**：alpha 0.62 意味着仍有 38% 的表面反射与漫反射，
    这部分如果全场同色，切面之间的朝向差异就只剩高光，形体读起来会糊成一团。
    给相邻朝向一点点冷色差，等于免费让切面"分得开"。

    **为什么不按视角算**：glTF 材质不是按视角取贴图的。这里用"法线高度 → 色相"
    做静态近似：朝上的面偏淡蓝、侧壁偏青、朝下的面偏淡蓝紫。

    **为什么不是每面随机**：随机分配会变成"碎彩纸"；透明材质里这种碎色会被折射
    摊成一片脏斑。所以色相主要由法线决定，只叠 ±0.6 格的确定性微扰。
    """
    preserved = (TILE_KEY_WHITE, TILE_KEY_BLACK, TILE_METAL, TILE_SHADOW)
    tiles, local_u, local_v = uv_to_tile_local(np.asarray(uv, dtype=float))
    result = np.asarray(uv, dtype=float).copy()
    normals = np.asarray(mesh.vertex_normals, dtype=float)
    positions = np.asarray(mesh.vertices, dtype=float)
    for index in range(len(result)):
        if tiles[index] in preserved:
            continue
        normal = normals[index]
        # 法线高度 → 0…1；x / z 分量给一点横向漂移，免得整台琴只有上下两色。
        height = 0.5 * (normal[1] + 1.0) + 0.12 * normal[0] - 0.08 * normal[2]
        jitter = 0.35 * np.sin(float(positions[index] @ np.array([31.7, 47.3, 23.9])))
        position = float(np.clip(height + jitter, 0.0, 1.0))
        tile = int(round(position * (NACRE_BAND_COUNT - 1)))
        result[index] = tile_uv(tile, float(local_u[index]), float(local_v[index]))
    return result


def apply_crystal_material(
    mesh: trimesh.Trimesh,
    uv: np.ndarray,
    albedo: Image.Image,
    name: str,
) -> None:
    """挂单份「透明水晶」材质。

    - **不写 `alphaMode`**（= OPAQUE）与 alpha 1.0：透明度全部交给 `KHR_materials_transmission`。
      为什么不再用 BLEND 兜底，见 `ALPHA_FALLBACK` 的注释（双重透明会让模型直接消失）。
    - `roughness = 0.05`：水晶是镜面介质，高光必须窄。0.05 让每块切面各自一条亮边，
      是"多面切割"能被读出来的关键；>0.15 立刻变磨砂塑料。
    - `metallic = 0.0`：介质（非金属），给金属度会让它在没有环境贴图时发黑。
    - `doubleSided`：透明材质必须双面 —— 单面剔除时背面的切面会整片消失，
      从某些角度看模型会"缺一块"。
    """
    material = trimesh.visual.material.PBRMaterial(
        name=name,
        baseColorFactor=[1.0, 1.0, 1.0, ALPHA_FALLBACK],
        baseColorTexture=albedo,
        metallicFactor=0.0,
        roughnessFactor=0.05,
        doubleSided=True,
    )
    mesh.visual = trimesh.visual.TextureVisuals(uv=uv, material=material)


# ---- 折射扩展（transmission / volume / ior / clearcoat / iridescence） ----
# 平台支持证据（2026-12-06 实测）：从运行中的模拟器拉出
# `/system/lib64/libspatial.engine.so`（PICO Spatial 6.2.8，60 650 624 字节），
# 二进制里按名字命中：`KHR_materials_transmission`、`KHR_materials_volume`、
# `KHR_materials_ior`、`KHR_materials_clearcoat`、`KHR_materials_iridescence`、
# `transmissionFactor`、`transmissionTexture`、`thicknessFactor`、`attenuationColor`、
# `attenuationDistance`、`clearcoatFactor`、`clearcoatRoughnessFactor`。
# `KHR_materials_dispersion`（色散）与 `screenSpaceRefraction` 均 **0 命中** ⇒
# 引擎认识透射/体积/折射率/清漆/干涉，但**没有**波长分离的色散，也没有显式的折射模式开关。
# "认识"不等于"已出画"：资产还没接进项目，设备观感仍是 `未验证`。
TRANSMISSION_EXTENSION = "KHR_materials_transmission"
VOLUME_EXTENSION = "KHR_materials_volume"
IOR_EXTENSION = "KHR_materials_ior"
IRIDESCENCE_EXTENSION = "KHR_materials_iridescence"
CLEARCOAT_EXTENSION = "KHR_materials_clearcoat"


def _repack_glb(path: Path, mutate) -> None:
    """读 GLB → 把 JSON 文档交给 `mutate(document)` 就地改 → 重打包写回。

    GLB 的结构是「12 字节头 + 若干 chunk」。改 JSON 必须**重算总长**，
    并且 JSON / BIN 两个 chunk 都要 4 字节对齐（JSON 用空格补，BIN 用 `\\0` 补），
    否则校验器会报 chunk 长度不对。
    """
    data = path.read_bytes()
    magic, version, total_length = struct.unpack_from("<III", data, 0)
    if magic != 0x46546C67:  # 'glTF'
        raise ValueError(f"{path} 不是 GLB（magic={magic:#x}）")
    chunks: list[tuple[int, bytes]] = []
    offset = 12
    while offset < total_length:
        chunk_length, chunk_type = struct.unpack_from("<II", data, offset)
        payload = data[offset + 8 : offset + 8 + chunk_length]
        chunks.append((chunk_type, payload))
        offset += 8 + chunk_length
    json_type = 0x4E4F534A  # 'JSON'
    bin_type = 0x004E4942   # 'BIN\0'
    json_index = next(index for index, (kind, _) in enumerate(chunks) if kind == json_type)
    document = json.loads(chunks[json_index][1].decode("utf-8"))
    mutate(document)

    encoded = json.dumps(document, separators=(",", ":")).encode("utf-8")
    encoded += b" " * ((4 - len(encoded) % 4) % 4)
    chunks[json_index] = (json_type, encoded)
    binary: list[bytes] = []
    for kind, payload in chunks:
        if kind == bin_type:
            payload = payload + b"\0" * ((4 - len(payload) % 4) % 4)
        binary.append(struct.pack("<II", len(payload), kind) + payload)
    body = b"".join(binary)
    path.write_bytes(struct.pack("<III", 0x46546C67, version, 12 + len(body)) + body)


def add_refraction(path: Path) -> None:
    """给 GLB 的唯一材质补上「折射」五个可选扩展，原地改写文件。

    **为什么全部写成可选（`extensionsUsed` 而**不写** `extensionsRequired`）**：
    不支持的加载器会忽略它们。注意此时**不会**退回半透明 —— 材质是 OPAQUE，
    看到的是一个不透明的白瓷件（原因见 `ALPHA_FALLBACK`：alpha 与 transmission 叠用会双重透明）。
    这个降级是刻意的取舍：宁可"不透明但完整"，不要"半透明到看不见"。

    参数依据：
    - `transmissionFactor = 0.68`：实测平衡点。1.0 时薄壳模型几乎消失，
      0.68 时既能看到格子被弯折，又有足够的漫反射把形体撑住。
    - `ior = 1.55`：玻璃 1.50–1.55、石英 1.54。1.55 让切面之间的弯折量肉眼可见，
      又不至于像钻石（2.42）那样把形体拆成碎片。
    - `thicknessFactor = 0.15` m：薄壳模型只有一层表面，给薄了 attenuation 完全不起作用
      （实测 0.05 时模型与背景同色）。15 cm 是"让晶体看起来有厚度"的等效值，不是真实壁厚。
    - `attenuationColor = (0.36, 0.72, 1.00)`（线性空间）+ `attenuationDistance = 0.18 m`：
      光线穿过时偏冷、越远越深。**这是"水晶有颜色"的真正来源**，
      比调 albedo 更接近物理（albedo 染色会变成毛玻璃）。
    - `clearcoat 1.0 / roughness 0.03`：表面一层锐利镜面反射。
      实测这是"薄壳水晶能不能读出形体"的关键项 —— 没有它，暗环境里只剩背景。
    - 干涉 `factor = 0.35`：只给折射边缘一点彩。给 1.0 时切面会变成彩虹塑料片。
    """
    def mutate(document: dict) -> None:
        used = document.setdefault("extensionsUsed", [])
        for extension in (
            TRANSMISSION_EXTENSION,
            VOLUME_EXTENSION,
            IOR_EXTENSION,
            CLEARCOAT_EXTENSION,
            IRIDESCENCE_EXTENSION,
        ):
            if extension not in used:
                used.append(extension)
        for material in document.get("materials", []):
            # 材质保持 OPAQUE（不写 alphaMode）：透明度只由 transmission 提供。
            # 同时写两套会让透明叠两遍 —— 实测此时模型在白背景上直接消失。
            extensions = material.setdefault("extensions", {})
            extensions[TRANSMISSION_EXTENSION] = {"transmissionFactor": TRANSMISSION_FACTOR}
            extensions[VOLUME_EXTENSION] = {
                "thicknessFactor": THICKNESS_FACTOR_M,
                "attenuationDistance": ATTENUATION_DISTANCE_M,
                "attenuationColor": [float(value) for value in ATTENUATION_COLOR],
            }
            extensions[IOR_EXTENSION] = {"ior": IOR}
            extensions[CLEARCOAT_EXTENSION] = {
                "clearcoatFactor": CLEARCOAT_FACTOR,
                "clearcoatRoughnessFactor": CLEARCOAT_ROUGHNESS,
            }
            extensions[IRIDESCENCE_EXTENSION] = {
                "iridescenceFactor": IRIDESCENCE_FACTOR,
                "iridescenceIor": 1.32,
                "iridescenceThicknessMinimum": 180.0,
                "iridescenceThicknessMaximum": 520.0,
            }

    _repack_glb(path, mutate)


# ---------------------------------------------------------------------------
# 大钢琴
# ---------------------------------------------------------------------------
def build_piano() -> Builder:
    """三角钢琴：琴壳（含倒角与内腔）+ 琴盖（掀开 30°）+ 88 键 + 腿 + 踏板 + 弦。"""
    builder = Builder()
    center = (0.0, 0.05)  # 平面轮廓的缩放中心，取琴壳宽度中线上偏尾部
    outer_top = PIANO_BODY_TOP_Y

    bottom_ring = outline_ring(PIANO_OUTLINE, PIANO_BODY_BOTTOM_Y, 0.96, center)
    lower_chamfer = outline_ring(PIANO_OUTLINE, PIANO_BOTTOM_CHAMFER_Y, 1.0, center)
    upper_chamfer = outline_ring(PIANO_OUTLINE, PIANO_TOP_CHAMFER_Y, 1.0, center)
    top_ring = outline_ring(PIANO_OUTLINE, outer_top, 0.975, center)
    inner_top = outline_ring(PIANO_OUTLINE, outer_top - 0.018, 0.90, center)
    inner_floor = outline_ring(PIANO_OUTLINE, 0.935, 0.90, center)

    # 底部倒角 + 主壁 + 顶部倒角：三段都是外法线朝外
    loft_ring(builder, bottom_ring, lower_chamfer, TILE_BODY_SHELL, center)
    loft_ring(builder, lower_chamfer, upper_chamfer, TILE_BODY_SHELL, center)
    loft_ring(builder, upper_chamfer, top_ring, TILE_BODY_SHELL, center)
    fan_cap(builder, bottom_ring, ring_centroid(bottom_ring), TILE_SHADOW, np.array([0.0, -1.0, 0.0]))

    # 琴框顶面 + 内壁 + 内腔底板：从上方看进去是"厚玻璃箱"
    loft_ring(builder, top_ring, inner_top, TILE_BODY_SHELL, center, fixed_normal=(0.0, 1.0, 0.0))
    loft_ring(builder, inner_top, inner_floor, TILE_SHADOW, center, inward=True)
    fan_cap(builder, inner_floor, ring_centroid(inner_floor), TILE_METAL, np.array([0.0, 1.0, 0.0]))

    # 音板上的弦：14 根平行细条，从近键盘处铺到尾部；中间压一根琴马（bridge）。
    for index in range(14):
        x = -0.46 + index * 0.064
        builder.add_box(
            center=(x, 0.952, 0.02),
            size=(0.006, 0.004, 1.44),
            tile=TILE_METAL,
        )
    builder.add_box(center=(0.0, 0.958, 0.26), size=(0.92, 0.012, 0.022), tile=TILE_METAL)

    # 琴盖：先按闭合姿态造薄板，再整体绕直边铰链（x = -0.75, y = 0.995）转 30°。
    lid_builder = Builder()
    lid_center = (0.0, 0.05)
    lid_bottom = outline_ring(PIANO_LID_OUTLINE, 0.0, 0.995, lid_center)
    lid_top = outline_ring(PIANO_LID_OUTLINE, PIANO_LID_THICKNESS_M, 0.995, lid_center)
    loft_ring(lid_builder, lid_bottom, lid_top, TILE_BODY_SHELL, lid_center)
    fan_cap(lid_builder, lid_bottom, ring_centroid(lid_bottom), TILE_BODY_SHELL, np.array([0.0, -1.0, 0.0]))
    fan_cap(lid_builder, lid_top, ring_centroid(lid_top), TILE_BODY_SHELL, np.array([0.0, 1.0, 0.0]))
    lid_mesh = lid_builder.build()
    lid_vertices = rotate_about_z_at(
        np.asarray(lid_mesh.vertices, dtype=float) + np.array([0.0, outer_top, 0.0]),
        pivot_x=-0.75,
        pivot_y=outer_top,
        angle_rad=np.deg2rad(PIANO_LID_OPEN_DEG),
    )
    append_mesh(builder, lid_vertices, np.asarray(lid_mesh.faces), lid_builder.build_uv())

    # 琴盖撑杆：从琴框右侧（x≈0.58）斜撑到掀起后的琴盖内面。
    builder.add_beam(
        start=(0.58, 0.998, 0.46),
        end=(0.40, 1.64, 0.46),
        width_start=0.020,
        width_end=0.016,
        depth=0.020,
        tile=TILE_BODY_SHELL,
    )

    # 谱架：向后仰 15° 的薄板 + 下沿挡条。
    builder.add_beam(
        start=(0.0, 1.00, -0.84),
        end=(0.0, 1.30, -0.92),
        width_start=0.84,
        width_end=0.84,
        depth=0.016,
        tile=TILE_BODY_SHELL,
    )
    builder.add_box(center=(0.0, 1.005, -0.845), size=(0.86, 0.020, 0.030), tile=TILE_BODY_SHELL)

    # 键盘：键床 + 52 白键 + 36 黑键。黑键按真实 MIDI 黑白键分布骑在白键缝上。
    builder.add_box(center=(0.0, 0.690, -0.935), size=(1.460, 0.055, 0.240), tile=TILE_SHADOW)
    white_pitch = 1.36 / PIANO_WHITE_KEY_COUNT
    white_index = 0
    for note in range(21, 109):  # A0(21) … C8(108)，共 88 键
        pitch_class = note % 12
        if pitch_class in (0, 2, 4, 5, 7, 9, 11):
            key_x = -0.68 + (white_index + 0.5) * white_pitch
            builder.add_box(
                center=(key_x, 0.726, -0.945),
                size=(white_pitch * 0.90, 0.012, 0.150),
                tile=TILE_KEY_WHITE,
            )
            white_index += 1
        else:
            key_x = -0.68 + white_index * white_pitch
            builder.add_box(
                center=(key_x, 0.736, -0.920),
                size=(white_pitch * 0.52, 0.020, 0.100),
                tile=TILE_KEY_BLACK,
            )

    # 键盘两侧的颊板 + 前挡条：没有它们键盘会像"悬空贴在琴壳前"。
    for side in (-1.0, 1.0):
        builder.add_box(
            center=(side * 0.715, 0.845, -0.930),
            size=(0.070, 0.310, 0.230),
            tile=TILE_BODY_SHELL,
        )
    builder.add_box(center=(0.0, 0.705, -1.045), size=(1.440, 0.045, 0.020), tile=TILE_BODY_SHELL)

    # 三条六棱腿 + 脚垫：真实三角钢琴就是前二后一，后腿靠直边一侧。
    leg_positions = [(-0.56, -0.78), (0.56, -0.78), (-0.44, 0.62)]
    for leg_x, leg_z in leg_positions:
        builder.add_cylinder(
            center=(leg_x, PIANO_LEG_HEIGHT_M * 0.5, leg_z),
            axis=(0.0, 1.0, 0.0),
            radius=PIANO_LEG_BOTTOM_RADIUS_M,
            radius_end=PIANO_LEG_TOP_RADIUS_M,
            length=PIANO_LEG_HEIGHT_M,
            tile_side=TILE_BODY_SHELL,
            tile_cap=TILE_BODY_SHELL,
            segments=6,
        )
        builder.add_cylinder(
            center=(leg_x, 0.018, leg_z),
            axis=(0.0, 1.0, 0.0),
            radius=0.046,
            length=0.036,
            tile_side=TILE_SHADOW,
            tile_cap=TILE_SHADOW,
            segments=6,
        )

    # 踏板：两根琴腿之间的 lyre（立柱 + 横梁）+ 三块踏板。
    for side in (-0.09, 0.09):
        builder.add_beam(
            start=(side, 0.60, -0.48),
            end=(side, 0.16, -0.48),
            width_start=0.030,
            width_end=0.024,
            depth=0.030,
            tile=TILE_BODY_SHELL,
        )
    builder.add_box(center=(0.0, 0.125, -0.48), size=(0.240, 0.030, 0.040), tile=TILE_BODY_SHELL)
    for index in range(3):
        builder.add_box(
            center=(-0.055 + index * 0.055, 0.100, -0.520),
            size=(0.040, 0.016, 0.110),
            tile=TILE_METAL,
        )
    return builder


def append_mesh(builder: Builder, vertices: np.ndarray, faces: np.ndarray, uvs: np.ndarray) -> None:
    """把另一份已经算好的网格（例如旋转后的琴盖）并入当前 Builder。"""
    base = len(builder.positions)
    for vertex, uv in zip(vertices, uvs):
        builder.positions.append(np.asarray(vertex, dtype=float))
        builder.uvs.append(np.asarray(uv, dtype=float))
    for face in faces:
        builder.faces.append([int(base + face[0]), int(base + face[1]), int(base + face[2])])


# ---------------------------------------------------------------------------
# 琵琶
# ---------------------------------------------------------------------------
def pipa_section_points(y: float, half_width: float, half_depth: float, z_center: float) -> list[np.ndarray]:
    """一层截面：前缘落在同一个平的音板平面上，后半面是圆弧背板。

    7 个点足以让硬边平面着色读出"多面切割"，再多就是无意义的顶点开销。
    """
    flat = half_width * PIPA_FLAT_FRONT_RATIO
    back_z = z_center + half_depth
    depth = back_z - PIPA_FRONT_PLANE_Z
    points = [
        (-flat, y, PIPA_FRONT_PLANE_Z),
        (flat, y, PIPA_FRONT_PLANE_Z),
        (half_width, y, PIPA_FRONT_PLANE_Z + depth * 0.22),
        (half_width * 0.85, y, PIPA_FRONT_PLANE_Z + depth * 0.70),
        (0.0, y, back_z),
        (-half_width * 0.85, y, PIPA_FRONT_PLANE_Z + depth * 0.70),
        (-half_width, y, PIPA_FRONT_PLANE_Z + depth * 0.22),
    ]
    return [np.array(point, dtype=float) for point in points]


def pipa_profile_at(y: float) -> tuple[float, float, float]:
    """在截面表里线性插值出 (半宽, 半深, z 中心)；品 / 相 / 弦都靠它贴合琴面。"""
    for index in range(len(PIPA_PROFILE) - 1):
        y0, w0, d0, z0 = PIPA_PROFILE[index]
        y1, w1, d1, z1 = PIPA_PROFILE[index + 1]
        if y0 <= y <= y1:
            t = 0.0 if y1 == y0 else (y - y0) / (y1 - y0)
            return w0 + (w1 - w0) * t, d0 + (d1 - d0) * t, z0 + (z1 - z0) * t
    last = PIPA_PROFILE[-1]
    return last[1], last[2], last[3]


def build_pipa() -> Builder:
    """琵琶：梨形音箱 + 后仰琴颈 + 4 弦 + 6 相 24 品 + 4 个弦轴。"""
    builder = Builder()
    rings = [pipa_section_points(y, w, d, z) for y, w, d, z in PIPA_PROFILE]

    for index in range(len(rings) - 1):
        loft_ring(
            builder,
            rings[index],
            rings[index + 1],
            TILE_BODY_SHELL,
            (0.0, 0.0),
            front_tile=TILE_BODY_SHELL,
        )
    fan_cap(builder, rings[0], ring_centroid(rings[0]), TILE_SHADOW, np.array([0.0, -1.0, 0.0]))
    fan_cap(builder, rings[-1], ring_centroid(rings[-1]), TILE_BODY_SHELL, np.array([0.0, 1.0, 0.0]))

    # 音板就是截面里那段平的前缘（`front_tile`），这里不再另加一块平板：
    # 另加平板会与截面重复、z-fighting，而且末端会"浮"在琴体前面。

    # 品与相：横跨音板的细条。相（颈）6 条、品（面）24 条。
    # 两者的间距都按"越靠近琴头越密"的等比缩放给出（品 0.955 / 相 0.92）：
    # 面上近马约 31 mm、近颈约 11 mm；颈上近颈身约 35 mm、近琴头约 25 mm。
    # 这是分品间距的形态，不是十二平均律的精确品位计算。
    def geometric_rows(start_y: float, end_y: float, count: int, ratio: float) -> list[float]:
        """在 [start_y, end_y] 内按等比递减的间距均匀落下 count 个品；返回中心高度列表。"""
        spacings = np.array([ratio**index for index in range(count - 1)])
        spacings *= (end_y - start_y) / spacings.sum()
        rows = [start_y]
        for spacing in spacings:
            rows.append(rows[-1] + spacing)
        return rows

    fret_rows = geometric_rows(0.640, 0.790, PIPA_NECK_FRET_COUNT, 0.92)
    fret_rows += geometric_rows(0.150, 0.600, PIPA_BODY_FRET_COUNT, 0.955)
    for fret_y in fret_rows:
        half_width, _, _ = pipa_profile_at(fret_y)
        builder.add_box(
            center=(0.0, fret_y, PIPA_FRONT_PLANE_Z - 0.005),
            size=(half_width * PIPA_FLAT_FRONT_RATIO * 2.0 * 1.05, 0.007, 0.008),
            tile=TILE_BODY_SHELL,
        )

    # 琴马 + 缚弦板：弦从缚弦板出发，压在琴马上，再沿琴面走到琴头。
    builder.add_box(center=(0.0, 0.115, -0.058), size=(0.170, 0.026, 0.010), tile=TILE_METAL)
    builder.add_box(center=(0.0, 0.045, -0.052), size=(0.100, 0.048, 0.010), tile=TILE_METAL)

    # 4 弦：下宽上窄地收到琴头，截面 3 mm 见方（再细就成"易断的杆件"）。
    bottom_x = [-0.030, -0.010, 0.010, 0.030]
    top_x = [-0.017, -0.006, 0.006, 0.017]
    for index in range(PIPA_STRING_COUNT):
        builder.add_beam(
            start=(bottom_x[index], 0.062, -0.053),
            end=(top_x[index], 0.905, -0.050),
            width_start=0.003,
            width_end=0.003,
            depth=0.003,
            tile=TILE_METAL,
        )

    # 弦轴：左右各两个，沿 ±X 伸出琴头；末端加一块扁头，远看能认出是"弦轴"。
    for side in (-1.0, 1.0):
        for peg_y in (0.925, 0.965):
            builder.add_cylinder(
                center=(side * 0.050, peg_y, 0.040),
                axis=(1.0, 0.0, 0.0),
                radius=0.007,
                length=0.085,
                tile_side=TILE_BODY_SHELL,
                tile_cap=TILE_BODY_SHELL,
                segments=8,
            )
            builder.add_box(center=(side * 0.096, peg_y, 0.040), size=(0.014, 0.030, 0.024), tile=TILE_BODY_SHELL)

    # 琴头收口：一块略宽的薄板，把琴颈顶端"封住"。
    builder.add_box(center=(0.0, 1.012, 0.043), size=(0.060, 0.024, 0.040), tile=TILE_BODY_SHELL)
    return builder


# ---------------------------------------------------------------------------
# 水晶预览（PIL 软光栅：alpha 混合 + 屏幕空间折射）
# ---------------------------------------------------------------------------
# `REFRACTION_SCREEN_GAIN`：把"折射方向与视线方向之差"换算成屏幕像素偏移的系数。
# 屏幕上 1 个单位 ≈ 半幅宽度；0.55 时典型切面（法线偏 30–45°）会偏移 30–80 px，
# 格栅明显被弯折但不至于整块糊掉。这里只是**预览判据**，不参与资产导出。
REFRACTION_SCREEN_GAIN = 0.55


def crystal_face_colors(mesh: trimesh.Trimesh, atlas: Image.Image) -> np.ndarray:
    """每个三角面的底色 = 它 UV 重心落在的图集像素（与 `mesh_kit.render_preview` 同口径）。"""
    pixels = np.asarray(atlas.convert("RGB"), dtype=float) / 255.0
    uv = np.asarray(mesh.visual.uv, dtype=float)
    faces = np.asarray(mesh.faces)
    centroid_uv = uv[faces].mean(axis=1)
    height, width = pixels.shape[:2]
    column = np.clip((centroid_uv[:, 0] * width).astype(int), 0, width - 1)
    row = np.clip(((1.0 - centroid_uv[:, 1]) * height).astype(int), 0, height - 1)
    return pixels[row, column]


def _sky_reflection(direction: np.ndarray, light: np.ndarray) -> np.ndarray:
    """把一个反射方向映射成"假想环境"的颜色；`direction` 是 (N,3) 已归一化。

    透明水晶的"亮"几乎全部来自这一项：低 roughness 的介质表面按菲涅耳反射环境，
    但 GLB 里没有环境贴图，查看器/引擎给什么就是什么。软光栅要有"闪亮"的判据，
    就必须自己造一个环境 —— 否则白壳在单灯下只会是一块灰白平面。

    环境构成（全部是近似，只为看图）：
    - 下暗上亮的冷色渐变；
    - 一个沿光方向的宽日光斑：切面转角处会出现一条流动的亮带；
    - 极轻的方向相关色偏：暗示干涉彩边。
    """
    height = direction[:, 1:2]
    floor_color = np.array([0.10, 0.12, 0.16])
    sky_color = np.array([0.58, 0.70, 0.88])
    blend = np.clip((height + 0.15) / 1.0, 0.0, 1.0) ** 0.85
    environment = floor_color * (1.0 - blend) + sky_color * blend
    sun = np.clip(direction @ light, 0.0, 1.0)[:, None] ** 18.0 * 1.9
    iridescent = (
        np.sin(direction[:, 0:1] * 5.0 + direction[:, 2:3] * 3.1) * 0.05
        + np.sin(direction[:, 2:3] * 7.0 - direction[:, 0:1] * 2.2) * 0.04
    )
    return np.clip(environment * (1.0 + iridescent) + sun, 0.0, 2.4)


def _environment_backdrop(size: int) -> np.ndarray:
    """造一块"假想房间"背板（0…255 float，形状 size×size×3）。

    **为什么必须有格子**：屏幕空间折射只能弯折**画面上已有的东西**。背景若是纯色渐变，
    折射前后采样到的是同一种颜色，画出来跟单纯"半透明"完全一样 —— 那就验证不了折射。
    格子提供高频参照：同一个切面内的格子会被统一弯折，相邻切面弯折方向不同，
    于是"透过水晶看到的房间"会出现错位与拉伸。这正是肉眼判断折射有没有生效的判据。
    """
    row, column = np.mgrid[0:size, 0:size]
    u = (column + 0.5) / size * 2.0 - 1.0
    v = (row + 0.5) / size * 2.0 - 1.0
    # 底色：上冷下暖的渐变，模拟"头顶是冷光、脚下是木地板"。
    lift = np.clip(0.5 - v * 0.5, 0.0, 1.0)[:, :, None]
    backdrop = np.array([26.0, 30.0, 38.0]) * (1.0 - lift) + np.array([44.0, 50.0, 60.0]) * lift
    # 地板 / 墙面的分界：一条略亮的横带。
    backdrop += (np.abs(v - 0.42) < 0.012)[:, :, None] * np.array([70.0, 78.0, 88.0]) * 0.7
    # 方格：竖线 11 条、横线 7 条，线宽随 |v| 轻微变化（近大远小的暗示）。
    # 阈值 0.965（而不是 0.995）让线占约 7% 像素：线太细时折射偏移后仍落在同一条线旁，
    # 肉眼分不出"被弯折过"；7% 能保证任何切面内至少穿过几条线。
    vertical = np.abs(np.sin(u * 5.5 * np.pi)) > 0.965
    horizontal = np.abs(np.sin(v * 3.5 * np.pi)) > 0.965
    lines = (vertical | horizontal)[:, :, None]
    backdrop = backdrop * (1.0 - lines * 0.62) + lines * np.array([132.0, 150.0, 172.0]) * 0.62
    # 一盏柔光：让高光有依据，也让折射后的亮斑可辨认。
    glow = np.exp(-(((u - 0.42) ** 2) / 0.06 + ((v + 0.52) ** 2) / 0.10))
    backdrop += glow[:, :, None] * np.array([190.0, 205.0, 225.0]) * 0.55
    return np.clip(backdrop, 0.0, 255.0)


def _refract_direction(incident: np.ndarray, normal: np.ndarray, eta: float) -> np.ndarray:
    """斯涅尔折射：光沿 `incident` 打在法线朝外的表面上，返回进入介质后的方向。

    `incident` 是**传播方向**（从眼睛指向表面），`normal` 朝外（面向观察者一侧）。
    `eta = n1 / n2 = 1 / IOR`。返回全反射时（k < 0）退回反射方向 ——
    水晶体在掠射角几乎全反射，预览必须体现这一点，否则边缘会画成"透过去"的反常样子。
    """
    incident = incident / max(np.linalg.norm(incident), 1e-9)
    cosi = -float(np.dot(normal, incident))
    k = 1.0 - eta * eta * (1.0 - cosi * cosi)
    if k < 0.0:
        return incident + 2.0 * cosi * normal
    return eta * incident + (eta * cosi - float(np.sqrt(k))) * normal


def render_crystal_sheet(mesh: trimesh.Trimesh, atlas: Image.Image, out_path: Path, size: int = 900) -> None:
    """2×2 正交视图，**透明 + 折射** shading。

    着色模型（每一项都能对应到 GLB 里的一个参数，方便对照）：
    1. **折射采样**：格子背板按 `IOR` 折射方向偏移后再采样 —— 对应 `KHR_materials_transmission`；
    2. **体积吸收**：按 `THICKNESS_FACTOR / ATTENUATION_DISTANCE` 把折射色染冷 —— 对应 `_volume`；
    3. **菲涅耳**：边缘 alpha 抬到接近 1，并叠环境反射 —— 对应介质的 F0；
    4. **窄高光**：`roughness 0.04` 的镜面亮带；
    5. **干涉彩边**：沿法线方向的轻微色偏 —— 对应 `_iridescence`（预览是近似，不是真薄膜）。

    为什么不用平台的模型查看器：查看器要起服务 + 浏览器截图，一回合几十秒；
    这里的软光栅一次几秒，改一行就能重出。透视与真实 PBR 观感仍以查看器 / 模拟器为准。
    """
    triangles = np.asarray(mesh.triangles, dtype=float)
    colors = crystal_face_colors(mesh, atlas)
    normals = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
    normals /= np.maximum(np.linalg.norm(normals, axis=1, keepdims=True), 1e-9)
    light = np.array([0.32, 0.86, -0.40])
    light /= np.linalg.norm(light)
    backdrop = _environment_backdrop(size)
    # 吸收色：把 0.30 m 的吸收距离换算成"一层薄壳"的染色强度，再压成可见但不夸张的量。
    absorption = np.power(ATTENUATION_COLOR, 0.45 / ATTENUATION_DISTANCE_M * 0.30)

    views = {
        # 相机在 -Z 侧朝 +Z 看：正对钢琴键盘 / 琵琶琴面（琴面朝 -Z）。
        "front": (np.array([0.0, 0.0, 1.0]), np.array([0.0, 1.0, 0.0])),
        "side": (np.array([-1.0, 0.0, 0.0]), np.array([0.0, 1.0, 0.0])),
        "iso": (np.array([-0.75, -0.38, 0.55]), np.array([0.0, 1.0, 0.0])),
        "top": (np.array([0.0, -1.0, 0.0]), np.array([0.0, 0.0, -1.0])),
    }
    sheet = Image.new("RGB", (size * 2, size * 2), (18, 21, 26))
    for slot, (name, (forward, up)) in enumerate(views.items()):
        forward = forward / np.linalg.norm(forward)
        right = np.cross(forward, up)
        right /= np.linalg.norm(right)
        up_screen = np.cross(right, forward)
        # 图像行号向下增长，所以纵轴取 -up_screen；否则整张图上下颠倒。
        projected = np.stack([triangles @ right, -(triangles @ up_screen)], axis=2)
        # 以本视图的投影包围盒中心对齐：原点在模型脚底，不对齐会把模型顶到画格上半边。
        center_2d = (projected.reshape(-1, 2).min(axis=0) + projected.reshape(-1, 2).max(axis=0)) * 0.5
        span = np.abs(projected.reshape(-1, 2) - center_2d).max() * 2.45
        pixels = ((projected - center_2d) / span + 0.5) * (size - 12) + 6
        depth = triangles.mean(axis=1) @ forward

        # 从"格子房间"开始画：模型之外直接是房间原貌，模型之内是弯折后的房间。
        tile = backdrop.copy()
        view_direction = -forward
        for index in np.argsort(depth):  # 远 → 近
            face_normal = normals[index].copy()
            facing = float(face_normal @ view_direction)
            if facing < 0.0:
                face_normal = -face_normal
                facing = -facing
            facing = max(facing, 1e-4)
            # 折射：进入介质的方向与视线之差，就是"透过这块切面看到的东西被推开的量"。
            refracted = _refract_direction(view_direction, face_normal, 1.0 / IOR)
            delta = refracted - view_direction
            # 屏幕偏移：水平取 right 分量，垂直取 -up_screen（与投影同号）。
            offset_x = float(delta @ right) * REFRACTION_SCREEN_GAIN * size
            offset_y = -float(delta @ up_screen) * REFRACTION_SCREEN_GAIN * size

            half = light + view_direction
            half /= np.linalg.norm(half)
            specular = max(float(face_normal @ half), 0.0) ** 160
            # 菲涅耳：介质 F0 = ((n-1)/(n+1))²，IOR 1.55 时约 0.046。
            f0 = ((IOR - 1.0) / (IOR + 1.0)) ** 2
            fresnel = f0 + (1.0 - f0) * (1.0 - facing) ** 5
            reflection = _sky_reflection(
                (2.0 * float(face_normal @ view_direction) * face_normal - view_direction)[None, :], light
            )[0]
            base = colors[index]
            surface = (
                reflection * (0.10 + 0.90 * fresnel)
                + specular * 1.6
                + fresnel * np.array([0.75, 0.88, 1.00]) * 0.35
            )
            color = np.clip(255.0 * surface * 0.55, 0.0, 255.0)
            # alpha：与 GLB 里 alpha / transmission 同口径的**预览近似**。
            # 基准 0.40 而不是 ALPHA_FALLBACK 的 0.62：模型是双层薄壳（正面 + 背面各过一次），
            # 两层叠完 1-(1-0.4)² ≈ 0.64，背后格子仍能透出来 —— 这正是要验证的"透明"。
            # 若用 0.62 起算，两层叠到 0.86，画面会读成一块白瓷。
            alpha = min(0.94, 0.40 + 0.55 * fresnel)

            points = pixels[index]
            x0 = max(int(np.floor(points[:, 0].min())), 0)
            x1 = min(int(np.ceil(points[:, 0].max())) + 1, size)
            y0 = max(int(np.floor(points[:, 1].min())), 0)
            y1 = min(int(np.ceil(points[:, 1].max())) + 1, size)
            if x1 <= x0 or y1 <= y0:
                continue
            grid_y, grid_x = np.mgrid[y0:y1, x0:x1]
            sample_x = grid_x + 0.5
            sample_y = grid_y + 0.5
            ax, ay = points[0]
            bx, by = points[1]
            cx, cy = points[2]
            denominator = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
            if abs(denominator) < 1e-9:
                continue
            weight_a = ((by - cy) * (sample_x - cx) + (cx - bx) * (sample_y - cy)) / denominator
            weight_b = ((cy - ay) * (sample_x - cx) + (ax - cx) * (sample_y - cy)) / denominator
            weight_c = 1.0 - weight_a - weight_b
            inside = (weight_a >= -0.02) & (weight_b >= -0.02) & (weight_c >= -0.02)
            if not inside.any():
                continue
            region = tile[y0:y1, x0:x1]
            # 透过这块切面看到的内容：用折射偏移后的屏幕位置采样同一张格子背板。
            source_x = np.clip((sample_x[inside] + offset_x).astype(int), 0, size - 1)
            source_y = np.clip((sample_y[inside] + offset_y).astype(int), 0, size - 1)
            seen = backdrop[source_y, source_x] * absorption * base
            surface_rgb = color
            # 弯折后的房间 + 表面反射；再按 alpha 与已经画过的内容混合（远→近的正确顺序）。
            mixed = seen + surface_rgb * (0.30 + 0.70 * fresnel)
            region[inside] = region[inside] * (1.0 - alpha) + mixed * alpha

        tile_image = Image.fromarray(np.clip(tile, 0.0, 255.0).astype(np.uint8), mode="RGB")
        draw = ImageDraw.Draw(tile_image)
        draw.text((12, 10), name, fill=(176, 204, 232))
        draw.text((12, size - 24), "格子背板 = 折射判据", fill=(150, 178, 206))
        sheet.paste(tile_image, ((slot % 2) * size, (slot // 2) * size))
    sheet.save(out_path)
    print(f"[ok  ] 水晶预览 {out_path}")


# ---------------------------------------------------------------------------
# 验收与导出
# ---------------------------------------------------------------------------
def report(name: str, mesh: trimesh.Trimesh, path: Path) -> None:
    """打印面数、尺寸、材质数与文件大小；预算是乐器类 ≤ 8 000 面。"""
    size = mesh.bounds[1] - mesh.bounds[0]
    material = getattr(mesh.visual, "material", None)
    print(
        f"[stat] {name}: 三角面={len(mesh.faces)} "
        f"尺寸(宽×高×深)={size[0]:.3f}×{size[1]:.3f}×{size[2]:.3f} m "
        f"底面y={mesh.bounds[0][1]:+.4f} m "
        f"材质={'有' if material is not None else '无'} "
        f"文件={path.stat().st_size / 1024:.1f} KB"
    )


def build_one(name: str, builder: Builder, out_dir: Path, atlas: Image.Image) -> Path:
    """建网格 → 按法线分配切面色相 → 挂透明材质 → 导出 GLB → 补折射扩展。"""
    mesh = builder.build()
    uv = retint_to_crystal(mesh, builder.build_uv())
    apply_crystal_material(mesh, uv, atlas, name)
    path = out_dir / f"{name}.glb"
    mesh.export(path, file_type="glb")
    add_refraction(path)
    report(name, mesh, path)
    return path


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="程序化生成透明水晶（带折射）的钢琴与琵琶")
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT_DIR, help="输出目录")
    parser.add_argument("--no-render", action="store_true", help="只导出 GLB，不出预览图")
    args = parser.parse_args(argv)

    args.out.mkdir(parents=True, exist_ok=True)
    atlas = paint_crystal_atlas()

    piano_builder = build_piano()
    pipa_builder = build_pipa()
    piano_path = build_one("crystal_piano_v2", piano_builder, args.out, atlas)
    pipa_path = build_one("crystal_pipa_v2", pipa_builder, args.out, atlas)

    if not args.no_render:
        piano_mesh = trimesh.load(piano_path, force="mesh")
        pipa_mesh = trimesh.load(pipa_path, force="mesh")
        render_crystal_sheet(piano_mesh, atlas, args.out / "crystal_piano_preview.png")
        render_crystal_sheet(pipa_mesh, atlas, args.out / "crystal_pipa_preview.png")
        # 也出一份通用四视图，便于与其它资产用同一套查看习惯对比。
        render_preview([(piano_mesh, atlas, "piano")], args.out / "crystal_piano_views.png")
        render_preview([(pipa_mesh, atlas, "pipa")], args.out / "crystal_pipa_views.png")

    # 预算硬门：乐器类上限 8 000 面（与飞船整机同档，比小道具 3 000 宽）。
    for label, path in (("crystal_piano_v2", piano_path), ("crystal_pipa_v2", pipa_path)):
        mesh = trimesh.load(path, force="mesh")
        if len(mesh.faces) > 8000:
            raise SystemExit(f"[FAIL] {label} 三角面 {len(mesh.faces)} 超过乐器预算 8 000")
    print("[ok  ] 两件资产都在预算内")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
