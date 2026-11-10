"""程序化生成设置平板的壳体 GLB（银色金属机身 + 黑屏玻璃 + 背面葡萄徽记）。

## 为什么不是 AI 生成

对照实测：Tripo 生成的平板模型（`tools/tripo3d/out/tablet/shell/`）是**圆角枕头形**，
曲面从距边缘 5 cm 处就开始下陷，UV 被切成 **572 个碎片岛**（正面的 2036 个三角面分布在
311 个岛里），而且只有 albedo、没有金属粗糙度贴图。后果：

- 徽记按 UV 画上去会被切成碎屑（实测红像素只占贴图的 0.2%，肉眼完全看不出图案）；
- 正面的黑屏被邻岛的银白纹素打断约 18%；
- 平板是**纯矩形板**，AI 在硬边几何上没有优势，反而引入了无法修的形状误差。

所以壳体改成程序化生成：尺寸、倒角、UV、材质都是可复现的常数。

## 与游戏代码的对应关系

尺寸全部对齐 `app/src/main/java/com/spacetraveler/tablet/SettingsTablet.kt`：
面板 760 × 520 dp（1 dp = 0.8 mm）→ 屏幕 0.608 × 0.416 m，四周 8 mm 边框 → 板 0.624 × 0.432 m，
厚 12 mm。**改动那边任何一个常数都要同步这里**，否则屏幕会跑出边框。

坐标系（与 `SettingsTablet.kt` 的约定一致）：
- 原点 = 包围盒几何中心；
- 局部 **+Z 朝向玩家**（面板挂在 +Z 一侧），前面板平面 z = +T/2，背面 z = −T/2；
- 单位米。

用法：
    python tools/tablet/build_tablet_shell.py
    python tools/tablet/build_tablet_shell.py --output app/src/main/assets/tablet/tablet_shell.glb
"""

from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np

from gltf_build import (
    ARRAY_BUFFER,
    FLOAT,
    WRAP_CLAMP,
    GltfBuilder,
)
from tablet_emblem import build_emblem_texture, save_preview

# ---------- 尺寸（米）—— 与 SettingsTablet.kt 一一对应 ----------

# 板全尺寸：屏幕 0.608 × 0.416 + 每边 8 mm 边框
BODY_WIDTH_M = 0.624
BODY_HEIGHT_M = 0.432

# 整车厚度（米）——**含**徽记贴片的偏移，等于 `SettingsTablet` 里的 12 mm
TOTAL_THICKNESS_M = 0.012

# 屏幕尺寸：760 / 520 dp × 0.8 mm/dp。
# 这里只用来做自检与文档说明，**不生成任何几何** —— 见下面「正面为什么不画黑屏」。
SCREEN_WIDTH_M = 0.608
SCREEN_HEIGHT_M = 0.416

# 圆角半径：与 `BACKPLATE_CORNER_RADIUS_M` 一致，8 mm
CORNER_RADIUS_M = 0.008

# 机身棱边倒角：0.6 mm × 45°。实测 0（纯直角）在 PBR 金属下几乎看不到轮廓光，
# 0.6 mm 刚好能沿边拉出一条细高光，又不会让板看起来"圆润"。
CHAMFER_M = 0.0006

# 圆角弧的分段数：8 段 → 最坏弦高 = r(1-cos(π/32)) ≈ 0.0004 m，肉眼看不出多边形
CORNER_SEGMENTS = 8

# 背面徽记的相对偏移（米）：0.15 mm，用来躲开与背面的共面深度抖动
EMBLEM_OFFSET_M = 0.00015

# 机身材质本体的厚度：从总厚度里扣掉徽记偏移，保证包围盒正好是 12.0 mm
BODY_THICKNESS_M = TOTAL_THICKNESS_M - EMBLEM_OFFSET_M

# 徽记四边形边长（米）：0.14 m 约为板高的 1/3，接近真机背标比例
EMBLEM_SIZE_M = 0.14

