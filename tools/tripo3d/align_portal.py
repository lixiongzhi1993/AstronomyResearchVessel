"""把 Tripo 生成的「矩形门框」归位成交付件：强制镜像对称 + 朝向 + 尺度 + 贴图预算。

为什么需要这一步（都是实测过的坑）：

1. **Tripo 的 text-to-model 不保证对称**：本次 `portal/portal_frame/v1` 的顶点镜像最近邻
   最大 81.9 mm、中位 12.7 mm。门框是"一眼就能看出歪"的几何，靠再生成几次是在赌运气；
   沿宽度轴切一半再镜像回来是**确定性**的修法（与 `symmetrize_mesh.py` 同一做法）。
2. **朝向与尺度都是随机的**：本次产物 `0.428 × 1.000 × 0.923 m`，宽度轴在 **Z**、厚度轴在 **X**，
   不旋转直接进引擎就是"门口朝着侧面"。交付约定是 **正面朝 −Z、+Y 向上、底面 y = 0**。
3. **贴图是 2048²**，超本项目 1024 预算；顺带把"紫色发光带"抽成自发光贴图，
   否则 PBR 在舱内那盏方向光下发光条一点亮度都没有（`EgressPortalRig` 的实测结论）。

只做这四件事，不改形体族：切半镜像 → 旋转到正面 −Z → 非均匀缩放 → 贴图降采样 + 自发光。

用法：
  python tools/tripo3d/align_portal.py tools/tripo3d/out/portal/portal_frame/v1.glb `
      --out tools/tripo3d/out/portal/portal_frame/v2.glb `
      --asset-id portal/portal_frame/v2 --derived-from portal/portal_frame/v1 `
      --mirror-axis z --width-axis z --thickness-axis x `
      --height 2.20 --width 1.70 --max-depth 0.45
"""

from __future__ import annotations

import argparse
import io
import json
from pathlib import Path

import numpy as np
import trimesh
from PIL import Image, ImageFilter
from scipy.spatial import cKDTree

# 自发光抽取的判据（紫 / 蓝紫色）：B 明显高于 R 与 G。
# 阈值偏低（15）而不是 40：Tripo 的发光带在贴图里只有中等饱和度，
# 卡太紧会把整条光带漏掉（实测 15 得到 23.6% 像素，40 只剩 6.1%）。
EMISSIVE_MARGIN = 15
EMISSIVE_GAIN = 1.35
EMISSIVE_BLUR_PX = 2.0


def clip_half(mesh: trimesh.Trimesh, normal: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray | None]:
    """保留 dot(v, normal) >= 0 的一侧；跨越切面的三角面裁成多边形再扇形三角化。

    UV 跟着顶点一起插值 —— 只搬位置会让贴图在新顶点上取错色，切缝处出现花斑。
    """
    vertices = np.asarray(mesh.vertices, dtype=float)
    uv = getattr(mesh.visual, "uv", None)
    distance = vertices @ normal

    kept_faces: list[list[int]] = []
    extra_vertices: list[np.ndarray] = []
    extra_uv: list[np.ndarray] = []
    for face in mesh.faces:
        cut = distance[face]
        if (cut >= 0.0).all():
            kept_faces.append(list(face))
            continue
        if (cut < 0.0).all():
            continue
        polygon: list[int] = []
        for index in range(3):
            current = int(face[index])
            following = int(face[(index + 1) % 3])
            if distance[current] >= 0.0:
                polygon.append(current)
            if distance[current] * distance[following] < 0.0:
                ratio = distance[current] / (distance[current] - distance[following])
                base = len(vertices) + len(extra_vertices)
                extra_vertices.append(vertices[current] + (vertices[following] - vertices[current]) * ratio)
                if uv is not None:
                    extra_uv.append(uv[current] + (uv[following] - uv[current]) * ratio)
                polygon.append(base)
        for offset in range(1, len(polygon) - 1):
            kept_faces.append([polygon[0], polygon[offset], polygon[offset + 1]])

    all_vertices = np.vstack([vertices] + ([np.asarray(extra_vertices)] if extra_vertices else []))
    all_uv = None
    if uv is not None:
        all_uv = np.vstack([uv] + ([np.asarray(extra_uv)] if extra_uv else []))
    return all_vertices, np.asarray(kept_faces, dtype=int), all_uv


