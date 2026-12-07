"""把 VRM 母本转成"材质原样、几何原样"的项目内 GLB（只剥 VRM 扩展）。

用法：
    python tools/asset/prepare_avatar_base.py <输入.vrm|.glb> <输出.glb>

## 为什么需要这一步

VRoid 样例是一份 VRM 0.x：容器本身就是 glTF 二进制，但顶层多了一个 `extensions.VRM`
（人形骨表、表情、spring bone 群组、元数据）。本项目按纯 glTF 加载，没有消费方，
留着只会在导入时多出一堆未知扩展。

## 与 `merge_avatar_materials.py` 的关系（重要）

`merge_avatar_materials.py` 会**重建**材质：按 `alphaMode` 并成 3 张图集、把材质换成
纯 PBR。那一步是为了压 draw call，代价是**贴图被统一缩小、材质丢掉
`KHR_materials_unlit`**，观感必然偏离母本。

这个脚本是它的"什么都不改"版本：材质数组、贴图、图片、几何、蒙皮、节点树**逐字节保留**，
只删 VRM 扩展名。需要"观感与母本完全一致"时走这条；需要"压成一个材质"时走图集那条。

## 边界

- 不重排 bufferView、不重编码任何图片：贴图与母本逐字节相同。
- 保留 `KHR_materials_unlit`：母本的明暗已经烘进贴图（VRM MToon 的产物），
  走 PBR 再受一遍光会把它压暗。
- 不搬动画：动画由 `retarget_avatar_clips.py` 另行写入。
"""

import argparse
import json
import struct
import sys
from pathlib import Path

CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942
ALIGNMENT_BYTES = 4


def read_glb(path):
    """返回 (json 字典, 二进制 bytes)。"""
    data = Path(path).read_bytes()
    magic, _version, total = struct.unpack("<4sII", data[:12])
    if magic != b"glTF":
        raise ValueError(f"{path} 不是 GLB 容器")
    if total != len(data):
        raise ValueError(f"{path} 长度不符：声明 {total}，实际 {len(data)}")
    document = None
    binary = b""
    offset = 12
    while offset < len(data):
        length, chunk_type = struct.unpack("<II", data[offset:offset + 8])
        chunk = data[offset + 8:offset + 8 + length]
        if chunk_type == CHUNK_JSON:
            document = json.loads(chunk.decode("utf-8"))
        elif chunk_type == CHUNK_BIN:
            binary = chunk
        offset += 8 + length
    if document is None:
        raise ValueError(f"{path} 缺 JSON 块")
    return document, binary


def write_glb(path, document, binary):
    """写 GLB；二进制与 JSON 都补 4 字节对齐。"""
    payload = bytearray(binary)
    while len(payload) % ALIGNMENT_BYTES:
        payload.append(0)
    document["buffers"] = [{"byteLength": len(payload)}]
    json_bytes = json.dumps(document, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % ALIGNMENT_BYTES:
        json_bytes += b" "
    total = 12 + 8 + len(json_bytes) + 8 + len(payload)
    with open(path, "wb") as handle:
        handle.write(struct.pack("<4sII", b"glTF", 2, total))
        handle.write(struct.pack("<II", len(json_bytes), CHUNK_JSON))
        handle.write(json_bytes)
        handle.write(struct.pack("<II", len(payload), CHUNK_BIN))
        handle.write(bytes(payload))


def strip_vrm_extension(document):
    """删掉顶层 `VRM` 扩展与 `extensionsUsed` 里的 VRM 名，返回删掉了哪些键。"""
    removed_keys = []
    extensions = document.get("extensions") or {}
    for key in list(extensions):
        if key.startswith("VRM"):
            extensions.pop(key)
            removed_keys.append(key)
    if extensions:
        document["extensions"] = extensions
    else:
        document.pop("extensions", None)
    used = document.get("extensionsUsed")
    if used is not None:
        kept = [name for name in used if not name.startswith("VRM")]
        if kept:
            document["extensionsUsed"] = kept
        else:
            document.pop("extensionsUsed", None)
    return removed_keys


def main():
    parser = argparse.ArgumentParser(description="剥掉 VRM 扩展，其余原样保留")
    parser.add_argument("source")
    parser.add_argument("output")
    args = parser.parse_args()

    document, binary = read_glb(args.source)
    removed = strip_vrm_extension(document)
    triangles = 0
    for mesh in document["meshes"]:
        for primitive in mesh["primitives"]:
            if "indices" in primitive:
                triangles += document["accessors"][primitive["indices"]]["count"] // 3
    write_glb(args.output, document, binary)
    print(
        f"{args.source} -> {args.output}：剥掉 {removed or '无'}，"
        f"三角面 {triangles}，材质 {len(document.get('materials', []))}，"
        f"贴图 {len(document.get('images', []))}，{Path(args.output).stat().st_size // 1024} KB"
    )
    sketch_bones = len(document.get("skins", [{}])[0].get("joints", [])) if document.get("skins") else 0
    print(f"  骨骼 {sketch_bones} 根，动画 {[a.get('name') for a in document.get('animations', [])]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
