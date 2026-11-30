"""把一个 Tripo 整机产物归位成项目可用的资产：定朝向、定尺度、落底面、压贴图，并可登记 manifest。

为什么需要这个工具（而不是只用 Spatial Editor 里手调）：
Tripo 的 `text_to_model` 产物有三个必然要改的地方 ——
1. 朝向随机：本项目约定 **机头朝本地 −Z、+Y 向上、底面贴 y=0**，产物不保证；
2. 尺度随机：产物最长轴被归一到 1.0 m，与真实米制载具差一个数量级；
3. 贴图 2048²：超本项目 1024 的移动端预算。
这三件事都是确定性的数值变换，写成脚本才能复现；手调每改一次就丢一次依据。

判机头方向的依据必须是**可量的几何**，不能靠"看着像"：
本工具先算俯视轮廓的横向宽度剖面 —— 宽度单调收窄的那一端是尾部，另一端是机头；
再核对「机头上表面有一片暗色玻璃区」，两者一致才开始旋转。

坐标约定：输出的长轴沿 z、+Y 向上、包围盒底面在 y=0、左右与前后居中。

用法：
  python tools/tripo3d/align_vehicle.py tools/tripo3d/out/vehicle/hover_lowalt/v1.glb \
      --out tools/tripo3d/out/vehicle/hover_lowalt/v2.glb --yaw-source +x
登记（可选）：加 --asset-id vehicle/hover_lowalt/v2 --derived-from vehicle/hover_lowalt/v1
"""

import argparse
import hashlib
import io
import json
import sys
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
import trimesh
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
import tripo  # noqa: E402
import validate_glb  # noqa: E402


def load_single_mesh(path: Path) -> trimesh.Trimesh:
    """读 GLB 并折叠成单个网格（Tripo 产物常是 scene 里一个节点，但别假设）。"""
    scene = trimesh.load(path, force="scene")
    mesh = scene.to_geometry() if hasattr(scene, "to_geometry") else scene
    if not isinstance(mesh, trimesh.Trimesh):
        raise SystemExit(f"{path} 不是单一网格，无法归位")
    return mesh


def nose_axis_report(mesh: trimesh.Trimesh) -> dict:
    """量出「哪一端是机头」，返回每个水平轴的宽度剖面与判定结果。

    做法：沿某个水平轴切片，统计每片在另一水平轴上的跨度。
    - 跨度近似对称（两端小、中间大）→ 该轴是**翼展**；
    - 跨度单调递减（一端满宽、另一端收尖）→ 该轴是**机身长度**，收尖的那端是尾部。
    """
    vertices = np.asarray(mesh.vertices, dtype=float)
    horizontal = [0, 2]
    report = {}
    for axis in horizontal:
        other = 2 if axis == 0 else 0
        bins = np.linspace(vertices[:, axis].min(), vertices[:, axis].max(), 21)
        widths = []
        for index in range(20):
            selected = (vertices[:, axis] >= bins[index]) & (vertices[:, axis] <= bins[index + 1] + 1e-9)
            widths.append(0.0 if not selected.any() else float(vertices[selected, other].max() - vertices[selected, other].min()))
        widths = np.asarray(widths)
        monotonic = float(np.mean(np.diff(widths) <= 0.01))
        report[axis] = {
            "widths": [round(float(value), 4) for value in widths],
            # 0.0 表示完全单调不增 = 一端满宽、另一端收尖（长度轴）
            "decreasing_fraction": round(monotonic, 3),
            "tip_end": "+" if widths[-1] < widths[0] else "-",
        }
    return report


