"""从**初始（未拆件）**形象资产构建第一人称手臂骨架：一条"肩 -> 肘 -> 腕"三层刚性链。

用法：
    python tools/asset/build_avatar_fp_rig.py <初始.glb> <输出.glb> [--report] [--verify]

## 为什么重建（2026-12-05，用户反馈"手被切下来了"）

旧交付件把"前臂 + 手"烘成一块刚性挂件，而**挂件原点在手腕**。运行时手一转身，整条前臂绕手腕摆
=> 肘部与上臂之间裂开一条缝，看起来就是"手被切下来"。本脚本改成**枢轴落在关节点上**的三层链：

    肩(枢轴) - 上臂 - 肘(枢轴) - 前臂 - 腕(枢轴) - 手

每层节点原点就是它的枢轴，网格顶点烘到"枢轴局部坐标"，父子嵌套 => 运行时**只写旋转**：
平移是烘死的静止偏移。两条平台事实决定了这个形状：

- 骨骼关节写 `TransformComponent` **不出画**（KB 06 7.5）=> 蒙皮做不了 IK；
- 普通节点（`skins = 0`）写 `setQuaternion` **会出画**（KB 06 7.5.1）=> 刚性链可行。

## 输出节点

| 节点 | 类型 | 枢轴 | 谁驱动 | 第一人称 | 第三人称 |
| --- | --- | --- | --- | --- | --- |
| `BodyCore` | 蒙皮 | - | 片段 | 显示 | 显示 |
| `BodyHead` | 蒙皮 | - | 片段 | **按眼距隐藏** | 显示 |
| `BodyArms` | 蒙皮 | - | 片段 | **隐藏** | 显示 |
| `AvatarFpUpperArmL/R` | 刚性 | 肩 | 运行时 IK | 显示 | 隐藏 |
| `AvatarFpForearmL/R` | 刚性 | 肘 | 运行时 IK | 显示 | 隐藏 |
| `AvatarFpHandL/R` | 刚性 | 腕 | 运行时手部数据 | 显示 | 隐藏 |
| `AvatarFpJointShoulderL/R` | 球 | 肩 | 不动（球心在枢轴上） | 显示 | 隐藏 |
| `AvatarFpJointElbowL/R` | 球 | 肘 | 跟着上臂 | 显示 | 隐藏 |
| `AvatarHeadPivot` | 空节点 | 头中心 | 不动 | - | - |

球的用途是**堵缝**：三段管子在关节点处是开口的（拆件必然开口），弯到 45 度以上时外侧会露出
楔形缺口。球心正好在枢轴上、半径略大于管半径，所以任意旋转角度都能盖住缺口，而且球面在旋转下
不变形（绕自身球心转 = 不动）。

`AvatarHeadPivot` 是一个无网格节点，运行时读它的平移当"头中心"（模型空间），
用来算"眼睛离头多远" => 决定头藏不藏。放节点而不是写进 Kotlin 常量：换资产时这个值跟着资产走。

## 手挂件的坐标系（与旧版一致，运行时的对齐常量不用改）

手网格被烘到**手腕局部坐标**，局部轴是"手自己的轴"：

- `+X` = 指尖方向（手腕 -> 中指根）
- `+Y` = 由掌心法线正交出来的上方向
- `+Z` = 掌心法线（"指尖 x 拇指"）

上臂 / 前臂的网格烘到**模型轴**（静止旋转 = 单位四元数），因为它们的朝向由 IK 从骨方向算出来。

## 边界（不做的事）

- 不做顶点焊接 / 减面：只改"哪些三角形属于哪个节点"，几何逐字节保留。
- 不做握拳烘焙：手是**张开**静止姿势。
- 不给腿做链：腿由片段驱动，第一人称看得到自己的身体与腿。
- 不处理"一个资产里有多个身体网格"：只取第一个既有 `mesh` 又有 `skin` 的节点。
"""

import argparse
import json
import math
import struct
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))

from merge_avatar_materials import read_glb  # noqa: E402
from preview_avatar_pose import read_vec_accessor  # noqa: E402

COMPONENT_FLOAT = 5126
COMPONENT_UINT = 5125
TYPE_VEC3 = "VEC3"
TYPE_VEC2 = "VEC2"
TYPE_SCALAR = "SCALAR"
TARGET_ARRAY_BUFFER = 34962
TARGET_ELEMENT_ARRAY_BUFFER = 34963
ALIGNMENT = 4

# 节点名（运行时按名字查找，改名必须同步 `avatar/AvatarParts.kt`）
PART_CORE = "BodyCore"
PART_HEAD = "BodyHead"
PART_ARMS = "BodyArms"
PART_HEAD_PIVOT = "AvatarHeadPivot"


