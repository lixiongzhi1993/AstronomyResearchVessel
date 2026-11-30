"""把一个左右不严格对称的整机网格强制成镜像对称，并按参考比例压扁。

为什么需要：Tripo 的 text-to-model 不保证镜像对称（本次三个候选中位镜像距离 3–6 cm，
俯视镜像 IoU 0.58 / 0.81 / 0.86）。用它当整机资产时，"左右不对称" 是会被一眼看出来的
结构性缺陷，靠再生成几次是在赌运气；切成一半再镜像回来是确定性的修法。

只做三件事，不改形体族：
  1. 沿 x=0 切掉一半（携带 UV），保留 --side 指定的那一半，再镜像拼回；
  2. 按 --width / --height 非均匀缩放，把长宽比 / 长高比对齐参考图（默认 4.6 / 2.352 / 1.056 m）；
  3. 归一化：左右前后居中、底部贴 y=0。

UV 必须跟着顶点一起插值：只搬位置会让贴图在新顶点上取错色，
整机就会出现一条沿切缝的花斑。镜像那一半的 UV 原样沿用即可（贴图本身不对称也没关系，
本项目要的是形体对称）。

用法：
  python .tmp-vehicle/symmetrize.py in.glb out.glb [--side +x|-x|small|large]
"""

import argparse

import numpy as np
import trimesh


def clip_half(mesh: trimesh.Trimesh, normal: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray | None]:
    """保留 dot(v, normal) >= 0 的一侧，跨越切面的三角面裁成多边形再扇形三角化。

    返回 (顶点, 面, uv)。这里不用 `trimesh.intersections.slice_mesh_plane`：它依赖 shapely
    （本机没装），而半空间裁剪自己写 40 行就够，还顺带能做 UV 插值。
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


def mirror(vertices: np.ndarray, faces: np.ndarray, uv: np.ndarray, normal: np.ndarray):
    """把网格关于过原点的法线平面反射，并翻转三角形绕序保持外法线朝外。"""
    reflected = vertices - 2.0 * np.outer(vertices @ normal, normal)
    return reflected, faces[:, ::-1], uv


def build(vertices, faces, uv, material):
    """按是否有 UV 组装成带贴图或纯色网格。"""
    mesh = trimesh.Trimesh(vertices=vertices, faces=faces, process=False)
    if uv is not None and material is not None:
        mesh.visual = trimesh.visual.TextureVisuals(uv=uv, material=material)
    elif uv is not None:
        mesh.visual = trimesh.visual.TextureVisuals(uv=uv)
    return mesh


def main() -> int:
    parser = argparse.ArgumentParser(description="强制镜像对称 + 比例拟合")
    parser.add_argument("source")
    parser.add_argument("target")
    parser.add_argument("--side", default="small", choices=["+x", "-x", "small", "large"])
    parser.add_argument("--length", type=float, default=4.6)
    parser.add_argument("--width", type=float, default=2.352)
    parser.add_argument("--height", type=float, default=1.056)
    args = parser.parse_args()

    scene = trimesh.load(args.source, force="scene")
    source = scene.to_geometry() if hasattr(scene, "to_geometry") else scene
    source = source.copy()
    source.apply_translation(-(source.vertices.max(axis=0) + source.vertices.min(axis=0)) * 0.5)
    material = getattr(source.visual, "material", None)

    normal = np.array([1.0, 0.0, 0.0])
    halves = {"+x": clip_half(source, normal), "-x": clip_half(source, -normal)}
    counts = {name: len(data[1]) for name, data in halves.items()}
    print(f"  +x 半 {counts['+x']} 面 / -x 半 {counts['-x']} 面")
    if args.side == "small":
        picked = "+x" if counts["+x"] <= counts["-x"] else "-x"
    elif args.side == "large":
        picked = "+x" if counts["+x"] >= counts["-x"] else "-x"
    else:
        picked = args.side
    vertices, faces, uv = halves[picked]
    print(f"  保留 {picked} 半：{len(faces)} 面")

    mirrored_vertices, mirrored_faces, mirrored_uv = mirror(vertices, faces, uv, normal)
    offset = len(vertices)
    merged_vertices = np.vstack([vertices, mirrored_vertices])
    merged_faces = np.vstack([faces, mirrored_faces + offset])
    merged_uv = np.vstack([uv, mirrored_uv]) if uv is not None else None

    mesh = build(merged_vertices, merged_faces, merged_uv, material)
    mesh.merge_vertices(merge_tex=True, merge_norm=True)

    # 比例拟合：先把长轴（z）缩到目标长，再按目标宽 / 高分别缩放横向与竖向
    size = mesh.vertices.max(axis=0) - mesh.vertices.min(axis=0)
    mesh.apply_scale(args.length / size[2])
    size = mesh.vertices.max(axis=0) - mesh.vertices.min(axis=0)
    mesh.apply_scale([args.width / size[0], 1.0, 1.0])
    size = mesh.vertices.max(axis=0) - mesh.vertices.min(axis=0)
    mesh.apply_scale([1.0, args.height / size[1], 1.0])

    low = mesh.vertices.min(axis=0)
    high = mesh.vertices.max(axis=0)
    mesh.apply_translation(np.array([-(low[0] + high[0]) * 0.5, -low[1], -(low[2] + high[2]) * 0.5]))

    size = mesh.vertices.max(axis=0) - mesh.vertices.min(axis=0)
    print(
        f"  输出 {len(mesh.faces)} 面 / {len(mesh.vertices)} 顶点，"
        f"x={size[0]:.3f} y={size[1]:.3f} z={size[2]:.3f} m"
        f"（长/宽 {size[2] / size[0]:.2f}，长/高 {size[2] / size[1]:.2f}）"
    )
    mesh.export(args.target)
    print(f"  已写出 {args.target}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
