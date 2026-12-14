"""Measure RGB error against direct source sampling inside the central half of the disc."""
from pathlib import Path
import argparse
import json

import cv2
import numpy as np

from bake import directions, load_map, preview, sample


def compare(path, src):
    meta = json.loads(path.with_suffix('.json').read_text(encoding='utf8'))
    width = 1776
    q = (np.arange(444, 1332, dtype='f') + .5) * (2 / width) - 1
    u, v = np.meshgrid(q, q)
    r = np.hypot(u, v)
    # Intersect (0,0,sqrt(2)) + t (u,-v,-1) with the unit sphere.
    t = 1 / (np.sqrt(2.) + np.sqrt(1 - r*r))
    scale = np.arcsin(t*r) / r
    xyz = directions(u * scale, v * scale, meta['center_lat_deg'],
                     meta['center_lon_east_deg'], np.degrees(1.))
    target = sample(src, xyz)
    texture = cv2.imread(str(path))
    disc = preview(texture, meta['half_width_deg'], width)
    low = cv2.resize(src, (512, 256), interpolation=cv2.INTER_AREA)
    for name, result in [('512 global', sample(low, xyz)), ('4K cap', disc[444:1332, 444:1332])]:
        error = np.abs(result.astype('f') - target)[r <= .5]
        print(path.name, name, 'RGB MAE', round(float(error.mean()), 3))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('texture', type=Path)
    parser.add_argument('source', type=Path)
    args = parser.parse_args()
    compare(args.texture, load_map(args.source))
