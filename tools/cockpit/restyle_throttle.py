"""把 Grab3D 的 CC0 手刹杆重涂成飞船加速推杆，并压到一体机预算。

原始模型是「cognac 皮革握把 + 奶油色缝线 + 镀铬环 + 珊瑚色按钮 + 黑色皮套」的
汽车手刹，几何质量（7,170 面、独立转轴节点）适合当推杆，但配色是暖色复古风。
本脚本只改材质，不动任何顶点：

- 握把：深炭黑橡胶，保留皮革的褶皱明暗；
- 缝线：冷白，作为握把上的细亮线（保留可读的工艺感）；
- 镀铬环：压成拉丝钢；
- 珊瑚按钮：改成高饱和琥珀色，作为唯一的暖色操作点；
- 底座：冷石墨灰，镀铬边框压成暗钢；
- 额外生成 1024² 的 metallic-roughness 贴图：亮而中性的像素（镀铬件）判为金属，
  皮革 / 橡胶判为电介质，避免皮革反光成塑料。

同时删掉 normal / 原 metallic-roughness 贴图，只保留 base color + 自生成 MR，
把每张 2048² 纹理压到 1024²，一体机显存占用减半以上。
"""
from __future__ import annotations

import argparse
import io
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402

TEXTURE_SIDE = 1024


def decode_image(blob: bytes) -> np.ndarray:
    """图片字节 → RGB float [0,1]。"""
    image = Image.open(io.BytesIO(blob)).convert("RGB")
    return np.asarray(image, dtype=np.float64) / 255.0


def resize(image: np.ndarray, side: int = TEXTURE_SIDE) -> np.ndarray:
    """统一压到 1024²；原图是 2048²，一体机显存敏感。"""
    array = np.clip(image * 255.0, 0, 255).astype(np.uint8)
    resized = Image.fromarray(array).resize((side, side), Image.LANCZOS)
    return np.asarray(resized, dtype=np.float64) / 255.0


def encode_jpeg(rgb: np.ndarray, quality: int = 88) -> bytes:
    """写 JPEG 字节；底图不透明，不需要 PNG 的体积。"""
    buffer = io.BytesIO()
    Image.fromarray(np.clip(rgb * 255.0, 0, 255).astype(np.uint8)).save(buffer, format="JPEG", quality=quality)
    return buffer.getvalue()


def recolor_body(rgb: np.ndarray) -> np.ndarray:
    """底座：灰塑料 → 冷石墨；亮镀铬边框 → 暗钢；皮套保持近黑。"""
    hsv = cv2.cvtColor(np.clip(rgb * 255, 0, 255).astype(np.uint8), cv2.COLOR_RGB2HSV).astype(np.float64)
    hue, sat, val = hsv[..., 0] / 179.0, hsv[..., 1] / 255.0, hsv[..., 2] / 255.0

    output_hue = np.full_like(hue, 0.58)
    output_sat = np.clip(sat * 0.45, 0.02, 0.16)
    output_val = np.clip(val * 0.72, 0.02, 0.92)

    # 镀铬边框：原图里低饱和 + 高明度；压成偏亮的钢，而不是镜面白。
    chrome = (sat < 0.12) & (val > 0.55)
    output_hue[chrome] = 0.58
    output_sat[chrome] = 0.06
    output_val[chrome] = np.clip(0.36 + val[chrome] * 0.42, 0.40, 0.80)

    result = np.stack([output_hue * 179.0, output_sat * 255.0, output_val * 255.0], axis=-1)
    return cv2.cvtColor(np.clip(result, 0, 255).astype(np.uint8), cv2.COLOR_HSV2RGB).astype(np.float64) / 255.0