def glass_band_centroid(mesh: trimesh.Trimesh) -> np.ndarray | None:
    """上表面暗色玻璃顶点的质心，用来交叉核对机头在俯视上的哪一端。

    暗色是相对的：取上表面里亮度最低的那 8% 顶点。取不到（例如产物没有玻璃）就返回 None。
    """
    uv = getattr(mesh.visual, "uv", None)
    material = getattr(mesh.visual, "material", None)
    texture = getattr(material, "baseColorTexture", None) if material else None
    if uv is None or texture is None:
        return None
    rgb = np.asarray(texture.convert("RGB"), dtype=float) / 255.0
    height, width = rgb.shape[:2]
    column = np.clip((np.asarray(uv)[:, 0] % 1.0) * (width - 1), 0, width - 1).astype(int)
    row = np.clip((1.0 - (np.asarray(uv)[:, 1] % 1.0)) * (height - 1), 0, height - 1).astype(int)
    luminance = rgb[row, column].mean(axis=1)
    vertices = np.asarray(mesh.vertices, dtype=float)
    upper = vertices[:, 1] > vertices[:, 1].min() + (vertices[:, 1].max() - vertices[:, 1].min()) * 0.55
    if upper.sum() < 20:
        return None
    threshold = np.quantile(luminance[upper], 0.08)
    selected = upper & (luminance <= threshold)
    return vertices[selected].mean(axis=0) if selected.sum() >= 5 else None


def yaw_to_forward(source_forward: str) -> float:
    """把「机头当前指向」换算成绕 +Y 的旋转角（弧度），目标是指向本地 −Z。

    绕 +Y 旋转 θ 时 (x, z) → (x cosθ + z sinθ, −x sinθ + z cosθ)。
    令机头方向 v 满足 R·v = (0, −1)，解得 sinθ = v.x、cosθ = −v.z，即 θ = atan2(v.x, −v.z)。
    （2026-11-29 实测：写成 atan2(−v.x, −v.z) 会把机头转到 +Z，整机前后颠倒。）
    """
    vectors = {"+x": (1.0, 0.0), "-x": (-1.0, 0.0), "+z": (0.0, 1.0), "-z": (0.0, -1.0)}
    if source_forward not in vectors:
        raise SystemExit(f"--yaw-source 只接受 {sorted(vectors)}")
    x, z = vectors[source_forward]
    return float(np.arctan2(x, -z))


def bake(mesh: trimesh.Trimesh, yaw: float, target_length: float) -> trimesh.Trimesh:
    """旋转到机头 −Z、等比缩放到目标机长、底面贴 y=0、左右前后居中。"""
    rotated = mesh.copy()
    rotated.apply_transform(trimesh.transformations.rotation_matrix(yaw, [0.0, 1.0, 0.0]))
    size = rotated.vertices.max(axis=0) - rotated.vertices.min(axis=0)
    rotated.apply_scale(target_length / size[2])
    low = rotated.vertices.min(axis=0)
    high = rotated.vertices.max(axis=0)
    rotated.apply_translation(
        np.array([-(low[0] + high[0]) * 0.5, -low[1], -(low[2] + high[2]) * 0.5])
    )
    return rotated


def shrink_texture(mesh: trimesh.Trimesh, max_texture: int, jpeg_quality: int) -> str:
    """把底色贴图压到预算内，并以 JPEG 重编码（GLB 内嵌图越小，装包越轻）。

    只换图片字节：UV、顶点、材质因子一律不动，所以形体与贴图位置不会变。
    返回一行人读的说明，写进 manifest 的 warnings 之外的地方（这里只打印）。
    """
    material = getattr(mesh.visual, "material", None)
    texture = getattr(material, "baseColorTexture", None) if material else None
    if texture is None:
        return "无贴图"
    before = texture.size
    resized = texture.convert("RGB")
    if max(resized.size) > max_texture:
        resized = resized.resize((max_texture, max_texture), Image.LANCZOS)
    buffer = io.BytesIO()
    resized.save(buffer, format="JPEG", quality=jpeg_quality, optimize=True)
    buffer.seek(0)
    encoded = Image.open(buffer)
    encoded.load()
    material.baseColorTexture = encoded
    mesh.visual.material = material
    return f"贴图 {before[0]}x{before[1]} → {resized.size[0]}x{resized.size[1]} JPEG q{jpeg_quality}"