# ---------- 正面为什么不画黑屏 ----------
#
# 平板正面 100% 被 Compose 面板（`AttachmentPanel`，760 × 520 dp）盖住，而面板的
# 所有页面底色都是不透明的 `TabletColors.appBackground`（#10151F），黑屏区域
# 在游戏里**一次都不会被看见**。
#
# 曾经做过一块独立的黑屏面片（自己的材质 + 自己的圆角 + 0.1 mm 偏移），代价是
# 多一个图元、多一个材质、多一处与面板的深度关系要对准；收益为零。现在正面对着
# Compose 面板的就是机身的金属面，面板四周露出 8 mm 银色边框，
# 观感与真机（银色机身 + 黑屏玻璃）一致，但代码与资产生成里没有任何"屏幕"概念。
#
# 若将来出现半透明页面，需要一块不透明背衬时再加回一张 2 三角面的黑色四边形
# （照抄 `build_emblem_quad` 的写法，换成黑色材质、朝向 +Z 即可）。


# 银白阳极氧化铝的 F0（sRGB 0–1）。0.84/0.86/0.90 略偏冷，配合 PMREM 环境会更"金属"
BODY_BASE_COLOR = (0.84, 0.86, 0.90, 1.0)

# 金属度 **0.35**：平台的 Stage 里没有可用的 IBL（只有一路平行光 + 环境光估计），
# 金属度越高、漫反射越少，板子就越暗。0.7 时在模拟器里整块板偏黑，
# 0.35 既保留一半漫反射（银白读得出来），又能在边棱倒角上看到高光。
BODY_METALLIC = 0.35

# 粗糙度 0.32：介于镜面（0.05）与磨砂（0.6）之间，能映出光但不糊成一团
BODY_ROUGHNESS = 0.32

# 徽记红色：颜色完全由 albedo 提供，**不要**加金属度 ——
# 纯金属只能靠环境反射出颜色，没有 IBL 时红色会整个丢掉（渲成一块黑）。
EMBLEM_METALLIC = 0.0
EMBLEM_ROUGHNESS = 0.45


def rounded_rect_outline(half_w: float, half_h: float, radius: float, segments: int) -> np.ndarray:
    """生成圆角矩形的轮廓点（逆时针，CCW，从右上方开始）。

    @param half_w 半宽（米）
    @param half_h 半高（米）
    @param radius 圆角半径（米）；必须 ≤ min(half_w, half_h)
    @param segments 每个圆角的分段数
    @return (N, 2) 点列，按 CCW 排列；直线段由相邻圆角端点的连线自动形成
    """
    radius = min(radius, half_w, half_h)
    corners = [
        (half_w - radius, half_h - radius, 0.0),  # 右上
        (-(half_w - radius), half_h - radius, 90.0),  # 左上
        (-(half_w - radius), -(half_h - radius), 180.0),  # 左下
        (half_w - radius, -(half_h - radius), 270.0),  # 右下
    ]
    points = []
    for center_x, center_y, start_degree in corners:
        for step in range(segments):
            angle = np.radians(start_degree + 90.0 * step / segments)
            points.append((center_x + radius * np.cos(angle), center_y + radius * np.sin(angle)))
    return np.array(points, dtype=np.float64)


def outline_normals(outline: np.ndarray, half_w: float, half_h: float, radius: float) -> np.ndarray:
    """由轮廓点求外法线（2D）。

    做法：找每个点所属的圆角圆心（离哪个圆心距离最近就归它），
    法线 = 点 − 圆心 归一化。这样圆弧上是精确法线、直边上是同一个方向上的多个相同法线，
    车身侧壁的平滑着色就自动正确（不需要按边分面）。
    """
    radius = min(radius, half_w, half_h)
    centers = np.array(
        [
            (half_w - radius, half_h - radius),
            (-(half_w - radius), half_h - radius),
            (-(half_w - radius), -(half_h - radius)),
            (half_w - radius, -(half_h - radius)),
        ]
    )
    distances = np.linalg.norm(outline[:, None, :] - centers[None, :, :], axis=2)
    chosen = centers[np.argmin(distances, axis=1)]
    normals = outline - chosen
    norms = np.linalg.norm(normals, axis=1, keepdims=True)
    return normals / np.maximum(norms, 1e-12)


