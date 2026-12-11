import json
import struct
import sys

path = sys.argv[1]
data = open(path, "rb").read()
clen, _ = struct.unpack_from("<II", data, 12)
j = json.loads(data[20:20 + clen])
problems = []


def iter_texture_slots(node):
    """递归产出材质里所有贴图槽：`*Texture: {"index": n}`，含 pbr 与 extensions 里那几层。

    只查材质顶层会漏掉 `pbrMetallicRoughness.baseColorTexture` —— 2026-12-11
    花瓣材质就是这样带越界下标进了包，平台导入器报 `INVALID_CONTENT`。
    """
    if isinstance(node, dict):
        for key, value in node.items():
            if isinstance(value, dict) and key.endswith("Texture") and isinstance(value.get("index"), int):
                yield value
            else:
                yield from iter_texture_slots(value)
    elif isinstance(node, list):
        for item in node:
            yield from iter_texture_slots(item)

nodes = j.get("nodes", [])
for i, n in enumerate(nodes):
    if "mesh" in n and not (0 <= n["mesh"] < len(j.get("meshes", []))):
        problems.append(f"node {i} mesh out of range")
    for c in n.get("children", []):
        if not (0 <= c < len(nodes)):
            problems.append(f"node {i} child {c} out of range")
for scene in j.get("scenes", []):
    for n in scene.get("nodes", []):
        if not (0 <= n < len(nodes)):
            problems.append(f"scene root {n} out of range")

accessors = j.get("accessors", [])
views = j.get("bufferViews", [])
for ai, a in enumerate(accessors):
    if "bufferView" in a and not (0 <= a["bufferView"] < len(views)):
        problems.append(f"accessor {ai} view out of range")
for mi, m in enumerate(j.get("meshes", [])):
    for pi, p in enumerate(m.get("primitives", [])):
        for key, value in p.get("attributes", {}).items():
            if not (0 <= value < len(accessors)):
                problems.append(f"mesh {mi} prim {pi} attr {key} accessor out of range")
        if "indices" in p and not (0 <= p["indices"] < len(accessors)):
            problems.append(f"mesh {mi} prim {pi} indices out of range")
        if "material" in p and not (0 <= p["material"] < len(j.get("materials", []))):
            problems.append(f"mesh {mi} prim {pi} material out of range")

textures = j.get("textures", [])
images = j.get("images", [])
for ti, t in enumerate(textures):
    if "source" in t and not (0 <= t["source"] < len(images)):
        problems.append(f"texture {ti} image out of range")
    if "sampler" in t and not (0 <= t["sampler"] < len(j.get("samplers", []))):
        problems.append(f"texture {ti} sampler out of range")
for mi, m in enumerate(j.get("materials", [])):
    for slot in iter_texture_slots(m):
        if not (0 <= slot["index"] < len(textures)):
            problems.append(
                f"material {mi} ({m.get('name')}) texture index {slot['index']} out of range (textures={len(textures)})"
            )

buf = j["buffers"][0]["byteLength"]
for vi, v in enumerate(views):
    end = v.get("byteOffset", 0) + v["byteLength"]
    if end > buf:
        problems.append(f"bufferView {vi} exceeds buffer ({end} > {buf})")

print("problems:", len(problems))
for p in problems[:20]:
    print(" -", p)
print("counts: nodes", len(nodes), "meshes", len(j.get("meshes", [])), "accessors", len(accessors),
      "views", len(views), "textures", len(textures), "images", len(images), "materials", len(j.get("materials", [])))
