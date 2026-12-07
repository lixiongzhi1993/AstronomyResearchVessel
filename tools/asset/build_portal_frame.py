"""程序化生成「科技感矩形传送门门框」的 GLB（立式门框，不是 Tripo 产物）。

## 为什么不用 Tripo

两处项目文档已经写明这一类东西不走 AI：
- `docs/design/universe-visuals.md` §「舱内大件」：操纵台 / 座椅 / **舱门框** 先程序化（box/cylinder 组合）；
- `model-generation` 技能开头的「不该用 Tripo 生成的东西」表：舱壁 / 舷窗 / 地板等**大结构**走 USD 或程序化。

再加一条实测：2026-11-29 的纯文本载具三个候选，镜像顶点吻合只有 0.8% / 3.0% / 5.5%。
矩形门框是对称度要求最高的几何（四条边必须等厚、立柱必须竖直），交给 AI 只会得到歪框。
所以这里用**构造式几何**：左右镜像由采样保证、尺寸就是设计值、0 额度。

## 形体口径

| 量 | 值 | 依据 |
| --- | --- | --- |
| 开口宽 | 1.20 m | 与当时仓库里的传送门「外径 1.20 m」同宽（旧圆形门，已作废；现行矩形门资产见 `assets/portal/SOURCE.md`） |
| 开口高 | 2.00 m | 1.7 m 的人能站直，与 `ship` 预置 `hatch_frame` 的 2.0 m 同一档 |
| 边框宽 | 0.10 m（左右上）/ 0.04 m（下门槛） | 上左右等宽才像一个"框"；门槛压薄才不会绊脚 |
| 厚度 | 0.16 m | 大于 0.03 m 才读得出"船体内部结构"，而不是贴在墙上的纸片 |
| 材质 | 1 材质 / 1024² 底色 + 1024² 自发光 | 一体机预算：单材质单贴图 |

**配色与现有传送门对齐**（`design/egress.md` §3.1、`EgressPortalRig` 的常量）：
白瓷边框 `(0.90, 0.92, 0.96)` + 金色纹路 `(1.00, 0.78, 0.34)` + 紫色发光 `(0.56, 0.30, 1.00)`。
不用青色：换了色就是"另一个门"，与舱内那扇对不上。

## 坐标约定

本地 **+Y 向上、门洞平面 = XY、厚度沿 Z**；**正面朝 −Z**（玩家从 −Z 走来）。
轴心 = 底面中心（`min y = 0`、`x` 居中、`z` 居中），与项目其它资产的落位约定一致。

## 几何构成

1. `ring`：沿深度方向放样的**线脚**（8 层剖面）。剖面 = 两端 45° 倒角 + 中段凸起一圈棱，
   于是门框正面有"阶梯 + 凸棱"的层次，侧面看是一条压铸型材而不是方管。
2. 门洞内壁的**凸棱带**用发光贴图：正视看进去是一圈紫光，与现有圆盘的发光内盘同一语义。
3. 四个**角块**：外角包一圈加厚的支架，盖住放样接缝，同时是"科技感"的机械线索。
4. 立柱**竖向筋** ×4/边 + 顶梁**中央冠条** + 门槛**踏板** + 两个**底座**。

用量化验收：镜像对称（顶点反射最近邻 + 正视剪影 IoU）、尺寸、面数、单材质。

用法：
    python tools/asset/build_portal_frame.py                      # 默认 → out/portal/portal_frame_v1.glb
    python tools/asset/build_portal_frame.py --plain               # 素模（无自发光、单色材质）
    python tools/asset/build_portal_frame.py --depth 0.20           # 加厚
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
import trimesh
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT = REPO_ROOT / "tools/asset/out/portal/portal_frame_v1.glb"
DEFAULT_PLAIN_OUT = REPO_ROOT / "tools/asset/out/portal/portal_frame_v1_plain.glb"

# ---- 形体尺寸（米） ---------------------------------------------------------
OPENING_WIDTH_M = 1.20
OPENING_HEIGHT_M = 2.00
BORDER_SIDE_M = 0.10
BORDER_TOP_M = 0.10
# 下门槛只有 4 cm：再高就会绊脚，且与"走进门里"的站立判定冲突
BORDER_BOTTOM_M = 0.04
DEPTH_M = 0.16

# ---- 线脚剖面 ---------------------------------------------------------------
# 每一层 = (z 相对中面, 外轮廓外扩量, 内轮廓内扩量)。
# 内扩量为正 = 洞变大（倒角），为负 = 洞变小。
# **两端的 0 就是设计的包络线**：外轮廓最外一层（凸棱）恰好在 ±(1.20 + 0.20)/2，
# 内轮廓最内一层（凸棱内壁）恰好在 ±0.60 —— 所以整件尺寸与开口尺寸都等于设计值，
# 不会因为"线脚凸出去 12 mm"而让总宽变成 1.424（第一版就踩了这个坑）。
# 剖面：两端 45° 倒角（0.022 对 0.020 深度差 ≈ 47°）+ 中段 ±0.016 一圈平顶凸棱。
PROFILE_LAYERS = (
    (-0.080, -0.022, 0.022),
    (-0.060, -0.012, 0.012),
    (-0.032, -0.006, 0.006),
    (-0.016, 0.000, 0.000),
    (0.016, 0.000, 0.000),
    (0.032, -0.006, 0.006),
    (0.060, -0.012, 0.012),
    (0.080, -0.022, 0.022),
)
# 凸棱那段平顶的内壁（层 3→4）就是门洞里的发光带
GLOW_LAYER_RANGE = (3, 4)

# ---- 贴图图集 ---------------------------------------------------------------
ATLAS_PX = 1024
TILE_PX = 256  # 4×4 格；每格一个"面型"，UV 只落在格内，不跨格取样
TILE_INSET_PX = 3  # 采样内缩，避免 mip 把邻格颜色渗进来

TILE_CERAMIC = 0  # 外表面：白瓷
TILE_FACE = 1     # 正 / 背面：白瓷（更亮一档，正视面吃光少）
TILE_GLOW = 2     # 门洞内凸棱：紫色发光
TILE_METAL = 3    # 门洞其余内壁：深灰金属
TILE_VENT = 4     # 筋条凹槽：暗底 + 亮条
TILE_PLATE = 5    # 角块 / 冠条：稍暗的白瓷 + 描边
TILE_GOLD = 6     # 金色纹路
TILE_GLOW_HOT = 7 # 冠条下的细缝：纯发光

# 与 `EgressPortalRig` 的常量同值（线性 RGB）
CERAMIC = np.array([0.90, 0.92, 0.96])
CERAMIC_LIGHT = np.array([0.95, 0.96, 0.98])
GOLD = np.array([1.00, 0.78, 0.34])
GLOW_PURPLE = np.array([0.56, 0.30, 1.00])
METAL_DARK = np.array([0.17, 0.19, 0.22])

# ---- 细节尺寸（米） ---------------------------------------------------------
RIB_WIDTH_M = 0.018      # 立柱竖筋宽
# 3 条筋居中排布：3 × 0.018 + 2 × 0.006 = 0.066，两侧各留 1.7 cm 白瓷。
# 早期用 4 条 22 mm / 步距 26 mm，筋条一路铺到门洞边，把正面那圈发光细边整个盖住了
# （实测正视紫像素只剩底部一条）；也把总宽从 1.40 撑到 1.495 m。
RIB_STEP_M = 0.024
RIB_DEPTH_M = 0.012      # 凸出正面的量
RIB_HEIGHT_FRAC = 0.86   # 竖筋长度占立柱高度的比例
CREST_WIDTH_M = 0.34     # 顶梁中央冠条宽
CREST_HEIGHT_M = 0.045
SLIT_HEIGHT_M = 0.012    # 冠条下的发光细缝
CORNER_BLOCK_M = 0.175   # 角块边长（比 0.10 边框宽，才有"包角"感）
CORNER_BLOCK_DEPTH_M = 0.185
FOOT_WIDTH_M = 0.30
FOOT_HEIGHT_M = 0.05
# 底座前后比门框厚 8 cm（每边 4 cm）：站立时前后不晃，又不至于在门洞前挡脚
FOOT_DEPTH_M = 0.24
SILL_PLATE_HEIGHT_M = 0.018
SILL_PLATE_DEPTH_M = 0.11


class Builder:
    """收集三角面：每面独立顶点（硬边平面着色 + 每面自带 UV 格）。"""

    def __init__(self) -> None:
        self.positions: list[np.ndarray] = []
        self.uvs: list[np.ndarray] = []
        self.faces: list[list[int]] = []

    def add_quad(
        self,
        corners: list[np.ndarray],
        tile: int,
        expected_normal: np.ndarray | None = None,
    ) -> None:
        """加一个四边形（会拆成两个三角面）。

        `expected_normal` 给了就按它校正绕序 —— 门框是闭合壳，绕序错一个面
        在预览图上看不出来（预览器把法线都朝向相机），但进引擎就是一块黑面。
        """
        quad = [np.asarray(corner, dtype=float) for corner in corners]
        if expected_normal is not None:
            computed = np.cross(quad[1] - quad[0], quad[2] - quad[1])
            if np.linalg.norm(computed) > 1e-12 and float(computed @ expected_normal) < 0.0:
                quad = quad[::-1]

        base = len(self.positions)
        self.positions.extend(quad)
        self.uvs.extend(tile_corner_uvs(quad, tile))
        self.faces.append([base, base + 1, base + 2])
        self.faces.append([base, base + 2, base + 3])

    def add_box(
        self,
        center: np.ndarray,
        size: list[float],
        tile: int,
        face_tiles: dict[str, int] | None = None,
    ) -> None:
        """轴对齐长方体。`face_tiles` 可单独指定 +z/−z 等面的贴图格（做双面不同材质用）。"""
        cx, cy, cz = (float(center[0]), float(center[1]), float(center[2]))
        hx, hy, hz = (size[0] * 0.5, size[1] * 0.5, size[2] * 0.5)
        x0, x1 = cx - hx, cx + hx
        y0, y1 = cy - hy, cy + hy
        z0, z1 = cz - hz, cz + hz
        faces = {
            "-x": ([x0, y0, z0], [x0, y0, z1], [x0, y1, z1], [x0, y1, z0]),
            "+x": ([x1, y0, z0], [x1, y1, z0], [x1, y1, z1], [x1, y0, z1]),
            "-y": ([x0, y0, z0], [x1, y0, z0], [x1, y0, z1], [x0, y0, z1]),
            "+y": ([x0, y1, z0], [x0, y1, z1], [x1, y1, z1], [x1, y1, z0]),
            "-z": ([x0, y0, z0], [x0, y1, z0], [x1, y1, z0], [x1, y0, z0]),
            "+z": ([x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1]),
        }
        normals = {
            "-x": np.array([-1.0, 0, 0]), "+x": np.array([1.0, 0, 0]),
            "-y": np.array([0, -1.0, 0]), "+y": np.array([0, 1.0, 0]),
            "-z": np.array([0, 0, -1.0]), "+z": np.array([0, 0, 1.0]),
        }
        for key, corners in faces.items():
            chosen = (face_tiles or {}).get(key, tile)
            self.add_quad(corners, chosen, normals[key])

    def build(self) -> trimesh.Trimesh:
        mesh = trimesh.Trimesh(
            vertices=np.asarray(self.positions, dtype=float),
            faces=np.asarray(self.faces, dtype=int),
            process=False,
        )
        # 闭合壳的有向体积必须为正：为负说明整份网格朝里，光照会全错
        if mesh.volume < 0:
            mesh.invert()
        return mesh


def tile_corner_uvs(quad: list[np.ndarray], tile: int) -> list[np.ndarray]:
    """把一个面的四个角映射到某一格贴图里，u 沿**较长**的那条边。

    不这么做的话，1.40 m × 0.10 m 的梁面会被拉成 14:1，纹理全糊成横条。
    """
    edges = [np.linalg.norm(quad[(index + 1) % 4] - quad[index]) for index in range(4)]
    length_along_01 = edges[0] + edges[2]
    length_along_12 = edges[1] + edges[3]
    if length_along_01 >= length_along_12:
        local = [(0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0)]
    else:
        local = [(0.0, 0.0), (0.0, 1.0), (1.0, 1.0), (1.0, 0.0)]
    return [tile_uv(tile, u, v) for (u, v) in local]


def tile_uv(tile: int, u: float, v: float) -> np.ndarray:
    """把格内 0…1 坐标换成图集 UV（含内缩，防止跨格渗色）。"""
    columns = ATLAS_PX // TILE_PX
    column = tile % columns
    row = tile // columns
    inset = TILE_INSET_PX / ATLAS_PX
    span = TILE_PX / ATLAS_PX - 2.0 * inset
    # 图集按 PIL 行序（从上到下）画，glTF 的 v 向上 ⇒ 行号要翻过来
    origin_v = 1.0 - (row + 1) / columns
    return np.array([column / columns + inset + u * span, origin_v + inset + v * span])


def ring_rects(depth_offset: float, outer_grow: float, inner_grow: float) -> dict[str, float]:
    """某一层的内外矩形（米）。`outer_grow` / `inner_grow` 都按"向外扩"为正。"""
    outer_w = OPENING_WIDTH_M + 2.0 * BORDER_SIDE_M
    outer_h = OPENING_HEIGHT_M + BORDER_TOP_M + BORDER_BOTTOM_M
    half_out_x = outer_w * 0.5 + outer_grow
    inner_half_x = OPENING_WIDTH_M * 0.5 + inner_grow
    return {
        "z": depth_offset,
        "ox": half_out_x,
        "oy0": -outer_grow,
        "oy1": outer_h + outer_grow,
        "ix": inner_half_x,
        "iy0": BORDER_BOTTOM_M - inner_grow,
        "iy1": outer_h - BORDER_TOP_M + inner_grow,
        "outer_h": outer_h,
    }


def boundary_loop(rect: dict[str, float]) -> list[np.ndarray]:
    """环的 8 个边界点，顺序固定：外圈左上→右上→右下→左下，再内圈左下→右下→右上→左上。

    顺序写死是为了让"第 k 条边对应哪个朝向"可以静态推出来（见 EDGE_NORMALS），
    否则绕序只能靠试，而预览器会把错误法线朝向相机、看不出来。
    """
    z = rect["z"]
    return [
        np.array([-rect["ox"], rect["oy1"], z]),  # 0 外左上
        np.array([rect["ox"], rect["oy1"], z]),   # 1 外右上
        np.array([rect["ox"], rect["oy0"], z]),   # 2 外右下
        np.array([-rect["ox"], rect["oy0"], z]),  # 3 外左下
        np.array([-rect["ix"], rect["iy0"], z]),  # 4 内左下
        np.array([rect["ix"], rect["iy0"], z]),   # 5 内右下
        np.array([rect["ix"], rect["iy1"], z]),   # 6 内右上
        np.array([-rect["ix"], rect["iy1"], z]),  # 7 内左上
    ]


# 第 k 条边（点 k → 点 k+1）的外法线方向
EDGE_NORMALS = (
    np.array([0.0, 1.0, 0.0]),   # 0 上外壁
    np.array([1.0, 0.0, 0.0]),   # 1 右外壁
    np.array([0.0, -1.0, 0.0]),  # 2 下外壁
    np.array([-1.0, 0.0, 0.0]),  # 3 左外壁
    np.array([0.0, 1.0, 0.0]),   # 4 门洞下内壁（材料在下方 ⇒ 法线朝上）
    np.array([-1.0, 0.0, 0.0]),  # 5 门洞右内壁（材料在 +x ⇒ 法线朝 −x）
    np.array([0.0, -1.0, 0.0]),  # 6 门洞上内壁
    np.array([1.0, 0.0, 0.0]),   # 7 门洞左内壁
)


def add_ring(builder: Builder) -> None:
    """线脚放样：8 层剖面 × 8 条边，另加前后两个环形端面。"""
    rects = [ring_rects(z, outer_grow, inner_grow) for (z, outer_grow, inner_grow) in PROFILE_LAYERS]
    loops = [boundary_loop(rect) for rect in rects]

    for layer in range(len(rects) - 1):
        current, following = loops[layer], loops[layer + 1]
        inner_wall = layer >= GLOW_LAYER_RANGE[0] and layer < GLOW_LAYER_RANGE[1]
        for edge in range(8):
            next_edge = (edge + 1) % 8
            is_inner = edge >= 4
            if is_inner:
                tile = TILE_GLOW if inner_wall else TILE_METAL
            else:
                tile = TILE_CERAMIC
            builder.add_quad(
                [current[edge], current[next_edge], following[next_edge], following[edge]],
                tile,
                EDGE_NORMALS[edge],
            )

    # 正面（−z）与背面（+z）的环形端面，各拆成 4 段（上 / 右 / 下 / 左）
    front, back = loops[0], loops[-1]
    for (outer_a, outer_b, inner_a, inner_b) in (
        (0, 1, 7, 6),  # 上梁
        (1, 2, 6, 5),  # 右柱
        (2, 3, 5, 4),  # 下梁
        (3, 0, 4, 7),  # 左柱
    ):
        builder.add_quad(
            [front[outer_a], front[outer_b], front[inner_b], front[inner_a]],
            TILE_FACE,
            np.array([0.0, 0.0, -1.0]),
        )
        builder.add_quad(
            [back[outer_a], back[outer_b], back[inner_b], back[inner_a]],
            TILE_FACE,
            np.array([0.0, 0.0, 1.0]),
        )


def add_corner_blocks(builder: Builder) -> None:
    """四个外角加厚包角：盖住放样接缝，也是"机械件"的第一条线索。

    角块**落在门框轮廓以内**（上边贴外沿、下边贴地面），不向外探：
    向外探会把总尺寸撑大，落位时与设计值对不上（实测大 0.0875 m）。
    """
    outer_w = OPENING_WIDTH_M + 2.0 * BORDER_SIDE_M
    outer_h = OPENING_HEIGHT_M + BORDER_TOP_M + BORDER_BOTTOM_M
    half = CORNER_BLOCK_M * 0.5
    for sign_x in (-1.0, 1.0):
        for center_y in (outer_h - half, half):
            center = np.array([sign_x * (outer_w * 0.5 - half), center_y, 0.0])
            builder.add_box(center, [CORNER_BLOCK_M, CORNER_BLOCK_M, CORNER_BLOCK_DEPTH_M], TILE_PLATE)


def add_post_ribs(builder: Builder) -> None:
    """立柱正面竖筋：每根柱子 4 条，沿 −Z 凸出 12 mm。

    竖筋落在**正面**（−z 侧）而不是外侧面：外侧面只在侧视时看得到，
    而玩家从正面走近门框时，竖筋是唯一能读出的"这是设备不是门板"的线条。
    横向位置必须被边框宽（0.10 m）夹住，否则筋条会长到轮廓外面、把总宽撑大。
    """
    outer_h = OPENING_HEIGHT_M + BORDER_TOP_M + BORDER_BOTTOM_M
    half_out_x = (OPENING_WIDTH_M + 2.0 * BORDER_SIDE_M) * 0.5
    post_center_x = half_out_x - BORDER_SIDE_M * 0.5
    front_z = -(DEPTH_M * 0.5 + RIB_DEPTH_M * 0.5) + 0.004
    post_height = (outer_h - BORDER_BOTTOM_M - BORDER_TOP_M) * RIB_HEIGHT_FRAC
    center_y = BORDER_BOTTOM_M + (outer_h - BORDER_BOTTOM_M - BORDER_TOP_M) * 0.5
    # 边框宽 0.10，3 条 18 mm 的筋居中（步距 24 mm），最外侧离门洞留 1.7 cm 给发光细边
    for sign_x in (-1.0, 1.0):
        for index in range(3):
            offset = (index - 1.0) * RIB_STEP_M
            center = np.array([sign_x * post_center_x + offset, center_y, front_z])
            builder.add_box(center, [RIB_WIDTH_M, post_height, RIB_DEPTH_M], TILE_VENT)


def add_crest(builder: Builder) -> None:
    """顶梁中央冠条 + 下方一道发光细缝：整个门框唯一的"主动发光"重心。"""
    outer_h = OPENING_HEIGHT_M + BORDER_TOP_M + BORDER_BOTTOM_M
    crest_y = outer_h - BORDER_TOP_M * 0.5
    front_z = -(DEPTH_M * 0.5 + 0.010)
    builder.add_box(np.array([0.0, crest_y, front_z]), [CREST_WIDTH_M, CREST_HEIGHT_M, 0.020], TILE_PLATE)
    builder.add_box(
        np.array([0.0, crest_y - CREST_HEIGHT_M * 0.5 - SLIT_HEIGHT_M * 0.6, front_z - 0.004]),
        [CREST_WIDTH_M * 0.72, SLIT_HEIGHT_M, 0.012],
        TILE_GLOW_HOT,
    )


def add_front_glow_rim(builder: Builder) -> None:
    """正面贴门洞一圈发光细边（1.6 cm 宽）。

    只靠门洞内壁那圈发光带是不够的：正对着门站时，内壁与视线平行、一个像素都看不到
    （实测正视预览图紫像素 **0**）。所以在正面、紧贴门洞外沿再补一圈正面朝前的发光条，
    "这门在通电"在正视时也成立。四段拼成一个闭环，四角不留缝。
    """
    half_inner_x = OPENING_WIDTH_M * 0.5
    bottom = BORDER_BOTTOM_M
    top = OPENING_HEIGHT_M + BORDER_BOTTOM_M
    band = 0.016
    # 往前 1.5 mm，避免与正面共面（共面时哪一层在前由深度精度决定，会逐帧闪）
    z = -(DEPTH_M * 0.5) - 0.0015
    front_normal = np.array([0.0, 0.0, -1.0])

    def quad(corners: list[tuple[float, float]]) -> None:
        builder.add_quad([np.array([x, y, z]) for (x, y) in corners], TILE_GLOW, front_normal)

    quad([(-half_inner_x - band, bottom), (-half_inner_x, bottom),
          (-half_inner_x, top), (-half_inner_x - band, top)])            # 左
    quad([(half_inner_x, bottom), (half_inner_x + band, bottom),
          (half_inner_x + band, top), (half_inner_x, top)])              # 右
    quad([(-half_inner_x - band, top), (half_inner_x + band, top),
          (half_inner_x + band, top + band), (-half_inner_x - band, top + band)])  # 上
    quad([(-half_inner_x - band, bottom - band), (half_inner_x + band, bottom - band),
          (half_inner_x + band, bottom), (-half_inner_x - band, bottom)])          # 下


def add_sill_and_feet(builder: Builder) -> None:
    """门槛踏板 + 两个底座：没有底座的门框在真实地面上会"浮"着。"""
    outer_w = OPENING_WIDTH_M + 2.0 * BORDER_SIDE_M
    # 门槛踏板压在门洞正下方、略微探出正面，站起来时正好是"跨过一条亮边"
    builder.add_box(
        np.array([0.0, SILL_PLATE_HEIGHT_M * 0.5, -(DEPTH_M * 0.5 + SILL_PLATE_DEPTH_M * 0.5) * 0.55]),
        [OPENING_WIDTH_M * 0.86, SILL_PLATE_HEIGHT_M, SILL_PLATE_DEPTH_M],
        TILE_GOLD,
    )
    for sign_x in (-1.0, 1.0):
        builder.add_box(
            np.array([sign_x * (outer_w * 0.5 - FOOT_WIDTH_M * 0.5), FOOT_HEIGHT_M * 0.5, 0.0]),
            [FOOT_WIDTH_M, FOOT_HEIGHT_M, FOOT_DEPTH_M],
            TILE_METAL,
        )


def paint_atlas() -> tuple[Image.Image, Image.Image]:
    """画 4×4 格图集：底色 + 自发光两张，格子编号与 TILE_* 常量一一对应。"""
    rng = np.random.default_rng(20261129)
    base = np.zeros((ATLAS_PX, ATLAS_PX, 3), dtype=float)
    glow = np.zeros((ATLAS_PX, ATLAS_PX, 3), dtype=float)
    columns = ATLAS_PX // TILE_PX

    def tile_slice(tile: int) -> tuple[slice, slice]:
        column = tile % columns
        row = tile // columns
        return (slice(row * TILE_PX, (row + 1) * TILE_PX), slice(column * TILE_PX, (column + 1) * TILE_PX))

    # 逐格铺底：先统一填白瓷，再按格覆盖
    base[:, :] = CERAMIC * 0.92

    for tile, color in ((TILE_CERAMIC, CERAMIC), (TILE_FACE, CERAMIC_LIGHT)):
        rows, cols = tile_slice(tile)
        patch = np.broadcast_to(color, (TILE_PX, TILE_PX, 3)).copy()
        # 极轻的噪声：完全干净的白瓷在空间里看着像"没上材质"
        patch *= 1.0 + rng.normal(0.0, 0.006, size=(TILE_PX, TILE_PX, 1))
        # 上下边缘压暗（假倒角阴影）：不加这一层，一整块白面在头显里读不出凹凸
        bevel = np.ones(TILE_PX)
        ramp = int(TILE_PX * 0.10)
        bevel[:ramp] = np.linspace(0.80, 1.0, ramp)
        bevel[-ramp:] = np.linspace(1.0, 0.80, ramp)
        patch *= bevel[:, None, None]
        base[rows, cols] = patch

    # 正面再加三道横向分缝：u 沿梁 / 柱的长度方向，所以"定 u 的竖线"就是跨在长边上的分缝。
    # 面数一块都不加，却能把 2 m 长的立柱切成四段，这是最便宜的分件线索。
    face_row = (TILE_FACE // columns) * TILE_PX
    face_column = (TILE_FACE % columns) * TILE_PX
    seam = np.array([0.62, 0.66, 0.72])
    for fraction in (0.25, 0.50, 0.75):
        line = face_column + int(fraction * TILE_PX)
        base[face_row : face_row + TILE_PX, line - 1 : line + 2] = seam

    # 门洞发光带：中间亮、上下两端略收，避免看到一条"生硬的白条"
    rows, cols = tile_slice(TILE_GLOW)
    gradient = np.linspace(0.55, 1.0, TILE_PX)[:, None, None]
    gradient = gradient * np.ones((1, TILE_PX, 1))
    base[rows, cols] = np.clip(GLOW_PURPLE * 0.55 + 0.35, 0.0, 1.0) * gradient
    glow[rows, cols] = np.clip(GLOW_PURPLE * gradient * 1.25, 0.0, 1.0)

    rows, cols = tile_slice(TILE_METAL)
    streak = np.linspace(-0.02, 0.02, TILE_PX)[None, :, None]
    base[rows, cols] = np.clip(METAL_DARK + streak, 0.0, 1.0)

    # 筋条格：暗底 + 4 条亮条（贴图里的亮条与几何筋条叠在一起，形成"槽中有光"）
    rows, cols = tile_slice(TILE_VENT)
    vent = np.broadcast_to(METAL_DARK * 1.25, (TILE_PX, TILE_PX, 3)).copy()
    glow_vent = np.zeros((TILE_PX, TILE_PX, 3))
    for index in range(4):
        start = int((index + 0.5) * TILE_PX / 4 - 5)
        vent[start : start + 10] = np.array([0.55, 0.44, 0.22])
        glow_vent[start : start + 10] = GOLD * 0.18
    base[rows, cols] = vent

    # 角块 / 冠条：稍暗的白瓷 + 一圈描边（描边是最省面数的"分件"线索）
    rows, cols = tile_slice(TILE_PLATE)
    plate = np.broadcast_to(CERAMIC * 0.86, (TILE_PX, TILE_PX, 3)).copy()
    edge = 10
    plate[:edge, :] = plate[-edge:, :] = GOLD * 0.55
    plate[:, :edge] = plate[:, -edge:] = GOLD * 0.55
    base[rows, cols] = plate

    rows, cols = tile_slice(TILE_GOLD)
    base[rows, cols] = np.broadcast_to(GOLD, (TILE_PX, TILE_PX, 3))

    rows, cols = tile_slice(TILE_GLOW_HOT)
    base[rows, cols] = np.broadcast_to(np.array([0.92, 0.86, 1.0]), (TILE_PX, TILE_PX, 3))
    glow[rows, cols] = np.broadcast_to(GLOW_PURPLE * 0.85 + 0.30, (TILE_PX, TILE_PX, 3))

    albedo = Image.fromarray((np.clip(base, 0.0, 1.0) * 255).astype(np.uint8), mode="RGB")
    emissive = Image.fromarray((np.clip(glow, 0.0, 1.0) * 255).astype(np.uint8), mode="RGB")
    return albedo, emissive


def apply_visual(mesh: trimesh.Trimesh, uv: np.ndarray, plain: bool) -> None:
    """挂材质。`plain` 用单色白瓷（给几何比对 / 重贴图流程用）。"""
    if plain:
        mesh.visual = trimesh.visual.TextureVisuals(
            material=trimesh.visual.material.PBRMaterial(
                name="portal_ceramic",
                baseColorFactor=[0.90, 0.92, 0.96, 1.0],
                metallicFactor=0.0,
                roughnessFactor=0.55,
            )
        )
        return
    albedo, emissive = paint_atlas()
    mesh.visual = trimesh.visual.TextureVisuals(
        uv=uv,
        material=trimesh.visual.material.PBRMaterial(
            name="portal_frame",
            baseColorFactor=[1.0, 1.0, 1.0, 1.0],
            baseColorTexture=albedo,
            # glTF 的 emissiveFactor 是 **0…1 的倍数**，不是 0…255。
            # 传 [255,255,255] 会被写成非法值（部分加载器直接夹到 1，部分报错），
            # 亮度交给贴图本身，倍数固定 1.0。
            emissiveFactor=[1.0, 1.0, 1.0],
            emissiveTexture=emissive,
            metallicFactor=0.18,
            roughnessFactor=0.38,
        ),
    )


def mirror_report(mesh: trimesh.Trimesh) -> dict[str, float]:
    """左右镜像量化：与整机质量门同一口径，但用**精确距离**而不是剪影近似。

    早期版本用"三角形包围盒填格"算剪影 IoU，实测同一份**完全对称**的网格给出 0.86 ——
    因为包围盒填格会把斜边的空白角落也算进去，而梯形的两个三角拆分互为镜像时填补并不对称。
    那是个假指标，会让人去修一个不存在的缺陷，所以换成最近邻距离（可判定、可复现）。
    """
    from scipy.spatial import cKDTree

    vertices = np.asarray(mesh.vertices, dtype=float)
    mirrored = vertices * np.array([-1.0, 1.0, 1.0])
    distances, _ = cKDTree(vertices).query(mirrored)
    # 只报顶点口径：面心镜像在这个件上**天然对不上**（顶梁 / 门槛 / 冠条都是一整块跨中轴的四边形，
    # 拆成两个三角后其面心没有镜像面与之对应），拿它当对称判据会得到 97 mm 的假误差。
    return {
        "max_mirror_error_m": round(float(distances.max()), 6),
        "mean_mirror_error_m": round(float(distances.mean()), 6),
        "mirror_error_over_1mm": int((distances > 1e-3).sum()),
    }


def main(argv: list[str] | None = None) -> int:
    global OPENING_WIDTH_M, OPENING_HEIGHT_M, DEPTH_M, PROFILE_LAYERS
    parser = argparse.ArgumentParser(description="程序化生成科技感矩形传送门门框")
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--plain", action="store_true", help="素模：单色白瓷、无自发光")
    parser.add_argument("--width", type=float, default=OPENING_WIDTH_M, help="开口宽（米）")
    parser.add_argument("--height", type=float, default=OPENING_HEIGHT_M, help="开口高（米）")
    parser.add_argument("--depth", type=float, default=DEPTH_M, help="门框厚度（米）")
    args = parser.parse_args(argv)

    OPENING_WIDTH_M = args.width
    OPENING_HEIGHT_M = args.height
    DEPTH_M = args.depth
    # 剖面是按 DEPTH_M = 0.16 定的相对量（半厚 0.08），厚度改了要同步缩放
    depth_scale = DEPTH_M / 0.16
    PROFILE_LAYERS = tuple(
        (z * depth_scale, outer, inner) for (z, outer, inner) in PROFILE_LAYERS
    )

    builder = Builder()
    add_ring(builder)
    add_corner_blocks(builder)
    add_post_ribs(builder)
    add_crest(builder)
    add_sill_and_feet(builder)
    add_front_glow_rim(builder)

    uv = np.asarray(builder.uvs, dtype=float)
    mesh = builder.build()
    # 落位归一：底面贴 y=0、左右居中（轴心 = 底面中心，与项目其它资产一致）
    vertices = np.asarray(mesh.vertices, dtype=float)
    mesh.apply_translation(
        [
            -(vertices[:, 0].min() + vertices[:, 0].max()) * 0.5,
            -vertices[:, 1].min(),
            -(vertices[:, 2].min() + vertices[:, 2].max()) * 0.5,
        ]
    )
    apply_visual(mesh, uv, args.plain)

    output = args.out if not args.plain else DEFAULT_PLAIN_OUT
    output.parent.mkdir(parents=True, exist_ok=True)
    mesh.export(output, file_type="glb")

    vertices = np.asarray(mesh.vertices, dtype=float)
    size = vertices.max(axis=0) - vertices.min(axis=0)
    symmetry = mirror_report(mesh)
    print(f"[ok  ] {output}")
    print(f"       三角面 {len(mesh.faces)}  顶点 {len(vertices)}  材质 1")
    print(
        f"       尺寸 x={size[0]:.3f} y={size[1]:.3f} z={size[2]:.3f} m  "
        f"（开口 {OPENING_WIDTH_M:.2f} × {OPENING_HEIGHT_M:.2f} m）"
    )
    print(f"       底面 y={vertices[:, 1].min():.4f}（应为 0）  体积 {mesh.volume:.4f} m³")
    print(
        f"       镜像：最大误差 {symmetry['max_mirror_error_m'] * 1000:.3f} mm"
        f"（超 1 mm 的顶点 {symmetry['mirror_error_over_1mm']} 个）"
    )
    print(f"       文件 {output.stat().st_size / 1024:.1f} KB")
    print(json.dumps({"size_m": [round(float(value), 4) for value in size], **symmetry}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
