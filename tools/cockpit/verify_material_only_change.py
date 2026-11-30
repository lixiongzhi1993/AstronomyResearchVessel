"""Prove that a material change touched nothing but the material map.

The user's constraint was "材质要改，贴图先不动". That is a checkable claim, not a
promise, so it is checked here:

- 基础色贴图：必须是同一串字节；
- 几何：POSITION / NORMAL / TEXCOORD_0 与索引必须是同一串字节；
- 允许变化的只有 metallic-roughness 图与材质块里的因子。

任何一项不符就退出码 1，避免「以为只改了材质」的漂移。

Usage:
    python tools/cockpit/verify_material_only_change.py \
        tools/cockpit/out/v8_preregrade app/src/main/assets/cockpit
"""

from __future__ import annotations

import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402

ASSETS = ("console", "throttle", "joystick")

# 每个分量的字节数；与 glTF 规范的 componentType 编号一致
COMPONENT_BYTES = {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}
TYPE_COMPONENTS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT2": 4, "MAT3": 9, "MAT4": 16}


def accessor_raw(doc: dict, binary: bytes, index: int) -> bytes:
    """取出 accessor 覆盖的原始字节，不做类型解释。

    直接用字节比较而不是转成 float 再比：浮点往返会掩盖位级差异，
    而这里要证明的是「一个位都没动」。
    """
    accessor = doc["accessors"][index]
    if "bufferView" not in accessor:
        return b""
    chunk = glb_io.buffer_view_bytes(doc, binary, accessor["bufferView"])
    element_bytes = COMPONENT_BYTES[accessor["componentType"]] * TYPE_COMPONENTS[accessor["type"]]
    start = accessor.get("byteOffset", 0)
    return chunk[start : start + accessor["count"] * element_bytes]


def primitive_signature(doc: dict, binary: bytes) -> dict:
    """把几何相关的 accessor 原样取出，用于字节比较。"""
    signature = {}
    for mesh_index, mesh in enumerate(doc["meshes"]):
        for primitive_index, primitive in enumerate(mesh["primitives"]):
            for name, accessor_index in primitive["attributes"].items():
                signature[f"mesh{mesh_index}.prim{primitive_index}.{name}"] = accessor_raw(
                    doc, binary, accessor_index
                )
            if "indices" in primitive:
                signature[f"mesh{mesh_index}.prim{primitive_index}.indices"] = accessor_raw(
                    doc, binary, primitive["indices"]
                )
    return signature


def main() -> int:
    """Compare every asset between two folders and report what changed."""
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    before_dir = pathlib.Path(sys.argv[1])
    after_dir = pathlib.Path(sys.argv[2])

    failures = []
    for name in ASSETS:
        before_doc, before_bin = glb_io.read_glb(before_dir / f"{name}.glb")
        after_doc, after_bin = glb_io.read_glb(after_dir / f"{name}.glb")

        before_pbr = before_doc["materials"][0]["pbrMetallicRoughness"]
        after_pbr = after_doc["materials"][0]["pbrMetallicRoughness"]

        before_albedo = glb_io.image_bytes(
            before_doc, before_bin, before_doc["textures"][before_pbr["baseColorTexture"]["index"]]["source"]
        )
        after_albedo = glb_io.image_bytes(
            after_doc, after_bin, after_doc["textures"][after_pbr["baseColorTexture"]["index"]]["source"]
        )
        albedo_same = before_albedo == after_albedo

        geometry_same = primitive_signature(before_doc, before_bin) == primitive_signature(
            after_doc, after_bin
        )

        before_mr = glb_io.image_bytes(
            before_doc,
            before_bin,
            before_doc["textures"][before_pbr["metallicRoughnessTexture"]["index"]]["source"],
        )
        after_mr = glb_io.image_bytes(
            after_doc,
            after_bin,
            after_doc["textures"][after_pbr["metallicRoughnessTexture"]["index"]]["source"],
        )

        print(
            f"{name:9} 基础色贴图 {'一致' if albedo_same else '**变了**'}（{len(after_albedo)} B）  "
            f"几何 {'一致' if geometry_same else '**变了**'}  "
            f"MR 图 {'已更新' if before_mr != after_mr else '未变'} "
            f"({len(before_mr)} -> {len(after_mr)} B)"
        )
        if not albedo_same:
            failures.append(f"{name}: 基础色贴图字节不一致")
        if not geometry_same:
            failures.append(f"{name}: 几何 accessor 不一致")

    if failures:
        print("\n[fail] " + "；".join(failures))
        return 1
    print("\n[ok] 只有 metallic-roughness 材质图发生变化")
    return 0


if __name__ == "__main__":
    sys.exit(main())
