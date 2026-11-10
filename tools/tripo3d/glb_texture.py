"""GLB 内嵌贴图的识别与就地替换 —— 「只换贴图、不动几何」的唯一实现。

为什么需要它
------------
用 Blender 的 `File > Export > glTF` 重新导出整个场景会重排顶点顺序、重算法线、
可能拆点（见 `.cursor/skills/model-generation/SKILL.md` 的实测记录），几何就悄悄变了。
「手工改贴图」的正确做法是只替换 GLB 里那一段图片字节，顶点 / UV / 材质因子一概不动。

本模块把这件事拆成两个可复用入口：

    read_slots()       读出一份 GLB 有哪些贴图、各自被哪个材质槽位使用、多大
    patch_textures()   按「图片下标 → 新字节」替换，并校验几何真的没变

谁在用
------
    tools/tripo3d/replace_texture.py    命令行入口（取出来改，再装回去）
    tools/blender-glb/app.py            GUI 的「仅贴图」导出模式（打包进 exe）

两处共用同一份实现，避免「一边修了 4 字节对齐、另一边没修」产出打不开的文件。

依赖
----
只依赖 `glb_io`（GLB 容器读写）。**刻意不用 numpy / PIL**：
这两个包打进 exe 会多占几十 MB，而读尺寸只需要 struct 解析几个头字段。
"""

from __future__ import annotations

import struct
import sys
from dataclasses import dataclass, field
from pathlib import Path

TOOL_DIR = Path(__file__).resolve().parent
if str(TOOL_DIR) not in sys.path:
    # 打包成 exe 后 glb_io.py 与本文件一起落在解包目录，这里保证能 import 到
    sys.path.insert(0, str(TOOL_DIR))

import glb_io  # noqa: E402


# ---------------------------------------------------------------- 角色与常量

# 贴图角色：按「glTF 材质里哪个槽位引用了它」判定，比文件名可靠 ——
# Tripo 的图片名是随机 UUID（Color_8b09…），不同批次没有任何规律。
ROLE_BASE_COLOR = "base_color"
ROLE_METALLIC_ROUGHNESS = "metallic_roughness"
ROLE_NORMAL = "normal"
ROLE_OCCLUSION = "occlusion"
ROLE_EMISSIVE = "emissive"

_ROLE_LABELS = {
    ROLE_BASE_COLOR: "底色 baseColor",
    ROLE_METALLIC_ROUGHNESS: "金属度/粗糙度 metallicRoughness",
    ROLE_NORMAL: "法线 normal",
    ROLE_OCCLUSION: "环境光遮蔽 occlusion",
    ROLE_EMISSIVE: "自发光 emissive",
}

# glTF 材质里「哪个字段 → 哪个角色」。顺序只是展示顺序，不影响替换。
_SLOT_FIELDS: tuple[tuple[tuple[str, ...], str], ...] = (
    (("pbrMetallicRoughness", "baseColorTexture"), ROLE_BASE_COLOR),
    (("pbrMetallicRoughness", "metallicRoughnessTexture"), ROLE_METALLIC_ROUGHNESS),
    (("normalTexture",), ROLE_NORMAL),
    (("occlusionTexture",), ROLE_OCCLUSION),
    (("emissiveTexture",), ROLE_EMISSIVE),
)

# 允许的图片容器后缀 → glTF 的 MIME。glTF 2.0 核心只认 PNG / JPEG。
MIME_BY_SUFFIX = {
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
}

# accessor 的 componentType → 每元素字节数；type → 分量个数。
# 只用于「按字节切片比对几何」，不参与任何计算，所以用不到 numpy。
_COMPONENT_BYTES = {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}
_TYPE_WIDTH = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT2": 4, "MAT3": 9, "MAT4": 16}


class TexturePatchError(RuntimeError):
    """贴图替换不成立（几何会变、文件读不了、下标越界）。调用方直接展示消息。"""


# ---------------------------------------------------------------- 图片头解析


def probe_image_size(blob: bytes) -> tuple[int, int] | None:
    """读图片的 (宽, 高)，单位像素。读不出返回 None。

    为什么要自己解析：只为了一句「2048×2048 → 1024×2048，UV 会被拉伸」的提示
    引入 PIL，会让 exe 多 10 MB 以上。PNG / JPEG 的尺寸都在固定位置，20 行足够。
    """
    if len(blob) > 24 and blob[:8] == b"\x89PNG\r\n\x1a\n":
        width, height = struct.unpack(">II", blob[16:24])
        return int(width), int(height)
    if len(blob) > 4 and blob[:2] == b"\xff\xd8":
        return _jpeg_size(blob)
    return None