class MeshAccumulator:
    """把多个面片攒成一份 (positions, normals, indices)，方便一次性交给 glTF 写出器。

    每一块面片都**自己带顶点**（不复用相邻面片的顶点）：平板的外壳是硬边结构，
    共享顶点会让倒角与平面之间被平滑着色拉出"圆润"的假象。
    """

    def __init__(self) -> None:
        self.positions: list[np.ndarray] = []
        self.normals: list[np.ndarray] = []
        self.indices: list[int] = []
        self.uvs: list[np.ndarray] = []
        self._count = 0
        self._has_uv = False

    def add(
        self,
        positions: np.ndarray,
        normals: np.ndarray,
        triangles: list[tuple[int, int, int]],
        uvs: np.ndarray | None = None,
    ) -> None:
        """加入一块面片：`triangles` 里的下标是**局部**下标，内部会加上偏移。"""
        positions = np.asarray(positions, dtype=np.float64)
        normals = np.asarray(normals, dtype=np.float64)
        self.positions.append(positions)
        self.normals.append(normals)
        if uvs is not None:
            self._has_uv = True
            self.uvs.append(np.asarray(uvs, dtype=np.float64))
        for triangle in triangles:
            self.indices.extend(int(index) + self._count for index in triangle)
        self._count += len(positions)

    def build(self) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray | None]:
        """拼成最终数组。返回 (positions, normals, indices, uvs)，无 UV 时 uvs 为 None。"""
        positions = np.concatenate(self.positions, axis=0)
        normals = np.concatenate(self.normals, axis=0)
        indices = np.array(self.indices, dtype=np.int64)
        uvs = None
        if self._has_uv:
            uvs = np.concatenate(self.uvs, axis=0)
        return positions, normals, indices, uvs


def add_quad(
    accumulator: MeshAccumulator,
    corners: list[tuple[np.ndarray, np.ndarray]],
    want_normal: np.ndarray,
) -> None:
    """加一个四边形。`corners` 每项是 (位置, 法线)，顺序按环排。

    自动校正绕序：让几何法线与 `want_normal` 同向。
    为什么要自动：绕序错了在不少引擎里会整片被背面剔除，而"看不见"比"颜色不对"更难查。
    """
    positions = np.array([corner[0] for corner in corners])
    normals = np.array([corner[1] for corner in corners])
    edge1 = positions[1] - positions[0]
    edge2 = positions[2] - positions[0]
    geometric = np.cross(edge1, edge2)
    triangles = [(0, 1, 2), (0, 2, 3)]
    if float(np.dot(geometric, want_normal)) < 0.0:
        triangles = [(0, 2, 1), (0, 3, 2)]
    accumulator.add(positions, normals, triangles)


