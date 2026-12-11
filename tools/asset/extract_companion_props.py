"""把"蜂鸟 + 停歇横杆 + 天星花蜜"合并资产拆成两个独立道具 GLB。

## 为什么需要这一步

候选资产 `props_perch_flower_v1.glb` 是一个**场景合集**（横杆 + 花盆 + 花），
而游戏里它们是两个生命周期完全不同的实体：

- 停歇横杆：`V3_LabPerch`，一只就够，可被抓握摆位；
- 天星花蜜：`V3_FlowerStem` + `V3_LabPod` + `V3_MarsFlower` + `V3_FlowerCore`，
  每次"使用"生成一朵，吃完要把花瓣（`V3_MarsFlower`）与花蕊（`V3_FlowerCore`）藏起来，
  只留茎与花托（`V3_FlowerStem` / `V3_LabPod`）。

直接整包加载既浪费显存，也无法按节点单独隐藏，所以按节点子树拆包。

## 做了哪些裁剪

只保留选中节点子树、它们引用的 mesh / material / texture / image，
以及这些对象引用的 accessor 与 bufferView；二进制缓冲按需重排（4 字节对齐）。
骨架、动画、皮肤本资产里没有，无需处理。

## 用法

    python tools/asset/extract_companion_props.py
"""

from __future__ import annotations

import json
import pathlib
import struct
import sys

SOURCE = pathlib.Path("tools/asset/candidates/robotic_hummingbird_v4/props_perch_flower_v1.glb")
OUT_DIR = pathlib.Path("app/src/main/assets/companion")

# 输出文件 → 要保留的场景根节点（按名字找）。
#
# `scale` / `pivot` 是**烘焙进根节点**的变换（不是运行期缩放）：
# 原始合集是 Sketchfab 展示台，花高 1.45 单位、栖杆长 1.13 单位，而鸟只有 0.13 m；
# 直接按原尺寸放进舱里，花会比鸟大十倍。"缩小 + 底面对齐"只做一次，运行期不再算。
#
# 节点重命名（需求第 7 条要求花瓣 / 花蕊是**独立部位**，名字要能直读）：
#   V3_MarsFlower  → FlowerPetals（花瓣，吃完消失）
#   V3_FlowerCore  → FlowerCore  （花蕊，吃完消失）
#   V3_FlowerStem  → FlowerStem  （茎，留下）
#   V3_LabPod      → FlowerPod   （花托 / 液舱，留下）
#   V3_LabPerch    → PerchBar    （停歇横杆）
OUTPUTS: dict[str, dict] = {
    "props_perch_v1.glb": {
        "roots": ["V3_LabPerch"],
        # 0.175 的依据（2026-12-11 负责人「横杆太大了，没有对应缩小」）：
        # 原件同一展示场景里，鸟的 bind pose 包围盒 2.078 单位（喙→尾）、栖杆 1.125 单位，
        # 鸟归到 0.132 m 时的缩放是 0.0635。原来的 0.5 把杆放大到鸟体长的 4.3 倍
        # （0.562 m），看着像一件家具。取 0.175（≈ 2.75 × 0.0635）：
        # 杆长 0.197 m ≈ 鸟体长 1.5 倍、杆顶 0.064 m —— 对得上鸟，又不至于小到抓不住。
        "scale": 0.175,
        # 栖杆底面 y = -0.328 ⇒ 抬 0.328·scale 让底面落在 0；杆心 x = -0.103 ⇒ 平移到 0
        "pivot": [0.103, 0.328, 0.0],
        "renames": {"V3_LabPerch": "PerchBar"},
        "offsets": {},
    },
    "props_flower_v1.glb": {
        "roots": ["prop_flower", "V3_FlowerStem", "V3_LabPod", "V3_MarsFlower", "V3_FlowerCore"],
        "scale": 0.22,
        # 整体包围盒（含花蕊平移后）底面 y = -1.163、水平中心 (0.215, -0.021)
        "pivot": [-0.215, 1.163, 0.021],
        "renames": {
            "V3_MarsFlower": "FlowerPetals",
            "V3_FlowerCore": "FlowerCore",
            "V3_FlowerStem": "FlowerStem",
            "V3_LabPod": "FlowerPod",
        },
        # 原合集把「花蕊」单独摆在花旁一米处（展示台布局）。归位到花瓣中心：
        # 花蕊中心 (0.993, -0.087, -0.024) → 花瓣中心 (0.053, -0.051, -0.021)
        "offsets": {"V3_FlowerCore": [-0.940, 0.036, 0.003]},
    },
}



