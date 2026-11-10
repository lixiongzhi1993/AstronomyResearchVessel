"""从 albedo 自动生成 metallic-roughness 贴图，并把金色区域变成真金属。

为什么需要：Tripo 产物只有一张 albedo，材质写死 `metallicFactor=0`、`roughnessFactor=0.9`
—— 也就是整艘船都是「塑料」。金色纹路再怎么画，没有金属度就只能是一片黄颜色，
灯打在哪儿都一样亮，看起来像贴纸。这里按 glTF 规范补一张 metallic-roughness 贴图：

- `G` 通道 = roughness（金色处低 → 有高光；白色壳体高 → 保持哑光陶瓷感）
- `B` 通道 = metallic（金色处接近 1 → 有环境反射；其余 0）
- `R` 通道 = 255（未使用；留着给将来接 occlusion，规范里 AO 用 R）

金色掩码从 albedo 的色相推导，不是手画：色相 45°±18° 满分、饱和度与明度做软阈值，
再做一次小半径模糊，避免金属/非金属边界出现硬锯齿。

用法：
    python tools/tripo3d/add_metallic_roughness.py <输入.glb> <输出.glb> `
        --map-out tools/tripo3d/out/starship/hull/v1_mr.png

也可以喂一张手涂的黑白掩码（白=金色），自动抠色抠不准时用：
    python tools/tripo3d/add_metallic_roughness.py <输入.glb> <输出.glb> --mask gold_mask.png
"""

from __future__ import annotations

import argparse
import sys
from io import BytesIO
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

TOOL_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOL_DIR))

import glb_io  # noqa: E402

# 复用查看器那边的 HSV 实现：金纹判据必须与 view_stats 的 goldRatio 同一套，
# 否则「指标说有金纹」和「金属贴图抠出金色」会各说各话。
VIEWER_DIR = TOOL_DIR.parent / "model-viewer"
sys.path.insert(0, str(VIEWER_DIR))
import view_stats  # noqa: E402


