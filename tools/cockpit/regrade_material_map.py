"""Re-author the metallic-roughness map into two independent axes.

Why this exists
---------------
`fit_mr_relation.py` proves the three cockpit assets ship a *one-dimensional*
MR map: ``metallic = a - b * roughness`` with R^2 = 0.9998. That means the
material can only move along a single line — "shinier" is always "more metal".
A console has at least three materials on that surface (brushed metal housing,
painted panel, rubber grip), so no factor multiplier can ever make it read
correctly. `material_stats.py` measured the effect of roughnessFactor from 1.0
to 0.65: mean luminance 0.251 -> 0.255. Nothing.

What this tool does
-------------------
Keeps the albedo bytes *identical* and rewrites only the MR map, using the
albedo as a classifier:

- metal = neutral colour (low saturation) and not pitch black;
- metal roughness is compressed into the 0.08–0.55 band (metal reflects, so it
  must be smooth enough to show a highlight);
- dielectric roughness stays high (0.25–0.95) so paint and rubber never
  out-shine the metal.

The original map's spatial variation still drives both channels, so a region
that was rougher before stays rougher now.

Usage (writes a candidate, never overwrites the shipped asset):
    python tools/cockpit/regrade_material_map.py \
        app/src/main/assets/cockpit/console.glb \
        tools/cockpit/out/mr-regrade/console.glb
"""

from __future__ import annotations

import argparse
import io
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402

# 判据常量：数值由「控制台常见材质」定，不是拟合出来的。
# 饱和度 0.18 以内视为中性色（喷漆面板的彩色会超过它）；
# 明度 0.06 以下视为黑底 / 缝隙，不做金属。
NEUTRAL_SATURATION = 0.18
DARK_VALUE_LIMIT = 0.06
BRIGHT_VALUE_LIMIT = 0.20
METAL_MAX = 0.90
METAL_ROUGHNESS_BASE = 0.10
METAL_ROUGHNESS_SCALE = 0.45
METAL_ROUGHNESS_LIMIT = 0.55
DIELECTRIC_ROUGHNESS_BASE = 0.30
DIELECTRIC_ROUGHNESS_SCALE = 0.70
DIELECTRIC_ROUGHNESS_FLOOR = 0.25


def smoothstep(edge0: float, edge1: float, values: np.ndarray) -> np.ndarray:
    """标准 smoothstep：把 [edge0, edge1] 映射到 [0, 1]。"""
    scaled = np.clip((values - edge0) / max(edge1 - edge0, 1e-6), 0.0, 1.0)
    return scaled * scaled * (3.0 - 2.0 * scaled)


def regrade(
    albedo: np.ndarray,
    original: np.ndarray,
    metal_max: float = METAL_MAX,
    metal_roughness_limit: float = METAL_ROUGHNESS_LIMIT,
) -> np.ndarray:
    """返回新的 MR 图（uint8，RGB）。

    ``albedo`` 与 ``original`` 必须是同一分辨率、同一 UV。albedo 只用于分类，
    新图的颜色信息一个像素都不来自它 —— 这是「贴图不变」的具体含义。

    ``metal_max`` / ``metal_roughness_limit`` 是两个口味旋钮：前者决定金属感上限，
    后者决定金属更亮还是更哑，默认值见文件头常量。
    """
    max_channel = albedo.max(axis=2)
    min_channel = albedo.min(axis=2)
    saturation = (max_channel - min_channel) / np.maximum(max_channel, 1e-6)

    neutral = 1.0 - np.clip(saturation / NEUTRAL_SATURATION, 0.0, 1.0)
    bright_enough = smoothstep(DARK_VALUE_LIMIT, BRIGHT_VALUE_LIMIT, max_channel)
    metal = metal_max * neutral * bright_enough

    source_roughness = np.clip(original[..., 1], 0.0, 1.0)
    metal_roughness = np.clip(
        METAL_ROUGHNESS_BASE + METAL_ROUGHNESS_SCALE * source_roughness, 0.08, metal_roughness_limit
    )
    dielectric_roughness = np.clip(
        DIELECTRIC_ROUGHNESS_BASE + DIELECTRIC_ROUGHNESS_SCALE * source_roughness,
        DIELECTRIC_ROUGHNESS_FLOOR,
        0.95,
    )
    roughness = metal * metal_roughness + (1.0 - metal) * dielectric_roughness

    output = np.empty_like(original)
    output[..., 0] = original[..., 0]  # R 通道（glTF 里是 occlusion）原样保留
    output[..., 1] = roughness
    output[..., 2] = metal
    return np.clip(output * 255.0 + 0.5, 0, 255).astype(np.uint8)


