"""程序化生成座舱两件实体操作件：**推力总距杆**（双握把前后滑轨）与**飞行摇杆**（球关节偏折）。

## 造型依据：对齐现役 Tripo 版，不是另起炉灶

第一稿把握把做成了"一根立柱 + 两个喇叭口圆头"，那是**操纵杆**的剪影，不是油门台。
实测现役 `cockpit/throttle.glb`（Tripo 图生，Thrustmaster SOL-R 6 商品照）的几何后确认：
它是**宽扁底座 + 两条前后方向的长握把**，手是"按在握把上往前推"，不是"扳一根杆"。

| 实测项（Tripo 原始单位，最长轴归一到 1.0） | 读数 | 换到世界米（×0.3274） |
| --- | --- | --- |
| 包围盒 | 1.000 × 0.611 × 0.818 | 0.327 × 0.200 × 0.268 |
| 底板 | 1.000 × 0.057 × 0.818（y 最低） | 0.327 × 0.019 × 0.268 |
| 抬升甲板 | 0.951 × 0.052 × 0.772，顶面在 y ≈ −0.142 | 顶面 **0.054 m** |
| 两条握把 | 各 ~0.05（X）× 0.33（Y）× 0.52（Z），中心 x ≈ ±0.13…0.18 | 前后长 **~0.17 m**、高于甲板仅 ~0.11 m、x 间距 ~0.10 m |
| 配色 | 暗部 #17181a / 中间调 #3b3c40 / 亮部 #9fa1a7；高饱和像素仅 1.1% | **中性枪灰，无彩色点缀** |

结论有三条，直接决定本文件的造型常量：

1. **握把必须低而长**（前后 0.11 m、高出甲板 0.15 m 以内），并且**坐在甲板的槽里**。
   做到 0.2 m 高的细柱 + 圆头就又是操纵杆了 —— 这正是第一稿被否的原因。
2. **底座要宽**（0.327 m 而不是 0.200 m），两条握把靠中间放，两侧留出甲板厚度。
3. **配色只能中性灰**。第一稿的琥珀按钮 / 红色挡块在参照物里一个都没有（高饱和占比 1.1%
   且全是黑），留着就是"另起炉灶"。改为石墨 / 深石墨 / 橡胶 / 钢 / 高光倒角五档灰。

## 为什么仍然要程序化（而不是继续用 Tripo）

现役两件是**单网格、单材质、没有独立的杆节点**（`docs/plans/2026-11-30-pending-model-deployment.md`
已记这笔欠账："要做推拉 / 侧倾得本地切网格或另做骨架，当前不做，先接静态摆件"）。
而这两件的全部需求就是"能动"：生成模型没有"行程"这个概念，转轴与限位只能靠猜；
构造式里它们都是常量（轴就是 `(0, 0.086, 0)`，行程就是常量 `THROTTLE_TRAVEL_M`）。

## 关节契约（运行时按名字找，名字改了等于资产作废）

两件各一份文件，各带**一个**关节节点。层级里没有 skin：机械刚性关节不走蒙皮
（ADR-0014 §2.3；KB `06-api-surface.md` §7.5 实测写骨架关节的 `TransformComponent` 不出画）。
这里用的是 **glTF 普通节点层级**，望远镜 `telescope_rigged_v4.glb` 已验证这条路可在模拟器上转动。

```
flight_throttle_v3.glb
├── ThrottleBase        静止：底板 + 抬升甲板（含两条前后槽）+ 侧面钢条 + 螺钉
└── ThrottleSlide       平移关节（**静止 local = 单位阵**）
    └── ThrottleCarriage  两组"滑块 + 立柱 + 握把 + 喉箍" + **一根跨过两条握把的抓握横梁**（顶点以行程中点为原点）
```

**平移关节的静止位姿取"零平移"**：滑架网格的顶点就建在行程中点上，`ThrottleSlide` 的局部平移是
`(0, 0, 0)`。所以运行时直接写 `setPosition(0, 0, z)` 就是**相对中点的行程偏移**，不需要再补一个
静止偏移量（这是与望远镜关节不同的一点：那边的关节静止平移非零，但它只写旋转，不会覆盖平移）。

**两条握把同一个节点**：真机油门台可以左右分离（差动推力），但那是另一个功能，本轮没有需求。
合成一个节点意味着一行代码就能同时推进两条，需要差动时再拆成两个子节点，不影响现有契约。

```
flight_stick_v3.glb
├── StickBase           静止：底板 + 倒角板 + 万向座圈 + 钢环 + 防尘靴 + 四颗脚钉
└── StickPivot          球关节，原点 = 靴顶球心 `(0, 0.086, 0)`，**静止旋转 = 单位阵**
    └── StickLever        轴杆 + 握把 + 掌托 + 扳机 + 顶帽 + 按钮（顶点以球心为原点）
```

**球关节的静止旋转是单位阵**：轴杆竖直的静止姿态烘在网格里，节点自身不带旋转。
好处同望远镜的两个球关节 —— 运行时写 `Quat.fromAxisAngle(任意轴, θ)` 就是"绕过球心的那个轴转 θ"，
锥形行程的直接判据就是"这个旋转角有多大"。

## 尺寸口径（与现役 Tripo 版缩放后的世界尺寸一致）

两件的包围盒都照 `cockpit/SOURCE.md` 里现役资产的 `spatial.scale` 换算值来定，
所以接线时**不需要改 deploy 参数**（`scale` / `pivot_bottom_offset_m` 继续有效）：

| 件 | 现役 Tripo 缩放后 | 本资产目标 | 一致 |
| --- | --- | --- | --- |
| 推力杆 | 0.327 × 0.200 × 0.268 m | **0.327 × 0.200 × 0.268** | 是 |
| 摇杆 | 0.204 × 0.290 × 0.196 m | **0.204 × 0.290 × 0.196** | 是 |

## 行程与语义（写接线代码时照这个来，别自己再定一套）

| 件 | 自由度 | 几何极限 | 语义映射 |
| --- | --- | --- | --- |
| 推力总距杆 | `ThrottleSlide` 沿本地 `−Z` 平移 | 总行程 **70 mm**（中点 ±35 mm） | 杆位 `0..1` → `z = +0.035 − 0.070 × 杆位`；**`z` 负 = 前推 = 加大** |
| 飞行摇杆 | `StickPivot` 任意轴旋转 | **每轴 ±18°**（绕本地 `X` 前后、绕本地 `Z` 左右；对角合成 25.5°） | 前后偏折 = 俯仰输入；左右偏折 = 偏航/滚转输入 |

推力杆的"前"是本地 `−Z`（Stage 坐标里也是正前方），与舷窗朝向一致。**这一点不要改成 +Z**：
仪表台在玩家前方，前推意味着手离开身体。

## 验收

脚本每次跑：

1. 面数 / 包围盒 / 底高 / 镜像 / 文件体积；
2. **行程自检**（`throttle_travel_report`）：滑架推到两端时与槽两端的净空。
   槽端面就是行程挡块 —— 这个净空小于 3 mm 时，真实件会"撞死"，这里会表现为穿模；
3. **并排净空**（`throttle_grip_clearance_report`）：两条握把内侧面之间、外侧面与甲板边缘之间的余量。
   两把握把粘在一起就没法分别握住；
4. **横梁连通**（`throttle_bridge_report`）：两条握把是不是真的被同一根梁连上了。
   判据是"中线上方有没有几何" —— 没有梁时那里是 0 个顶点，也就是用户看到的"两块"；
5. **偏折自检**（`stick_deflection_report`）：摇杆偏到极限时移动件的最低点（必须仍藏在防尘靴里）、
   水平伸出量；
6. **导出回读**（`verify_export`）：重新加载 GLB，确认关节节点名还在 —— 运行时是按名字找的，
   名字丢了等于整件作废，比面数超标更严重；
7. `--render` 另出四张软光栅预览：两件的四视图 + 两个"动到位"的位姿图。

用法：
    python tools/asset/build_flight_controls.py            # 两件 GLB + 全部自检
    python tools/asset/build_flight_controls.py --render    # 另出四张预览图
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import numpy as np
import trimesh
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT_DIR = REPO_ROOT / "tools/asset/out/flight_controls"

sys.path.insert(0, str(Path(__file__).resolve().parent))

from mesh_kit import (  # noqa: E402
    SMALL_CYLINDER_SEGMENTS,
    TILE_PX,
    AtlasCanvas,
    Builder,
    mirror_report,
    render_preview,
)

# ---------------------------------------------------------------------------
# 图集格：一格一种材质。8 格用满 4×4 图集的一半，剩下留白。
# 配色照现役 Tripo 版实测的三档灰（暗部 #17181a / 中间调 #3b3c40 / 亮部 #9fa1a7）重新排，
# 不再用第一稿的琥珀 + 红色：参照物里高饱和像素只占 1.1%，彩色点缀就是"不像原来那件"。
# ---------------------------------------------------------------------------
TILE_GRAPHITE = 0       # 壳体主色（甲板、底座）：参照物的中间调
TILE_GRAPHITE_DARK = 1  # 凹面 / 握把顶面：比主色暗一档
TILE_RUBBER = 2         # 握把与防尘靴：哑光橡胶
TILE_STEEL = 3          # 机加工面（轨条、喉箍、杆身）：参照物的亮部
TILE_STEEL_DARK = 4     # 滑块、立柱
TILE_BLACK = 5          # 槽底 / 深腔：整件最暗，用来把"缝"读出来
TILE_BRIGHT = 6         # 螺钉、倒角高光
TILE_PAINT = 7          # 冠顶：比重色略亮，让握把的上半面分得开
# 两格功能色（2026-12-03 用户要求）：只有底座上的两枚行程刻度用它们。
# 参照物本身没有彩色件，所以这两格**只出现在刻度上**，不参与任何大面积面片 ——
# 高饱和面积占比仍然是"几个平方厘米"，不会把整件读成玩具。
TILE_MARK_OVERDRIVE = 8  # 红：槽前端 = 越界档（无限加速）
TILE_MARK_DOWNSHIFT = 9  # 黄：槽后端 = 降档档位

# 八位灰度直接对应 sRGB 字节（AtlasCanvas 把 0–1 线性乘 255 写进 8 bit 图集），
# 所以这几个数值就是最终贴图里的像素值，换算式：sRGB = 线性^(1/2.2)。
GRAPHITE = np.array([0.232, 0.236, 0.252])       # #3b3c40
GRAPHITE_DARK = np.array([0.118, 0.122, 0.132])  # #1e1f22
RUBBER = np.array([0.140, 0.144, 0.152])         # #242527
STEEL = np.array([0.622, 0.632, 0.658])          # #9fa1a8
STEEL_DARK = np.array([0.322, 0.330, 0.344])     # #525456
BLACK = np.array([0.058, 0.060, 0.064])          # #0f0f10
BRIGHT = np.array([0.780, 0.790, 0.810])         # #c7c9cf
PAINT = np.array([0.300, 0.305, 0.320])          # #4d4e52
OVERDRIVE_MARK = np.array([0.620, 0.055, 0.045])  # 线性 sRGB ≈ #cf4237（红）
DOWNSHIFT_MARK = np.array([0.780, 0.520, 0.045])  # 线性 sRGB ≈ #e5bc3a（黄）

# ---------------------------------------------------------------------------
# 推力总距杆（米；X 左右、Y 上、−Z 前推方向）
#
# 包围盒刻意取 0.327 × 0.200 × 0.268（不是第一稿的 0.200 × 0.240）：
# 这是 `cockpit/SOURCE.md` 里现役 Tripo 版 `spatial.scale=0.3274` 换算出来的世界尺寸，
# 对齐之后接线不需要改 deploy 参数，也不会出现"换了个模型工位就要重摆"。
# ---------------------------------------------------------------------------
THROTTLE_PLATE_X_M = 0.327
THROTTLE_PLATE_Z_M = 0.268
THROTTLE_PLATE_H_M = 0.020

# 抬升甲板：比底板每边内缩 11 mm，形成一圈"机身缝"。
THROTTLE_DECK_INSET_M = 0.011
THROTTLE_DECK_X_M = THROTTLE_PLATE_X_M - THROTTLE_DECK_INSET_M * 2.0
THROTTLE_DECK_Z_M = THROTTLE_PLATE_Z_M - THROTTLE_DECK_INSET_M * 2.0
THROTTLE_DECK_TOP_Y_M = 0.046

# 两条前后槽：握把的滑块在里面滑。**槽的长度就是行程刻度** —— 推到哪一端，
# 另一端露出的空槽长直接被读成"杆位还剩多少"，比在 0.327 m 的件上刻贴图可靠
# （一道刻线铺 1024² 图集只有 1–2 px，见 deployment 文档"不要在推杆底座上补速度刻线"）。
THROTTLE_SLOT_CENTER_X_M = 0.062   # 两条槽的中心离中线 62 mm（对应参照物握把间距 ~0.10 m）
THROTTLE_SLOT_WIDTH_M = 0.056      # 槽宽 56 mm：比握把宽 6 mm，两侧各留 3 mm 缝
THROTTLE_SLOT_HALF_Z_M = 0.117     # 槽半长：0.234 m 长的槽，两端各留 6 mm 甲板作挡块
THROTTLE_SLOT_FLOOR_Y_M = 0.026    # 槽底：比甲板顶低 20 mm

# 滑块（移动件的下半）：宽度略小于槽宽，避免与槽壁 z-fighting。
THROTTLE_SHOE_WIDTH_M = 0.050
THROTTLE_SHOE_Z_M = 0.078
THROTTLE_SHOE_TOP_Y_M = 0.044

# 握把：**低而长**是关键。前后 150 mm、宽 50 mm、高出甲板 154 mm。
# 参照物的握把前后 ~0.17 m / 高 ~0.15 m（含冠顶），长高比 1.16；这里 0.150/0.154 = 0.97，
# 同一档比例。第一稿做的是"立柱 + 圆头"，长高比只有 0.2 左右 —— 那读出来是操纵杆，不是油门台。
THROTTLE_GRIP_WIDTH_M = 0.050
THROTTLE_GRIP_Z_M = 0.150
THROTTLE_RISER_WIDTH_M = 0.038
THROTTLE_RISER_Z_M = 0.062
THROTTLE_GRIP_BOTTOM_Y_M = 0.058
THROTTLE_GRIP_BODY_TOP_Y_M = 0.170
THROTTLE_COLLAR_TOP_Y_M = 0.176

# 横梁：把两条握把连成**一件**的水平抓握梁（用户 2026-12-02 指出"被分成 2 块，要连成一个整体"）。
# 真实双发油门的两个手柄本来就是同一根横梁的两端 —— 手抓住任意一处，整台滑架一起走。
# 截面刻意不是方料，而是抓握形：
#   · 顶面沿 Z **前低后高**（190 → 200 mm），延续参照物"后重前轻"的读法；
#   · 顶面沿 X 有四道 **6 mm 指谷**（谷距 24 mm ≈ 一根手指宽），谷间是指脊，虎口卡在中线那道脊上；
#     同一站的**前壁**再内缩 5 mm，手指绕过顶面后贴着前壁下来，正面看才是四道沟而不是一块板；
#   · 上下四条棱各倒 **8 mm** 角 ⇒ 剪影是圆角梁，不是一块板。
# 底面压进握把体顶（0.170）与钢喉箍（0.176）之间 ⇒ 梁与握把**互相插进去**，不会出现一条对着看的缝。
THROTTLE_BRIDGE_Z_M = 0.100            # 前后深 100 mm：比握把体（150）浅一档，读成"跨在上面的梁"
THROTTLE_BRIDGE_HALF_X_M = 0.086       # 左右各 86 mm：两端埋进握把（握把外沿 87 mm），差 1 mm 不共面
THROTTLE_BRIDGE_BOTTOM_Y_M = 0.164
THROTTLE_BRIDGE_TOP_FRONT_Y_M = 0.190
THROTTLE_BRIDGE_TOP_BACK_Y_M = 0.200   # = 整件总高（deploy 表 0.20 m），包围盒一分不变
THROTTLE_BRIDGE_CHAMFER_M = 0.008
THROTTLE_BRIDGE_VALLEY_M = 0.006       # 指谷深 6 mm：< 4 mm 在 1024² 图集上读成噪点，> 10 mm 会削穿梁
THROTTLE_BRIDGE_FINGER_RECESS_M = 0.005  # 同站的**前壁**再内缩 5 mm：手指绕过顶面后是贴着前壁下来的，
                                         # 只压顶面不缩前壁，正面看仍是一整块平板
THROTTLE_BRIDGE_VALLEY_X_M = (-0.036, -0.012, 0.012, 0.036)   # 四道谷心；左右对称 ⇒ 镜像误差仍为 0
# 放样站位：谷心、谷间的脊、握把轴线、端头。必须**左右对称**，否则镜像自检会报不对称。
THROTTLE_BRIDGE_STATION_X_M = (
    -0.086, -0.062, -0.048, -0.036, -0.024, -0.012, 0.0,
    0.012, 0.024, 0.036, 0.048, 0.062, 0.086,
)

# 总行程 140 mm（2026-12-09 用户定：旧 70 mm 读成"推到底还没走满底座"）。
# **底座不改**：滑块（槽内件，沿 Z 78 mm）在 ±70 mm 处外沿到 ±109 mm，距槽端 117 mm
# 还剩 8 mm，所以不会撞死；握把（150 mm）会探出底板 11 mm，但握把底面比甲板顶高 12 mm，
# 从槽端挡块**上方**越过去，不会插进实体。
# 因此本文件的行程自检改为量**滑块**（y ≤ THROTTLE_SHOE_TOP_Y_M）的净空，
# 握把探出量单列成读数（`grip_overhang_m`），不再当失败判据。
THROTTLE_TRAVEL_M = 0.140
THROTTLE_HALF_TRAVEL_M = THROTTLE_TRAVEL_M * 0.5

# ---------------------------------------------------------------------------
# 底座上的两枚行程刻度（2026-12-03 用户要求）
#
# 用户原话：「在速度推杆模型的底座槽位的前后各增加一个刻度，前面是红色刻度表示无限加速档位，
# 后面是黄色档位作为降档档位」。
#
# 位置只能落在**槽端挡块的顶面**上：甲板端头条带在 Z 方向只有 6 mm 宽（0.117 → 0.123 m），
# 槽外的甲板再没有别的平台面。所以刻度做成一条**横跨两条槽**的窄条，压在挡块顶面上 ——
# 读法正好是"滑架能走到的最远端"：滑架推到极限时，握把前缘离它还剩 7.5 mm（见
# `throttle_mark_report`），这条余量就是"已经到底了但还没撞上"的视觉依据。
#
# 不把刻度画在槽底：槽底会被滑块完全盖住（滑块 78 mm 深，行程 70 mm），推到底时正好看不见。
# 也不做成一整圈彩色倒角：那会把整件读成"带装饰的玩具"，与中性枪灰的造型结论冲突。
# ---------------------------------------------------------------------------
THROTTLE_MARK_X_M = 0.178          # 横向跨两条槽（槽外沿 ±90 mm），两端落在中间条带与外侧条带上
THROTTLE_MARK_DEPTH_M = 0.005      # 沿 Z 的宽度：挡块顶面 6 mm 里的 5 mm，留 1 mm 防空刀
THROTTLE_MARK_H_M = 0.003          # 厚 3 mm，其中 1 mm 埋进甲板（见 _add_throttle_travel_marks）
THROTTLE_MARK_SINK_M = 0.001       # 埋深：底 / 顶面都不与甲板顶面共面，避免 z-fighting
THROTTLE_MARK_CENTER_Z_M = THROTTLE_SLOT_HALF_Z_M + THROTTLE_MARK_DEPTH_M * 0.5
# 前 / 后两端：−Z 是前推方向（越界档），+Z 是拉回方向（降档档位）。
THROTTLE_OVERDRIVE_MARK_Z_M = -THROTTLE_MARK_CENTER_Z_M
THROTTLE_DOWNSHIFT_MARK_Z_M = THROTTLE_MARK_CENTER_Z_M

# 两件共用的螺钉尺寸：6 mm 的六角头在 0.3 m 的件上是"看得见但不抢戏"的量级。
SCREW_RADIUS_M = 0.0032

# ---------------------------------------------------------------------------
# 飞行摇杆（米）
#
# 底板 0.204 × 0.196 同样对齐现役 Tripo 版缩放后的世界尺寸（原 0.150 偏小一档）。
# 参照物的底座是"一张很薄的板 + 两个凸起的万向节壳体"，所以这里把座圈做大到 Ø124、
# 并在四角补脚钉，让底座在 0.29 m 高的杆下不至于读成一张纸。
# ---------------------------------------------------------------------------
STICK_PLATE_X_M = 0.204
STICK_PLATE_Z_M = 0.196
STICK_PLATE_H_M = 0.016
STICK_TOP_PLATE_INSET_M = 0.008    # 上层板内缩，做出一道 2 mm 的台阶倒角
STICK_TOP_PLATE_H_M = 0.008

STICK_HOUSING_RADIUS_M = 0.0620
STICK_HOUSING_BOTTOM_Y_M = 0.024
STICK_HOUSING_TOP_Y_M = 0.050
STICK_RING_RADIUS_M = 0.0630       # 钢环比壳体大 1 mm：读数上是一条加工倒角，不是红圈
STICK_RING_TOP_Y_M = 0.056

STICK_BOOT_BOTTOM_RADIUS_M = 0.0460
STICK_BOOT_TOP_RADIUS_M = 0.0280
STICK_BOOT_BOTTOM_Y_M = 0.056
STICK_BOOT_TOP_Y_M = 0.086         # = 球关节原点高度
STICK_PIVOT_Y_M = STICK_BOOT_TOP_Y_M

STICK_SHAFT_RADIUS_M = 0.0115      # 直径 23 mm：军规摇杆轴杆的量级（再细在 0.29 m 的件上读成天线）
STICK_SHAFT_TOP_Y_M = 0.198
STICK_GRIP_X_M = 0.0440
STICK_GRIP_Z_M = 0.0600
STICK_GRIP_TOP_Y_M = 0.2740
STICK_CAP_X_M = 0.0360
STICK_CAP_Z_M = 0.0520
STICK_CAP_TOP_Y_M = 0.2840
STICK_BUTTON_TOP_Y_M = 0.2900      # = 整件总高（与 deploy 表"目标高度 0.29 m"一致）
STICK_BUTTON_RADIUS_M = 0.0055
STICK_TRIGGER_Y_M = 0.2380
STICK_TRIGGER_HEIGHT_M = 0.0260

# 每轴 ±18°：真实军规摇杆约 15–20°。取 18° 时握把顶的水平位移 0.204·sin18° ≈ 63 mm，
# 是手能自然完成且看得清"偏了"的量。再大会让球关节的靴子显得被拉断。
# **两个轴各自独立**（不是共用一个锥）：绕本地 X ±18° 管前后、绕本地 Z ±18° 管左右，
# 斜着推到对角时合成角 √2×18° ≈ 25.5°，这才是极限位置（`stick_deflection_report` 也量这一角）。
STICK_MAX_DEG = 18.0

# 关节节点名：运行时按名字找（`findEntity`），改名等于资产作废。
JOINT_THROTTLE_SLIDE = "ThrottleSlide"
JOINT_STICK_PIVOT = "StickPivot"
NODE_THROTTLE_BASE = "ThrottleBase"
NODE_THROTTLE_CARRIAGE = "ThrottleCarriage"
NODE_STICK_BASE = "StickBase"
NODE_STICK_LEVER = "StickLever"


# ---------------------------------------------------------------------------
# 贴图
# ---------------------------------------------------------------------------
def paint_atlas() -> Image.Image:
    """画 1024² 图集（4×4 格，用 8 格）。无自发光：这两件没有屏，多一张贴图只是多占显存。

    格子底色**必须全部写满**：图集没写到的区域是纯黑，万一有面 UV 落错格就会显示成黑洞，
    比"看起来像没上贴图"更难查。这里把 16 格全部铺一遍，只有用到的 8 格配色不同。
    """
    canvas = AtlasCanvas(20261202)

    canvas.write(TILE_GRAPHITE, canvas.flat(GRAPHITE, noise=0.009))
    canvas.write(TILE_GRAPHITE_DARK, canvas.flat(GRAPHITE_DARK, noise=0.011))
    canvas.write(TILE_RUBBER, canvas.flat(RUBBER, noise=0.020))
    canvas.write(TILE_STEEL_DARK, canvas.flat(STEEL_DARK, noise=0.010))
    canvas.write(TILE_BLACK, canvas.flat(BLACK, noise=0.008))
    canvas.write(TILE_BRIGHT, canvas.flat(BRIGHT, noise=0.006))
    canvas.write(TILE_PAINT, canvas.flat(PAINT, noise=0.009))
    canvas.write(TILE_MARK_OVERDRIVE, canvas.flat(OVERDRIVE_MARK, noise=0.006))
    canvas.write(TILE_MARK_DOWNSHIFT, canvas.flat(DOWNSHIFT_MARK, noise=0.006))

    # 车纹：一道沿 V 方向的明暗条带。轨道与轴杆都是长条回转面，没有车纹在大光下就是一整根灰棍。
    streaks = np.linspace(-0.028, 0.028, TILE_PX)[:, None, None] * np.ones((1, TILE_PX, 1))
    canvas.write(TILE_STEEL, np.clip(canvas.flat(STEEL, noise=0.006) + streaks, 0.0, 1.0))

    # 未使用的 6 格填成深灰（不是黑）：漏 UV 时看到的是"一整块深灰面"，一眼能认出是错格。
    for tile in range(10, 16):
        canvas.write(tile, canvas.flat(GRAPHITE_DARK * 0.6, noise=0.004))

    albedo, _emissive = canvas.images()
    # 标成 JPEG：trimesh 的 glTF 导出器只认 `image.format`，不是 "JPEG" 就一律按 PNG 写。
    # 这里的贴图带每像素噪声（不让平面在头显里看起来像没上贴图），PNG 压不动。
    albedo.format = "JPEG"
    return albedo


def make_material(name: str, albedo) -> trimesh.visual.material.PBRMaterial:
    """单材质。金属度取"中等偏保守"，高于望远镜的 0.08 是因为这两件要看起来是金属机械件。

    参照物 Tripo 版的 MR 图实测金属度均值 0.38–0.43、粗糙度 0.22–0.62。这里取 0.24 / 0.44：
    上限不敢再抬 —— 金属度越高漫反射越少，而运行时是否有环境贴图（IBL）仍未验证
    （`cockpit/SOURCE.md` 第三节记着这个疑问）。没有 IBL 时金属面会接近全黑，
    宁可让"金属感"主要靠低粗糙度的高光，也不要赌 IBL。

    同一件里的两个网格**共用这一个材质对象**：glTF 里合并成一个 material + 一张贴图，
    文件体积减半；两个网格仍然各自是一个节点（节点层级靠 Scene 图，不靠材质）。
    """
    return trimesh.visual.material.PBRMaterial(
        name=name,
        baseColorFactor=[1.0, 1.0, 1.0, 1.0],
        baseColorTexture=albedo,
        metallicFactor=0.24,
        roughnessFactor=0.44,
    )


def attach(mesh: trimesh.Trimesh, uv: np.ndarray, material) -> trimesh.Trimesh:
    """把 UV 与共享材质挂到网格上（`Builder` 只产顶点 / UV / 面，材质在此统一挂）。"""
    mesh.visual = trimesh.visual.TextureVisuals(uv=np.asarray(uv, dtype=float), material=material)
    return mesh


def mark_jpeg_textures(scene: trimesh.Scene) -> None:
    """导出前把贴图重新标成 JPEG。

    坑：拼场景时 `Scene.add_geometry` / `mesh.copy()` 会对贴图做深拷贝，而 PIL 的 `Image.copy()`
    **不保留 `format`**；trimesh 的 glTF 导出器只看 `image.format`，不是 "JPEG" 就一律按 PNG 写。
    实测同一张 1024² 图：PNG 563 KB / JPEG 120 KB。所以在导出前统一再标一次，
    不要指望在 `paint_atlas` 里标过就一直带着（这条是踩过才写的，别删）。
    """
    for geometry in scene.geometry.values():
        material = getattr(geometry.visual, "material", None)
        texture = getattr(material, "baseColorTexture", None)
        if texture is not None:
            texture.format = "JPEG"


def add_sloped_top_box(
    builder: Builder,
    center_x: float,
    half_x: float,
    z_front: float,
    z_back: float,
    y_bottom: float,
    y_top_front: float,
    y_top_back: float,
    top_tile: int,
    side_tile: int,
) -> None:
    """顶面沿 Z 有坡度的方柱（前低后高）。

    **当前未被调用**（v3 把两条握把各自的窄冠顶换成了一根横梁，见 `add_throttle_bridge`）。
    保留它是因为下一个要用"单件斜面顶"的场景（例如差动推力的独立手柄）大概率还是它，
    而不是再写一遍 8 角点 + 绕序校正。要删的话先确认 `grep` 不到调用点。
    """
    x0, x1 = center_x - half_x, center_x + half_x
    bottom = [
        (x0, y_bottom, z_front),
        (x1, y_bottom, z_front),
        (x1, y_bottom, z_back),
        (x0, y_bottom, z_back),
    ]
    top = [
        (x0, y_top_front, z_front),
        (x1, y_top_front, z_front),
        (x1, y_top_back, z_back),
        (x0, y_top_back, z_back),
    ]
    builder.add_quad([bottom[0], bottom[3], top[3], top[0]], side_tile, (-1.0, 0.0, 0.0))
    builder.add_quad([bottom[1], bottom[2], top[2], top[1]], side_tile, (1.0, 0.0, 0.0))
    builder.add_quad([bottom[0], bottom[1], top[1], top[0]], side_tile, (0.0, 0.0, -1.0))
    builder.add_quad([bottom[2], bottom[3], top[3], top[2]], side_tile, (0.0, 0.0, 1.0))
    builder.add_quad([top[0], top[1], top[2], top[3]], top_tile, (0.0, 1.0, 0.0))
    builder.add_quad(bottom, top_tile, (0.0, -1.0, 0.0))


def add_screw(builder: Builder, center_x: float, top_y: float, center_z: float) -> None:
    """一颗六角头螺钉：极矮的圆柱。数量少但能把"工业件"和"一块塑料"分开。"""
    builder.add_cylinder(
        (center_x, top_y + 0.0012, center_z),
        (0.0, 1.0, 0.0),
        SCREW_RADIUS_M,
        0.0024,
        TILE_STEEL_DARK,
        tile_cap=TILE_BRIGHT,
        segments=SMALL_CYLINDER_SEGMENTS,
    )


# ---------------------------------------------------------------------------
# 推力总距杆：静止段
# ---------------------------------------------------------------------------
def build_throttle_base() -> tuple[trimesh.Trimesh, np.ndarray]:
    """静止段：底板 + 抬升甲板（避开两条槽）+ 侧面钢条 + 螺钉。原点 = **底板底面中心**（y = 0）。

    甲板用"矩形拼条"的办法做出两条通槽，而不是布尔差集：Builder 没有 CSG，
    而槽的边界正好都是轴对齐的，拆成 3 条通长条 + 4 块端头就够了（见 `_add_throttle_deck`）。
    """
    builder = Builder()

    builder.add_box(
        (0.0, THROTTLE_PLATE_H_M * 0.5, 0.0),
        (THROTTLE_PLATE_X_M, THROTTLE_PLATE_H_M, THROTTLE_PLATE_Z_M),
        TILE_GRAPHITE,
        # 底板顶面会被甲板盖住，露在外面的只有一圈 11 mm 的边：单独给深色，才读得出"两层"。
        face_tiles={"+y": TILE_GRAPHITE_DARK},
    )

    _add_throttle_deck(builder)

    # 两侧钢条：贴着甲板外缘的一根通长条。参照物在甲板侧边有一圈更亮的机加工边，
    # 没有它的话 0.327 m 宽的甲板平面会是一整块没有尺度感的灰面。
    rail_height = 0.008
    rail_center_y = THROTTLE_DECK_TOP_Y_M + rail_height * 0.5
    for sign in (-1.0, 1.0):
        builder.add_box(
            (sign * (THROTTLE_DECK_X_M * 0.5 - 0.005), rail_center_y, 0.0),
            (0.010, rail_height, THROTTLE_DECK_Z_M - 0.020),
            TILE_STEEL,
        )

    # 四颗螺钉留在甲板四角（槽的外侧），对角对称，镜像自检仍然是 0。
    screw_x = THROTTLE_DECK_X_M * 0.5 - 0.026
    screw_z = THROTTLE_DECK_Z_M * 0.5 - 0.022
    for sign_x in (-1.0, 1.0):
        for sign_z in (-1.0, 1.0):
            add_screw(builder, sign_x * screw_x, THROTTLE_DECK_TOP_Y_M, sign_z * screw_z)

    _add_throttle_travel_marks(builder)

    return builder.build(), builder.build_uv()


def _add_throttle_travel_marks(builder: Builder) -> None:
    """槽前 / 槽后的两枚行程刻度：红 = 越界档（前），黄 = 降档档位（后）。

    都压在槽端挡块的顶面上（`THROTTLE_DECK_TOP_Y_M` 往上 2 mm），横跨两条槽。
    属**静止件**：它随底座固定，滑架从它上方滑过去 —— 所以必须够薄（2 mm），
    否则握把底部（0.058 m）会先撞上它。
    """
    top_y = THROTTLE_DECK_TOP_Y_M + THROTTLE_MARK_H_M * 0.5 - THROTTLE_MARK_SINK_M
    for center_z, tile in (
        (THROTTLE_OVERDRIVE_MARK_Z_M, TILE_MARK_OVERDRIVE),
        (THROTTLE_DOWNSHIFT_MARK_Z_M, TILE_MARK_DOWNSHIFT),
    ):
        builder.add_box(
            (0.0, top_y, center_z),
            (THROTTLE_MARK_X_M, THROTTLE_MARK_H_M, THROTTLE_MARK_DEPTH_M),
            tile,
            face_tiles={"+y": tile},
        )


def _add_throttle_deck(builder: Builder) -> None:
    """抬升甲板：用若干轴对齐矩形拼出"两条槽"的平面。

    区域划分（Z 方向以槽端为界）：

        ┌───────────┬───────────┬───────────┐   z = +deck_half
        │  端头条带 │  端头条带 │  端头条带 │   （槽端挡块）
        ├───────────┼───────────┼───────────┤   z = +slot_half
        │  左侧条带 │  中间条带 │  右侧条带 │
        ├───────────┼───────────┼───────────┤   z = −slot_half
        │  端头条带 │  端头条带 │  端头条带 │
        └───────────┴───────────┴───────────┘
    """
    deck_half_x = THROTTLE_DECK_X_M * 0.5
    deck_half_z = THROTTLE_DECK_Z_M * 0.5
    slot_inner_x = THROTTLE_SLOT_CENTER_X_M - THROTTLE_SLOT_WIDTH_M * 0.5
    slot_outer_x = THROTTLE_SLOT_CENTER_X_M + THROTTLE_SLOT_WIDTH_M * 0.5
    slot_half_z = THROTTLE_SLOT_HALF_Z_M
    deck_height = THROTTLE_DECK_TOP_Y_M - THROTTLE_PLATE_H_M
    deck_center_y = THROTTLE_PLATE_H_M + deck_height * 0.5

    def strip(x0: float, x1: float, z0: float, z1: float, tile: int) -> None:
        builder.add_box(
            ((x0 + x1) * 0.5, deck_center_y, (z0 + z1) * 0.5),
            (x1 - x0, deck_height, z1 - z0),
            tile,
            face_tiles={"+y": TILE_GRAPHITE, "-y": TILE_GRAPHITE_DARK},
        )

    # 三条通长条带（左右外条 + 中间条）
    strip(-deck_half_x, -slot_outer_x, -deck_half_z, deck_half_z, TILE_GRAPHITE)
    strip(-slot_inner_x, slot_inner_x, -deck_half_z, deck_half_z, TILE_GRAPHITE)
    strip(slot_outer_x, deck_half_x, -deck_half_z, deck_half_z, TILE_GRAPHITE)

    # 槽两端的挡块（每侧两块，共四块）——它们就是行程的物理极限
    for sign_x in (-1.0, 1.0):
        x0 = sign_x * slot_inner_x
        x1 = sign_x * slot_outer_x
        low, high = min(x0, x1), max(x0, x1)
        strip(low, high, -deck_half_z, -slot_half_z, TILE_GRAPHITE)
        strip(low, high, slot_half_z, deck_half_z, TILE_GRAPHITE)

    # 槽底：比甲板顶低 20 mm，压成深灰。没有它槽里就是底板顶面，读不出"这是个槽"。
    for sign_x in (-1.0, 1.0):
        center_x = sign_x * THROTTLE_SLOT_CENTER_X_M
        builder.add_box(
            (center_x, THROTTLE_SLOT_FLOOR_Y_M * 0.5, 0.0),
            (THROTTLE_SLOT_WIDTH_M, THROTTLE_SLOT_FLOOR_Y_M, slot_half_z * 2.0),
            TILE_BLACK,
            face_tiles={"+y": TILE_BLACK},
        )


# ---------------------------------------------------------------------------
# 推力总距杆：移动段
# ---------------------------------------------------------------------------
def build_throttle_carriage() -> tuple[trimesh.Trimesh, np.ndarray]:
    """移动段：两组"滑块 + 立柱 + 握把 + 喉箍"+ 一根把它们连成一体的抓握横梁。
    原点 = **行程中点的水平面**（z = 0）。

    顶点直接建在行程中点上，所以关节节点的静止局部平移是零 —— 运行时写 `z` 就是偏移量。
    """
    builder = Builder()
    for sign in (-1.0, 1.0):
        _add_throttle_grip_unit(builder, sign * THROTTLE_SLOT_CENTER_X_M)
    add_throttle_bridge(builder)
    return builder.build(), builder.build_uv()


def _add_throttle_grip_unit(builder: Builder, x_m: float) -> None:
    """一根握把单元。`x_m` 是它的轴线位置（米），左右对称。

    层次从下往上：滑块（在槽里）→ 立柱 → 握把体（橡胶 + 五道横肋）→ 钢喉箍。
    握把体做得比立柱宽一圈，手的虎口卡在那一圈台阶上；握把到喉箍为止，上面由**横梁**收口
    （`add_throttle_bridge` 一根梁跨过两条握把，所以这两根握把不再各自带一个冠顶）。
    """
    # 滑块：坐在槽底，顶面与甲板顶齐平（不齐平的话前后滑动时会"跳"一下）。
    shoe_bottom_y = THROTTLE_SLOT_FLOOR_Y_M
    shoe_height = THROTTLE_SHOE_TOP_Y_M - shoe_bottom_y
    builder.add_box(
        (x_m, shoe_bottom_y + shoe_height * 0.5, 0.0),
        (THROTTLE_SHOE_WIDTH_M, shoe_height, THROTTLE_SHOE_Z_M),
        TILE_STEEL_DARK,
        face_tiles={"+y": TILE_GRAPHITE_DARK},
    )

    # 立柱：从方块收成竖向插接，视觉上把"滑块"和"握把"连成一体。
    riser_bottom_y = THROTTLE_SHOE_TOP_Y_M
    riser_height = THROTTLE_GRIP_BOTTOM_Y_M - riser_bottom_y
    builder.add_box(
        (x_m, riser_bottom_y + riser_height * 0.5, 0.0),
        (THROTTLE_RISER_WIDTH_M, riser_height, THROTTLE_RISER_Z_M),
        TILE_STEEL_DARK,
    )

    # 握把体：橡胶面。侧面（±X）是手真正接触的地方，所以给两面都上橡胶。
    grip_height = THROTTLE_GRIP_BODY_TOP_Y_M - THROTTLE_GRIP_BOTTOM_Y_M
    builder.add_box(
        (x_m, THROTTLE_GRIP_BOTTOM_Y_M + grip_height * 0.5, 0.0),
        (THROTTLE_GRIP_WIDTH_M, grip_height, THROTTLE_GRIP_Z_M),
        TILE_RUBBER,
        face_tiles={"+y": TILE_GRAPHITE_DARK, "-y": TILE_GRAPHITE_DARK},
    )

    # 五道横肋：沿 Z 方向一道薄凸台，只凸 1.5 mm。推杆时手指感觉到的就是这几道，
    # 在剪影上也是"这是个握把"的唯一线索（纯方块会读成一块塑料砖）。
    for offset_y in (-0.036, -0.018, 0.0, 0.018, 0.036):
        rib_y = THROTTLE_GRIP_BOTTOM_Y_M + grip_height * 0.5 + offset_y
        builder.add_box(
            (x_m, rib_y, 0.0),
            (THROTTLE_GRIP_WIDTH_M + 0.003, 0.009, THROTTLE_GRIP_Z_M * 0.88),
            TILE_STEEL_DARK,
        )

    # 钢喉箍：握把体顶部一圈略粗的环，把"橡胶"和"横梁"分开。
    collar_height = THROTTLE_COLLAR_TOP_Y_M - THROTTLE_GRIP_BODY_TOP_Y_M
    builder.add_box(
        (x_m, THROTTLE_GRIP_BODY_TOP_Y_M + collar_height * 0.5, 0.0),
        (THROTTLE_GRIP_WIDTH_M + 0.005, collar_height, THROTTLE_GRIP_Z_M + 0.004),
        TILE_STEEL,
    )

    # 冠顶到**横梁**为止：上一版每根握把各有一个"前低后高的窄冠顶"，正面看就是两块板，
    # 用户 2026-12-02 判为"被分成了 2 块"。现在改由 `add_throttle_bridge` 一根梁跨过两条握把，
    # 梁的底面压进下面这个喉箍上沿 12 mm，两件互相插进去，看不出接缝。


def add_throttle_bridge(builder: Builder) -> None:
    """连接两条握把的水平抓握横梁（顶点建在行程中点，随 `ThrottleCarriage` 一起滑）。

    为什么必须有它：两条握把各自带一个滑块，没有横梁时剪影就是"两台独立设备"；
    用户 2026-12-02 的原话是"这两块需要连接成一个整体"。它同时也是**唯一可断言的连接判据** ——
    中线上方有没有几何（`throttle_bridge_report`）。

    做法是沿 X **放样**一个 8 点截面：
        底面前 / 底面后 → 后下倒角 → 后壁 → 后上倒角 → 顶面（前低后高）→ 前上倒角 → 前壁 → 前下倒角
    站位取 `THROTTLE_BRIDGE_STATION_X_M`（谷心 + 谷间的脊 + 握把轴线 + 端头）。
    指谷靠"谷心站位的顶面整体下压 6 mm"做出来，不是贴图画的 —— 侧光下一道折线就能读出手指的位置。
    """
    z_front = -THROTTLE_BRIDGE_Z_M * 0.5
    z_back = THROTTLE_BRIDGE_Z_M * 0.5
    chamfer = THROTTLE_BRIDGE_CHAMFER_M
    y_bottom = THROTTLE_BRIDGE_BOTTOM_Y_M

    def ring(x_m: float) -> list[tuple[float, float, float]]:
        """一个站位的 8 点截面（绕过顶面棱的两处倒角）。"""
        # 谷心站位整体下压、前壁同时内缩；判定用 1e-6 容差，站位是常量生成的，不会有累计误差。
        is_valley = any(abs(x_m - valley_x) < 1e-6 for valley_x in THROTTLE_BRIDGE_VALLEY_X_M)
        drop = THROTTLE_BRIDGE_VALLEY_M if is_valley else 0.0
        front_inset = THROTTLE_BRIDGE_FINGER_RECESS_M if is_valley else 0.0
        top_back = THROTTLE_BRIDGE_TOP_BACK_Y_M - drop
        top_front = THROTTLE_BRIDGE_TOP_FRONT_Y_M - drop
        z_lip = z_front + front_inset    # 谷心处前壁往回收 5 mm，形成手指绕过去的沟
        return [
            (x_m, y_bottom, z_lip + chamfer),
            (x_m, y_bottom, z_back - chamfer),
            (x_m, y_bottom + chamfer, z_back),
            (x_m, top_back - chamfer, z_back),
            (x_m, top_back, z_back - chamfer),
            (x_m, top_front, z_lip + chamfer),
            (x_m, top_front - chamfer, z_lip),
            (x_m, y_bottom + chamfer, z_lip),
        ]

    stations = [ring(x_m) for x_m in THROTTLE_BRIDGE_STATION_X_M]

    # 每条环带按"哪两个截面点连成一条边"来定义：起止下标、期望法线、贴图格。
    bands = (
        (0, 1, (0.0, -1.0, 0.0), TILE_GRAPHITE_DARK),          # 底面
        (1, 2, (0.0, -0.7, 0.7), TILE_GRAPHITE_DARK),          # 后下倒角
        (2, 3, (0.0, 0.0, 1.0), TILE_RUBBER),                  # 后壁（手背贴住的一面）
        (3, 4, (0.0, 0.7, 0.7), TILE_GRAPHITE_DARK),           # 后上倒角
        (4, 5, (0.0, 1.0, 0.0), TILE_RUBBER),                  # 顶面（指谷所在的抓握面）
        (5, 6, (0.0, 0.7, -0.7), TILE_GRAPHITE_DARK),          # 前上倒角
        (6, 7, (0.0, 0.0, -1.0), TILE_RUBBER),                 # 前壁（手指绕过的一面）
        (7, 0, (0.0, -0.7, -0.7), TILE_GRAPHITE_DARK),         # 前下倒角
    )
    for index in range(len(stations) - 1):
        current = stations[index]
        following = stations[index + 1]
        for start, end, normal, tile in bands:
            builder.add_quad(
                [current[start], following[start], following[end], current[end]],
                tile,
                normal,
            )

    # 两端封口：埋在握把里（握把外沿 87 mm，梁端 86 mm），从外面看是钢制端板。
    first, last = stations[0], stations[-1]
    for index in range(1, 7):
        builder.add_triangle([first[0], first[index], first[index + 1]], TILE_STEEL_DARK, (-1.0, 0.0, 0.0))
        builder.add_triangle([last[0], last[index], last[index + 1]], TILE_STEEL_DARK, (1.0, 0.0, 0.0))


def throttle_scene(base: trimesh.Trimesh, carriage: trimesh.Trimesh) -> trimesh.Scene:
    """拼成带关节层级的场景。

    `ThrottleSlide` 的静止局部变换是**单位阵**（顶点已建在行程零点），所以导出的 GLB 里
    它的平移就是 `(0, 0, 0)`；运行时写 `(0, 0, z)` 得到的是相对中点的偏移。
    """
    scene = trimesh.Scene()
    scene.add_geometry(base.copy(), geom_name="base", node_name=NODE_THROTTLE_BASE)

    root = scene.graph.base_frame
    scene.graph.update(frame_to=JOINT_THROTTLE_SLIDE, frame_from=root, matrix=np.eye(4))
    scene.add_geometry(
        carriage.copy(),
        geom_name="carriage",
        node_name=NODE_THROTTLE_CARRIAGE,
        parent_node_name=JOINT_THROTTLE_SLIDE,
    )
    return scene


# ---------------------------------------------------------------------------
# 飞行摇杆
# ---------------------------------------------------------------------------
def build_stick_base() -> tuple[trimesh.Trimesh, np.ndarray]:
    """静止段：底板 + 倒角上板 + 万向座圈 + 钢环 + 防尘靴 + 四颗脚钉。原点 = 底板底面中心。

    参照物的底座是"一张薄板 + 两个凸起的万向节壳体"。这里用"底板 + 内缩上板"做出同样的
    两层台阶，再把座圈做大到 Ø124 撑起 0.29 m 高的杆 —— 底座太小会让整件读成"杆插在纸片上"。

    防尘靴是个圆台（不是圆柱）：真摇杆的橡胶靴在底座处最粗、往上收到轴杆附近，
    这个收口也顺便把"轴杆从哪一点开始弯"讲清楚了。
    """
    builder = Builder()

    builder.add_box(
        (0.0, STICK_PLATE_H_M * 0.5, 0.0),
        (STICK_PLATE_X_M, STICK_PLATE_H_M, STICK_PLATE_Z_M),
        TILE_GRAPHITE,
        face_tiles={"+y": TILE_GRAPHITE_DARK},
    )

    top_plate_x = STICK_PLATE_X_M - STICK_TOP_PLATE_INSET_M * 2.0
    top_plate_z = STICK_PLATE_Z_M - STICK_TOP_PLATE_INSET_M * 2.0
    builder.add_box(
        (0.0, STICK_PLATE_H_M + STICK_TOP_PLATE_H_M * 0.5, 0.0),
        (top_plate_x, STICK_TOP_PLATE_H_M, top_plate_z),
        TILE_GRAPHITE,
    )

    housing_height = STICK_HOUSING_TOP_Y_M - STICK_HOUSING_BOTTOM_Y_M
    builder.add_cylinder(
        (0.0, STICK_HOUSING_BOTTOM_Y_M + housing_height * 0.5, 0.0),
        (0.0, 1.0, 0.0),
        STICK_HOUSING_RADIUS_M,
        housing_height,
        TILE_GRAPHITE,
        tile_cap=TILE_GRAPHITE_DARK,
    )

    ring_height = STICK_RING_TOP_Y_M - STICK_HOUSING_TOP_Y_M
    builder.add_cylinder(
        (0.0, STICK_HOUSING_TOP_Y_M + ring_height * 0.5, 0.0),
        (0.0, 1.0, 0.0),
        STICK_RING_RADIUS_M,
        ring_height,
        TILE_STEEL,
        tile_cap=TILE_STEEL,
    )

    boot_height = STICK_BOOT_TOP_Y_M - STICK_BOOT_BOTTOM_Y_M
    builder.add_cylinder(
        (0.0, STICK_BOOT_BOTTOM_Y_M + boot_height * 0.5, 0.0),
        (0.0, 1.0, 0.0),
        STICK_BOOT_BOTTOM_RADIUS_M,
        boot_height,
        TILE_RUBBER,
        tile_cap=TILE_RUBBER,
        radius_end=STICK_BOOT_TOP_RADIUS_M,
    )

    # 四颗脚钉：从底板下面露出来 3 mm，替底座交代"它是踩在台面上的"（不是飘着）。
    foot_radius = 0.010
    foot_x = STICK_PLATE_X_M * 0.5 - 0.020
    foot_z = STICK_PLATE_Z_M * 0.5 - 0.020
    for sign_x in (-1.0, 1.0):
        for sign_z in (-1.0, 1.0):
            builder.add_cylinder(
                (sign_x * foot_x, 0.0015, sign_z * foot_z),
                (0.0, 1.0, 0.0),
                foot_radius,
                0.003,
                TILE_STEEL_DARK,
                tile_cap=TILE_STEEL_DARK,
                segments=SMALL_CYLINDER_SEGMENTS,
            )

    return builder.build(), builder.build_uv()


def build_stick_lever() -> tuple[trimesh.Trimesh, np.ndarray]:
    """移动段：轴杆 + 握把 + 掌托 + 扳机 + 顶帽 + 按钮。原点 = **球心**（`STICK_PIVOT_Y_M`）。

    顶点建在球心坐标里：这样关节节点的局部平移就是球心高度，旋转不对网格做任何预变换。
    """
    builder = Builder()

    builder.add_cylinder(
        (0.0, (STICK_PIVOT_Y_M + STICK_SHAFT_TOP_Y_M) * 0.5, 0.0),
        (0.0, 1.0, 0.0),
        STICK_SHAFT_RADIUS_M,
        STICK_SHAFT_TOP_Y_M - STICK_PIVOT_Y_M,
        TILE_STEEL,
        tile_cap=TILE_STEEL_DARK,
        segments=SMALL_CYLINDER_SEGMENTS,
    )

    grip_height = STICK_GRIP_TOP_Y_M - STICK_SHAFT_TOP_Y_M
    builder.add_box(
        (0.0, STICK_SHAFT_TOP_Y_M + grip_height * 0.5, 0.0),
        (STICK_GRIP_X_M, grip_height, STICK_GRIP_Z_M),
        TILE_RUBBER,
    )

    # 掌托：握把背面（+Z，朝向自己）鼓出一块。**只加在背面**：正面要给食指留扳机位，
    # 两侧要平（左右对称不能破）。有这一块，剪影才从"一根方柱"变成"握得住的手柄"。
    palm_height = 0.064
    palm_center_y = STICK_SHAFT_TOP_Y_M + 0.042
    builder.add_box(
        (0.0, palm_center_y, STICK_GRIP_Z_M * 0.5 + 0.009),
        (STICK_GRIP_X_M, palm_height, 0.030),
        TILE_RUBBER,
        face_tiles={"+z": TILE_GRAPHITE_DARK},
    )

    # 握把侧面的三道横肋：和推力杆同一套语汇，两件摆在一起才像同一批硬件。
    for offset_y in (-0.024, 0.0, 0.024):
        rib_y = STICK_SHAFT_TOP_Y_M + grip_height * 0.5 + offset_y
        builder.add_box(
            (0.0, rib_y, 0.0),
            (STICK_GRIP_X_M + 0.002, 0.006, STICK_GRIP_Z_M * 0.88),
            TILE_STEEL_DARK,
        )

    # 顶盖略窄一圈：方握把直接封顶会显得是"一根柱子的截断"，收一刀才像握把。
    cap_height = STICK_CAP_TOP_Y_M - STICK_GRIP_TOP_Y_M
    builder.add_box(
        (0.0, STICK_GRIP_TOP_Y_M + cap_height * 0.5, 0.0),
        (STICK_CAP_X_M, cap_height, STICK_CAP_Z_M),
        TILE_PAINT,
    )

    # 顶帽两个按钮：改为中性灰（钢 / 深石墨），不再用琥珀色 —— 参照物没有彩色件。
    button_height = STICK_BUTTON_TOP_Y_M - STICK_CAP_TOP_Y_M
    for sign, tile in ((-1.0, TILE_STEEL), (1.0, TILE_GRAPHITE_DARK)):
        builder.add_cylinder(
            (sign * 0.010, STICK_CAP_TOP_Y_M + button_height * 0.5, 0.0),
            (0.0, 1.0, 0.0),
            STICK_BUTTON_RADIUS_M,
            button_height,
            tile,
            tile_cap=tile,
            segments=SMALL_CYLINDER_SEGMENTS,
        )

    # 扳机：从握把前面伸出来的一块。军规握把的食指位就在这个高度，位置写死不用调。
    trigger_z = -(STICK_GRIP_Z_M * 0.5 + 0.008)
    builder.add_box(
        (0.0, STICK_TRIGGER_Y_M, trigger_z),
        (0.013, STICK_TRIGGER_HEIGHT_M, 0.016),
        TILE_STEEL_DARK,
        face_tiles={"-z": TILE_STEEL},
    )

    mesh = builder.build()
    # 顶点搬到球心为原点：`StickPivot` 节点的局部平移就是球心，网格与它同系。
    mesh.apply_translation((0.0, -STICK_PIVOT_Y_M, 0.0))
    return mesh, builder.build_uv()


def stick_scene(base: trimesh.Trimesh, lever: trimesh.Trimesh) -> trimesh.Scene:
    """拼成带球关节层级的场景。节点原点 = 球心 `(0, STICK_PIVOT_Y_M, 0)`，静止旋转 = 单位阵。"""
    scene = trimesh.Scene()
    scene.add_geometry(base.copy(), geom_name="base", node_name=NODE_STICK_BASE)

    root = scene.graph.base_frame
    scene.graph.update(
        frame_to=JOINT_STICK_PIVOT,
        frame_from=root,
        matrix=trimesh.transformations.translation_matrix([0.0, STICK_PIVOT_Y_M, 0.0]),
    )
    scene.add_geometry(
        lever.copy(),
        geom_name="lever",
        node_name=NODE_STICK_LEVER,
        parent_node_name=JOINT_STICK_PIVOT,
    )
    return scene


# ---------------------------------------------------------------------------
# 行程自检
# ---------------------------------------------------------------------------
def _translated(mesh: trimesh.Trimesh, offset) -> np.ndarray:
    """平移后的顶点（不改原网格）。"""
    return np.asarray(mesh.vertices, dtype=float) + np.asarray(offset, dtype=float)


def _rotated(mesh: trimesh.Trimesh, axis, angle_deg: float, pivot) -> np.ndarray:
    """绕 `pivot` 沿 `axis` 旋转后的顶点（右手定则，角度制）。"""
    pivot = np.asarray(pivot, dtype=float)
    matrix = trimesh.transformations.rotation_matrix(np.radians(angle_deg), np.asarray(axis, dtype=float), pivot)
    vertices = np.asarray(mesh.vertices, dtype=float)
    homogeneous = np.hstack([vertices, np.ones((len(vertices), 1))])
    return (homogeneous @ matrix.T)[:, :3]


def _throttle_shoe_vertices(carriage: trimesh.Trimesh) -> np.ndarray:
    """滑架里**坐在槽内**的那一段（滑块）的顶点（米）。

    行程判据必须只看它：握把在甲板上方，140 mm 行程时它会从槽端挡块上方探出去，
    那不是碰撞；滑块才是被槽端挡住的东西。
    """
    vertices = np.asarray(carriage.vertices, dtype=float)
    return vertices[vertices[:, 1] <= THROTTLE_SHOE_TOP_Y_M + 1e-6]


def throttle_travel_report(carriage: trimesh.Trimesh) -> dict[str, object]:
    """把滑架推到两端，量**滑块**与槽端挡块的净空。

    判据用**沿 Z 的净空**：滑块在极限位置的最前 / 最后点，与槽端面之间还剩多少毫米。
    小于 3 mm 时，真实件会"撞死"，而这里会表现为两个实体互相插进去。
    槽端面 = 甲板端头条块的内侧面，也就是行程的物理极限。

    握把（甲板上方）的探出量不参与判定，只作为读数给出来：它是 140 mm 行程的必然结果，
    用户明确要求"底座不改"。
    """
    shoe = _throttle_shoe_vertices(carriage)
    results = {}
    worst_gap_m = float("inf")
    for label, offset_z in (("前进到端", -THROTTLE_HALF_TRAVEL_M), ("拉回到底", THROTTLE_HALF_TRAVEL_M)):
        moved = shoe + np.array([0.0, 0.0, offset_z])
        front_gap = float(np.min(moved[:, 2])) - (-THROTTLE_SLOT_HALF_Z_M)
        back_gap = THROTTLE_SLOT_HALF_Z_M - float(np.max(moved[:, 2]))
        gap = front_gap if offset_z < 0.0 else back_gap
        results[label] = {"gap_m": round(gap, 5), "min_y_m": round(float(np.min(moved[:, 1])), 5)}
        worst_gap_m = min(worst_gap_m, gap)
    carriage_vertices = np.asarray(carriage.vertices, dtype=float)
    grip_overhang_m = (
        float(np.max(carriage_vertices[:, 2])) + THROTTLE_HALF_TRAVEL_M - THROTTLE_PLATE_Z_M * 0.5
    )
    results["grip_overhang_m"] = round(grip_overhang_m, 5)
    results["worst_gap_m"] = round(worst_gap_m, 5)
    results["passes"] = worst_gap_m >= 0.003
    return results


def throttle_mark_report(carriage: trimesh.Trimesh) -> dict[str, object]:
    """两枚行程刻度是否**真的在滑架行程之外**、并且露在甲板顶面之上。

    判据两条：

    1. 刻度内缘距离滑架在**同一端**的极限点还有正余量 —— 推到底时握把不会压住刻度，
       这条余量就是"还能不能再推"的读数（与槽端净空 5.0 mm 是两笔不同的账：
       槽端是挡块，刻度是挡块前面那条彩色标记）；
    2. 刻度顶面高于甲板顶面（否则被甲板吃掉，等于没画）。

    **不**拿滑架的最低点比刻度顶面：滑架最低点是槽里的滑块（y = 0.026），
    它永远在**槽内**（|z| ≤ 74 mm），而刻度落在槽端挡块上（|z| ≥ 117.5 mm）——
    两者在 Z 上根本不重叠，用全局最低点比会得到一个假的"撞上了"。
    刻度是静止件、位置全由常量给，所以这里量的是常量之间的关系 —— 改行程 / 改挡块宽度 /
    改刻度厚度时它会立刻失败，比"看一眼预览图"可靠。
    """
    vertices = _throttle_shoe_vertices(carriage)
    mark_top_y = THROTTLE_DECK_TOP_Y_M + THROTTLE_MARK_H_M - THROTTLE_MARK_SINK_M
    front_inner = THROTTLE_OVERDRIVE_MARK_Z_M + THROTTLE_MARK_DEPTH_M * 0.5
    rear_inner = THROTTLE_DOWNSHIFT_MARK_Z_M - THROTTLE_MARK_DEPTH_M * 0.5
    results: dict[str, object] = {}
    worst_gap_m = float("inf")
    for label, offset_z, limit_z in (
        ("越界端（前）", -THROTTLE_HALF_TRAVEL_M, front_inner),
        ("降档端（后）", THROTTLE_HALF_TRAVEL_M, rear_inner),
    ):
        moved = vertices + np.array([0.0, 0.0, offset_z])
        if offset_z < 0.0:
            # 前端：滑架最靠前的点（更负）到刻度内缘（−Z 方向更远）还剩多少
            gap = float(np.min(moved[:, 2])) - limit_z
        else:
            gap = limit_z - float(np.max(moved[:, 2]))
        results[label] = {"gap_m": round(gap, 5)}
        worst_gap_m = min(worst_gap_m, gap)
    above_deck_m = mark_top_y - THROTTLE_DECK_TOP_Y_M
    results["mark_above_deck_m"] = round(above_deck_m, 5)
    results["worst_gap_m"] = round(worst_gap_m, 5)
    results["passes"] = worst_gap_m > 0.0 and above_deck_m > 0.0
    return results


def throttle_grip_clearance_report(carriage: trimesh.Trimesh) -> dict[str, object]:
    """两条握把之间的净空，以及握把外侧到甲板边缘的余量。

    三条握把粘在一起的话就没法分别握住；伸出甲板外缘则会和桌面 / 仪表台撞上。
    用**最宽处**（喉箍，比握把体宽 5 mm）来量：净空按最坏情况报。
    """
    vertices = np.asarray(carriage.vertices, dtype=float)
    grip_half_width = (THROTTLE_GRIP_WIDTH_M + 0.005) * 0.5
    inner_faces = [
        THROTTLE_SLOT_CENTER_X_M - grip_half_width,
        -THROTTLE_SLOT_CENTER_X_M + grip_half_width,
    ]
    gap_between_m = max(inner_faces) - min(inner_faces)
    outermost_m = float(np.max(np.abs(vertices[:, 0])))
    deck_half_x = THROTTLE_DECK_X_M * 0.5
    return {
        "gap_between_grips_m": round(gap_between_m, 5),
        "overhang_past_deck_m": round(outermost_m - deck_half_x, 5),
        "passes": gap_between_m >= 0.030 and outermost_m <= deck_half_x,
    }


def throttle_bridge_report(carriage: trimesh.Trimesh) -> dict[str, object]:
    """横梁自检：两条握把是否真的被同一根梁连上，梁顶是否仍在总高之内。

    真正硬的一条是**中线上方必须有几何**：没有横梁时，两条握把之间在甲板以上是空的
    （用户看到的"两块"就是这个状态），这里会读到 0 个顶点。

    另外三条约束造型不会退化成一块板：梁要跨过两条握把轴线、底面要压进钢喉箍（不出现缝）、
    指谷深度要在 4–10 mm 之间（浅了在图集上读成噪点，深了会削穿梁）。
    """
    vertices = np.asarray(carriage.vertices, dtype=float)
    # 钢喉箍顶（0.176）以上只可能是横梁 —— 冠顶这一版已经删掉，所以这一层的 X 跨度就是梁的跨度。
    above_collar = vertices[vertices[:, 1] > THROTTLE_COLLAR_TOP_Y_M + 1e-4]
    bridge_half_x_m = float(np.max(np.abs(above_collar[:, 0]))) if len(above_collar) else 0.0
    centerline_vertices = int(
        np.sum((np.abs(vertices[:, 0]) <= 1e-4) & (vertices[:, 1] > THROTTLE_GRIP_BODY_TOP_Y_M))
    )
    top_y_m = float(np.max(vertices[:, 1]))
    checks = {
        "has_centerline_geometry": centerline_vertices >= 4,
        "covers_both_grip_axes": bridge_half_x_m >= THROTTLE_SLOT_CENTER_X_M,
        "keeps_total_height": abs(top_y_m - THROTTLE_BRIDGE_TOP_BACK_Y_M) <= 1e-4,
        "no_seam_under_bridge": THROTTLE_BRIDGE_BOTTOM_Y_M < THROTTLE_COLLAR_TOP_Y_M,
        "valley_depth_readable": 0.004 <= THROTTLE_BRIDGE_VALLEY_M <= 0.010,
    }
    return {
        "bridge_half_x_m": round(bridge_half_x_m, 5),
        "centerline_vertices": centerline_vertices,
        "top_y_m": round(top_y_m, 5),
        "valley_depth_m": THROTTLE_BRIDGE_VALLEY_M,
        "checks": checks,
        "passes": all(checks.values()),
    }


def stick_deflection_report(lever: trimesh.Trimesh) -> dict[str, object]:
    """把摇杆偏到极限，量移动件的最低点与水平伸出量。

    `lever` 的顶点以**球心为原点**（构建时已经平移过），所以这里绕原点旋转，报数时再加回球心高度。

    - **最低点**：移动件的轴杆底面就在球心，一歪就会低到球心以下几毫米；只要它还藏在防尘靴
      实体里就没问题。判据取"比球心低不超过 6 mm"（轴杆半径 11.5 mm 的端面偏心量）。
    - **水平伸出**：握把顶会伸到底板轮廓之外，这是真实摇杆的正常形态（杆是往上长的），
      所以只报数、不判 FAIL。
    """
    results = {}
    worst_low_m = float("inf")
    # 单轴四个方向 + 对角极限：对角是两个轴同时到 18°，合成 25.5°，最低点最低、伸出最远的那一态。
    cases = [
        ("前推", (1.0, 0.0, 0.0), -STICK_MAX_DEG, 0.0),
        ("后拉", (1.0, 0.0, 0.0), STICK_MAX_DEG, 0.0),
        ("左偏", (0.0, 0.0, 1.0), STICK_MAX_DEG, 0.0),
        ("右偏", (0.0, 0.0, 1.0), -STICK_MAX_DEG, 0.0),
        ("对角", (1.0, 0.0, 0.0), -STICK_MAX_DEG, STICK_MAX_DEG),
    ]
    for label, axis, angle, extra_roll in cases:
        vertices = _rotated(lever, axis, angle, (0.0, 0.0, 0.0))
        if extra_roll:
            # 第二个轴绕原点再转一次（顶点已以球心为原点，所以绕原点就是绕球心）。
            rotation = trimesh.transformations.rotation_matrix(np.radians(extra_roll), [0.0, 0.0, 1.0])
            homogeneous = np.hstack([vertices, np.ones((len(vertices), 1))])
            vertices = (homogeneous @ rotation.T)[:, :3]
        lowest_y = float(np.min(vertices[:, 1])) + STICK_PIVOT_Y_M
        reach = float(np.max(np.linalg.norm(vertices[:, [0, 2]], axis=1)))
        results[label] = {"lowest_y_m": round(lowest_y, 5), "reach_m": round(reach, 4)}
        worst_low_m = min(worst_low_m, lowest_y)
    results["worst_lowest_y_m"] = round(worst_low_m, 5)
    results["boot_top_y_m"] = round(STICK_PIVOT_Y_M, 5)
    results["passes"] = worst_low_m >= STICK_PIVOT_Y_M - 0.006
    results["plate_half_m"] = round(STICK_PLATE_X_M * 0.5, 4)
    return results


def verify_export(path: Path, expected_nodes: list[str]) -> dict[str, object]:
    """重新加载导出的 GLB，确认关节节点名还在。

    运行时（`TelescopeMountRig` 那一套）是靠 `findEntity(节点名)` 拿句柄的：名字被导出器改写、
    或节点被合并掉，整件就"看得见、动不了"，而画面完全正常 —— 这种失败只有这个自检能提前拦。
    """
    scene = trimesh.load(path, force="scene")
    nodes = sorted(scene.graph.nodes)
    missing = [name for name in expected_nodes if name not in nodes]
    return {"nodes": nodes, "missing": missing, "passes": not missing}


# ---------------------------------------------------------------------------
# 主流程
# ---------------------------------------------------------------------------
def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="程序化生成推力总距杆与飞行摇杆（各带一个关节）")
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    parser.add_argument("--stem", default="flight")
    parser.add_argument("--version", type=int, default=3, help="资产版本号（文件名 _vN）；v1 直杆 / v2 两块分离，均已作废")
    parser.add_argument("--render", action="store_true", help="另出四张软光栅预览图")
    args = parser.parse_args(argv)

    args.out_dir.mkdir(parents=True, exist_ok=True)
    version_tag = f"v{args.version}"
    albedo = paint_atlas()

    # ---- 推力总距杆 ----
    throttle_material = make_material("flight_throttle", albedo)
    throttle_base, throttle_base_uv = build_throttle_base()
    throttle_carriage, throttle_carriage_uv = build_throttle_carriage()
    attach(throttle_base, throttle_base_uv, throttle_material)
    attach(throttle_carriage, throttle_carriage_uv, throttle_material)

    throttle_path = args.out_dir / f"{args.stem}_throttle_{version_tag}.glb"
    throttle = throttle_scene(throttle_base, throttle_carriage)
    mark_jpeg_textures(throttle)
    throttle.export(throttle_path, file_type="glb")

    # ---- 飞行摇杆 ----
    stick_material = make_material("flight_stick", albedo)
    stick_base, stick_base_uv = build_stick_base()
    stick_lever, stick_lever_uv = build_stick_lever()
    attach(stick_base, stick_base_uv, stick_material)
    attach(stick_lever, stick_lever_uv, stick_material)

    stick_path = args.out_dir / f"{args.stem}_stick_{version_tag}.glb"
    stick = stick_scene(stick_base, stick_lever)
    mark_jpeg_textures(stick)
    stick.export(stick_path, file_type="glb")

    # 报告与预览都要**世界坐标**的摇杆：`stick_lever` 的顶点以球心为原点（节点平移负责把小件
    # 抬到球心高度），直接拿去量会把整件高度少算 86 mm、图里杆子会陷进底座。
    stick_lever_world = stick_lever.copy()
    stick_lever_world.apply_translation((0.0, STICK_PIVOT_Y_M, 0.0))

    # ---- 报告 ----
    report: dict[str, object] = {}
    for role, path, meshes, joints in (
        (
            "throttle",
            throttle_path,
            (throttle_base, throttle_carriage),
            [NODE_THROTTLE_BASE, JOINT_THROTTLE_SLIDE, NODE_THROTTLE_CARRIAGE],
        ),
        (
            "stick",
            stick_path,
            (stick_base, stick_lever_world),
            [NODE_STICK_BASE, JOINT_STICK_PIVOT, NODE_STICK_LEVER],
        ),
    ):
        combined = trimesh.util.concatenate([mesh.copy() for mesh in meshes])
        vertices = np.asarray(combined.vertices, dtype=float)
        size = vertices.max(axis=0) - vertices.min(axis=0)
        triangles = int(sum(len(mesh.faces) for mesh in meshes))
        verification = verify_export(path, joints)
        report[role] = {
            "file": path.name,
            "triangles": triangles,
            "size_m": [round(float(value), 4) for value in size],
            "min_y_m": round(float(vertices[:, 1].min()), 4),
            "max_y_m": round(float(vertices[:, 1].max()), 4),
            "mirror": mirror_report(combined),
            "bytes": path.stat().st_size,
            "joints": verification,
        }
        print(
            f"[ok  ] {role:8s} {path.name:26s} {triangles:5d} 面  "
            f"尺寸 {size[0]:.3f} × {size[1]:.3f} × {size[2]:.3f} m  "
            f"{path.stat().st_size / 1024:.1f} KB"
        )
        print(f"        节点：{', '.join(verification['nodes'])}")
        verdict = "PASS" if verification["passes"] else "FAIL"
        print(f"        [{verdict}] 关节节点回读{'全在' if verification['passes'] else '缺失 ' + str(verification['missing'])}")

    # ---- 行程与净空自检 ----
    travel = throttle_travel_report(throttle_carriage)
    report["throttle_travel"] = travel
    print(
        f"       推力杆行程 ±{THROTTLE_HALF_TRAVEL_M * 1000:.0f} mm（总 {THROTTLE_TRAVEL_M * 1000:.0f} mm）："
        f"与槽端最紧余量 {travel['worst_gap_m'] * 1000:.1f} mm "
        f"{'[PASS]' if travel['passes'] else '[FAIL]'}"
    )
    print(f"         握把探出底板 {travel['grip_overhang_m'] * 1000:.1f} mm（甲板上方，不参与判定）")
    for label in ("前进到端", "拉回到底"):
        print(f"         {label}：与槽端净空 {travel[label]['gap_m'] * 1000:.1f} mm")

    marks = throttle_mark_report(throttle_carriage)
    report["throttle_marks"] = marks
    print(
        f"       行程刻度：红（越界）余量 {marks['越界端（前）']['gap_m'] * 1000:.1f} mm、"
        f"黄（降档）余量 {marks['降档端（后）']['gap_m'] * 1000:.1f} mm、"
        f"高出甲板 {marks['mark_above_deck_m'] * 1000:.1f} mm "
        f"{'[PASS]' if marks['passes'] else '[FAIL]'}",
    )

    clearance = throttle_grip_clearance_report(throttle_carriage)
    report["throttle_grip_clearance"] = clearance
    print(
        f"       两条握把间距 {clearance['gap_between_grips_m'] * 1000:.0f} mm、"
        f"外缘探出甲板 {clearance['overhang_past_deck_m'] * 1000:+.1f} mm "
        f"{'[PASS]' if clearance['passes'] else '[FAIL]'}"
    )

    bridge = throttle_bridge_report(throttle_carriage)
    report["throttle_bridge"] = bridge
    print(
        f"       横梁跨到 ±{bridge['bridge_half_x_m'] * 1000:.0f} mm、中线上方 {bridge['centerline_vertices']} 个顶点、"
        f"梁顶 {bridge['top_y_m']:.3f} m、指谷 {bridge['valley_depth_m'] * 1000:.0f} mm "
        f"{'[PASS]' if bridge['passes'] else '[FAIL]'}"
    )
    for name, ok in bridge["checks"].items():
        if not ok:
            print(f"         [FAIL] {name}")

    deflection = stick_deflection_report(stick_lever)
    report["stick_deflection"] = deflection
    print(
        f"       摇杆每轴 ±{STICK_MAX_DEG:.0f}°（对角 {np.degrees(np.sqrt(2.0) * np.radians(STICK_MAX_DEG)):.1f}°）："
        f"移动件最低点 y = {deflection['worst_lowest_y_m']:.4f} m（靴顶 {deflection['boot_top_y_m']:.3f}）"
        f"{'[PASS]' if deflection['passes'] else '[FAIL]'}"
    )
    for label in ("前推", "后拉", "左偏", "右偏", "对角"):
        print(
            f"         {label}：最低点 y = {deflection[label]['lowest_y_m']:.4f} m，"
            f"水平伸出 {deflection[label]['reach_m'] * 1000:.0f} mm（底板半宽 {deflection['plate_half_m'] * 1000:.0f} mm）"
        )

    report["joint_contract"] = {
        "throttle_slide": {
            "node": JOINT_THROTTLE_SLIDE,
            "rest_local_translation_m": [0.0, 0.0, 0.0],
            "axis": "local −Z = 前推",
            "travel_m": THROTTLE_TRAVEL_M,
            "position_from_lever": "z = +0.035 − 0.070 × 杆位",
        },
        "stick_pivot": {
            "node": JOINT_STICK_PIVOT,
            "origin_m": [0.0, round(STICK_PIVOT_Y_M, 4), 0.0],
            "rest_rotation": "identity",
            "max_deflection_per_axis_deg": STICK_MAX_DEG,
        },
    }

    # ---- 预览 ----
    if args.render:
        shared_atlas = albedo
        render_preview(
            [(throttle_base, shared_atlas, "base"), (throttle_carriage, shared_atlas, "carriage")],
            args.out_dir / f"{args.stem}_throttle_{version_tag}_sheet.png",
        )
        render_preview(
            [(stick_base, shared_atlas, "base"), (stick_lever_world, shared_atlas, "lever")],
            args.out_dir / f"{args.stem}_stick_{version_tag}_sheet.png",
        )

        # 位姿图：把移动件摆到极限位，同一机位各出一张 —— 这是"它真的能前推 / 能偏折"的取证。
        forward = trimesh.Trimesh(vertices=throttle_carriage.vertices + [0.0, 0.0, -THROTTLE_HALF_TRAVEL_M],
                                  faces=throttle_carriage.faces, process=False)
        forward.visual = throttle_carriage.visual
        render_preview(
            [(throttle_base, shared_atlas, "base"), (forward, shared_atlas, "carriage@forward")],
            args.out_dir / f"{args.stem}_throttle_{version_tag}_pose_forward.png",
            size=1000,
            focus=("iso", np.array([0.0, 0.09, 0.0]), 0.40),
        )

        tilted = stick_lever.copy()
        # 顶点以球心为原点，所以绕原点转就是绕球心转（不是绕世界坐标的 y = 0.086 那一点）。
        # 出的是**对角极限位**：两个轴同时到 18°，合成 25.5°，偏折一眼看得出来。
        pivot = [0.0, 0.0, 0.0]
        tilted.apply_transform(
            trimesh.transformations.rotation_matrix(np.radians(-STICK_MAX_DEG), [1.0, 0.0, 0.0], pivot)
        )
        tilted.apply_transform(
            trimesh.transformations.rotation_matrix(np.radians(STICK_MAX_DEG), [0.0, 0.0, 1.0], pivot)
        )
        tilted.apply_translation((0.0, STICK_PIVOT_Y_M, 0.0))
        render_preview(
            [(stick_base, shared_atlas, "base"), (tilted, shared_atlas, "lever@tilt")],
            args.out_dir / f"{args.stem}_stick_{version_tag}_pose_tilt.png",
            size=1000,
            focus=("iso", np.array([0.0, 0.15, 0.0]), 0.40),
        )

    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
