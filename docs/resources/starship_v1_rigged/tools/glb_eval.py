"""GLB（glTF 2.0 二进制）最小求值器：读网格、求节点全局变换、按动画采样、做蒙皮。

## 为什么自己写

本机**没有 Blender**（`Get-Command blender` 为空），而 `D6a` 必须在
`LandingGear_Deploy` 的末帧（t = 2.0 s）量三个起落架接地点。
`tools/gear_group_envelope.json` 是 rest pose 的顶点坐标，前腿还在背脊里（Y 5.16–7.37），
不能当接地点用（见 `docs/design/egress.md` §1.4）。

这个文件只做三件事，够用即可：

1. 解析 GLB 的 JSON / BIN 两个 chunk，按 accessor 取顶点、权重、动画关键帧；
2. 按节点层级算全局矩阵；按动画通道在指定时刻采样后重算全局矩阵；
3. 按 glTF 2.0 的蒙皮公式 `p' = Σ w_i · (global(joint_i) · inverseBind_i) · p` 求蒙皮后顶点。

## 不做什么

- 不做材质 / 贴图（贴图另见 `measure_hatch_anchors.py`）；
- 不做语义化的 glTF 校验（那是 `validate_glb.py` 的职责）；
- 不处理 `KHR_draco_mesh_compression`（本资产未使用；用了会在 accessor 取不到数据时报错）。

坐标系与原文件一致：glTF 右手系，+Y 向上，本资产的机头是 **−Z**。
"""

from __future__ import annotations

import json
import struct

import numpy as np

# glTF componentType → numpy dtype（规范 3.6.2.2）
_COMPONENT_DTYPE = {
    5120: np.int8,
    5121: np.uint8,
    5122: np.int16,
    5123: np.uint16,
    5125: np.uint32,
    5126: np.float32,
}

# glTF type → 分量数
_TYPE_COMPONENTS = {
    "SCALAR": 1,
    "VEC2": 2,
    "VEC3": 3,
    "VEC4": 4,
    "MAT2": 4,
    "MAT3": 9,
    "MAT4": 16,
}

_GLB_MAGIC = 0x46546C67
_CHUNK_JSON = 0x4E4F534A
_CHUNK_BIN = 0x004E4942


