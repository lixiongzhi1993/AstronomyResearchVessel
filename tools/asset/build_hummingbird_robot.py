#!/usr/bin/env python
"""把 robotanimator 的 Robotic Hummingbird V4（机械蜂鸟）加工成项目可用的伴飞资产。

源件 `tools/asset/out/robotic_hummingbird_v4/source/Robotic_Hummingbird_Mars_Pollinator_v3.glb`
是一个**场景**：机械蜂鸟 + 火星花 + 实验室栖木，共 328 906 面 / 50 材质 / 31 贴图 /
80 骨 / 6 段动画（片段名与本项目 `CompanionClip` 逐字一致）。

本脚本按顺序做六件事，每一步都打印可核对的数字：

1. **删道具**：火星花 / 花茎 / 花液舱 / 栖木 / 花芯五个网格节点。它们的父骨骼
   `prop_perch` / `prop_flower` / `flower_core_pulse` **留在 `skin.joints` 里**
   —— 删骨头会打乱 `JOINTS_0` 的下标与 `inverseBindMatrices`。道具本体仍完整保存在
   源件与压缩包里，以后要做栖停 / 采蜜场景再单独拆（见 `--stage props`）。
2. **焊接 + 减面**：先 `weld`（焊掉逐面拆分的顶点）再 `simplify`，目标 ≤ 20 000 面
   （负责人 2026-12-08 批准的「角色例外」上限）。必须关掉 `--lock-border`：
   本件的羽毛 / 翼膜是大片带边界的薄壳，锁定边界会卡在 6 万面降不下来（实测）。
3. **并材质**：所有**常数色**材质并成 1 个 `mech_palette`（底色 / 粗糙度+金属度 /
   自发光各一张 512² 图集，UV 指向自己那一格的格心）；4 个透明材质并成 1 个
   `mech_glass`（RGBA 图集带各自的透明度）；带平铺贴图的 7 个材质保持独立。
4. **并图元**：把 133 个 primitive 按「材质 + morph」合成 8 个（draw call = 材质数），
   并删掉 35 个网格节点里的 34 个 —— 骨骼 / 动画 / 蒙皮不受影响。
5. **贴图重编码**：底色 1024²（只有羽毛），其余 512²，JPEG（法线与 ORM 关 4:2:0）。
6. **归位**：喙朝 **+Z**（与上一件 `hummingbird_aa_v3` 同口径，`CompanionSpec`
   的 180° 偏航补偿不用改）、最长轴缩到 **0.132 m**、包围盒底面落到 `y = 0`。

用法：
    python tools/asset/build_hummingbird_robot.py --report       # 只报告源件结构
    python tools/asset/build_hummingbird_robot.py               # 全流程，写到 assets/
    python tools/asset/build_hummingbird_robot.py --stage strip  # 只跑到「本体 + 剪枝」
    python tools/asset/build_hummingbird_robot.py --stage props  # 只导出栖木 + 火星花备份件
"""

from __future__ import annotations

import argparse
import io
import json
import shutil
import struct
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
SOURCE_GLB = REPO_ROOT / "tools/asset/out/robotic_hummingbird_v4/source/Robotic_Hummingbird_Mars_Pollinator_v3.glb"
OUT_GLB = REPO_ROOT / "app/src/main/assets/companion/hummingbird_robot_v1.glb"
PROPS_GLB = REPO_ROOT / "tools/asset/candidates/robotic_hummingbird_v4/props_perch_flower_v1.glb"
BUILD_DIR = REPO_ROOT / "tools/asset/out/hummingbird_robot_build"

# ── 加工参数（改这里就够） ────────────────────────────────────────────────

#: 要删掉的**挂网格**节点名（道具）。父骨骼不删，见文件头第 1 条。
PROP_MESH_NODE_NAMES = (
    "V3_LabPerch",
    "V3_MarsFlower",
    "V3_FlowerStem",
    "V3_LabPod",
    "V3_FlowerCore",
)

#: 面数上限（负责人 2026-12-08 批准的「角色例外」）。
TARGET_MAX_TRIS = 20_000

#: 减面误差上限（网格半径的比例）。0.05 在 13 cm 的鸟上是 ~1 cm 的几何容差：
#: 再大翼膜边缘会出缺口，再小降不到目标面数（实测 0.01 只到 28 k）。
SIMPLIFY_ERROR = 0.05

#: 调色板图集：8×8 格、每格 64 px ⇒ 512²。格内填纯色，UV 取格心。
PALETTE_GRID = 8
PALETTE_TILE = 64

#: 透明材质图集：2×2 格、每格 32 px ⇒ 64²。RGBA 存各自的底色与 alpha。
GLASS_GRID = 2
GLASS_TILE = 32

#: 贴图目标边长（像素）。只有羽毛底色给 1024（羽枝细节），其余 512。
TEXTURE_WIDTH_FEATHER = 1024
TEXTURE_WIDTH_OTHER = 512

#: 归位：最长轴目标长度（米）。与上一件蜂鸟（0.132 m）同口径。
TARGET_LONGEST_AXIS_M = 0.132

#: 自发光：原件里这些材质的底色就是 LED 颜色，但没有 `emissiveFactor`
#: （在无光源的场景里等于全黑）。给它们补上「底色即自发光」，让机腹的灯真的亮。
GLOW_MATERIAL_PREFIX = "V4_Glow"
GLOW_MATERIAL_EXTRA = ("V4_FluidPulse",)

#: 视觉上不值得保留细节图的材质：只留底色贴图，法线 / ORM 丢掉（在内舱、看不见）。
DROPPED_MAP_MATERIALS = {"V4_PCB": ("normalTexture",)}

GLB_MAGIC = 0x46546C67
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942


# ── GLB 读写 ─────────────────────────────────────────────────────────────


