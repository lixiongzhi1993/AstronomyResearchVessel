"""把 GLB 的蒙皮按某一段动画摆到指定时刻，再出正交视图（离线验重定向质量）。

用法：
    python tools/asset/preview_avatar_pose.py <模型.glb> <输出前缀> --clip run --times 0,0.32,0.64,0.95

为什么需要它：重定向是纯数据变换，写出来的四元数"格式合法"不等于"姿势正确"。
本工具做一次真正的**线性混合蒙皮**（LBS：`Σ wᵢ · (globalJointᵢ · inverseBindᵢ) · v`），
把结果画出来 —— 四肢是否反向、髋部是否下沉、脚有没有穿地，一眼就能判断。

输出：`<前缀>-t<秒>.png`，多张再拼一张 `<前缀>-strip.png` 方便一次看完整段动作。

边界：
- 只做单帧采样（不做运动模糊、不插值图像）。
- 蒙皮只取前 4 个权重（与平台一致：ADR-0014 §1.3「每顶点权重 4」）。
- 颜色按面心的 UV 取基础色贴图，材质按 alphaMode 分组只是为了取图，不画透明。
"""

import argparse
import math
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))

from merge_avatar_materials import read_glb  # noqa: E402  （同一套 GLB 头解析）
from preview_avatar_views import render  # noqa: E402  （复用同一套正交光栅化）
from retarget_avatar_clips import (  # noqa: E402
    Skeleton,
    parse_clip,
    quat_mul,
    quat_normalize,
    sample_channel,
)

# 画布边长。与 preview_avatar_views 一致，拼接时不用再缩放。
CANVAS_PX = 900