def symmetrize(mesh: trimesh.Trimesh, axis: int, side: str) -> tuple[np.ndarray, np.ndarray, np.ndarray | None]:
    """沿过原点的 `axis` 平面强制镜像对称。返回 (顶点, 面, uv)。"""
    normal = np.zeros(3)
    normal[axis] = 1.0
    halves = {"+": clip_half(mesh, normal), "-": clip_half(mesh, -normal)}
    counts = {key: len(value[1]) for key, value in halves.items()}
    picked = "+" if side == "plus" else "-"
    if side == "small":
        picked = "+" if counts["+"] <= counts["-"] else "-"
    print(f"  切半：+{counts['+']} 面 / -{counts['-']} 面 → 保留 {picked}")
    vertices, faces, uv = halves[picked]
    reflected_vertices = vertices - 2.0 * np.outer(vertices @ normal, normal)
    reflected_faces = faces[:, ::-1]
    offset = len(vertices)
    merged_vertices = np.vstack([vertices, reflected_vertices])
    merged_faces = np.vstack([faces, reflected_faces + offset])
    merged_uv = np.vstack([uv, uv]) if uv is not None else None
    print(f"  镜像后：{len(merged_faces)} 面 / {len(merged_vertices)} 顶点")
    return merged_vertices, merged_faces, merged_uv


def yaw_so_width_along_x(width_axis: int, thickness_axis: int) -> float:
    """算出让「宽度轴 → +X、厚度轴 → +Z」的偏航角（弧度）。

    绕 Y 旋转 θ 时 `(x, z) → (x cosθ + z sinθ, −x sinθ + z cosθ)`。
    本函数只支持宽度 / 厚度分别是 X 或 Z 的情形（门框只有这两种朝向）。
    """
    if width_axis == 2 and thickness_axis == 0:
        return np.pi * 0.5  # x' = z, z' = −x
    if width_axis == 0 and thickness_axis == 2:
        return 0.0
    raise SystemExit("只支持宽度轴 Z / 厚度轴 X（或反过来）")


def make_emissive(albedo: Image.Image) -> Image.Image:
    """从底色里抽出紫 / 蓝紫像素当自发光，并做一次轻微扩散。

    发光带在贴图里本来就是亮的，但 PBR 只把它当"颜色"——不挂自发光贴图，
    舱内那盏方向光照不到的面上它会变成一条暗紫灰。抽取 + 扩散让它在任何光照下都亮。
    """
    pixels = np.asarray(albedo.convert("RGB"), dtype=np.float32) / 255.0
    red, green, blue = pixels[:, :, 0], pixels[:, :, 1], pixels[:, :, 2]
    mask = (blue > red + EMISSIVE_MARGIN / 255.0) & (blue > green + EMISSIVE_MARGIN / 255.0)
    glow = np.zeros_like(pixels)
    scale = np.clip(pixels.max(axis=2, keepdims=True), 1e-3, 1.0)
    glow[mask] = np.clip(pixels[mask] / scale[mask] * EMISSIVE_GAIN, 0.0, 1.0) * np.array([0.72, 0.42, 1.0])
    image = Image.fromarray((glow * 255).astype(np.uint8), mode="RGB")
    if EMISSIVE_BLUR_PX > 0:
        image = image.filter(ImageFilter.GaussianBlur(EMISSIVE_BLUR_PX))
    coverage = float(mask.mean())
    print(f"  自发光：紫像素占比 {coverage * 100:.1f}%")
    return image