class Glb:
    """把 GLB 拆成「JSON 字典 + 一串 bufferView 载荷」，省掉到处算 byteOffset。"""

    def __init__(self, document: dict, views: list[bytes]) -> None:
        """从已解析的 JSON 与 bufferView 载荷构造。"""
        self.document = document
        self.views = views

    @classmethod
    def load(cls, path: Path) -> "Glb":
        """读入 `.glb`。"""
        data = path.read_bytes()
        magic, version, _total = struct.unpack_from("<III", data, 0)
        if magic != GLB_MAGIC or version != 2:
            raise ValueError(f"{path} 不是 glTF 2.0 二进制文件")
        offset = 12
        document = None
        binary = b""
        while offset < len(data):
            length, kind = struct.unpack_from("<II", data, offset)
            offset += 8
            payload = data[offset : offset + length]
            offset += length
            if kind == CHUNK_JSON:
                document = json.loads(payload.decode("utf-8"))
            elif kind == CHUNK_BIN:
                binary = payload
        if document is None:
            raise ValueError(f"{path} 缺少 JSON 块")
        views = []
        for view in document["bufferViews"]:
            start = view.get("byteOffset", 0)
            views.append(binary[start : start + view["byteLength"]])
        return cls(document, views)

    def append_view(self, payload: bytes) -> int:
        """追加一个 bufferView，返回新下标。"""
        self.views.append(bytes(payload))
        self.document.setdefault("bufferViews", []).append({"buffer": 0, "byteLength": len(payload)})
        return len(self.views) - 1

    def replace_view(self, index: int, payload: bytes) -> None:
        """替换一个 bufferView 的载荷（贴图重编码用）。"""
        self.views[index] = bytes(payload)
        self.document["bufferViews"][index]["byteLength"] = len(payload)

    def save(self, path: Path) -> None:
        """按当前顺序拼接 bin 并写回 `.glb`。"""
        blob = bytearray()
        for index, payload in enumerate(self.views):
            while len(blob) % 4:
                blob.append(0)
            view = self.document["bufferViews"][index]
            view["byteOffset"] = len(blob)
            view["byteLength"] = len(payload)
            blob.extend(payload)
        while len(blob) % 4:
            blob.append(0)
        self.document["buffers"] = [{"byteLength": len(blob)}]
        text = json.dumps(self.document, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
        text += b" " * ((4 - len(text) % 4) % 4)
        total = 12 + 8 + len(text) + (8 + len(blob) if blob else 0)
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("wb") as handle:
            handle.write(struct.pack("<III", GLB_MAGIC, 2, total))
            handle.write(struct.pack("<II", len(text), CHUNK_JSON))
            handle.write(text)
            if blob:
                handle.write(struct.pack("<II", len(blob), CHUNK_BIN))
                handle.write(bytes(blob))


COMPONENT_DTYPE = {5120: np.int8, 5121: np.uint8, 5122: np.int16, 5123: np.uint16, 5125: np.uint32, 5126: np.float32}
TYPE_COMPONENTS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}


def accessor_array(glb: Glb, index: int) -> np.ndarray:
    """把一个 accessor 读成 `[count, 分量]` 的数组（支持交错布局）。"""
    accessor = glb.document["accessors"][index]
    view = glb.document["bufferViews"][accessor["bufferView"]]
    components = TYPE_COMPONENTS[accessor["type"]]
    dtype = COMPONENT_DTYPE[accessor["componentType"]]
    itemsize = np.dtype(dtype).itemsize
    stride = view.get("byteStride") or itemsize * components
    offset = accessor.get("byteOffset", 0)
    payload = glb.views[accessor["bufferView"]]
    available = (len(payload) - offset) // itemsize
    base = np.frombuffer(payload, dtype=dtype, count=available, offset=offset)
    if stride == itemsize * components:
        return base[: accessor["count"] * components].reshape(accessor["count"], components)
    # 交错布局：逐行按 stride 跳，只取本条 accessor 要的分量（尾部不足一整条 stride 也不报错）
    rows = np.lib.stride_tricks.as_strided(
        base, shape=(accessor["count"], components), strides=(stride, itemsize), writeable=False
    )
    return np.array(rows)


def append_accessor(glb: Glb, array: np.ndarray, component_type: int, kind: str, with_bounds: bool = False) -> int:
    """把一个 `[count, 分量]` 数组写成新的 accessor，返回下标。

    @param with_bounds `POSITION` 必须写 `min` / `max`（glTF 规范要求），其余不必。
    """
    array = np.ascontiguousarray(array)
    document = glb.document
    view_index = glb.append_view(array.tobytes())
    accessor = {
        "bufferView": view_index,
        "componentType": component_type,
        "count": int(array.shape[0]),
        "type": kind,
    }
    if with_bounds:
        accessor["min"] = [float(v) for v in array.min(axis=0)]
        accessor["max"] = [float(v) for v in array.max(axis=0)]
    document.setdefault("accessors", []).append(accessor)
    return len(document["accessors"]) - 1


def triangle_count(glb: Glb) -> int:
    """当前文档的三角面总数。"""
    total = 0
    for mesh in glb.document["meshes"]:
        for primitive in mesh["primitives"]:
            total += glb.document["accessors"][primitive["indices"]]["count"] // 3
    return total


