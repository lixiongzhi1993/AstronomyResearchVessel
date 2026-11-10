"""把 Tripo 生成的「银白平板」重新装成可直接替换游戏内平板背板的资产。

## 为什么需要这一步（不是手改网格图省事）

游戏内的平板背板有**硬尺寸**（见 `app/src/main/java/com/spacetraveler/tablet/SettingsTablet.kt`）：

| 量 | 值 | 来源 |
| --- | --- | --- |
| 屏幕 | 0.608 × 0.416 m（760 × 520 dp × 0.8 mm） | `SETTINGS_TABLET_WIDTH_DP` / `HEIGHT_DP` |
| 边框 | 8 mm（四边等宽） | `BEZEL_WIDTH_M` |
| 整机 | 0.624 × 0.432 × 0.012 m | `BACKPLATE_SIZE_M` |

Tripo 文生模型的形体是「像平板」，但**尺寸与比例不受控**：2026-11-08 实测四个候选的
长宽比在 1.06–1.81 之间、厚度占宽度 12%–56%，没有一次落在 1.444:1 / 1.9%。所以这里做两件事：

1. **几何归位**：按面积加权法线张量找出板面法线，把模型旋到「+X 宽、+Y 高、+Z 朝外」，
   再按三个方向非均匀缩放到精确尺寸（0.624 × 0.432 × 0.012）。UV 不动，所以贴图会
   在两个板面方向上被拉伸 —— 机身是纯磨砂金属，拉伸不可见；logo 与黑屏是**缩放之后**
   才画上去的，所以它们不会被拉歪。
2. **补两处贴图**（Tripo 画不准、且必须精确的部分）：
   - 正面：8 mm 边框以内的黑屏（关机态）。它会被 Compose 面板整块盖住，只剩边框可见，
     但模型单独看时必须是「关机黑屏」；
   - 背面：一枚红色「被咬了一口的葡萄」徽记，按世界坐标（而非 UV）投影到背面，
     因此圆是圆、比例正确。

## 坐标系与朝向（导入侧要用的全部信息）

- 单位：米；模型**已经就是真实尺寸**，导入时 `scale = 1.0`
- 轴心：包围盒**几何中心**（不是底部中心）—— 与现有背板
  `MeshResource.createBox(半尺寸)` 的中心轴心一致，替换时不用改位置
- 本地轴：**+X 向右（宽）**、**+Y 向上（高）**、**+Z 朝外（屏幕一侧）**
- 屏幕面在 `z = +0.006 m`；面板按 `PANEL_SURFACE_OFFSET_M = 0.007 m` 贴上去仍成立

## 用法

    python tools/tripo3d/refit_tablet_shell.py ^
      --input tools/tripo3d/out/tablet/shell/v1.glb ^
      --output tools/tripo3d/out/tablet/shell/v2.glb ^
      --asset-id tablet/shell/v2 --derived-from tablet/shell/v1
"""

from __future__ import annotations

import argparse
import sys
from datetime import datetime, timezone
from io import BytesIO
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

TOOL_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOL_DIR))

import glb_io  # noqa: E402  共用 GLB 读写底座
import glb_texture  # noqa: E402  只换图片字节的实现（会逐 accessor 校验几何）
import tripo  # noqa: E402  复用 manifest 读写
import validate_glb  # noqa: E402

# ---------------------------------------------------------------- 目标尺寸（米）
# 全部来自 SettingsTablet.kt 的实测值，改面板 dp 尺寸时这里必须同步改。
TARGET_WIDTH_M = 0.624
TARGET_HEIGHT_M = 0.432
TARGET_THICKNESS_M = 0.012
BEZEL_WIDTH_M = 0.008
SCREEN_WIDTH_M = 0.608
SCREEN_HEIGHT_M = 0.416

# 背面徽记：宽 12 cm、居中。太小在 2048 贴图上只有几十像素，太大就不像 logo。
EMBLEM_WIDTH_M = 0.120
EMBLEM_HEIGHT_M = 0.135

