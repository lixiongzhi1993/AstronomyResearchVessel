"""Split a multi-object product photo into separate padded square references.

Product photos that show a HOTAS pair on one white sheet are useless as
image-to-model input (Tripo would fuse the two objects). This helper finds the
vertical white gutters between objects, crops each object, and re-centres it on
a square white canvas with a fixed margin.

Usage:
    python tools/cockpit/split_objects.py <input> <out_dir> <name1> [name2 ...] \
        [--size 1024] [--margin 0.08] [--threshold 26]
"""

from __future__ import annotations

import argparse
import pathlib

import numpy as np
from PIL import Image


def object_mask(image: Image.Image, threshold: int) -> np.ndarray:
    """Boolean per-pixel mask of "not background" (background is near white)."""
    array = np.asarray(image.convert("RGB")).astype(np.int16)
    return (255 - array.min(axis=2)) > threshold


def split_columns(mask: np.ndarray, gap_ratio: float = 0.01) -> list[tuple[int, int]]:
    """Return inclusive column ranges of the object clusters, left to right.

    Consecutive occupied columns form a cluster; a run of empty columns longer
    than ``gap_ratio * width`` ends the current cluster. Wide gaps are what
    separate two devices in a pair photo.
    """
    width = mask.shape[1]
    occupied = mask.any(axis=0)
    min_gap = max(2, int(width * gap_ratio))
    ranges: list[tuple[int, int]] = []
    start: int | None = None
    empty_run = 0
    for column, filled in enumerate(occupied):
        if filled:
            if start is None:
                start = column
            empty_run = 0
        else:
            if start is not None:
                empty_run += 1
                if empty_run >= min_gap:
                    ranges.append((start, column - empty_run))
                    start = None
                    empty_run = 0
    if start is not None:
        ranges.append((start, width - 1))
    # Drop slivers that are probably noise (thin logo lines etc.).
    return [(left, right) for left, right in ranges if right - left + 1 > width * 0.05]


def main() -> int:
    """Crop each detected object onto its own square canvas."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input")
    parser.add_argument("out_dir")
    parser.add_argument("names", nargs="+")
    parser.add_argument("--size", type=int, default=1024)
    parser.add_argument("--margin", type=float, default=0.08)
    parser.add_argument("--threshold", type=int, default=26)
    args = parser.parse_args()

    source = Image.open(args.input)
    mask = object_mask(source, args.threshold)
    ranges = split_columns(mask)
    print(f"detected {len(ranges)} object clusters: {ranges}")
    if len(ranges) != len(args.names):
        raise SystemExit(
            f"expected {len(args.names)} clusters, found {len(ranges)}; "
            "adjust --threshold / --gap or crop manually"
        )

    out_dir = pathlib.Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    rgb = source.convert("RGB")
    for (left, right), name in zip(ranges, args.names):
        rows = np.where(mask[:, left : right + 1].any(axis=1))[0]
        top, bottom = int(rows[0]), int(rows[-1])
        crop = rgb.crop((left, top, right + 1, bottom + 1))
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
        target = out_dir / f"{name}.png"
        canvas.save(target)
        print(
            f"+ {target} from x={left}-{right} y={top}-{bottom} "
            f"({crop.width}x{crop.height} -> {resized.width}x{resized.height})"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
