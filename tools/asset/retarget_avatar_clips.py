"""把源 GLB 的动画片段按**同名骨**重定向到目标 GLB（纯 Python，不需要 Blender）。

用法：
    python tools/asset/retarget_avatar_clips.py <源.glb（带片段）> <目标.glb> <输出.glb> [--fps 30]

为什么按名字而不是按骨架结构：本项目两套资产的骨名是同一套 VRM 0.x 写法
（`J_Bip_C_Hips` … `J_Bip_L_UpperArm`），名字本身就是稳定的对应关系；
按层级下标硬对会在任一边增删次级骨（手指、乳摇、表情）时整体错位。

## 重定向算法（父空间旋转增量）

对每根对应骨 `j`、每个时刻 `t`：

1. 源骨的**父空间旋转增量** `Δ(t) = Ls_rest⁻¹ ⊗ Ls(t)`（`L` 是 glTF 里的局部旋转）。
2. 目标骨的局部旋转 `Lt(t) = Lt_rest ⊗ Δ(t)`。

为什么在**父空间**里做而不是在世界空间里做：两套 rig 的 rest pose 不同
（源接近 T-pose、Shibu 是 A-pose）。把"世界空间里多转了多少"直接乘到目标 rest 上，
会把"A-pose 与 T-pose 的差"当成动作一起转过去（实测：手臂整个抬到头顶）。
父空间增量天然保留 rest 差异 —— `t` 取源 rest 时刻时，目标姿势**严格等于**目标 rest，
而动作的摆幅与相位沿同名骨一一对应。这条也顺带说明：本法要求两边骨轴约定一致
（本项目两边都是 VRM 0.x 的 `J_Bip_*`），跨到 Mixamo 那套轴约定就要另做映射。

髋部平移：源髋的局部平移减去 rest，按"目标髋高度 / 源髋高度"缩放后加到目标髋上。
只做这一个关节的平移是有意的 —— 其余关节的平移在人体动画里都是静止量，
搬过去只会放大两边骨骼长度的差异。

## 边界

- 只重定向**两边都存在的骨**；目标里多出来的次级骨（乳摇、表情、裙摆）保持 rest，
  由它们自己的 spring/物理或干脆不动。
- 缩放通道不搬（两套交付件的缩放都是 1）；目标节点原有的 TRS 只在旋转 / 髋平移上被覆盖。
- 采样率：默认 30 fps（源片段本身就是 30 fps 烘的），用源片段自己的关键帧时间点做并集，
  不再二次均匀重采样，避免把阶跃式的关键帧抹平。
"""

import argparse
import json
import math
import struct
import sys
from collections import OrderedDict
from pathlib import Path

CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942
ALIGNMENT_BYTES = 4


# --------------------------------------------------------------------------- GLB 读写


def read_glb(path):
    """返回 (json 字典, 二进制 bytes)。"""
    data = Path(path).read_bytes()
    magic, _version, total = struct.unpack("<4sII", data[:12])
    if magic != b"glTF":
        raise ValueError(f"{path} 不是 GLB")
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
    return document, binary


def write_glb(path, document, binary):
    """写 GLB；二进制补 4 字节对齐。"""
    payload = bytearray(binary)
    while len(payload) % ALIGNMENT_BYTES:
        payload.append(0)
    document["buffers"] = [{"byteLength": len(payload)}]
    json_bytes = json.dumps(document, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4:
        json_bytes += b" "
    total = 12 + 8 + len(json_bytes) + 8 + len(payload)
    with open(path, "wb") as handle:
        handle.write(struct.pack("<4sII", b"glTF", 2, total))
        handle.write(struct.pack("<II", len(json_bytes), CHUNK_JSON))
        handle.write(json_bytes)
        handle.write(struct.pack("<II", len(payload), CHUNK_BIN))
        handle.write(bytes(payload))


def accessor_element_bytes(document, accessor):
    """一个元素的字节数（按 componentType × type 分量）。"""
    component_bytes = {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}[accessor["componentType"]]
    components = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}[accessor["type"]]
    return component_bytes * components, components


def read_accessor(document, binary, accessor_index):
    """读一个 accessor，返回 list[tuple]，支持 byteStride 交错布局。"""
    accessor = document["accessors"][accessor_index]
    element_bytes, components = accessor_element_bytes(document, accessor)
    view = document["bufferViews"][accessor["bufferView"]]
    stride = view.get("byteStride") or element_bytes
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    code = {5126: "f", 5125: "I", 5123: "H", 5121: "B", 5122: "h", 5120: "b"}[accessor["componentType"]]
    values = []
    for element in range(accessor["count"]):
        offset = start + element * stride
        values.append(struct.unpack_from("<" + code * components, binary, offset))
    return values


