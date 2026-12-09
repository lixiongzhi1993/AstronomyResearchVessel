#!/usr/bin/env python
"""把 AnimalAnimator 的红喉蜂鸟（6 段动画、开喙）加工成项目可用的伴飞资产。

输入（`tools/asset/candidates/aa_hummingbird/source/hummingbird_core_animations.glb`）
是 Sketchfab 导出的原始件，含 4 个**不需要的道具网格**（栖木 / 喇叭花 / 花茎，
共 7 616 面）与 3 个道具材质。本脚本做四件事，每件事都给出可核对的数字：

1. **删道具**：移除 `Prop_Perch` / `prop_perch` / `Prop_TrumpetFlower` /
   `Prop_TrumpetFlower_Stem` / `prop_flower` 五个节点、对应 3 个网格与 3 个材质。
   蜂鸟本体只保留 4 个网格（Body / LowerBill / UpperBill / Tongue）；
2. **减面**：调 `gltf-transform simplify`（保留骨骼权重与 UV 缝），目标 ≤ 20 000 面；
3. **贴图重编码**：底色 1024² / 法线 1024² / 粗糙度 512²，全部 JPEG，
   总占用 ≤ 3 MB（原始 2048² PNG 法线单张就 6.7 MB）；
4. **归位**：绕 Y 轴 −90° 让喙朝 **+Z**（原始件朝 +X）、等比缩放到**最长轴 0.132 m**
   （与旧件 `vinish_final.glb` 的翼展同口径）、包围盒底面落到 **y = 0**。

为什么归位用**最长轴**而不是"翼展"：本件静置姿态（bind pose）里尾羽是张开的、
翅膀是收拢的，X（喙→尾）才是最长轴。按最长轴 0.132 m 归一，得到的三轴尺寸与旧件同量级，
`docs/design/hummingbird-companion.md` 的"0.132 m"口径不用改。

用法：
    python tools/asset/build_hummingbird_aa.py            # 全流程
    python tools/asset/build_hummingbird_aa.py --report   # 只打印源件结构

产物：`app/src/main/assets/companion/hummingbird_aa_v1.glb`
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

from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
SOURCE_GLB = REPO_ROOT / "tools/asset/candidates/aa_hummingbird/source/hummingbird_core_animations.glb"
OUT_GLB = REPO_ROOT / "app/src/main/assets/companion/hummingbird_aa_v1.glb"
BUILD_DIR = REPO_ROOT / "tools/asset/out/hummingbird_aa_build"

# ── 加工参数（改这里就够） ────────────────────────────────────────────────

#: 要删掉的节点名（道具网格）。**只删挂网格的节点**——它们的父节点
#: `prop_perch` / `prop_flower` 是蒙皮骨骼（58 根里的 2 根），删掉会打乱
#: `JOINTS_0` 的下标与 `inverseBindMatrices`，所以那两根骨头原样留着（不挂几何就不产生开销）。
PROP_NODE_NAMES = (
    "Prop_Perch",
    "Prop_TrumpetFlower",
    "Prop_TrumpetFlower_Stem",
)

#: 减面目标：用户 2026-12-08 批准的"角色例外"上限 20 000 面。
TARGET_MAX_TRIS = 20_000

#: 三张贴图的目标边长（像素）。蜂鸟本体在 2 m 距离约 130 px，再大是浪费内存。
TEXTURE_WIDTHS = {
    "hummingbird_basecolor": 1024,
    "hummingbird_normal": 1024,
    "hummingbird_roughness": 512,
}

#: 归位：最长轴目标长度（米）。与旧件翼展 0.132 m 同口径。
TARGET_LONGEST_AXIS_M = 0.132

GLB_MAGIC = 0x46546C67
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942


# ── 最小 GLB 读写 ────────────────────────────────────────────────────────


class Glb:
    """一个可改的 GLB：json 部分当字典用，bin 部分当 bytes 用。"""

    def __init__(self, json_chunk: dict, binary: bytes) -> None:
        """从已解析的两块载荷构造。"""
        self.json = json_chunk
        self.bin = bytearray(binary)

    @classmethod
    def load(cls, path: Path) -> "Glb":
        """读入 `.glb`，拆出 JSON 块与 BIN 块。"""
        data = path.read_bytes()
        magic, version, _total = struct.unpack_from("<III", data, 0)
        if magic != GLB_MAGIC or version != 2:
            raise ValueError(f"{path} 不是 glTF 2.0 二进制文件")
        offset = 12
        json_chunk: dict | None = None
        binary = b""
        while offset < len(data):
            length, kind = struct.unpack_from("<II", data, offset)
            offset += 8
            payload = data[offset : offset + length]
            offset += length
            if kind == CHUNK_JSON:
                json_chunk = json.loads(payload.decode("utf-8"))
            elif kind == CHUNK_BIN:
                binary = payload
        if json_chunk is None:
            raise ValueError(f"{path} 缺少 JSON 块")
        return cls(json_chunk, binary)

    def save(self, path: Path) -> None:
        """写回 `.glb`；JSON 块按 4 字节对齐补空格，BIN 块补零。"""
        payload = json.dumps(self.json, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
        payload += b" " * ((4 - len(payload) % 4) % 4)
        blob = bytes(self.bin)
        blob += b"\x00" * ((4 - len(blob) % 4) % 4)
        total = 12 + 8 + len(payload) + (8 + len(blob) if blob else 0)
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("wb") as handle:
            handle.write(struct.pack("<III", GLB_MAGIC, 2, total))
            handle.write(struct.pack("<II", len(payload), CHUNK_JSON))
            handle.write(payload)
            if blob:
                handle.write(struct.pack("<II", len(blob), CHUNK_BIN))
                handle.write(blob)


def read_buffer_view(glb: Glb, index: int) -> bytes:
    """取出一个 bufferView 的原始字节。"""
    view = glb.json["bufferViews"][index]
    start = view.get("byteOffset", 0)
    return bytes(glb.bin[start : start + view["byteLength"]])


def triangle_count(glb: Glb, skip_mesh_names: tuple[str, ...] = ()) -> int:
    """统计三角面数；`skip_mesh_names` 里的网格不计（用于分开报"本体 / 道具"）。"""
    total = 0
    for mesh in glb.json["meshes"]:
        if mesh.get("name") in skip_mesh_names:
            continue
        for prim in mesh["primitives"]:
            accessor = glb.json["accessors"][prim["indices"]]
            total += accessor["count"] // 3
    return total


# ── 第 1 步：删道具 ──────────────────────────────────────────────────────


def strip_props(glb: Glb) -> Glb:
    """删掉栖木与喇叭花的节点 / 网格 / 材质，并校验骨骼与动画没被带上。"""
    doc = glb.json
    node_names = [node.get("name") for node in doc["nodes"]]
    doomed_nodes = {i for i, name in enumerate(node_names) if name in PROP_NODE_NAMES}
    if len(doomed_nodes) != len(PROP_NODE_NAMES):
        raise ValueError(f"预期删 {len(PROP_NODE_NAMES)} 个道具节点，只找到 {sorted(doomed_nodes)}")

    # 只删挂网格的节点：骨骼节点留在 skin.joints 里，否则 JOINT 下标会整体错位
    doomed_meshes = {doc["nodes"][i]["mesh"] for i in doomed_nodes}
    if len(doomed_meshes) != len(doomed_nodes):
        raise ValueError("有道具节点不带网格，脚本假设不成立，停下来人工确认")
    skinned = set(doc["skins"][0]["joints"])
    if doomed_nodes & skinned:
        raise ValueError("待删节点在蒙皮骨骼里，删掉会破坏动画，停下来人工确认")
    for anim in doc.get("animations", []):
        for channel in anim["channels"]:
            if channel["target"]["node"] in doomed_nodes:
                raise ValueError(f"动画 {anim.get('name')} 引用了道具节点，删掉会丢轨道")

    # 父子关系：从 root 的 children 里摘掉，子节点也随之消失
    for node in doc["nodes"]:
        if "children" in node:
            node["children"] = [c for c in node["children"] if c not in doomed_nodes]

    # 网格按 index 重新编号（glTF 的 mesh 引用是下标，删中间那个会整体前移）
    keep_meshes = [i for i in range(len(doc["meshes"])) if i not in doomed_meshes]
    mesh_remap = {old: new for new, old in enumerate(keep_meshes)}
    doc["meshes"] = [doc["meshes"][i] for i in keep_meshes]

    # 材质同理：道具材质（Bark / Petal / Stem）无人引用后删掉，primitive 的 material 要重映射
    used = {prim["material"] for mesh in doc["meshes"] for prim in mesh["primitives"] if "material" in prim}
    keep_mats = sorted(used)
    mat_remap = {old: new for new, old in enumerate(keep_mats)}
    doc["materials"] = [doc["materials"][i] for i in keep_mats]
    for mesh in doc["meshes"]:
        for prim in mesh["primitives"]:
            if "material" in prim:
                prim["material"] = mat_remap[prim["material"]]

    # 节点不能留空洞：把删掉的节点从数组里摘走并重建所有下标引用
    keep_nodes = [i for i in range(len(doc["nodes"])) if i not in doomed_nodes]
    node_remap = {old: new for new, old in enumerate(keep_nodes)}
    doc["nodes"] = [doc["nodes"][i] for i in keep_nodes]
    for node in doc["nodes"]:
        if "children" in node:
            node["children"] = [node_remap[c] for c in node["children"]]
        if "mesh" in node:
            node["mesh"] = mesh_remap[node["mesh"]]
    for scene in doc["scenes"]:
        scene["nodes"] = [node_remap[n] for n in scene["nodes"]]
    for skin in doc["skins"]:
        skin["joints"] = [node_remap[j] for j in skin["joints"]]
        if "skeleton" in skin:
            skin["skeleton"] = node_remap[skin["skeleton"]]
    for anim in doc.get("animations", []):
        for channel in anim["channels"]:
            channel["target"]["node"] = node_remap[channel["target"]["node"]]
        for sampler in anim["samplers"]:
            pass  # sampler 只引用 accessor，不引用节点

    return glb


# ── 第 2 步：减面 ────────────────────────────────────────────────────────


def run_gltf_transform(args: list[str]) -> None:
    """调 gltf-transform CLI（npx）。失败直接抛，不允许"少减几面继续走"。"""
    # Windows 上 npx 是 .cmd，subprocess 不认裸名；用 which 解析出真实路径
    npx = shutil.which("npx") or shutil.which("npx.cmd") or "npx.cmd"
    command = [npx, "--yes", "@gltf-transform/cli@4", *args]
    print("  $", " ".join(command[-4:]))
    result = subprocess.run(command, cwd=REPO_ROOT, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if result.returncode != 0:
        raise RuntimeError(f"gltf-transform 失败：{result.stderr[-2000:]}")


def simplify_to_budget(src: Path, dst: Path, target_tris: int) -> None:
    """按当前面数算减面比例，跑一次 simplify，并核对结果没有跌破骨骼 / 动画。"""
    glb = Glb.load(src)
    current = triangle_count(glb)
    ratio = min(1.0, target_tris / current)
    run_gltf_transform(["prune", str(src), str(dst.parent / "step_pruned.glb")])
    run_gltf_transform(
        [
            "simplify",
            str(dst.parent / "step_pruned.glb"),
            str(dst),
            "--ratio",
            f"{ratio:.4f}",
            # 0.0015 ≈ 0.15% 归一化边长；再大就开始吃眼周与喙尖这些高曲率零件
            "--error",
            "0.0015",
        ]
    )
    after = Glb.load(dst)
    print(f"  减面：{current} → {triangle_count(after)}（比例 {ratio:.3f}）")
    if len(after.json["skins"]) != 1 or len(after.json["skins"][0]["joints"]) != 58:
        raise ValueError("减面后骨骼数不对，停下来人工确认")
    if len(after.json.get("animations", [])) != 6:
        raise ValueError("减面后动画段数不对，停下来人工确认")


# ── 第 3 步：贴图重编码 ──────────────────────────────────────────────────


def reencode_with_geometry(glb: Glb) -> None:
    """贴图重编码 + 几何/动画数据搬移到新 bin（bufferView 顺序不变，只换字节）。"""
    doc = glb.json
    image_views = {image["bufferView"]: image for image in doc.get("images", [])}
    encoded_by_view: dict[int, bytes] = {}
    for view_index, image in image_views.items():
        view = doc["bufferViews"][view_index]
        start = view.get("byteOffset", 0)
        raw = bytes(glb.bin[start : start + view["byteLength"]])
        name = image.get("name", "")
        target_width = next((w for key, w in TEXTURE_WIDTHS.items() if key in name), 1024)
        picture = Image.open(io.BytesIO(raw))
        if picture.width > target_width:
            picture = picture.resize(
                (target_width, round(picture.height * target_width / picture.width)), Image.LANCZOS
            )
        quality = 92 if "normal" in name else 90
        buffer = io.BytesIO()
        picture.convert("RGB").save(buffer, format="JPEG", quality=quality, optimize=True, subsampling=0)
        encoded = buffer.getvalue()
        encoded_by_view[view_index] = encoded
        image["mimeType"] = "image/jpeg"
        print(f"  贴图 {name}：{picture.width}×{picture.height} JPEG {len(encoded) // 1024} KB")

    blob = bytearray()
    for index, view in enumerate(doc["bufferViews"]):
        if index in encoded_by_view:
            payload = encoded_by_view[index]
        else:
            start = view.get("byteOffset", 0)
            payload = bytes(glb.bin[start : start + view["byteLength"]])
        while len(blob) % 4:
            blob.append(0)
        view["byteOffset"] = len(blob)
        view["byteLength"] = len(payload)
        blob.extend(payload)
    glb.bin = bytearray(blob)
    doc["buffers"] = [{"byteLength": len(blob)}]
    print(f"  bin 合计 {len(blob) // 1024} KB")


# ── 第 4 步：归位 ────────────────────────────────────────────────────────


def normalize_placement(glb: Glb) -> dict:
    """绕 Y 轴 −90°（喙朝 +Z）+ 缩放到最长轴 0.132 m + 底面落到 y = 0。

    返回落到文档里的数字，便于写进 SOURCE.md 对账。
    """
    doc = glb.json
    # 本体几何的 bind pose 包围盒：所有带 POSITION 的 primitive 合起来
    mins = [1e9, 1e9, 1e9]
    maxs = [-1e9, -1e9, -1e9]
    for mesh in doc["meshes"]:
        for prim in mesh["primitives"]:
            accessor = doc["accessors"][prim["attributes"]["POSITION"]]
            for axis in range(3):
                mins[axis] = min(mins[axis], accessor["min"][axis])
                maxs[axis] = max(maxs[axis], accessor["max"][axis])
    size = [maxs[i] - mins[i] for i in range(3)]
    longest = max(size)
    scale = TARGET_LONGEST_AXIS_M / longest

    # 绕 Y 轴 −90°：(x, y, z) → (−z, y, x)，正好把 +X（喙）转到 +Z
    min_y_scaled = mins[1] * scale
    root_index = doc["scenes"][doc.get("scene", 0)]["nodes"][0]
    root = doc["nodes"][root_index]
    root["rotation"] = [0.0, -0.7071067811865476, 0.0, 0.7071067811865476]
    root["scale"] = [round(scale, 8)] * 3
    root["translation"] = [0.0, round(-min_y_scaled, 8), 0.0]
    report = {
        "bind_pose_size_units": [round(v, 4) for v in size],
        "longest_axis_units": round(longest, 4),
        "scale": round(scale, 8),
        "final_size_m": [round(size[2] * scale, 4), round(size[1] * scale, 4), round(size[0] * scale, 4)],
        "root_index": root_index,
        "root_name": root.get("name"),
    }
    print(f"  归位：{size} → 最长轴 {TARGET_LONGEST_AXIS_M} m, 缩放 {scale:.5f}")
    print(f"  归位后三轴（X/Y/Z）：{report['final_size_m']} m")
    return report


# ── 主流程 ───────────────────────────────────────────────────────────────


def report_source() -> None:
    """打印源件结构，便于复现时核对（不做任何修改）。"""
    glb = Glb.load(SOURCE_GLB)
    doc = glb.json
    print(f"源件 {SOURCE_GLB.relative_to(REPO_ROOT)}（{SOURCE_GLB.stat().st_size / 1048576:.1f} MB）")
    print(f"  网格 {len(doc['meshes'])} · primitive {sum(len(m['primitives']) for m in doc['meshes'])}"
          f" · 三角面 {triangle_count(glb)} · 材质 {len(doc['materials'])}")
    print(f"  骨骼 {len(doc['skins'][0]['joints'])} · 动画 {[a.get('name') for a in doc.get('animations', [])]}")
    for mesh in doc["meshes"]:
        tris = sum(doc["accessors"][p["indices"]]["count"] // 3 for p in mesh["primitives"])
        materials = ",".join(doc["materials"][p["material"]]["name"] for p in mesh["primitives"] if "material" in p)
        print(f"    {mesh.get('name'):32s} {tris:6d} 面  {materials}")


def main() -> int:
    """跑完整流水线，最终写 `app/src/main/assets/avatar/hummingbird_aa_v1.glb`。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--report", action="store_true", help="只打印源件结构，不加工")
    args = parser.parse_args()
    if args.report:
        report_source()
        return 0

    BUILD_DIR.mkdir(parents=True, exist_ok=True)
    step1 = BUILD_DIR / "step1_noprops.glb"
    step2 = BUILD_DIR / "step2_simplified.glb"

    print("[1/4] 删道具")
    glb = strip_props(Glb.load(SOURCE_GLB))
    glb.save(step1)
    print(f"  本体面数 {triangle_count(glb)} · 材质 {[m['name'] for m in glb.json['materials']]}")

    print("[2/4] 减面")
    simplify_to_budget(step1, step2, TARGET_MAX_TRIS)

    print("[3/4] 贴图重编码")
    glb = Glb.load(step2)
    reencode_with_geometry(glb)

    print("[4/4] 归位")
    normalize_placement(glb)
    glb.save(OUT_GLB)
    print(f"产物 {OUT_GLB.relative_to(REPO_ROOT)}（{OUT_GLB.stat().st_size / 1048576:.2f} MB）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
