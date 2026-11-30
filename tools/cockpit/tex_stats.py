"""Measure albedo quality of a cockpit GLB: sharpness, contrast, saturation, tint.

The numbers exist to replace "看起来模糊 / 陈旧" with something comparable across
versions. They are diagnostic only: no metric decides whether a texture "looks
good", but the ratios do tell whether a change actually added high-frequency
detail or just moved brightness around.

Usage:
    python tools/cockpit/tex_stats.py <model.glb> [<model.glb> ...]
"""

from __future__ import annotations

import pathlib
import struct
import sys

import numpy as np
from PIL import Image


def read_texture(glb_path: pathlib.Path) -> tuple[Image.Image, dict, int]:
    """Return the albedo (image 0) plus its material and the image count.

    Tripo writes exactly one image; after ``enhance_cockpit_asset.py`` there are
    two (albedo + metallic-roughness). Measuring image 0 keeps the numbers
    comparable across versions.
    """
    import io
    import json

    data = glb_path.read_bytes()
    chunk_length = struct.unpack("<I", data[12:16])[0]
    document = json.loads(data[20 : 20 + chunk_length].decode("utf-8").rstrip())
    images = document.get("images", [])
    if not images:
        raise SystemExit(f"{glb_path.name}: no embedded image")
    view = document["bufferViews"][images[0]["bufferView"]]
    binary_start = 20 + chunk_length + 8
    start = binary_start + view.get("byteOffset", 0)
    payload = data[start : start + view["byteLength"]]
    material = document["materials"][0]
    return Image.open(io.BytesIO(payload)).convert("RGB"), material, len(images)


def stats(image: Image.Image) -> dict:
    """Compute sharpness / contrast / saturation / tint descriptors."""
    array = np.asarray(image).astype(np.float32) / 255.0
    luma = array @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    # Laplacian variance: standard focus measure, comparable only at equal size.
    kernel_response = (
        -4 * luma
        + np.roll(luma, 1, 0)
        + np.roll(luma, -1, 0)
        + np.roll(luma, 1, 1)
        + np.roll(luma, -1, 1)
    )
    response = kernel_response[1:-1, 1:-1]
    maximum = array.max(axis=2)
    minimum = array.min(axis=2)
    saturation = np.where(maximum > 0, (maximum - minimum) / np.maximum(maximum, 1e-6), 0)
    return {
        "size": image.size,
        "laplacian_var": float(response.var()),
        "luma_std": float(luma.std()),
        "luma_p05": float(np.percentile(luma, 5)),
        "luma_p95": float(np.percentile(luma, 95)),
        "saturation_mean": float(saturation.mean()),
        "tint_rb": float(array[..., 0].mean() - array[..., 2].mean()),
    }


def main() -> int:
    """Print stats for every GLB given on the command line."""
    for raw in sys.argv[1:]:
        path = pathlib.Path(raw)
        try:
            image, material, image_count = read_texture(path)
        except (KeyError, struct.error) as error:
            print(f"{path.name}: unreadable ({error})")
            continue
        result = stats(image)
        pbr = material.get("pbrMetallicRoughness", {})
        roughness_map = "yes" if "metallicRoughnessTexture" in pbr else "no"
        print(
            f"\n{path.name}  albedo {result['size'][0]}x{result['size'][1]}  "
            f"images={image_count}  mrMap={roughness_map}  "
            f"metallic={pbr.get('metallicFactor')} roughness={pbr.get('roughnessFactor')}"
        )
        for key in (
            "laplacian_var",
            "luma_std",
            "luma_p05",
            "luma_p95",
            "saturation_mean",
            "tint_rb",
        ):
            print(f"  {key:16} {result[key]:.4f}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