def run_gltf_transform(arguments: list[str]) -> None:
    """调 gltf-transform CLI（npx）。失败直接抛，不允许「减不动就继续走」。"""
    npx = shutil.which("npx") or shutil.which("npx.cmd") or "npx.cmd"
    command = [npx, "--yes", "@gltf-transform/cli@4", *arguments]
    print("  $", " ".join(command[-4:]))
    result = subprocess.run(command, cwd=REPO_ROOT, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if result.returncode != 0:
        raise RuntimeError(f"gltf-transform 失败：{result.stderr[-2000:]}")


# ── 第 1 步：删道具 ──────────────────────────────────────────────────────


def strip_props(glb: Glb) -> Glb:
    """删掉道具网格节点（保留它们的父骨骼），并核对骨骼 / 动画没被带走。"""
    document = glb.document
    names = [node.get("name") for node in document["nodes"]]
    doomed = {index for index, name in enumerate(names) if name in PROP_MESH_NODE_NAMES}
    if len(doomed) != len(PROP_MESH_NODE_NAMES):
        missing = set(PROP_MESH_NODE_NAMES) - {names[i] for i in doomed}
        raise ValueError(f"预期删 {len(PROP_MESH_NODE_NAMES)} 个道具节点，缺 {sorted(missing)}")

    doomed_meshes = {document["nodes"][i]["mesh"] for i in doomed}
    skin = document["skins"][0]
    if doomed & set(skin["joints"]):
        raise ValueError("待删节点在 skin.joints 里，删掉会打乱 JOINTS_0 下标")
    for animation in document.get("animations", []):
        for channel in animation["channels"]:
            if channel["target"].get("node") in doomed:
                raise ValueError(f"动画 {animation.get('name')} 引用了道具节点")

    for node in document["nodes"]:
        if "children" in node:
            node["children"] = [c for c in node["children"] if c not in doomed]

    keep_meshes = [i for i in range(len(document["meshes"])) if i not in doomed_meshes]
    mesh_remap = {old: new for new, old in enumerate(keep_meshes)}
    document["meshes"] = [document["meshes"][i] for i in keep_meshes]

    used = {p["material"] for m in document["meshes"] for p in m["primitives"] if "material" in p}
    keep_mats = sorted(used)
    mat_remap = {old: new for new, old in enumerate(keep_mats)}
    document["materials"] = [document["materials"][i] for i in keep_mats]
    for mesh in document["meshes"]:
        for primitive in mesh["primitives"]:
            if "material" in primitive:
                primitive["material"] = mat_remap[primitive["material"]]

    keep_nodes = [i for i in range(len(document["nodes"])) if i not in doomed]
    node_remap = {old: new for new, old in enumerate(keep_nodes)}
    document["nodes"] = [document["nodes"][i] for i in keep_nodes]
    for node in document["nodes"]:
        if "children" in node:
            node["children"] = [node_remap[c] for c in node["children"]]
        if "mesh" in node:
            node["mesh"] = mesh_remap[node["mesh"]]
    for scene in document["scenes"]:
        scene["nodes"] = [node_remap[n] for n in scene["nodes"]]
    for skin in document["skins"]:
        skin["joints"] = [node_remap[j] for j in skin["joints"]]
        if "skeleton" in skin:
            skin["skeleton"] = node_remap[skin["skeleton"]]
    for animation in document.get("animations", []):
        for channel in animation["channels"]:
            channel["target"]["node"] = node_remap[channel["target"]["node"]]
    return glb


# ── 第 2 步：焊接 + 减面 ─────────────────────────────────────────────────


def check_rig_integrity(glb: Glb, stage: str) -> None:
    """每一步之后都核对「换装的全部意义」：骨骼 / 片段 / 蒙皮 / morph 一个都不能少。"""
    document = glb.document
    if len(document.get("skins", [])) != 1:
        raise ValueError(f"{stage}：蒙皮不是 1 个（{len(document.get('skins', []))}）")
    joints = len(document["skins"][0]["joints"])
    if joints != 80:
        raise ValueError(f"{stage}：骨骼数 {joints} ≠ 80")
    expected = [
        "01_Hover_Idle_Loop",
        "02_Forward_Flight_Loop",
        "03_Perched_Idle_Loop",
        "04_Takeoff",
        "05_Landing",
        "06_Flower_Feeding",
    ]
    actual = [a.get("name") for a in document.get("animations", [])]
    if actual != expected:
        raise ValueError(f"{stage}：片段名变了 → {actual}")
    morph_primitives = [
        primitive for mesh in document["meshes"] for primitive in mesh["primitives"] if "targets" in primitive
    ]
    if len(morph_primitives) != 1 or len(morph_primitives[0]["targets"]) != 4:
        raise ValueError(f"{stage}：morph target 丢了（剩 {len(morph_primitives)} 个图元）")


def optimize_geometry(source: Path, target: Path, max_tris: int) -> None:
    """焊接 + 减面到面数上限，并核对骨骼 / 动画 / morph 没丢。"""
    welded = BUILD_DIR / "step2a_welded.glb"
    run_gltf_transform(["weld", str(source), str(welded)])
    current = triangle_count(Glb.load(welded))
    ratio = min(1.0, max_tris / current)
    # 比例是「保留顶点比例」，与面数比例不完全等价；误差上限也可能先卡住。
    # 所以先按比例跑一遍，没进预算就收紧比例重跑（最多三次）。
    for attempt, factor in enumerate((1.0, 0.85, 0.70), start=1):
        attempt_ratio = max(0.01, ratio * factor)
        run_gltf_transform(
            [
                "simplify",
                str(welded),
                str(target),
                "--ratio",
                f"{attempt_ratio:.4f}",
                "--error",
                f"{SIMPLIFY_ERROR}",
                "--lock-border",
                "false",
            ]
        )
        after = Glb.load(target)
        tris = triangle_count(after)
        print(f"  第 {attempt} 次减面：{current} → {tris}（比例 {attempt_ratio:.4f}，误差 {SIMPLIFY_ERROR}）")
        if tris <= max_tris:
            break
    check_rig_integrity(after, "减面后")
    empty = [m.get("name") for m in after.document["meshes"] if not m["primitives"]]
    if empty:
        raise ValueError(f"减面后有空网格：{empty}")


# ── 第 3、4 步：并材质 + 并图元 ──────────────────────────────────────────


def srgb_encode(value: float) -> float:
    """线性 → sRGB 编码（glTF 的 baseColor / emissive 贴图是 sRGB）。"""
    value = max(0.0, min(1.0, value))
    return 12.92 * value if value <= 0.0031308 else 1.055 * value ** (1 / 2.4) - 0.055


def is_constant_material(material: dict) -> bool:
    """能否并进不透明调色板。

    判据：不透明 + 没有自发光贴图；底色要么是常数，要么**只有**一张底色贴图
    （这种把贴图均值当常数 —— 例如尾舱的热晕渐变，13 cm 上看不出平铺细节）。
    """
    pbr = material.get("pbrMetallicRoughness", {})
    if material.get("alphaMode", "OPAQUE") != "OPAQUE":
        return False
    if "emissiveTexture" in material:
        return False
    if "baseColorTexture" in pbr:
        return (
            "metallicRoughnessTexture" not in pbr
            and "normalTexture" not in material
            and "occlusionTexture" not in material
        )
    return True


def is_glass_material(material: dict) -> bool:
    """能否并进透明图集：混合模式且没有贴图（4 个玻璃 / 镜片）。"""
    if material.get("alphaMode", "OPAQUE") != "BLEND":
        return False
    pbr = material.get("pbrMetallicRoughness", {})
    return "baseColorTexture" not in pbr and "emissiveTexture" not in material


def texture_of(material: dict, slot: str) -> int | None:
    """取某个纹理槽的 texture 下标（没有就 None）。"""
    if slot == "baseColorTexture":
        return material.get("pbrMetallicRoughness", {}).get("baseColorTexture", {}).get("index")
    if slot == "metallicRoughnessTexture":
        return material.get("pbrMetallicRoughness", {}).get("metallicRoughnessTexture", {}).get("index")
    return material.get(slot, {}).get("index")


def make_solid_atlas(slots: list[tuple[list[float], float, float, list[float]]], grid: int, tile: int, with_alpha: bool):
    """把若干「颜色 + 粗糙度 + 金属度」写进一张图集，返回 (albedo, mr, 每格中心 UV)。"""
    size = grid * tile
    channels = 4 if with_alpha else 3
    albedo = np.zeros((size, size, channels), dtype=np.uint8)
    mr = np.zeros((size, size, 3), dtype=np.uint8)
    centers: dict[int, tuple[float, float]] = {}
    for slot, (color, metallic, roughness, emissive) in enumerate(slots):
        column, row = slot % grid, slot // grid
        top, left = row * tile, column * tile
        rgb = [round(srgb_encode(color[channel]) * 255) for channel in range(3)]
        albedo[top : top + tile, left : left + tile, :3] = rgb
        if with_alpha:
            albedo[top : top + tile, left : left + tile, 3] = round(max(0.0, min(1.0, color[3])) * 255)
        mr[top : top + tile, left : left + tile] = [
            255,
            round(max(0.0, min(1.0, roughness)) * 255),
            round(max(0.0, min(1.0, metallic)) * 255),
        ]
        centers[slot] = ((left + tile / 2) / size, (top + tile / 2) / size)
    return albedo, mr, centers, (size, size)


def encode_image(array: np.ndarray, quality: int = 95) -> tuple[bytes, str]:
    """numpy 图 → (字节, mimeType)。带 alpha 的走 PNG，其余 JPEG。"""
    buffer = io.BytesIO()
    if array.shape[2] == 4:
        Image.fromarray(array, mode="RGBA").save(buffer, format="PNG", optimize=True)
        return buffer.getvalue(), "image/png"
    Image.fromarray(array, mode="RGB").save(buffer, format="JPEG", quality=quality, subsampling=0)
    return buffer.getvalue(), "image/jpeg"


def constant_color_of(glb: Glb, material: dict) -> list[float]:
    """常数材质的底色；只带底色贴图的材质取贴图均值（丢掉贴图但保住色调）。"""
    pbr = material.get("pbrMetallicRoughness", {})
    color = list(pbr.get("baseColorFactor", [1.0, 1.0, 1.0, 1.0]))
    texture_index = texture_of(material, "baseColorTexture")
    if texture_index is None:
        return color
    image_index = glb.document["textures"][texture_index]["source"]
    view_index = glb.document["images"][image_index]["bufferView"]
    picture = Image.open(io.BytesIO(glb.views[view_index])).convert("RGB")
    mean = np.asarray(picture, dtype=np.float64).reshape(-1, 3).mean(axis=0) / 255.0
    # 贴图是 sRGB 编码的，回到线性再交给 srgb_encode 才会还原同一个像素值
    linear = np.where(mean <= 0.04045, mean / 12.92, ((mean + 0.055) / 1.055) ** 2.4)
    return [float(linear[0]), float(linear[1]), float(linear[2]), color[3] if len(color) > 3 else 1.0]


def consolidate_materials(glb: Glb) -> dict:
    """常数色 → `mech_palette`，透明 → `mech_glass`；带平铺贴图的保持独立。"""
    document = glb.document
    materials = document["materials"]
    palette_slots = [i for i, material in enumerate(materials) if is_constant_material(material)]
    glass_slots = [i for i, material in enumerate(materials) if is_glass_material(material)]
    if not palette_slots:
        raise ValueError("没有可并的常数色材质，脚本假设不成立")
    if len(palette_slots) > PALETTE_GRID * PALETTE_GRID:
        raise ValueError("常数色材质超过调色板格数，调大 PALETTE_GRID")
    if len(glass_slots) > GLASS_GRID * GLASS_GRID:
        raise ValueError("透明材质超过图集格数，调大 GLASS_GRID")

    # ① 不透明调色板 -------------------------------------------------------
    rows = []
    uv_of: dict[int, tuple[float, float]] = {}
    for material_index in palette_slots:
        material = materials[material_index]
        pbr = material.get("pbrMetallicRoughness", {})
        color = constant_color_of(glb, material)
        name = material.get("name", "")
        glow = name.startswith(GLOW_MATERIAL_PREFIX) or name in GLOW_MATERIAL_EXTRA
        emissive = color[:3] if glow else [0.0, 0.0, 0.0]
        rows.append((color, float(pbr.get("metallicFactor", 1.0)), float(pbr.get("roughnessFactor", 1.0)), emissive))
    albedo, mr, centers, (size, _) = make_solid_atlas(rows, PALETTE_GRID, PALETTE_TILE, with_alpha=False)
    emissive_atlas = np.zeros((size, size, 3), dtype=np.uint8)
    for slot, (_, _, _, emissive) in enumerate(rows):
        column, row = slot % PALETTE_GRID, slot // PALETTE_GRID
        top, left = row * PALETTE_TILE, column * PALETTE_TILE
        emissive_atlas[top : top + PALETTE_TILE, left : left + PALETTE_TILE] = [
            round(srgb_encode(emissive[channel]) * 255) for channel in range(3)
        ]
    for slot, material_index in enumerate(palette_slots):
        uv_of[material_index] = centers[slot]

    images = document.setdefault("images", [])
    textures = document.setdefault("textures", [])
    document.setdefault("samplers", [{"magFilter": 9729, "minFilter": 9987, "wrapS": 33071, "wrapT": 33071}])
    palette_textures = []
    for array, name in ((albedo, "mech_palette_albedo"), (mr, "mech_palette_mr"), (emissive_atlas, "mech_palette_emissive")):
        payload, mime = encode_image(array)
        images.append({"bufferView": glb.append_view(payload), "mimeType": mime, "name": name})
        textures.append({"source": len(images) - 1, "sampler": 0})
        palette_textures.append(len(textures) - 1)
    materials.append(
        {
            "name": "mech_palette",
            "pbrMetallicRoughness": {
                "baseColorTexture": {"index": palette_textures[0]},
                "metallicRoughnessTexture": {"index": palette_textures[1]},
                "metallicFactor": 1.0,
                "roughnessFactor": 1.0,
            },
            "emissiveTexture": {"index": palette_textures[2]},
            "emissiveFactor": [1.0, 1.0, 1.0],
        }
    )
    palette_index = len(materials) - 1

    # ② 透明图集 -----------------------------------------------------------
    glass_index = None
    if glass_slots:
        glass_rows = []
        for material_index in glass_slots:
            material = materials[material_index]
            pbr = material.get("pbrMetallicRoughness", {})
            color = list(pbr.get("baseColorFactor", [1.0, 1.0, 1.0, 1.0]))
            glass_rows.append((color, float(pbr.get("metallicFactor", 0.0)), float(pbr.get("roughnessFactor", 0.1)), [0.0, 0.0, 0.0]))
        glass_albedo, glass_mr, glass_centers, _ = make_solid_atlas(glass_rows, GLASS_GRID, GLASS_TILE, with_alpha=True)
        glass_textures = []
        for array, name in ((glass_albedo, "mech_glass_albedo"), (glass_mr, "mech_glass_mr")):
            payload, mime = encode_image(array)
            images.append({"bufferView": glb.append_view(payload), "mimeType": mime, "name": name})
            textures.append({"source": len(images) - 1, "sampler": 0})
            glass_textures.append(len(textures) - 1)
        materials.append(
            {
                "name": "mech_glass",
                "pbrMetallicRoughness": {
                    "baseColorTexture": {"index": glass_textures[0]},
                    "metallicRoughnessTexture": {"index": glass_textures[1]},
                    "metallicFactor": 1.0,
                    "roughnessFactor": 1.0,
                },
                "alphaMode": "BLEND",
                "doubleSided": True,
            }
        )
        glass_index = len(materials) - 1
        for slot, material_index in enumerate(glass_slots):
            uv_of[material_index] = glass_centers[slot]

    # ③ 改写图元：换材质 + 把 UV 钉在自己那一格的格心 -----------------------
    for mesh in document["meshes"]:
        for primitive in mesh["primitives"]:
            material_index = primitive.get("material")
            if material_index not in uv_of:
                before = materials[material_index].get("name", "")
                drop = DROPPED_MAP_MATERIALS.get(before)
                if drop:
                    for slot in drop:
                        materials[material_index].pop(slot, None)
                    print(f"  丢细节图：{before} ← {', '.join(drop)}")
                continue
            count = document["accessors"][primitive["attributes"]["POSITION"]]["count"]
            center = uv_of[material_index]
            uv = np.tile(np.array([center], dtype=np.float32), (count, 1))
            primitive["attributes"]["TEXCOORD_0"] = append_accessor(glb, uv, 5126, "VEC2")
            primitive["material"] = palette_index if material_index in palette_slots else glass_index

    # ④ 只保留仍被引用的材质 -----------------------------------------------
    used = {p["material"] for m in document["meshes"] for p in m["primitives"] if "material" in p}
    keep = sorted(used)
    remap = {old: new for new, old in enumerate(keep)}
    document["materials"] = [materials[i] for i in keep]
    for mesh in document["meshes"]:
        for primitive in mesh["primitives"]:
            if "material" in primitive:
                primitive["material"] = remap[primitive["material"]]
    report = {
        "palette_materials": len(palette_slots),
        "glass_materials": len(glass_slots),
        "materials_after": len(document["materials"]),
    }
    print(
        f"  并材质：{len(materials)} → {len(document['materials'])}"
        f"（调色板并入 {len(palette_slots)} 个 / 透明并入 {len(glass_slots)} 个）"
    )
    return report


def morph_signature(primitive: dict) -> tuple:
    """morph 目标的签名：同名同序才能并进同一个图元。"""
    targets = primitive.get("targets")
    if not targets:
        return ()
    return tuple(tuple(sorted(target)) for target in targets)


def merge_primitives(glb: Glb) -> dict:
    """把 primitive 按「材质 + morph」合成一个，网格节点随之从 35 个降到「材质数」。"""
    document = glb.document
    groups: dict[tuple, list[tuple[int, int, dict]]] = {}
    for node_index, node in enumerate(document["nodes"]):
        if "mesh" not in node:
            continue
        mesh = document["meshes"][node["mesh"]]
        for primitive in mesh["primitives"]:
            key = (primitive.get("material"), morph_signature(primitive))
            groups.setdefault(key, []).append((node_index, node["mesh"], primitive))

    attribute_names = set()
    for entries in groups.values():
        for _, _, primitive in entries:
            attribute_names |= set(primitive["attributes"])
    attribute_names = sorted(attribute_names)

    new_meshes = []
    node_mesh_assign: dict[int, int] = {}
    node_survivor: dict[int, int] = {}
    for (material_index, signature), entries in groups.items():
        buckets: dict[str, list[np.ndarray]] = {name: [] for name in attribute_names}
        morph_buckets: list[dict[str, list[np.ndarray]]] = [dict() for _ in signature]
        offsets = []
        total = 0
        indices_parts = []
        for _, _, primitive in entries:
            count = document["accessors"][primitive["attributes"]["POSITION"]]["count"]
            offsets.append(total)
            total += count
            for name in attribute_names:
                if name in primitive["attributes"]:
                    buckets[name].append(accessor_array(glb, primitive["attributes"][name]))
                elif name == "TEXCOORD_0":
                    buckets[name].append(np.zeros((count, 2), dtype=np.float32))
                else:
                    raise ValueError(f"并图元时缺少属性 {name}（材质 {material_index}）")
            for target_index, target in enumerate(primitive.get("targets", [])):
                for name, accessor_index in target.items():
                    morph_buckets[target_index].setdefault(name, []).append(accessor_array(glb, accessor_index))
            index_array = accessor_array(glb, primitive["indices"]).reshape(-1).astype(np.int64)
            indices_parts.append(index_array + offsets[-1])

        merged = {"attributes": {}, "material": material_index, "mode": 4}
        for name, parts in buckets.items():
            array = np.concatenate(parts, axis=0)
            component_type = 5123 if name.startswith("JOINTS_") else 5126
            if component_type == 5123:
                array = array.astype(np.uint16)
            kind = (
                "VEC2"
                if array.shape[1] == 2
                else "VEC3"
                if array.shape[1] == 3
                else "VEC4"
                if array.shape[1] == 4
                else "SCALAR"
            )
            merged["attributes"][name] = append_accessor(
                glb, array, component_type, kind, with_bounds=name == "POSITION"
            )
        if total > 65535:
            index_component = 5125
        else:
            index_component = 5123
        merged["indices"] = append_accessor(glb, np.concatenate(indices_parts).astype(np.uint32 if index_component == 5125 else np.uint16).reshape(-1, 1), index_component, "SCALAR")
        if signature:
            merged["targets"] = []
            for target_buckets in morph_buckets:
                target = {}
                for name in attribute_names:
                    parts = target_buckets.get(name)
                    if parts is None:
                        parts = [np.zeros_like(buckets[name][0])]
                    array = np.concatenate(parts, axis=0)
                    target[name] = append_accessor(glb, array, 5126, "VEC3")
                merged["targets"].append(target)
        new_meshes.append(
            {
                "name": f"mech_{material_index}_{len(new_meshes)}",
                "primitives": [merged],
                "extras": {"targetNames": [f"Pulse_{i}" for i in range(len(signature))]} if signature else {},
            }
        )

    # 每个分组**新建**一个网格节点挂在骨架根下：原网格节点里，一个节点常常贡献多个
    # primitive（例如 V4_CameraBody 有 15 个），复用幸存节点会让别的分组没有节点可挂。
    root_index = document["scenes"][document.get("scene", 0)]["nodes"][0]
    mesh_nodes = {index for index, node in enumerate(document["nodes"]) if "mesh" in node}
    # 原件的 244 条通道里只有 `V4_FluidPulse` 的 6 条 `weights` 打到了网格节点上
    # （morph 权重必须挂在「带 targets 的那个节点」）；位移 / 旋转 / 缩放一律没有，
    # 所以并网格不会丢动作。真出现变换通道就直接失败，让人回来看。
    weights_channels = []
    for animation in document.get("animations", []):
        for channel in animation["channels"]:
            if channel["target"]["node"] not in mesh_nodes:
                continue
            if channel["target"]["path"] not in ("weights",):
                raise ValueError(
                    f"网格节点 {channel['target']['node']} 有 {channel['target']['path']} 动画通道，不能并网格"
                )
            weights_channels.append((animation, channel))
    materials = document["materials"]
    new_nodes = []
    weights_retarget: dict[int, int] = {}
    for group_index, ((material_index, signature), entries) in enumerate(groups.items()):
        label = materials[material_index].get("name", f"group{group_index}")
        new_nodes.append(
            {
                "name": f"{label}{'_morph' if signature else ''}",
                "mesh": group_index,
                "skin": 0,
            }
        )
        if signature:
            weights_retarget[entries[0][0]] = group_index

    keep_nodes = [i for i in range(len(document["nodes"])) if i not in mesh_nodes]
    node_remap = {old: new for new, old in enumerate(keep_nodes)}
    document["nodes"] = [document["nodes"][i] for i in keep_nodes]
    for node in document["nodes"]:
        if "children" in node:
            node["children"] = [node_remap[c] for c in node["children"] if c in node_remap]
    for scene in document["scenes"]:
        scene["nodes"] = [node_remap[n] for n in scene["nodes"]]
    for skin in document["skins"]:
        skin["joints"] = [node_remap[j] for j in skin["joints"]]
        if "skeleton" in skin:
            skin["skeleton"] = node_remap[skin["skeleton"]]
    for animation in document.get("animations", []):
        for channel in animation["channels"]:
            target_node = channel["target"]["node"]
            if target_node in node_remap:
                channel["target"]["node"] = node_remap[target_node]

    document["meshes"] = new_meshes
    new_root_index = node_remap.get(root_index, root_index)
    root = document["nodes"][new_root_index]
    root.setdefault("children", [])
    for group_index, node in enumerate(new_nodes):
        root["children"].append(len(document["nodes"]))
        document["nodes"].append(node)
    # morph 权重通道改挂到承载它的新节点上（同一个节点里的其它 primitive 不会被权重影响）
    for animation, channel in weights_channels:
        source = channel["target"]["node"]
        channel["target"]["node"] = len(document["nodes"]) - len(new_nodes) + weights_retarget[source]
    report = {"primitives_after": len(new_meshes), "nodes_removed": len(mesh_nodes)}
    print(f"  并图元：网格 → {len(new_meshes)} 个 / primitive → {len(new_meshes)} 个（删节点 {len(mesh_nodes)} 个）")
    return report


# ── 第 5 步：贴图重编码 ──────────────────────────────────────────────────


def reencode_textures(glb: Glb) -> None:
    """羽毛底色 1024²、其余 512²；法线 / ORM 用 4:4:4 JPEG 防块状色带。"""
    document = glb.document
    total = 0
    for image in document.get("images", []):
        view_index = image["bufferView"]
        picture = Image.open(io.BytesIO(glb.views[view_index]))
        name = image.get("name", "")
        target = TEXTURE_WIDTH_FEATHER if name.startswith("V4_Feather_BaseColor") else TEXTURE_WIDTH_OTHER
        if picture.width > target:
            picture = picture.resize((target, max(1, round(picture.height * target / picture.width))), Image.LANCZOS)
        buffer = io.BytesIO()
        if picture.mode in ("RGBA", "LA", "P") or "Alpha" in name:
            picture.convert("RGBA").save(buffer, format="PNG", optimize=True)
            image["mimeType"] = "image/png"
        else:
            picture.convert("RGB").save(buffer, format="JPEG", quality=92, optimize=True, subsampling=0)
            image["mimeType"] = "image/jpeg"
        glb.replace_view(view_index, buffer.getvalue())
        total += len(buffer.getvalue())
        print(f"  贴图 {name or view_index}：{picture.width}×{picture.height} {len(buffer.getvalue()) // 1024} KB")
    print(f"  贴图合计 {total / 1048576:.2f} MB")


# ── 第 6 步：归位 ────────────────────────────────────────────────────────


def normalize_placement(glb: Glb) -> dict:
    """喙朝 +Z（与上一件同口径）+ 最长轴 0.132 m + 底面 y = 0 + 水平居中。

    bind pose 里喙朝 **+X**、双翼展开在 ±Z、Y 向上。绕 +Y 转 **−90°** 后
    +X → +Z（喙朝正后方的 −Z 差 180°，由 `CompanionSpec.MODEL_YAW_OFFSET_RADIANS` 补）。

    **必须套一层不被动画驱动的包裹节点 `CompanionRoot`**，不能把 TRS 写在原根节点
    `HummingbirdRig` 上：V4 的 6 段片段全都带 `HummingbirdRig` 的 translation /
    rotation / scale 通道（每段 3 条 × 6 段 = 18 条），播放第一帧就把写在它身上的
    归位 TRS 覆盖成源件值 —— 表现是「查看器统计写着 13.2 cm，实际画面 2 m」。
    上一件 `hummingbird_aa_v3` 没踩到这个坑，只因为它的片段不点根节点。
    包裹节点不在任何 animation.channel.target 里，所以 TRS 不会被覆写；
    骨骼与世界变换沿父链继承，蒙皮结果仍然正确缩放。
    """
    document = glb.document
    mins = np.full(3, np.inf)
    maxs = np.full(3, -np.inf)
    for mesh in document["meshes"]:
        for primitive in mesh["primitives"]:
            accessor = document["accessors"][primitive["attributes"]["POSITION"]]
            mins = np.minimum(mins, np.array(accessor["min"], dtype=np.float64))
            maxs = np.maximum(maxs, np.array(accessor["max"], dtype=np.float64))
    size = maxs - mins
    scale = TARGET_LONGEST_AXIS_M / float(size.max())

    yaw = 0.7071067811865476
    root_index = document["scenes"][document.get("scene", 0)]["nodes"][0]
    # R_y(−90°)：(x, y, z) → (−z, y, x)。所以世界 x 由 z 决定、世界 z 由 x 决定。
    center_x = (mins[2] + maxs[2]) / 2.0
    center_z = (mins[0] + maxs[0]) / 2.0
    wrapper_index = len(document["nodes"])
    document["nodes"].append(
        {
            "name": "CompanionRoot",
            "translation": [
                round(-center_x * scale, 8),
                round(-mins[1] * scale, 8),
                round(-center_z * scale, 8),
            ],
            "rotation": [0.0, -yaw, 0.0, yaw],
            "scale": [round(scale, 8)] * 3,
            "children": [root_index],
        }
    )
    document["scenes"][document.get("scene", 0)]["nodes"] = [wrapper_index]
    root = document["nodes"][wrapper_index]
    report = {
        "bind_pose_size": [round(float(v), 4) for v in size],
        "scale": round(scale, 8),
        "final_size_m": [
            round(float(size[2]) * scale, 4),
            round(float(size[1]) * scale, 4),
            round(float(size[0]) * scale, 4),
        ],
        "root_name": root.get("name"),
    }
    print(f"  归位：源尺寸 {np.round(size, 3)} → 缩放 {scale:.5f} → 最长轴 {TARGET_LONGEST_AXIS_M} m")
    return report


# ── 道具备份件（栖木 + 火星花） ──────────────────────────────────────────


def export_props() -> None:
    """把栖木 / 火星花 / 花芯五个网格单独导出成一个静态 GLB，留作栖停与采蜜场景用。

    做法：只删「鸟的网格节点」，保留道具网格；骨骼与动画整段丢掉（道具是静物），
    蒙皮烘成静态姿态 —— `flower_core_pulse` 骨在 bind pose 下就是原位。
    """
    glb = Glb.load(SOURCE_GLB)
    document = glb.document
    keep = set(PROP_MESH_NODE_NAMES)
    names = [node.get("name") for node in document["nodes"]]
    doomed = [i for i, name in enumerate(names) if "mesh" in document["nodes"][i] and name not in keep]
    doomed_set = set(doomed)
    if len([n for n in names if n in keep]) != len(PROP_MESH_NODE_NAMES):
        raise ValueError("源件里缺道具网格，先核对 node 名")
    for node in document["nodes"]:
        if "children" in node:
            node["children"] = [c for c in node["children"] if c not in doomed_set]
    keep_nodes = [i for i in range(len(document["nodes"])) if i not in doomed_set]
    node_remap = {old: new for new, old in enumerate(keep_nodes)}
    document["nodes"] = [document["nodes"][i] for i in keep_nodes]
    for node in document["nodes"]:
        if "children" in node:
            node["children"] = [node_remap[c] for c in node["children"]]
    for scene in document["scenes"]:
        scene["nodes"] = [node_remap.get(n, n) for n in scene["nodes"] if n in node_remap]
    # 道具网格是蒙皮的：去掉 skin 引用并保留 POSITION 原样 —— 平台按 bind pose 渲染。
    for node in document["nodes"]:
        node.pop("skin", None)
    document.pop("skins", None)
    document.pop("animations", None)
    # 场景里只剩骨骼树，把道具节点挂到场景根上
    prop_nodes = [i for i, node in enumerate(document["nodes"]) if node.get("name") in keep]
    document["scenes"] = [{"name": "props", "nodes": prop_nodes}]
    staging = BUILD_DIR / "props_staging.glb"
    glb.save(staging)
    # prune 清掉鸟的 34 组材质贴图：不清会白带 ~25 MB
    PROPS_GLB.parent.mkdir(parents=True, exist_ok=True)
    run_gltf_transform(["prune", str(staging), str(PROPS_GLB)])
    props = Glb.load(PROPS_GLB)
    print(
        f"  道具备份件 {PROPS_GLB.relative_to(REPO_ROOT)}（{PROPS_GLB.stat().st_size / 1048576:.2f} MB，"
        f"{triangle_count(props)} 面 / {len(props.document['materials'])} 材质 / "
        f"{len(props.document.get('images', []))} 贴图）"
    )


# ── 主流程 ───────────────────────────────────────────────────────────────


def report_source() -> None:
    """打印源件结构与每个网格的面数（不改任何东西）。"""
    glb = Glb.load(SOURCE_GLB)
    document = glb.document
    print(f"源件 {SOURCE_GLB.name}：{SOURCE_GLB.stat().st_size / 1048576:.1f} MB")
    print(
        f"  网格 {len(document['meshes'])} / 三角面 {triangle_count(glb)} / 材质 {len(document['materials'])}"
        f" / 贴图 {len(document.get('images', []))} / 骨骼 {len(document['skins'][0]['joints'])}"
    )
    print(f"  动画 {[a.get('name') for a in document.get('animations', [])]}")
    prop = sum(
        document["accessors"][p["indices"]]["count"] // 3
        for m in document["meshes"]
        if m.get("name") in PROP_MESH_NODE_NAMES
        for p in m["primitives"]
    )
    print(f"  道具面数 {prop} / 本体面数 {triangle_count(glb) - prop}")


def verify_final(path: Path) -> dict:
    """交付前自检：面数 / 材质 / 骨骼 / 片段 / morph / 贴图 / 包围盒。"""
    glb = Glb.load(path)
    document = glb.document
    check_rig_integrity(glb, "交付件")
    tris = triangle_count(glb)
    if tris > TARGET_MAX_TRIS:
        raise ValueError(f"交付件 {tris} 面超过上限 {TARGET_MAX_TRIS}")
    root_index = document["scenes"][document.get("scene", 0)]["nodes"][0]
    animated_nodes = {
        channel["target"]["node"]
        for animation in document.get("animations", [])
        for channel in animation["channels"]
    }
    if root_index in animated_nodes:
        # 归位 TRS 写在被动画驱动的节点上会被第一帧覆盖（V4 的根节点有 18 条 TRS 通道）
        raise ValueError("场景根节点被动画驱动，归位 TRS 会被覆盖")
    root = document["nodes"][root_index]
    scale = root["scale"][0]
    mins = np.full(3, np.inf)
    maxs = np.full(3, -np.inf)
    for mesh in document["meshes"]:
        for primitive in mesh["primitives"]:
            accessor = document["accessors"][primitive["attributes"]["POSITION"]]
            mins = np.minimum(mins, np.array(accessor["min"], dtype=np.float64))
            maxs = np.maximum(maxs, np.array(accessor["max"], dtype=np.float64))
    size = (maxs - mins) * scale
    translation = root["translation"]
    world_size = [float(size[2]), float(size[1]), float(size[0])]
    world_min_y = float(mins[1]) * scale + translation[1]
    image_bytes = sum(len(glb.views[image["bufferView"]]) for image in document.get("images", []))
    report = {
        "file_bytes": path.stat().st_size,
        "triangles": tris,
        "materials": len(document["materials"]),
        "material_names": [m.get("name") for m in document["materials"]],
        "primitives": sum(len(m["primitives"]) for m in document["meshes"]),
        "meshes": len(document["meshes"]),
        "joints": len(document["skins"][0]["joints"]),
        "clips": [a.get("name") for a in document["animations"]],
        "textures": len(document.get("images", [])),
        "texture_bytes": image_bytes,
        "size_m": [round(v, 4) for v in world_size],
        "min_y_m": round(world_min_y, 5),
    }
    print(
        f"  交付件：{tris} 面 / {report['meshes']} 网格 / {report['primitives']} 图元"
        f" / {report['materials']} 材质 / {report['textures']} 贴图（{image_bytes / 1048576:.2f} MB）"
        f" / {report['joints']} 骨 / {len(report['clips'])} 段"
    )
    print(f"  尺寸 {report['size_m']} m（X 翼展 / Y 高 / Z 长），底面 y={report['min_y_m']} m")
    if abs(world_min_y) > 1e-4:
        raise ValueError(f"底面没落在 y=0（{world_min_y}）")
    if report["materials"] != 9:
        raise ValueError(f"材质数 {report['materials']} ≠ 9，先核对并材质")
    return report


def main() -> int:
    """跑完整流水线。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--report", action="store_true", help="只打印源件结构")
    parser.add_argument("--stage", default="all", choices=["all", "strip", "props"], help="只跑某一步（调试用）")
    args = parser.parse_args()

    if args.report:
        report_source()
        return 0

    BUILD_DIR.mkdir(parents=True, exist_ok=True)
    step1 = BUILD_DIR / "step1_bird_only.glb"

    print("[1/6] 删道具")
    glb = strip_props(Glb.load(SOURCE_GLB))
    glb.save(BUILD_DIR / "step1a_nodes_removed.glb")
    # prune 把没人引用的贴图 / accessor 一起清掉：道具的 3 组材质贴图（玻璃花瓣等）
    # 在删掉道具网格之后就没人引用了，不清掉会白带 ~13 MB。
    run_gltf_transform(["prune", str(BUILD_DIR / "step1a_nodes_removed.glb"), str(step1)])
    glb = Glb.load(step1)
    print(
        f"  本体 {triangle_count(glb)} 面 / 材质 {len(glb.document['materials'])}"
        f" / 贴图 {len(glb.document.get('images', []))} / 网格 {len(glb.document['meshes'])}"
        f" / {step1.stat().st_size / 1048576:.1f} MB"
    )
    if args.stage == "strip":
        return 0
    if args.stage == "props":
        print("[props] 导出栖木 + 火星花备份件")
        export_props()
        return 0

    print("[2/6] 焊接 + 减面")
    step2 = BUILD_DIR / "step2_simplified.glb"
    optimize_geometry(step1, step2, TARGET_MAX_TRIS)

    print("[3/6] 并材质")
    glb = Glb.load(step2)
    consolidate_materials(glb)

    print("[4/6] 并图元")
    merge_primitives(glb)
    check_rig_integrity(glb, "并图元后")

    print("[5/6] 贴图重编码")
    reencode_textures(glb)

    print("[6/6] 归位")
    normalize_placement(glb)
    staged = BUILD_DIR / "step6_staged.glb"
    glb.save(staged)

    # 收尾用 prune 把未引用的 accessor / image 一起清掉（并图元会留下大量孤立 accessor）
    run_gltf_transform(["prune", str(staged), str(OUT_GLB)])
    print(f"[自检] {OUT_GLB.relative_to(REPO_ROOT)}")
    verify_final(OUT_GLB)
    print(f"产物 {OUT_GLB.relative_to(REPO_ROOT)}（{OUT_GLB.stat().st_size / 1048576:.2f} MB）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
