"""Render a before/after contact sheet for the three cockpit assets.

Why a separate script: the comparison has to survive being opened in the system
image viewer (the user reviews renders that way), so it must be one flat PNG
with labels — not a folder of files and a verbal description.

Layout: one row per asset, four columns — before, after, and a 2x detail crop of
each. The detail column is what makes "blurry vs sharp" judgeable at a glance.

The sheet is deliberately crude: it is evidence for "sharper texture / more
specular", not an art shot.

Usage:
    python tools/cockpit/compare_versions.py tools/cockpit/out/flight-console-compare.png
"""

from __future__ import annotations

import argparse
import pathlib
import sys

from PIL import Image, ImageDraw, ImageFont

OUT_DIR = pathlib.Path("tools/cockpit/out")

# Detail crops are taken as a fraction of the frame so the same region is used
# whatever size the renders were produced at.
DETAIL_CENTERS = {
    "console": (0.50, 0.52),
    "throttle": (0.50, 0.45),
    "joystick": (0.50, 0.42),
}
NAMES = ["console", "throttle", "joystick"]


def label(draw: ImageDraw.ImageDraw, xy: tuple[int, int], text: str) -> None:
    """Draw a caption with a dark plate behind it so it reads on any background."""
    font = ImageFont.load_default()
    left, top = xy
    box = draw.textbbox((left, top), text, font=font)
    draw.rectangle((box[0] - 4, box[1] - 3, box[2] + 4, box[3] + 3), fill=(15, 17, 21))
    draw.text((left, top), text, font=font, fill=(235, 238, 242))


def detail(image: Image.Image, name: str, size: int) -> Image.Image:
    """Crop a square around the asset centre and upscale 2x so texels are visible."""
    center_x_fraction, center_y_fraction = DETAIL_CENTERS[name]
    half = size // 2
    center_x = int(image.width * center_x_fraction)
    center_y = int(image.height * center_y_fraction)
    box = (
        max(0, center_x - half),
        max(0, center_y - half),
        min(image.width, center_x + half),
        min(image.height, center_y + half),
    )
    return image.crop(box).resize((size * 2, size * 2), Image.LANCZOS)


def main() -> int:
    """Assemble the sheet."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output")
    parser.add_argument("--before", default=str(OUT_DIR / "v1_backup"))
    parser.add_argument("--after", default="app/src/main/assets/cockpit")
    args = parser.parse_args()

    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
    import glb_io  # noqa: E402
    import render_preview as rp  # noqa: E402

    cell = 420
    gap = 12
    row_label = 20
    sheet = Image.new(
        "RGB",
        (gap + 4 * (cell + gap), gap + len(NAMES) * (cell + gap + row_label)),
        (22, 25, 30),
    )
    draw = ImageDraw.Draw(sheet)
    titles = ["before (v1)", "after (v2)", "before detail 2x", "after detail 2x"]

    for row, name in enumerate(NAMES):
        top = gap + row * (cell + gap + row_label)
        for column, (folder, title) in enumerate(
            [(args.before, titles[0]), (args.after, titles[1]), (args.before, titles[2]), (args.after, titles[3])]
        ):
            path = pathlib.Path(folder) / f"{name}.glb"
            doc, binary = glb_io.read_glb(path)
            triangles = rp.gather_triangles(doc, binary)
            image = rp.render(triangles, cell, 155.0, 20.0, 0.045)
            x = gap + column * (cell + gap)
            if column >= 2:
                image = detail(image, name, cell // 2)
            sheet.paste(image, (x, top))
            label(draw, (x, top + cell - 16), title)
        label(draw, (gap, top - row_label + 2), f"{name}")

    sheet.save(args.output)
    print(f"wrote {args.output}  {sheet.size[0]}x{sheet.size[1]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
