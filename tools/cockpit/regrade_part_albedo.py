"""Downscale + regrade a Tripo albedo for the cockpit hardware set.

The generated cockpit parts share one look: brushed graphite metal with silver
edges. Tripo's albedo is photo-derived, so it is usually too warm, too
saturated and too contrasty next to the silver console. This script does three
mechanical steps (no artistic retouching):

1. Lanczos resize to 1024x1024 (mobile texture budget).
2. Normalise the median luminance to a target value.
3. Pull saturation down by a fixed factor so both parts read as one material.

Usage:
    python tools/cockpit/regrade_part_albedo.py <in.jpg> <out.jpg> \
        [--size 1024] [--value 0.42] [--saturation 0.55]
"""

from __future__ import annotations

import argparse

import numpy as np
from PIL import Image


def main() -> int:
    """Apply resize + value + saturation changes and save a high-quality JPEG."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source")
    parser.add_argument("target")
    parser.add_argument("--size", type=int, default=1024)
    parser.add_argument("--value", type=float, default=0.42)
    parser.add_argument("--saturation", type=float, default=0.55)
    parser.add_argument("--quality", type=int, default=92)
    args = parser.parse_args()

    image = Image.open(args.source).convert("RGB")
    image = image.resize((args.size, args.size), Image.LANCZOS)
    array = np.asarray(image).astype(np.float32) / 255.0

    # 1) Value normalisation: match the median luma to the target so both parts
    #    start from the same brightness (photo lighting baked into the albedo
    #    differs per source image).
    luma = array @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    median = float(np.median(luma))
    gain = args.value / max(median, 1e-3)
    gain = float(np.clip(gain, 0.5, 3.0))
    array = np.clip(array * gain, 0.0, 1.0)

    # 2) Saturation: luma-preserving blend toward grey.
    grey = (array @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32))[..., None]
    array = np.clip(grey + (array - grey) * args.saturation, 0.0, 1.0)

    out = Image.fromarray((array * 255.0 + 0.5).astype(np.uint8))
    out.save(args.target, quality=args.quality, subsampling=1)
    print(
        f"{args.target}: {args.size}² median_luma {median:.3f} -> {args.value:.3f} "
        f"(gain {gain:.2f}), saturation x{args.saturation:.2f}, "
        f"{out.size[0]}x{out.size[1]}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