def recolor_lever(rgb: np.ndarray) -> np.ndarray:
    """推杆：皮革 → 深炭黑橡胶；缝线 → 冷白细线；镀铬 → 拉丝钢；珊瑚按钮 → 琥珀。"""
    hsv = cv2.cvtColor(np.clip(rgb * 255, 0, 255).astype(np.uint8), cv2.COLOR_RGB2HSV).astype(np.float64)
    hue, sat, val = hsv[..., 0] / 179.0, hsv[..., 1] / 255.0, hsv[..., 2] / 255.0

    # 皮革是暖棕（hue≈0.05–0.10, sat≈0.35–0.65）；按钮是红珊瑚（hue≈0.97–0.03, sat≥0.55）。
    leather = (sat >= 0.22) & (hue > 0.035) & (hue < 0.16) & (val > 0.12)
    coral = ((hue < 0.035) | (hue > 0.95)) & (sat >= 0.45) & (val > 0.35)
    stitch = (sat < 0.22) & (val > 0.62)
    chrome = (sat < 0.20) & (val > 0.45)

    output_hue = np.full_like(hue, 0.60)
    output_sat = np.full_like(sat, 0.08)
    output_val = np.clip(val * 0.52, 0.012, 0.62)

    # 握把皮革：深橡胶，保留褶皱；稍微偏冷。
    output_hue[leather] = 0.60
    output_sat[leather] = 0.10
    output_val[leather] = np.clip(0.05 + val[leather] * 0.22, 0.03, 0.30)

    # 缝线：冷白细亮线，是握把上唯一的高明度细节。
    output_hue[stitch] = 0.56
    output_sat[stitch] = 0.08
    output_val[stitch] = np.clip(0.45 + val[stitch] * 0.38, 0.48, 0.84)

    # 镀铬环：拉丝钢。
    output_hue[chrome] = 0.58
    output_sat[chrome] = 0.05
    output_val[chrome] = np.clip(0.38 + val[chrome] * 0.32, 0.40, 0.76)

    # 按钮：琥珀色，唯一的暖色，交互时最容易被玩家看见。
    output_hue[coral] = 0.075
    output_sat[coral] = 0.95
    output_val[coral] = np.clip(0.62 + val[coral] * 0.25, 0.66, 0.92)

    result = np.stack([output_hue * 179.0, output_sat * 255.0, output_val * 255.0], axis=-1)
    return cv2.cvtColor(np.clip(result, 0, 255).astype(np.uint8), cv2.COLOR_HSV2RGB).astype(np.float64) / 255.0


def metallic_roughness(rgb: np.ndarray, part: str) -> np.ndarray:
    """从原始底色推断 metallic-roughness：亮中性像素当金属，皮革 / 橡胶当电介质。"""
    hsv = cv2.cvtColor(np.clip(rgb * 255, 0, 255).astype(np.uint8), cv2.COLOR_RGB2HSV).astype(np.float64)
    sat, val = hsv[..., 1] / 255.0, hsv[..., 2] / 255.0

    if part == "body":
        metallic = np.clip((0.55 - sat) * 2.2, 0, 1) * np.clip((val - 0.40) * 2.0, 0, 1)
        roughness = np.clip(0.62 - metallic * 0.30 + (1 - val) * 0.10, 0.22, 0.85)
    else:
        chrome = np.clip((0.30 - sat) * 3.0, 0, 1) * np.clip((val - 0.38) * 2.2, 0, 1)
        metallic = np.where(sat >= 0.45, 0.10, chrome)
        roughness = np.clip(0.72 - chrome * 0.42 + sat * 0.10, 0.24, 0.92)

    # glTF：G = roughness，B = metallic。
    return np.stack([np.zeros_like(metallic), roughness, metallic], axis=-1)