def smoothstep(edge0: float, edge1: float, x: np.ndarray) -> np.ndarray:
    """0→1 的 C1 过渡；区间外截断。"""
    t = np.clip((x - edge0) / (edge1 - edge0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def gold_score(
    rgb: np.ndarray,
    hue_center: float,
    hue_half: float,
    sat_range: tuple[float, float],
    val_range: tuple[float, float],
) -> np.ndarray:
    """每个像素「有多像金色」，0–1 连续值。

    三个因子相乘：色相接近金色、饱和度够（灰白不算）、明度不太黑（暗部噪点不算）。
    乘而不是取最小，是为了让「颜色对但很灰」的像素拿到中间值，边界更平缓。
    """
    hsv = view_stats.rgb_to_hsv(rgb)
    hue = hsv[:, :, 0]
    saturation = hsv[:, :, 1]
    value = hsv[:, :, 2]

    # 色相是环形的，差值按环形算，避免 350° 与 10° 被判成大差
    delta = np.abs(((hue - hue_center + 180.0) % 360.0) - 180.0)
    hue_score = 1.0 - smoothstep(hue_half, hue_half + 14.0, delta)
    sat_score = smoothstep(sat_range[0], sat_range[1], saturation)
    val_score = smoothstep(val_range[0], val_range[1], value)
    return np.clip(hue_score * sat_score * val_score, 0.0, 1.0)


def load_mask(path: Path) -> np.ndarray:
    """读取手工涂的金色掩码（灰度，白色=金色）。

    为什么留这个入口：自动抠色对「金纹又细又灰」的贴图会抠不出多少面积（实测 v1 只有
    0.28%–1.12%），这时人眼在 Krita 里刷一张黑白掩码比调阈值可靠得多。
    掩码尺寸必须与 albedo 完全一致，否则会错位 —— 宁可报错也不缩放。
    """
    with Image.open(path) as probe:
        mask = probe.convert("L")
    return np.asarray(mask, dtype=np.float32) / 255.0


def build_map(
    albedo: Image.Image,
    *,
    hue_center: float,
    hue_half: float,
    sat_range: tuple[float, float],
    val_range: tuple[float, float],
    gold_metallic: float,
    gold_roughness: float,
    base_metallic: float,
    base_roughness: float,
    feather_px: int,
    mask: np.ndarray | None = None,
) -> tuple[Image.Image, np.ndarray]:
    """生成 metallic-roughness 图；返回（图, 金色掩码）。`mask` 给定时不再自动抠色。"""
    if mask is not None:
        if mask.shape != (albedo.height, albedo.width):
            raise SystemExit(
                f"掩码尺寸 {mask.shape[::-1]} 与贴图 {(albedo.width, albedo.height)} 不一致"
            )
        score = mask
    else:
        rgb = np.asarray(albedo.convert("RGB"), dtype=np.float32) / 255.0
        score = gold_score(rgb, hue_center, hue_half, sat_range, val_range)

    if feather_px > 0:
        # 先转成 8 位做模糊再回来：小半径高斯用 PIL 比手搓卷积快，精度对掩码足够
        mask_image = Image.fromarray((score * 255).astype(np.uint8), mode="L")
        mask_image = mask_image.filter(ImageFilter.GaussianBlur(radius=feather_px))
        score = np.asarray(mask_image, dtype=np.float32) / 255.0

    metallic = base_metallic + (gold_metallic - base_metallic) * score
    roughness = base_roughness + (gold_roughness - base_roughness) * score

    height, width = score.shape
    channels = np.zeros((height, width, 3), dtype=np.uint8)
    channels[:, :, 0] = 255  # R：AO 占位（未使用）
    channels[:, :, 1] = np.clip(roughness * 255.0, 0, 255).astype(np.uint8)  # G = roughness
    channels[:, :, 2] = np.clip(metallic * 255.0, 0, 255).astype(np.uint8)  # B = metallic
    return Image.fromarray(channels, mode="RGB"), score


def attach_to_glb(
    doc: dict,
    binary: bytes,
    mr_png: bytes,
    *,
    material_index: int = 0,
    tex_coord: int = 0,
) -> bytes:
    """把 MR 图作为新贴图接入材质，并返回重排后的 BIN。

    要点：glTF 里最终的 metallic = `metallicFactor × texture.B`，
    roughness = `roughnessFactor × texture.G`。所以接上图之后两个 factor 都必须设成 1.0，
    否则原来写死的 0 / 0.9 会把贴图乘没（金纹依然不会亮）—— 这是最容易漏的一步。
    """
    rebuilt, appended = glb_io.rebuild_bin(doc, binary, appended=[mr_png])
    view_index = appended[0]

    doc.setdefault("images", [])
    doc.setdefault("textures", [])
    doc["images"].append({"mimeType": "image/png", "bufferView": view_index})

    # 采样器沿用 albedo 的：同一张模型的 UV 布局相同，没必要另建一套 wrap/filter
    sampler_index = None
    if doc["textures"]:
        sampler_index = doc["textures"][0].get("sampler")
    texture_entry: dict = {"source": len(doc["images"]) - 1}
    if sampler_index is not None:
        texture_entry["sampler"] = sampler_index
    doc["textures"].append(texture_entry)

    material = doc["materials"][material_index]
    pbr = material.setdefault("pbrMetallicRoughness", {})
    pbr["metallicRoughnessTexture"] = {
        "index": len(doc["textures"]) - 1,
        "texCoord": tex_coord,
    }
    pbr["metallicFactor"] = 1.0
    pbr["roughnessFactor"] = 1.0
    return rebuilt


def read_image(blob: bytes) -> Image.Image:
    with Image.open(BytesIO(blob)) as probe:
        return probe.convert("RGB")


def parse_pair(text: str, name: str) -> tuple[float, float]:
    """解析 `lo,hi` 形式的两个浮点数；给出可读的报错而不是让 argparse 抛栈。"""
    parts = [piece.strip() for piece in text.split(",")]
    if len(parts) != 2:
        raise SystemExit(f"--{name} 需要两个数，形如 0.08,0.22，实际是 {text!r}")
    try:
        return float(parts[0]), float(parts[1])
    except ValueError as error:
        raise SystemExit(f"--{name} 不是数字：{text!r}（{error}）") from error


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="生成并接入 metallic-roughness 贴图")
    parser.add_argument("input", help="输入 GLB")
    parser.add_argument("output", help="输出 GLB（不要覆盖输入）")
    parser.add_argument("--map-out", help="把生成的 MR 图另存一份，便于肉眼检查")
    parser.add_argument("--material", type=int, default=0, help="材质索引，默认 0")
    parser.add_argument("--tex-coord", type=int, default=0, help="UV 通道，默认 0")
    parser.add_argument(
        "--hue-center", type=float, default=45.0, help="金色色相中心（度），默认 45"
    )
    parser.add_argument(
        "--hue-half", type=float, default=20.0, help="金色色相容差半宽（度），默认 20"
    )
    parser.add_argument(
        "--sat-range",
        default="0.08,0.22",
        help="饱和度软阈值 lo,hi：低于 lo 完全不算金色，高于 hi 满分。默认 0.08,0.22",
    )
    parser.add_argument(
        "--val-range",
        default="0.05,0.18",
        help="明度软阈值 lo,hi（0–1）。默认 0.05,0.18，压掉暗部噪点",
    )
    parser.add_argument(
        "--gold-metallic", type=float, default=0.95, help="金色处金属度，默认 0.95"
    )
    parser.add_argument(
        "--gold-roughness", type=float, default=0.30, help="金色处粗糙度，默认 0.30"
    )
    parser.add_argument(
        "--base-metallic", type=float, default=0.0, help="非金色处金属度，默认 0"
    )
    parser.add_argument(
        "--base-roughness",
        type=float,
        default=0.85,
        help="非金色处粗糙度，默认 0.85（陶瓷/涂漆件保持哑光）",
    )
    parser.add_argument(
        "--feather", type=int, default=2, help="金属/非金属边界的模糊半径（像素），默认 2"
    )
    parser.add_argument(
        "--mask",
        help="手工涂的金色掩码（灰度 PNG，白色=金色，尺寸必须与贴图一致）；给了就不再自动抠色",
    )
    args = parser.parse_args(argv)

    source = Path(args.input).resolve()
    target = Path(args.output).resolve()
    if source == target:
        raise SystemExit("输出不能覆盖输入：先写到新文件，验收通过再替换")

    doc, binary = glb_io.read_glb(source)
    albedo = read_image(glb_io.image_bytes(doc, binary, 0))

    mr_image, score = build_map(
        albedo,
        hue_center=args.hue_center,
        hue_half=args.hue_half,
        sat_range=parse_pair(args.sat_range, "sat-range"),
        val_range=parse_pair(args.val_range, "val-range"),
        gold_metallic=args.gold_metallic,
        gold_roughness=args.gold_roughness,
        base_metallic=args.base_metallic,
        base_roughness=args.base_roughness,
        feather_px=args.feather,
        mask=load_mask(Path(args.mask).resolve()) if args.mask else None,
    )
    buffer = BytesIO()
    mr_image.save(buffer, format="PNG", optimize=True)
    mr_png = buffer.getvalue()

    rebuilt = attach_to_glb(
        doc, binary, mr_png, material_index=args.material, tex_coord=args.tex_coord
    )
    glb_io.write_glb(target, doc, rebuilt)

    if args.map_out:
        map_path = Path(args.map_out).resolve()
        map_path.parent.mkdir(parents=True, exist_ok=True)
        mr_image.save(map_path)
        print(f"       MR 图 -> {map_path}")

    strong = float((score > 0.6).mean() * 100)
    medium = float(((score > 0.25) & (score <= 0.6)).mean() * 100)
    print(f"[ok  ] {source.name} -> {target}")
    print(
        f"       金色掩码：强 {strong:.2f}% · 过渡 {medium:.2f}% "
        f"（metallic {args.gold_metallic} / roughness {args.gold_roughness}）"
    )
    print(
        f"       非金色：metallic {args.base_metallic} / roughness {args.base_roughness}"
    )
    print(
        f"       文件 {source.stat().st_size / 1024:.0f} KB -> "
        f"{target.stat().st_size / 1024:.0f} KB"
    )
    print("       ⚠️ 金属需要环境反射才看得见：在查看器里打开「环境反射」，否则金属面会发黑")
    return 0


if __name__ == "__main__":
    sys.exit(main())
