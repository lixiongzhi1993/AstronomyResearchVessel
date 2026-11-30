"""程序化生成「专业天文望远镜」的三份资产：支架 / 镜筒 / 控制显示屏。

## 为什么不用 Tripo

用户第二次提需求时（2026-11-30）Tripo 已经产出过两版：第一版支架缺件（叉架不是叉、三脚架不完整），
第二版虽然形体是"前粗后细 + 白筒"，但仍有三处硬伤，而这三处恰好都是**构造式几何一句话就能做对**的：

| 需求 | Tripo 的表现 | 程序化的做法 |
| --- | --- | --- |
| 目镜垂直镜筒朝上（真望远镜靠 90° 天顶镜） | 提示词里写 `eyepiece points up` 得到的是"筒后一根斜筒"，方向随机 | 镜筒局部 `+Y` 的一根圆柱，角度是常量 |
| 支架完整（三脚架 + 立柱 + 叉架 + 轴承） | 缺件、左右不对称、叉架退化成鞍座 | 每个结构都是显式尺寸 |
| 支架上固定的控制屏 | 生成模型无法新增"可单独贴图"的面板 | 独立第三份 GLB，自带屏幕材质，运行时可换贴图 |
| 灰黑支架 + 纯白镜筒（分色） | 提示词控不住色相（同 `model-generation` 技能里记的 v11–v15 结论） | 材质按面指定，色值是常量 |

另外 Tripo 额度当时只剩 65（单次 110），这条路本来也走不通。

## 造型依据（真实专业折射镜）

- **90° 天顶镜**：折射镜的目镜不在筒尾直出，而是经 45° 反射镜折 90° 朝上，观测者低头看
  （BBC Sky at Night、Celestron 产品页、Wikipedia "Star diagonal" 均如此）。
  所以镜筒尾端是「调焦座 → 抽筒 → 天顶镜盒 → 竖直目镜」，这是本模型与"玩具望远镜"的分界。
- **前粗后细**：遮光罩（dew shield）直径 > 主镜筒 > 尾部调焦座，三段递降。
- **叉式（fork）支架**：两条平行叉臂抱住镜筒两侧，中间留可见缝隙，短粗轴承销连接；
  叉臂坐在立柱上，立柱坐在三脚架（带撑杆）上。

## 三份资产与坐标约定

| 文件 | 原点 | 朝向 |
| --- | --- | --- |
| `telescope_mount_v1.glb` | 底面中心（`y = 0`） | 镜筒前端朝 **−Z** |
| `telescope_tube_v1.glb` | **关节轴心** | 同上；目镜朝本地 **+Y** |
| `telescope_screen_v1.glb` | 云台枢轴（支架上的球头） | 屏幕面朝本地 **−Z** |

镜筒的关节在支架本地 `(0, 1.455, 0)`，绕本地 **X** 旋转（正角 = 抬头）。
三份共用同一朝向与尺度，导入不需要额外旋转。

## 验收

`--check-pitch` 用射线奇偶判据逐 10° 量镜筒会不会扎进支架（与 `split_telescope.py` 同一实现）；
另外脚本自己报三角面、材质、贴图、镜像对称、包围盒与文件大小。

用法：
    python tools/asset/build_telescope.py                       # 三份全出，另出一份拼装预览
    python tools/asset/build_telescope.py --check-pitch          # 多跑一遍俯仰区间（约 15 s）
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import numpy as np
import trimesh
from PIL import Image, ImageDraw

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT_DIR = REPO_ROOT / "tools/asset/out/telescope"

sys.path.insert(0, str(REPO_ROOT / "tools/tripo3d"))

# ---- 整机尺寸（米） ---------------------------------------------------------
# 1.60 m 是"落地式观测台"尺度（用户 2026-11-30 选定），按**目镜眼杯顶端**算到 1.600：
# 关节 1.455 + 目镜高出轴线 0.145 = 1.600，站姿观测时眼高约 1.5 m，低头正对目镜。
TOTAL_HEIGHT_M = 1.600
JOINT_Y_M = 1.455
JOINT_Z_M = 0.000

# ---- 三脚架 ----------------------------------------------------------------
LEG_REACH_M = 0.440        # 脚到中轴的水平半径：展开直径 0.88 m，站着不绊脚
LEG_TOP_RADIUS_M = 0.070
LEG_BOTTOM_WIDTH_M = 0.052  # 腿根截面：更粗才像承重件，细长杆件在 AI 生成里最容易断
LEG_TOP_WIDTH_M = 0.044
FOOT_PAD_RADIUS_M = 0.042
FOOT_PAD_HEIGHT_M = 0.030
HUB_CENTER_Y_M = 0.790
HUB_RADIUS_M = 0.088
HUB_HEIGHT_M = 0.078
SPREADER_Y_M = 0.300        # 撑杆环高度：低于它三脚架会"劈叉"

# ---- 立柱（pier） ----------------------------------------------------------
PIER_RADIUS_M = 0.056
PIER_BOTTOM_Y_M = 0.8275
PIER_TOP_Y_M = 1.215
PIER_FLANGE_RADIUS_M = 0.078
PIER_FLANGE_HEIGHT_M = 0.028

# ---- 叉架（fork） ----------------------------------------------------------
FORK_BASE_Y_M = 1.250       # 基座中心
FORK_BASE_SIZE_M = (0.360, 0.070, 0.160)
FORK_ARM_X_M = 0.148        # 叉臂中面
FORK_ARM_THICK_M = 0.034
FORK_ARM_DEPTH_M = 0.118
FORK_ARM_BOTTOM_Y_M = 1.275
FORK_ARM_TOP_Y_M = 1.520
BEARING_RADIUS_M = 0.048

# ---- 控制显示屏 ------------------------------------------------------------
# 放在 +X 侧：镜筒只在 YZ 平面内俯仰，放正后方（+Z）在 -85° 附近会被镜筒扫到。
SCREEN_PIVOT_M = (0.318, 1.150, 0.055)
SCREEN_WIDTH_M = 0.215
SCREEN_HEIGHT_M = 0.140
SCREEN_DEPTH_M = 0.016
SCREEN_SURFACE_M = (0.186, 0.112)
# 观测者站位（眼高）——屏幕法线朝这一点，低头看目镜时余光就能看到屏
OBSERVER_EYE_M = (0.060, 1.520, 0.850)
CONTROL_BOX_CENTER_M = (0.045, 1.105, 0.015)
CONTROL_BOX_SIZE_M = (0.075, 0.135, 0.105)

# ---- 镜筒（局部坐标，原点 = 关节轴心） -------------------------------------
TUBE_RADIUS_M = 0.082
DEW_RADIUS_M = 0.095
DEW_FRONT_Z_M = -0.700
DEW_BACK_Z_M = -0.462
BODY_BACK_Z_M = 0.420
REAR_TAPER_END_Z_M = 0.478
FOCUSER_CENTER_Z_M = 0.522
FOCUSER_SIZE_M = (0.088, 0.086, 0.088)
DRAW_TUBE_RADIUS_M = 0.028
DRAW_TUBE_FRONT_Z_M = 0.566
DRAW_TUBE_BACK_Z_M = 0.622
DIAGONAL_CENTER_Z_M = 0.652
DIAGONAL_SIZE_M = (0.076, 0.070, 0.078)
EYEPIECE_RADIUS_M = 0.022
EYEPIECE_TOP_Y_M = 0.125    # 眼杯起点
EYECUP_RADIUS_M = 0.027
EYECUP_HEIGHT_M = 0.020     # 0.125 + 0.020 = 0.145 ⇒ 整机 1.600 m
TUBE_RING_RADIUS_M = 0.094
TUBE_RING_HALF_WIDTH_M = 0.031
TUBE_RING_B_Z_M = -0.250
AXLE_RADIUS_M = 0.026
AXLE_OUTER_X_M = 0.131
FINDER_RADIUS_M = 0.022
FINDER_Y_M = 0.120
FINDER_FRONT_Z_M = -0.150
FINDER_BACK_Z_M = 0.100

# ---- 贴图图集 --------------------------------------------------------------
# 图集尺寸、格数、圆柱段数、Builder 与 UV 工具都在 `mesh_kit`（飞船外壳复用同一套，见那个文件头注释）。
TILE_WHITE = 0     # 镜筒白漆
TILE_CHARCOAL = 1  # 支架灰黑（哑光）
TILE_METAL = 2     # 机加工金属：抽筒、轴承销、法兰
TILE_BLACK = 3     # 哑光黑橡胶：眼杯、镜片压圈、脚垫
TILE_GLASS = 4     # 物镜玻璃（深蓝黑）
TILE_SCREEN = 5    # 控制屏待机画面（运行时会被替换）

# 线性 sRGB 0–1。白漆不用纯白（0.92 以上在头显里像塑料），灰黑不用纯黑（会吃掉轮廓）。
WHITE_LACQUER = np.array([0.885, 0.895, 0.905])
CHARCOAL = np.array([0.105, 0.112, 0.122])
METAL = np.array([0.255, 0.265, 0.282])
RUBBER_BLACK = np.array([0.048, 0.050, 0.054])
GLASS_DARK = np.array([0.022, 0.038, 0.070])
SCREEN_STANDBY = np.array([0.028, 0.055, 0.105])


from mesh_kit import (
    ATLAS_PX,
    TILE_PX,
    TILE_COLUMNS,
    CYLINDER_SEGMENTS,
    SMALL_CYLINDER_SEGMENTS,
    Builder,
    tile_uv,
    tile_corner_uvs,
)


def paint_atlas(with_screen: bool) -> tuple[Image.Image, Image.Image]:
    """画 4×4 格图集：底色 + 自发光。自发光只给屏幕那一格，其余全黑。"""
    rng = np.random.default_rng(20261130)
    base = np.zeros((ATLAS_PX, ATLAS_PX, 3), dtype=float)
    glow = np.zeros((ATLAS_PX, ATLAS_PX, 3), dtype=float)

    def write(tile: int, patch: np.ndarray) -> None:
        column = tile % TILE_COLUMNS
        row = tile // TILE_COLUMNS
        base[row * TILE_PX : (row + 1) * TILE_PX, column * TILE_PX : (column + 1) * TILE_PX] = patch

    def flat(color: np.ndarray, noise: float = 0.004) -> np.ndarray:
        patch = np.broadcast_to(color, (TILE_PX, TILE_PX, 3)).copy()
        # 极轻的噪声：完全干净的面在头显里看不出材质，像"没上贴图"。
        # **不做边缘压暗**：圆柱侧面是"每段一个面、每面一张满格贴图"，边缘压暗会在筒身上
        # 重复出 32 圈细线（实测像罗纹）。明暗层次交给光照与几何转折。
        patch *= 1.0 + rng.normal(0.0, noise, size=(TILE_PX, TILE_PX, 1))
        return np.clip(patch, 0.0, 1.0)

    write(TILE_WHITE, flat(WHITE_LACQUER, noise=0.003))
    write(TILE_CHARCOAL, flat(CHARCOAL, noise=0.010))
    write(TILE_BLACK, flat(RUBBER_BLACK, noise=0.015))
    write(TILE_METAL, flat(METAL, noise=0.006))

    # 金属格加一道横向车纹：抽筒 / 轴承销靠它读得出"是车出来的圆件"
    metal_column = TILE_METAL % TILE_COLUMNS
    metal_row = TILE_METAL // TILE_COLUMNS
    streaks = np.linspace(-0.02, 0.02, TILE_PX)[:, None, None] * np.ones((1, TILE_PX, 1))
    slot = base[metal_row * TILE_PX : (metal_row + 1) * TILE_PX, metal_column * TILE_PX : (metal_column + 1) * TILE_PX]
    base[metal_row * TILE_PX : (metal_row + 1) * TILE_PX, metal_column * TILE_PX : (metal_column + 1) * TILE_PX] = np.clip(
        slot + streaks, 0.0, 1.0
    )

    # 物镜玻璃：中心亮、边缘暗的径向渐变，读起来是"凹进去一块镀膜镜片"
    glass = np.zeros((TILE_PX, TILE_PX, 3))
    grid = (np.arange(TILE_PX) + 0.5) / TILE_PX - 0.5
    radius = np.sqrt(grid[None, :] ** 2 + grid[:, None] ** 2) * 2.0
    sheen = np.clip(1.15 - 0.85 * np.clip(radius, 0.0, 1.0), 0.0, 1.0) ** 1.6
    glass[:] = GLASS_DARK[None, None, :] * (0.55 + 1.30 * sheen[:, :, None])
    write(TILE_GLASS, np.clip(glass, 0.0, 1.0))

    if with_screen:
        # 待机画面：深蓝底 + 细网格 + 中心十字。这是占位，运行时会被实时画面替换，
        # 所以要保证"换掉之后不违和"：像素只在中间区域亮，边框保持黑。
        screen = np.zeros((TILE_PX, TILE_PX, 3))
        screen[:] = SCREEN_STANDBY[None, None, :]
        line_color = SCREEN_STANDBY * 0.45 + 0.16
        for position in range(0, TILE_PX, TILE_PX // 8):
            screen[position : position + 1, :, :] = line_color
            screen[:, position : position + 1, :] = line_color
        center = TILE_PX // 2
        screen[center - 1 : center + 1, center - 40 : center + 40, :] = np.array([0.28, 0.62, 0.85])
        screen[center - 40 : center + 40, center - 1 : center + 1, :] = np.array([0.28, 0.62, 0.85])
        # 外框压黑，避免屏幕边缘"漏光"到机身上
        edge = int(TILE_PX * 0.03)
        screen[:edge, :, :] *= 0.25
        screen[-edge:, :, :] *= 0.25
        screen[:, :edge, :] *= 0.25
        screen[:, -edge:, :] *= 0.25
        write(TILE_SCREEN, np.clip(screen, 0.0, 1.0))

        column = TILE_SCREEN % TILE_COLUMNS
        row = TILE_SCREEN // TILE_COLUMNS
        block = glow[row * TILE_PX : (row + 1) * TILE_PX, column * TILE_PX : (column + 1) * TILE_PX]
        glow[row * TILE_PX : (row + 1) * TILE_PX, column * TILE_PX : (column + 1) * TILE_PX] = np.clip(
            block * 0.55 + 0.02, 0.0, 1.0
        )

    albedo = Image.fromarray((np.clip(base, 0.0, 1.0) * 255).astype(np.uint8), mode="RGB")
    emissive = Image.fromarray((np.clip(glow, 0.0, 1.0) * 255).astype(np.uint8), mode="RGB")
    return albedo, emissive


def apply_visual(mesh: trimesh.Trimesh, uv: np.ndarray, name: str, with_screen: bool) -> Image.Image:
    """挂单材质。`with_screen` 的资产才带自发光贴图（其它资产的自发光全黑，没有收益）。

    返回底色图集，供软光栅预览取面颜色用。
    """
    albedo, emissive = paint_atlas(with_screen)
    material = trimesh.visual.material.PBRMaterial(
        name=name,
        baseColorFactor=[1.0, 1.0, 1.0, 1.0],
        baseColorTexture=albedo,
        # 金属度压低：白漆筒壁是主视觉，metallic 一高就没有环境贴图时会整体发暗（导出四视图、
        # 查看器里都很明显）。金属件靠贴图色值与几何高光读，不靠 metallicFactor。
        metallicFactor=0.08,
        roughnessFactor=0.52,
    )
    if with_screen:
        # glTF 的 emissiveFactor 是 0…1 的倍数；亮度交给贴图，倍数固定 1.0
        material.emissiveFactor = [1.0, 1.0, 1.0]
        material.emissiveTexture = emissive
    mesh.visual = trimesh.visual.TextureVisuals(uv=uv, material=material)
    return albedo


# ---------------------------------------------------------------------------
# 支架
# ---------------------------------------------------------------------------
def build_mount() -> trimesh.Trimesh:
    builder = Builder()

    # 三脚架：一条腿朝 −Z（正前方），两条朝 ±120°，左右镜像对称
    for azimuth_deg in (180.0, 60.0, 300.0):
        azimuth = np.radians(azimuth_deg)
        direction = np.array([np.sin(azimuth), 0.0, np.cos(azimuth)])
        top = np.array([0.0, HUB_CENTER_Y_M - HUB_HEIGHT_M * 0.5, 0.0]) + direction * LEG_TOP_RADIUS_M
        bottom = direction * LEG_REACH_M + np.array([0.0, FOOT_PAD_HEIGHT_M, 0.0])
        builder.add_beam(top, bottom, LEG_TOP_WIDTH_M, LEG_BOTTOM_WIDTH_M, LEG_TOP_WIDTH_M, TILE_CHARCOAL)
        # 脚垫：实心圆柱压在地上，腿脚不会"悬空"
        builder.add_cylinder(
            np.array([bottom[0], FOOT_PAD_HEIGHT_M * 0.5, bottom[2]]),
            [0, 1, 0],
            FOOT_PAD_RADIUS_M,
            FOOT_PAD_HEIGHT_M,
            TILE_BLACK,
            TILE_BLACK,
            SMALL_CYLINDER_SEGMENTS,
        )
        # 撑杆：从中间环拉到腿的中段，压住三脚架的"劈叉"
        brace_end = direction * (LEG_REACH_M * 0.62) + np.array([0.0, FOOT_PAD_HEIGHT_M + 0.10, 0.0])
        brace_start = direction * 0.040 + np.array([0.0, SPREADER_Y_M, 0.0])
        builder.add_beam(brace_start, brace_end, 0.014, 0.014, 0.010, TILE_METAL)

    builder.add_cylinder([0.0, SPREADER_Y_M, 0.0], [0, 1, 0], 0.048, 0.036, TILE_METAL, TILE_METAL, SMALL_CYLINDER_SEGMENTS)
    builder.add_cylinder(
        [0.0, HUB_CENTER_Y_M, 0.0], [0, 1, 0], HUB_RADIUS_M, HUB_HEIGHT_M, TILE_CHARCOAL, TILE_CHARCOAL, CYLINDER_SEGMENTS
    )

    # 立柱 + 上下法兰
    pier_height = PIER_TOP_Y_M - PIER_BOTTOM_Y_M
    builder.add_cylinder(
        [0.0, (PIER_BOTTOM_Y_M + PIER_TOP_Y_M) * 0.5, 0.0],
        [0, 1, 0],
        PIER_RADIUS_M,
        pier_height,
        TILE_CHARCOAL,
        TILE_CHARCOAL,
        CYLINDER_SEGMENTS,
    )
    for center_y in (PIER_BOTTOM_Y_M + PIER_FLANGE_HEIGHT_M * 0.5, PIER_TOP_Y_M - PIER_FLANGE_HEIGHT_M * 0.5):
        builder.add_cylinder(
            [0.0, center_y, 0.0],
            [0, 1, 0],
            PIER_FLANGE_RADIUS_M,
            PIER_FLANGE_HEIGHT_M,
            TILE_METAL,
            TILE_METAL,
            CYLINDER_SEGMENTS,
        )

    # 叉架：基座 + 两条平行叉臂 + 轴承座
    builder.add_box([0.0, FORK_BASE_Y_M, 0.0], list(FORK_BASE_SIZE_M), TILE_CHARCOAL)
    for sign_x in (-1.0, 1.0):
        arm_center_x = sign_x * FORK_ARM_X_M
        arm_height = FORK_ARM_TOP_Y_M - FORK_ARM_BOTTOM_Y_M
        builder.add_box(
            [arm_center_x, (FORK_ARM_BOTTOM_Y_M + FORK_ARM_TOP_Y_M) * 0.5, 0.0],
            [FORK_ARM_THICK_M, arm_height, FORK_ARM_DEPTH_M],
            TILE_CHARCOAL,
        )
        # 轴承座：叉臂外侧一圈凸台，镜筒的轴承销插在里面
        builder.add_cylinder(
            [sign_x * (FORK_ARM_X_M + FORK_ARM_THICK_M * 0.5 + 0.010), JOINT_Y_M, 0.0],
            [1, 0, 0],
            BEARING_RADIUS_M,
            0.020,
            TILE_METAL,
            TILE_METAL,
            CYLINDER_SEGMENTS,
        )
    # 叉臂之间的横撑（在不挡镜筒的高度上），让叉架读起来是一个整体而不是两根棍
    builder.add_box([0.0, FORK_ARM_BOTTOM_Y_M + 0.010, 0.0], [2.0 * FORK_ARM_X_M, 0.045, 0.086], TILE_CHARCOAL)

    # 控制盒 + 显示屏悬臂 + 云台球头
    builder.add_box(list(CONTROL_BOX_CENTER_M), list(CONTROL_BOX_SIZE_M), TILE_CHARCOAL)
    box_right_x = CONTROL_BOX_CENTER_M[0] + CONTROL_BOX_SIZE_M[0] * 0.5
    builder.add_beam(
        [box_right_x, CONTROL_BOX_CENTER_M[1], CONTROL_BOX_CENTER_M[2]],
        [SCREEN_PIVOT_M[0] - 0.022, SCREEN_PIVOT_M[1], SCREEN_PIVOT_M[2]],
        0.030,
        0.022,
        0.026,
        TILE_CHARCOAL,
    )
    builder.add_cylinder(list(SCREEN_PIVOT_M), [0.55, 0.25, 0.80], 0.024, 0.024, TILE_METAL, TILE_METAL, SMALL_CYLINDER_SEGMENTS)

    mesh = builder.build()
    # **不要按包围盒居中**：屏幕悬臂只伸向 +X，按包围盒居中会把整个支架往 −X 推 2.4 cm，
    # 关节就离开 x = 0，镜筒一挂上去就偏。X / Z 保持建模时的原点（对称面 = x0、关节 = z0），
    # 只把最低点抬到 y = 0。
    mesh.apply_translation([0.0, -float(mesh.vertices[:, 1].min()), 0.0])
    return mesh, np.asarray(builder.uvs, dtype=float)


# ---------------------------------------------------------------------------
# 镜筒
# ---------------------------------------------------------------------------
def build_tube() -> trimesh.Trimesh:
    builder = Builder()
    front_z = DEW_FRONT_Z_M
    back_z = DEW_BACK_Z_M
    axis = [0, 0, 1]

    # 遮光罩（最粗）→ 主镜筒（中）→ 尾部收口（细）：前粗后细的三段递降
    builder.add_cylinder(
        [0.0, 0.0, (front_z + back_z) * 0.5],
        axis,
        DEW_RADIUS_M,
        abs(back_z - front_z),
        TILE_WHITE,
        TILE_WHITE,
        CYLINDER_SEGMENTS,
    )
    # 遮光罩前唇：加厚一圈，正视时是一条明显的"镜口"
    builder.add_cylinder(
        [0.0, 0.0, front_z + 0.007],
        axis,
        DEW_RADIUS_M + 0.004,
        0.014,
        TILE_WHITE,
        TILE_WHITE,
        CYLINDER_SEGMENTS,
    )
    # 物镜：凹进去的深色圆面，比前唇再退 4 cm，读得出"这是进光的那一头"
    builder.add_cylinder(
        [0.0, 0.0, front_z + 0.030],
        axis,
        DEW_RADIUS_M - 0.012,
        0.012,
        TILE_GLASS,
        TILE_GLASS,
        CYLINDER_SEGMENTS,
    )
    # 遮光罩与筒身的过渡台阶
    builder.add_cylinder([0.0, 0.0, back_z + 0.008], axis, TUBE_RADIUS_M + 0.004, 0.016, TILE_CHARCOAL, TILE_CHARCOAL, CYLINDER_SEGMENTS)

    body_length = BODY_BACK_Z_M - back_z
    builder.add_cylinder(
        [0.0, 0.0, (back_z + BODY_BACK_Z_M) * 0.5],
        axis,
        TUBE_RADIUS_M,
        body_length,
        TILE_WHITE,
        TILE_WHITE,
        CYLINDER_SEGMENTS,
    )
    # 尾部收口：圆台，把 0.082 收到 0.070
    taper_length = REAR_TAPER_END_Z_M - BODY_BACK_Z_M
    builder.add_cylinder(
        [0.0, 0.0, BODY_BACK_Z_M + taper_length * 0.5],
        axis,
        0.070,
        taper_length,
        TILE_CHARCOAL,
        TILE_CHARCOAL,
        CYLINDER_SEGMENTS,
        radius_end=TUBE_RADIUS_M,
    )

    # 两道镜筒抱箍（Tube rings）：把镜筒和叉架连成一根受力链
    builder.add_cylinder(
        [0.0, 0.0, 0.0], axis, TUBE_RING_RADIUS_M, TUBE_RING_HALF_WIDTH_M * 2.0, TILE_CHARCOAL, TILE_CHARCOAL, CYLINDER_SEGMENTS
    )
    builder.add_cylinder(
        [0.0, 0.0, TUBE_RING_B_Z_M], axis, TUBE_RING_RADIUS_M, 0.045, TILE_CHARCOAL, TILE_CHARCOAL, CYLINDER_SEGMENTS
    )
    # 轴承销：从抱箍两侧伸到叉臂的轴承座里（这一对销子就是"关节"）
    for sign_x in (-1.0, 1.0):
        builder.add_cylinder(
            [sign_x * (TUBE_RADIUS_M + (AXLE_OUTER_X_M - TUBE_RADIUS_M) * 0.5), 0.0, 0.0],
            [1, 0, 0],
            AXLE_RADIUS_M,
            AXLE_OUTER_X_M - TUBE_RADIUS_M + 0.012,
            TILE_METAL,
            TILE_METAL,
            SMALL_CYLINDER_SEGMENTS,
        )

    # 调焦座：方盒 + 两侧调焦轮 + 抽筒
    builder.add_box([0.0, 0.0, FOCUSER_CENTER_Z_M], list(FOCUSER_SIZE_M), TILE_CHARCOAL)
    for sign_x in (-1.0, 1.0):
        builder.add_cylinder(
            [sign_x * (FOCUSER_SIZE_M[0] * 0.5 + 0.012), -0.004, FOCUSER_CENTER_Z_M],
            [1, 0, 0],
            0.024,
            0.024,
            TILE_METAL,
            TILE_METAL,
            SMALL_CYLINDER_SEGMENTS,
        )
    draw_length = DRAW_TUBE_BACK_Z_M - DRAW_TUBE_FRONT_Z_M
    builder.add_cylinder(
        [0.0, 0.0, (DRAW_TUBE_FRONT_Z_M + DRAW_TUBE_BACK_Z_M) * 0.5],
        axis,
        DRAW_TUBE_RADIUS_M,
        draw_length,
        TILE_METAL,
        TILE_METAL,
        SMALL_CYLINDER_SEGMENTS,
    )

    # 90° 天顶镜盒：光束在这里折 90°，目镜因此竖直朝上（真实折射镜的标准配置）
    builder.add_box([0.0, 0.010, DIAGONAL_CENTER_Z_M], list(DIAGONAL_SIZE_M), TILE_CHARCOAL)
    eyepiece_bottom = DIAGONAL_SIZE_M[1] * 0.5 + 0.004
    builder.add_cylinder(
        [0.0, (eyepiece_bottom + EYEPIECE_TOP_Y_M) * 0.5, DIAGONAL_CENTER_Z_M],
        [0, 1, 0],
        EYEPIECE_RADIUS_M,
        EYEPIECE_TOP_Y_M - eyepiece_bottom,
        TILE_METAL,
        TILE_METAL,
        SMALL_CYLINDER_SEGMENTS,
    )
    # 眼杯：橡胶圈，整机最高点就是它的顶面（1.600 m）
    builder.add_cylinder(
        [0.0, EYEPIECE_TOP_Y_M + EYECUP_HEIGHT_M * 0.5, DIAGONAL_CENTER_Z_M],
        [0, 1, 0],
        EYECUP_RADIUS_M,
        EYECUP_HEIGHT_M,
        TILE_BLACK,
        TILE_BLACK,
        SMALL_CYLINDER_SEGMENTS,
        radius_end=EYEPIECE_RADIUS_M + 0.002,
    )
    # 目镜镜片：从上方看进去是黑的
    builder.add_cylinder(
        [0.0, EYEPIECE_TOP_Y_M + EYECUP_HEIGHT_M + 0.001, DIAGONAL_CENTER_Z_M],
        [0, 1, 0],
        EYEPIECE_RADIUS_M - 0.004,
        0.002,
        TILE_GLASS,
        TILE_GLASS,
        SMALL_CYLINDER_SEGMENTS,
    )

    # 寻星镜：镜筒上方的小直筒，两支短支架固定在筒身上
    finder_back = FINDER_BACK_Z_M
    finder_front = FINDER_FRONT_Z_M
    builder.add_cylinder(
        [0.0, FINDER_Y_M, (finder_front + finder_back) * 0.5],
        axis,
        FINDER_RADIUS_M,
        finder_back - finder_front - 0.028,
        TILE_WHITE,
        TILE_WHITE,
        SMALL_CYLINDER_SEGMENTS,
    )
    builder.add_cylinder(
        [0.0, FINDER_Y_M, finder_front + 0.014],
        axis,
        FINDER_RADIUS_M + 0.004,
        0.028,
        TILE_WHITE,
        TILE_WHITE,
        SMALL_CYLINDER_SEGMENTS,
    )
    builder.add_cylinder(
        [0.0, FINDER_Y_M, finder_back - 0.010],
        axis,
        0.014,
        0.020,
        TILE_BLACK,
        TILE_BLACK,
        SMALL_CYLINDER_SEGMENTS,
    )
    for bracket_z in (finder_front + 0.030, finder_back - 0.050):
        builder.add_box(
            [0.0, TUBE_RADIUS_M + (FINDER_Y_M - FINDER_RADIUS_M - TUBE_RADIUS_M) * 0.5, bracket_z],
            [0.020, FINDER_Y_M - FINDER_RADIUS_M - TUBE_RADIUS_M + 0.004, 0.024],
            TILE_CHARCOAL,
        )

    mesh = builder.build()
    # 原点 = 关节轴心：几何本来就在关节局部坐标里建，只需要把 x 居中到 0（已经对称）
    return mesh, np.asarray(builder.uvs, dtype=float)


# ---------------------------------------------------------------------------
# 控制显示屏
# ---------------------------------------------------------------------------
def build_screen() -> trimesh.Trimesh:
    builder = Builder()
    # 屏体：原点在云台枢轴，屏面朝 −Z（项目统一约定）
    builder.add_box(
        [0.0, 0.0, 0.0],
        [SCREEN_WIDTH_M, SCREEN_HEIGHT_M, SCREEN_DEPTH_M],
        TILE_CHARCOAL,
    )
    # 屏幕面：比机身内缩 1.4 cm，正面朝 −Z
    half_depth = SCREEN_DEPTH_M * 0.5
    surface_w, surface_h = SCREEN_SURFACE_M
    builder.add_quad(
        [
            [-surface_w * 0.5, -surface_h * 0.5, -half_depth - 0.0006],
            [-surface_w * 0.5, surface_h * 0.5, -half_depth - 0.0006],
            [surface_w * 0.5, surface_h * 0.5, -half_depth - 0.0006],
            [surface_w * 0.5, -surface_h * 0.5, -half_depth - 0.0006],
        ],
        TILE_SCREEN,
        np.array([0.0, 0.0, -1.0]),
    )
    # 背面法兰：插进支架的云台球头
    builder.add_box([0.0, 0.0, half_depth + 0.008], [0.070, 0.070, 0.016], TILE_CHARCOAL)
    builder.add_cylinder([0.0, 0.0, half_depth + 0.014], [0, 0, 1], 0.020, 0.020, TILE_METAL, TILE_METAL, SMALL_CYLINDER_SEGMENTS)
    # 右侧旋钮：精细调节的物理隐喻（后续接交互时它就是"点得到"的那一块）
    builder.add_cylinder(
        [SCREEN_WIDTH_M * 0.5 + 0.010, -0.020, 0.0],
        [1, 0, 0],
        0.016,
        0.020,
        TILE_METAL,
        TILE_METAL,
        SMALL_CYLINDER_SEGMENTS,
    )
    # 底部两颗按键
    for offset_x in (-0.030, 0.030):
        builder.add_box([offset_x, -SCREEN_HEIGHT_M * 0.5 + 0.006, -half_depth - 0.001], [0.024, 0.010, 0.006], TILE_METAL)
    return builder.build(), np.asarray(builder.uvs, dtype=float)


# ---------------------------------------------------------------------------
# 装配与验收
# ---------------------------------------------------------------------------
def screen_orientation() -> np.ndarray:
    """屏幕从默认朝 −Z 转到"面向观测者眼位"的旋转矩阵（3×3）。

    做法：先把屏幕法线（本地 −Z）转到指向观测者的单位向量，其余两个轴用最小旋转带过去。
    """
    pivot = np.asarray(SCREEN_PIVOT_M, dtype=float)
    target = np.asarray(OBSERVER_EYE_M, dtype=float) - pivot
    target /= np.linalg.norm(target)
    local_z = -target  # 本地 +Z 朝屏幕背面
    up_hint = np.array([0.0, 1.0, 0.0])
    up = up_hint - local_z * float(up_hint @ local_z)
    up /= np.linalg.norm(up)
    right = np.cross(up, local_z)
    return np.stack([right, up, local_z], axis=1)


def assemble_preview(mount: trimesh.Trimesh, tube: trimesh.Trimesh, screen: trimesh.Trimesh) -> trimesh.Trimesh:
    """把三份拼成一份只用于看效果 / 导图预览的 GLB（**不进 assets**）。"""
    placed_tube = tube.copy()
    placed_tube.apply_translation([0.0, JOINT_Y_M, JOINT_Z_M])

    placed_screen = screen.copy()
    rotation = screen_orientation()
    transform = np.eye(4)
    transform[:3, :3] = rotation
    placed_screen.apply_transform(transform)
    placed_screen.apply_translation(list(SCREEN_PIVOT_M))

    scene = trimesh.Scene()
    for name, mesh in (("mount", mount), ("tube", placed_tube), ("screen", placed_screen)):
        # 保留各自的材质与 UV：预览要看的就是最终分色（灰黑支架 / 白筒 / 发光的屏）
        scene.add_geometry(mesh.copy(), geom_name=name)
    return scene


def render_preview(parts, out_path: Path, size: int = 900, views=None, focus=None) -> None:
    """软光栅预览：2×2 拼图（侧 / 前 / 俯 / 等轴），面颜色取自 UV 落在的图集格。

    为什么自己算而不是用查看器：查看器要起服务 + 浏览器截图（一回合几十秒），
    而且导出四视图是正交裁切，细节小到看不清。这里直接给 900 px、带明暗的图，
    改一行就能重出，用于文档与自查。

    `focus=(视角名, 中心点, 视野边长米)` 时只出一张放大图，用来核对关节 / 目镜 / 屏幕这类小结构。
    """
    views = views or {
        "side(+X)": (np.array([1.0, 0.0, 0.0]), np.array([0.0, 1.0, 0.0])),
        "rear(+Z)": (np.array([0.0, 0.0, 1.0]), np.array([0.0, 1.0, 0.0])),
        "top(+Y)": (np.array([0.0, 1.0, 0.0]), np.array([0.0, 0.0, 1.0])),
        "iso": (np.array([0.80, 0.42, -0.62]), np.array([0.0, 1.0, 0.0])),
    }
    triangles = np.vstack([np.asarray(mesh.triangles, dtype=float) for mesh, _, _ in parts])
    colors = np.vstack([mesh_color_by_face(mesh, atlas) for mesh, atlas, _ in parts])
    light = np.array([0.32, 0.86, -0.40])
    light /= np.linalg.norm(light)
    normals = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
    normals /= np.maximum(np.linalg.norm(normals, axis=1, keepdims=True), 1e-9)
    shade = 0.42 + 0.58 * np.abs(normals @ light)
    shaded = np.clip(colors * shade[:, None], 0.0, 1.0)

    if focus is not None:
        view_name, focus_center, focus_span = focus
        views = {view_name: views[view_name]}

    columns = 1 if focus is not None else 2
    sheet = Image.new("RGB", (size * columns, size * columns), (232, 234, 238))
    for slot, (name, (forward, up)) in enumerate(views.items()):
        forward = forward / np.linalg.norm(forward)
        right = np.cross(up, forward)
        right /= np.linalg.norm(right)
        down = np.cross(forward, right)
        projected = np.stack([triangles @ right, triangles @ down], axis=2)
        if focus is None:
            center_2d = np.zeros(2)
            span = np.abs(projected.reshape(-1, 2)).max() * 2.12
        else:
            center_2d = np.array([float(np.asarray(focus_center, dtype=float) @ right), float(np.asarray(focus_center, dtype=float) @ down)])
            span = focus_span
        pixels = ((projected - center_2d) / span + 0.5) * (size - 16) + 8
        depth = triangles @ forward
        tile = Image.new("RGB", (size, size), (232, 234, 238))
        draw = ImageDraw.Draw(tile)
        for index in np.argsort(-depth.mean(axis=1)):
            points = [tuple(pixels[index][corner]) for corner in range(3)]
            draw.polygon(points, fill=tuple(int(value * 255) for value in shaded[index]))
        draw.text((10, 10), name if focus is None else f"{name} · zoom", fill=(90, 96, 104))
        sheet.paste(tile, ((slot % columns) * size, (slot // columns) * size))
    sheet.save(out_path)
    print(f"[ok  ] 预览 {out_path}")


def mesh_color_by_face(mesh: trimesh.Trimesh, atlas: Image.Image) -> np.ndarray:
    """每个三角面的颜色 = 它 UV 重心落在的图集位置的像素值。"""
    pixels = np.asarray(atlas.convert("RGB"), dtype=float) / 255.0
    uv = np.asarray(mesh.visual.uv, dtype=float)
    faces = np.asarray(mesh.faces)
    centroid_uv = uv[faces].mean(axis=1)
    height, width = pixels.shape[:2]
    column = np.clip((centroid_uv[:, 0] * width).astype(int), 0, width - 1)
    # 图集按 PIL 行序，v 向上 ⇒ 行号要翻过来
    row = np.clip(((1.0 - centroid_uv[:, 1]) * height).astype(int), 0, height - 1)
    return pixels[row, column]


def mirror_report(mesh: trimesh.Trimesh) -> dict[str, float]:
    """左右镜像量化（顶点近邻口径）。支架上挂着一块偏离中轴的屏幕臂，所以只报数不设门槛。"""
    from scipy.spatial import cKDTree

    vertices = np.asarray(mesh.vertices, dtype=float)
    mirrored = vertices * np.array([-1.0, 1.0, 1.0])
    distances, _ = cKDTree(vertices).query(mirrored)
    return {
        "max_mirror_error_m": round(float(distances.max()), 5),
        "mean_mirror_error_m": round(float(distances.mean()), 5),
        "mirror_error_over_1mm": int((distances > 1e-3).sum()),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="程序化生成专业天文望远镜（支架 / 镜筒 / 控制屏）")
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    parser.add_argument("--stem", default="telescope")
    parser.add_argument("--check-pitch", action="store_true", help="逐 10° 量俯仰安全区间（慢，约 15 s）")
    parser.add_argument("--no-preview", action="store_true", help="不导出拼装预览 GLB")
    parser.add_argument("--render", action="store_true", help="额外出一张四面软光栅预览图")
    parser.add_argument("--version", type=int, default=2, help="资产版本号（文件名 _vN）；v1 是作废的 Tripo 拆件")
    args = parser.parse_args(argv)

    args.out_dir.mkdir(parents=True, exist_ok=True)

    mount, mount_uv = build_mount()
    mount_atlas = apply_visual(mount, mount_uv, "telescope_mount", with_screen=False)

    tube, tube_uv = build_tube()
    tube_atlas = apply_visual(tube, tube_uv, "telescope_tube", with_screen=False)

    screen, screen_uv = build_screen()
    screen_atlas = apply_visual(screen, screen_uv, "telescope_screen", with_screen=True)

    version_tag = f"v{args.version}"
    outputs = {
        "mount": (args.out_dir / f"{args.stem}_mount_{version_tag}.glb", mount),
        "tube": (args.out_dir / f"{args.stem}_tube_{version_tag}.glb", tube),
        "screen": (args.out_dir / f"{args.stem}_screen_{version_tag}.glb", screen),
    }

    report: dict[str, object] = {"joint_m": [0.0, JOINT_Y_M, JOINT_Z_M], "rotation_axis": "local X"}
    for role, (path, mesh) in outputs.items():
        mesh.export(path, file_type="glb")
        vertices = np.asarray(mesh.vertices, dtype=float)
        size = vertices.max(axis=0) - vertices.min(axis=0)
        low = vertices.min(axis=0)
        symmetry = mirror_report(mesh)
        report[role] = {
            "file": path.name,
            "triangles": int(len(mesh.faces)),
            "size_m": [round(float(value), 4) for value in size],
            "min_y": round(float(low[1]), 4),
            "max_y": round(float(vertices[:, 1].max()), 4),
            "mirror": symmetry,
            "bytes": path.stat().st_size,
        }
        print(
            f"[ok  ] {role:6s} {path.name:28s} {len(mesh.faces):5d} 面  "
            f"尺寸 {size[0]:.3f} × {size[1]:.3f} × {size[2]:.3f} m  "
            f"{path.stat().st_size / 1024:.1f} KB"
        )
        print(
            f"        镜像：最大 {symmetry['max_mirror_error_m'] * 1000:.3f} mm"
            f"（超 1 mm 的顶点 {symmetry['mirror_error_over_1mm']} 个）"
            f"  y 范围 {low[1]:+.3f} … {vertices[:, 1].max():+.3f}"
        )

    if not args.no_preview:
        preview_path = args.out_dir / f"{args.stem}_assembly_preview.glb"
        assemble_preview(mount, tube, screen).export(preview_path, file_type="glb")
        print(f"[ok  ] preview {preview_path.name}（只用于查看 / 导图，不放进 assets）")

    if args.render:
        # 预览图用的是"装配后"的世界位姿，与 assemble_preview 同一套变换
        placed_tube = tube.copy()
        placed_tube.apply_translation([0.0, JOINT_Y_M, JOINT_Z_M])
        placed_screen = screen.copy()
        placement = np.eye(4)
        placement[:3, :3] = screen_orientation()
        placed_screen.apply_transform(placement)
        placed_screen.apply_translation(list(SCREEN_PIVOT_M))
        parts = [
            (mount, mount_atlas, "mount"),
            (placed_tube, tube_atlas, "tube"),
            (placed_screen, screen_atlas, "screen"),
        ]
        render_preview(parts, args.out_dir / f"{args.stem}_preview_sheet.png")
        render_preview(
            parts,
            args.out_dir / f"{args.stem}_preview_head.png",
            size=900,
            focus=("iso", np.array([0.0, 1.42, 0.06]), 0.86),
        )

    if args.check_pitch:
        from split_telescope import pitch_clearance_range  # 与拆件工具共用同一套射线判据

        low_angle, high_angle, _ = pitch_clearance_range(mount, tube, np.array([0.0, JOINT_Y_M, JOINT_Z_M]))
        print(f"       实测俯仰安全区间：{low_angle}° … {high_angle}°（0° = 镜筒水平）")
        report["pitch_safe_deg"] = [low_angle, high_angle]

    print(json.dumps(report, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
