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

## 零件与坐标约定（v5，2026-12-02）

v5 与 v4 的唯一区别是**目镜口去遮挡**：删掉筒顶那片黑色"目镜镜片"，把目镜筒与眼杯都改成
上端开口，并补一圈朝内黑衬 + 顶圈 + 底封板，让"从目镜孔里看进去"是一条真实的空腔
（用户 2026-12-02 的观察画面需求）。运行时像面盘藏在孔下 2 mm，半径取孔半径 0.018 m。

v4 与 v3 的唯一区别是**显示屏悬臂从"焊死在底座上"改成两个球关节**：根部绕控制盒侧面的
承窝球心摆（锥形行程），屏幕再绕悬臂末端的腕球翻（用户 2026-12-02 第三条需求）。
连杆长度 `ARM_LENGTH_M` 是常量，两个关节都只在原地转。

| 文件 | 原点 | 转轴 / 说明 |
| --- | --- | --- |
| `telescope_base_v5.glb` | 底面中心（`y = 0`） | 静止段：三脚架 + 立柱 + 控制盒 + **根部承窝圈**；镜筒前端朝 **−Z** |
| `telescope_fork_v5.glb` | **方位轴** `(0, 1.215, 0)` | 转动段：方位转台 + 叉座 + 两条叉臂 + 轴承座，绕本地 **+Y** |
| `telescope_tube_v5.glb` | **俯仰关节轴心** | 绕本地 **+X**（正角 = 抬头）；目镜朝本地 **+Y**，孔半径 0.018 m |
| `telescope_arm_v5.glb` | **根部球心** `ARM_PIVOT_M` | 连杆 + 根部 20 mm 球 + 腕部 11 mm 球；静止旋转 = **单位阵**（45° 扫角已烘进网格） |
| `telescope_screen_v5.glb` | **腕球心** | 屏体 + 60 mm 竖直短杆 + 球头座；静止旋转 = **单位阵**（168° / 23° 已烘进网格） |
| `telescope_rigged_v5.glb` | 上述五件的整机装配 + 关节层级 | 见下 |

`telescope_rigged_v5.glb` 的层级（关节名就是运行时按名字找的锚点）：

```
TelescopeRoot
├── Base              静止段（含根部承窝圈）
├── YawJoint          原点 (0, 1.215, 0)，转轴 = 本地 +Y
│   ├── Fork
│   └── PitchJoint    原点 (0, 0.240, 0)（相对 YawJoint），转轴 = 本地 +X
│       └── Tube
└── ScreenArmJoint    原点 (0.0925, 1.105, 0.015) = 根部球心，静止旋转 = 单位阵
    ├── Arm
    └── ScreenWristJoint   原点 (0.2051, 0.014, 0.2051)（相对球心），静止旋转 = 单位阵
        └── Screen
```

**两个球关节都取"单位阵静止位姿"**：初始朝向（连杆 45° 扫角、屏幕 168°+23°）烘进网格，
节点自身不带旋转。好处是运行时写 `Quat.fromAxisAngle(任意轴, θ)` 就是**绕球心转到 θ 角**，
不必先乘一个初始偏置去"找回"静止位；也让 `--check-joints` 的锥形行程可以直接按世界轴扫。

**不是 skin（蒙皮骨骼）**：机械刚性关节不走蒙皮 —— ADR-0014 §2.3 明令禁止，
而且 KB `06-api-surface.md` §7.5 实测「写骨架关节的 `TransformComponent` 不出画」。
这里的"骨骼"是**节点层级**：运行时对 `YawJoint` / `PitchJoint` / `ScreenArmJoint` /
`ScreenWristJoint` 写 `TransformComponent` 就能转（`getChildren()` + `getName()` 按名字找，
项目里 `AvatarRigEntity.findBoneEntity` 已经是这套写法）。拆件版走同一套轴心，两种用法任选其一。

## 验收

`--check-pitch` 用射线奇偶判据逐 10° 量镜筒会不会扎进支架（与 `split_telescope.py` 同一实现）；
`--check-joints` 逐 5° 量两个球关节的可用行程（连杆锥形半角 / 屏幕翻转半角，慢约 60 s）；
脚本每次还会跑 `screen_clip_report`：量连杆有没有压住显示区、腕关节走到 ±30° 两端时会不会
让屏底边撞上梁顶（判据见该函数注释），FAIL 会直接打在 stdout 上。
另外脚本自己报三角面、材质、贴图、镜像对称、包围盒与文件大小。

用法：
    python tools/asset/build_telescope.py                       # 五件全出 + 一份带关节的整机
    python tools/asset/build_telescope.py --render               # 另出三张软光栅预览图
    python tools/asset/build_telescope.py --check-pitch          # 多跑一遍俯仰区间（约 15 s）
    python tools/asset/build_telescope.py --check-joints         # 多跑一遍两个球关节行程（约 60 s）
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

# ---- 方位轴（yaw）与转台 ---------------------------------------------------
# 方位轴 = 立柱顶面中心。转台盘从 1.215 站起 14 mm，叉架基座压在盘顶面 ⇒ 侧面能看见一道
# "这一节是转的"的缝（2026-12-02 加方位轴时补的视觉线索）。
YAW_Y_M = PIER_TOP_Y_M      # 1.215：方位轴高度（世界 Y，过 x = 0、z = 0）
TURNTABLE_RADIUS_M = 0.074
TURNTABLE_HEIGHT_M = 0.014

# ---- 叉架（fork：随方位轴整体转动） ----------------------------------------
FORK_BASE_BOTTOM_Y_M = YAW_Y_M + TURNTABLE_HEIGHT_M    # 1.229
FORK_BASE_HEIGHT_M = 0.056
FORK_BASE_Y_M = FORK_BASE_BOTTOM_Y_M + FORK_BASE_HEIGHT_M * 0.5
FORK_BASE_SIZE_M = (0.360, FORK_BASE_HEIGHT_M, 0.160)
FORK_ARM_X_M = 0.148        # 叉臂中面
FORK_ARM_THICK_M = 0.034
FORK_ARM_DEPTH_M = 0.118
FORK_ARM_BOTTOM_Y_M = 1.275
FORK_ARM_TOP_Y_M = 1.520
BEARING_RADIUS_M = 0.048

# ---- 控制显示屏 ------------------------------------------------------------
# 放在 +X 侧：镜筒只在 YZ 平面内俯仰，放正后方（+Z）在 -85° 附近会被镜筒扫到。
SCREEN_WIDTH_M = 0.215
SCREEN_HEIGHT_M = 0.140
SCREEN_DEPTH_M = 0.016
SCREEN_SURFACE_M = (0.186, 0.112)
# 观测者站位（眼高）——屏幕法线朝这一点，低头看目镜时余光就能看到屏
OBSERVER_EYE_M = (0.060, 1.520, 0.850)
CONTROL_BOX_CENTER_M = (0.045, 1.105, 0.015)
CONTROL_BOX_SIZE_M = (0.075, 0.135, 0.105)
# 屏幕挂点相对腕关节球心的关系：中间是一根**随屏一起翻的短杆**（球头云台的样子）。
# 为什么不是"屏底面直接坐在球上"（v4 第一稿）：屏底边离梁顶面只有 ~10 mm，而屏宽 215 mm，
# 屏幕绕球一翻，底边的远端立刻扎进梁里 —— 实测任何轴都过不了 6°，关节等于没有行程。
# 加到 60 mm 后，底边离梁顶 68 mm，±25° 任意轴都还留着余量（--check-joints 验过）。
SCREEN_STALK_M = 0.060    # 腕球心 → 屏底面（沿屏本地 +Y）
SCREEN_STALK_R_M = 0.009  # 短杆半径：< 球半径 11 mm，杆根永远埋在球里，翻转时不会露出端面
# 屏幕姿态：绕 +Y 168°，再绕本地 X 23°。屏面法线 ≈ (−0.19, +0.39, +0.90)。
# 这两个角是 v2 时代按"挂点 → 眼位 (0.06, 1.52, 0.85)"解出来的，2026-12-02 用户确认
# "屏幕保持当前姿态"后**写死**：位置随臂走，姿态不再跟着重算（否则臂一改屏就躺下）。
SCREEN_YAW_DEG = 168.0
SCREEN_TILT_DEG = 23.0