def aperture_report(mesh: trimesh.Trimesh, axis: int = 2) -> dict[str, float]:
    """沿 `axis`（厚度轴）采样，量门洞的通透区尺寸。

    用"沿轴线打点、数交点数"的向量化实现（不依赖 rtree）：
    `count == 0` 说明这条视线一路没碰到任何面 ⇒ 那是真正能穿过去的洞。
    """
    vertices = np.asarray(mesh.vertices, dtype=float)
    low, high = vertices.min(axis=0), vertices.max(axis=0)
    others = [index for index in (0, 1, 2) if index != axis]
    grid_u = np.linspace(low[others[0]], high[others[0]], 81)
    grid_v = np.linspace(low[others[1]], high[others[1]], 81)
    uu, vv = np.meshgrid(grid_u, grid_v, indexing="xy")
    points = np.stack([uu.ravel(), vv.ravel()], axis=1)

    triangles = mesh.triangles
    p0 = triangles[:, 0][:, others]
    p1 = triangles[:, 1][:, others]
    p2 = triangles[:, 2][:, others]
    counts = np.zeros(len(points), dtype=np.int32)
    for start in range(0, len(triangles), 512):
        a, b, c = p0[start : start + 512], p1[start : start + 512], p2[start : start + 512]
        ab, ac = b - a, c - a
        det = ab[:, 0] * ac[:, 1] - ab[:, 1] * ac[:, 0]
        keep = np.abs(det) > 1e-14
        if not keep.any():
            continue
        ab, ac, det = ab[keep], ac[keep], det[keep]
        delta = points[None, :, :] - a[keep][:, None, :]
        l1 = (delta[:, :, 0] * ac[:, None, 1] - delta[:, :, 1] * ac[:, None, 0]) / det[:, None]
        l2 = (delta[:, :, 1] * ab[:, None, 0] - delta[:, :, 0] * ab[:, None, 1]) / det[:, None]
        counts += ((l1 >= -1e-9) & (l2 >= -1e-9) & (l1 + l2 <= 1 + 1e-9)).sum(axis=0).astype(np.int32)

    opened = (counts == 0).reshape(uu.shape)
    rows, columns = np.where(opened)
    if not rows.size:
        return {"aperture_width_m": 0.0, "aperture_height_m": 0.0, "open_ratio": 0.0}
    # 用"中心那一片连续通透区"量尺寸：取最靠近中轴的通透点所在连通块
    from scipy import ndimage

    labels, count = ndimage.label(opened)
    centre_row, centre_column = opened.shape[0] // 2, opened.shape[1] // 2
    label = labels[centre_row, centre_column]
    if label == 0:
        label = int(np.argmax(ndimage.sum(opened, labels, range(1, count + 1)))) + 1
    block_rows, block_columns = np.where(labels == label)
    width = float(grid_u[block_columns].max() - grid_u[block_columns].min())
    height = float(grid_v[block_rows].max() - grid_v[block_rows].min())
    return {
        "aperture_width_m": round(width, 4),
        "aperture_height_m": round(height, 4),
        "open_ratio": round(float(opened.mean()), 4),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Tripo 门框归位：镜面对称 + 朝向 + 尺度 + 贴图预算")
    parser.add_argument("source")
    parser.add_argument("--out", required=True)
    parser.add_argument("--asset-id")
    parser.add_argument("--derived-from")
    parser.add_argument("--mirror-axis", default="z", choices=["x", "z"], help="宽度轴（沿它切半镜像）")
    parser.add_argument("--width-axis", default="z", choices=["x", "z"], help="产物里宽度所在的轴")
    parser.add_argument("--thickness-axis", default="x", choices=["x", "z"], help="产物里厚度所在的轴")
    parser.add_argument("--side", default="small", choices=["plus", "minus", "small"])
    parser.add_argument("--height", type=float, default=2.20, help="目标总高（米）")
    parser.add_argument("--width", type=float, default=1.70, help="目标总宽（米）")
    parser.add_argument("--max-depth", type=float, default=0.45, help="厚度上限（米）：超了就压扁")
    parser.add_argument("--texture-size", type=int, default=1024)
    parser.add_argument("--texture-quality", type=int, default=88)
    parser.add_argument("--no-emissive", action="store_true")
    parser.add_argument("--no-symmetrize", action="store_true")
    parser.add_argument("--flip", action="store_true", help="绕 Y 再转 180°（正面判定反了时用）")
    args = parser.parse_args(argv)

    scene = trimesh.load(args.source, force="scene")
    mesh = scene.to_geometry() if hasattr(scene, "to_geometry") else scene
    mesh = mesh.copy()
    print(f"来源 {args.source}：{len(mesh.faces)} 面，尺寸 " + np.array2string(
        mesh.vertices.max(axis=0) - mesh.vertices.min(axis=0), precision=3
    ))

    # 切半镜像的前提：切面必须过原点 ⇒ 先把包围盒中心挪到原点
    mesh.apply_translation(-(mesh.vertices.max(axis=0) + mesh.vertices.min(axis=0)) * 0.5)
    material = getattr(mesh.visual, "material", None)
    uv = getattr(mesh.visual, "uv", None)

    if args.no_symmetrize:
        vertices = np.asarray(mesh.vertices, dtype=float)
        faces = np.asarray(mesh.faces, dtype=int)
    else:
        axis_index = {"x": 0, "z": 2}[args.mirror_axis]
        vertices, faces, uv = symmetrize(mesh, axis_index, args.side)

    rebuilt = trimesh.Trimesh(vertices=vertices, faces=faces, process=False)
    if uv is not None:
        rebuilt.visual = trimesh.visual.TextureVisuals(uv=uv, material=material)

    # 旋转：宽度轴 → X、厚度轴 → Z（正面 −Z 稍后用 --flip 修正）
    yaw = yaw_so_width_along_x({"x": 0, "z": 2}[args.width_axis], {"x": 0, "z": 2}[args.thickness_axis])
    if args.flip:
        yaw += np.pi
    rebuilt.apply_transform(trimesh.transformations.rotation_matrix(yaw, [0.0, 1.0, 0.0]))
    print(f"  偏航 {np.degrees(yaw):.1f}°（宽度轴 {args.width_axis} → X）")

    # 尺度：先等比缩到目标高，再把宽度 / 厚度对齐（厚度只夹上限，不强制变厚）
    size = rebuilt.vertices.max(axis=0) - rebuilt.vertices.min(axis=0)
    rebuilt.apply_scale(args.height / size[1])
    size = rebuilt.vertices.max(axis=0) - rebuilt.vertices.min(axis=0)
    rebuilt.apply_scale([args.width / size[0], 1.0, 1.0])
    size = rebuilt.vertices.max(axis=0) - rebuilt.vertices.min(axis=0)
    if size[2] > args.max_depth:
        rebuilt.apply_scale([1.0, 1.0, args.max_depth / size[2]])
        print(f"  厚度 {size[2]:.3f} m 超过上限，压到 {args.max_depth:.3f} m")

    low = rebuilt.vertices.min(axis=0)
    high = rebuilt.vertices.max(axis=0)
    rebuilt.apply_translation([-(low[0] + high[0]) * 0.5, -low[1], -(low[2] + high[2]) * 0.5])

    # 贴图：降采样 + 自发光
    albedo = getattr(material, "baseColorTexture", None) if material is not None else None
    emissive = None
    if albedo is not None:
        albedo = albedo.convert("RGB")
        if max(albedo.size) > args.texture_size:
            albedo = albedo.resize((args.texture_size, args.texture_size), Image.LANCZOS)
        # 转成 JPEG 再读回来：GLB 里按图像自身的 format 编码，PNG 的 1024² 底色要 1.5 MB 以上，
        # JPEG(q88) 约 200 KB，肉眼看不出差别（底色是平涂面板，不是细节贴图）。
        buffer = io.BytesIO()
        albedo.save(buffer, format="JPEG", quality=args.texture_quality, subsampling=0)
        buffer.seek(0)
        albedo = Image.open(buffer)
        albedo.load()
        if not args.no_emissive:
            emissive = make_emissive(albedo)
            emissive = emissive.resize(albedo.size, Image.LANCZOS)
        material = trimesh.visual.material.PBRMaterial(
            name="portal_frame",
            baseColorFactor=[1.0, 1.0, 1.0, 1.0],
            baseColorTexture=albedo,
            metallicFactor=0.10,
            roughnessFactor=0.42,
            emissiveFactor=[1.0, 1.0, 1.0] if emissive is not None else None,
            emissiveTexture=emissive,
        )
        rebuilt.visual = trimesh.visual.TextureVisuals(uv=np.asarray(rebuilt.visual.uv), material=material)

    output = Path(args.out)
    output.parent.mkdir(parents=True, exist_ok=True)
    rebuilt.export(output, file_type="glb")

    vertices = np.asarray(rebuilt.vertices, dtype=float)
    size = vertices.max(axis=0) - vertices.min(axis=0)
    distances, _ = cKDTree(vertices).query(vertices * np.array([-1.0, 1.0, 1.0]))
    aperture = aperture_report(rebuilt, axis=2)
    print(f"[ok  ] {output}")
    print(f"       面 {len(rebuilt.faces)}  顶点 {len(vertices)}  尺寸 x={size[0]:.3f} y={size[1]:.3f} z={size[2]:.3f} m")
    print(f"       底面 y={vertices[:, 1].min():.4f}  体积 {rebuilt.volume:.4f} m3")
    print(f"       镜像最大误差 {distances.max() * 1000:.3f} mm（超 1 mm 的顶点 {int((distances > 1e-3).sum())}）")
    print(
        f"       门洞宽 {aperture['aperture_width_m']:.3f} m 高 {aperture['aperture_height_m']:.3f} m "
        f"通透占比 {aperture['open_ratio'] * 100:.1f}%"
    )
    print(f"       文件 {output.stat().st_size / 1024:.1f} KB")

    if args.asset_id:
        print(
            json.dumps(
                {
                    "asset_id": args.asset_id,
                    "derived_from": args.derived_from,
                    "size_m": [round(float(value), 4) for value in size],
                    "triangles": int(len(rebuilt.faces)),
                    "mirror_max_error_m": round(float(distances.max()), 6),
                    **aperture,
                },
                ensure_ascii=False,
            )
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
