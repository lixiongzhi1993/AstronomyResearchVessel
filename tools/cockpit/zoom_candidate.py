"""Zoom one region of the candidate sheet so material differences are judgeable.

The four-column sheet is only 430 px per cell; at that size "matte plastic" and
"metal" differ by a few levels of grey. Cropping a 2x detail is what makes the
decision possible — same idea as `compare_versions.py`.

Usage:
    python tools/cockpit/zoom_candidate.py tools/cockpit/out/material-candidates.png \
        tools/cockpit/out/material-zoom.png --row 0
"""

from __future__ import annotations

import argparse
import pathlib
import sys

from PIL import Image

CELL = 430
GAP = 12
CAPTION = 22


def main() -> int:
    """Crop the middle of each cell in one row and stack them at 2x."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("sheet")
    parser.add_argument("output")
    parser.add_argument("--row", type=int, default=0, help="0=console 1=throttle 2=joystick")
    parser.add_argument("--columns", type=int, default=4)
    args = parser.parse_args()

    sheet = Image.open(args.sheet)
    half = CELL // 4
    top = GAP + args.row * (CELL + GAP + CAPTION) + CAPTION
    crops = []
    for column in range(args.columns):
        left = GAP + column * (CELL + GAP)
        box = (left + CELL // 2 - half, top + CELL // 2 - half, left + CELL // 2 + half, top + CELL // 2 + half)
        crops.append(sheet.crop(box).resize((CELL, CELL), Image.LANCZOS))

    zoom = Image.new("RGB", (len(crops) * (CELL + GAP) + GAP, CELL + 2 * GAP), (22, 25, 30))
    for index, crop in enumerate(crops):
        zoom.paste(crop, (GAP + index * (CELL + GAP), GAP))
    zoom.save(args.output)
    print(f"wrote {args.output}  {zoom.size[0]}x{zoom.size[1]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