# ---- 显示屏悬臂 + 两个球关节（2026-12-02 第三版：可转） ---------------------
# 用户第二轮需求：「连杆可以绕支架连接点在锥形角度内旋转，显示屏随连杆移动；
#                 显示屏还可以绕它与连杆的连接点在一定角度内旋转 / 翻转；连杆长度固定」。
#
# 做法：**两端各一个球关节**，每个关节的静止旋转都是单位阵（把 45° 的静止方向烘进网格），
# 于是运行时只要写一个旋转 —— 转轴随便指、锥角判据就是"这个旋转角有多大"：
#
#   ScreenArmJoint   根部，装在控制盒 +X 面 → 整个悬臂 + 屏绕它摆（锥形范围内）
#   ScreenWristJoint 梁端，屏幕的安装点 → 只转屏（旋转 / 翻转）
#
# 为什么静止旋转用单位阵而不是"把 45° 写进节点矩阵"：节点矩阵里存了 45° 的话，
# 运行时写的旋转会覆盖它，接线的人必须先乘回静止姿态，一步写错就是屏幕躺在桌上。
# 烘进网格后 API 只有一句：`joint.setLocalRotation(Quat.fromAxisAngle(axis, rad))`。
ARM_LENGTH_M = 0.290         # 连杆长度（固定不变）：根部球心 → 腕部球心，沿静止方向
ARM_SWEEP_DEG = 45.0         # 静止方向：水平面内从 +X 朝 +Z（目镜一侧）偏 45°
ARM_WIDTH_START_M = 0.030    # 根部截面：30 × 22 mm
ARM_WIDTH_END_M = 0.022
ARM_HEIGHT_M = 0.022
ARM_PIVOT_M = (0.0925, 1.105, 0.015)   # 根部球心：控制盒 +X 面（x = 0.0825）外 10 mm，取盒心高度
ARM_ROOT_BALL_R_M = 0.020              # 20 mm 球正好包住 30 × 22 梁根截面（半对角 18.6 mm）
ARM_SOCKET_R_M = 0.025                 # 盒侧固定的承窝圈：比球大 5 mm，读成"球装在座里"
ARM_SOCKET_LEN_M = 0.010
WRIST_BALL_R_M = 0.011                 # 屏体只有 16 mm 厚：11 mm 球最多探进 3 mm，不会从前脸鼓出来
WRIST_EMBED_M = 0.008                  # 腕球埋进梁顶面 8 mm（球心 = 梁顶 + r − 8 mm）
# 出厂推荐的关节行程（几何量出来的上界见 --check-joints，这里取圆整后的保守值）
ARM_CONE_LIMIT_DEG = 20.0              # 悬臂绕根部球心的锥形半角
WRIST_LIMIT_DEG = 30.0                 # 屏幕绕腕部球心的旋转半角


def screen_arm_direction() -> np.ndarray:
    """静止方向的单位向量：水平面内，从 +X 朝 +Z（目镜一侧）偏 `ARM_SWEEP_DEG`。"""
    angle = np.radians(ARM_SWEEP_DEG)
    return np.array([np.cos(angle), 0.0, np.sin(angle)])


def screen_arm_pivot() -> np.ndarray:
    """根部球心（世界坐标，米）；`ScreenArmJoint` 的节点原点就是它。"""
    return np.asarray(ARM_PIVOT_M, dtype=float)


def wrist_ball_offset() -> np.ndarray:
    """腕部球心相对梁端的高度偏移：梁顶 + (球半径 − 埋深)。"""
    return np.array([0.0, ARM_HEIGHT_M * 0.5 + WRIST_BALL_R_M - WRIST_EMBED_M, 0.0])


def wrist_center_world() -> np.ndarray:
    """腕部球心（世界坐标，米）= 根部球心 + 静止方向 × 连杆长度 + 腕球抬高量。"""
    return screen_arm_pivot() + screen_arm_direction() * ARM_LENGTH_M + wrist_ball_offset()


def screen_mount_point() -> np.ndarray:
    """屏幕挂点（世界坐标）= **屏底面中心**：腕球心沿屏幕本地 +Y 抬 `SCREEN_STALK_M`。"""
    return wrist_center_world() + screen_orientation()[:, 1] * SCREEN_STALK_M


def screen_orientation() -> np.ndarray:
    """屏幕的固定姿态：绕 +Y 转 `SCREEN_YAW_DEG`，再绕旋转后的本地 X 转 `SCREEN_TILT_DEG`。

    **不再按"从挂点指向眼位"实时求朝向**：那样只要悬臂常量一动，屏幕的倾角就跟着变
    （2026-12-02 把悬臂从 −Z 改到 +Z 时，倾角会从 23° 变成 34°，屏就"躺"下去了）。
    用户 2026-12-02 的要求是「**屏幕保持当前姿态**平移到连接杆顶点」，所以姿态写死，
    只让位置随悬臂走；是否正对观测者由 `screen_aim_report()` 每次构建打印出来盯漂移。
    """
    yaw = np.radians(SCREEN_YAW_DEG)
    tilt = np.radians(SCREEN_TILT_DEG)
    rotate_y = np.array(
        [[np.cos(yaw), 0.0, np.sin(yaw)], [0.0, 1.0, 0.0], [-np.sin(yaw), 0.0, np.cos(yaw)]]
    )
    rotate_x = np.array(
        [[1.0, 0.0, 0.0], [0.0, np.cos(tilt), -np.sin(tilt)], [0.0, np.sin(tilt), np.cos(tilt)]]
    )
    return rotate_y @ rotate_x


def screen_aim_report() -> dict[str, object]:
    """屏面法线偏离"挂点 → 观测者眼位"多少度。用来盯住姿态与站位是否还配得上。"""
    to_eye = np.asarray(OBSERVER_EYE_M, dtype=float) - screen_mount_point()
    to_eye /= np.linalg.norm(to_eye)
    normal = -screen_orientation()[:, 2]      # 屏面朝本地 −Z
    offset = float(np.degrees(np.arccos(np.clip(float(normal @ to_eye), -1.0, 1.0))))
    return {
        "screen_aim_offset_deg": round(offset, 2),
        "screen_normal": [round(float(value), 3) for value in normal],
        "to_eye": [round(float(value), 3) for value in to_eye],
    }


def screen_panel_center() -> np.ndarray:
    """屏心（世界坐标）：挂点沿屏幕"上"半高，沿"后"为 0（挂点在屏底面上）。只用于自检与报告。"""
    local = np.array([0.0, SCREEN_HEIGHT_M * 0.5, 0.0])
    return screen_mount_point() + screen_orientation() @ local