# 徽记画在世界坐标上的分辨率（像素/米）。4096 时 12 cm 的徽记约 490 px，
# 再叠 4× 超采样，边缘在 2048 贴图上仍然干净。
EMBLEM_PIXELS_PER_M = 4096
EMBLEM_SUPERSAMPLE = 4

# 判「属于正面 / 背面」的法线阈值：0.9 ≈ 与 +Z / −Z 夹角 25° 以内。
# 侧壁（法线几乎水平）与倒角过渡区都会被排除，避免把黑屏画到侧面去。
FACE_NORMAL_MIN = 0.9

SCREEN_COLOR = (5, 6, 10)  # 关机黑屏：纯黑略偏蓝，避免贴图压缩后发灰
EMBLEM_RED = (176, 22, 42)
EMBLEM_RED_DARK = (128, 14, 30)

# 葡萄簇的圆：单位米，相对徽记中心。半径按 12 cm 宽的簇排布。
GRAPE_RADIUS_M = 0.0225
GRAPE_CENTERS_M = (
    (-0.042, 0.030), (0.000, 0.036), (0.042, 0.030),
    (-0.021, -0.006), (0.021, -0.006),
    (0.000, -0.044),
)
STEM_TOP_M = (0.0, 0.078)
STEM_HALF_WIDTH_M = 0.0045
BITE_CENTER_M = (0.062, 0.050)
BITE_RADIUS_M = 0.040


def _accessor_dtype(doc: dict, accessor_index: int) -> np.dtype:
    """取 accessor 的 numpy dtype —— 原地写回时必须用原始类型，不能假设 float32。"""
    component = doc["accessors"][accessor_index]["componentType"]
    mapping = {
        5120: np.int8,
        5121: np.uint8,
        5122: np.int16,
        5123: np.uint16,
        5125: np.uint32,
        5126: np.float32,
    }
    return np.dtype(mapping[component])


def load_arrays(path: Path):
    """读出文档、二进制与全部图元的 (POSITION, NORMAL, TEXCOORD_0, indices)。"""
    doc, binary = glb_io.read_glb(path)
    prims = []
    for prim in glb_io.mesh_primitives(doc):
        positions, offset, count = glb_io.accessor_view(doc, binary, prim["attributes"]["POSITION"])
        normals, normal_offset, normal_count = glb_io.accessor_view(
            doc, binary, prim["attributes"]["NORMAL"]
        )
        uvs, _, _ = glb_io.accessor_view(doc, binary, prim["attributes"]["TEXCOORD_0"])
        indices = glb_io.indices_of(doc, binary, prim).reshape(-1, 3)
        prims.append(
            {
                "positions": np.asarray(positions, dtype=np.float64).reshape(-1, 3),
                "position_offset": offset,
                "position_dtype": _accessor_dtype(doc, prim["attributes"]["POSITION"]),
                "normals": np.asarray(normals, dtype=np.float64).reshape(-1, 3),
                "normal_offset": normal_offset,
                "normal_dtype": _accessor_dtype(doc, prim["attributes"]["NORMAL"]),
                "uvs": np.asarray(uvs, dtype=np.float64).reshape(-1, 2),
                "indices": indices,
                "position_accessor": prim["attributes"]["POSITION"],
            }
        )
    return doc, binary, prims