def _jpeg_size(blob: bytes) -> tuple[int, int] | None:
    """扫 JPEG 段找 SOF（帧头），尺寸在 SOF 里。"""
    position = 2
    total = len(blob)
    # SOFn 家族：C0-C3、C5-C7、C9-CB、CD-CF（C4/C8/CC 是 DHT/JPG/DAC，不是帧头）
    sof_markers = set(range(0xC0, 0xD0)) - {0xC4, 0xC8, 0xCC}
    while position + 9 <= total:
        if blob[position] != 0xFF:
            position += 1
            continue
        marker = blob[position + 1]
        if marker in (0xD8, 0x01) or 0xD0 <= marker <= 0xD7:
            position += 2
            continue
        if position + 4 > total:
            return None
        segment_length = struct.unpack(">H", blob[position + 2 : position + 4])[0]
        if marker in sof_markers:
            height, width = struct.unpack(">HH", blob[position + 5 : position + 9])
            return int(width), int(height)
        position += 2 + segment_length
    return None


def mime_of_suffix(suffix: str) -> str | None:
    """按后缀推断 MIME；不支持的格式返回 None。"""
    return MIME_BY_SUFFIX.get(suffix.lower())


def sniff_mime(blob: bytes) -> str:
    """按魔数判定图片格式。

    为什么不信后缀：用户可能把 PNG 存成 `.jpg`（截图工具常见），
    而 glTF 的 `mimeType` 只要写错，多数引擎就直接拒绝加载这张贴图。
    """
    if blob[:8] == b"\x89PNG\r\n\x1a\n":
        return "image/png"
    if blob[:2] == b"\xff\xd8":
        return "image/jpeg"
    raise TexturePatchError("新贴图既不是 PNG 也不是 JPEG，glTF 核心规范不支持")


# ---------------------------------------------------------------- 槽位识别


@dataclass(frozen=True)
class TextureSlot:
    """GLB 里的一张贴图（`images[i]`）。

    字段全是只读快照：`patch_textures` 会重新读文件，不依赖这里的缓存。
    """

    index: int               # images 数组下标，也是替换时用的 key
    buffer_view: int         # 图片字节所在的 bufferView 下标
    name: str                # glTF 里的 images[i].name，可能为空
    mime: str                # images[i].mimeType
    byte_length: int         # 当前图片字节数
    width: int | None        # 像素宽；读不出头时为 None
    height: int | None       # 像素高
    roles: tuple[str, ...]   # 被哪些材质槽位引用（可能多个，例如 occlusion 与 MR 共用一张）

    @property
    def size_label(self) -> str:
        """`2048×2048` 或 `尺寸未知`。"""
        if self.width and self.height:
            return f"{self.width}×{self.height}"
        return "尺寸未知"

    @property
    def role_label(self) -> str:
        """中文角色名，用于日志与对话框。"""
        if not self.roles:
            return "未被材质引用"
        return " + ".join(_ROLE_LABELS.get(role, role) for role in self.roles)

    def describe(self) -> str:
        """一行可读描述：`第 0 张 底色 baseColor 2048×2048 JPEG 1224 KB`。"""
        fmt = self.mime.split("/")[-1].upper()
        return (
            f"第 {self.index} 张 {self.role_label} {self.size_label} "
            f"{fmt} {self.byte_length / 1024:.0f} KB"
        )


def _dig(mapping: dict, path: tuple[str, ...]) -> dict | None:
    """按路径取嵌套字典；中间缺失返回 None。"""
    current: object = mapping
    for key in path:
        if not isinstance(current, dict):
            return None
        current = current.get(key)
    return current if isinstance(current, dict) else None


def image_roles(doc: dict) -> dict[int, set[str]]:
    """`{images 下标: {角色}}` —— 从材质槽位反查，不依赖图片名。"""
    roles: dict[int, set[str]] = {}
    textures = doc.get("textures") or []
    for material in doc.get("materials") or []:
        for path, role in _SLOT_FIELDS:
            reference = _dig(material, path)
            if not reference:
                continue
            texture_index = reference.get("index")
            if not isinstance(texture_index, int) or not 0 <= texture_index < len(textures):
                continue
            source = textures[texture_index].get("source")
            if isinstance(source, int):
                roles.setdefault(source, set()).add(role)
    return roles