def screen_local(points: np.ndarray, rotation: np.ndarray | None = None) -> np.ndarray:
    """世界点 → 屏幕局部系（原点 = **腕部球心**，+X 右 / +Y 上 / +Z = 屏背法线）。

    原点取腕球心而不是挂点：屏幕的 GLB 原点、以及 `ScreenWristJoint` 的节点原点都是腕球心，
    用同一套坐标系，穿模自检与节点变换才不用来回换算（v4 之前的坑）。
    """
    rotation = screen_orientation() if rotation is None else rotation
    return (np.atleast_2d(points) - wrist_center_world()) @ rotation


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
# v5 目镜口：内孔半径 0.018 m（= 旧黑色镜片半径）。运行时像面盘的半径必须 ≤ 它，
# 否则圆盘会与目镜内壁相交；Kotlin 侧 `TelescopeMountRig.EYEPIECE_BORE_RADIUS_M` 与它同值。
EYEPIECE_BORE_RADIUS_M = 0.018
# 朝内黑衬筒的半径：比内孔大 0.5 mm，让顶圈压住它的上缘，避免出现一圈漏光的缝
EYEPIECE_SLEEVE_RADIUS_M = 0.0185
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
    mesh_color_by_face,
    mirror_report,
    render_preview,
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
# 支架：静止段（三脚架 / 立柱 / 控制盒 / 悬臂）与转动段（方位转台 / 叉架）
# ---------------------------------------------------------------------------
def append_builder(target: Builder, source: Builder) -> None:
    """把 `source` 的面并进 `target`（顶点索引整体后移）。

    悬臂单独搭一份 Builder 不是为了复用，而是为了**留一份可自检的几何**：
    `screen_clip_report` 要量"悬臂有没有压到显示区"，混进整台支架就分不出是哪几个顶点。
    """
    base = len(target.positions)
    target.positions.extend(source.positions)
    target.uvs.extend(source.uvs)
    target.faces.extend([[index + base for index in face] for face in source.faces])


def add_sphere(
    builder: Builder,
    center,
    radius: float,
    tile: int,
    latitude_steps: int = 6,
    longitude_steps: int = 12,
) -> None:
    """低模球（关节球头）：6 × 12 ⇒ 上下两极各 12 个三角 + 中间 60 个四边形。

    为什么自己搭而不用 `trimesh.creation.icosphere`：球要进同一张 UV 图集（材质按格取色），
    trimesh 的球没有我们的 UV 约定，合并后要另写一套 UV 映射。这里用经纬法直接落格。
    """
    center = np.asarray(center, dtype=float)
    latitudes = np.linspace(-np.pi / 2, np.pi / 2, latitude_steps + 1)
    longitudes = np.linspace(0.0, 2.0 * np.pi, longitude_steps, endpoint=False)

    def point(latitude: float, longitude: float) -> np.ndarray:
        return center + radius * np.array(
            [np.cos(latitude) * np.cos(longitude), np.sin(latitude), np.cos(latitude) * np.sin(longitude)]
        )

    for index in range(latitude_steps):
        low, high = latitudes[index], latitudes[index + 1]
        for column in range(longitude_steps):
            first = longitudes[column]
            second = longitudes[(column + 1) % longitude_steps]
            ring = [point(low, first), point(low, second), point(high, second), point(high, first)]
            normal = np.mean(ring, axis=0) - center
            if index == 0:                       # 南极：四边形退化成三角形
                builder.add_triangle([ring[1], ring[2], ring[3]], tile, normal)
            elif index == latitude_steps - 1:    # 北极
                builder.add_triangle([ring[0], ring[1], ring[3]], tile, normal)
            else:
                builder.add_quad(ring, tile, normal)


def build_screen_arm() -> Builder:
    """显示屏连杆（**根部球心为原点**的局部几何）：根部球头 + 梁 + 腕部球头。

    原点 = `screen_arm_pivot()`，也就是 `ScreenArmJoint` 的节点原点；静止方向 = 45°（烘在网格里）。
    连杆长度固定 `ARM_LENGTH_M` —— 两个球关节只在原地转，不改变长度（用户 2026-12-02 的约束）。

    两端球头是关节的视觉本体：根部球把 30 × 22 的梁根截面整个吞进去（半对角 18.6 mm < 20 mm），
    所以任何锥角下都看不到梁根的方角；腕部球 11 mm，埋进屏底面 3 mm 以内，
    所以屏幕怎么翻转都不会在前脸鼓出一个金属点（16 mm 厚的屏体兜得住）。
    """
    builder = Builder()
    pivot = screen_arm_pivot()
    wrist = wrist_center_world()
    builder.add_beam(
        pivot,
        wrist - wrist_ball_offset(),
        ARM_WIDTH_START_M,
        ARM_WIDTH_END_M,
        ARM_HEIGHT_M,
        TILE_CHARCOAL,
    )
    add_sphere(builder, pivot, ARM_ROOT_BALL_R_M, TILE_METAL)
    add_sphere(builder, wrist, WRIST_BALL_R_M, TILE_METAL)
    return builder


def build_mount_base() -> tuple[trimesh.Trimesh, np.ndarray]:
    """静止段：三脚架 / 撑杆 / 立柱 / 控制盒 / 悬臂承窝（不随任何关节转）。

    原点 = 底面中心：地面 y = 0、对称面 x = 0、俯仰关节平面 z = 0。
    连杆不在这里 —— 它是 `ScreenArmJoint` 的子件，单独一份 `telescope_arm_v5.glb`。
    """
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

    # 控制盒 + 连杆承窝
    builder.add_box(list(CONTROL_BOX_CENTER_M), list(CONTROL_BOX_SIZE_M), TILE_CHARCOAL)
    # 承窝圈：盒 +X 面外伸出 10 mm 的固定环座，球头装在它里面（球自己属于连杆那一份）
    pivot = screen_arm_pivot()
    builder.add_cylinder(
        [
            CONTROL_BOX_CENTER_M[0] + CONTROL_BOX_SIZE_M[0] * 0.5 + ARM_SOCKET_LEN_M * 0.5 - 0.002,
            pivot[1],
            pivot[2],
        ],
        [1, 0, 0],
        ARM_SOCKET_R_M,
        ARM_SOCKET_LEN_M,
        TILE_METAL,
        TILE_METAL,
        SMALL_CYLINDER_SEGMENTS,
    )

    mesh = builder.build()
    # **不要按包围盒居中**：承窝只在 +X 一侧，按包围盒居中会把整个支架往 −X 推，
    # 关节就离开 x = 0，镜筒一挂上去就偏。X / Z 保持建模时的原点（对称面 = x0、关节 = z0），
    # 只把最低点抬到 y = 0。
    lift = -float(mesh.vertices[:, 1].min())
    mesh.apply_translation([0.0, lift, 0.0])
    return mesh, np.asarray(builder.uvs, dtype=float)


def build_fork() -> tuple[trimesh.Trimesh, np.ndarray]:
    """转动段：方位转台 + 叉座 + 两条平行叉臂 + 轴承座 + 横撑。

    原点烘在**方位轴** (0, YAW_Y_M, 0)：运行时把这个实体绕自己的 +Y 转，
    转的就是"叉座 + 轴承 + 挂在上面的镜筒"整体（用户 2026-12-02 的要求）。
    """
    builder = Builder()

    # 方位转台：盘面比立柱顶法兰略小，露一道缝 ⇒ 从侧面看得出这一节是转的
    builder.add_cylinder(
        [0.0, YAW_Y_M + TURNTABLE_HEIGHT_M * 0.5, 0.0],
        [0, 1, 0],
        TURNTABLE_RADIUS_M,
        TURNTABLE_HEIGHT_M,
        TILE_METAL,
        TILE_METAL,
        CYLINDER_SEGMENTS,
    )

    # 叉座 + 两条平行叉臂 + 轴承座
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

    mesh = builder.build()
    mesh.apply_translation([0.0, -YAW_Y_M, 0.0])
    return mesh, np.asarray(builder.uvs, dtype=float)