def upper_node(side):
    """一侧上臂节点名（枢轴 = 肩）。"""
    return f"AvatarFpUpperArm{side}"


def forearm_node(side):
    """一侧前臂节点名（枢轴 = 肘，父节点是上臂）。"""
    return f"AvatarFpForearm{side}"


def hand_node(side):
    """一侧手节点名（枢轴 = 腕，父节点是前臂）。"""
    return f"AvatarFpHand{side}"


def shoulder_ball_node(side):
    """一侧肩球节点名（堵躯干侧的上臂开口）。"""
    return f"AvatarFpJointShoulder{side}"


def elbow_ball_node(side):
    """一侧肘球节点名（堵上臂 / 前臂之间的楔形缺口）。"""
    return f"AvatarFpJointElbow{side}"


# 球的经线 / 纬线段数。8 x 4 = 64 个三角形/球，四个球共 256 面：
# 三角面总量 = 蒙皮 7 671 + 刚性手臂 1 941 + 球 256 ~= 9.9k，卡在 AvatarRig.MAX_TRIANGLES(10 000) 以内。
# 再高一档（10 x 6）就会超预算，而球在静止姿势下根本看不见，不值得。
BALL_SEGMENTS = 8
BALL_RINGS = 4

# 球半径相对"该关节处管子半径"的倍数。1.15：留一点余量盖住顶点离散造成的缺口；
# 再大就会在关节处鼓出一个球，静止姿势下也看得见。
BALL_RADIUS_GAIN = 1.15

# 球半径下限 / 上限（模型空间，资产的 1 m 身高为单位）。
# 0.02 m ~= 手腕粗细的下限；0.07 m ~= 上臂粗细的上限（超过就是量错了）。
BALL_RADIUS_MIN = 0.02
BALL_RADIUS_MAX = 0.07

# 量"管子半径"时沿骨轴取多厚的一层（模型空间，米）。
RADIUS_SLAB = 0.02

# 指骨标记（VRM 0.x 命名）
FINGER_PREFIXES = ("Thumb", "Index", "Middle", "Ring", "Little")


def limb_of(bone_name):
    """骨名 -> 部件标签（CORE / HEAD / UPPER / LOWER / HAND）。"""
    if any(prefix in bone_name for prefix in FINGER_PREFIXES):
        return "HAND"
    if bone_name.endswith("_Hand"):
        return "HAND"
    if bone_name.endswith("_LowerArm"):
        return "LOWER"
    if bone_name.endswith("_UpperArm") or bone_name.endswith("_Shoulder"):
        return "UPPER"
    if "Head" in bone_name or "Face" in bone_name:
        return "HEAD"
    return "CORE"


def side_of(bone_name):
    """骨名 -> L / R / C。"""
    if "_L_" in bone_name:
        return "L"
    if "_R_" in bone_name:
        return "R"
    return "C"


def local_matrix(node):
    """glTF 节点 -> 4x4 局部矩阵（matrix 优先，否则 TRS 合成）。"""
    if "matrix" in node:
        return np.array(node["matrix"], dtype=float).reshape(4, 4).T
    translation = np.array(node.get("translation", [0.0, 0.0, 0.0]), dtype=float)
    rotation = np.array(node.get("rotation", [0.0, 0.0, 0.0, 1.0]), dtype=float)
    scale = np.array(node.get("scale", [1.0, 1.0, 1.0]), dtype=float)
    x, y, z, w = rotation
    basis = np.array(
        [
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
        ]
    )
    matrix = np.eye(4)
    matrix[:3, :3] = basis * scale
    matrix[:3, 3] = translation
    return matrix


def global_matrices(document):
    """每个节点的世界矩阵（递归 + 缓存，与父子顺序无关）。"""
    nodes = document["nodes"]
    parent = [None] * len(nodes)
    for index, node in enumerate(nodes):
        for child in node.get("children", []):
            parent[child] = index
    cache = {}

    def resolve(index):
        if index in cache:
            return cache[index]
        above = parent[index]
        world = local_matrix(nodes[index]) if above is None else resolve(above) @ local_matrix(nodes[index])
        cache[index] = world
        return world

    return [resolve(index) for index in range(len(nodes))]


