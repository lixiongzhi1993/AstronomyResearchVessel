"""Sharpen a cockpit albedo and give it a real metallic-roughness map.

Why this exists
---------------
Tripo output carries a single photo-derived albedo plus a hard-coded
``metallicFactor = 0`` / ``roughnessFactor = 0.9``. Under PBR that means "matte
plastic, no specular" — measured on the three cockpit assets (2026-11-27):
Laplacian variance 0.005–0.014 and mean saturation 1–3 %, i.e. grey and soft.
Re-generating the models would cost credits and would not fix the material
factors at all, so the fix is local:

1. **Chroma denoise** — the reference photos carried colour noise that reads as
   "dirty / old" once the texture is stretched over a 20 cm object.
2. **CLAHE on luma** — restores panel-to-panel separation without a global
   brightness shift (a global curve would blow out the highlights).
3. **Unsharp mask** — the only step that adds high-frequency energy, which is
   what "blurry" actually measures.
4. **Saturation restore** — earlier regrades crushed chroma to near-greyscale;
   this pulls it back to a target so brushed metal still reads as metal.
5. **Metallic-roughness map** — bright pixels become polished metal, dark
   pixels stay rough rubber/plastic. ``metallicFactor`` / ``roughnessFactor``
   must be 1.0 afterwards because glTF multiplies factor x texture.

No metric here decides whether the result "looks good"; it only proves the
operations ran in the intended direction. Human review still needs the renders.

Usage:
    python tools/cockpit/enhance_cockpit_asset.py <in.glb> <out.glb> \
        --profile console [--report out.json] [--map-out mr.png]
"""

from __future__ import annotations

import argparse
import json
import pathlib
import sys

import numpy as np
from PIL import Image, ImageFilter

TOOL_DIR = pathlib.Path(__file__).resolve().parent
TRIPO_DIR = TOOL_DIR.parent / "tripo3d"
sys.path.insert(0, str(TRIPO_DIR))

import glb_io  # noqa: E402

# Per-asset tuning. Values are deliberately conservative: a too-strong
# unsharp mask on a 1024 texture produces white halos along panel edges, and a
# too-high saturation turns gunmetal into copper.
PROFILES = {
    # Brushed silver body: the console is the one asset the user asked to be
    # "glossy", so it gets the lowest roughness. Metallic stays moderate on
    # purpose: whether the runtime supplies an environment map is unverified,
    # and a high metallic factor without IBL renders as near-black.
    "console": {
        "saturation": 0.13,
        "sharpen_amount": 1.35,
        "sharpen_radius": 1.3,
        "clahe_clip": 2.0,
        "denoise": 3,
        "metal_dark": 0.10,
        "metal_bright": 0.45,
        "roughness_dark": 0.55,
        "roughness_bright": 0.22,
        "luma_low": 0.12,
        "luma_high": 0.72,
    },
    # Dark gunmetal hardware: keep the metallic split narrower and the
    # roughness floor higher so the grips do not turn into mirrors.
    "hardware": {
        "saturation": 0.09,
        "sharpen_amount": 1.30,
        "sharpen_radius": 1.2,
        "clahe_clip": 1.8,
        "denoise": 3,
        "metal_dark": 0.08,
        "metal_bright": 0.38,
        "roughness_dark": 0.62,
        "roughness_bright": 0.28,
        "luma_low": 0.10,
        "luma_high": 0.70,
    },
}

LUMA = np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)