def read_glb(path: pathlib.Path) -> tuple[dict, bytes]:
    """拆出 JSON 块与 BIN 块；只支持 GLB v2（本资产就是）。"""
    data = path.read_bytes()
    magic, version, total = struct.unpack_from("<III", data, 0)
    if magic != 0x46546C67 or version != 2:
        raise SystemExit(f"不是 GLB v2：{path}")
    offset = 12
    gltf: dict | None = None
    binary = b""
    while offset < total:
        chunk_length, chunk_type = struct.unpack_from("<II", data, offset)
        chunk = data[offset + 8 : offset + 8 + chunk_length]
        if chunk_type == 0x4E4F534A:
            gltf = json.loads(chunk)
        elif chunk_type == 0x004E4942:
            binary = chunk
        offset += 8 + chunk_length
    if gltf is None:
        raise SystemExit("缺少 JSON 块")
    return gltf, binary


def write_glb(path: pathlib.Path, gltf: dict, binary: bytes) -> None:
    """按 GLB v2 写回：JSON 块补空格对齐，BIN 块补零对齐。"""
    json_bytes = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    json_bytes += b" " * ((4 - len(json_bytes) % 4) % 4)
    bin_bytes = binary + b"\x00" * ((4 - len(binary) % 4) % 4)
    total = 12 + 8 + len(json_bytes) + (8 + len(bin_bytes) if bin_bytes else 0)
    out = bytearray()
    out += struct.pack("<III", 0x46546C67, 2, total)
    out += struct.pack("<II", len(json_bytes), 0x4E4F534A) + json_bytes
    if bin_bytes:
        out += struct.pack("<II", len(bin_bytes), 0x004E4942) + bin_bytes
    path.write_bytes(bytes(out))


def collect_subtree(nodes: list[dict], root: int) -> list[int]:
    """节点子树（含自身）的下标集合；不排序，父在前。"""
    order: list[int] = []
    stack = [root]
    while stack:
        index = stack.pop()
        order.append(index)
        stack.extend(reversed(nodes[index].get("children", [])))
    return order


def is_skin_attribute(name: str) -> bool:
    """图元属性是否是蒙皮权重（`JOINTS_n` / `WEIGHTS_n`）。"""
    return name.startswith("JOINTS_") or name.startswith("WEIGHTS_")


def iter_texture_slots(node):
    """递归产出材质里所有**贴图槽**（`*Texture: {"index": n}`）。

    为什么不能只遍历材质顶层：`baseColorTexture` 与 `metallicRoughnessTexture` 在
    `pbrMetallicRoughness` 里面，`KHR_materials_*` 扩展里也有各自的贴图槽。
    漏掉任何一层，拆分后的文件就会留下越界下标（平台导入器 `INVALID_CONTENT`）。

    :param node: 任意 JSON 节点（dict / list / 标量）
    """
    if isinstance(node, dict):
        for key, value in node.items():
            if isinstance(value, dict) and key.endswith("Texture") and isinstance(value.get("index"), int):
                yield value
            else:
                yield from iter_texture_slots(value)
    elif isinstance(node, list):
        for item in node:
            yield from iter_texture_slots(item)


