"""把 Tripo 生成的「天文望远镜」拆成**支架**与**镜筒**两个 GLB，并把镜筒的轴心烘到关节处。

## 为什么要拆成两件

ADR-0014 §2.3 规定机械刚性关节**不用骨骼**（骨骼只能播预烘焙片段，且写完关节变换
不出画 —— KB `06-api-surface.md` §7.5 模拟器实测）。镜筒要指向任意天体，就必须是
「独立实体 + `TransformComponent` 旋转」：每帧写一个四元数，纯参数、可 JVM 单测。

拆出来的两份资产共用同一套世界朝向与尺度，**镜筒的原点就在关节轴心上**，
接线时把镜筒实体挂在支架实体下、`position = 0`、绕本地 X 旋转即可，
不需要再记任何偏移量。

## 拆的依据（物理判据，不是手选面）

镜筒是**绕管身轴线半径近似恒定的回转体**；叉架臂、立柱、三脚架都在这个圆柱之外。
所以判据是「三角面三个顶点到轴线的半径都小于 R」→ 镜筒，其余 → 支架。
本次 R = 0.115 m（镜筒半径中位 0.060 m，叉架外缘在其外）实测切出来的
镜筒是完整一根（含遮光罩环与寻星镜），支架上没有任何半截筒壁。

## 步骤

1. 判管身轴线（上半身 PCA 主轴，压回水平面）与「哪一端是前端」（外端平均半径更大的一侧
   是遮光罩 → 前端），偏航转到前端朝 **−Z**；
2. 等比缩到目标高、底面贴 `y = 0`、X 居中；
3. 沿 `x = 0` 切半镜像（Tripo 不保证对称，见 `align_portal.symmetrize`）；
4. 按半径把面分成镜筒 / 支架；
5. 关节轴心 = `(0, 管轴线高度, 叉架 z 中心)`；镜筒几何整体平移 `−关节`，
   于是镜筒 GLB 的原点就是旋转轴心；
6. 贴图降到 1024² JPEG（超预算；2048² 一体机装不下）。

可选的 `--check-pitch` 会逐 10° 量出「镜筒转到多少度会扎进支架」（射线奇偶判据，
两个不共线方向取交集）：本次 −40°…+70° 安全，+80° 起镜筒尾部扫进立柱。

用法：
  python tools/tripo3d/split_telescope.py tools/tripo3d/out/ship/telescope/v1.glb `
      --out-dir tools/tripo3d/out/ship/telescope --height 1.60 --radius-limit 0.115
"""

from __future__ import annotations

import argparse
import io
import json
import sys
from pathlib import Path

import numpy as np
import trimesh
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
from align_portal import symmetrize  # noqa: E402

# 管身轴线估计用的「上半身」比例：低于这个高度的顶点属于三脚架，会把主轴拉歪。
UPPER_SLICE_FRACTION = 0.55
# 判「哪一端是前端」时看外侧这一段的比例（遮光罩环明显更粗）。
FRONT_PROBE_FRACTION = 0.18
# 迭代两次足以让「管轴线高度」收敛（第一轮用的是整个上半身的均值，偏高）。
AXIS_REFINE_ROUNDS = 3
# 贴图预算：本项目一体机口径 1024²，JPEG 质量 88（底色是平涂，肉眼无差）。
TEXTURE_SIZE = 1024
TEXTURE_QUALITY = 88
# 判定「这一档算安全」的穿插取样点上限：鞍座附近的顶点在相邻角度之间 0↔4 个来回跳，
# 个位数是取样噪声；真正的失败是量级变化（实测 +80° 起 87 个点）。
SAMPLING_NOISE_POINTS = 4


