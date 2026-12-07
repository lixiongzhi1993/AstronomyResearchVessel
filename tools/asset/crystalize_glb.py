"""把任意 GLB 的材质整体替换成「透明水晶」，用于对比第三方模型与自建模型。

## 为什么需要它

网上下载的写实模型（钢琴、琵琶等）带的是木头 / 漆面贴图。想看它们做成水晶是什么样，
不能靠改 `baseColor` 猜，也不能只改一个材质 —— 必须**逐材质**去掉贴图引用、
设成 OPAQUE、再补上五个 Khronos 扩展，否则：
- 留着 `baseColorTexture` ⇒ 木纹会透过晶体显形，变成"带木纹的玻璃"；
- 留着 `alphaMode: BLEND` ⇒ 与 `transmission` 双重透明，模型直接消失（2026-12-06 实测）；
- 少 `clearcoat` ⇒ 薄壳件没有镜面棱线，读不出形体。

参数与 [`build_crystal_instruments.py`](build_crystal_instruments.py) 完全同源，
所以「第三方模型 + 本脚本」与「自建模型」是在**同一套光学参数**下比较的。

## 用法

    python tools/asset/crystalize_glb.py <输入.glb> --out <输出.glb>
    python tools/asset/crystalize_glb.py in.glb --out out.glb --transmission 0.85

输出目录默认与输入同目录，文件名加 `_crystal` 后缀。
"""

from __future__ import annotations

import argparse
import copy
import json
import struct
from pathlib import Path
from typing import Any

# ---- 与 build_crystal_instruments.py 同源的光学参数 -------------------------
# 数值含义与取值依据见该文件的注释（尤其「为什么必须 OPAQUE」「为什么 thickness 不能给薄」）。
TRANSMISSION_FACTOR_DEFAULT = 0.68
IOR = 1.55
ATTENUATION_COLOR = [0.36, 0.72, 1.00]  # 线性空间淡冷青
ATTENUATION_DISTANCE_M = 0.18
THICKNESS_FACTOR_M = 0.15
CLEARCOAT_FACTOR = 1.0
CLEARCOAT_ROUGHNESS = 0.03
IRIDESCENCE_FACTOR = 0.35
# 基色近白：透明介质的颜色应该来自体积吸收，而不是 albedo；albedo 一浓就成了毛玻璃。
CRYSTAL_BASE_COLOR = [0.965, 0.982, 1.000, 1.0]
# 表面粗糙度：水晶要接近全镜面，只留一点点散射让棱线不至于变成纯黑切线。
ROUGHNESS = 0.06

TRANSMISSION_EXTENSION = "KHR_materials_transmission"
VOLUME_EXTENSION = "KHR_materials_volume"
IOR_EXTENSION = "KHR_materials_ior"
CLEARCOAT_EXTENSION = "KHR_materials_clearcoat"
IRIDESCENCE_EXTENSION = "KHR_materials_iridescence"

# 材质里所有指向贴图的槽位：这些必须删掉，否则原模型的木纹 / 漆面会继续参与着色。
TEXTURE_SLOTS = (
    "baseColorTexture",
    "metallicRoughnessTexture",
    "normalTexture",
    "occlusionTexture",
    "emissiveTexture",
)


def read_glb(path: Path) -> tuple[dict, bytes]:
    """拆出 GLB 的 JSON 文档与 BIN chunk（BIN 原样保留，只重写 JSON）。"""
    blob = path.read_bytes()
    if blob[:4] != b"glTF":
        raise SystemExit(f"{path} 不是 GLB（不支持 .gltf）")
    json_length = struct.unpack_from("<I", blob, 12)[0]
    document = json.loads(blob[20 : 20 + json_length])
    binary_start = 20 + json_length
    binary = b""
    if binary_start + 8 <= len(blob):
        binary_length = struct.unpack_from("<I", blob, binary_start)[0]
        binary = blob[binary_start + 8 : binary_start + 8 + binary_length]
    return document, binary


def write_glb(path: Path, document: dict, binary: bytes) -> None:
    """按 GLB 2.0 的 BIN-first 顺序写回：JSON chunk 后跟可选 BIN chunk。"""
    json_bytes = json.dumps(document, separators=(",", ":")).encode("utf-8")
    json_bytes += b" " * ((4 - len(json_bytes) % 4) % 4)  # JSON chunk 必须 4 字节对齐
    chunks = [struct.pack("<II", len(json_bytes), 0x4E4F534A) + json_bytes]
    if binary:
        padding = b"\x00" * ((4 - len(binary) % 4) % 4)
        chunks.append(struct.pack("<II", len(binary) + len(padding), 0x004E4942) + binary + padding)
    body = b"".join(chunks)
    path.write_bytes(struct.pack("<III", 0x46546C67, 2, 12 + len(body)) + body)