def matrix_to_quaternion(matrix):
    """3x3 旋转矩阵 -> 四元数 (x, y, z, w)。"""
    m = matrix
    trace = m[0, 0] + m[1, 1] + m[2, 2]
    if trace > 0:
        s = math.sqrt(trace + 1.0) * 2
        w = 0.25 * s
        x = (m[2, 1] - m[1, 2]) / s
        y = (m[0, 2] - m[2, 0]) / s
        z = (m[1, 0] - m[0, 1]) / s
    elif m[0, 0] > m[1, 1] and m[0, 0] > m[2, 2]:
        s = math.sqrt(1.0 + m[0, 0] - m[1, 1] - m[2, 2]) * 2
        w = (m[2, 1] - m[1, 2]) / s
        x = 0.25 * s
        y = (m[0, 1] + m[1, 0]) / s
        z = (m[0, 2] + m[2, 0]) / s
    elif m[1, 1] > m[2, 2]:
        s = math.sqrt(1.0 + m[1, 1] - m[0, 0] - m[2, 2]) * 2
        w = (m[0, 2] - m[2, 0]) / s
        x = (m[0, 1] + m[1, 0]) / s
        y = 0.25 * s
        z = (m[1, 2] + m[2, 1]) / s
    else:
        s = math.sqrt(1.0 + m[2, 2] - m[0, 0] - m[1, 1]) * 2
        w = (m[1, 0] - m[0, 1]) / s
        x = (m[0, 2] + m[2, 0]) / s
        y = (m[1, 2] + m[2, 1]) / s
        z = 0.25 * s
    return [x, y, z, w]


class GlbWriter:
    """在原有二进制块尾部追加数据，并登记 bufferView / accessor。"""

    def __init__(self, document, binary):
        self.document = document
        self.binary = bytearray(binary)
        self.document["accessors"] = list(document.get("accessors", []))
        self.document["bufferViews"] = list(document.get("bufferViews", []))
        self.document["meshes"] = list(document.get("meshes", []))
        self.document["nodes"] = list(document.get("nodes", []))

    def add_view(self, data, target):
        """追加一段字节（4 字节对齐），返回 bufferView 下标。"""
        while len(self.binary) % ALIGNMENT:
            self.binary.append(0)
        offset = len(self.binary)
        self.binary.extend(data)
        self.document["bufferViews"].append(
            {"buffer": 0, "byteOffset": offset, "byteLength": len(data), "target": target}
        )
        return len(self.document["bufferViews"]) - 1

    def add_accessor(self, view, component_type, type_name, count, minimum=None, maximum=None):
        """登记一个 accessor（POSITION 必须带 min/max）。"""
        accessor = {"bufferView": view, "componentType": component_type, "count": count, "type": type_name}
        if minimum is not None:
            accessor["min"] = [float(value) for value in minimum]
            accessor["max"] = [float(value) for value in maximum]
        self.document["accessors"].append(accessor)
        return len(self.document["accessors"]) - 1

    def add_float_vec3(self, values):
        """float32 VEC3（顶点位置 / 法线）。"""
        values = np.asarray(values, dtype=np.float32)
        view = self.add_view(values.tobytes(), TARGET_ARRAY_BUFFER)
        return self.add_accessor(
            view,
            COMPONENT_FLOAT,
            TYPE_VEC3,
            len(values),
            minimum=values.min(axis=0),
            maximum=values.max(axis=0),
        )

    def add_float_vec2(self, values):
        """float32 VEC2（UV）。"""
        values = np.asarray(values, dtype=np.float32)
        view = self.add_view(values.tobytes(), TARGET_ARRAY_BUFFER)
        return self.add_accessor(view, COMPONENT_FLOAT, TYPE_VEC2, len(values))

    def add_uint32_scalar(self, values):
        """uint32 索引。"""
        values = np.asarray(values, dtype=np.uint32)
        view = self.add_view(values.tobytes(), TARGET_ELEMENT_ARRAY_BUFFER)
        return self.add_accessor(view, COMPONENT_UINT, TYPE_SCALAR, len(values))

    def finish(self):
        """把二进制块长度写回 buffers[0]。"""
        while len(self.binary) % ALIGNMENT:
            self.binary.append(0)
        self.document["buffers"][0]["byteLength"] = len(self.binary)