def plate_frame(points: np.ndarray, triangles: np.ndarray):
    """求「板面法线 + 面内最长轴」，返回 (法线, 长轴, 中轴) 与三个方向的跨度。

    用**面积加权法线张量** M = Σ A·n·nᵀ：最小特征向量就是板面法线。
    为什么不用包围盒：Tripo 出来的模型常常是斜着摆的，包围盒的「最扁的那一轴」
    并不等于厚度方向（实测有一个候选厚度落在体对角线上）。
    """
    edge1 = triangles[:, 1] - triangles[:, 0]
    edge2 = triangles[:, 2] - triangles[:, 0]
    cross = np.cross(edge1, edge2)
    areas = 0.5 * np.linalg.norm(cross, axis=1)
    keep = areas > 1e-12
    normals = cross[keep] / (2.0 * areas[keep])[:, None]
    tensor = (normals * areas[keep][:, None]).T @ normals
    values, vectors = np.linalg.eigh(tensor)
    # 板面法线 = **最大**特征向量：平板的两大面法线都朝 ±n，法线能量集中在 n 上；
    # 另一组小的特征值对应面内的两个方向（那里只有很薄的侧壁贡献法线能量）。
    plate_normal = vectors[:, int(np.argmax(values))]

    in_plane = points - np.outer(points @ plate_normal, plate_normal)
    centered = in_plane - in_plane.mean(axis=0)
    covariance = centered.T @ centered / len(centered)
    plane_values, plane_vectors = np.linalg.eigh(covariance)
    order = np.argsort(plane_values)[::-1]
    long_axis = plane_vectors[:, order[0]]
    # 长轴必须与法线正交（数值上再正交化一次，避免出右手系之外的剪切）
    long_axis = long_axis - plate_normal * float(long_axis @ plate_normal)
    long_axis /= np.linalg.norm(long_axis)
    mid_axis = np.cross(plate_normal, long_axis)
    mid_axis /= np.linalg.norm(mid_axis)
    return plate_normal, long_axis, mid_axis


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="把 Tripo 平板候选归位成精确尺寸并补黑屏 / 徽记")
    parser.add_argument("--input", required=True, help="Tripo 产出的 .glb")
    parser.add_argument("--output", required=True, help="写出的 .glb")
    parser.add_argument("--asset-id", help="写入 manifest 的 id（如 tablet/shell/v2）；不给就只写文件")
    parser.add_argument("--derived-from", default="tablet/shell/v1", help="manifest 里的母资产 id")
    parser.add_argument("--manifest", default=str(TOOL_DIR / "manifest.json"))
    parser.add_argument("--tags", default="tablet,ui,device")
    parser.add_argument(
        "--texture-size",
        type=int,
        default=1024,
        help="写出贴图的边长（项目预算 1024；2048 只适合临时比对）",
    )
    parser.add_argument("--texture-quality", type=int, default=92, help="JPEG 质量（85–95 够用）")
    args = parser.parse_args(argv)

    source = Path(args.input).resolve()
    target = Path(args.output).resolve()

    doc, binary, prims = load_arrays(source)
    all_positions = np.concatenate([prim["positions"] for prim in prims], axis=0)
    all_triangles = np.concatenate(
        [prim["positions"][prim["indices"].reshape(-1)].reshape(-1, 3, 3) for prim in prims], axis=0
    )
    plate_normal, long_axis, mid_axis = plate_frame(all_positions, all_triangles)

    # 右手系：R 的每一行是「世界轴在模型本地坐标里的方向」，det 必须 +1。
    # 法线特征向量的正负号本身是任意的，这里统一成右手系（否则模型会被镜像）。
    basis = np.stack([long_axis, mid_axis, plate_normal], axis=1)  # 列 = 本地轴
    if np.linalg.det(basis) < 0:
        basis[:, 2] = -basis[:, 2]
        plate_normal = -plate_normal
    rotation = basis.T  # 本地 → 世界

    extent_long = np.ptp(all_positions @ long_axis)
    extent_mid = np.ptp(all_positions @ mid_axis)
    extent_thin = np.ptp(all_positions @ plate_normal)
    print(f"源形体跨度 : {extent_long:.4f} x {extent_mid:.4f} x {extent_thin:.4f} m")
    print(f"源宽高比   : {extent_long / extent_mid:.4f}（目标 {TARGET_WIDTH_M / TARGET_HEIGHT_M:.4f}）")
    print(f"源厚度比   : {extent_thin / extent_long:.4f}（目标 {TARGET_THICKNESS_M / TARGET_WIDTH_M:.4f}）")

    scale = np.array(
        [TARGET_WIDTH_M / extent_long, TARGET_HEIGHT_M / extent_mid, TARGET_THICKNESS_M / extent_thin]
    )
    center = (all_positions.min(axis=0) + all_positions.max(axis=0)) * 0.5
    # 非均匀缩放下法线的正确变换是 S⁻¹·R（逆转置），不是直接用 S·R
    normal_rotation = rotation.copy()
    normal_scale = 1.0 / scale

    world_positions: dict[int, np.ndarray] = {}
    for index, prim in enumerate(prims):
        local = (prim["positions"] - center) @ rotation.T
        world = local * scale
        world_positions[index] = world
        local_normals = prim["normals"] @ rotation.T
        world_normals = local_normals * normal_scale
        lengths = np.linalg.norm(world_normals, axis=1, keepdims=True)
        world_normals = world_normals / np.maximum(lengths, 1e-12)
        prim["world_positions"] = world
        prim["world_normals"] = world_normals

    buffer = bytearray(binary)
    for prim in prims:
        read_back = np.frombuffer(
            buffer,
            dtype=prim["position_dtype"],
            count=prim["positions"].size,
            offset=prim["position_offset"],
        ).reshape(prim["positions"].shape)
        read_back[:] = prim["world_positions"]
        read_back_normals = np.frombuffer(
            buffer,
            dtype=prim["normal_dtype"],
            count=prim["normals"].size,
            offset=prim["normal_offset"],
        ).reshape(prim["normals"].shape)
        read_back_normals[:] = prim["world_normals"]
        # accessor 的 min/max 必须同步改：引擎与 validate_glb 都读它算包围盒，
        # 只挪顶点不改 min/max 会得到「文件里是 62 cm、报告里还是 100 cm」的假尺寸。
        position_accessor = doc["accessors"][prim["position_accessor"]]
        position_accessor["min"] = np.round(prim["world_positions"].min(axis=0), 6).tolist()
        position_accessor["max"] = np.round(prim["world_positions"].max(axis=0), 6).tolist()

    geometry_path = target.with_name(target.stem + "_geometry.glb")
    glb_io.write_glb(geometry_path, doc, bytes(buffer))

    texture_slot = glb_texture.pick_base_color(glb_texture.read_slots(geometry_path))
    if texture_slot is None:
        raise SystemExit("模型里没有底色贴图，补黑屏 / 徽记需要它；换一个候选或 --no-texture 重生成")

    texture_doc, texture_binary = glb_io.read_glb(geometry_path)
    source_texture = glb_io.image_bytes(texture_doc, texture_binary, texture_slot.index)
    image = Image.open(BytesIO(source_texture)).convert("RGB")
    canvas = np.asarray(image, dtype=np.float64) / 255.0
    print(f"底色贴图   : {image.size[0]}x{image.size[1]}（下标 {texture_slot.index}）")
    canvas, painted_screen = paint_screen(canvas, prims)
    canvas, painted_emblem = paint_emblem(canvas, prims)
    print(f"贴图写入   : 黑屏 {painted_screen} 像素 / 徽记 {painted_emblem} 像素")

    patched_path = target.with_name(target.stem + "_textured.glb")
    output_image = Image.fromarray((np.clip(canvas, 0.0, 1.0) * 255.0).astype(np.uint8))
    if args.texture_size and max(output_image.size) > args.texture_size:
        output_image = output_image.resize((args.texture_size, args.texture_size), Image.LANCZOS)
    image_bytes = BytesIO()
    # 存 JPEG 而不是 PNG：同一张图 PNG 是 1.98 MB、JPEG q92 约 300 KB，
    # 而这块板子进一体机包，体积比「无损」重要（贴图会在运行时压成 ASTC）。
    output_image.save(image_bytes, format="JPEG", quality=args.texture_quality, subsampling=0)
    report = glb_texture.patch_textures(
        geometry_path, patched_path, {texture_slot.index: image_bytes.getvalue()}
    )
    print("\n".join(report.lines("refit_tablet_shell.py（黑屏 + 葡萄徽记）")))

    patched_path.replace(target)
    geometry_path.unlink(missing_ok=True)

    info = validate_glb.inspect(target)
    problems = validate_glb.check(
        info,
        max_triangles=8000,
        expect_height_m=None,
        max_materials=1,
        max_texture=args.texture_size,
        allow_skin=False,
    )
    for problem in problems:
        print(f"[warn] {problem}")
    print(f"尺寸输出   : {np.round(info['size_m'], 4).tolist()} m ({info['triangles']} tris)")

    if args.asset_id:
        register_asset(args, target, info)
    return 0


