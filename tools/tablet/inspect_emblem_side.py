"""检查平板 GLB 里徽记图元的位置与材质（确认它在 −Z 还是 +Z 一侧）。

用途：在引擎里看不到徽记时，先确认"资产本身把徽记放在哪一面"，
避免把渲染问题误判成几何/朝向问题。
"""

import json
import struct
from pathlib import Path

GLB = Path("app/src/main/assets/tablet/tablet_shell.glb")

data = GLB.read_bytes()
magic, version, length = struct.unpack_from("<III", data, 0)
assert magic == 0x46546C67, "not a GLB"
offset = 12
chunks = {}
while offset < length:
    chunk_length, chunk_type = struct.unpack_from("<II", data, offset)
    payload = data[offset + 8 : offset + 8 + chunk_length]
    chunks[chunk_type] = payload
    offset += 8 + chunk_length + (-chunk_length % 4)

gltf = json.loads(chunks[0x4E4F534A].decode("utf-8"))
binary = chunks[0x004E4942]
buffer_views = gltf["bufferViews"]
accessors = gltf["accessors"]
materials = gltf["materials"]


def read_vec3(accessor_index):
    accessor = accessors[accessor_index]
    view = buffer_views[accessor["bufferView"]]
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    count = accessor["count"]
    return [struct.unpack_from("<3f", binary, start + 12 * i) for i in range(count)]


for index, mesh in enumerate(gltf["meshes"]):
    for primitive in mesh["primitives"]:
        positions = read_vec3(primitive["attributes"]["POSITION"])
        material = materials[primitive["material"]].get("name", "?")
        zs = [p[2] for p in positions]
        xs = [p[0] for p in positions]
        print(
            f"mesh {mesh.get('name', index)} material={material} "
            f"verts={len(positions)} z=[{min(zs):.6f},{max(zs):.6f}] "
            f"x=[{min(xs):.6f},{max(xs):.6f}]"
        )
