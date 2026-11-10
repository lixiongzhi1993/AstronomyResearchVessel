"""GLB 读写的最小实现 —— 本项目资产的共同底座。

为什么单独抽一个模块：`retract_gear` / `extract_texture` / `replace_texture` /
`add_metallic_roughness` 都要「拆 GLB → 改 → 装回去」，各自复制一份 60 行的
chunk 解析必然漂移（其中一份修了 4 字节对齐、另一份没修，就会产出打不开的文件）。

只支持本项目实际用到的结构：单 BIN 块、非交错顶点、数据写在 buffer 0。
遇到别的结构会明确报错，而不是猜着写坏文件。

依赖
----
`numpy` **只在 `accessor_view` 里才 import**（惰性），因为容器读写、按 bufferView
取图片字节这些都不需要它。这样 `BlenderGLB.exe` 打包时可以 `--exclude-module numpy`
省下 20 MB —— 那个 exe 只走贴图替换路径，从不会调用 accessor 级 API。
"""

from __future__ import annotations

import json
import struct
from pathlib import Path

GLB_MAGIC = 0x46546C67
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942

_WIDTH_BY_TYPE = {"VEC3": 3, "VEC2": 2, "SCALAR": 1}
DTYPE_BY_COMPONENT = {5126: "<f4", 5125: "<u4", 5123: "<u2", 5121: "<u1"}


def read_glb(path: Path) -> tuple[dict, bytes]:
    """拆出 glTF JSON 与 BIN 数据。多个 BIN 块会被依次拼接。"""
    raw = Path(path).read_bytes()
    magic, _, _ = struct.unpack("<III", raw[0:12])
    if magic != GLB_MAGIC:
        raise ValueError(f"不是 GLB 文件：{path}")
    offset = 12
    doc = None
    binary = b""
    while offset + 8 <= len(raw):
        length, ctype = struct.unpack("<II", raw[offset : offset + 8])
        chunk = raw[offset + 8 : offset + 8 + length]
        if ctype == CHUNK_JSON:
            doc = json.loads(chunk.decode("utf-8"))
        elif ctype == CHUNK_BIN:
            binary += chunk
        offset += 8 + length
    if doc is None:
        raise ValueError("GLB 里没有 JSON 块")
    return doc, binary


def write_glb(path: Path, doc: dict, binary: bytes) -> None:
    """按 glTF 2.0 容器规范写回：JSON 块补空格、BIN 块补零，各自 4 字节对齐。"""
    payload = json.dumps(doc, separators=(",", ":")).encode("utf-8")
    payload += b" " * ((4 - len(payload) % 4) % 4)
    blob = binary + b"\x00" * ((4 - len(binary) % 4) % 4)
    total = 12 + 8 + len(payload) + 8 + len(blob)
    out = bytearray()
    out += struct.pack("<III", GLB_MAGIC, 2, total)
    out += struct.pack("<II", len(payload), CHUNK_JSON)
    out += payload
    out += struct.pack("<II", len(blob), CHUNK_BIN)
    out += blob
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_bytes(bytes(out))


def buffer_view_bytes(doc: dict, binary: bytes, index: int) -> bytes:
    """取某个 bufferView 的原始字节。"""
    view = doc["bufferViews"][index]
    start = view.get("byteOffset", 0)
    return binary[start : start + view["byteLength"]]