# ---------------------------------------------------------------------------
# 镜筒
# ---------------------------------------------------------------------------
def _add_inner_sleeve(
    builder: Builder,
    bottom_y: float,
    top_y: float,
    radius: float,
    z_center: float,
    tile: int,
    segments: int = SMALL_CYLINDER_SEGMENTS,
) -> None:
    """加一段**朝内**的圆柱内衬（v5 目镜口用）。

    为什么必须朝内：望远镜材质是单面的，从目镜口往下看时，筒壁的外表面是背面、
    会被剔除；没有内衬就会"透过筒壁看见舱壁"。法线朝内 = 从孔里看到的是内衬本身。
    """
    angles = np.linspace(0.0, 2.0 * np.pi, segments, endpoint=False)

    def point(y: float, angle: float) -> list[float]:
        return [radius * np.cos(angle), y, z_center + radius * np.sin(angle)]

    for index in range(segments):
        angle_a = angles[index]
        angle_b = angles[(index + 1) % segments]
        middle = angle_a + np.pi / segments
        inward = [-np.cos(middle), 0.0, -np.sin(middle)]
        builder.add_quad(
            [point(bottom_y, angle_a), point(top_y, angle_a), point(top_y, angle_b), point(bottom_y, angle_b)],
            tile,
            inward,
        )


def _add_ring(
    builder: Builder,
    y: float,
    inner_radius: float,
    outer_radius: float,
    z_center: float,
    tile: int,
    segments: int = SMALL_CYLINDER_SEGMENTS,
) -> None:
    """加一个水平圆环（法线 +Y），用来封住开口与外壁之间的环形缝。"""
    angles = np.linspace(0.0, 2.0 * np.pi, segments, endpoint=False)

    def point(radius: float, angle: float) -> list[float]:
        return [radius * np.cos(angle), y, z_center + radius * np.sin(angle)]

    for index in range(segments):
        angle_a = angles[index]
        angle_b = angles[(index + 1) % segments]
        builder.add_quad(
            [
                point(inner_radius, angle_a),
                point(outer_radius, angle_a),
                point(outer_radius, angle_b),
                point(inner_radius, angle_b),
            ],
            tile,
            [0.0, 1.0, 0.0],
        )


