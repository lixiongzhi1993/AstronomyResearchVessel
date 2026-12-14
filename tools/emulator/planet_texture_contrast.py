"""Compare texture contrast in matched simulator frames, excluding the rim and HUD."""
import argparse
from pathlib import Path

import numpy as np
from PIL import Image


def contrast(path, box):
    with Image.open(path) as image:
        x, y, w, h = box
        if min(x, y) < 0 or min(w, h) < 32 or x + w > image.width or y + h > image.height:
            raise ValueError(f"Invalid sample rectangle {box} for {image.size}")
        rgb = np.asarray(image.convert("RGB"), dtype=np.float32)[y:y+h, x:x+w]
    luma = rgb @ np.array([0.2126, 0.7152, 0.0722])
    # Average 4x4 blocks first to attenuate single-pixel noise and dithering.
    rows, cols = h // 4, w // 4
    grid = luma[:rows*4, :cols*4].reshape(rows, 4, cols, 4).mean(axis=(1, 3))
    for step in (1, 2, 4):
        dx = np.abs(grid[:, step:] - grid[:, :-step]).mean()
        dy = np.abs(grid[step:] - grid[:-step]).mean()
        yield (dx + dy) / 2


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frames", type=Path, nargs="+")
    parser.add_argument("--box", type=int, nargs=4, default=(500, 420, 720, 260),
                        metavar=("X", "Y", "WIDTH", "HEIGHT"))
    args = parser.parse_args()
    print("frame | mean absolute luma difference at 4 / 8 / 16 px")
    for frame in args.frames:
        print(frame.name, "|", " / ".join(f"{v:.2f}" for v in contrast(frame, args.box)))
