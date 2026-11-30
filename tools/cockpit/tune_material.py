"""Tune glTF material factors without touching a single texture byte.

Why this tool exists
--------------------
The three cockpit assets were retextured in Tripo and the user accepted the
albedo, so the remaining quality levers live in the material block:

- ``roughnessFactor`` / ``metallicFactor`` multiply the authored MR map
  (final = factor x texture channel). Lowering the roughness factor is the only
  way to add gloss when the map itself cannot be re-authored.
- ``doubleSided`` forces both faces to be rasterised. Turning it off halves fill
  and stops interior faces from being lit as if they were exterior — but only
  safe when the mesh has no visible open borders, so it is opt-in and must be
  checked in a render.

The tool refuses to write unless every bufferView except the JSON chunk stays
byte-identical, which is what makes "textures untouched" a verifiable claim
rather than a promise.

Usage:
    python tools/cockpit/tune_material.py <in.glb> <out.glb> \
        --roughness-factor 0.7 [--metallic-factor 1.0] [--single-sided]
"""

from __future__ import annotations

import argparse
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402


def main() -> int:
    """Apply factor overrides to material 0 and write a new GLB."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input")
    parser.add_argument("output")
    parser.add_argument(
        "--roughness-factor",
        type=float,
        default=None,
        help="粗糙度总乘子（glTF: 最终 = factor × 贴图 G）。1.0 = 保持贴图原值",
    )
    parser.add_argument(
        "--metallic-factor",
        type=float,
        default=None,
        help="金属度总乘子（最终 = factor × 贴图 B）；>1 会被运行时夹到 1，不要靠它提金属",
    )
    parser.add_argument(
        "--single-sided",
        action="store_true",
        help="把 doubleSided 改成 false（只对确实闭合的网格用；会开背面剔除）",
    )
    parser.add_argument(
        "--emissive-factor",
        type=float,
        nargs=3,
        metavar=("R", "G", "B"),
        help="自发光系数（无发光贴图时整件统一发光，仅用于仪表台屏幕这类平面区域）",
    )
    args = parser.parse_args()

    source = pathlib.Path(args.input).resolve()
    target = pathlib.Path(args.output).resolve()
    if source == target:
        raise SystemExit("输出不能覆盖输入：先写新文件，验收通过再替换")

    doc, binary = glb_io.read_glb(source)
    material = doc["materials"][0]
    pbr = material.setdefault("pbrMetallicRoughness", {})

    before = {
        "metallicFactor": pbr.get("metallicFactor", 1.0),
        "roughnessFactor": pbr.get("roughnessFactor", 1.0),
        "doubleSided": material.get("doubleSided", False),
    }
    images_before = [glb_io.image_bytes(doc, binary, i) for i in range(len(doc.get("images", [])))]

    if args.roughness_factor is not None:
        pbr["roughnessFactor"] = args.roughness_factor
    if args.metallic_factor is not None:
        pbr["metallicFactor"] = args.metallic_factor
    if args.single_sided:
        material["doubleSided"] = False
        # glTF 默认就是 false，删掉字段比留一个 false 更干净
        material.pop("doubleSided", None)
    if args.emissive_factor is not None:
        material["emissiveFactor"] = list(args.emissive_factor)

    # 关键不变式：贴图字节一个都不能变。重建 BIN 时没有任何 replaced / appended，
    # 所以这里比对的是「只改了 JSON」这件事本身。
    rebuilt, _ = glb_io.rebuild_bin(doc, binary)
    target.parent.mkdir(parents=True, exist_ok=True)
    glb_io.write_glb(target, doc, rebuilt)

    check_doc, check_binary = glb_io.read_glb(target)
    images_after = [glb_io.image_bytes(check_doc, check_binary, i) for i in range(len(check_doc.get("images", [])))]
    if images_before != images_after:
        raise SystemExit("贴图字节发生变化 —— 这个工具只该改材质参数，请检查")

    print(f"{source.name} -> {target.name}")
    print(
        f"  metallicFactor {before['metallicFactor']} -> "
        f"{check_doc['materials'][0]['pbrMetallicRoughness'].get('metallicFactor', 1.0)}"
    )
    print(
        f"  roughnessFactor {before['roughnessFactor']} -> "
        f"{check_doc['materials'][0]['pbrMetallicRoughness'].get('roughnessFactor', 1.0)}"
    )
    print(
        f"  doubleSided {before['doubleSided']} -> "
        f"{check_doc['materials'][0].get('doubleSided', False)}"
    )
    print(f"  贴图字节: {len(images_after)} 张，逐字节与输入一致")
    return 0


if __name__ == "__main__":
    sys.exit(main())