def crystalize_material(material: dict, transmission: float) -> None:
    """把一个材质就地改成透明水晶。

    `doubleSided` 一律打开：这些写实模型有大量单面薄壳（琴盖、面板、弦），
    背面剔除会在透明件上直接看到"洞"。
    """
    # 1) 丢掉全部贴图引用，并把 PBR 参数换成水晶自身的光学参数
    pbr = material.setdefault("pbrMetallicRoughness", {})
    for slot in TEXTURE_SLOTS:
        pbr.pop(slot, None)
        material.pop(slot, None)
    pbr["baseColorFactor"] = list(CRYSTAL_BASE_COLOR)
    pbr["metallicFactor"] = 0.0
    pbr["roughnessFactor"] = ROUGHNESS

    # 2) 去掉 KHR_materials_pbrSpecularGlossiness 之类的旧扩展，避免与透射冲突
    material.pop("extensions", None)
    material.pop("emissiveFactor", None)

    # 3) **必须 OPAQUE**：BLEND 与 transmission 会双重透明（见模块注释）
    material["alphaMode"] = "OPAQUE"
    material["doubleSided"] = True

    # 4) 五个光学扩展
    material["extensions"] = {
        TRANSMISSION_EXTENSION: {"transmissionFactor": transmission},
        VOLUME_EXTENSION: {
            "thicknessFactor": THICKNESS_FACTOR_M,
            "attenuationDistance": ATTENUATION_DISTANCE_M,
            "attenuationColor": list(ATTENUATION_COLOR),
        },
        IOR_EXTENSION: {"ior": IOR},
        CLEARCOAT_EXTENSION: {
            "clearcoatFactor": CLEARCOAT_FACTOR,
            "clearcoatRoughnessFactor": CLEARCOAT_ROUGHNESS,
        },
        IRIDESCENCE_EXTENSION: {
            "iridescenceFactor": IRIDESCENCE_FACTOR,
            "iridescenceIor": 1.32,
            "iridescenceThicknessMinimum": 180.0,
            "iridescenceThicknessMaximum": 520.0,
        },
    }


def drop_orphan_definitions(document: dict) -> None:
    """删掉不再被引用的 textures / images / samplers，避免只增不减的文件体积。

    只在 BIN 里没有其他引用时删除 `bufferViews` 才有风险，所以这里**不动 bufferViews**，
    只清掉 JSON 层的引用表 —— 多出来的 BIN 字节留在文件里，不影响正确性。
    """
    used_textures: set[int] = set()
    for material in document.get("materials", []):
        for value in material.values():
            if isinstance(value, dict) and "index" in value:
                used_textures.add(value["index"])
        for extension in material.get("extensions", {}).values():
            for value in extension.values() if isinstance(extension, dict) else []:
                if isinstance(value, dict) and "index" in value:
                    used_textures.add(value["index"])
    if used_textures or not document.get("textures"):
        return  # 还有别的引用（或本来就没有贴图）就别冒险重排索引
    document.pop("textures", None)
    document.pop("images", None)
    document.pop("samplers", None)


def crystalize(input_path: Path, output_path: Path, transmission: float) -> None:
    document, binary = read_glb(input_path)
    materials = document.get("materials") or [{}]
    for material in materials:
        crystalize_material(material, transmission)
    document["materials"] = materials

    used = document.setdefault("extensionsUsed", [])
    for extension in (
        TRANSMISSION_EXTENSION,
        VOLUME_EXTENSION,
        IOR_EXTENSION,
        CLEARCOAT_EXTENSION,
        IRIDESCENCE_EXTENSION,
    ):
        if extension not in used:
            used.append(extension)
    # 只写 extensionsUsed、不写 extensionsRequired：不认扩展的加载器安静退回白瓷件，而不是加载失败。

    drop_orphan_definitions(document)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    write_glb(output_path, document, binary)
    print(f"[ok  ] {output_path}  ({output_path.stat().st_size / 1024:,.0f} KB, "
          f"{len(materials)} 个材质已换成水晶, transmission={transmission})")


def main() -> int:
    parser = argparse.ArgumentParser(description="把 GLB 的全部材质替换成透明水晶（透射 + 体积 + 清漆）")
    parser.add_argument("input", type=Path, help="输入 .glb")
    parser.add_argument("--out", type=Path, default=None, help="输出 .glb（默认同名加 _crystal）")
    parser.add_argument("--transmission", type=float, default=TRANSMISSION_FACTOR_DEFAULT,
                        help=f"透射比例 0–1（默认 {TRANSMISSION_FACTOR_DEFAULT}）")
    args = parser.parse_args()

    output = args.out or args.input.with_name(f"{args.input.stem}_crystal.glb")
    crystalize(args.input, output, args.transmission)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