def main() -> int:
    """Rewrite the MR map of one GLB and assert the albedo is untouched."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input")
    parser.add_argument("output")
    parser.add_argument(
        "--metal-max",
        type=float,
        default=METAL_MAX,
        help="金属度上限。0.90 = 强金属；0.65 更保守，避免浅灰贴图变成镜面白",
    )
    parser.add_argument(
        "--metal-roughness-limit",
        type=float,
        default=METAL_ROUGHNESS_LIMIT,
        help="金属粗糙度上限。压低到 0.45 更亮；放宽到 0.65 更哑",
    )
    args = parser.parse_args()

    source_path = pathlib.Path(args.input).resolve()
    target_path = pathlib.Path(args.output).resolve()
    if source_path == target_path:
        raise SystemExit("输出不能覆盖输入：先写候选文件，验收通过再替换")

    doc, binary = glb_io.read_glb(source_path)
    pbr = doc["materials"][0]["pbrMetallicRoughness"]

    albedo_index = doc["textures"][pbr["baseColorTexture"]["index"]]["source"]
    mr_texture_index = doc["textures"][pbr["metallicRoughnessTexture"]["index"]]["source"]
    albedo_bytes = glb_io.image_bytes(doc, binary, albedo_index)
    mr_bytes = glb_io.image_bytes(doc, binary, mr_texture_index)

    albedo_image = Image.open(io.BytesIO(albedo_bytes)).convert("RGB")
    mr_image = Image.open(io.BytesIO(mr_bytes)).convert("RGB")
    # 分类分辨率必须跟 MR 图一致：UV 相同，重采样 albedo 到 MR 尺寸即可对齐
    if albedo_image.size != mr_image.size:
        albedo_image = albedo_image.resize(mr_image.size, Image.LANCZOS)

    albedo = np.asarray(albedo_image, dtype=np.float64) / 255.0
    original = np.asarray(mr_image, dtype=np.float64) / 255.0
    regraded = regrade(
        albedo,
        original,
        metal_max=args.metal_max,
        metal_roughness_limit=args.metal_roughness_limit,
    )

    buffer = io.BytesIO()
    Image.fromarray(regraded, mode="RGB").save(buffer, format="PNG", optimize=True)
    mr_png = buffer.getvalue()

    before = {
        "roughness": float(original[..., 1].mean()),
        "metallic": float(original[..., 2].mean()),
    }

    view = doc["images"][mr_texture_index]["bufferView"]
    rebuilt, _ = glb_io.rebuild_bin(doc, binary, replaced={view: mr_png})
    target_path.parent.mkdir(parents=True, exist_ok=True)
    glb_io.write_glb(target_path, doc, rebuilt)

    check_doc, check_binary = glb_io.read_glb(target_path)
    if glb_io.image_bytes(check_doc, check_binary, albedo_index) != albedo_bytes:
        raise SystemExit("基础色贴图字节变了 —— 这个工具只该改 MR 图")

    check_mr = np.asarray(
        Image.open(io.BytesIO(glb_io.image_bytes(check_doc, check_binary, mr_texture_index))).convert("RGB"),
        dtype=np.float64,
    ) / 255.0
    print(f"{source_path.name} -> {target_path.name}")
    print(f"  基础色贴图: 逐字节与输入一致（{len(albedo_bytes)} B）")
    print(f"  粗糙度均值 {before['roughness']:.3f} -> {check_mr[..., 1].mean():.3f}")
    print(f"  金属度均值 {before['metallic']:.3f} -> {check_mr[..., 2].mean():.3f}")
    print(f"  金属度 / 粗糙度相关系数 -> {np.corrcoef(check_mr[..., 2].ravel(), check_mr[..., 1].ravel())[0, 1]:+.3f}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