def tube_frame(vertices: np.ndarray) -> tuple[np.ndarray, tuple[float, float]]:
    """估管身轴线：返回 (单位方向, (轴线高度的 y, 轴线在 XZ 上的 x))。

    望远镜的管身是**水平**的，所以 PCA 主轴的方向 y 分量被强制清零 ——
    不清理的话，寻星镜与叉架会让主轴带上几度仰角，半径判据就会把筒壁切出斜口。
    """
    low_y, high_y = vertices[:, 1].min(), vertices[:, 1].max()
    upper = vertices[vertices[:, 1] > low_y + UPPER_SLICE_FRACTION * (high_y - low_y)]
    centre = upper.mean(axis=0)
    values, vectors = np.linalg.eigh(np.cov((upper - centre).T))
    axis = vectors[:, int(np.argsort(values)[::-1][0])]
    axis[1] = 0.0
    axis /= np.linalg.norm(axis)
    return axis, (float(centre[1]), float(centre[0]))


def refine_axis_height(vertices: np.ndarray, axis: np.ndarray, start_y: float, radius_limit: float) -> float:
    """用「圆柱内的顶点」反复重算轴线高度，收敛到管身轴线真正的 y。"""
    height = start_y
    for _ in range(AXIS_REFINE_ROUNDS):
        axial = (vertices - np.array([0.0, height, 0.0])) @ axis
        offsets = (vertices - np.array([0.0, height, 0.0])) - np.outer(axial, axis)
        inside = np.linalg.norm(offsets, axis=1) < radius_limit
        if inside.sum() < 32:
            break
        height = float(np.median(vertices[inside, 1]))
    return height


def radii_by_axis(vertices: np.ndarray, axis: np.ndarray, axis_height: float) -> tuple[np.ndarray, np.ndarray]:
    """返回 (轴向坐标, 到轴线的半径)，轴线过 (0, axis_height, 0) 且水平。"""
    origin = np.array([0.0, axis_height, 0.0])
    axial = (vertices - origin) @ axis
    offsets = (vertices - origin) - np.outer(axial, axis)
    return axial, np.linalg.norm(offsets, axis=1)


def front_direction(vertices: np.ndarray, axis: np.ndarray, axis_height: float) -> np.ndarray:
    """判前端：管身两端各取一段，平均半径更大的一端是遮光罩（前端）。"""
    axial, radius = radii_by_axis(vertices, axis, axis_height)
    span = axial.max() - axial.min()
    positive = radius[axial > axial.max() - FRONT_PROBE_FRACTION * span].mean()
    negative = radius[axial < axial.min() + FRONT_PROBE_FRACTION * span].mean()
    print(f"  两端平均半径：+轴 {positive:.3f} m / −轴 {negative:.3f} m")
    return axis if positive >= negative else -axis


def subset(mesh: trimesh.Trimesh, faces_mask: np.ndarray, material) -> trimesh.Trimesh:
    """按面掩膜取子网格，UV 与材质沿用（顶点压缩后重排，未用到的顶点丢掉）。"""
    vertices = np.asarray(mesh.vertices, dtype=float)
    faces = np.asarray(mesh.faces)
    uv = np.asarray(mesh.visual.uv, dtype=float)
    used = np.unique(faces[faces_mask])
    remap = np.full(len(vertices), -1, dtype=np.int64)
    remap[used] = np.arange(len(used))
    part = trimesh.Trimesh(vertices[used], remap[faces[faces_mask]], process=False)
    part.visual = trimesh.visual.TextureVisuals(uv=uv[used], material=material)
    return part


def downsample_material(material, name: str):
    """贴图降到 1024² JPEG；顺带把 Tripo 默认的 metallic 0 提到一点，避免整机像塑料。"""
    albedo = getattr(material, "baseColorTexture", None)
    if albedo is None:
        return material
    albedo = albedo.convert("RGB")
    if max(albedo.size) > TEXTURE_SIZE:
        albedo = albedo.resize((TEXTURE_SIZE, TEXTURE_SIZE), Image.LANCZOS)
    buffer = io.BytesIO()
    albedo.save(buffer, format="JPEG", quality=TEXTURE_QUALITY, subsampling=0)
    buffer.seek(0)
    albedo = Image.open(buffer)
    albedo.load()
    return trimesh.visual.material.PBRMaterial(
        name=name,
        baseColorFactor=[1.0, 1.0, 1.0, 1.0],
        baseColorTexture=albedo,
        metallicFactor=0.25,
        roughnessFactor=0.55,
    )