def prune_unused_textures(doc: dict) -> None:
    """删掉不再被材质引用的 texture / image / bufferView，并重映射索引。"""
    materials = doc.get("materials", [])
    used_textures: set[int] = set()
    for material in materials:
        for key in ("normalTexture", "occlusionTexture", "emissiveTexture"):
            if key in material:
                used_textures.add(material[key]["index"])
        pbr = material.get("pbrMetallicRoughness", {})
        for key in ("baseColorTexture", "metallicRoughnessTexture"):
            if key in pbr:
                used_textures.add(pbr[key]["index"])

    textures = doc.get("textures", [])
    kept_texture_indices = sorted(used_textures)
    texture_map = {old: new for new, old in enumerate(kept_texture_indices)}
    used_images = {textures[index]["source"] for index in kept_texture_indices}
    images = doc.get("images", [])
    kept_image_indices = sorted(used_images)
    image_map = {old: new for new, old in enumerate(kept_image_indices)}

    for material in materials:
        for key in ("normalTexture", "occlusionTexture", "emissiveTexture"):
            if key in material:
                material[key]["index"] = texture_map[material[key]["index"]]
        pbr = material.get("pbrMetallicRoughness", {})
        for key in ("baseColorTexture", "metallicRoughnessTexture"):
            if key in pbr:
                pbr[key]["index"] = texture_map[pbr[key]["index"]]

    doc["textures"] = [dict(textures[index]) for index in kept_texture_indices]
    for texture in doc["textures"]:
        texture["source"] = image_map[texture["source"]]
    doc["images"] = [dict(images[index]) for index in kept_image_indices]

    used_views = {accessor["bufferView"] for accessor in doc.get("accessors", [])}
    used_views |= {image["bufferView"] for image in doc["images"] if "bufferView" in image}
    views = doc.get("bufferViews", [])
    kept_view_indices = sorted(used_views)
    view_map = {old: new for new, old in enumerate(kept_view_indices)}

    doc["bufferViews"] = [dict(views[index]) for index in kept_view_indices]
    for accessor in doc.get("accessors", []):
        accessor["bufferView"] = view_map[accessor["bufferView"]]
    for image in doc["images"]:
        if "bufferView" in image:
            image["bufferView"] = view_map[image["bufferView"]]

    print(
        f"prune: textures {len(textures)} -> {len(doc['textures'])}, "
        f"images {len(images)} -> {len(doc['images'])}, "
        f"views {len(views)} -> {len(doc['bufferViews'])}"
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="把 Grab3D 手刹杆重涂成加速推杆")
    parser.add_argument("source")
    parser.add_argument("output")
    args = parser.parse_args(argv)

    source = Path(args.source)
    output = Path(args.output)
    doc, binary = glb_io.read_glb(source)

    body = doc["materials"][0]
    lever = doc["materials"][1]
    parts = (
        ("body", body, doc["textures"][body["pbrMetallicRoughness"]["baseColorTexture"]["index"]]["source"]),
        ("lever", lever, doc["textures"][lever["pbrMetallicRoughness"]["baseColorTexture"]["index"]]["source"]),
    )

    recolored_by_name: dict[str, bytes] = {}
    mr_blobs: list[bytes] = []
    mr_parts: list[tuple[str, dict]] = []
    for part, material, image_index in parts:
        original = resize(decode_image(glb_io.image_bytes(doc, binary, image_index)))
        recolored = recolor_body(original) if part == "body" else recolor_lever(original)
        recolored_by_name[doc["images"][image_index]["name"]] = encode_jpeg(recolored)
        mr_blobs.append(encode_jpeg(np.repeat(metallic_roughness(original, part)[..., 1:2], 3, axis=2), 85))
        mr_parts.append((part, material))
        print(f"recolor image {image_index} ({part}) + metallic-roughness")

    # 法线图在没有切线时没有意义（无光照材质也不吃法线），原 MR 图删掉、用上面自生成的替换。
    for _, material, _ in parts:
        material.pop("normalTexture", None)
        pbr = material["pbrMetallicRoughness"]
        pbr.pop("metallicRoughnessTexture", None)
        pbr["metallicFactor"] = 1.0
        pbr["roughnessFactor"] = 1.0

    prune_unused_textures(doc)

    # prune 会重排 image / bufferView 下标，所以替换必须在下标稳定之后再按名字对齐。
    replaced_views: dict[int, bytes] = {}
    for image in doc["images"]:
        blob = recolored_by_name.get(image.get("name", ""))
        if blob is not None:
            replaced_views[image["bufferView"]] = blob
            image["mimeType"] = "image/jpeg"

    # 追加 MR 图片：视图下标要等 rebuild_bin 分配，先挂占位。
    mr_image_indices: list[int] = []
    for part, material in mr_parts:
        doc.setdefault("images", []).append({"name": f"throttle-{part}-mr", "mimeType": "image/jpeg"})
        image_index = len(doc["images"]) - 1
        doc.setdefault("textures", []).append({"source": image_index, "sampler": 0})
        material["pbrMetallicRoughness"]["metallicRoughnessTexture"] = {"index": len(doc["textures"]) - 1}
        mr_image_indices.append(image_index)

    new_binary, appended_views = glb_io.rebuild_bin(doc, binary, replaced=replaced_views, appended=mr_blobs)
    for image_index, view_index in zip(mr_image_indices, appended_views):
        doc["images"][image_index]["bufferView"] = view_index

    glb_io.write_glb(output, doc, new_binary)
    print(f"wrote {output} ({output.stat().st_size / 1024:.0f} KB)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
