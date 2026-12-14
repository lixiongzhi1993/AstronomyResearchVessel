"""临时：打印一个 GLB 的顶层结构（排查 INVALID_CONTENT 用，不提交）。"""
import json
import struct
import sys

path = sys.argv[1]
data = open(path, "rb").read()
magic, version, length = struct.unpack("<III", data[:12])
print("header", hex(magic), version, length, "actual", len(data))
offset = 12
json_chunk = None
bin_chunk = None
while offset < length:
    clen, ctype = struct.unpack("<II", data[offset : offset + 8])
    payload = data[offset + 8 : offset + 8 + clen]
    if ctype == 0x4E4F534A:
        json_chunk = payload
    else:
        bin_chunk = payload
    offset += 8 + clen
j = json.loads(json_chunk.decode("utf-8"))
print("asset", j.get("asset"))
print("keys", sorted(j.keys()))
print("scene", j.get("scene"), "scenes", j.get("scenes"))
print("nodes", len(j.get("nodes", [])), "meshes", len(j.get("meshes", [])))
print("skins", len(j.get("skins", [])), "materials", len(j.get("materials", [])))
print("textures", len(j.get("textures", [])), "images", len(j.get("images", [])))
print("animations", len(j.get("animations", [])), [a.get("name") for a in j.get("animations", [])])
print("accessors", len(j.get("accessors", [])), "bufferViews", len(j.get("bufferViews", [])))
print("buffers", j.get("buffers"), "bin len", len(bin_chunk) if bin_chunk else None)
print("extensionsUsed", j.get("extensionsUsed"), "extensionsRequired", j.get("extensionsRequired"))
print("extensions", list((j.get("extensions") or {}).keys()))
for i, node in enumerate(j.get("nodes", [])):
    print("node", i, {k: v for k, v in node.items() if k not in ("children", "translation", "rotation", "scale")}, "children", node.get("children"))
for i, mesh in enumerate(j.get("meshes", [])):
    for pidx, prim in enumerate(mesh.get("primitives", [])):
        print("mesh", i, mesh.get("name"), "prim", pidx, "attrs", prim.get("attributes"), "mode", prim.get("mode"), "mat", prim.get("material"), "indices", prim.get("indices"), "targets", len(prim.get("targets", [])))
for i, acc in enumerate(j.get("accessors", [])):
    print("accessor", i, acc)
for i, bv in enumerate(j.get("bufferViews", [])):
    print("bufferView", i, bv)