# --------------------------------------------------------------------------- 四元数


def quat_mul(a, b):
    """四元数乘法（glTF 顺序 xyzw）。"""
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (
        aw * bx + ax * bw + ay * bz - az * by,
        aw * by - ax * bz + ay * bw + az * bx,
        aw * bz + ax * by - ay * bx + az * bw,
        aw * bw - ax * bx - ay * by - az * bz,
    )


def quat_inverse(q):
    """单位四元数求逆 = 共轭。"""
    x, y, z, w = q
    return (-x, -y, -z, w)


def quat_normalize(q):
    x, y, z, w = q
    length = math.sqrt(x * x + y * y + z * z + w * w)
    if length < 1e-12:
        return (0.0, 0.0, 0.0, 1.0)
    return (x / length, y / length, z / length, w / length)


def quat_slerp(a, b, t):
    """球面插值；两值接近时退化成线性插值再归一化。"""
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    dot = ax * bx + ay * by + az * bz + aw * bw
    if dot < 0.0:
        bx, by, bz, bw = -bx, -by, -bz, -bw
        dot = -dot
    if dot > 0.9995:
        return quat_normalize((ax + (bx - ax) * t, ay + (by - ay) * t, az + (bz - az) * t, aw + (bw - aw) * t))
    theta = math.acos(max(-1.0, min(1.0, dot)))
    sin_theta = math.sin(theta)
    wa = math.sin((1.0 - t) * theta) / sin_theta
    wb = math.sin(t * theta) / sin_theta
    return quat_normalize((ax * wa + bx * wb, ay * wa + by * wb, az * wa + bz * wb, aw * wa + bw * wb))


# --------------------------------------------------------------------------- 骨架


class Skeleton:
    """一棵节点树的 rest 局部变换与按名字的索引。"""

    def __init__(self, document):
        self.document = document
        self.nodes = document["nodes"]
        self.parent = {}
        for index, node in enumerate(self.nodes):
            for child in node.get("children", []):
                self.parent[child] = index
        self.by_name = {}
        for index, node in enumerate(self.nodes):
            name = node.get("name")
            if name and name not in self.by_name:
                self.by_name[name] = index
        self.rest_rotation = {}
        self.rest_translation = {}
        for index, node in enumerate(self.nodes):
            rotation = node.get("rotation", [0.0, 0.0, 0.0, 1.0])
            translation = node.get("translation", [0.0, 0.0, 0.0])
            self.rest_rotation[index] = quat_normalize(tuple(rotation))
            self.rest_translation[index] = tuple(translation)
        self.rest_global_rotation = {}
        for index in self._topological_order():
            parent = self.parent.get(index)
            local = self.rest_rotation[index]
            self.rest_global_rotation[index] = (
                local if parent is None else quat_mul(self.rest_global_rotation[parent], local)
            )

    def _topological_order(self):
        """父在子之前的节点顺序（从每个场景根做 DFS）。"""
        order = []
        roots = []
        for scene in self.document.get("scenes", []):
            roots.extend(scene.get("nodes", []))
        if not roots:
            roots = [index for index in range(len(self.nodes)) if index not in self.parent]
        stack = list(reversed(roots))
        while stack:
            index = stack.pop()
            order.append(index)
            for child in reversed(self.nodes[index].get("children", [])):
                stack.append(child)
        return order


# --------------------------------------------------------------------------- 片段解析


def parse_clip(document, binary, animation):
    """返回 {节点下标: {path: (times, values)}}。"""
    channels = {}
    for channel in animation["channels"]:
        target = channel["target"]
        node_index = target["node"]
        path = target["path"]
        sampler = animation["samplers"][channel["sampler"]]
        times = [value[0] for value in read_accessor(document, binary, sampler["input"])]
        values = [tuple(value) for value in read_accessor(document, binary, sampler["output"])]
        # 同一节点同一路径出现多条只取第一条（glTF 不允许重复，防坏数据）
        channels.setdefault(node_index, {}).setdefault(path, (times, values))
    return channels


