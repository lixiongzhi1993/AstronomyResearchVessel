#!/usr/bin/env python
"""把已入包的蜂鸟（`hummingbird_aa_v2.glb`）的**羽毛材质**再提一档光泽，并加 10% 对比度。

只改两张贴图与一个材质块，几何 / 骨骼 / 蒙皮 / 6 段动画 / 法线贴图一律不动：

1. `hummingbird_basecolor`：对比度 **+10%**（绕「已覆盖区域的亮度均值」旋转，
   所以整体亮度基本不动，亮的更亮、暗的更暗、彩色更彩）；
2. `hummingbird_roughness`（其实是 **metallicRoughness** 贴图）：粗糙度再乘 0.70
   （均值 0.407 → 0.294），并把 B 通道（**金属度**）写成 0.12；
3. 材质 `HB_Plumage`：`metallicFactor` 0 → **1.0**、显式 `roughnessFactor = 1.0`，
   让金属度与粗糙度真正由贴图给出（glTF 里最终值 = factor × 贴图通道）。

## 为什么金属度必须写进贴图 B 通道

v2 的 roughness 贴图是**灰度图**（R = G = B = 粗糙度）。若只把 `metallicFactor`
改成 0.12 而不改贴图，最终金属度 = 0.12 × B ≈ 0.12 × 粗糙度：亮面几乎不金属、
暗面更金属 —— 与"羽毛带一点金属反光"正好相反。所以 B 通道必须单独写。

## 为什么用 JPEG 高质量 + 关色度下采样

贴图现在同时承载 **G = 粗糙度、B = 金属度** 两个通道。默认 JPEG 的 4:2:0 会把
色度（B）糊到 2×2 块上，金属度会跟着粗糙度的边缘走，画面上出现"光斑跟着羽枝跑"。
所以编码固定 `subsampling=0`。

## 为什么对比度绕"均值"而不是绕 0.5

本件主体偏暗（覆盖区亮度均值 ≈ 105/255）。绕 0.5 旋转会把整只鸟压暗（用户上一轮的
口径是"不要压暗"），绕均值旋转只放大差异、不改整体明度。

用法：
    python tools/asset/gloss_hummingbird_plumage.py            # 出 v3 交付件
    python tools/asset/gloss_hummingbird_plumage.py --dry-run  # 只报读数，不写文件
"""

from __future__ import annotations

import argparse
import io
import sys
from pathlib import Path

import numpy as np
from PIL import Image

ASSET_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(ASSET_DIR))
# 复用 v1→v2 那支脚本里的 GLB 容器与图片替换（同一个资产的唯一一份 I/O 实现）
import repaint_hummingbird_gorget as gorget  # noqa: E402

REPO_ROOT = Path(__file__).resolve().parents[2]
SRC_GLB = REPO_ROOT / "app/src/main/assets/companion/hummingbird_aa_v2.glb"
OUT_GLB = REPO_ROOT / "app/src/main/assets/companion/hummingbird_aa_v3.glb"
DEBUG_DIR = REPO_ROOT / "tools/asset/out/hummingbird_aa_build"

#: 对比度放大倍数：+10% 是用户口径（2026-12-09）"颜色对比度也增加10%"。
CONTRAST_GAIN = 1.10

#: 粗糙度再乘的系数。0.70 把均值 0.407 压到 0.294（p50 0.525 → 0.368）：
#: 能看出"油亮"，但离塑料 / 镜面还远（低于 ~0.15 就会在掠射角爆成一片白）。
ROUGHNESS_SCALE = 0.70

#: 粗糙度下限。低于它 GGX 的 α 太小，单个像素的高光会亮到过曝。
ROUGHNESS_FLOOR = 0.05

#: 金属度（0–1）。0.12 是"带一点点金属反光"的量级：
#: 漫反射掉 12%（肉眼看不出变暗），高光被固有色染色（红喉的反光偏红，而不是白点）。
METALLIC_VALUE = 0.12

LUMA = np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)


def load_texture(glb: gorget.Glb, keyword: str) -> tuple[int, Image.Image]:
    """按图片名关键词取 (bufferView 下标, PIL 图)。"""
    view_index, _image, picture = gorget.image_of(glb, keyword)
    return view_index, picture


def covered_mask(glb: gorget.Glb, width: int, height: int) -> np.ndarray:
    """本件 UV 在贴图上的覆盖区域（只统计真正被采样的像素）。

    贴图未使用的区域是纯黑，直接统计会把"均值"拉低十几个灰阶，
    于是对比度的旋转轴偏低、整只鸟被提亮 —— 必须只在覆盖区内统计。
    """
    surface = gorget.rasterize_uv_space(glb, "Hummingbird_Body_Mesh", width, height)
    return surface["coverage"]


def raise_contrast(
    albedo: Image.Image, mask: np.ndarray, gain: float
) -> tuple[Image.Image, dict[str, float]]:
    """对比度绕「覆盖区亮度均值」放大 `gain` 倍（sRGB 空间，逐通道，保色相）。"""
    rgb = np.asarray(albedo).astype(np.float32)
    luminance = rgb @ LUMA
    pivot = float(luminance[mask].mean()) if mask.any() else 128.0
    adjusted = pivot + (rgb - pivot) * gain
    adjusted = np.clip(adjusted, 0.0, 255.0)
    after = adjusted @ LUMA
    stats = {
        "pivot": pivot,
        "mean_before": float(luminance[mask].mean()),
        "mean_after": float(after[mask].mean()),
        "std_before": float(luminance[mask].std()),
        "std_after": float(after[mask].std()),
        "chroma_before": float((rgb[..., 0] - rgb[..., 1])[mask].mean()),
        "chroma_after": float((adjusted[..., 0] - adjusted[..., 1])[mask].mean()),
        "clipped_ratio": float((adjusted >= 254.5).all(axis=2)[mask].mean()),
    }
    return Image.fromarray(adjusted.astype(np.uint8)), stats