def read_slots(glb_path: Path | str) -> list[TextureSlot]:
    """读出一份 GLB 的全部内存贴图。

    不含「外部 URI 引用」的贴图（那种图不在文件里，本模块不处理），
    它们会被跳过 —— 说明写在返回值的角色里没有意义，所以干脆不列出来。
    """
    path = Path(glb_path)
    doc, binary = glb_io.read_glb(path)
    roles = image_roles(doc)
    slots: list[TextureSlot] = []
    for index, image in enumerate(doc.get("images") or []):
        view_index = image.get("bufferView")
        if not isinstance(view_index, int):
            continue
        blob = glb_io.buffer_view_bytes(doc, binary, view_index)
        size = probe_image_size(blob)
        slots.append(
            TextureSlot(
                index=index,
                buffer_view=view_index,
                name=str(image.get("name") or ""),
                mime=str(image.get("mimeType") or ""),
                byte_length=len(blob),
                width=size[0] if size else None,
                height=size[1] if size else None,
                roles=tuple(sorted(roles.get(index, set()))),
            )
        )
    return slots


def pick_base_color(slots: list[TextureSlot]) -> TextureSlot | None:
    """找底色贴图（绘制改的就是它）。没有明确标注时返回 None，由调用方兜底。"""
    for slot in slots:
        if ROLE_BASE_COLOR in slot.roles:
            return slot
    return None


# ---------------------------------------------------------------- 替换


@dataclass(frozen=True)
class ReplacedImage:
    """一次替换的结果，用于日志与自检。"""

    index: int
    old_bytes: int
    new_bytes: int
    old_size: tuple[int | None, int | None]
    new_size: tuple[int | None, int | None]
    mime: str

    @property
    def aspect_changed(self) -> bool:
        """长宽比是否变了（变了说明 UV 会被拉伸，应该提醒）。"""
        old_width, old_height = self.old_size
        new_width, new_height = self.new_size
        if not (old_width and old_height and new_width and new_height):
            return False
        return old_width * new_height != old_height * new_width

    def describe(self) -> str:
        """`第 0 张 2048×2048 → 2048×2048 PNG（1224 KB → 2893 KB）`。"""
        def size_text(pair: tuple[int | None, int | None]) -> str:
            width, height = pair
            return f"{width}×{height}" if width and height else "尺寸未知"

        return (
            f"第 {self.index} 张 {size_text(self.old_size)} → {size_text(self.new_size)} "
            f"{self.mime.split('/')[-1].upper()}"
            f"（{self.old_bytes / 1024:.0f} KB → {self.new_bytes / 1024:.0f} KB）"
        )


@dataclass
class PatchReport:
    """`patch_textures` 的完整结果。`lines()` 直接喂给界面日志。"""

    source: Path
    output: Path
    source_bytes: int
    output_bytes: int
    replaced: list[ReplacedImage] = field(default_factory=list)
    accessors_verified: int = 0     # 比对过的 accessor 数量；0 表示没校验

    @property
    def geometry_verified(self) -> bool:
        """是否逐字节确认过几何未变。"""
        return self.accessors_verified > 0

    def lines(self, origin: str) -> list[str]:
        """拼成给人看的若干行（不含 ✓/✗ 前缀的最终结论由调用方加）。"""
        lines = [f"新贴图来源：{origin}"]
        for item in self.replaced:
            lines.append(f"替换：{item.describe()}")
            if item.aspect_changed:
                lines.append("[提示] 新旧长宽比不同：UV 会被拉伸，确认这是你要的效果")
        lines.append(
            f"✓ 已写出 {self.output.name}"
            f"（{self.output_bytes / 1024 / 1024:.2f} MB，原 {self.source_bytes / 1024 / 1024:.2f} MB）"
        )
        if self.geometry_verified:
            lines.append(f"几何：已逐字节校验 {self.accessors_verified} 个 accessor，与原始文件一致")
        else:
            lines.append("几何：未校验（不该出现，请报告）")
        return lines