class Glb:
    """一份 GLB 的只读视图：JSON 描述 + BIN 缓冲。"""

    def __init__(self, path: str):
        with open(path, "rb") as handle:
            data = handle.read()
        magic, version, total_length = struct.unpack_from("<III", data, 0)
        if magic != _GLB_MAGIC:
            raise ValueError(f"不是 GLB：magic=0x{magic:08X}")
        if version != 2:
            raise ValueError(f"只支持 glTF 2.0，实际 version={version}")

        offset = 12
        json_chunk = None
        bin_chunk = b""
        while offset < total_length:
            chunk_length, chunk_type = struct.unpack_from("<II", data, offset)
            offset += 8
            chunk = data[offset : offset + chunk_length]
            offset += chunk_length
            if chunk_type == _CHUNK_JSON:
                json_chunk = chunk
            elif chunk_type == _CHUNK_BIN:
                bin_chunk = chunk
        if json_chunk is None:
            raise ValueError("GLB 缺 JSON chunk")

        self.gltf = json.loads(json_chunk.decode("utf-8"))
        self.bin = bin_chunk

        # 父节点表：动画采样后要自根向下重算全局矩阵
        self.parent_of = {}
        for index, node in enumerate(self.gltf.get("nodes", [])):
            for child in node.get("children", []):
                self.parent_of[child] = index

    # ------------------------------------------------------------------ accessor

    def accessor(self, index: int) -> np.ndarray:
        """读一个 accessor 为 `(count, components)` 的 numpy 数组。"""
        accessor = self.gltf["accessors"][index]
        if "bufferView" not in accessor:
            # 规范允许稀疏 accessor 不带 bufferView；本资产未使用
            raise ValueError(f"accessor {index} 没有 bufferView（稀疏 accessor 未支持）")
        view = self.gltf["bufferViews"][accessor["bufferView"]]
        dtype = np.dtype(_COMPONENT_DTYPE[accessor["componentType"]])
        components = _TYPE_COMPONENTS[accessor["type"]]
        count = accessor["count"]

        start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
        packed_size = dtype.itemsize * components
        stride = view.get("byteStride") or packed_size
        if stride == packed_size:
            array = np.frombuffer(
                self.bin, dtype=dtype, count=count * components, offset=start
            ).reshape(count, components)
        else:
            rows = [
                np.frombuffer(
                    self.bin, dtype=dtype, count=components, offset=start + i * stride
                )
                for i in range(count)
            ]
            array = np.stack(rows)

        if accessor.get("normalized") and dtype.kind in "iu":
            # 规范：归一化整数按类型上限换算到 [0,1] 或 [-1,1]
            info = np.iinfo(dtype)
            if dtype.kind == "u":
                array = array.astype(np.float64) / info.max
            else:
                array = np.maximum(array.astype(np.float64) / info.max, -1.0)
        return array

    # ------------------------------------------------------------------ nodes

    def node_local_matrix(self, index: int) -> np.ndarray:
        """节点自身的局部矩阵（glTF 列主序，转成行主序用）。"""
        node = self.gltf["nodes"][index]
        if "matrix" in node:
            return np.array(node["matrix"], dtype=np.float64).reshape(4, 4).T
        translation = np.array(node.get("translation", [0.0, 0.0, 0.0]), dtype=np.float64)
        rotation = np.array(node.get("rotation", [0.0, 0.0, 0.0, 1.0]), dtype=np.float64)
        scale = np.array(node.get("scale", [1.0, 1.0, 1.0]), dtype=np.float64)
        return trs_matrix(translation, rotation, scale)

    def global_matrices(self, local_overrides: dict[int, np.ndarray] | None = None) -> dict[int, np.ndarray]:
        """所有节点的全局矩阵（场景根 → 节点）。

        @param local_overrides 可选：用动画采样后的局部矩阵覆盖同 index 的节点
        """
        overrides = local_overrides or {}
        result: dict[int, np.ndarray] = {}
        roots = []
        for scene in self.gltf.get("scenes", []):
            roots.extend(scene.get("nodes", []))
        if not roots:
            raise ValueError("GLB 没有 scene 根节点")

        stack = [(root, np.eye(4)) for root in roots]
        while stack:
            index, parent_matrix = stack.pop()
            local = overrides.get(index)
            if local is None:
                local = self.node_local_matrix(index)
            world = parent_matrix @ local
            result[index] = world
            for child in self.gltf["nodes"][index].get("children", []):
                stack.append((child, world))
        missing = set(range(len(self.gltf["nodes"]))) - set(result)
        if missing:
            raise ValueError(f"有节点不在场景图里：{sorted(missing)}")
        return result

    # ------------------------------------------------------------------ animation

    def animation_by_name(self, name: str) -> dict:
        """按名字取动画（**不要用下标**：Blender 按动作名排序，顺序可能变）。"""
        for animation in self.gltf.get("animations", []):
            if animation.get("name") == name:
                return animation
        names = [animation.get("name") for animation in self.gltf.get("animations", [])]
        raise KeyError(f"动画 {name!r} 不存在；现有 {names}")

    def animation_duration_s(self, animation: dict) -> float:
        """动画时长（秒）= 所有采样器输入的最大值，与播放器读到的时长同源。"""
        duration = 0.0
        for sampler in animation["samplers"]:
            times = self.accessor(sampler["input"])[:, 0]
            duration = max(duration, float(times.max()))
        return duration

    def sample_local_matrices(self, animation: dict, time_s: float) -> dict[int, np.ndarray]:
        """在 `time_s` 采样动画，返回被动画改写的节点的局部矩阵。

        glTF 的通道是"按节点 + 按路径"覆盖局部 TRS 的一部分；未被动画覆盖的路径
        仍取节点自身的值。旋转用球面线性插值（规范对 LINEAR 旋转的要求），
        平移 / 缩放用线性插值。
        """
        translation_overrides: dict[int, np.ndarray] = {}
        rotation_overrides: dict[int, np.ndarray] = {}
        scale_overrides: dict[int, np.ndarray] = {}

        for channel in animation["channels"]:
            target = channel["target"]
            path = target["path"]
            node_index = target.get("node")
            if node_index is None:
                continue
            sampler = animation["samplers"][channel["sampler"]]
            times = self.accessor(sampler["input"])[:, 0]
            values = self.accessor(sampler["output"])
            if times.size == 0:
                continue
            clamped = min(max(time_s, float(times[0])), float(times[-1]))
            if path == "rotation":
                value = _sample_quaternion(times, values, clamped, sampler.get("interpolation", "LINEAR"))
                rotation_overrides[node_index] = value
            elif path == "translation":
                value = _sample_linear(times, values, clamped)
                translation_overrides[node_index] = value
            elif path == "scale":
                value = _sample_linear(times, values, clamped)
                scale_overrides[node_index] = value
            elif path == "weights":
                # 本资产没有形态键；出现时明确报错，避免静默算错
                raise ValueError("发现 morph target weights 动画，本脚本未支持")
            else:
                raise ValueError(f"未知动画路径：{path}")

        matrices: dict[int, np.ndarray] = {}
        touched = set(translation_overrides) | set(rotation_overrides) | set(scale_overrides)
        for index in touched:
            node = self.gltf["nodes"][index]
            if "matrix" in node:
                raise ValueError(f"节点 {index} 用 matrix 而非 TRS，无法叠加动画")
            translation = translation_overrides.get(
                index, np.array(node.get("translation", [0.0, 0.0, 0.0]), dtype=np.float64)
            )
            rotation = rotation_overrides.get(
                index, np.array(node.get("rotation", [0.0, 0.0, 0.0, 1.0]), dtype=np.float64)
            )
            scale = scale_overrides.get(
                index, np.array(node.get("scale", [1.0, 1.0, 1.0]), dtype=np.float64)
            )
            matrices[index] = trs_matrix(translation, rotation, scale)
        return matrices

    # ------------------------------------------------------------------ mesh

    def skinned_vertices(self, mesh_node_index: int, globals_: dict[int, np.ndarray]) -> dict:
        """求一个蒙皮网格在给定全局矩阵下的顶点位置与权重信息。

        @return dict：
            - `positions` `(N,3)`：蒙皮后的顶点（场景坐标，米）
            - `joint_names` `(J,)`：skin.joints 对应的节点名
            - `dominant_joint` `(N,)`：每顶点权重最大的 joint 在 `joint_names` 里的下标
            - `weights` `(N,4)`：原始权重（供净空判定区分船体与起落架）
        """
        node = self.gltf["nodes"][mesh_node_index]
        if "skin" not in node:
            raise ValueError(f"节点 {mesh_node_index} 不是蒙皮网格")
        skin = self.gltf["skins"][node["skin"]]
        joint_nodes = skin["joints"]
        joint_names = [self.gltf["nodes"][index].get("name", f"joint{index}") for index in joint_nodes]
        inverse_bind = self.accessor(skin["inverseBindMatrices"]).reshape(-1, 4, 4)
        # accessor 是列主序，转成行主序
        inverse_bind = np.transpose(inverse_bind, (0, 2, 1))

        joint_matrices = np.stack(
            [globals_[node_index] @ inverse_bind[i] for i, node_index in enumerate(joint_nodes)]
        )

        mesh = self.gltf["meshes"][node["mesh"]]
        all_positions = []
        all_dominant = []
        all_weights = []
        for primitive in mesh["primitives"]:
            attributes = primitive["attributes"]
            if "JOINTS_0" not in attributes or "WEIGHTS_0" not in attributes:
                raise ValueError("primitive 缺 JOINTS_0 / WEIGHTS_0")
            positions = self.accessor(attributes["POSITION"]).astype(np.float64)
            joints = self.accessor(attributes["JOINTS_0"]).astype(np.int64)
            weights = self.accessor(attributes["WEIGHTS_0"]).astype(np.float64)

            # p' = Σ w_i · (global(joint_i) · IBM_i) · p
            homogeneous = np.concatenate(
                [positions, np.ones((positions.shape[0], 1), dtype=np.float64)], axis=1
            )
            skinned = np.zeros((positions.shape[0], 3), dtype=np.float64)
            for slot in range(weights.shape[1]):
                slot_weights = weights[:, slot]
                slot_joints = joints[:, slot]
                for joint_slot in np.unique(slot_joints):
                    mask = slot_joints == joint_slot
                    transformed = homogeneous[mask] @ joint_matrices[joint_slot].T
                    skinned[mask] += transformed[:, :3] * slot_weights[mask, None]

            all_positions.append(skinned)
            # 主导骨 = 权重最大的那个 slot 上记录的**关节下标**（不是 slot 下标）。
            # 本资产权重是硬权重 [1,0,0,0]，所以 slot 恒为 0 —— 用 slot 当关节会得到
            # "全部顶点归 root"，脚底净空与接地点都会算错。
            dominant_slot = np.argmax(weights, axis=1)
            all_dominant.append(joints[np.arange(joints.shape[0]), dominant_slot])
            all_weights.append(weights)

        return {
            "positions": np.concatenate(all_positions, axis=0),
            "joint_names": joint_names,
            "dominant_joint": np.concatenate(all_dominant, axis=0),
            "weights": np.concatenate(all_weights, axis=0),
        }

    def mesh_node_indices(self) -> list[int]:
        """所有带 `mesh` 的节点下标（本资产只有一个）。"""
        return [
            index
            for index, node in enumerate(self.gltf.get("nodes", []))
            if "mesh" in node
        ]


