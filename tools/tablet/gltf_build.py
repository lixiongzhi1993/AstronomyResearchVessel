"""最小的 glTF 2.0 / GLB 写出器：只覆盖本项目程序化资产需要的部分。

为什么自己写而不是用 `trimesh` / `pygltflib`：
- 本项目的 `tools/tripo3d/glb_io.py` 只负责**读取与改字节**，没有构造能力；
- 依赖越少越好复现，GLB 容器本身也简单（12 字节头 + 两个对齐块）；
- 只用到 `POSITION / NORMAL / TEXCOORD_0 / indices` 四类访问器与 PBR 材质，
  引入第三方库的收益不抵"版本变化 / 装不上"的代价。

坐标与单位约定：调用方传进来的顶点就是**米**，模型已经按目标尺寸摆好、
以包围盒几何中心为原点。本写出器**不做任何变换**。

参考：glTF 2.0 规范 §3.6（bufferView 对齐）、§5.24（accessor min/max 必填规则）。
"""

from __future__ import annotations

import json
import struct
from pathlib import Path

import numpy as np
from PIL import Image

GLB_MAGIC = 0x46546C67
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942

FLOAT = 5126
UNSIGNED_SHORT = 5123
ARRAY_BUFFER = 34962
ELEMENT_ARRAY_BUFFER = 34963

# 采样器常量：REPEAT / CLAMP_TO_EDGE 与 LINEAR / LINEAR_MIPMAP_LINEAR
WRAP_REPEAT = 10497
WRAP_CLAMP = 33071
FILTER_LINEAR = 9729
FILTER_MIPMAP = 9987


