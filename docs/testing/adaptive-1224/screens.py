"""Check the same two rectangular crops as the previous nonblocking run, in RGB."""
import csv
from pathlib import Path
import sys

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
SOURCE = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE.parents[2] / "artifacts/adaptive-1224/perf"
DEST = Path(sys.argv[2]) if len(sys.argv) > 2 else HERE
DEST.mkdir(parents=True, exist_ok=True)


def load(case):
    with Image.open(SOURCE / case[0] / (case + ".png")) as image:
        assert image.size == (2064, 2208)
        return np.asarray(image.convert("RGB"), dtype=np.int16)


with (DEST / "screens.csv").open("w", encoding="utf-8", newline="") as out:
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(["a", "b", "region", "equal", "pixels", "mean_abs_rgb", "max_abs_rgb", "mean_a", "mean_b"])
    for first, second in (("A06", "C06"), ("L06", "M06"), ("K06", "N06"),
                          ("K08", "N08"), ("N08", "O08"), ("R06", "Q06"), ("T08", "V08"), ("R06", "X06"), ("L06", "X06"), ("K08", "Y08"),
                          ("Y08", "I08"), ("X06", "Z06"), ("L06", "Z06"), ("R06", "Z06"),
                          ("J06", "206"), ("L06", "206"), ("S08", "308"), ("S08", "408")):
        a, b = load(first), load(second)
        for name, x, y, w, h in (("window", 850, 930, 680, 330), ("inner", 994, 1108, 156, 84)):
            left, right = [img[y:y+h, x:x+w] for img in (a, b)]
            delta = np.abs(left - right)
            writer.writerow([first, second, name, (delta.max(axis=2) == 0).sum(), w*h,
                             round(float(delta.mean()), 4), delta.max(), round(float(left.mean()), 2),
                             round(float(right.mean()), 2)])