def write_glb(path, document, binary):
    """写 GLB：JSON 块用空格补齐，BIN 块用 0 补齐。"""
    json_bytes = json.dumps(document, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    while len(json_bytes) % ALIGNMENT:
        json_bytes += b" "
    while len(binary) % ALIGNMENT:
        binary += b"\0"
    total = 12 + 8 + len(json_bytes) + 8 + len(binary)
    with open(path, "wb") as handle:
        handle.write(struct.pack("<4sII", b"glTF", 2, total))
        handle.write(struct.pack("<II", len(json_bytes), 0x4E4F534A))
        handle.write(json_bytes)
        handle.write(struct.pack("<II", len(binary), 0x004E4942))
        handle.write(binary)


def sphere_triangles(center, radius, uv):
    """生成一个 UV 球的所有三角形（位置 / 法线 / UV 逐角点展开）。

    @param center 球心（模型空间，米）
    @param radius 半径（米）
    @param uv 全部顶点共用的 UV：取关节附近皮肤 / 袖子的贴图坐标，让球与管子同色。
      贴图是 1024^2 图集，UV 被压成一个点等于"取一个像素的颜色"。
    @return (positions, normals, uvs)，每三个一组是一个三角形
    """
    positions, normals, uvs = [], [], []
    grid = []
    for ring in range(BALL_RINGS + 1):
        polar = math.pi * ring / BALL_RINGS
        row = []
        for segment in range(BALL_SEGMENTS):
            azimuth = 2.0 * math.pi * segment / BALL_SEGMENTS
            direction = np.array(
                [
                    math.sin(polar) * math.cos(azimuth),
                    math.cos(polar),
                    math.sin(polar) * math.sin(azimuth),
                ]
            )
            row.append(center + direction * radius)
        grid.append(row)
    for ring in range(BALL_RINGS):
        for segment in range(BALL_SEGMENTS):
            following = (segment + 1) % BALL_SEGMENTS
            a = grid[ring][segment]
            b = grid[ring][following]
            c = grid[ring + 1][segment]
            d = grid[ring + 1][following]
            for triangle in ((a, c, b), (b, c, d)):
                for vertex in triangle:
                    positions.append(vertex)
                    normal = vertex - center
                    normals.append(normal / max(np.linalg.norm(normal), 1e-9))
                    uvs.append(uv)
    return positions, normals, uvs


def tubular_radius(points, axis_origin, axis_direction, slab=RADIUS_SLAB):
    """量"沿轴一层顶点"的管子半径：取垂直轴距离的中位数。

    中位数而不是最大值：拆分边界上常混进袖子 / 衣摆的少量离群顶点，
    最大值会被一个离群点带到两倍以上（实测上臂 p90 0.053、max 0.080）。

    @param points 该部件全部顶点（模型空间）
    @param axis_origin 关节点
    @param axis_direction 骨轴方向
    @return 半径（米）；层内没有顶点时返回 0
    """
    u = np.asarray(axis_direction, dtype=float)
    length = np.linalg.norm(u)
    if length < 1e-9:
        return 0.0
    u = u / length
    relative = points - axis_origin
    along = relative @ u
    inside = np.abs(along) < slab
    if not inside.any():
        return 0.0
    perpendicular = relative[inside] - np.outer(along[inside], u)
    distances = np.linalg.norm(perpendicular, axis=1)
    distances = distances[distances > 1e-6]
    if len(distances) == 0:
        return 0.0
    return float(np.median(distances))


def group_vertices(entries):
    """一组三元组里的全部顶点下标（去重，升序）。

    @param entries [(primitive_index, triangle)]
    @return 顶点下标数组
    """
    flat = np.array([vertex for _, triangle in entries for vertex in triangle], dtype=int)
    return np.unique(flat)


def nearest_uv(points, uvs, target):
    """离 target 最近的顶点的 UV（给关节球取色用）。"""
    distances = np.linalg.norm(points - target, axis=1)
    return uvs[int(np.argmin(distances))]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("input")
    parser.add_argument("output", nargs="?")
    parser.add_argument("--report", action="store_true", help="只打印分组统计，不写文件")
    parser.add_argument("--verify", action="store_true", help="写完之后回读，检查静止姿势是否与源件一致")
    args = parser.parse_args()

    document, binary = read_glb(args.input)
    nodes = document["nodes"]
    node_names = [node.get("name", f"#{index}") for index, node in enumerate(nodes)]
    skin = document["skins"][0]
    joint_nodes = skin["joints"]
    bone_names = [node_names[index] for index in joint_nodes]
    worlds = global_matrices(document)

    body_node_index = next(
        (
            index
            for index, node in enumerate(nodes)
            if node.get("mesh") is not None and node.get("skin") is not None
        ),
        None,
    )
    if body_node_index is None:
        raise SystemExit("找不到身体网格节点（需要同时带 mesh 与 skin）")
    body_mesh = document["meshes"][nodes[body_node_index]["mesh"]]
    body_skin_index = nodes[body_node_index].get("skin", 0)
    # 快照原始图元：后面会把 `body_mesh` 的图元原地改成 `BodyCore`，
    # 不能在改完之后再去读它当"源几何"。
    source_primitives = list(body_mesh["primitives"])
    print(f"身体节点={node_names[body_node_index]} 图元={len(body_mesh['primitives'])}")

    def bone_world(name):
        """骨的世界矩阵（骨架静止姿势）。"""
        return worlds[joint_nodes[bone_names.index(name)]]

    joints = {}
    for side in ("L", "R"):
        joints[side] = {
            "shoulder": bone_world(f"J_Bip_{side}_UpperArm")[:3, 3],
            "elbow": bone_world(f"J_Bip_{side}_LowerArm")[:3, 3],
            "wrist": bone_world(f"J_Bip_{side}_Hand")[:3, 3],
            "wrist_world": bone_world(f"J_Bip_{side}_Hand"),
        }
        middle_name = next(
            (name for name in (f"J_Bip_{side}_Middle1", f"J_Bip_{side}_Middle2") if name in bone_names),
            None,
        )
        thumb_name = next(
            (name for name in (f"J_Bip_{side}_Thumb1", f"J_Bip_{side}_Thumb2") if name in bone_names),
            None,
        )
        if middle_name is None or thumb_name is None:
            raise SystemExit(f"骨骼缺中指根 / 拇指根（{side}）：无法确定手挂件的局部轴")
        wrist = joints[side]["wrist"]
        finger_axis = bone_world(middle_name)[:3, 3] - wrist
        finger_axis = finger_axis / np.linalg.norm(finger_axis)
        palm_normal = np.cross(finger_axis, bone_world(thumb_name)[:3, 3] - wrist)
        palm_normal = palm_normal / max(np.linalg.norm(palm_normal), 1e-9)
        up_axis = np.cross(palm_normal, finger_axis)
        joints[side]["basis"] = np.stack([finger_axis, up_axis, palm_normal], axis=1)

    part_triangles = {"CORE": {}, "HEAD": {}, "ARMS": {}}
    rigid_triangles = {}
    for side in ("L", "R"):
        for part in ("UPPER", "LOWER", "HAND"):
            rigid_triangles[f"{part}_{side}"] = []
    source_points = {}
    source_uvs = {}
    for primitive_index, primitive in enumerate(source_primitives):
        attributes = primitive["attributes"]
        if "JOINTS_0" not in attributes:
            raise SystemExit("身体网格没有蒙皮权重，无法按骨权重分区")
        primitive_joints = read_vec_accessor(document, binary, attributes["JOINTS_0"], 4).astype(int)
        weights = read_vec_accessor(document, binary, attributes["WEIGHTS_0"], 4)
        indices = read_vec_accessor(document, binary, primitive["indices"], 1).astype(int).reshape(-1)
        positions = read_vec_accessor(document, binary, attributes["POSITION"], 3)
        uvs = read_vec_accessor(document, binary, attributes["TEXCOORD_0"], 2)
        source_points[primitive_index] = positions
        source_uvs[primitive_index] = uvs
        for face in range(len(indices) // 3):
            triangle = [int(v) for v in indices[face * 3:face * 3 + 3]]
            # 三角形的归属骨 = 三个顶点权重求和最大的那根（比"任一顶点主导骨"稳：
            # 边界上的三角形权重会跨两根骨，按三角面求和才能得到唯一归属）
            tally = {}
            for vertex in triangle:
                for slot in range(4):
                    weight = float(weights[vertex][slot])
                    if weight <= 0:
                        continue
                    name = bone_names[int(primitive_joints[vertex][slot])]
                    tally[name] = tally.get(name, 0.0) + weight
            dominant = max(tally.items(), key=lambda item: item[1])[0]
            part = limb_of(dominant)
            if part == "CORE":
                part_triangles["CORE"].setdefault(primitive_index, []).extend(triangle)
            elif part == "HEAD":
                part_triangles["HEAD"].setdefault(primitive_index, []).extend(triangle)
            else:
                side = side_of(dominant)
                if side == "C":
                    raise SystemExit(f"手臂骨没有左右标记：{dominant}")
                rigid_triangles[f"{part}_{side}"].append((primitive_index, triangle))
                part_triangles["ARMS"].setdefault(primitive_index, []).extend(triangle)

    counts = {
        "CORE": sum(len(t) for t in part_triangles["CORE"].values()) // 3,
        "HEAD": sum(len(t) for t in part_triangles["HEAD"].values()) // 3,
        "ARMS": sum(len(t) for t in part_triangles["ARMS"].values()) // 3,
    }
    rigid_counts = {name: len(entries) for name, entries in rigid_triangles.items()}
    rigid_total = sum(rigid_counts.values())
    print("蒙皮分组三角面：", counts)
    print("刚体分组三角面：", rigid_counts, "合计", rigid_total)
    print(
        "预估总面数（含四个关节球）：",
        sum(counts.values()) + rigid_total + 4 * BALL_SEGMENTS * BALL_RINGS * 2,
    )
    if args.report:
        return

    writer = GlbWriter(document, binary)

    def bake_rigid(name, entries, origin, basis=None):
        """把三角形烘到"枢轴局部坐标"（`skins = 0` 的刚性网格）。

        @param name 网格名（日志用）
        @param entries [(primitive_index, triangle)]
        @param origin 枢轴位置（模型空间，米）
        @param basis 3x3 基变换；None = 模型轴（上臂 / 前臂），手挂件传手部基向量
        @return (mesh_index, 顶点数)
        """
        by_primitive = {}
        for primitive_index, triangle in entries:
            by_primitive.setdefault(primitive_index, []).append(triangle)
        to_local = np.linalg.inv(basis) if basis is not None else np.eye(3)
        primitives = []
        vertex_count = 0
        for primitive_index in sorted(by_primitive):
            source = source_primitives[primitive_index]
            attributes = source["attributes"]
            positions = source_points[primitive_index]
            uvs = source_uvs[primitive_index]
            normals = read_vec_accessor(document, binary, attributes["NORMAL"], 3)
            baked_positions, baked_normals, baked_uvs = [], [], []
            for triangle in by_primitive[primitive_index]:
                for vertex in triangle:
                    baked_positions.append(to_local @ (positions[vertex] - origin))
                    normal = to_local @ normals[vertex]
                    length = np.linalg.norm(normal)
                    baked_normals.append(normal / length if length > 1e-9 else normal)
                    baked_uvs.append(uvs[vertex])
            rebuilt = {
                "attributes": {
                    "POSITION": writer.add_float_vec3(baked_positions),
                    "NORMAL": writer.add_float_vec3(baked_normals),
                    "TEXCOORD_0": writer.add_float_vec2(baked_uvs),
                },
                "indices": writer.add_uint32_scalar(list(range(len(baked_positions)))),
                "mode": 4,
            }
            if "material" in source:
                rebuilt["material"] = source["material"]
            primitives.append(rebuilt)
            vertex_count += len(baked_positions)
        writer.document["meshes"].append({"name": f"{name}.baked", "primitives": primitives})
        return len(writer.document["meshes"]) - 1, vertex_count

    def add_node(name, mesh_index=None, translation=None, rotation=None, children=None):
        """登记一个新节点（挂在场景根，即模型空间），返回下标。"""
        node = {"name": name}
        if mesh_index is not None:
            node["mesh"] = mesh_index
        if translation is not None:
            node["translation"] = [float(value) for value in translation]
        if rotation is not None:
            node["rotation"] = [float(value) for value in rotation]
        if children:
            node["children"] = list(children)
        writer.document["nodes"].append(node)
        index = len(writer.document["nodes"]) - 1
        writer.document["scenes"][0]["nodes"].append(index)
        return index

    def skinned_primitives(part_name, by_primitive):
        """一个蒙皮部件的图元列表：复用原属性 accessor，只新增索引 accessor。"""
        primitives = []
        for primitive_index in sorted(by_primitive):
            source = source_primitives[primitive_index]
            rebuilt = {
                "attributes": dict(source["attributes"]),
                "indices": writer.add_uint32_scalar(by_primitive[primitive_index]),
                "mode": source.get("mode", 4),
            }
            if "material" in source:
                rebuilt["material"] = source["material"]
            primitives.append(rebuilt)
        if not primitives:
            raise SystemExit(f"蒙皮部件 {part_name} 没有三角形（骨骼分组是否与实际资产一致？）")
        return primitives

    # 躯干**原地改写原网格**：新加一个网格会把原网格变成"没有节点引用的孤儿"，
    # 文件里就多一份 7 671 面的死数据（翻查 GLB 面数时会误以为超预算）。
    body_mesh["primitives"] = skinned_primitives(PART_CORE, part_triangles["CORE"])
    body_mesh["name"] = f"{PART_CORE}.baked"
    nodes[body_node_index]["name"] = PART_CORE

    body_parent_index = next(
        (index for index, node in enumerate(nodes) if body_node_index in node.get("children", [])),
        None,
    )
    if body_parent_index is None:
        raise SystemExit("找不到身体网格的父节点")

    def add_skinned_node(name, by_primitive):
        """新增一个与身体同骨架、同父节点的蒙皮节点。"""
        writer.document["meshes"].append(
            {"name": f"{name}.baked", "primitives": skinned_primitives(name, by_primitive)}
        )
        mesh_index = len(writer.document["meshes"]) - 1
        writer.document["nodes"].append({"name": name, "mesh": mesh_index, "skin": body_skin_index})
        index = len(writer.document["nodes"]) - 1
        writer.document["nodes"][body_parent_index].setdefault("children", []).append(index)
        return index

    add_skinned_node(PART_HEAD, part_triangles["HEAD"])
    add_skinned_node(PART_ARMS, part_triangles["ARMS"])

    report = []
    for side in ("L", "R"):
        shoulder = joints[side]["shoulder"]
        elbow = joints[side]["elbow"]
        wrist = joints[side]["wrist"]
        upper_mesh, _ = bake_rigid(upper_node(side), rigid_triangles[f"UPPER_{side}"], shoulder)
        forearm_mesh, _ = bake_rigid(forearm_node(side), rigid_triangles[f"LOWER_{side}"], elbow)
        hand_mesh, hand_vertices = bake_rigid(
            hand_node(side), rigid_triangles[f"HAND_{side}"], wrist, joints[side]["basis"]
        )
        if hand_vertices == 0:
            raise SystemExit(f"{side} 手部没有三角形，刚体手烘焙失败")

        # 关节球：球心在枢轴上 => 旋转不变，任何角度都能盖住管口
        upper_vertices = group_vertices(rigid_triangles[f"UPPER_{side}"])
        forearm_vertices = group_vertices(rigid_triangles[f"LOWER_{side}"])
        upper_radius = tubular_radius(
            source_points[0][upper_vertices], shoulder, elbow - shoulder
        )
        forearm_radius = tubular_radius(
            source_points[0][forearm_vertices], elbow, wrist - elbow
        )
        shoulder_radius = min(max(upper_radius * BALL_RADIUS_GAIN, BALL_RADIUS_MIN), BALL_RADIUS_MAX)
        elbow_radius = min(max(forearm_radius * BALL_RADIUS_GAIN, BALL_RADIUS_MIN), BALL_RADIUS_MAX)

        def ball_mesh(name, center, radius, segment_vertices):
            """生成一个球网格；颜色取该段里离球心最近的那个顶点的 UV。

            ## 球心必须是**局部的 (0,0,0)**，不能传 [center]
            
            节点上已经写了 `translation = 球心`（肩球挂场景根、肘球挂前臂），
            球体顶点若再按绝对球心生成，渲染位置会被平移**两次**
            （2026-12-05 实测：肩球飘到 y≈2.45 m、肘球飘到 2×肘高，四颗球全部离开身体）。
            球是旋转对称的，局部原点生成 + 节点平移就是唯一正确写法。
            """
            positions_of_segment = source_points[0][segment_vertices]
            local = int(np.argmin(np.linalg.norm(positions_of_segment - center, axis=1)))
            uv = source_uvs[0][int(segment_vertices[local])]
            positions, normals, uvs = sphere_triangles(np.zeros(3), radius, uv)
            source = source_primitives[0]
            primitive = {
                "attributes": {
                    "POSITION": writer.add_float_vec3(positions),
                    "NORMAL": writer.add_float_vec3(normals),
                    "TEXCOORD_0": writer.add_float_vec2(uvs),
                },
                "indices": writer.add_uint32_scalar(list(range(len(positions)))),
                "mode": 4,
            }
            if "material" in source:
                primitive["material"] = source["material"]
            writer.document["meshes"].append({"name": f"{name}.baked", "primitives": [primitive]})
            return len(writer.document["meshes"]) - 1

        shoulder_ball_mesh = ball_mesh(shoulder_ball_node(side), shoulder, shoulder_radius, upper_vertices)
        elbow_ball_mesh = ball_mesh(elbow_ball_node(side), elbow, elbow_radius, forearm_vertices)

        # 前臂节点挂在上臂下：平移 = 肘相对肩的静止偏移，随上臂一起转
        forearm_index = add_node(
            forearm_node(side),
            mesh_index=forearm_mesh,
            translation=elbow - shoulder,
        )
        elbow_ball_index = add_node(
            elbow_ball_node(side),
            mesh_index=elbow_ball_mesh,
            translation=elbow - shoulder,
        )
        writer.document["nodes"][forearm_index].setdefault("children", []).append(elbow_ball_index)

        # 手节点挂在前臂下：平移 = 腕相对肘的静止偏移。
        # 静止旋转 = 手部基向量 B（不是"手骨世界旋转 x B"）：
        # 顶点是按 B⁻¹(P−W) 烘的，只有旋转写 B 时 静止渲染 == 源件 的姿势；
        # 写成手骨旋转会把静止手扭一个角度（第一帧写入之前能看到）。
        hand_index = add_node(
            hand_node(side),
            mesh_index=hand_mesh,
            translation=wrist - elbow,
            rotation=matrix_to_quaternion(joints[side]["basis"]),
        )
        writer.document["nodes"][forearm_index].setdefault("children", []).append(hand_index)

        add_node(
            upper_node(side),
            mesh_index=upper_mesh,
            translation=shoulder,
            children=[forearm_index],
        )
        add_node(shoulder_ball_node(side), mesh_index=shoulder_ball_mesh, translation=shoulder)

        report.append(
            {
                "side": side,
                "shoulder": [round(float(v), 4) for v in shoulder],
                "elbow": [round(float(v), 4) for v in elbow],
                "wrist": [round(float(v), 4) for v in wrist],
                "upperLength": round(float(np.linalg.norm(elbow - shoulder)), 4),
                "forearmLength": round(float(np.linalg.norm(wrist - elbow)), 4),
                "shoulderBallRadius": round(shoulder_radius, 4),
                "elbowBallRadius": round(elbow_radius, 4),
            }
        )

    head_vertices = np.unique(
        np.array([triangle for values in part_triangles["HEAD"].values() for triangle in values]).reshape(-1)
    )
    head_center = source_points[0][head_vertices].mean(axis=0)
    add_node(PART_HEAD_PIVOT, translation=head_center)

    writer.finish()
    write_glb(args.output, writer.document, bytes(writer.binary))
    print(f"已写出 {args.output}")
    for item in report:
        print(
            "  {side} 肩={shoulder} 肘={elbow} 腕={wrist} 上臂={upperLength}m 前臂={forearmLength}m "
            "肩球={shoulderBallRadius}m 肘球={elbowBallRadius}m".format(**item)
        )
    print(f"  头中心（模型空间）={np.round(head_center, 4).tolist()}")

    if args.verify:
        verify(args.input, args.output)


def verify(source_path, output_path):
    """回读输出件，检查三件事：面数预算、节点树、静止姿势与源件一致。

    "静止姿势一致"的判据：把刚性件的顶点按节点链的静止变换搬回模型空间，
    与源件的三角形集合比对（三角形三个角点的坐标都相同才算命中）。
    """
    source, source_binary = read_glb(source_path)
    output, output_binary = read_glb(output_path)
    body_node = next(
        node for node in source["nodes"] if node.get("mesh") is not None and node.get("skin") is not None
    )
    source_primitive = source["meshes"][body_node["mesh"]]["primitives"][0]
    source_positions = read_vec_accessor(source, source_binary, source_primitive["attributes"]["POSITION"], 3)
    source_indices = read_vec_accessor(source, source_binary, source_primitive["indices"], 1).astype(int)
    source_triangles = set(
        tuple(np.round(source_positions[source_indices[i:i + 3]], 4).reshape(-1))
        for i in range(0, len(source_indices), 3)
    )

    total_triangles = 0
    for mesh in output["meshes"]:
        for primitive in mesh["primitives"]:
            total_triangles += len(read_vec_accessor(output, output_binary, primitive["indices"], 1)) // 3
    print(f"回读：总三角面 {total_triangles}")

    worlds = global_matrices(output)
    nodes = output["nodes"]
    matched = 0
    missing = 0
    for index, node in enumerate(nodes):
        name = node.get("name", "")
        if not name.startswith("AvatarFp") or "Joint" in name:
            continue
        mesh = output["meshes"][node["mesh"]]
        for primitive in mesh["primitives"]:
            positions = read_vec_accessor(output, output_binary, primitive["attributes"]["POSITION"], 3)
            world = worlds[index]
            moved = positions @ world[:3, :3].T + world[:3, 3]
            for start in range(0, len(moved), 3):
                triangle = tuple(np.round(moved[start:start + 3], 4).reshape(-1))
                if triangle in source_triangles:
                    matched += 1
                else:
                    missing += 1
    print(f"  静止姿势：{matched} 个三角形与源件对齐，{missing} 个未命中")

    # 关节球：所有顶点必须**正好落在自己节点的原点上、距离等于半径**
    # （球体顶点若按绝对球心生成、节点又写了 translation，就会被平移两次 —— 2026-12-05 实测踩过）
    for index, node in enumerate(nodes):
        name = node.get("name", "")
        if "Joint" not in name:
            continue
        mesh = output["meshes"][node["mesh"]]
        distances = []
        for primitive in mesh["primitives"]:
            positions = read_vec_accessor(output, output_binary, primitive["attributes"]["POSITION"], 3)
            distances.extend(np.linalg.norm(positions, axis=1).tolist())
        low, high = min(distances), max(distances)
        if not (high - low < high * 0.05 + 1e-4):
            raise SystemExit(f"{name} 不是以节点为球心的球（局部半径 {low:.4f}…{high:.4f}）")
        print(f"  {name} 局部半径 {low:.4f}…{high:.4f}（球心在节点原点）")

    required = [PART_CORE, PART_HEAD, PART_ARMS, PART_HEAD_PIVOT]
    for side in ("L", "R"):
        required += [
            upper_node(side),
            forearm_node(side),
            hand_node(side),
            shoulder_ball_node(side),
            elbow_ball_node(side),
        ]
    names = {node.get("name") for node in nodes}
    absent = [name for name in required if name not in names]
    if absent:
        raise SystemExit(f"缺节点：{absent}")
    print("  节点：齐全")
    print(f"  材质数 {len(output.get('materials', []))}（上限 1）")

    if total_triangles > 10_000:
        raise SystemExit(f"三角面 {total_triangles} 超出 10 000 预算")
    if matched == 0:
        raise SystemExit("静止姿势检查没有匹配到任何三角形")
    if missing > matched * 0.02:
        raise SystemExit(f"静止姿势偏差过大：{missing} 个三角形对不上源件")


if __name__ == "__main__":
    main()


