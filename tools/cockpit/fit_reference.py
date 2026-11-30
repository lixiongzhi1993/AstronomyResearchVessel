"""Normalise one product photo into a Tripo-ready square reference.

Tripo3D image-to-model works best with a single object, plain background and a
little breathing room: it auto-crops generously and a tight frame can clip the
grip. This helper trims the white surround, then re-centres the object on a
square white canvas with a fixed margin.

Usage:
    python tools/cockpit/fit_reference.py <input> <output.png> [--size 1024]
"""

from __future__ import annotations

import argparse

import numpy as np
from PIL import Image


def main() -> int:
    """Trim, centre and pad one reference photo."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input")
    parser.add_argument("output")
    parser.add_argument("--size", type=int, default=1024)
    parser.add_argument("--margin", type=float, default=0.09)
    parser.add_argument("--threshold", type=int, default=22)
    args = parser.parse_args()

    image = Image.open(args.input).convert("RGB")
    array = np.asarray(image).astype(np.int16)
    mask = (255 - array.min(axis=2)) > args.threshold
    rows = np.where(mask.any(axis=1))[0]
    columns = np.where(mask.any(axis=0))[0]
    if not len(rows) or not len(columns):
        raise SystemExit("no object found; check --threshold")
    crop = image.crop(
        (int(columns[0]), int(rows[0]), int(columns[-1]) + 1, int(rows[-1]) + 1)
    )

    inner = int(args.size * (1 - 2 * args.margin))
    scale = min(inner / crop.width, inner / crop.height)
    resized = crop.resize(
        (max(1, round(crop.width * scale)), max(1, round(crop.height * scale))),
        Image.LANCZOS,
    )
    canvas = Image.new("RGB", (args.size, args.size), (255, 255, 255))
    canvas.paste(
        resized,
        ((args.size - resized.width) // 2, (args.size - resized.height) // 2),
    )
    canvas.save(args.output)
    print(
        f"{args.output}: crop {crop.width}x{crop.height} -> "
        f"{resized.width}x{resized.height} on {args.size}² canvas"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