def prune(gltf: dict, binary: bytes, spec: dict) -> tuple[dict, bytes, dict]:
    """按根节点名裁出子集，返回 (新 glTF, 新 BIN, 统计)。"""
    root_names: list[str] = spec["roots"]
    nodes = gltf["nodes"]
    by_name = {node.get("name"): index for index, node in enumerate(nodes)}
    missing = [name for name in root_names if name not in by_name]
    if missing:
        raise SystemExit(f"资产里没有这些节点：{missing}")
    roots = [by_name[name] for name in root_names]

    kept_nodes: list[int] = []
    for root in roots:
        for index in collect_subtree(nodes, root):
            if index not in kept_nodes:
                kept_nodes.append(index)

    kept_meshes = sorted({nodes[i]["mesh"] for i in kept_nodes if "mesh" in nodes[i]})

    # accessor：来自保留下来的图元（属性 + 索引 + morph 目标）。
    # ⚠️ `JOINTS_*` / `WEIGHTS_*` 必须丢掉：它们只在图元所属节点带 `skin` 时才有意义。
    # 花瓣 / 花蕊的原始网格带蒙皮属性，但拆分后我们**不保留 skin 数组**，留着就是
    # 一份 invalidity —— 平台导入器直接以 INVALID_CONTENT 拒绝整个 GLB
    # （2026-12-11 模拟器实测：`NECTAR: 资产加载失败 -> {error code: INVALID_CONTENT ...}`）。
    def kept_attributes(primitive: dict) -> dict[str, int]:
        return {k: v for k, v in primitive.get("attributes", {}).items() if not is_skin_attribute(k)}

    kept_accessors: set[int] = set()
    for mesh_index in kept_meshes:
        for primitive in gltf["meshes"][mesh_index]["primitives"]:
            kept_accessors.update(kept_attributes(primitive).values())
            if "indices" in primitive:
                kept_accessors.add(primitive["indices"])
            for target in primitive.get("targets", []):
                kept_accessors.update(target.values())
            kept_accessors.update(primitive.get("targets", []))
    kept_accessors_list = sorted(kept_accessors)

    kept_materials = sorted(
        {
            primitive["material"]
            for mesh_index in kept_meshes
            for primitive in gltf["meshes"][mesh_index]["primitives"]
            if "material" in primitive
        }
    )

    kept_textures = sorted(
        {
            slot["index"]
            for material in kept_materials
            for slot in iter_texture_slots(gltf["materials"][material])
        }
    )
    kept_samplers = sorted({gltf["textures"][t].get("sampler", 0) for t in kept_textures})
    kept_images = sorted({gltf["textures"][t]["source"] for t in kept_textures if "source" in gltf["textures"][t]})

    # bufferView：accessor 与 image 用到的那些。
    kept_views: set[int] = {gltf["accessors"][a]["bufferView"] for a in kept_accessors_list if "bufferView" in gltf["accessors"][a]}
    kept_views.update(gltf["images"][i]["bufferView"] for i in kept_images if "bufferView" in gltf["images"][i])
    kept_views_list = sorted(kept_views)

    # 重排 BIN：每个保留的 bufferView 复制到新偏移（4 字节对齐）。
    new_binary = bytearray()
    view_remap: dict[int, int] = {}
    new_views: list[dict] = []
    for view_index in kept_views_list:
        view = dict(gltf["bufferViews"][view_index])
        start = view.get("byteOffset", 0)
        length = view["byteLength"]
        while len(new_binary) % 4 != 0:
            new_binary.append(0)
        view["byteOffset"] = len(new_binary)
        new_binary += binary[start : start + length]
        view_remap[view_index] = len(new_views)
        new_views.append(view)

    def remap_accessor(index: int) -> int:
        return kept_accessors_list.index(index)

    new_nodes: list[dict] = []
    node_remap: dict[int, int] = {}
    for old_index in kept_nodes:
        node = {k: v for k, v in nodes[old_index].items() if k not in ("children", "mesh")}
        if "mesh" in nodes[old_index]:
            node["mesh"] = kept_meshes.index(nodes[old_index]["mesh"])
        if "children" in nodes[old_index]:
            node["children"] = [c for c in nodes[old_index]["children"] if c in kept_nodes]
        node_remap[old_index] = len(new_nodes)
        new_nodes.append(node)
    for node in new_nodes:
        if "children" in node:
            node["children"] = [node_remap[c] for c in node["children"]]

    new_accessors = [dict(gltf["accessors"][a]) for a in kept_accessors_list]
    for accessor in new_accessors:
        if "bufferView" in accessor:
            accessor["bufferView"] = view_remap[accessor["bufferView"]]

    new_meshes = []
    for mesh_index in kept_meshes:
        mesh = json.loads(json.dumps(gltf["meshes"][mesh_index]))
        for primitive in mesh["primitives"]:
            primitive["attributes"] = {
                k: remap_accessor(v)
                for k, v in primitive["attributes"].items()
                if not is_skin_attribute(k)
            }
            if "indices" in primitive:
                primitive["indices"] = remap_accessor(primitive["indices"])
            for target in primitive.get("targets", []):
                for key, value in list(target.items()):
                    target[key] = remap_accessor(value)
            if "material" in primitive:
                primitive["material"] = kept_materials.index(primitive["material"])
        new_meshes.append(mesh)

    material_remap = {old: new for new, old in enumerate(kept_materials)}
    new_materials = [json.loads(json.dumps(gltf["materials"][m])) for m in kept_materials]
    texture_remap = {old: new for new, old in enumerate(kept_textures)}
    sampler_remap = {old: new for new, old in enumerate(kept_samplers)}
    image_remap = {old: new for new, old in enumerate(kept_images)}

    # 材质的贴图槽必须跟着 texture 下标一起重排 —— 不重排的话，材质仍指向旧下标，
    # 而新文件的 textures 只有被保留的那几个，引用越界 ⇒ 平台导入器整份拒收
    # （2026-12-11 模拟器实测：`INVALID_CONTENT`，三个材质分别指向 texture 6/7/8，
    # 新文件只有 0–3）。`validate_glb_refs.py` 会把这类越界直接报出来。
    #
    # ⚠️ 贴图槽不只在材质顶层：`baseColorTexture` / `metallicRoughnessTexture` 在
    # `pbrMetallicRoughness` 里面。只遍历顶层会漏掉它们 —— 2026-12-11 第二次实测
    # 就是这么失败的（顶层槽修好了，花瓣的 baseColorTexture 仍指向 6）。
    # 这里改成递归扫「键名以 Texture 结尾且带 int index 的槽」，把 pbr 与 extensions 一起覆盖。
    for material in new_materials:
        for slot in iter_texture_slots(material):
            slot["index"] = texture_remap[slot["index"]]

    new_textures = []
    for texture_index in kept_textures:
        texture = dict(gltf["textures"][texture_index])
        if "sampler" in texture:
            texture["sampler"] = sampler_remap[texture["sampler"]]
        if "source" in texture:
            texture["source"] = image_remap[texture["source"]]
        new_textures.append(texture)

    new_images = []
    for image_index in kept_images:
        image = dict(gltf["images"][image_index])
        if "bufferView" in image:
            image["bufferView"] = view_remap[image["bufferView"]]
        new_images.append(image)

    new_samplers = [json.loads(json.dumps(gltf["samplers"][s])) for s in kept_samplers]

    # 节点重命名 + 平移归位（花蕊从展示台位置搬回花瓣中心）—— 只改根节点，
    # 子节点不动：这些网格没有蒙皮与动画，节点 TRS 就是最终姿态。
    for old_name, new_name in spec.get("renames", {}).items():
        old_index = by_name[old_name]
        for old_node_index, new_index in node_remap.items():
            if old_node_index != old_index:
                continue
            new_nodes[new_index]["name"] = new_name
    for old_name, delta in spec.get("offsets", {}).items():
        old_index = by_name[old_name]
        for old_node_index, new_index in node_remap.items():
            if old_node_index != old_index:
                continue
            existing = new_nodes[new_index].get("translation", [0.0, 0.0, 0.0])
            new_nodes[new_index]["translation"] = [existing[k] + delta[k] for k in range(3)]

    # 外层根：统一缩放 + 把底面抬到 y=0、水平中心归到原点。
    # 运行期只需要「把实体放到平面的吸附点」，不必再算任何缩放 / 偏移。
    scale = float(spec.get("scale", 1.0))
    pivot = spec.get("pivot", [0.0, 0.0, 0.0])
    wrapper = {
        "name": spec.get("rootName", "PropRoot"),
        "translation": [pivot[0] * scale, pivot[1] * scale, pivot[2] * scale],
        "scale": [scale, scale, scale],
        "children": [node_remap[r] for r in roots],
    }
    new_nodes.append(wrapper)
    scene_roots = [len(new_nodes) - 1]

    new_gltf = {
        "asset": {"version": "2.0", "generator": "extract_companion_props.py"},
        "scene": 0,
        "scenes": [{"name": "props", "nodes": scene_roots}],
        "nodes": new_nodes,
        "meshes": new_meshes,
        "accessors": new_accessors,
        "bufferViews": new_views,
        "materials": new_materials,
        "textures": new_textures,
        "samplers": new_samplers,
        "images": new_images,
        "buffers": [{"byteLength": len(new_binary)}],
    }
    stats = {
        "nodes": len(new_nodes),
        "meshes": len(new_meshes),
        "materials": len(new_materials),
        "images": len(new_images),
        "bytes": len(new_binary),
    }
    return new_gltf, bytes(new_binary), stats


def main() -> int:
    gltf, binary = read_glb(SOURCE)
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for name, spec in OUTPUTS.items():
        out_gltf, out_binary, stats = prune(gltf, binary, spec)
        target = OUT_DIR / name
        write_glb(target, out_gltf, out_binary)
        print(f"{name}: {stats['bytes'] / 1024:.0f} KB, nodes={stats['nodes']}, meshes={stats['meshes']}, "
              f"materials={stats['materials']}, images={stats['images']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