def rasterize_face(prim: dict, face_sign: float, callback) -> int:
    """把「朝 +Z / 朝 −Z」的三角面按 UV 扫一遍，逐像素调用 callback(世界 x, 世界 y, 三角形法线)。

    为什么要按 UV 扫而不是按世界坐标扫：贴图是 UV 空间里的 2D 图，
    只有「对每个纹素问一句它在世界哪里」才能保证整个面都被覆盖、没有空洞。
    返回写入的纹素数。

    判朝向用的是**几何法线**（三点叉积），不是文件里的顶点法线：
    Tripo 的法线是平滑过的，平板正面边缘一大片顶点法线都不到 0.9，
    用它筛面会让黑屏在四边缺一圈（实测只覆盖到 14% 的前面面积）。
    """
    wrote = 0
    for triangle in prim["indices"]:
        world = prim["world_positions"][triangle]
        edge1 = world[1] - world[0]
        edge2 = world[2] - world[0]
        face = np.cross(edge1, edge2)
        length = np.linalg.norm(face)
        if length < 1e-12:
            continue
        face /= length
        if face[2] * face_sign < FACE_NORMAL_MIN:
            continue
        uv = prim["uvs"][triangle]
        wrote += callback(uv, world)
    return wrote


def paint_screen(canvas: np.ndarray, prims: list[dict]) -> tuple[np.ndarray, int]:
    """正面（+Z）画关机黑屏：8 mm 边框以内整块填黑。"""
    canvas = canvas.copy()
    height, width = canvas.shape[0], canvas.shape[1]
    half_screen_w = SCREEN_WIDTH_M * 0.5
    half_screen_h = SCREEN_HEIGHT_M * 0.5
    total = 0

    def paint(uv: np.ndarray, world: np.ndarray) -> int:
        pixels = np.stack([uv[:, 0] * (width - 1), (1.0 - uv[:, 1]) * (height - 1)], axis=1)
        min_x = max(int(np.floor(pixels[:, 0].min())), 0)
        max_x = min(int(np.ceil(pixels[:, 0].max())), width - 1)
        min_y = max(int(np.floor(pixels[:, 1].min())), 0)
        max_y = min(int(np.ceil(pixels[:, 1].max())), height - 1)
        if min_x > max_x or min_y > max_y:
            return 0
        grid_x, grid_y = np.meshgrid(
            np.arange(min_x, max_x + 1) + 0.5, np.arange(min_y, max_y + 1) + 0.5
        )
        weights = barycentric(pixels, grid_x, grid_y)
        if weights is None:
            return 0
        inside = np.all(weights >= -1e-6, axis=2)
        world_x = np.tensordot(weights, world[:, 0], axes=([2], [0]))
        world_y = np.tensordot(weights, world[:, 1], axes=([2], [0]))
        hit = (
            inside
            & (np.abs(world_x) <= half_screen_w)
            & (np.abs(world_y) <= half_screen_h)
        )
        if not hit.any():
            return 0
        canvas[min_y : max_y + 1, min_x : max_x + 1][hit] = np.array(SCREEN_COLOR) / 255.0
        return int(hit.sum())

    for prim in prims:
        total += rasterize_face(prim, +1.0, paint)
    return canvas, total