def build_body() -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """生成机身：正面 + 背面 + 前后倒角 + 侧壁。返回 (positions, normals, indices)。"""
    half_w = BODY_WIDTH_M * 0.5
    half_h = BODY_HEIGHT_M * 0.5
    half_t = BODY_THICKNESS_M * 0.5

    main_outline = rounded_rect_outline(half_w, half_h, CORNER_RADIUS_M, CORNER_SEGMENTS)
    main_normals = outline_normals(main_outline, half_w, half_h, CORNER_RADIUS_M)

    # 前后大面往里缩一个倒角宽度，圆角半径同步缩小（圆角矩形的等距内缩就是半径减小）
    inset_outline = rounded_rect_outline(
        half_w - CHAMFER_M, half_h - CHAMFER_M, CORNER_RADIUS_M - CHAMFER_M, CORNER_SEGMENTS
    )
    inset_normals = outline_normals(
        inset_outline, half_w - CHAMFER_M, half_h - CHAMFER_M, CORNER_RADIUS_M - CHAMFER_M
    )

    accumulator = MeshAccumulator()

    # 1) 正面 + 背面：凸多边形，从中心做三角扇即可（圆角矩形是凸的，扇三角化一定合法）
    for sign in (+1, -1):
        z = sign * half_t
        ring = inset_outline if sign > 0 else inset_outline[::-1]
        positions = np.vstack([np.array([[0.0, 0.0, z]]), np.column_stack([ring, np.full(len(ring), z)])])
        normals = np.vstack([np.array([[0.0, 0.0, sign]]), np.column_stack([np.zeros((len(ring), 2)), np.full(len(ring), float(sign))])])
        triangles = [(0, index + 1, (index + 1) % len(ring) + 1) for index in range(len(ring))]
        accumulator.add(positions, normals, triangles)

    # 2) 前后倒角与侧壁：两圈轮廓之间做四边形带
    for sign in (+1, -1):
        z_face = sign * half_t
        z_shoulder = sign * (half_t - CHAMFER_M)
        count = len(main_outline)
        for index in range(count):
            nxt = (index + 1) % count
            # 倒角：内圈（大面平面）→ 外圈（侧壁起点）
            chamfer_normal = np.array(
                [main_normals[index][0], main_normals[index][1], float(sign)]
            )
            chamfer_normal = chamfer_normal / np.linalg.norm(chamfer_normal)
            add_quad(
                accumulator,
                [
                    (np.array([inset_outline[index][0], inset_outline[index][1], z_face]), chamfer_normal),
                    (np.array([inset_outline[nxt][0], inset_outline[nxt][1], z_face]), chamfer_normal),
                    (np.array([main_outline[nxt][0], main_outline[nxt][1], z_shoulder]), chamfer_normal),
                    (np.array([main_outline[index][0], main_outline[index][1], z_shoulder]), chamfer_normal),
                ],
                chamfer_normal,
            )
            # 侧壁：只加一次（由 +1 那一轮负责），法线在 XY 平面内、沿轮廓平滑
            if sign > 0:
                add_quad(
                    accumulator,
                    [
                        (np.array([main_outline[index][0], main_outline[index][1], z_shoulder]), np.append(main_normals[index], 0.0)),
                        (np.array([main_outline[nxt][0], main_outline[nxt][1], z_shoulder]), np.append(main_normals[nxt], 0.0)),
                        (np.array([main_outline[nxt][0], main_outline[nxt][1], -z_shoulder]), np.append(main_normals[nxt], 0.0)),
                        (np.array([main_outline[index][0], main_outline[index][1], -z_shoulder]), np.append(main_normals[index], 0.0)),
                    ],
                    np.append(main_normals[index], 0.0),
                )

    return accumulator.build()[:3]


def build_emblem_quad() -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """生成背面徽记面片（朝向 −Z）。

    UV 与朝向的对应关系：从**背面**看（相机在 −Z），世界的 −X 在观察者右手边，
    所以贴图的 u=1 必须落在 x=−EMBLEM_SIZE/2 一侧，否则图案会左右镜像。
    """
    half = EMBLEM_SIZE_M * 0.5
    z = -BODY_THICKNESS_M * 0.5 - EMBLEM_OFFSET_M
    # 顶点顺序：左上(u0v0) 右上(u1v0) 右下(u1v1) 左下(u0v1)
    positions = np.array(
        [
            [+half, +half, z],  # 世界 +X 在背面视角里是左侧 → u=0
            [-half, +half, z],
            [-half, -half, z],
            [+half, -half, z],
        ]
    )
    uvs = np.array([[0.0, 0.0], [1.0, 0.0], [1.0, 1.0], [0.0, 1.0]])
    normals = np.tile(np.array([[0.0, 0.0, -1.0]]), (4, 1))
    accumulator = MeshAccumulator()
    # 绕序必须是**从背面看逆时针**，否则几何法线朝 +Z，被背面剔除后徽记会整个消失
    # （实测校验：`np.cross` 出来的几何法线必须与法线属性同向，脚本里有断言）
    accumulator.add(positions, normals, [(0, 2, 1), (0, 3, 2)], uvs)
    built_positions, built_normals, built_indices, built_uvs = accumulator.build()
    return built_positions, built_normals, built_indices, built_uvs