class GltfBuilder:
    """累积 bufferView / accessor / 材质 / 贴图，最后一次性写成 .glb。

    用法：先 `add_primitive` 若干次，再 `write`。所有 buffer 数据按**加入顺序**
    连续堆在同一个二进制块里，每个 bufferView 的 byteOffset 自动 4 字节对齐
    （未对齐的访问器在部分引擎上会被静默拒绝）。
    """

    def __init__(self) -> None:
        self.doc: dict = {
            "asset": {"version": "2.0", "generator": "spacetraveler gltf_build.py"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"mesh": 0, "name": "TabletShell"}],
            "meshes": [{"name": "TabletShell", "primitives": []}],
            "materials": [],
            "bufferViews": [],
            "accessors": [],
            "buffers": [],
            "textures": [],
            "images": [],
            "samplers": [],
        }
        self.binary = bytearray()

    # ---------- 底层：bufferView / accessor ----------

    def _append(self, data: bytes, target: int | None) -> int:
        """把一段字节追加到二进制块，返回 bufferView 下标。"""
        padding = (4 - len(self.binary) % 4) % 4
        self.binary += b"\x00" * padding
        view = {"buffer": 0, "byteOffset": len(self.binary), "byteLength": len(data)}
        if target is not None:
            view["target"] = target
        self.doc["bufferViews"].append(view)
        self.binary += data
        return len(self.doc["bufferViews"]) - 1

    def add_accessor(
        self,
        array: np.ndarray,
        type_name: str,
        component: int,
        target: int | None,
        with_bounds: bool = False,
    ) -> int:
        """写入一个 accessor。

        `with_bounds=True` 时补 `min`/`max`：规范要求 **POSITION 必须**有，
        而且引擎与 `tools/tripo3d/validate_glb.py` 都靠它算包围盒
        （本项目已踩过：顶点改了却不改 min/max，验证器读到的还是旧尺寸）。
        """
        data = np.ascontiguousarray(array).tobytes()
        view = self._append(data, target)
        accessor = {
            "bufferView": view,
            "componentType": component,
            "count": int(array.shape[0]),
            "type": type_name,
        }
        if with_bounds:
            flat = np.asarray(array).reshape(array.shape[0], -1)
            accessor["min"] = [float(v) for v in flat.min(axis=0)]
            accessor["max"] = [float(v) for v in flat.max(axis=0)]
        self.doc["accessors"].append(accessor)
        return len(self.doc["accessors"]) - 1

    # ---------- 材质与贴图 ----------

    def add_sampler(
        self,
        wrap_x: int = WRAP_REPEAT,
        wrap_y: int = WRAP_REPEAT,
        mag: int = FILTER_LINEAR,
        min_filter: int = FILTER_MIPMAP,
    ) -> int:
        """写入一个采样器，返回下标。"""
        self.doc["samplers"].append(
            {"magFilter": mag, "minFilter": min_filter, "wrapS": wrap_x, "wrapT": wrap_y}
        )
        return len(self.doc["samplers"]) - 1

    def add_image(self, image: Image.Image, lossless: bool = True) -> int:
        """把一张图塞进 bufferView，返回 image 下标。

        `lossless=True` 用 PNG（带 alpha 的徽记必须如此，JPEG 没有 alpha），
        否则写 JPEG（不透明的大图更省体积）。
        """
        buffer = _encode_image(image, lossless)
        view = self._append(buffer, None)
        mime = "image/png" if buffer[:8] == b"\x89PNG\r\n\x1a\n" else "image/jpeg"
        self.doc["images"].append({"bufferView": view, "mimeType": mime})
        return len(self.doc["images"]) - 1

    def add_texture(self, image_index: int, sampler_index: int | None = None) -> int:
        """把一个 image 包成 texture，返回下标。"""
        texture = {"source": image_index}
        if sampler_index is not None:
            texture["sampler"] = sampler_index
        self.doc["textures"].append(texture)
        return len(self.doc["textures"]) - 1

    def add_material(self, material: dict) -> int:
        """写入一个材质（原样收下调用方给的 glTF 材质字典）。"""
        self.doc["materials"].append(material)
        return len(self.doc["materials"]) - 1

    # ---------- 网格 ----------

    def add_primitive(
        self,
        positions: np.ndarray,
        normals: np.ndarray,
        indices: np.ndarray,
        material: int,
        uvs: np.ndarray | None = None,
    ) -> None:
        """加入一个图元（三角面）。positions/normals 单位米、float32，uvs 在 [0, 1]。"""
        positions = np.asarray(positions, dtype=np.float32)
        normals = np.asarray(normals, dtype=np.float32)
        attributes = {
            "POSITION": self.add_accessor(positions, "VEC3", FLOAT, ARRAY_BUFFER, with_bounds=True),
            "NORMAL": self.add_accessor(normals, "VEC3", FLOAT, ARRAY_BUFFER),
        }
        if uvs is not None:
            attributes["TEXCOORD_0"] = self.add_accessor(
                np.asarray(uvs, dtype=np.float32), "VEC2", FLOAT, ARRAY_BUFFER
            )
        # 索引类型按顶点数选：本项目所有部件都远小于 65536，uint16 就够
        index_array = np.asarray(indices, dtype=np.uint16)
        index_accessor = self.add_accessor(index_array, "SCALAR", UNSIGNED_SHORT, ELEMENT_ARRAY_BUFFER)
        self.doc["meshes"][0]["primitives"].append(
            {"attributes": attributes, "indices": index_accessor, "material": material, "mode": 4}
        )

    # ---------- 写出 ----------

    def write(self, path: Path) -> None:
        """按 glTF 2.0 容器规范写出：JSON 块补空格、BIN 块补零，各自 4 字节对齐。"""
        blob = bytes(self.binary)
        self.doc["buffers"] = [{"byteLength": len(blob)}]
        payload = json.dumps(self.doc, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
        payload += b" " * ((4 - len(payload) % 4) % 4)
        padded_blob = blob + b"\x00" * ((4 - len(blob) % 4) % 4)
        total = 12 + 8 + len(payload) + 8 + len(padded_blob)
        out = bytearray()
        out += struct.pack("<III", GLB_MAGIC, 2, total)
        out += struct.pack("<II", len(payload), CHUNK_JSON)
        out += payload
        out += struct.pack("<II", len(padded_blob), CHUNK_BIN)
        out += padded_blob
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        Path(path).write_bytes(bytes(out))


def _encode_image(image: Image.Image, lossless: bool) -> bytes:
    """把 PIL 图编码成字节流（PNG 或 JPEG）。"""
    import io

    buffer = io.BytesIO()
    if lossless:
        image.save(buffer, format="PNG", optimize=True)
    else:
        image.convert("RGB").save(buffer, format="JPEG", quality=92)
    return buffer.getvalue()