def barycentric(pixels: np.ndarray, grid_x: np.ndarray, grid_y: np.ndarray):
    """在 UV 空间里算像素对三角形的重心坐标；退化三角形返回 None。"""
    (x0, y0), (x1, y1), (x2, y2) = pixels
    denominator = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
    if abs(denominator) < 1e-12:
        return None
    w0 = ((y1 - y2) * (grid_x - x2) + (x2 - x1) * (grid_y - y2)) / denominator
    w1 = ((y2 - y0) * (grid_x - x2) + (x0 - x2) * (grid_y - y2)) / denominator
    w2 = 1.0 - w0 - w1
    return np.stack([w0, w1, w2], axis=2)


def render_emblem() -> tuple[Image.Image, float, float]:
    """程序化画一枚「被咬了一口的红葡萄」徽记，返回 (RGBA 图, 宽 m, 高 m)。

    为什么不用 Tripo 生成这枚徽记：文生模型对「标志 / 文字」不可控（实测四次，
    红色像素占比 0.0%–5% 且位置随机，形状无法验收）。徽记属于**精确图形**，
    由代码画能保证圆是圆、咬口在右上、面积可量化。
    """
    width_m = EMBLEM_WIDTH_M
    height_m = EMBLEM_HEIGHT_M
    width_px = int(width_m * EMBLEM_PIXELS_PER_M)
    height_px = int(height_m * EMBLEM_PIXELS_PER_M)
    supersample = EMBLEM_SUPERSAMPLE
    big = Image.new("RGBA", (width_px * supersample, height_px * supersample), (0, 0, 0, 0))
    draw = ImageDraw.Draw(big)

    def to_pixel(x_m: float, y_m: float) -> tuple[float, float]:
        """徽记本地米坐标 → 超采样画布像素（y 向上）。"""
        px = (x_m + width_m * 0.5) * EMBLEM_PIXELS_PER_M * supersample
        py = (height_m * 0.5 - y_m) * EMBLEM_PIXELS_PER_M * supersample
        return px, py

    # 果梗：从葡萄簇顶端伸出的短竖条（先画，被葡萄盖住根部，看起来是连着的）
    stem_half = STEM_HALF_WIDTH_M * EMBLEM_PIXELS_PER_M * supersample
    stem_x, stem_y = to_pixel(*STEM_TOP_M)
    draw.rectangle(
        [stem_x - stem_half, stem_y, stem_x + stem_half, stem_y + 0.055 * EMBLEM_PIXELS_PER_M * supersample],
        fill=EMBLEM_RED_DARK + (255,),
    )

    radius = GRAPE_RADIUS_M * EMBLEM_PIXELS_PER_M * supersample
    for center_x, center_y in GRAPE_CENTERS_M:
        cx, cy = to_pixel(center_x, center_y)
        draw.ellipse([cx - radius, cy - radius, cx + radius, cy + radius], fill=EMBLEM_RED + (255,))

    # 咬口：从右上角咬掉一块 —— 用「清空成透明」的方式，留下的不是圆而是缺角
    bite_x, bite_y = to_pixel(*BITE_CENTER_M)
    bite_radius = BITE_RADIUS_M * EMBLEM_PIXELS_PER_M * supersample
    draw.ellipse(
        [bite_x - bite_radius, bite_y - bite_radius, bite_x + bite_radius, bite_y + bite_radius],
        fill=(0, 0, 0, 0),
    )

    small = big.resize((width_px, height_px), Image.LANCZOS)
    return small, width_m, height_m