def rebuild_metallic_roughness(
    roughness: Image.Image, scale: float, metallic: float
) -> tuple[Image.Image, dict[str, float]]:
    """把灰度"粗糙度图"重建为真正的 metallicRoughness 贴图（G = 粗糙度、B = 金属度）。"""
    gray = np.asarray(roughness.convert("L")).astype(np.float32) / 255.0
    scaled = np.clip(gray * scale, ROUGHNESS_FLOOR, 1.0)
    height, width = scaled.shape
    out = np.zeros((height, width, 3), dtype=np.uint8)
    out[..., 0] = 255  # R = 遮蔽（本材质没有 occlusionTexture，写满即可）
    out[..., 1] = np.clip(scaled * 255.0, 1.0, 255.0).astype(np.uint8)
    out[..., 2] = int(round(metallic * 255.0))
    stats = {
        "roughness_mean_before": float(gray.mean()),
        "roughness_mean_after": float(scaled.mean()),
        "roughness_p50_before": float(np.percentile(gray, 50)),
        "roughness_p50_after": float(np.percentile(scaled, 50)),
    }
    return Image.fromarray(out), stats


def apply_material_factors(glb: gorget.Glb) -> None:
    """让金属度 / 粗糙度真正由贴图给出（glTF：最终值 = factor × 贴图通道）。"""
    for material in glb.json["materials"]:
        if material.get("name") != "HB_Plumage":
            continue
        pbr = material.setdefault("pbrMetallicRoughness", {})
        pbr["metallicFactor"] = 1.0
        pbr["roughnessFactor"] = 1.0


def encode(picture: Image.Image, quality: int) -> bytes:
    """JPEG 编码：固定 4:4:4，避免色度（金属度在 B 通道）被下采样糊掉。"""
    buffer = io.BytesIO()
    picture.convert("RGB").save(buffer, format="JPEG", quality=quality, optimize=True, subsampling=0)
    return buffer.getvalue()


def main() -> int:
    """跑完贴图与材质改写，写 v3 交付件。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dry-run", action="store_true", help="只打印读数，不写交付件")
    parser.add_argument("--out", default=str(OUT_GLB), help="产物路径（默认写 v3 交付件）")
    parser.add_argument("--roughness-scale", type=float, default=ROUGHNESS_SCALE, help="粗糙度乘数")
    parser.add_argument("--metallic", type=float, default=METALLIC_VALUE, help="金属度（0–1）")
    parser.add_argument("--contrast", type=float, default=CONTRAST_GAIN, help="对比度倍数（1.10 = +10%）")
    args = parser.parse_args()

    glb = gorget.Glb.load(SRC_GLB)
    base_view, albedo = load_texture(glb, "basecolor")
    rough_view, roughness = load_texture(glb, "roughness")
    print(f"源件 {SRC_GLB.relative_to(REPO_ROOT)}  basecolor {albedo.size}  roughness {roughness.size}")

    width, height = albedo.size
    mask = covered_mask(glb, width, height)
    print(f"UV 覆盖 {int(mask.sum())} 像素（{mask.mean() * 100:.1f}% 的贴图）")

    contrasted, contrast_stats = raise_contrast(albedo, mask, args.contrast)
    metallic_roughness, roughness_stats = rebuild_metallic_roughness(
        roughness, args.roughness_scale, args.metallic
    )

    print(
        "对比度：旋转轴 {pivot:.1f}  亮度均值 {mean_before:.1f}→{mean_after:.1f}  "
        "亮度标准差 {std_before:.2f}→{std_after:.2f}（+{std_gain:.1f}%）  "
        "R−G {chroma_before:.2f}→{chroma_after:.2f}  过曝像素 {clipped:.3f}%".format(
            **contrast_stats,
            std_gain=(contrast_stats["std_after"] / max(contrast_stats["std_before"], 1e-6) - 1.0) * 100.0,
            clipped=contrast_stats["clipped_ratio"] * 100.0,
        )
    )
    print(
        "粗糙度：均值 {roughness_mean_before:.3f}→{roughness_mean_after:.3f}  "
        "p50 {roughness_p50_before:.3f}→{roughness_p50_after:.3f}  金属度 {metal:.2f}".format(
            **roughness_stats, metal=args.metallic
        )
    )

    DEBUG_DIR.mkdir(parents=True, exist_ok=True)
    contrasted.save(DEBUG_DIR / "basecolor_v3.jpg", quality=92)
    metallic_roughness.save(DEBUG_DIR / "metallic_roughness_v3.png")

    if args.dry_run:
        print("dry-run：不写交付件")
        return 0

    output = gorget.Glb.load(SRC_GLB)
    gorget.replace_images(
        output,
        {
            base_view: encode(contrasted, 90),
            rough_view: encode(metallic_roughness, 94),
        },
    )
    apply_material_factors(output)
    out_path = Path(args.out)
    output.save(out_path)
    print(f"产物 {out_path}（{out_path.stat().st_size / 1048576:.2f} MB）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