def parities_inside(points: np.ndarray, triangles: np.ndarray, direction: np.ndarray) -> np.ndarray:
    """沿 `direction` 对每个点做射线奇偶测试（Möller–Trumbore），奇数交点 ⇒ 在网格内。

    本机没有 rtree / embree，`trimesh.contains` 直接抛 ModuleNotFoundError，所以自己算。
    单一方向在掠射面上会误判，调用方用两个不共线方向取交集（见 [pitch_clearance_range]）。
    """
    origin = triangles[:, 0]
    edge1 = triangles[:, 1] - origin
    edge2 = triangles[:, 2] - origin
    cross = np.cross(np.broadcast_to(direction, edge2.shape), edge2)
    determinant = (edge1 * cross).sum(axis=1)
    keep = np.abs(determinant) > 1e-9
    origin, edge1, edge2, cross, determinant = (
        origin[keep],
        edge1[keep],
        edge2[keep],
        cross[keep],
        determinant[keep],
    )
    inverse = 1.0 / determinant
    result = np.zeros(len(points), dtype=bool)
    for start in range(0, len(points), 200):
        block = points[start : start + 200]
        offset = block[:, None, :] - origin[None, :, :]
        u = (offset * cross[None, :, :]).sum(axis=2) * inverse[None, :]
        q = np.cross(offset, edge1[None, :, :])
        v = (q * direction[None, None, :]).sum(axis=2) * inverse[None, :]
        t = (q * edge2[None, :, :]).sum(axis=2) * inverse[None, :]
        hit = (u >= 0) & (v >= 0) & (u + v <= 1) & (t > 1e-9)
        result[start : start + len(block)] = (hit.sum(axis=1) % 2) == 1
    return result


def pitch_clearance_range(
    mount: trimesh.Trimesh, tube: trimesh.Trimesh, joint: np.ndarray, step: int = 10
) -> tuple[int, int, list[tuple[int, int]]]:
    """逐 `step` 度量镜筒的安全仰角，返回 (区间下端, 区间上端, 全部读数)。

    取样点排除关节 0.16 m 内的顶点：那里本来就贴着鞍座，两种判据都会给出噪声。
    只有**两个不共线方向都判"在内"**才算穿插 —— 单一方向在掠射面上会误报（实测 +X 方向
    在 0° 报 43 个点，换 +Y 只剩 8 个，交集 7 个）。

    判"安全"留少量容差：鞍座附近的顶点在相邻角度之间 0↔4 个来回跳，这是取样噪声，
    不是真的扎进去。真正的失败是量级变化（+80° 起 87 个点），不是个位数。
    """
    triangles = np.asarray(mount.triangles, dtype=float)
    points = np.asarray(tube.vertices, dtype=float)
    points = points[np.linalg.norm(points, axis=1) > 0.16][::3]
    first = np.array([0.35, 0.90, 0.25])
    second = np.array([-0.50, 0.62, 0.60])
    first /= np.linalg.norm(first)
    second /= np.linalg.norm(second)

    readings: list[tuple[int, int]] = []
    for angle in range(-90, 121, step):
        rotation = trimesh.transformations.rotation_matrix(np.radians(angle), [1.0, 0.0, 0.0])[:3, :3]
        world = points @ rotation.T + joint
        buried = int((parities_inside(world, triangles, first) & parities_inside(world, triangles, second)).sum())
        readings.append((angle, buried))
        print(f"  俯仰 {angle:+.0f}°：{'OK ' if buried <= SAMPLING_NOISE_POINTS else 'HIT'} 穿进支架的取样点 {buried}")

    # 取「包含 0°（静止位姿）的那一段连续安全区」：区间必须是从静止位姿往两边都能连续走到的角度，
    # 不能把 +120° 这种远处的孤立绿点算进来（那里的镜筒已经翻到背面，产品不会用）。
    safe_angles = [angle for angle, buried in readings if buried <= SAMPLING_NOISE_POINTS]
    low = high = 0
    for angle in range(0, -91, -step):
        if angle in safe_angles:
            low = angle
        else:
            break
    for angle in range(0, 121, step):
        if angle in safe_angles:
            high = angle
        else:
            break
    return low, high, readings