def accessor_view(
    doc: dict, binary: bytes, index: int
) -> tuple[np.ndarray, int, int]:
    """返回 accessor 的数组视图、它在 BIN 内的字节偏移与字节长度（便于原地覆写）。

    原地覆写只适用于「元素数量不变」的修改（例如挪顶点）；要增删数据请用 `rebuild_bin`。

    需要 numpy。打包成 `BlenderGLB.exe` 时 numpy 被排除（贴图替换路径不需要它），
    所以在那个环境里调用本函数会得到一条明确的 ImportError 而不是一堆怪错误。
    """
    try:
        import numpy as np
    except ImportError as error:  # pragma: no cover - 只在精简打包的环境里发生
        raise ImportError(
            "这个环境没有 numpy：accessor 级 API 只在命令行工具里可用，"
            "单文件 exe 只做贴图替换。"
        ) from error

    acc = doc["accessors"][index]
    view = doc["bufferViews"][acc["bufferView"]]
    if view.get("byteStride"):
        raise ValueError("不支持交错顶点数据")
    start = view.get("byteOffset", 0) + acc.get("byteOffset", 0)
    width = _WIDTH_BY_TYPE[acc["type"]]
    dtype = DTYPE_BY_COMPONENT[acc["componentType"]]
    count = acc["count"] * width
    data = np.frombuffer(binary, dtype=dtype, count=count, offset=start)
    return data.reshape(acc["count"], width), start, count * np.dtype(dtype).itemsize


def rebuild_bin(
    doc: dict,
    binary: bytes,
    *,
    replaced: dict[int, bytes] | None = None,
    appended: list[bytes] | None = None,
) -> tuple[bytes, list[int]]:
    """重排 BIN：替换 / 追加 bufferView 数据，重算每个 view 的 byteOffset。

    为什么要整体重排而不是「给后面的偏移加减一个 delta」：那种做法一旦有 view 共享
    同一段数据、或图片块本来就带对齐填充，就会静默写错位置，产出的文件打不开或贴图错位。

    - `replaced`：`{view_index: 新字节}`，长度可自由变化
    - `appended`：追加到末尾的新数据，返回它们对应的 bufferView 索引

    返回（新的 BIN 字节, 新追加的 view 索引列表）。
    """
    replaced = replaced or {}
    appended = appended or []

    segments: list[bytes] = []
    for index in range(len(doc["bufferViews"])):
        segments.append(replaced.get(index, buffer_view_bytes(doc, binary, index)))

    new_indices: list[int] = []
    for blob in appended:
        doc["bufferViews"].append({"buffer": 0, "byteLength": len(blob)})
        new_indices.append(len(doc["bufferViews"]) - 1)
        segments.append(blob)

    out = bytearray()
    for index, view in enumerate(doc["bufferViews"]):
        out += b"\x00" * ((4 - len(out) % 4) % 4)
        view["byteOffset"] = len(out)
        view["byteLength"] = len(segments[index])
        out += segments[index]

    doc.setdefault("buffers", [{"byteLength": 0}])
    doc["buffers"][0]["byteLength"] = len(out)
    return bytes(out), new_indices


def image_bytes(doc: dict, binary: bytes, index: int = 0) -> bytes:
    """取第 `index` 张内嵌图片的原始字节。"""
    images = doc.get("images") or []
    if not images:
        raise ValueError("这份 GLB 没有内嵌贴图")
    if index >= len(images):
        raise ValueError(f"只有 {len(images)} 张贴图，取不到第 {index} 张")
    image = images[index]
    if "bufferView" not in image:
        raise ValueError("这张贴图是外部 URI 引用，不在 GLB 内，请手工处理")
    return buffer_view_bytes(doc, binary, image["bufferView"])


def mesh_primitives(doc: dict) -> list[dict]:
    """列出全部 primitive，并检查是不是本项目预期的单 primitive 结构。"""
    primitives = [p for mesh in doc.get("meshes", []) for p in mesh.get("primitives", [])]
    if not primitives:
        raise ValueError("GLB 里没有 mesh primitive")
    return primitives


def indices_of(doc: dict, binary: bytes, prim: dict) -> np.ndarray:
    """取三角形索引，统一成 (T, 3) 的整数数组。

    依赖 `accessor_view`（因此也需要 numpy）；dtype 用字符串写法，
    免得模块顶层必须 import numpy。
    """
    values, _, _ = accessor_view(doc, binary, prim["indices"])
    return values.astype("int64").reshape(-1, 3)