def paint_emblem(canvas: np.ndarray, prims: list[dict]) -> tuple[np.ndarray, int]:
    """背面（−Z）把徽记按世界坐标投影上去（贴图拉伸不影响它）。"""
    canvas = canvas.copy()
    height, width = canvas.shape[0], canvas.shape[1]
    emblem, emblem_width, emblem_height = render_emblem()
    emblem_pixels = np.asarray(emblem, dtype=np.float64) / 255.0
    half_w = emblem_width * 0.5
    half_h = emblem_height * 0.5
    total = 0

    def paint(uv: np.ndarray, world: np.ndarray) -> int:
        pixels = np.stack([uv[:, 0] * (width - 1), (1.0 - uv[:, 1]) * (height - 1)], axis=1)
        min_x = max(int(np.floor(pixels[:, 0].min())), 0)
        max_x = min(int(np.ceil(pixels[:, 0].max())), width - 1)
        min_y = max(int(np.floor(pixels[:, 1].min())), 0)
        max_y = min(int(np.ceil(pixels[:, 1].max())), height - 1)
        if min_x > max_x or min_y > max_y:
            return 0
        grid_x, grid_y = np.meshgrid(
            np.arange(min_x, max_x + 1) + 0.5, np.arange(min_y, max_y + 1) + 0.5
        )
        weights = barycentric(pixels, grid_x, grid_y)
        if weights is None:
            return 0
        inside = np.all(weights >= -1e-6, axis=2)
        world_x = np.tensordot(weights, world[:, 0], axes=([2], [0]))
        world_y = np.tensordot(weights, world[:, 1], axes=([2], [0]))
        hit = inside & (np.abs(world_x) <= half_w) & (np.abs(world_y) <= half_h)
        if not hit.any():
            return 0
        # 世界坐标 → 徽记图像素：+x 向右、+y 向上，图像 y 向下
        emblem_x = (world_x[hit] + half_w) / emblem_width * (emblem_pixels.shape[1] - 1)
        emblem_y = (half_h - world_y[hit]) / emblem_height * (emblem_pixels.shape[0] - 1)
        sampled = emblem_pixels[
            np.clip(emblem_y.round().astype(int), 0, emblem_pixels.shape[0] - 1),
            np.clip(emblem_x.round().astype(int), 0, emblem_pixels.shape[1] - 1),
        ]
        alpha = sampled[:, 3:4]
        block = canvas[min_y : max_y + 1, min_x : max_x + 1]
        target_pixels = block[hit]
        canvas[min_y : max_y + 1, min_x : max_x + 1][hit] = (
            sampled[:, :3] * alpha + target_pixels * (1.0 - alpha)
        )
        return int((alpha[:, 0] > 0.02).sum())

    for prim in prims:
        total += rasterize_face(prim, -1.0, paint)

    # 记录一下徽记最后落在贴图上的面积，方便人眼验收前先看数字
    red_pixels = int(
        (
            (canvas[:, :, 0] - canvas[:, :, 1] > 0.25)
            & (canvas[:, :, 0] - canvas[:, :, 2] > 0.20)
        ).sum()
    )
    print(f"徽记红像素 : {red_pixels}（贴图总计 {canvas.shape[0] * canvas.shape[1]}）")
    return canvas, total


