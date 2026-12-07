"""量现役 Tripo 座舱件的三件事：包围盒、调色板、连通块分解。

**为什么需要它**：程序化重建的目标是"贴合现役外观"，而"外观"在文档里必须能被复验 ——
写下"参照物的握把是前后长、扁而低"这句话，得有一条命令能重新量出这些数字，
否则下一版改完就只剩印象。

三段输出分别对应三类结论：

| 段 | 用来判断 |
| --- | --- |
| 包围盒 / 半轴 | 目标世界尺寸（`spatial.scale` 换算的基数），以及"高度预算花在哪一层" |
| 调色板（暗部 / 中间调 / 亮部 + 高饱和占比） | 配色该不该带彩色件；重建版的图集配色取的就是这三档灰 |
| 连通块（按面数排序，报各自包围盒） | 这到底是"一根杆"还是"两个前后长的握把" —— 整体包围盒看不出件数 |

连通块一段同时报 PCA 主轴：Tripo 网格很碎（几百块），单看包围盒容易被倾斜的薄片误导，
主轴能说明"这块薄的扁的是沿 X 摊开还是沿 Z 摊开"。

用法：
    python tools/asset/measure_control_reference.py app/src/main/assets/cockpit/throttle.glb
    python tools/asset/measure_control_reference.py app/src/main/assets/cockpit/joystick.glb --components 6
"""

from __future__ import annotations

import argparse
import io
import sys
from pathlib import Path

import numpy as np
import trimesh
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tripo3d"))
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "cockpit"))

import glb_io  # noqa: E402
from render_preview import gather_triangles  # noqa: E402

LUMINANCE = np.array([0.2126, 0.7152, 0.0722])
TONES = (("暗部", 0.00, 0.16), ("中间调", 0.16, 0.45), ("亮部", 0.45, 1.01))


def report_bounds(triangles) -> None:
    """包围盒与三轴尺寸。最长轴在 Tripo 输出里被归一到 1.000，所以这些数就是比例。"""
    points = np.concatenate([triangle["positions"] for triangle in triangles])
    low, high = points.min(0), points.max(0)
    size = high - low
    print("\n-- 包围盒（GLB 原始单位）--")
    print(f"  min {np.round(low, 4).tolist()}   max {np.round(high, 4).tolist()}")
    print(f"  尺寸 X×Y×Z = {size[0]:.4f} × {size[1]:.4f} × {size[2]:.4f}")
    print(f"  最长轴归一到 1.0 的比例系数 = {1.0 / float(size.max()):.4f}（现役 deploy 口径另取目标高度）")


def report_palette(source: Path) -> None:
    """按亮度分三档报代表色，并统计高饱和像素占比。

    高饱和占比决定"要不要彩色件"：参照物只有 ~1% 且几乎全黑时，重建版再放琥珀 button
    就是"另起炉灶"，不是"贴合"。
    """
    doc, binary = glb_io.read_glb(source)
    image = doc.get("images", [None])[0]
    if image is None:
        print("\n-- 贴图：无 --")
        return
    blob = glb_io.image_bytes(doc, binary, 0)
    picture = Image.open(io.BytesIO(blob)).convert("RGB")
    pixels = np.asarray(picture, dtype=np.float64).reshape(-1, 3) / 255.0
    luminance = pixels @ LUMINANCE

    print(f"\n-- 基础色贴图 {picture.size[0]}×{picture.size[1]}（{image.get('mimeType')}）--")
    for label, low, high in TONES:
        mask = (luminance >= low) & (luminance < high)
        share = float(mask.mean()) * 100.0
        if share < 0.5:
            continue
        mean = pixels[mask].mean(0)
        hex_code = "#" + "".join(f"{int(round(value * 255)):02x}" for value in mean)
        print(f"  {label}：{share:5.1f}%  均值 {hex_code}")

    brightest = pixels[luminance >= max(0.45, float(np.percentile(luminance, 99)))]
    if len(brightest):
        mean = brightest.mean(0)
        hex_code = "#" + "".join(f"{int(round(value * 255)):02x}" for value in mean)
        print(f"  p99 亮部：{hex_code}")

    max_channel = pixels.max(1)
    min_channel = pixels.min(1)
    saturation = np.where(max_channel > 1e-6, (max_channel - min_channel) / np.maximum(max_channel, 1e-6), 0.0)
    colorful_share = float((saturation > 0.35).mean()) * 100.0
    print(f"  高饱和像素（S>0.35）占比 {colorful_share:.1f}%")


def report_components(source: Path, limit: int) -> None:
    """连通块分解：按面数排序，报包围盒 + PCA 主轴（3σ 口径的近似长度）。"""
    scene = trimesh.load(source, force="scene")
    meshes = []
    for node_name in scene.graph.nodes_geometry:
        transform, geometry_name = scene.graph[node_name]
        mesh = scene.geometry[geometry_name].copy()
        mesh.apply_transform(transform)
        meshes.append(mesh)
    combined = trimesh.util.concatenate(meshes)
    parts = combined.split(only_watertight=False)
    parts.sort(key=lambda part: -len(part.faces))

    print(f"\n-- 连通块：{len(parts)} 块，按面数取前 {limit} --")
    for index, part in enumerate(parts[:limit]):
        vertices = part.vertices
        center = vertices.mean(0)
        low, high = part.bounds
        cov = np.cov((vertices - center).T)
        eigenvalues, eigenvectors = np.linalg.eigh(cov)
        order = np.argsort(-eigenvalues)
        spreads = np.sqrt(eigenvalues[order]) * 3.46
        axes = eigenvectors[:, order]
        axis_names = []
        for axis_index in range(3):
            vector = axes[:, axis_index]
            dominant = int(np.argmax(np.abs(vector)))
            axis_names.append(f"{'XYZ'[dominant]}{'+' if vector[dominant] >= 0 else '-'}")
        print(
            f"  [{index:02d}] 面 {len(part.faces):5d}  包围盒 {np.round(high - low, 3).tolist()}  "
            f"中心 {np.round(center, 3).tolist()}"
        )
        print(
            f"       主轴 {' / '.join(axis_names)}  3σ 长度 {np.round(spreads, 3).tolist()}"
        )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="量现役 Tripo 座舱件：包围盒 / 调色板 / 连通块")
    parser.add_argument("source", type=Path)
    parser.add_argument("--components", type=int, default=5, help="报前 N 个连通块")
    args = parser.parse_args(argv)

    doc, binary = glb_io.read_glb(args.source)
    triangles = gather_triangles(doc, binary)
    print(f"{args.source.name}: {len(triangles)} triangles, {len(doc.get('nodes', []))} nodes")

    report_bounds(triangles)
    report_palette(args.source)
    report_components(args.source, args.components)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