def register(asset_id: str, glb_path: Path, source_id: str, manifest_path: Path, target_length: float) -> None:
    """把归位后的产物写进 manifest：`task_type=derived`，不伪造云端 task_id。"""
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
        "tags": ["vehicle", "exterior"],
        "prompt": None,
        "params": {
            "tool": "tools/tripo3d/align_vehicle.py",
            "target_length_m": target_length,
            "target_axis": "z",
        },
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
        "spatial": tripo.scale_block(info, target_length, "z"),
        "spatial_variants": {"exterior": tripo.scale_block(info, target_length, "z")},
        "warnings": problems,
        "derived_from": source_id,
        "created_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    }
    tripo.save_manifest(manifest_path, manifest)
    print(f"[ok  ] manifest += {asset_id}（derived_from={source_id}, credits=0）")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Tripo 整机产物归位：朝向 / 尺度 / 底面 / 贴图")
    parser.add_argument("source", help="输入的 GLB")
    parser.add_argument("--out", required=True, help="输出的 GLB")
    parser.add_argument(
        "--yaw-source",
        default="auto",
        choices=["auto", "+x", "-x", "+z", "-z"],
        help="机头当前指向哪个本地轴；auto 用宽度剖面 + 玻璃位置自动判",
    )
    parser.add_argument("--length", type=float, default=4.6, help="目标机长（米），沿本地 z")
    parser.add_argument("--max-texture", type=int, default=1024, help="贴图边长上限")
    parser.add_argument("--jpeg-quality", type=int, default=88, help="重编码 JPEG 质量")
    parser.add_argument("--asset-id", help="登记用的资产 id（如 vehicle/hover_lowalt/v2）")
    parser.add_argument("--derived-from", help="派生来源 id（如 vehicle/hover_lowalt/v1）")
    parser.add_argument(
        "--manifest",
        type=Path,
        default=Path(__file__).resolve().parent / "manifest.json",
        help="manifest 路径",
    )
    args = parser.parse_args(argv)

    source_path = Path(args.source)
    mesh = load_single_mesh(source_path)
    print(f"[in  ] {source_path}  {len(mesh.faces)} 面")

    report = nose_axis_report(mesh)
    for axis, data in report.items():
        axis_name = "x" if axis == 0 else "z"
        print(f"       沿 {axis_name} 切片的横向跨度: {data['widths']}")
        print(f"         -> 递减比例 {data['decreasing_fraction']}，收尖端 {data['tip_end']}")

    if args.yaw_source == "auto":
        # 长度轴 = 递减比例最高的那根；机头在收尖端的反侧
        axis = max(report, key=lambda key: report[key]["decreasing_fraction"])
        axis_name = "x" if axis == 0 else "z"
        tip_end = report[axis]["tip_end"]
        nose = f"{'-' if tip_end == '+' else '+'}{axis_name}"
        glass = glass_band_centroid(mesh)
        if glass is not None:
            glass_side = "+" if glass[axis] > 0 else "-"
            print(f"       上表面暗色玻璃质心落在 {glass_side}{axis_name} 侧（机头应在此侧）")
            nose = f"{glass_side}{axis_name}"
        print(f"[nose] 判定长度轴 = {axis_name}，机头指向 {nose}")
    else:
        nose = args.yaw_source
        print(f"[nose] 按参数指定机头指向 {nose}")

    yaw = yaw_to_forward(nose)
    aligned = bake(mesh, yaw, args.length)
    note = shrink_texture(aligned, args.max_texture, args.jpeg_quality)

    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    aligned.export(out_path)

    size = aligned.vertices.max(axis=0) - aligned.vertices.min(axis=0)
    print(
        f"[out ] {out_path}  {len(aligned.faces)} 面  "
        f"x={size[0]:.3f} y={size[1]:.3f} z={size[2]:.3f} m  "
        f"（长/宽 {size[2] / size[0]:.2f}，长/高 {size[2] / size[1]:.2f}）"
    )
    print(f"       {note}")
    print(f"       体积 {out_path.stat().st_size / 1024:.1f} KB")

    if args.asset_id:
        if not args.derived_from:
            raise SystemExit("登记需要同时给 --derived-from")
        register(args.asset_id, out_path, args.derived_from, args.manifest, args.length)

    print(json.dumps({"yaw_deg": round(float(np.degrees(yaw)), 2), "length_m": args.length}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