def build_materials(builder: GltfBuilder) -> dict[str, int]:
    """登记两个材质，返回 {"body" / "emblem"} → 材质下标。"""
    body = builder.add_material(
        {
            "name": "TabletSilverMetal",
            "pbrMetallicRoughness": {
                "baseColorFactor": list(BODY_BASE_COLOR),
                "metallicFactor": BODY_METALLIC,
                "roughnessFactor": BODY_ROUGHNESS,
            },
            "doubleSided": False,
        }
    )
    emblem_texture = build_emblem_texture()
    sampler = builder.add_sampler(wrap_x=WRAP_CLAMP, wrap_y=WRAP_CLAMP)
    image = builder.add_image(emblem_texture, lossless=True)
    texture = builder.add_texture(image, sampler)
    emblem = builder.add_material(
        {
            "name": "TabletEmblemRedMetal",
            "pbrMetallicRoughness": {
                "baseColorTexture": {"index": texture},
                # 金属度 **0**：glTF 里不写就是 1.0（纯金属），而纯金属只能靠环境反射出颜色。
                # 舞台里没有可用的 IBL，纯金属面会渲成一块黑 —— 徽记的红色会整个丢掉。
                # 所以这里让颜色完全由 albedo 提供，只留一点高光（roughness 0.45）。
                "metallicFactor": EMBLEM_METALLIC,
                "roughnessFactor": EMBLEM_ROUGHNESS,
            },
            # **MASK 而不是 BLEND**：MASK（alpha test）不依赖透明排序，渲染是确定的；
            # BLEND 面片在没有良好排序的引擎里可能整块不出现。徽记只有 0.14 m，
            # 贴图按 2× 超采样生成，1 bit alpha 的硬边在正常观看距离上几乎看不出来。
            "alphaMode": "MASK",
            "alphaCutoff": 0.35,
            "doubleSided": False,
        }
    )
    return {"body": body, "emblem": emblem}


def verify_primitive(
    label: str, positions: np.ndarray, normals: np.ndarray, indices: np.ndarray
) -> None:
    """校验绕序与法线一致（不一致的图元在真实引擎里会被背面剔除，表现是"整块消失"）。

    判据：每个三角面的几何法线（三点叉积）与三顶点法线的均值同向。
    单纯"看起来能渲染"不够 —— 三.js 查看器默认双面材质，会把这类错误藏起来，
    等到进 PICO 才发现，所以这里用断言卡住。
    """
    triangles = np.asarray(positions)[np.asarray(indices).reshape(-1, 3)]
    geometric = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
    lengths = np.linalg.norm(geometric, axis=1, keepdims=True)
    if np.any(lengths < 1e-12):
        raise SystemExit(f"[校验失败] {label}：存在退化三角形（三点共线）")
    geometric = geometric / lengths
    average = np.asarray(normals)[np.asarray(indices).reshape(-1, 3)].mean(axis=1)
    average = average / np.maximum(np.linalg.norm(average, axis=1, keepdims=True), 1e-12)
    agreement = np.einsum("ij,ij->i", geometric, average)
    bad = int((agreement <= 0.5).sum())
    if bad:
        raise SystemExit(f"[校验失败] {label}：{bad} 个三角面的绕序与法线反向")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="程序化生成设置平板壳体 GLB")
    default_output = Path(__file__).resolve().parent / "out" / "tablet_shell.glb"
    parser.add_argument("--output", type=Path, default=default_output, help="输出 .glb 路径")
    parser.add_argument(
        "--preview",
        type=Path,
        default=None,
        help="额外输出一张徽记贴图预览（铺在深灰底上，方便人工检查图案）",
    )
    args = parser.parse_args(argv)

    builder = GltfBuilder()
    materials = build_materials(builder)

    body_positions, body_normals, body_indices = build_body()
    builder.add_primitive(body_positions, body_normals, body_indices, materials["body"])
    verify_primitive("机身", body_positions, body_normals, body_indices)

    emblem_positions, emblem_normals, emblem_indices, emblem_uvs = build_emblem_quad()
    builder.add_primitive(
        emblem_positions, emblem_normals, emblem_indices, materials["emblem"], uvs=emblem_uvs
    )
    verify_primitive("葡萄徽记", emblem_positions, emblem_normals, emblem_indices)


    output = args.output if args.output.is_absolute() else (Path.cwd() / args.output)
    builder.write(output)

    triangle_count = (len(body_indices) + len(emblem_indices)) // 3
    size_kb = output.stat().st_size / 1024.0
    print(f"尺寸：{BODY_WIDTH_M:.3f} x {BODY_HEIGHT_M:.3f} x {TOTAL_THICKNESS_M:.3f} m")
    print(f"三角面：{triangle_count}（机身 {len(body_indices) // 3} / 徽记 2）")
    print(f"写出：{output}（{size_kb:.1f} KB）")

    if args.preview is not None:
        save_preview(build_emblem_texture(), args.preview)
        print(f"徽记预览：{args.preview}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