# ---------------------------------------------------------------------- helpers


def trs_matrix(translation: np.ndarray, rotation_xyzw: np.ndarray, scale: np.ndarray) -> np.ndarray:
    """T · R · S（行主序，列向量约定）。"""
    matrix = np.eye(4)
    matrix[:3, :3] = quaternion_to_matrix(rotation_xyzw) @ np.diag(scale)
    matrix[:3, 3] = translation
    return matrix


def quaternion_to_matrix(quaternion_xyzw: np.ndarray) -> np.ndarray:
    """单位四元数 `(x, y, z, w)` → 3×3 旋转矩阵。"""
    x, y, z, w = quaternion_xyzw
    norm = np.sqrt(x * x + y * y + z * z + w * w)
    if norm == 0:
        return np.eye(3)
    x, y, z, w = x / norm, y / norm, z / norm, w / norm
    return np.array(
        [
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
        ]
    )


def slerp(first: np.ndarray, second: np.ndarray, amount: float) -> np.ndarray:
    """四元数球面线性插值（输入 `xyzw`，处理最短路径与近似平行）。"""
    first = first / np.linalg.norm(first)
    second = second / np.linalg.norm(second)
    dot = float(np.dot(first, second))
    if dot < 0:
        second = -second
        dot = -dot
    if dot > 0.9995:
        blended = first + amount * (second - first)
        return blended / np.linalg.norm(blended)
    theta = np.arccos(np.clip(dot, -1.0, 1.0))
    sin_theta = np.sin(theta)
    return (
        np.sin((1 - amount) * theta) / sin_theta * first
        + np.sin(amount * theta) / sin_theta * second
    )


