"""把 Grab3D 的 CC0 桌面飞行摇杆改成驾驶舱配色，并压到项目预算内。

为什么要重涂：原模型是「Cozy PC」粉彩风（天蓝底座、白色球罩、白握把），
放进银灰仪表台 + 深色金属驾驶舱会像玩具。这里只改材质，不动形体、不动 UV：

- 保留两张 1024 底图（机身 / 摇杆），删除法线贴图与金属粗糙度贴图，改用材质因子；
- 天蓝底座 → 深石墨蓝，白色球罩 → 拉丝钢，深色胶套保持近黑；
- 珊瑚色扳机 / 黄油色按钮保留为深红 / 琥珀色小面积强调色；
- 发光环保持青色自发光（独立网格、独立材质）。

输入输出都是 GLB；几何逐字节不变由 `glb_io` 的 bufferView 重排保证。
用法：
    python tools/cockpit/restyle_joystick.py <输入.glb> <输出.glb>
"""

from __future__ import annotations

import argparse
import io
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

TOOL_DIR = Path(__file__).resolve().parents[1] / "tripo3d"
sys.path.insert(0, str(TOOL_DIR))

import glb_io  # noqa: E402

TEXTURE_SIDE = 1024
BODY_BASECOLOR_INDEX = 1
LEVER_BASECOLOR_INDEX = 4


def decode_image(blob: bytes) -> np.ndarray:
    """把内嵌 JPEG 解成 RGB uint8。"""
    return np.asarray(Image.open(io.BytesIO(blob)).convert("RGB"))


def encode_jpeg(rgb: np.ndarray, quality: int = 92) -> bytes:
    """把 RGB uint8 编回 JPEG；保持 4:4:4 以免小按钮边缘糊掉。"""
    buffer = io.BytesIO()
    Image.fromarray(rgb).save(buffer, format="JPEG", quality=quality, subsampling=0)
    return buffer.getvalue()


def recolor(rgb: np.ndarray, part: str) -> np.ndarray:
    """按 HSV 分区重涂：中性色→石墨/钢，蓝色→深石墨蓝，高饱和→深色强调。

    `part` 只影响中性色的明度：机身球罩要比摇杆握把亮一档，否则整体一团黑。
    """
    hsv = cv2.cvtColor(rgb, cv2.COLOR_RGB2HSV)
    hue = hsv[..., 0].astype(np.float32) / 179.0
    sat = hsv[..., 1].astype(np.float32) / 255.0
    val = hsv[..., 2].astype(np.float32) / 255.0

    is_blue = (hue > 0.50) & (hue < 0.68) & (sat >= 0.18)
    is_accent = (sat >= 0.40) & ~is_blue
    is_neutral = ~(is_blue | is_accent)

    out_hue = np.full_like(hue, 0.58)
    out_sat = np.full_like(sat, 0.10)
    out_val = np.zeros_like(val)

    # 中性色：按原明度线性压到目标区间；深色缝线仍然更深。
    # body（底座）压到深石墨蓝，lever（摇杆本体）略亮成枪灰，两者都靠 metallic/roughness 出高光。
    neutral_top = 0.36 if part == "body" else 0.34
    neutral_low = 0.05
    out_val[is_neutral] = np.clip(
        neutral_low + (val[is_neutral] - 0.25) / (0.95 - 0.25) * (neutral_top - neutral_low),
        neutral_low,
        neutral_top + 0.04,
    )

    # 原天蓝色底座：压成深石墨蓝，保留一点冷色倾向。
    out_hue[is_blue] = 0.53
    out_sat[is_blue] = 0.72
    out_val[is_blue] = np.clip(0.42 + (val[is_blue] - 0.70) / 0.25 * 0.18, 0.34, 0.62)

    # 高饱和小件（扳机 / 按钮）：保留色相，压暗并提高饱和度，避免粉彩感。
    out_hue[is_accent] = hue[is_accent]
    out_sat[is_accent] = 0.85
    out_val[is_accent] = np.clip(0.66 + (val[is_accent] - 0.70) * 0.30, 0.56, 0.88)

    result = np.stack([out_hue * 179.0, out_sat * 255.0, out_val * 255.0], axis=-1)
    result = np.clip(result, 0, 255).astype(np.uint8)
    return cv2.cvtColor(result, cv2.COLOR_HSV2RGB)


def resize_to_side(rgb: np.ndarray, side: int = TEXTURE_SIDE) -> np.ndarray:
    """底图统一压到 1024²；原图是 2048²，一体机显存敏感。"""
    return np.asarray(Image.fromarray(rgb).resize((side, side), Image.LANCZOS))


def prune_unused_textures(doc: dict) -> None:
    """删掉不再被材质引用的 texture / image / bufferView，并重映射索引。

    只做「引用计数」：accessor 引用的几何 view 全部保留；被删图片独占的 view 丢掉。
    """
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
    used_views |= {
        image["bufferView"] for image in doc["images"] if "bufferView" in image
    }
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
    parser = argparse.ArgumentParser(description="重涂 Grab3D 摇杆并压预算")
    parser.add_argument("source", help="输入 GLB（Grab3D 原始下载）")
    parser.add_argument("output", help="输出 GLB")
    args = parser.parse_args(argv)

    source = Path(args.source)
    output = Path(args.output)
    doc, binary = glb_io.read_glb(source)
    original_image_names = [image.get("name", "") for image in doc.get("images", [])]

    # 1) 先重涂两张底图，拿到新字节；索引是原始文件里的 image 下标。
    replacements: dict[int, bytes] = {}
    for image_index, part in ((BODY_BASECOLOR_INDEX, "body"), (LEVER_BASECOLOR_INDEX, "lever")):
        blob = glb_io.image_bytes(doc, binary, image_index)
        rgb = decode_image(blob)
        rgb = resize_to_side(rgb)
        recolored = recolor(rgb, part)
        replacements[image_index] = encode_jpeg(recolored)
        print(f"recolor image {image_index} ({part}) {rgb.shape[1]}x{rgb.shape[0]}")

    # 2) 只保留底图：法线 / 金属粗糙度改用材质因子。
    body = doc["materials"][0]
    body.pop("normalTexture", None)
    body["pbrMetallicRoughness"].pop("metallicRoughnessTexture", None)
    body["pbrMetallicRoughness"]["metallicFactor"] = 0.45
    body["pbrMetallicRoughness"]["roughnessFactor"] = 0.50

    lever = doc["materials"][1]
    lever.pop("normalTexture", None)
    lever["pbrMetallicRoughness"].pop("metallicRoughnessTexture", None)
    lever["pbrMetallicRoughness"]["metallicFactor"] = 0.25
    lever["pbrMetallicRoughness"]["roughnessFactor"] = 0.62

    # 3) 删掉不再引用的图片与 view；重映射后再重排 BIN。
    prune_unused_textures(doc)

    # 被保留的两张底图在重映射后的新下标：按 image 名字找，避免手算。
    image_names = [image.get("name", "") for image in doc["images"]]
    replaced_views: dict[int, bytes] = {}
    for old_index, blob in replacements.items():
        name = original_image_names[old_index]
        new_index = image_names.index(name)
        replaced_views[doc["images"][new_index]["bufferView"]] = blob
        doc["images"][new_index]["mimeType"] = "image/jpeg"

    new_binary, _ = glb_io.rebuild_bin(doc, binary, replaced=replaced_views)
    glb_io.write_glb(output, doc, new_binary)
    print(f"wrote {output} ({output.stat().st_size / 1024:.0f} KB)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