def _add_disc(
    builder: Builder,
    y: float,
    radius: float,
    z_center: float,
    tile: int,
    segments: int = SMALL_CYLINDER_SEGMENTS,
) -> None:
    """加一个朝上的水平圆盘（法线 +Y），用来封住内衬底端。"""
    angles = np.linspace(0.0, 2.0 * np.pi, segments, endpoint=False)
    center = [0.0, y, z_center]
    for index in range(segments):
        angle_a = angles[index]
        angle_b = angles[(index + 1) % segments]
        point_a = [radius * np.cos(angle_a), y, z_center + radius * np.sin(angle_a)]
        point_b = [radius * np.cos(angle_b), y, z_center + radius * np.sin(angle_b)]
        builder.add_triangle([center, point_a, point_b], tile, [0.0, 1.0, 0.0])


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
    # v5：目镜筒**不封顶**（观察像面要从口里看进去；封顶会让"去掉遮挡"变成一句空话）
    builder.add_cylinder(
        [0.0, (eyepiece_bottom + EYEPIECE_TOP_Y_M) * 0.5, DIAGONAL_CENTER_Z_M],
        [0, 1, 0],
        EYEPIECE_RADIUS_M,
        EYEPIECE_TOP_Y_M - eyepiece_bottom,
        TILE_METAL,
        None,
        SMALL_CYLINDER_SEGMENTS,
    )
    # 眼杯：橡胶圈，整机最高点就是它的顶面（1.600 m）；同样不封顶
    builder.add_cylinder(
        [0.0, EYEPIECE_TOP_Y_M + EYECUP_HEIGHT_M * 0.5, DIAGONAL_CENTER_Z_M],
        [0, 1, 0],
        EYECUP_RADIUS_M,
        EYECUP_HEIGHT_M,
        TILE_BLACK,
        None,
        SMALL_CYLINDER_SEGMENTS,
        radius_end=EYEPIECE_RADIUS_M + 0.002,
    )
    # 目镜内衬：朝内的黑筒。单面材质从开口看进去时，筒壁的外表面会被背面剔除掉，
    # 没有这层内衬就会"透过筒壁看见舱壁"。
    _add_inner_sleeve(
        builder,
        bottom_y=eyepiece_bottom,
        top_y=EYEPIECE_TOP_Y_M + EYECUP_HEIGHT_M,
        radius=EYEPIECE_SLEEVE_RADIUS_M,
        z_center=DIAGONAL_CENTER_Z_M,
        tile=TILE_BLACK,
    )
    # 顶圈：封住"内衬外壁 ↔ 眼杯外径"之间的环形缝。
    # 内孔 = 观察孔（EYEPIECE_BORE_RADIUS_M），运行时像面盘就藏在它下面 2 mm。
    _add_ring(
        builder,
        y=EYEPIECE_TOP_Y_M + EYECUP_HEIGHT_M,
        inner_radius=EYEPIECE_BORE_RADIUS_M,
        outer_radius=EYEPIECE_RADIUS_M + 0.002,
        z_center=DIAGONAL_CENTER_Z_M,
        tile=TILE_BLACK,
    )
    # 内衬底封板：从观察孔往下看时，底端是天顶镜盒的顶面；封一块黑盘避免看到盒体接缝
    _add_disc(
        builder,
        y=eyepiece_bottom,
        radius=EYEPIECE_SLEEVE_RADIUS_M,
        z_center=DIAGONAL_CENTER_Z_M,
        tile=TILE_BLACK,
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
    """控制显示屏。原点 = **腕部球心**（屏幕安装点），屏面朝本地 −Z，屏体长在 +Y 一侧。

    原点选腕部球心而不是屏底边：`ScreenWristJoint` 的节点原点就在球心，屏幕绕着球心翻，
    所以网格坐标必须与那个原点一致 —— 这样"翻转"就只是给节点写一个旋转，不用再补偏移。
    这跟镜筒"原点 = 关节轴心"是同一条约定：**每个可动件的原点就是它的转轴点**。
    """
    builder = Builder()
    # 屏体：先在"屏心为原点"的坐标里建，最后整体平移（+Y 抬到屏底面上方、再抬到腕球心上方）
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
    # 背面加强板：v4 之后屏幕是靠**底面中部的球关节**挂着的，背后这块只当"控制板舱"，
    # 不再有安装柱（旧版的短柱是给"杆从背后插进来"用的，那种拓扑已经在 v3 第二版被否掉了）
    builder.add_box([0.0, 0.0, half_depth + 0.008], [0.070, 0.070, 0.016], TILE_CHARCOAL)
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

    # 底部短杆 + 球头座：屏幕整体沿 +Y 抬半个屏高（屏心 → 屏底面），再抬 SCREEN_STALK_M（屏底面 → 腕球心）
    # 短杆在"屏心为原点"的坐标里是屏体下方那一截；杆根正好落在腕球心，翻转时埋在球头里。
    builder.add_cylinder(
        [0.0, -(SCREEN_HEIGHT_M * 0.5 + SCREEN_STALK_M * 0.5), 0.0],
        [0, 1, 0],
        SCREEN_STALK_R_M,
        SCREEN_STALK_M,
        TILE_METAL,
        TILE_METAL,
        SMALL_CYLINDER_SEGMENTS,
    )
    # 杆顶与屏底的过渡圆盘：口径比杆大，读成"屏幕底座"，也把杆与屏的接缝盖住（落在屏底面下方 8 mm）
    builder.add_cylinder(
        [0.0, -SCREEN_HEIGHT_M * 0.5 - 0.004, 0.0],
        [0, 1, 0],
        0.020,
        0.008,
        TILE_METAL,
        TILE_METAL,
        SMALL_CYLINDER_SEGMENTS,
    )

    mesh = builder.build()
    mesh.apply_translation([0.0, SCREEN_HEIGHT_M * 0.5 + SCREEN_STALK_M, 0.0])
    return mesh, np.asarray(builder.uvs, dtype=float)



# ---------------------------------------------------------------------------
# 装配与验收
# ---------------------------------------------------------------------------
def rigged_scene(
    base: trimesh.Trimesh,
    fork: trimesh.Trimesh,
    tube: trimesh.Trimesh,
    arm: trimesh.Trimesh,
    screen: trimesh.Trimesh,
) -> trimesh.Scene:
    """把五件拼成**带关节层级**的整机场景（导出成单文件 GLB）。

    层级（关节名就是运行时按名字找的锚点，glTF 里是普通 node，不带 skin）：

        TelescopeRoot
        ├── Base            静止：三脚架 + 立柱 + 控制盒 + 连杆承窝
        ├── YawJoint        方位轴：原点 (0, YAW_Y_M, 0)，转轴 = 本地 +Y
        │   ├── Fork        方位转台 + 叉架（原点已烘在方位轴 ⇒ 局部变换 = 单位阵）
        │   └── PitchJoint  俯仰轴：原点 (0, JOINT_Y_M − YAW_Y_M, 0)，转轴 = 本地 +X
        │       └── Tube    镜筒（原点已烘在关节 ⇒ 局部变换 = 单位阵）
        └── ScreenArmJoint  连杆根部球心：原点 ARM_PIVOT_M，**静止旋转 = 单位阵**
            ├── Arm         连杆（根部球 + 梁 + 腕球；原点 = 球心，45° 已烘进网格）
            └── ScreenWristJoint  腕部球心：原点 = 根部 + 静止方向 × 0.290 + 腕球抬高量
                └── Screen  控制屏（原点 = 腕球心，屏体朝本地 +Y；
                                   静止姿态 = `screen_orientation()`，挂在**网格节点**上）

    **两个屏幕关节（ScreenArmJoint / ScreenWristJoint）的静止旋转都是单位阵**：
    45° 的连杆方向烘在 `Arm` 网格里，168° / 23° 的屏幕姿态挂在 `Screen` 网格节点上，都不写进关节。
    所以运行时写 `Quat.fromAxisAngle(任意轴, 角度)` 就是"绕着这个球心转"，锥形判据直接是旋转角大小；
    屏幕的可见朝向 = `qA · qW · screen_orientation()`，那一项常量由资产带着，代码不用补。

    **不是 skin**：机械刚性关节不走蒙皮（ADR-0014 §2.3；而且 KB 06 §7.5 实测写骨架关节
    变换不出画）。这里的"骨骼"是节点层级，运行时对节点写 `TransformComponent` 就能转。
    """
    scene = trimesh.Scene()

    scene.add_geometry(base.copy(), geom_name="base", node_name="Base")

    root = scene.graph.base_frame
    scene.graph.update(
        frame_to="YawJoint",
        frame_from=root,
        matrix=trimesh.transformations.translation_matrix([0.0, YAW_Y_M, 0.0]),
    )
    scene.add_geometry(fork.copy(), geom_name="fork", node_name="Fork", parent_node_name="YawJoint")
    scene.graph.update(
        frame_to="PitchJoint",
        frame_from="YawJoint",
        matrix=trimesh.transformations.translation_matrix([0.0, JOINT_Y_M - YAW_Y_M, JOINT_Z_M]),
    )
    scene.add_geometry(tube.copy(), geom_name="tube", node_name="Tube", parent_node_name="PitchJoint")

    scene.graph.update(
        frame_to="ScreenArmJoint",
        frame_from=root,
        matrix=trimesh.transformations.translation_matrix(screen_arm_pivot()),
    )
    scene.add_geometry(arm.copy(), geom_name="arm", node_name="Arm", parent_node_name="ScreenArmJoint")
    wrist_local = wrist_center_world() - screen_arm_pivot()
    scene.graph.update(
        frame_to="ScreenWristJoint",
        frame_from="ScreenArmJoint",
        matrix=trimesh.transformations.translation_matrix(wrist_local),
    )
    scene.add_geometry(screen.copy(), geom_name="screen", node_name="Screen", parent_node_name="ScreenWristJoint")
    # v4 修复（2026-12-02）：屏幕的静止姿态（绕 +Y 168°，再绕本地 X 23°）必须挂在 **Screen 网格节点**上。
    # 之前这里只有平移 ⇒ 整机 GLB 里的屏幕面朝 −Z（朝墙），与拆件路线（world_parts 会转）差 154°。
    # 不烘进顶点、也不写进 ScreenWristJoint：腕关节的静止旋转保持单位阵，运行时写它仍是"绕腕球心翻"。
    rest_screen = np.eye(4)
    rest_screen[:3, :3] = screen_orientation()
    scene.graph.update(frame_to="Screen", frame_from="ScreenWristJoint", matrix=rest_screen)
    return scene


def world_parts(
    base: trimesh.Trimesh,
    fork: trimesh.Trimesh,
    tube: trimesh.Trimesh,
    arm: trimesh.Trimesh,
    screen: trimesh.Trimesh,
) -> list[tuple[trimesh.Trimesh, str]]:
    """五件按整机世界位姿摆好（预览图与射线判据共用，避免两处各写一套变换）。"""
    placed_fork = fork.copy()
    placed_fork.apply_translation([0.0, YAW_Y_M, 0.0])
    placed_tube = tube.copy()
    placed_tube.apply_translation([0.0, JOINT_Y_M, JOINT_Z_M])
    placed_arm = arm.copy()
    placed_arm.apply_translation(screen_arm_pivot())
    placed_screen = screen.copy()
    transform = np.eye(4)
    transform[:3, :3] = screen_orientation()
    transform[:3, 3] = wrist_center_world()
    placed_screen.apply_transform(transform)
    return [
        (base.copy(), "base"),
        (placed_fork, "fork"),
        (placed_tube, "tube"),
        (placed_arm, "arm"),
        (placed_screen, "screen"),
    ]


def screen_clip_report(arm: trimesh.Trimesh) -> dict[str, object]:
    """量连杆有没有压住显示屏，且**在腕关节转到底时也不压**。

    判据与用户看到的缺陷一一对应：
    - `display_cover_vertices`：顶点在**显示区**矩形内、且比屏面更靠前 ⇒ 屏幕上会被压出一块。
      这个数必须是 0；括号里给出行程两端的最坏值（`…_at_limit`）。
    - `bezel_penetration_m`：顶点在屏幕轮廓内、比背板更靠前的最大深度。只要不超过屏体厚度
      （16 mm）就是埋在机身里，看不见；超过就会从正面穿出来。
    - `plan_clearance_m`：屏幕水平投影到整机中轴的最小距离减去叉架横扫半径（0.197 m），
      方位轴转一圈屏幕不会被叉架扫到。

    **把连杆顶点转到屏幕局部系时，屏幕自身怎么转是不影响的**：屏幕是腕关节的子件，
    连杆是腕关节的父件，两者相对位姿只由腕关节的旋转决定。所以这里固定连杆、按
    ±`WRIST_LIMIT_DEG` 转"屏幕坐标系"，等价于让屏幕绕球心转到底再量一遍。
    """
    half_w = SCREEN_WIDTH_M * 0.5
    # 屏幕本地系原点 = 腕球心 ⇒ 屏底边在 +SEAT，屏顶在 +SEAT+H
    bottom = SCREEN_STALK_M
    top = SCREEN_STALK_M + SCREEN_HEIGHT_M
    surface_w, surface_h = SCREEN_SURFACE_M
    bezel_h = (SCREEN_HEIGHT_M - surface_h) * 0.5
    body_depth = SCREEN_DEPTH_M
    half_depth = body_depth * 0.5

    arm_vertices = np.asarray(arm.vertices, dtype=float)

    def measure(local: np.ndarray) -> tuple[int, float]:
        inside_body = (np.abs(local[:, 0]) <= half_w) & (local[:, 1] >= bottom) & (local[:, 1] <= top)
        in_front = local[:, 2] < 0.0
        inside_display = (
            (np.abs(local[:, 0]) <= surface_w * 0.5)
            & (local[:, 1] >= bottom + bezel_h)
            & (local[:, 1] <= top - bezel_h)
        )
        # "压住显示区" = 落在显示矩形内、且已经越过屏前脸（显示面在 z = −D/2 − 0.6 mm）
        covering = int((inside_display & (local[:, 2] < -half_depth)).sum())
        depth = float((-local[inside_body & in_front, 2]).max()) if np.any(inside_body & in_front) else 0.0
        return covering, depth

    rotation = screen_orientation()
    covering, penetration = measure(screen_local(arm_vertices, rotation))
    worst_covering, worst_penetration = covering, penetration
    for axis in ((1.0, 0.0, 0.0), (0.0, 1.0, 0.0), (0.0, 0.0, 1.0)):
        for sign in (-1.0, 1.0):
            limit = trimesh.transformations.rotation_matrix(
                np.radians(sign * WRIST_LIMIT_DEG), axis  # type: ignore[arg-type]
            )[:3, :3]
            swept, swept_depth = measure(screen_local(arm_vertices, rotation @ limit))
            worst_covering = max(worst_covering, swept)
            worst_penetration = max(worst_penetration, swept_depth)

    # 屏幕水平投影到中轴的距离：只用屏幕体（不含旋钮）的 8 个角
    corners = []
    for sign_x in (-0.5, 0.5):
        for sign_y in (-1.0, 1.0):
            for sign_z in (-0.5, 0.5):
                point = np.array(
                    [sign_x * SCREEN_WIDTH_M, bottom + (sign_y + 1.0) * SCREEN_HEIGHT_M * 0.5, sign_z * body_depth]
                )
                corners.append(point)
    world = np.asarray(corners) @ rotation.T + wrist_center_world()
    plan_radius = float(np.hypot(world[:, 0], world[:, 2]).min())
    fork_sweep = float(np.hypot(FORK_BASE_SIZE_M[0] * 0.5, FORK_BASE_SIZE_M[2] * 0.5))
    return {
        "display_cover_vertices": covering,
        "display_cover_vertices_at_limit": worst_covering,
        "bezel_penetration_m": round(penetration, 4),
        "bezel_penetration_at_limit_m": round(worst_penetration, 4),
        "bezel_budget_m": body_depth,
        "screen_plan_radius_m": round(plan_radius, 4),
        "fork_sweep_radius_m": round(fork_sweep, 4),
        "plan_clearance_m": round(plan_radius - fork_sweep, 4),
        "screen_top_y_m": round(float(world[:, 1].max()), 4),
        "fork_base_bottom_y_m": FORK_BASE_BOTTOM_Y_M,
        "wrist_limit_deg": WRIST_LIMIT_DEG,
    }


def silhouette_mesh(*meshes: trimesh.Trimesh) -> trimesh.Trimesh:
    """只保留几何（丢掉材质 / UV），给射线穿模判据用。"""
    vertices = []
    faces = []
    offset = 0
    for mesh in meshes:
        points = np.asarray(mesh.vertices, dtype=float)
        vertices.append(points)
        faces.append(np.asarray(mesh.faces, dtype=np.int64) + offset)
        offset += len(points)
    return trimesh.Trimesh(vertices=np.vstack(vertices), faces=np.vstack(faces), process=False)


def rotate_points(points: np.ndarray, axis, angle_deg: float, center: np.ndarray) -> np.ndarray:
    """把点集绕 `center` + `axis` 转 `angle_deg`（右手定则，角度制）。"""
    rotation = trimesh.transformations.rotation_matrix(np.radians(angle_deg), np.asarray(axis, float))[:3, :3]
    return (np.asarray(points, dtype=float) - center) @ rotation.T + center


def rotated_about(mesh: trimesh.Trimesh, axis: np.ndarray, angle_deg: float, center: np.ndarray) -> np.ndarray:
    """把网格顶点绕 `center` + `axis` 转 `angle_deg`，返回世界坐标顶点（不新建网格）。"""
    return rotate_points(np.asarray(mesh.vertices, dtype=float), axis, angle_deg, center)


def buried_points(
    points: np.ndarray,
    triangles: np.ndarray,
    ignore_center: np.ndarray,
    ignore_radius_m: float,
    depth_m: float = 0.002,
) -> int:
    """`points` 里有多少个**真的埋进** `triangles` 围成的实体（两个不共线方向 × 正负偏移）。

    三个必要的过滤：
    - 关节球心附近的点本来就埋在承窝 / 球头里，排除 —— 那是设计上的过盈，不是穿模。
    - **埋深 2 mm 才算**：与表面重合的刮擦点（实测屏幕上沿 / 连杆顶面正好共面时会出现 20–30 个）
      在射线奇偶判据下会随机判成"在内"，但埋深是 0 mm，画面上看不出穿插。做法是同一个点沿
      第三个方向正负各偏 2 mm 再判：真在内部的两侧都在内，刮擦点只有一侧在内。
    - 两个不共线的射线方向取交集：单一方向在掠射面上会误判（与 `--check-pitch` 同口径）。
    """
    from split_telescope import parities_inside  # 与拆件工具共用同一套射线判据

    points = points[np.linalg.norm(points - ignore_center, axis=1) > ignore_radius_m]
    if len(points) == 0:
        return 0
    # 去重 + 隔点取样：Builder 每个四边形都新加 4 个顶点，同一位置会重复 2–4 次；
    # 去重后 580 → 137 个点，再隔点取一次，射线判据的开销降到 1/8，量级结论不变。
    points = np.unique(points, axis=0)[::2]
    first = np.array([0.35, 0.90, 0.25])
    second = np.array([-0.50, 0.62, 0.60])
    first /= np.linalg.norm(first)
    second /= np.linalg.norm(second)
    shift = np.array([0.31, 0.67, 0.68])
    shift = shift / np.linalg.norm(shift) * depth_m
    inside = np.ones(len(points), dtype=bool)
    for direction in (first, second):
        inside &= parities_inside(points + shift, triangles, direction)
        inside &= parities_inside(points - shift, triangles, direction)
    return int(inside.sum())


def joint_sweep_report(
    base: trimesh.Trimesh,
    fork: trimesh.Trimesh,
    tube: trimesh.Trimesh,
    arm: trimesh.Trimesh,
    screen: trimesh.Trimesh,
    step: float = 5.0,
    max_angle: float = 60.0,
) -> dict[str, object]:
    """量两个屏幕球关节的可用行程（射线奇偶判据，与 --check-pitch 同一实现）。

    返回：
    - `arm_cone_deg`：悬臂绕根部球心，在**最坏方位**上还能走多少度（对称锥半角的上界）。
      每个方位都单列，因为根部球心偏在 +X 侧，向 −X 摆会先撞控制盒 / 立柱。
    - `wrist_*`：屏幕绕腕球心，分别绕世界 X（点头）/ Y（左右）/ Z（翻转）各能走多少度。
      三个轴分开量，是因为屏幕静止姿态是斜的（Y168° + X23°），单看一个轴不足以定行程。
    - 判据：埋进实体的取样点数 ≤ `SAMPLING_NOISE_POINTS` 才算过，与俯仰判据同口径。

    代价：约 15–25 s（每个角度都要对 ~3,100 个三角形做两遍射线奇偶）。
    """
    from split_telescope import SAMPLING_NOISE_POINTS

    placed = {name: mesh for mesh, name in world_parts(base, fork, tube, arm, screen)}
    obstacles_for_arm = np.asarray(
        silhouette_mesh(placed["base"], placed["fork"], placed["tube"]).triangles, dtype=float
    )
    obstacles_for_wrist = np.asarray(
        silhouette_mesh(placed["base"], placed["fork"], placed["tube"], placed["arm"]).triangles, dtype=float
    )

    arm_pivot = screen_arm_pivot()
    wrist = wrist_center_world()
    arm_mover = silhouette_mesh(placed["arm"], placed["screen"])
    screen_mover = placed["screen"]

    rest = screen_arm_direction()
    up = np.array([0.0, 1.0, 0.0])
    side = np.cross(rest, up)
    side /= np.linalg.norm(side)

    def furthest_ok(measure) -> float:
        """从 0° 往外走，最后一个"干净"的角度。撞上就停（不跳过障碍再找下一个绿点）。"""
        best = 0.0
        angle = step
        while angle <= max_angle + 1e-6:
            if measure(angle) > SAMPLING_NOISE_POINTS:
                break
            best = angle
            angle += step
        return best

    azimuths = list(range(0, 360, 30))
    arm_by_azimuth: dict[int, float] = {}
    for azimuth in azimuths:
        direction = np.radians(azimuth)
        axis = np.cos(direction) * up + np.sin(direction) * side
        arm_by_azimuth[azimuth] = furthest_ok(
            lambda angle, axis=axis: buried_points(
                rotated_about(arm_mover, axis, angle, arm_pivot),
                obstacles_for_arm,
                arm_pivot,
                0.035,
            )
        )
        print(f"  连杆方位 {azimuth:3d}°：安全摆动 {arm_by_azimuth[azimuth]:.0f}°")

    wrist_by_axis: dict[str, float] = {}
    for name, axis in (("x_pitch", (1.0, 0.0, 0.0)), ("y_yaw", (0.0, 1.0, 0.0)), ("z_roll", (0.0, 0.0, 1.0))):
        axis_array = np.asarray(axis, dtype=float)
        values = []
        for sign in (-1.0, 1.0):
            limit = furthest_ok(
                lambda angle, sign=sign, axis_array=axis_array: buried_points(
                    rotated_about(screen_mover, axis_array, sign * angle, wrist),
                    obstacles_for_wrist,
                    wrist,
                    0.020,
                )
            )
            values.append(limit)
            print(f"  屏幕绕 {axis_array.astype(int)} {'−' if sign < 0 else '+'}：安全 {limit:.0f}°")
        wrist_by_axis[name] = min(values)

    # 出厂值必须**成对 + 全方向**验过：连杆摆到锥角极限时，屏幕再绕**任意轴**翻到腕角极限，
    # 两者合起来不能穿。单独量"连杆行程"是连杆在静止腕姿下量的，单独量"腕行程"是腕在静止连杆下量的，
    # 两个上界不能直接相加（屏幕是连杆的子件，连杆一转屏幕就整体挪位）。
    # 轴取 13 个方向（±X/±Y/±Z + 8 条面对角线）：(a, +θ) 与 (−a, −θ) 同义，所以 13 个轴 × 正负号
    # 就覆盖了所有旋转方向（实测最坏点出现在对角轴上，只测三根主轴会漏）。
    # **障碍物里的连杆必须是转过的那一根**：屏幕跟着连杆走，拿静止连杆当障碍物量的是另一套位姿。
    combined_axes = [
        np.asarray(combo, dtype=float) / np.linalg.norm(combo)
        for combo in (
            (1, 0, 0), (0, 1, 0), (0, 0, 1),
            (1, 1, 0), (1, -1, 0), (0, 1, 1), (0, 1, -1), (1, 0, 1), (1, 0, -1),
            (1, 1, 1), (1, 1, -1), (1, -1, 1), (-1, 1, 1),
        )
    ]
    static_obstacles = np.asarray(silhouette_mesh(placed["base"], placed["fork"], placed["tube"]).triangles, dtype=float)
    arm_faces = np.asarray(placed["arm"].faces)
    worst_combined = 0
    worst_case = ""
    for azimuth in azimuths:
        direction = np.radians(azimuth)
        arm_axis = np.cos(direction) * up + np.sin(direction) * side
        arm_pose = rotated_about(placed["arm"], arm_axis, ARM_CONE_LIMIT_DEG, arm_pivot)
        moved_arm = trimesh.Trimesh(vertices=arm_pose, faces=arm_faces, process=False)
        obstacles = np.asarray(
            silhouette_mesh(placed["base"], placed["fork"], placed["tube"], moved_arm).triangles, dtype=float
        )
        arm_buried = buried_points(arm_pose, static_obstacles, arm_pivot, 0.035)
        screen_pose = rotated_about(screen_mover, arm_axis, ARM_CONE_LIMIT_DEG, arm_pivot)
        moved_wrist = rotate_points(wrist[None, :], arm_axis, ARM_CONE_LIMIT_DEG, arm_pivot)[0]
        for axis in combined_axes:
            for sign in (-1.0, 1.0):
                screen_turned = rotate_points(screen_pose, axis, sign * WRIST_LIMIT_DEG, moved_wrist)
                buried = arm_buried + buried_points(screen_turned, obstacles, moved_wrist, 0.020)
                if buried > worst_combined:
                    worst_combined = buried
                    worst_case = (
                        f"连杆 {azimuth}° + 屏幕轴 {np.round(axis, 2)} {'−' if sign < 0 else '+'}"
                    )
    label = "PASS" if worst_combined <= SAMPLING_NOISE_POINTS else "FAIL"
    print(
        f"  [{label}] 组合行程（连杆锥角 {ARM_CONE_LIMIT_DEG:.0f}° × 屏幕任意轴 {WRIST_LIMIT_DEG:.0f}°）："
        f"最坏埋点 {worst_combined} 个（判据 ≤ {SAMPLING_NOISE_POINTS}）"
        f"{'：' + worst_case if worst_case else ''}"
    )

    return {
        "arm_cone_by_azimuth_deg": arm_by_azimuth,
        "arm_cone_deg": min(arm_by_azimuth.values()),
        "wrist_by_axis_deg": wrist_by_axis,
        "wrist_deg": min(wrist_by_axis.values()),
        "combined_worst_buried_points": worst_combined,
        "combined_worst_case": worst_case,
        "combined_pass": worst_combined <= SAMPLING_NOISE_POINTS,
        "published_arm_cone_deg": ARM_CONE_LIMIT_DEG,
        "published_wrist_deg": WRIST_LIMIT_DEG,
        "step_deg": step,
        "max_angle_deg": max_angle,
    }



# 软光栅预览 `render_preview`、面取色 `mesh_color_by_face`、镜像量化 `mirror_report`
# 都在 `mesh_kit`：第二个程序化资产（座舱操作件）也用同一套，抽出去避免两份实现漂移。
# `mirror_report` 判据不变：只报数不设门槛（支架上挂着一块偏离中轴的屏幕臂）。


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="程序化生成专业天文望远镜（底座 / 叉架 / 镜筒 / 连杆 / 控制屏）"
    )
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    parser.add_argument("--stem", default="telescope")
    parser.add_argument("--check-pitch", action="store_true", help="逐 10° 量俯仰安全区间（慢，约 15 s）")
    parser.add_argument(
        "--check-joints", action="store_true", help="量两个屏幕球关节的可用锥角（慢，约 20 s）"
    )
    parser.add_argument("--no-preview", action="store_true", help="不导出带关节层级的整机 GLB")
    parser.add_argument("--render", action="store_true", help="额外出一张四面软光栅预览图")
    parser.add_argument(
        "--version",
        type=int,
        default=4,
        help="资产版本号（文件名 _vN）；v1 = 作废的 Tripo 拆件，v2 = 无方位轴，v3 = 悬臂焊死，v4 = 两个球关节",
    )
    args = parser.parse_args(argv)

    args.out_dir.mkdir(parents=True, exist_ok=True)

    base, base_uv = build_mount_base()
    base_atlas = apply_visual(base, base_uv, "telescope_base", with_screen=False)

    fork, fork_uv = build_fork()
    fork_atlas = apply_visual(fork, fork_uv, "telescope_fork", with_screen=False)

    tube, tube_uv = build_tube()
    tube_atlas = apply_visual(tube, tube_uv, "telescope_tube", with_screen=False)

    arm_builder = build_screen_arm()
    arm, arm_uv = arm_builder.build(), np.asarray(arm_builder.uvs, dtype=float)
    # 连杆的网格按世界坐标建（几何常量都写在世界系里，好核对），导出前搬到**根部球心**为原点：
    # `ScreenArmJoint` 的节点原点就是球心，网格必须与它同系。
    arm.apply_translation(-screen_arm_pivot())
    arm_atlas = apply_visual(arm, arm_uv, "telescope_arm", with_screen=False)

    screen, screen_uv = build_screen()
    screen_atlas = apply_visual(screen, screen_uv, "telescope_screen", with_screen=True)

    version_tag = f"v{args.version}"
    outputs = {
        "base": (args.out_dir / f"{args.stem}_base_{version_tag}.glb", base),
        "fork": (args.out_dir / f"{args.stem}_fork_{version_tag}.glb", fork),
        "tube": (args.out_dir / f"{args.stem}_tube_{version_tag}.glb", tube),
        "arm": (args.out_dir / f"{args.stem}_arm_{version_tag}.glb", arm),
        "screen": (args.out_dir / f"{args.stem}_screen_{version_tag}.glb", screen),
    }

    report: dict[str, object] = {
        "joints": {
            # 方位轴：立柱顶面中心，世界 +Y；转 叉架 + 镜筒（+ 叉架上的轴承）
            "yaw": {"origin_m": [0.0, YAW_Y_M, 0.0], "axis": "local +Y", "turns": "Fork + PitchJoint"},
            # 俯仰轴：两根轴承销的连线，本地 +X；只转镜筒
            "pitch": {"origin_m": [0.0, JOINT_Y_M, JOINT_Z_M], "axis": "local +X", "turns": "Tube"},
            # 连杆根部球关节：静止旋转 = 单位阵，写任意轴的旋转就是绕球心摆
            "screen_arm": {
                "origin_m": [round(float(value), 4) for value in screen_arm_pivot()],
                "rest_rotation": "identity（45° 已烘进 Arm 网格）",
                "cone_limit_deg": ARM_CONE_LIMIT_DEG,
                "turns": "Arm + ScreenWristJoint",
            },
            # 屏幕腕部球关节：静止旋转 = 单位阵，写任意轴的旋转就是绕球心翻
            "screen_wrist": {
                "origin_m": [round(float(value), 4) for value in wrist_center_world()],
                "rest_rotation": "identity（屏的 168° / 23° 挂在 Screen 网格节点上）",
                "limit_deg": WRIST_LIMIT_DEG,
                "turns": "Screen",
            },
        },
        "screen_mount_m": [round(float(value), 4) for value in screen_mount_point()],
        "screen_center_m": [round(float(value), 4) for value in screen_panel_center()],
        "screen_aim": screen_aim_report(),
        "arm_sweep_deg": ARM_SWEEP_DEG,
        "arm_length_m": ARM_LENGTH_M,
    }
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

    clip = screen_clip_report(arm)
    report["screen_clip"] = clip
    verdict = (
        "PASS"
        if clip["display_cover_vertices_at_limit"] == 0
        and clip["bezel_penetration_at_limit_m"] <= clip["bezel_budget_m"]
        else "FAIL"
    )
    print(
        f"[{verdict}] 连杆穿模（含腕关节 ±{clip['wrist_limit_deg']:.0f}° 行程两端）："
        f"压住显示区的顶点 {clip['display_cover_vertices']} 个（最坏 {clip['display_cover_vertices_at_limit']}），"
        f"埋进屏体 {clip['bezel_penetration_m'] * 1000:.1f} mm（最坏 "
        f"{clip['bezel_penetration_at_limit_m'] * 1000:.1f} mm，上限 {clip['bezel_budget_m'] * 1000:.0f} mm）"
    )
    print(
        f"       屏幕：顶边 y = {clip['screen_top_y_m']:.3f} m（叉架底面 {clip['fork_base_bottom_y_m']:.3f}），"
        f"水平离轴 {clip['screen_plan_radius_m']:.3f} m（叉架横扫 {clip['fork_sweep_radius_m']:.3f}）"
        f"⇒ 方位轴转一圈余量 {clip['plan_clearance_m'] * 1000:.0f} mm"
    )
    if verdict == "FAIL":
        print("[warn] 连杆压到显示区：调 ARM_SWEEP_DEG / ARM_LENGTH_M / ARM_PIVOT_M 后重跑")

    aim = report["screen_aim"]
    print(
        f"       屏面法线偏差：{aim['screen_aim_offset_deg']:.1f}°（相对「挂点 → 观测者眼位」），"
        f"法线 {aim['screen_normal']}"
    )

    if not args.no_preview:
        preview_path = args.out_dir / f"{args.stem}_rigged_{version_tag}.glb"
        rigged_scene(base, fork, tube, arm, screen).export(preview_path, file_type="glb")
        print(f"[ok  ] rigged  {preview_path.name}（单文件 + 关节层级，可直接进 assets）")

    if args.render:
        parts = [
            (placed, atlas, name)
            for (placed, name), atlas in zip(
                world_parts(base, fork, tube, arm, screen),
                (base_atlas, fork_atlas, tube_atlas, arm_atlas, screen_atlas),
            )
        ]
        render_preview(parts, args.out_dir / f"{args.stem}_preview_sheet.png")
        render_preview(
            parts,
            args.out_dir / f"{args.stem}_preview_head.png",
            size=900,
            focus=("iso", np.array([0.0, 1.42, 0.06]), 0.86),
        )
        render_preview(
            parts,
            args.out_dir / f"{args.stem}_preview_screen.png",
            size=900,
            focus=("iso", screen_panel_center() + np.array([0.0, 0.06, 0.0]), 0.42),
        )

    if args.check_pitch:
        from split_telescope import pitch_clearance_range  # 与拆件工具共用同一套射线判据

        placed_by_name = {name: mesh for mesh, name in world_parts(base, fork, tube, arm, screen)}
        # 屏幕也算障碍物：连杆改成"朝目镜一侧"以后，屏幕离镜筒尾部更近了，
        # 俯仰抬高时镜筒尾部 / 目镜会朝屏幕那一侧扫过来（2026-12-02 起加入判据）。
        mount_world = silhouette_mesh(
            placed_by_name["base"], placed_by_name["fork"], placed_by_name["screen"]
        )
        pitch_joint = np.array([0.0, JOINT_Y_M, JOINT_Z_M])
        low_angle, high_angle, _ = pitch_clearance_range(mount_world, tube, pitch_joint)
        print(f"       实测俯仰安全区间：{low_angle}° … {high_angle}°（0° = 镜筒水平）")
        report["pitch_safe_deg"] = [low_angle, high_angle]

    if args.check_joints:
        print("量屏幕球关节行程（连杆绕根部球心 / 屏幕绕腕部球心）：")
        sweep = joint_sweep_report(base, fork, tube, arm, screen)
        report["screen_joints_sweep"] = sweep
        print(
            f"       实测：连杆锥形半角上界 {sweep['arm_cone_deg']:.0f}°"
            f"（出厂取 {ARM_CONE_LIMIT_DEG:.0f}°），"
            f"屏幕旋转半角上界 {sweep['wrist_deg']:.0f}°（出厂取 {WRIST_LIMIT_DEG:.0f}°）"
        )

    print(json.dumps(report, ensure_ascii=False))
    return 0



if __name__ == "__main__":
    raise SystemExit(main())