def sample_channel(times, values, time, is_rotation):
    """按时间取样；只有 1 个关键帧时返回该值。"""
    if len(values) == 1:
        return quat_normalize(values[0]) if is_rotation else values[0]
    # 二分找区间
    low, high = 0, len(times) - 1
    if time <= times[0]:
        return quat_normalize(values[0]) if is_rotation else values[0]
    if time >= times[-1]:
        return quat_normalize(values[-1]) if is_rotation else values[-1]
    while high - low > 1:
        middle = (low + high) // 2
        if times[middle] <= time:
            low = middle
        else:
            high = middle
    span = times[high] - times[low]
    factor = 0.0 if span <= 1e-9 else (time - times[low]) / span
    if is_rotation:
        return quat_slerp(values[low], values[high], factor)
    return tuple(values[low][i] + (values[high][i] - values[low][i]) * factor for i in range(len(values[low])))


def clip_timeline(channels):
    """片段里所有通道时间点的并集（四舍五入到 1e-5 去重）。"""
    seen = OrderedDict()
    for paths in channels.values():
        for times, _values in paths.values():
            for time in times:
                seen.setdefault(round(time, 5), time)
    return [seen[key] for key in sorted(seen)]


# --------------------------------------------------------------------------- 重定向


# --------------------------------------------------------------------------- 骨轴与旋转工具


def quat_rotate(q, v):
    """用四元数旋转一个三维向量（v' = q·v·q⁻¹）。"""
    x, y, z, w = q
    tx = 2.0 * (y * v[2] - z * v[1])
    ty = 2.0 * (z * v[0] - x * v[2])
    tz = 2.0 * (x * v[1] - y * v[0])
    return (
        v[0] + w * tx + (y * tz - z * ty),
        v[1] + w * ty + (z * tx - x * tz),
        v[2] + w * tz + (x * ty - y * tx),
    )


def quat_between(a, b):
    """从单位方向 `a` 转到单位方向 `b` 的最小旋转（四元数，xyzw）。"""
    cx = a[1] * b[2] - a[2] * b[1]
    cy = a[2] * b[0] - a[0] * b[2]
    cz = a[0] * b[1] - a[1] * b[0]
    dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    length = math.sqrt(cx * cx + cy * cy + cz * cz)
    if length < 1e-8:
        if dot > 0.0:
            return (0.0, 0.0, 0.0, 1.0)
        # 完全反向：任取一条与 a 垂直的轴转 180°，结果与取哪条轴无关（对线段而言）
        helper = (1.0, 0.0, 0.0) if abs(a[0]) < 0.9 else (0.0, 1.0, 0.0)
        axis = (
            a[1] * helper[2] - a[2] * helper[1],
            a[2] * helper[0] - a[0] * helper[2],
            a[0] * helper[1] - a[1] * helper[0],
        )
        norm = math.sqrt(axis[0] ** 2 + axis[1] ** 2 + axis[2] ** 2)
        return quat_normalize((axis[0] / norm, axis[1] / norm, axis[2] / norm, 0.0))
    angle = math.atan2(length, dot)
    half = angle / 2.0
    scale = math.sin(half) / length
    return (cx * scale, cy * scale, cz * scale, math.cos(half))


# 躯干链的"主骨轴"是下一节，不能按最长子骨选 —— 髋的最长子骨是腿，
# 拿腿的方向去对齐髋，整个身体会被带歪。
SPINE_CHAIN_PREFERENCE = {
    "J_Bip_C_Hips": "J_Bip_C_Spine",
    "J_Bip_C_Spine": "J_Bip_C_Chest",
    "J_Bip_C_Chest": "J_Bip_C_Neck",
    "J_Bip_C_Neck": "J_Bip_C_Head",
}

# 骨轴太短时（眼睛、指节末端这类）方向噪声大，退回"整帧朝向增量"。
MIN_AIM_SEGMENT_M = 0.02