def register(
    asset_id: str,
    glb_path: Path,
    source_id: str,
    manifest_path: Path,
    params: dict,
    joint: np.ndarray,
    role: str,
) -> None:
    """把拆出来的一份写进 manifest：`task_type=derived`、`credits=0`、不伪造云端 task_id。"""
    import hashlib
    from datetime import datetime, timezone

    import tripo
    import validate_glb

    info = validate_glb.inspect(glb_path)
    problems = validate_glb.check(
        info, max_triangles=8000, expect_height_m=None, max_materials=1, max_texture=1024, allow_skin=False
    )
    for problem in problems:
        print(f"[warn] {asset_id}: {problem}")

    manifest = tripo.load_manifest(manifest_path)
    category, name, variant = asset_id.split("/")
    manifest["assets"][asset_id] = {
        "id": asset_id,
        "category": category,
        "name": name,
        "variant": int(variant.lstrip("v")),
        "tags": ["instrument", "telescope", "derived", role],
        "prompt": None,
        "params": params,
        "task_id": None,
        "task_type": "derived",
        "credits": 0.0,
        "files": {"glb": tripo.rel(glb_path), "preview": None},
        "sha256": hashlib.sha256(glb_path.read_bytes()).hexdigest(),
        "metrics": {
            "triangles": info["triangles"],
            "materials": info["materials"],
            "textures": info["textures"],
            "texture_sizes": info["texture_sizes"],
            "size_m": info["size_m"],
            "skins": info["skins"],
            "animations": info["animations"],
        },
        "spatial": {
            "scale": 1.0,
            # 两份都**不要**再抬升：支架原点在底面、镜筒原点在关节，抬升会双双错位。
            "pivot_bottom_offset_m": 0.0,
            "target_axis": "y",
            "note": (
                "支架：原点在底面中心，直接按 scale 摆放"
                if role == "mount"
                else "镜筒：原点已烘到关节轴心（不是底面），与支架同一世界朝向；挂到支架下 position=0，绕本地 X 旋转即绕关节俯仰"
            ),
        },
        "warnings": problems,
        "derived_from": source_id,
        "created_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    }
    tripo.save_manifest(manifest_path, manifest)
    print(f"[ok  ] manifest += {asset_id}（derived_from={source_id}, credits=0）")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="望远镜拆件：支架 / 镜筒 + 镜筒轴心烘到关节")
    parser.add_argument("source")
    parser.add_argument("--out-dir", required=True)
    parser.add_argument("--stem", default="telescope", help="输出文件名前缀")
    parser.add_argument("--height", type=float, default=1.60, help="整机目标高（米）")
    parser.add_argument("--radius-limit", type=float, default=0.115, help="判镜筒的半径上限（米，按高度缩放前）")
    parser.add_argument("--side", default="small", choices=["plus", "minus", "small"], help="切半镜像保留哪一半")
    parser.add_argument("--no-symmetrize", action="store_true")
    parser.add_argument("--flip", action="store_true", help="前端判定反了时绕 Y 再转 180°")
    parser.add_argument("--check-pitch", action="store_true", help="逐 10° 量俯仰安全区间（慢，约 15 s）")
    parser.add_argument("--asset-id-prefix")
    parser.add_argument("--asset-id-mount", help="登记支架用的资产 id（如 telescope/mount/v1）")
    parser.add_argument("--asset-id-tube", help="登记镜筒用的资产 id（如 telescope/tube/v1）")
    parser.add_argument("--derived-from", help="派生来源 id（如 ship/telescope/v1）")
    parser.add_argument(
        "--manifest",
        type=Path,
        default=Path(__file__).resolve().parent / "manifest.json",
        help="manifest 路径",
    )
    args = parser.parse_args(argv)

    scene = trimesh.load(args.source, force="scene")
    mesh = scene.to_geometry() if hasattr(scene, "to_geometry") else scene
    mesh = mesh.copy()
    original_size = mesh.vertices.max(axis=0) - mesh.vertices.min(axis=0)
    print(f"来源 {args.source}：{len(mesh.faces)} 面，尺寸 {np.round(original_size, 3)}")

    # 切半镜像的前提：切面过原点 ⇒ 先把包围盒中心挪到原点
    mesh.apply_translation(-(mesh.vertices.max(axis=0) + mesh.vertices.min(axis=0)) * 0.5)
    material = getattr(mesh.visual, "material", None)

    vertices = np.asarray(mesh.vertices, dtype=float)
    axis, (axis_height, _) = tube_frame(vertices)
    axis_height = refine_axis_height(vertices, axis, axis_height, args.radius_limit)
    front = front_direction(vertices, axis, axis_height)
    print(f"  管身轴线 {np.round(front, 3)}（指向前端），轴线高度 y = {axis_height:.3f} m")

    # 偏航：让前端方向落到 −Z。绕 Y 转 θ 时 (x,z) → (x cosθ + z sinθ, −x sinθ + z cosθ)，
    # 解 R(θ)·front = (0,0,−1) 得 θ = atan2(front.z, front.x) + π/2（推导见本文件顶部说明）。
    yaw = float(np.arctan2(front[2], front[0]) + np.pi * 0.5)
    if args.flip:
        yaw += np.pi
    mesh.apply_transform(trimesh.transformations.rotation_matrix(yaw, [0.0, 1.0, 0.0]))
    print(f"  偏航 {np.degrees(yaw):.1f}°（前端 → −Z）")

    # 旋转后重估轴线：**过轴线的竖直平面才是镜像面**。
    # 用包围盒中心当镜像面会切在筒壁侧面（实测面数 764 / 7059，切出来没有镜筒）。
    vertices = np.asarray(mesh.vertices, dtype=float)
    _, (axis_height, axis_x) = tube_frame(vertices)
    axis_height = refine_axis_height(vertices, np.array([0.0, 0.0, -1.0]), axis_height, args.radius_limit)
    print(f"  旋转后轴线：x = {axis_x:.4f} m，y = {axis_height:.4f} m")

    # 尺度：等比缩到目标高（管身是圆截面，横纵不能分开拉伸）
    size = mesh.vertices.max(axis=0) - mesh.vertices.min(axis=0)
    scale_factor = args.height / size[1]
    mesh.apply_scale(scale_factor)
    low, high = mesh.vertices.min(axis=0), mesh.vertices.max(axis=0)
    # X 对齐到管身轴线（不是包围盒中心），Z 用包围盒中心，Y 落地
    mesh.apply_translation([-axis_x * scale_factor, -low[1], -(low[2] + high[2]) * 0.5])
    print(f"  缩放 {scale_factor:.3f}×（1.000 m → {args.height:.3f} m 高）")

    vertices = np.asarray(mesh.vertices, dtype=float)
    if not args.no_symmetrize:
        clipped_vertices, clipped_faces, clipped_uv = symmetrize(mesh, 0, args.side)
        symmetry_mesh = trimesh.Trimesh(vertices=clipped_vertices, faces=clipped_faces, process=False)
        symmetry_mesh.visual = trimesh.visual.TextureVisuals(uv=clipped_uv, material=material)
        mesh = symmetry_mesh

    # 镜像之后管身轴线一定是 −Z（镜像不改 Z）。**高度必须在缩放 + 平移之后重估**：
    # 落地平移会把 y 整体抬高，直接拿缩放前的数值乘比例会差一个 `-min_y` 的偏移。
    axial_direction = np.array([0.0, 0.0, -1.0])
    vertices = np.asarray(mesh.vertices, dtype=float)
    faces = np.asarray(mesh.faces)
    _, (axis_height, _) = tube_frame(vertices)
    axis_height = refine_axis_height(vertices, axial_direction, axis_height, args.radius_limit * scale_factor)
    axial, radius = radii_by_axis(vertices, axial_direction, axis_height)
    radius_limit = args.radius_limit * scale_factor

    face_radius = radius[faces].max(axis=1)
    tube_mask = face_radius < radius_limit
    print(f"  拆件：镜筒 {int(tube_mask.sum())} 面 / 支架 {int((~tube_mask).sum())} 面（半径上限 {radius_limit:.3f} m）")
    if not tube_mask.any() or tube_mask.all():
        raise SystemExit("拆件失败：半径判据没有分出两个部分，调 --radius-limit")

    # 关节轴心：y 取管身轴线高度（旋转轴就是过这根线、沿 X 的轴），z 取叉架中心。
    # 叉架 = 支架里高度在轴线附近的顶点；三脚架与立柱的高度远低于它，不会干扰。
    mount_vertices = vertices[np.isin(np.arange(len(vertices)), np.unique(faces[~tube_mask]))]
    yoke = mount_vertices[np.abs(mount_vertices[:, 1] - axis_height) < 0.10 * args.height]
    joint_z = float(np.median(yoke[:, 2])) if len(yoke) else 0.0
    joint = np.array([0.0, axis_height, joint_z])
    print(f"  关节轴心 (0, {joint[1]:.4f}, {joint[2]:.4f}) m，旋转轴 = 本地 X")

    material = downsample_material(material, args.stem)
    mount = subset(mesh, ~tube_mask, material)
    tube = subset(mesh, tube_mask, material)
    # 镜筒原点 = 关节：几何整体平移 −关节，接线时 position 写 0 就能对位
    tube.apply_translation(-joint)

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    mount_path = out_dir / f"{args.stem}_mount.glb"
    tube_path = out_dir / f"{args.stem}_tube.glb"
    mount.export(mount_path, file_type="glb")
    tube.export(tube_path, file_type="glb")

    for name, path, part in (("支架", mount_path, mount), ("镜筒", tube_path, tube)):
        verts = np.asarray(part.vertices, dtype=float)
        size = verts.max(axis=0) - verts.min(axis=0)
        print(
            f"[ok  ] {name} {path.name}  {len(part.faces)} 面  "
            f"尺寸 {size[0]:.3f} × {size[1]:.3f} × {size[2]:.3f} m  "
            f"{path.stat().st_size / 1024:.1f} KB"
        )

    mount_low = np.asarray(mount.vertices, dtype=float).min(axis=0)
    print(f"       支架底面 y = {mount_low[1]:.4f}（应为 0）")
    if args.check_pitch:
        low_angle, high_angle, _ = pitch_clearance_range(mount, tube, joint)
        print(f"       实测俯仰安全区间：{low_angle}° … {high_angle}°（0° = 镜筒水平）")

    shared_params = {
        "tool": "tools/tripo3d/split_telescope.py",
        "source_height_m": args.height,
        "radius_limit_m": round(radius_limit, 4),
        "joint_m": [round(float(value), 5) for value in joint],
        "rotation_axis": "local X",
        "texture_size": TEXTURE_SIZE,
        "mirror_side": None if args.no_symmetrize else args.side,
    }
    if args.asset_id_mount or args.asset_id_tube:
        if not (args.asset_id_mount and args.asset_id_tube and args.derived_from):
            raise SystemExit("登记需要同时给 --asset-id-mount / --asset-id-tube / --derived-from")
        register(args.asset_id_mount, mount_path, args.derived_from, args.manifest, shared_params, joint, "mount")
        register(args.asset_id_tube, tube_path, args.derived_from, args.manifest, shared_params, joint, "tube")

    print(
        json.dumps(
            {
                "source": args.source,
                "stem": args.stem,
                "height_m": args.height,
                **shared_params,
                "mount": {"file": mount_path.name, "triangles": int(len(mount.faces))},
                "tube": {"file": tube_path.name, "triangles": int(len(tube.faces))},
            },
            ensure_ascii=False,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
