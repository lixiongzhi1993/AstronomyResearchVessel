"""Check the same two rectangular crops as the previous nonblocking run, in RGB."""
import csv
from pathlib import Path
import sys

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
SOURCE = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE.parents[2] / "artifacts/curtain-1225/perf"
DEST = Path(sys.argv[2]) if len(sys.argv) > 2 else HERE
DEST.mkdir(parents=True, exist_ok=True)


def load(case):
    with Image.open(SOURCE / case[0] / (case + ".png")) as image:
        assert image.size == (2064, 2208)
        return np.asarray(image.convert("RGB"), dtype=np.int16)


with (DEST / "screens.csv").open("w", encoding="utf-8", newline="") as out:
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(["a", "b", "region", "equal", "pixels", "mean_abs_rgb", "max_abs_rgb", "mean_a", "mean_b", "changed_box_xyxy"])
    for first, second in (("C06", "H06"), ("C06", "M06"), ("C06", "X06"), ("C06", "O06"), ("506", "O06"),
                          ("B08", "F08"), ("B08", "L08"), ("B08", "W08"),
                          ("D08", "K08"), ("D08", "T08"), ("D08", "Y08"),
                          ("W08", "Y08"), ("Z08", "Y08"), ("Q08", "P08"), ("R13", "R14"),
                          ("Q08", "I08"), ("P08", "I08"), ("S13", "S14"), ("B08", "E08"), ("108", "208"), ("Z08", "J08")):
        a, b = load(first), load(second)
        for name, x, y, w, h in (("window", 850, 930, 680, 330), ("inner", 994, 1108, 156, 84)):
            left, right = [img[y:y+h, x:x+w] for img in (a, b)]
            delta = np.abs(left - right)
            yy, xx = np.where(delta.max(axis=2) > 0)
            box = f"{x+xx.min()} {y+yy.min()} {x+xx.max()} {y+yy.max()}" if len(xx) else ""
            writer.writerow([first, second, name, (delta.max(axis=2) == 0).sum(), w*h,
                             round(float(delta.mean()), 4), delta.max(), round(float(left.mean()), 2),
                             round(float(right.mean()), 2), box])