def retarget_clip(source, target, channels, timeline):
    """返回 {目标节点下标: {"rotation": [...], "translation": [...]}}（只含需要写的关节）。"""
    mapped = {}
    for name, target_index in target.by_name.items():
        source_index = source.by_name.get(name)
        if source_index is not None:
            mapped[target_index] = source_index
    if not mapped:
        raise ValueError("两套骨架没有同名骨，无法重定向")

    hips_name = "J_Bip_C_Hips"
    source_hips = source.by_name.get(hips_name)
    target_hips = target.by_name.get(hips_name)
    height_ratio = 1.0
    if source_hips is not None and target_hips is not None:
        source_height = abs(source.rest_translation[source_hips][1])
        target_height = abs(target.rest_translation[target_hips][1])
        # 髋的局部 Y 只是粗略高度；用它当缩放比足够（两边都是直立 rest pose）
        if source_height > 1e-6:
            height_ratio = target_height / source_height

    # 骨轴：子关节相对本骨的局部平移方向，就是"这根骨指向哪"。
    # 两边各算一份，对齐时用它，而不是对齐整帧朝向 —— 两套 rig 的 rest pose 不同
    # （源是 A-pose、Shibu 是 T-pose），整帧朝向对齐会把"A/T 的差"当成动作搬过去。
    source_to_target = {source_index: target_index for target_index, source_index in mapped.items()}
    aim = {}
    for target_index, source_index in mapped.items():
        parent_node = source.nodes[source_index]
        children = [child for child in parent_node.get("children", []) if child in source_to_target]
        if not children:
            continue
        preferred_name = SPINE_CHAIN_PREFERENCE.get(parent_node.get("name"))
        chosen = None
        if preferred_name is not None:
            chosen = next(
                (child for child in children if source.nodes[child].get("name") == preferred_name), None
            )
        if chosen is None:
            chosen = max(children, key=lambda child: sum(value * value for value in source.rest_translation[child]))
        source_length = math.sqrt(sum(value * value for value in source.rest_translation[chosen]))
        child_target = source_to_target.get(chosen)
        if source_length < MIN_AIM_SEGMENT_M or child_target is None:
            continue
        target_length = math.sqrt(sum(value * value for value in target.rest_translation[child_target]))
        if target_length < MIN_AIM_SEGMENT_M:
            continue
        aim[target_index] = (
            tuple(value / source_length for value in source.rest_translation[chosen]),
            tuple(value / target_length for value in target.rest_translation[child_target]),
        )

    source_order = source._topological_order()
    target_order = target._topological_order()
    # 片段首帧的髋平移 = 该片段的"静置基准"（见下面第 3 步的说明）
    source_reference = (0.0, 0.0, 0.0)
    if source_hips is not None:
        hips_channels = channels.get(source_hips, {})
        if "translation" in hips_channels:
            source_reference = sample_channel(*hips_channels["translation"], timeline[0], False)
        else:
            source_reference = source.rest_translation[source_hips]
    result = {target_index: {"rotation": []} for target_index in mapped}
    if target_hips is not None and target_hips in result:
        result[target_hips]["translation"] = []

    for time in timeline:
        # 1) 源骨架在该时刻的世界朝向（父骨转了，子骨的世界朝向跟着变）
        source_world = {}
        for node_index in source_order:
            paths = channels.get(node_index, {})
            local = (
                sample_channel(*paths["rotation"], time, True)
                if "rotation" in paths
                else source.rest_rotation[node_index]
            )
            parent = source.parent.get(node_index)
            source_world[node_index] = local if parent is None else quat_mul(source_world[parent], local)

        # 2) 目标：让每根骨的**骨轴方向**等于源骨在该时刻的方向，再换回局部旋转
        target_world = {}
        for node_index in target_order:
            parent = target.parent.get(node_index)
            parent_world = target_world.get(parent) if parent is not None else None
            if node_index not in mapped:
                local = target.rest_rotation[node_index]
                target_world[node_index] = quat_mul(parent_world, local) if parent_world else local
                continue
            source_index = mapped[node_index]
            if node_index in aim:
                source_axis, target_axis = aim[node_index]
                rest_direction = quat_rotate(target.rest_global_rotation[node_index], target_axis)
                animated_direction = quat_rotate(source_world[source_index], source_axis)
                swing = quat_between(rest_direction, animated_direction)
                world = quat_mul(swing, target.rest_global_rotation[node_index])
            else:
                # 没有可用骨轴（叶片骨 / 眼睛 / 指末）：退回整帧朝向增量
                delta = quat_mul(source_world[source_index], quat_inverse(source.rest_global_rotation[source_index]))
                world = quat_mul(delta, target.rest_global_rotation[node_index])
            local = world if parent_world is None else quat_mul(quat_inverse(parent_world), world)
            result[node_index]["rotation"].append(quat_normalize(local))
            target_world[node_index] = world

        # 3) 髋部平移：只搬"片段内部的起伏"，**不搬片段自带的常量位移**。
        #
        # 实测 crew 的 run 片段把髋常驻在 +X 0.547 m（idle 的 z 也有 -0.128），
        # 这是编排时留下的静置偏移，不是动作。若原样搬过来，形象会整体斜挂在原点旁边
        # （重定向后实测偏 1.07 m）。所以以片段首帧为原点，只保留相对运动
        # （跳跃弧线、跑动重心起伏都在这里面）。
        if target_hips is not None and source_hips is not None and "translation" in result.get(target_hips, {}):
            paths = channels.get(source_hips, {})
            if "translation" in paths:
                animated = sample_channel(*paths["translation"], time, False)
                target_rest = target.rest_translation[target_hips]
                result[target_hips]["translation"].append(
                    tuple(
                        target_rest[i] + (animated[i] - source_reference[i]) * height_ratio
                        for i in range(3)
                    )
                )
            else:
                result[target_hips]["translation"].append(target.rest_translation[target_hips])
    return result, len(mapped)


