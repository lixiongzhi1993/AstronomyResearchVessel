"""Print cheap numeric + ASCII summaries of candidate reference photos.

The reference photos are only intermediate input for Tripo3D, so this helper
does just enough to answer: is there ONE object, is the background plain, where
is it, and what silhouette does it have (ASCII 60x30).
"""

from __future__ import annotations

import pathlib
import sys

import numpy as np
from PIL import Image


def describe(path: pathlib.Path) -> None:
    """Print border colour stats, object bbox and an ASCII silhouette."""
    raw = Image.open(path)
    if raw.mode in {"RGBA", "LA", "P"}:
        raw = raw.convert("RGBA")
        canvas = Image.new("RGBA", raw.size, (255, 255, 255, 255))
        canvas.alpha_composite(raw)
        image = canvas.convert("RGB")
    else:
        image = raw.convert("RGB")
    width, height = image.size
    array = np.asarray(image).astype(np.int16)
    border = np.concatenate(
        [array[0], array[-1], array[:, 0], array[:, -1]]
    )
    background = np.median(border, axis=0)
    spread = float(np.percentile(np.abs(border - background).max(axis=1), 90))
    distance = np.abs(array - background).max(axis=2)
    mask = distance > max(30.0, spread * 2)

    rows = np.where(mask.any(axis=1))[0]
    cols = np.where(mask.any(axis=0))[0]
    coverage = mask.mean()
    print(f"\n{path.name}  {width}x{height}")
    print(
        f"  border median rgb={background.tolist()} spread90={spread:.1f} "
        f"object_px={coverage*100:.1f}%"
    )
    if len(rows) and len(cols):
        top, bottom, left, right = rows[0], rows[-1], cols[0], cols[-1]
        print(
            f"  bbox x={left}-{right} y={top}-{bottom} "
            f"({(right-left+1)/width*100:.0f}% x {(bottom-top+1)/height*100:.0f}%)"
        )
    else:
        print("  bbox empty")
        return

    # 60x24 ASCII silhouette, '#' = object.
    grid_w, grid_h = 60, 24
    cell_w = max(1, width // grid_w)
    cell_h = max(1, height // grid_h)
    art = []
    for gy in range(grid_h):
        line = []
        for gx in range(grid_w):
            block = mask[
                gy * cell_h : min(height, (gy + 1) * cell_h),
                gx * cell_w : min(width, (gx + 1) * cell_w),
            ]
            line.append("#" if block.size and block.mean() > 0.35 else ".")
        art.append("".join(line))
    print("\n".join("  " + row for row in art))


def main() -> int:
    """Describe every path given on the command line."""
    for raw in sys.argv[1:]:
        describe(pathlib.Path(raw))
    return 0


if __name__ == "__main__":
    sys.exit(main())
