"""临时探针：按节点打印 GLB 的世界空间 AABB（用来核对 `CockpitGrabEnvelope` 的常量）。

不是产品工具，只在本轮取证用；跑完即删。
"""

import json
import struct
import sys


def load_glb(path):
    with open(path, "rb") as handle:
        data = handle.read()
    magic, version, length = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67, "not a glb"
    offset = 12
    chunks = {}
    while offset < length:
        chunk_len, chunk_type = struct.unpack_from("<II", data, offset)
        body = data[offset + 8 : offset + 8 + chunk_len]
        chunks[chunk_type] = body
        offset += 8 + chunk_len
    return json.loads(chunks[0x4E4F534A].decode("utf-8")), chunks.get(0x004E4942, b"")


def mat_identity():
    return [
        [1.0, 0.0, 0.0, 0.0],
        [0.0, 1.0, 0.0, 0.0],
        [0.0, 0.0, 1.0, 0.0],
        [0.0, 0.0, 0.0, 1.0],
    ]


def mat_mul(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]


def mat_from_node(node):
    if "matrix" in node:
        m = node["matrix"]
        return [[m[0], m[4], m[8], m[12]], [m[1], m[5], m[9], m[13]], [m[2], m[6], m[10], m[14]], [m[3], m[7], m[11], m[15]]]
    t = node.get("translation", [0.0, 0.0, 0.0])
    r = node.get("rotation", [0.0, 0.0, 0.0, 1.0])
    s = node.get("scale", [1.0, 1.0, 1.0])
    x, y, z, w = r
    rot = [
        [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w), 0.0],
        [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w), 0.0],
        [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y), 0.0],
        [0.0, 0.0, 0.0, 1.0],
    ]
    scale = [[s[0], 0.0, 0.0, 0.0], [0.0, s[1], 0.0, 0.0], [0.0, 0.0, s[2], 0.0], [0.0, 0.0, 0.0, 1.0]]
    trans = [[1.0, 0.0, 0.0, t[0]], [0.0, 1.0, 0.0, t[1]], [0.0, 0.0, 1.0, t[2]], [0.0, 0.0, 0.0, 1.0]]
    return mat_mul(trans, mat_mul(rot, scale))


def apply(m, p):
    return [sum(m[i][k] * (p[k] if k < 3 else 1.0) for k in range(4)) for i in range(3)]


def walk(gltf, node_index, parent, out):
    node = gltf["nodes"][node_index]
    world = mat_mul(parent, mat_from_node(node))
    mesh_index = node.get("mesh")
    if mesh_index is not None:
        for primitive in gltf["meshes"][mesh_index]["primitives"]:
            accessor_index = primitive["attributes"]["POSITION"]
            accessor = gltf["accessors"][accessor_index]
            lo = accessor.get("min")
            hi = accessor.get("max")
            if not lo or not hi:
                continue
            corners = [
                apply(world, [lo[0] if i & 1 else hi[0], lo[1] if i & 2 else hi[1], lo[2] if i & 4 else hi[2]])
                for i in range(8)
            ]
            xs = [c[0] for c in corners]
            ys = [c[1] for c in corners]
            zs = [c[2] for c in corners]
            out.append(
                {
                    "name": node.get("name", f"node{node_index}"),
                    "min": (min(xs), min(ys), min(zs)),
                    "max": (max(xs), max(ys), max(zs)),
                }
            )
    for child in node.get("children", []):
        walk(gltf, child, world, out)


def main(path):
    gltf, _ = load_glb(path)
    out = []
    for scene_node in gltf["scenes"][gltf.get("scene", 0)]["nodes"]:
        walk(gltf, scene_node, mat_identity(), out)
    print(f"== {path} ==  (节点 {len(gltf['nodes'])} 个)")
    for entry in out:
        (x0, y0, z0), (x1, y1, z1) = entry["min"], entry["max"]
        print(
            f"{entry['name']:<22} X[{x0:+.4f},{x1:+.4f}] "
            f"Y[{y0:+.4f},{y1:+.4f}] Z[{z0:+.4f},{z1:+.4f}]"
        )


if __name__ == "__main__":
    for arg in sys.argv[1:]:
        main(arg)