def append_accessor(document, binary, values, accessor_type, with_bounds):
    """把一串元组写进二进制并登记 bufferView / accessor，返回 accessor 下标。"""
    components = {"SCALAR": 1, "VEC3": 3, "VEC4": 4}[accessor_type]
    payload = bytearray()
    for value in values:
        payload.extend(struct.pack("<" + "f" * components, *value))
    while len(binary) % ALIGNMENT_BYTES:
        binary.append(0)
    view_index = len(document["bufferViews"])
    document["bufferViews"].append({"buffer": 0, "byteOffset": len(binary), "byteLength": len(payload)})
    binary.extend(payload)
    accessor = {
        "bufferView": view_index,
        "componentType": 5126,
        "count": len(values),
        "type": accessor_type,
    }
    if with_bounds:
        accessor["min"] = [min(value[i] for value in values) for i in range(components)]
        accessor["max"] = [max(value[i] for value in values) for i in range(components)]
    document["accessors"].append(accessor)
    return len(document["accessors"]) - 1


def main():
    parser = argparse.ArgumentParser(description="按同名骨重定向动画片段")
    parser.add_argument("source", help="带片段的源 GLB")
    parser.add_argument("target", help="要接收片段的目标 GLB（会被复制到输出）")
    parser.add_argument("output", help="输出 GLB")
    parser.add_argument("--facing-yaw", type=float, default=90.0,
                        help="把目标模型整体绕 +Y 转多少度，使朝向与源资产一致（Shibu 面朝 +Z、crew 面朝 +X，故 90）")
    args = parser.parse_args()

    source_document, source_binary = read_glb(args.source)
    target_document, target_binary = read_glb(args.target)
    source = Skeleton(source_document)
    target = Skeleton(target_document)

    if not source_document.get("animations"):
        raise SystemExit("源 GLB 没有片段")

    overlap = [name for name in target.by_name if name in source.by_name]
    print(f"源骨 {len(source.by_name)} 根，目标骨 {len(target.by_name)} 根，同名骨 {len(overlap)} 根")

    binary = bytearray(target_binary)
    animations = []
    for animation in source_document["animations"]:
        clip_name = animation.get("name") or f"clip{len(animations)}"
        channels = parse_clip(source_document, source_binary, animation)
        timeline = clip_timeline(channels)
        samples, mapped_count = retarget_clip(source, target, channels, timeline)
        input_accessor = append_accessor(
            target_document, binary, [(time,) for time in timeline], "SCALAR", True
        )
        samplers = []
        output_channels = []
        for node_index, paths in samples.items():
            for path, values in paths.items():
                accessor_type = "VEC4" if path == "rotation" else "VEC3"
                output_accessor = append_accessor(target_document, binary, values, accessor_type, False)
                samplers.append({"input": input_accessor, "output": output_accessor, "interpolation": "LINEAR"})
                output_channels.append({
                    "sampler": len(samplers) - 1,
                    "target": {"node": node_index, "path": path},
                })
        animations.append({"name": clip_name, "samplers": samplers, "channels": output_channels})
        print(f"  {clip_name}: {len(timeline)} 帧 / {len(samplers)} 通道 / 时长 {timeline[-1]:.2f}s（映射 {mapped_count} 骨）")

    target_document["animations"] = animations
    if abs(args.facing_yaw) > 1e-6:
        # 只转场景根节点：局部旋转不变（world 左乘一个全局旋转不改变任何 local），
        # 所以动画数据不用重算，整机连骨架 + 蒙皮一起转过去。
        yaw = quat_normalize((
            0.0,
            math.sin(math.radians(args.facing_yaw) / 2.0),
            0.0,
            math.cos(math.radians(args.facing_yaw) / 2.0),
        ))
        for scene in target_document.get("scenes", []):
            for node_index in scene.get("nodes", []):
                node = target_document["nodes"][node_index]
                node["rotation"] = list(
                    quat_normalize(quat_mul(yaw, tuple(node.get("rotation", [0.0, 0.0, 0.0, 1.0]))))
                )
        print(f"朝向修正：场景根绕 +Y 转 {args.facing_yaw:.0f}°")
    write_glb(args.output, target_document, binary)
    size_kb = Path(args.output).stat().st_size // 1024
    print(f"写出 {args.output}：{size_kb} KB，片段 {[a['name'] for a in animations]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