def _accessor_bytes(doc: dict, binary: bytes, index: int) -> bytes | None:
    """按 accessor 的定义切出它的数据字节；结构不支持时返回 None。"""
    accessor = doc["accessors"][index]
    view = doc["bufferViews"][accessor["bufferView"]]
    if view.get("byteStride"):
        return None
    start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
    component = _COMPONENT_BYTES.get(accessor["componentType"])
    width = _TYPE_WIDTH.get(accessor["type"])
    if component is None or width is None:
        return None
    length = accessor["count"] * width * component
    return binary[start : start + length]


def verify_geometry_unchanged(source: Path, output: Path) -> int:
    """逐 accessor 比对两份 GLB 的数据字节，返回比对个数。

    为什么值得每次多读一遍文件：这是「仅贴图导出」唯一的卖点。
    只要有一处几何/UV 变了，用户拿到的就不是原来那艘船，而这个问题
    在视觉上极难发现（几毫米的顶点漂移看不出来）。
    """
    source_doc, source_bin = glb_io.read_glb(source)
    output_doc, output_bin = glb_io.read_glb(output)
    if len(source_doc.get("accessors") or []) != len(output_doc.get("accessors") or []):
        raise TexturePatchError("accessor 数量变了：几何结构被改动")

    compared = 0
    for index in range(len(source_doc.get("accessors") or [])):
        before = _accessor_bytes(source_doc, source_bin, index)
        after = _accessor_bytes(output_doc, output_bin, index)
        if before is None or after is None:
            continue  # 交错数据等不支持的结构，跳过而不是误报
        if before != after:
            raise TexturePatchError(f"accessor {index} 的数据变了：几何/UV 被改动，拒绝写出")
        compared += 1
    if compared == 0:
        raise TexturePatchError("一个 accessor 都没比对上：文件结构不支持校验")
    return compared


def patch_textures(
    source: Path | str,
    output: Path | str,
    replacements: dict[int, bytes],
    *,
    verify: bool = True,
) -> PatchReport:
    """把 `replacements` 里的图片字节换进 `source`，写到 `output`。

    - 只改 `images[i].mimeType` 与对应 bufferView 的字节；
      顶点 / UV / 索引 / 材质因子一律不动（内容层面），
      但因为图片大小变了，后续 bufferView 的 byteOffset 会整体重排。
    - `output` 不允许等于 `source`：单文件格式，覆盖就没有退路了。

    失败抛 `TexturePatchError`（消息可直接展示给用户）。
    """
    source_path = Path(source).resolve()
    output_path = Path(output).resolve()
    if source_path == output_path:
        raise TexturePatchError("输出不能覆盖原始 GLB：先写到新文件，验收通过再替换")
    if not replacements:
        raise TexturePatchError("没有指定要替换的贴图")

    doc, binary = glb_io.read_glb(source_path)
    images = doc.get("images") or []
    if not images:
        raise TexturePatchError("这份 GLB 没有内嵌贴图")

    old_slots = {slot.index: slot for slot in read_slots(source_path)}
    replaced_images: list[ReplacedImage] = []
    view_replacements: dict[int, bytes] = {}

    for index, blob in replacements.items():
        if not 0 <= index < len(images):
            raise TexturePatchError(f"只有 {len(images)} 张贴图，取不到第 {index} 张")
        view_index = images[index].get("bufferView")
        if not isinstance(view_index, int):
            raise TexturePatchError(f"第 {index} 张贴图是外部文件引用，不在 GLB 内，无法就地替换")
        if not blob:
            raise TexturePatchError(f"第 {index} 张的新贴图是空文件")
        mime = sniff_mime(blob)
        old_slot = old_slots.get(index)
        replaced_images.append(
            ReplacedImage(
                index=index,
                old_bytes=old_slot.byte_length if old_slot else 0,
                new_bytes=len(blob),
                old_size=(old_slot.width, old_slot.height) if old_slot else (None, None),
                new_size=probe_image_size(blob) or (None, None),
                mime=mime,
            )
        )
        view_replacements[view_index] = blob
        images[index]["mimeType"] = mime

    rebuilt, _ = glb_io.rebuild_bin(doc, binary, replaced=view_replacements)
    glb_io.write_glb(output_path, doc, rebuilt)

    report = PatchReport(
        source=source_path,
        output=output_path,
        source_bytes=source_path.stat().st_size,
        output_bytes=output_path.stat().st_size,
        replaced=replaced_images,
    )
    if verify:
        report.accessors_verified = verify_geometry_unchanged(source_path, output_path)
    return report