def register_asset(args: argparse.Namespace, glb_path: Path, info: dict) -> None:
    """把归位后的产物写进 manifest：`task_type=derived`，不伪造云端 task_id。"""
    manifest_path = Path(args.manifest).resolve()
    manifest = tripo.load_manifest(manifest_path)
    record = {
        "id": args.asset_id,
        "category": args.asset_id.split("/")[0],
        "name": args.asset_id.split("/")[1],
        "variant": int(args.asset_id.rsplit("v", 1)[-1]),
        "tags": [tag for tag in args.tags.split(",") if tag],
        "prompt": None,
        "params": {
            "target_width_m": TARGET_WIDTH_M,
            "target_height_m": TARGET_HEIGHT_M,
            "target_thickness_m": TARGET_THICKNESS_M,
            "bezel_m": BEZEL_WIDTH_M,
            "emblem_width_m": EMBLEM_WIDTH_M,
        },
        "task_id": None,
        "task_type": "derived",
        "credits": 0,
        "files": {"glb": str(glb_path.relative_to(tripo.REPO_ROOT)), "preview": None},
        "sha256": tripo.sha256_file(glb_path),
        "metrics": {
            "triangles": info["triangles"],
            "materials": info["materials"],
            "textures": info["textures"],
            "texture_sizes": info["texture_sizes"],
            "size_m": info["size_m"],
            "skins": info["skins"],
            "animations": info["animations"],
        },
        # 轴心在几何中心（替换现有背板时直接沿用它的 Transform）；底部偏移写出来只是为了完整
        "spatial": {
            "scale": 1.0,
            "pivot_bottom_offset_m": TARGET_HEIGHT_M * 0.5,
            "target_size_m": TARGET_HEIGHT_M,
            "target_axis": "y",
        },
        "spatial_variants": {},
        "warnings": [],
        "derived_from": args.derived_from,
        "created_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    }
    manifest["assets"][args.asset_id] = record
    tripo.save_manifest(manifest_path, manifest)
    print(f"[ok  ] manifest += {args.asset_id}（derived_from={args.derived_from}, credits=0）")


if __name__ == "__main__":
    raise SystemExit(main())