def quat_to_matrix(q):
    """四元数（xyzw）→ 3×3 旋转矩阵。"""
    x, y, z, w = quat_normalize(q)
    return np.array([
        [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
        [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
        [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
    ], dtype=np.float64)


def local_matrix(translation, rotation, scale):
    """TRS → 4×4 矩阵（列主序语义按 numpy 行向量写法：v' = M @ v）。"""
    matrix = np.eye(4)
    matrix[:3, :3] = quat_to_matrix(rotation) @ np.diag(scale)
    matrix[:3, 3] = translation
    return matrix


def read_matrices(document, binary, accessor_index):
    """读 MAT4 accessor（逆绑定矩阵），返回 (count, 4, 4) 数组。"""
    accessor = document["accessors"][accessor_index]
    view = document["bufferViews"][accessor["bufferView"]]
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    stride = view.get("byteStride") or 64
    values = np.zeros((accessor["count"], 4, 4), dtype=np.float64)
    for index in range(accessor["count"]):
        raw = struct.unpack_from("<16f", binary, start + index * stride)
        values[index] = np.array(raw, dtype=np.float64).reshape(4, 4).T  # glTF 是列主序
    return values


def read_vec_accessor(document, binary, accessor_index, components):
    """读一个分量数固定的 accessor（位置 / 法线 / UV / 关节 / 权重 / 索引）。"""
    accessor = document["accessors"][accessor_index]
    view = document["bufferViews"][accessor["bufferView"]]
    component_bytes = {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}[accessor["componentType"]]
    element_bytes = components * component_bytes
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    stride = view.get("byteStride") or element_bytes
    code = {5126: "f", 5125: "I", 5123: "H", 5121: "B", 5122: "h", 5120: "b"}[accessor["componentType"]]
    raw = np.zeros((accessor["count"], components), dtype=np.float64)
    for index in range(accessor["count"]):
        raw[index] = struct.unpack_from("<" + code * components, binary, start + index * stride)
    return raw


def animation_pose(skeleton, channels, time):
    """按片段在 time 时刻算出每个节点的局部 TRS。"""
    pose = {}
    for index, node in enumerate(skeleton.nodes):
        paths = channels.get(index, {})
        rotation = (
            sample_channel(*paths["rotation"], time, True)
            if "rotation" in paths
            else skeleton.rest_rotation[index]
        )
        translation = (
            sample_channel(*paths["translation"], time, False)
            if "translation" in paths
            else skeleton.rest_translation[index]
        )
        scale = tuple(node.get("scale", [1.0, 1.0, 1.0]))
        pose[index] = (translation, rotation, scale)
    return pose


def global_matrices(skeleton, pose):
    """按层级算世界矩阵。"""
    globals_ = {}
    for index in skeleton._topological_order():
        local = local_matrix(*pose[index])
        parent = skeleton.parent.get(index)
        globals_[index] = local if parent is None else globals_[parent] @ local
    return globals_


def face_colors_from_texture(document, binary, material_index, uvs):
    """按面心 UV 取基础色（与 preview_avatar_views 同一口径）。"""
    material = document["materials"][material_index]
    texture_index = material.get("pbrMetallicRoughness", {}).get("baseColorTexture", {}).get("index")
    if texture_index is None:
        return np.full((len(uvs), 3), 0.62)
    import io

    image_index = document["textures"][texture_index]["source"]
    view = document["bufferViews"][document["images"][image_index]["bufferView"]]
    raw = binary[view.get("byteOffset", 0):view.get("byteOffset", 0) + view["byteLength"]]
    texture = np.asarray(Image.open(io.BytesIO(raw)).convert("RGB"), dtype=np.float64) / 255.0
    height, width, _ = texture.shape
    px = np.clip((uvs[:, 0] % 1.0) * (width - 1), 0, width - 1).astype(int)
    py = np.clip((1.0 - (uvs[:, 1] % 1.0)) * (height - 1), 0, height - 1).astype(int)
    return texture[py, px]


def node_world_matrices(document, pose):
    """全部节点的世界矩阵（不依赖骨架拓扑：场景里还有非关节节点，例如刚性手挂件）。"""
    parent = {}
    for index, node in enumerate(document["nodes"]):
        for child in node.get("children", []):
            parent[child] = index
    cache = {}

    def resolve(index):
        if index in cache:
            return cache[index]
        local = local_matrix(*pose.get(index, (
            document["nodes"][index].get("translation", [0.0, 0.0, 0.0]),
            document["nodes"][index].get("rotation", [0.0, 0.0, 0.0, 1.0]),
            document["nodes"][index].get("scale", [1.0, 1.0, 1.0]),
        )))
        above = parent.get(index)
        world = local if above is None else resolve(above) @ local
        cache[index] = world
        return world

    return {index: resolve(index) for index in range(len(document["nodes"]))}


def build_poses(document, binary, skeleton, channels, time, hidden_names=()):
    """返回 [(三角形(N,3,3), 面颜色(N,3), 面法线(N,3))]。

    只遍历"节点 → 网格"的关系（不再遍历全部网格），因此：
    - 可以按节点名隐藏部件（第一人称拆分后的 A/B）；
    - 无蒙皮的节点（`skins = 0`，例如刚性手挂件）按节点世界矩阵摆放。
    """
    pose = animation_pose(skeleton, channels, time)
    globals_ = global_matrices(skeleton, pose)
    node_worlds = node_world_matrices(document, pose)
    hidden_nodes = set()
    for node_index, node in enumerate(document["nodes"]):
        if node.get("name") not in hidden_names:
            continue
        pending = [node_index]
        while pending:
            current = pending.pop()
            if current in hidden_nodes:
                continue
            hidden_nodes.add(current)
            pending.extend(document["nodes"][current].get("children", []))

    result = []
    for node_index, node in enumerate(document["nodes"]):
        mesh_index = node.get("mesh")
        if mesh_index is None:
            continue
        if node_index in hidden_nodes:
            continue
        for primitive in document["meshes"][mesh_index]["primitives"]:
            attributes = primitive["attributes"]
            positions = read_vec_accessor(document, binary, attributes["POSITION"], 3)
            uvs = (
                read_vec_accessor(document, binary, attributes["TEXCOORD_0"], 2)
                if "TEXCOORD_0" in attributes
                else np.zeros((len(positions), 2))
            )
            indices = read_vec_accessor(document, binary, primitive["indices"], 1).astype(int).ravel()

            if "JOINTS_0" not in attributes:
                # 无蒙皮：节点自身变换（刚性手挂件走这条）
                world = node_worlds[node_index]
                homogeneous = np.concatenate([positions, np.ones((len(positions), 1))], axis=1)
                vertices = (homogeneous @ world.T)[:, :3]
                triangles = vertices[indices].reshape(-1, 3, 3)
                face_uv = uvs[indices].reshape(-1, 3, 2).mean(axis=1)
                colors = face_colors_from_texture(document, binary, primitive.get("material", 0), face_uv)
                normals = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
                lengths = np.linalg.norm(normals, axis=1, keepdims=True)
                normals = np.divide(normals, lengths, out=np.zeros_like(normals), where=lengths > 1e-9)
                result.append((triangles, colors, normals))
                continue

            skin_index = node.get("skin", 0)
            skin = document["skins"][skin_index]
            joints = skin["joints"]
            inverse_bind = read_matrices(document, binary, skin["inverseBindMatrices"])
            joint_indices = read_vec_accessor(document, binary, attributes["JOINTS_0"], 4).astype(int)
            weights = read_vec_accessor(document, binary, attributes["WEIGHTS_0"], 4)
            # 权重归一化（有些导出器给 ubyte 归一化值）
            weight_sum = weights.sum(axis=1, keepdims=True)
            weights = np.divide(weights, weight_sum, out=np.zeros_like(weights), where=weight_sum > 1e-8)

            skin_matrices = np.stack([
                globals_[joints[slot]] @ inverse_bind[slot] for slot in range(len(joints))
            ])
            homogeneous = np.concatenate([positions, np.ones((len(positions), 1))], axis=1)
            skinned = np.zeros((len(positions), 4))
            for slot in range(4):
                for vertex in range(len(positions)):
                    weight = weights[vertex, slot]
                    if weight <= 0.0:
                        continue
                    skinned[vertex] += weight * (skin_matrices[joint_indices[vertex, slot]] @ homogeneous[vertex])
            vertices = skinned[:, :3]

            triangles = vertices[indices].reshape(-1, 3, 3)
            face_uv = uvs[indices].reshape(-1, 3, 2).mean(axis=1)
            colors = face_colors_from_texture(document, binary, primitive.get("material", 0), face_uv)
            normals = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
            lengths = np.linalg.norm(normals, axis=1, keepdims=True)
            normals = np.divide(normals, lengths, out=np.zeros_like(normals), where=lengths > 1e-9)
            result.append((triangles, colors, normals))
    return result


def main():
    parser = argparse.ArgumentParser(description="蒙皮摆位出图")
    parser.add_argument("model")
    parser.add_argument("prefix")
    parser.add_argument("--clip", required=True)
    parser.add_argument("--times", default="0")
    parser.add_argument("--view", default="front", choices=["front", "side", "back", "iso"])
    # 取景：默认按 1.6 m 身高的 Shibu；源资产只有 1.0 m，做 A/B 时要把 span 调小。
    parser.add_argument("--center-y", type=float, default=0.9)
    parser.add_argument("--span", type=float, default=2.0)
    # 按节点名隐藏部件：第一人称 A/B（拆件后 BodyForearms / Face / Hairs 等）
    parser.add_argument("--hide", default="", help="逗号分隔的节点名，渲染时跳过")
    args = parser.parse_args()

    document, binary = read_glb(args.model)
    skeleton = Skeleton(document)
    animation = next((item for item in document.get("animations", []) if item.get("name") == args.clip), None)
    if animation is None:
        raise SystemExit(f"没有片段 {args.clip}；现有 {[a.get('name') for a in document.get('animations', [])]}")
    channels = parse_clip(document, binary, animation)

    views = {
        "front": ((0.0, 0.0, 1.0), (0.0, 1.0, 0.0)),
        "side": ((1.0, 0.0, 0.0), (0.0, 1.0, 0.0)),
        "back": ((0.0, 0.0, -1.0), (0.0, 1.0, 0.0)),
        "iso": ((0.9, 0.35, 0.9), (0.0, 1.0, 0.0)),
    }
    eye, up = views[args.view]

    frames = []
    for token in args.times.split(","):
        time = float(token)
        hidden = {token for token in args.hide.split(",") if token}
        meshes = build_poses(document, binary, skeleton, channels, time, hidden_names=hidden)
        all_triangles = np.concatenate([item[0] for item in meshes])
        low = all_triangles.reshape(-1, 3).min(axis=0)
        high = all_triangles.reshape(-1, 3).max(axis=0)
        center = np.array([(low[0] + high[0]) / 2, args.center_y, (low[2] + high[2]) / 2])
        span = args.span
        path = f"{args.prefix}-t{time:.2f}.png"
        render(meshes, eye, up, path, center, span)
        frames.append((time, path))
        print(f"t={time:.2f}s 包围盒 y=[{low[1]:.3f},{high[1]:.3f}] 三角面={sum(len(item[0]) for item in meshes)}")

    tile = 420
    strip = Image.new("RGB", (tile * len(frames), tile + 26), (18, 20, 24))
    draw = ImageDraw.Draw(strip)
    for index, (time, path) in enumerate(frames):
        strip.paste(Image.open(path).convert("RGB").resize((tile, tile)), (index * tile, 26))
        draw.text((index * tile + 8, 8), f"{args.clip} t={time:.2f}s", fill=(230, 230, 230))
    out = f"{args.prefix}-strip.png"
    strip.save(out)
    print("wrote", out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