def _sample_linear(times: np.ndarray, values: np.ndarray, time_s: float) -> np.ndarray:
    if time_s <= times[0]:
        return values[0].astype(np.float64)
    if time_s >= times[-1]:
        return values[-1].astype(np.float64)
    right = int(np.searchsorted(times, time_s, side="right"))
    left = right - 1
    span = times[right] - times[left]
    amount = 0.0 if span == 0 else float((time_s - times[left]) / span)
    return (1 - amount) * values[left] + amount * values[right]


def _sample_quaternion(
    times: np.ndarray, values: np.ndarray, time_s: float, interpolation: str
) -> np.ndarray:
    if interpolation == "STEP":
        # Blender 对"常量段"会导出 STEP：在下一帧之前保持前一个关键帧的值。
        # 起点之前取第 0 帧，终点之后取末帧。
        index = int(np.searchsorted(times, time_s, side="right")) - 1
        return values[min(max(index, 0), len(times) - 1)].astype(np.float64)
    if interpolation != "LINEAR":
        # 规范里 CUBICSPLINE 的 output 是 (in-tangent, value, out-tangent) 三倍长；
        # 本资产只用 LINEAR / STEP（README §3 说"纯旋转"），遇到其它插值必须报错而不是猜。
        raise ValueError(f"未支持的旋转插值：{interpolation}")
    if time_s <= times[0]:
        return values[0].astype(np.float64)
    if time_s >= times[-1]:
        return values[-1].astype(np.float64)
    right = int(np.searchsorted(times, time_s, side="right"))
    left = right - 1
    span = times[right] - times[left]
    amount = 0.0 if span == 0 else float((time_s - times[left]) / span)
    return slerp(values[left].astype(np.float64), values[right].astype(np.float64), amount)
