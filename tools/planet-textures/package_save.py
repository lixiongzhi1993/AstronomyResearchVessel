"""Build a disposable runtime cache from v1 saves. No planet or orbit edits."""
import argparse
import json
from pathlib import Path

import cv2

from bake import bake
from package_sol import global_map
from planet import Planet, sampler
from rings import Ring, texture


def restore(planet, ring, out, body=None, width=4096):
    target = planet.seed if body is None else body
    if not -(1 << 63) <= target < (1 << 63):
        raise ValueError('body must be a signed Long')
    folder = out / str(target)
    folder.mkdir(parents=True, exist_ok=False)
    data = json.loads(planet.dump())
    data['version'] = 1
    def write(name, image):
        options = [cv2.IMWRITE_JPEG_QUALITY, 96] if name.endswith('.jpg') else []
        if not cv2.imwrite(str(folder / name), image, options):
            raise IOError(name)
    write('global.jpg', global_map(planet.seed, width))
    write('cap.jpg', bake(sampler(planet), width, 0, 0, 52, 1))
    if ring is not None:
        write('ring.png', texture(ring, width, width // 8))
        data['ring'] = dict(seed=str(ring.seed), inner=ring.bands[0].inner,
                            outer=ring.bands[-1].outer, u=ring.u, v=ring.v)
    (folder / 'manifest.json').write_text(json.dumps(data, indent=2), encoding='utf8')
    return folder


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('planet', type=Path)
    parser.add_argument('out', type=Path)
    parser.add_argument('--ring', type=Path)
    parser.add_argument('--body', type=int, help='Existing BodyScale.seed with matching volume')
    args = parser.parse_args()
    print(restore(Planet.parse(args.planet.read_text(encoding='utf8')),
                  Ring.parse(args.ring.read_text(encoding='utf8')) if args.ring else None,
                  args.out, args.body))