def smoothstep(edge0: float, edge1: float, x: np.ndarray) -> np.ndarray:
    """C1 ramp from 0 at ``edge0`` to 1 at ``edge1``, clamped outside."""
    t = np.clip((x - edge0) / max(edge1 - edge0, 1e-6), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def denoise_chroma(rgb: np.ndarray, radius: int) -> np.ndarray:
    """Median-filter the chroma channels only, leaving luma untouched.

    Filtering luma would soften exactly the panel edges the next step is about
    to sharpen, so only the two colour-difference channels get touched.
    """
    if radius <= 1:
        return rgb
    ycc = np.empty_like(rgb)
    ycc[..., 0] = rgb @ LUMA
    ycc[..., 1] = 0.5 * (rgb[..., 2] - ycc[..., 0])  # Cb
    ycc[..., 2] = 0.5 * (rgb[..., 0] - ycc[..., 0])  # Cr
    for channel in (1, 2):
        plane = Image.fromarray(np.clip((ycc[..., channel] + 0.5) * 255, 0, 255).astype(np.uint8))
        plane = plane.filter(ImageFilter.MedianFilter(size=radius))
        ycc[..., channel] = np.asarray(plane, dtype=np.float32) / 255.0 - 0.5
    out = np.empty_like(rgb)
    out[..., 0] = ycc[..., 0] + 1.402 * ycc[..., 2]
    out[..., 2] = ycc[..., 0] + 1.772 * ycc[..., 1]
    out[..., 1] = (ycc[..., 0] - 0.299 * out[..., 0] - 0.114 * out[..., 2]) / 0.587
    return np.clip(out, 0.0, 1.0)


def clahe_luma(rgb: np.ndarray, clip: float) -> np.ndarray:
    """Apply CLAHE to luma, then rescale RGB to the new luma.

    Rescaling instead of replacing the channels keeps the hue of every pixel,
    so dark rubber stays dark and bright metal stays bright.
    """
    luma = rgb @ LUMA
    try:
        import cv2
    except ImportError:
        return rgb
    tiles = cv2.createCLAHE(clipLimit=clip, tileGridSize=(8, 8))
    enhanced = tiles.apply(np.clip(luma * 255.0, 0, 255).astype(np.uint8)).astype(np.float32) / 255.0
    scale = np.where(luma > 1e-4, enhanced / np.maximum(luma, 1e-4), 1.0)[..., None]
    # Blend halfway: full CLAHE reads as HDR-crunchy on a PBR albedo.
    return np.clip(rgb * (1.0 + (scale - 1.0) * 0.6), 0.0, 1.0)


def unsharp(rgb: np.ndarray, radius: float, amount: float) -> np.ndarray:
    """Unsharp mask on luma with a threshold so flat areas stay clean."""
    luma = rgb @ LUMA
    blurred = np.asarray(
        Image.fromarray(np.clip(luma * 255, 0, 255).astype(np.uint8)).filter(
            ImageFilter.GaussianBlur(radius=radius)
        ),
        dtype=np.float32,
    ) / 255.0
    detail = luma - blurred
    # Ignore |detail| below 2/255: that is JPEG noise, not structure.
    detail = np.where(np.abs(detail) < 2.0 / 255.0, 0.0, detail)
    new_luma = np.clip(luma + detail * amount, 0.0, 1.0)
    scale = np.where(luma > 1e-4, new_luma / np.maximum(luma, 1e-4), 1.0)[..., None]
    return np.clip(rgb * scale, 0.0, 1.0)


def restore_saturation(rgb: np.ndarray, target: float) -> np.ndarray:
    """Scale chroma so mean HSV saturation lands on ``target``."""
    maximum = rgb.max(axis=2)
    minimum = rgb.min(axis=2)
    saturation = float(np.mean(np.where(maximum > 1e-6, (maximum - minimum) / np.maximum(maximum, 1e-6), 0.0)))
    if saturation < 1e-4:
        return rgb
    gain = float(np.clip(target / saturation, 0.6, 4.0))
    grey = (rgb @ LUMA)[..., None]
    return np.clip(grey + (rgb - grey) * gain, 0.0, 1.0)


def build_metallic_roughness(rgb: np.ndarray, profile: dict, size: int) -> Image.Image:
    """Derive an MR map from albedo luma (bright = metal, dark = rubber).

    glTF wants R unused, G = roughness, B = metallic. Both factors are set to
    1.0 by the caller, so the map is the single source of truth. The map is
    written at ``size`` (default 512): roughness varies slowly across a panel,
    and a 1024 PNG costs ~600 KB for detail the eye cannot resolve.
    """
    luma = rgb @ LUMA
    metal_mix = smoothstep(profile["luma_low"], profile["luma_high"], luma)
    metallic = profile["metal_dark"] + (profile["metal_bright"] - profile["metal_dark"]) * metal_mix
    roughness = profile["roughness_dark"] + (
        profile["roughness_bright"] - profile["roughness_dark"]
    ) * metal_mix
    height, width = luma.shape
    channels = np.zeros((height, width, 3), dtype=np.uint8)
    channels[..., 0] = 255
    channels[..., 1] = np.clip(roughness * 255.0, 0, 255).astype(np.uint8)
    channels[..., 2] = np.clip(metallic * 255.0, 0, 255).astype(np.uint8)
    image = Image.fromarray(channels, mode="RGB")
    if size and size != width:
        image = image.resize((size, size), Image.LANCZOS)
    return image


def attach_map(doc: dict, binary: bytes, albedo_jpeg: bytes, mr_png: bytes | None) -> bytes:
    """Replace the albedo bytes and optionally attach a generated MR map.

    ``mr_png=None`` means "the asset already carries its own MR map" (Tripo's
    ``models/texture`` output does): only the albedo is swapped, and the
    existing ``metallicRoughnessTexture`` keeps pointing at Tripo's map. That
    matters for file size — appending a second map would leave the original one
    in the BIN with no reference, i.e. dead weight of ~0.5 MB per asset.
    """
    albedo_view = doc["images"][0]["bufferView"]
    if mr_png is None:
        rebuilt, _ = glb_io.rebuild_bin(doc, binary, replaced={albedo_view: albedo_jpeg})
        return rebuilt

    rebuilt, appended = glb_io.rebuild_bin(
        doc, binary, replaced={albedo_view: albedo_jpeg}, appended=[mr_png]
    )
    doc["images"].append({"mimeType": "image/png", "bufferView": appended[0]})
    sampler = doc["textures"][0].get("sampler") if doc["textures"] else None
    entry: dict = {"source": len(doc["images"]) - 1}
    if sampler is not None:
        entry["sampler"] = sampler
    doc["textures"].append(entry)
    pbr = doc["materials"][0].setdefault("pbrMetallicRoughness", {})
    pbr["metallicRoughnessTexture"] = {"index": len(doc["textures"]) - 1, "texCoord": 0}
    pbr["metallicFactor"] = 1.0
    pbr["roughnessFactor"] = 1.0
    doc["materials"][0]["pbrMetallicRoughness"] = pbr
    return rebuilt


def measure(rgb: np.ndarray) -> dict:
    """Same descriptors as ``tex_stats.py`` so before/after stay comparable."""
    luma = rgb @ LUMA
    response = (
        -4 * luma
        + np.roll(luma, 1, 0)
        + np.roll(luma, -1, 0)
        + np.roll(luma, 1, 1)
        + np.roll(luma, -1, 1)
    )[1:-1, 1:-1]
    maximum = rgb.max(axis=2)
    minimum = rgb.min(axis=2)
    saturation = np.where(maximum > 1e-6, (maximum - minimum) / np.maximum(maximum, 1e-6), 0.0)
    return {
        "laplacian_var": float(response.var()),
        "luma_std": float(luma.std()),
        "luma_mean": float(luma.mean()),
        "saturation_mean": float(saturation.mean()),
    }


def main() -> int:
    """Enhance one cockpit GLB and write the result to a new path."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input")
    parser.add_argument("output")
    parser.add_argument("--profile", choices=sorted(PROFILES), default="hardware")
    parser.add_argument("--report")
    parser.add_argument("--map-out")
    parser.add_argument("--albedo-out")
    parser.add_argument(
        "--resize",
        type=int,
        default=0,
        help="增强前先把 albedo Lanczos 缩到这个边长（0=不缩）；8192² 的 Tripo extreme 输出必须缩",
    )
    parser.add_argument(
        "--keep-mr",
        action="store_true",
        help="保留资产自带的 metallic-roughness 贴图（Tripo models/texture 的输出有），只增强 albedo",
    )
    parser.add_argument(
        "--sharpen",
        type=float,
        default=None,
        help="覆盖 profile 的 unsharp 强度；Tripo 8k 贴图缩到 2k 后偏软，可单独加",
    )
    parser.add_argument(
        "--sharpen-radius",
        type=float,
        default=None,
        help="覆盖 profile 的 unsharp 半径（像素）",
    )
    parser.add_argument(
        "--mr-size",
        type=int,
        default=512,
        help="MR 贴图边长，默认 512（roughness 变化缓慢，1024 PNG 约 600 KB 不值）",
    )
    args = parser.parse_args()

    profile = dict(PROFILES[args.profile])
    if args.sharpen is not None:
        profile["sharpen_amount"] = args.sharpen
    if args.sharpen_radius is not None:
        profile["sharpen_radius"] = args.sharpen_radius
    source = pathlib.Path(args.input).resolve()
    target = pathlib.Path(args.output).resolve()
    if source == target:
        raise SystemExit("输出不能覆盖输入：先写新文件，验收通过再替换")

    doc, binary = glb_io.read_glb(source)
    albedo = Image.open(__import__("io").BytesIO(glb_io.image_bytes(doc, binary, 0))).convert("RGB")
    if args.resize and albedo.width > args.resize:
        # 先缩再锐化：在 8192² 上跑 unsharp 既慢又没有收益，缩到目标尺寸后再做
        # 高频补偿，才能把「缩小丢掉的那部分对比」补回来。
        albedo = albedo.resize((args.resize, args.resize), Image.LANCZOS)
    before = measure(np.asarray(albedo).astype(np.float32) / 255.0)

    rgb = np.asarray(albedo).astype(np.float32) / 255.0
    rgb = denoise_chroma(rgb, profile["denoise"])
    rgb = clahe_luma(rgb, profile["clahe_clip"])
    rgb = unsharp(rgb, profile["sharpen_radius"], profile["sharpen_amount"])
    rgb = restore_saturation(rgb, profile["saturation"])
    after = measure(rgb)

    albedo_image = Image.fromarray((np.clip(rgb, 0, 1) * 255 + 0.5).astype(np.uint8))
    buffer = __import__("io").BytesIO()
    albedo_image.save(buffer, format="JPEG", quality=94, subsampling=1)
    albedo_jpeg = buffer.getvalue()

    native_mr = "metallicRoughnessTexture" in doc["materials"][0].get("pbrMetallicRoughness", {})
    keep_native = args.keep_mr and native_mr
    # 保留原生 MR 时不生成也不写盘：8192² 的 albedo 已在前面缩过，MR 那张是
    # Tripo 按 PBR 语义画出来的，比从亮度反推更准，重建只会白花 0.5 MB。
    mr_image = None
    mr_bytes = b""
    if not keep_native:
        mr_image = build_metallic_roughness(np.clip(rgb, 0, 1), profile, args.mr_size)
        mr_buffer = __import__("io").BytesIO()
        mr_image.save(mr_buffer, format="PNG", optimize=True)
        mr_bytes = mr_buffer.getvalue()

    rebuilt = attach_map(doc, binary, albedo_jpeg, None if keep_native else mr_bytes)
    target.parent.mkdir(parents=True, exist_ok=True)
    glb_io.write_glb(target, doc, rebuilt)

    if args.map_out and mr_image is not None:
        pathlib.Path(args.map_out).parent.mkdir(parents=True, exist_ok=True)
        mr_image.save(args.map_out)
    if args.albedo_out:
        pathlib.Path(args.albedo_out).parent.mkdir(parents=True, exist_ok=True)
        albedo_image.save(args.albedo_out, quality=94, subsampling=1)

    report = {
        "input": str(source),
        "output": str(target),
        "profile": args.profile,
        "mr_source": "native" if keep_native else "generated",
        "before": before,
        "after": after,
        "sharpness_gain": after["laplacian_var"] / max(before["laplacian_var"], 1e-9),
        "albedo_bytes": len(albedo_jpeg),
        "mr_bytes": len(mr_bytes),
    }
    if args.report:
        pathlib.Path(args.report).parent.mkdir(parents=True, exist_ok=True)
        pathlib.Path(args.report).write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")

    print(f"{source.name} -> {target.name}")
    print(
        f"  sharpness {before['laplacian_var']:.4f} -> {after['laplacian_var']:.4f} "
        f"(x{report['sharpness_gain']:.2f})"
    )
    print(
        f"  saturation {before['saturation_mean']:.4f} -> {after['saturation_mean']:.4f}, "
        f"luma_std {before['luma_std']:.4f} -> {after['luma_std']:.4f}"
    )
    print(
        f"  metallic {profile['metal_dark']:.2f}..{profile['metal_bright']:.2f}, "
        f"roughness {profile['roughness_bright']:.2f}..{profile['roughness_dark']:.2f}",
        "(未使用：保留原生 MR)" if keep_native else "",
    )
    print(
        f"  albedo {len(albedo_jpeg) // 1024} KB, "
        f"MR {'保留原生' if keep_native else str(len(mr_bytes) // 1024) + ' KB'}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
