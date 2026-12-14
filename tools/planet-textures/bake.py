"""Offline 4K color-only planet maps. Angles are degrees, north up and east right."""
import argparse
import json
import math
from pathlib import Path
import time

from planet import Planet, sampler, rocky_sampler

import cv2
import numpy as np


def directions(u, v, lat, lon, radius):
    """Inverse azimuthal equidistant projection, x at lon 0, y north, z east."""
    phi, lam = np.radians([lat, lon])
    a, b = math.cos(phi), math.sin(phi)
    c, d = math.cos(lam), math.sin(lam)
    east, north = u * math.radians(radius), -v * math.radians(radius)
    theta = np.hypot(east, north)
    scale = np.sinc(theta / np.pi)
    axial = np.cos(theta)
    meridian = a * axial - b * north * scale
    return (c * meridian - d * east * scale,
            b * axial + a * north * scale,
            d * meridian + c * east * scale)


def sample(source, xyz):
    x, y, z = xyz
    h, w = source.shape[:2]
    # Pixel centers. Wrap horizontally only, never sample the opposite pole.
    col = (np.arctan2(z, x) / (2 * np.pi) + .5) * w - .5
    row = (.5 - np.arctan2(y, np.hypot(x, z)) / np.pi) * h - .5
    return cv2.remap(source, col.astype('f'), row.clip(0, h - 1).astype('f'),
                     cv2.INTER_LINEAR, borderMode=cv2.BORDER_WRAP)


def bake(source, size, lat, lon, radius, samples=2):
    result = np.empty((size, size, 3), np.uint8)
    u = ((np.arange(size * samples, dtype='f') + .5) * (2 / (size * samples)) - 1)
    # Small strips keep temporary direction buffers independent of image height.
    for start in range(0, size, 64):
        end = min(start + 64, size)
        xyz = directions(u[None, :], u[start*samples:end*samples, None], lat, lon, radius)
        pixels = source(xyz) if callable(source) else sample(source, xyz)
        result[start:end] = cv2.resize(pixels, (size, end-start), interpolation=cv2.INTER_AREA)
    return result


def preview(texture, radius, width=1024):
    """Perspective 90 degree disc, camera at sqrt(2) R. No baked illumination."""
    q = (np.arange(width, dtype='f') + .5) * (2 / width) - 1
    r = np.hypot(q[:, None], q[None, :])
    angle = np.arcsin(np.minimum(1, np.sqrt(2.) * r / np.hypot(1, r))) - np.arctan(r)
    k = angle / (np.maximum(r, 1e-8) * math.radians(radius))
    coord = lambda p: ((1 + k*p) * (texture.shape[0] / 2) - .5).astype('f')
    rgb = cv2.remap(texture, coord(q[None, :]), coord(q[:, None]), cv2.INTER_LINEAR)
    rgb[r > 1] = 0
    return rgb


def load_map(path):
    if path.suffix.lower() in ('.tiff', '.tif'):
        import tifffile
        image = tifffile.memmap(path, mode='r')
        if image.shape[0] == 3:
            image = image.transpose(1, 2, 0)
        if image.dtype != np.uint8 or image.ndim != 3 or image.shape[-1] != 3:
            raise ValueError('Expected 8-bit RGB TIFF')
        image = np.ascontiguousarray(image[:, :, ::-1])
    else:
        image = cv2.imread(str(path), cv2.IMREAD_COLOR)
    if image is None or abs(image.shape[1] - image.shape[0]*2) > 2:
        raise ValueError('Expected global 2:1 equirectangular map')
    return image


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='Global map, planet, or a saved .planet.json')
    parser.add_argument('--seed', type=int)
    parser.add_argument('--rings', action='store_true', help='Also bake the ring derived from the planet seed')
    parser.add_argument('--volume-m3', type=float)
    parser.add_argument('output', type=Path, help='PNG output path')
    parser.add_argument('--lat', type=float, default=0)
    parser.add_argument('--lon', type=float, default=0)
    parser.add_argument('--radius', type=float, default=52)
    parser.add_argument('--size', type=int, choices=[512, 1024, 2048, 4096], default=4096)
    parser.add_argument('--credit')
    args = parser.parse_args()
    if not (-90 <= args.lat <= 90 and -180 <= args.lon <= 180 and 45 <= args.radius <= 90):
        parser.error('Invalid latitude, longitude or cap radius (45..90)')
    out = args.output
    if out.suffix.lower() != '.png' or out.resolve() == args.source.resolve():
        parser.error('Choose a separate .png output')
    if out.with_suffix('.json').resolve() == args.source.resolve():
        parser.error('Output metadata would overwrite the planet record')
    out.parent.mkdir(parents=True, exist_ok=True)
    t = time.perf_counter()
    planet = None
    if str(args.source) in ('planet', 'rocky'):
        if args.seed is None:
            parser.error('Provide --seed')
        if args.volume_m3 is None and str(args.source) == 'planet':
            parser.error('Provide --volume-m3')
        planet = Planet(args.seed, 1.0 if args.volume_m3 is None else args.volume_m3)
    elif args.source.name.endswith('.planet.json'):
        if args.seed is not None or args.volume_m3 is not None:
            parser.error('Saved planets supply both seed and volume')
        planet = Planet.parse(args.source.read_text(encoding='utf8'))
    elif not args.credit or args.seed is not None or args.volume_m3 is not None:
        parser.error('External maps require --credit and do not accept a seed or volume')
    procedural = planet is not None
    if args.rings and not procedural:
        parser.error('--rings requires a procedural planet')
    source = sampler(planet) if procedural else load_map(args.source)
    t1 = time.perf_counter()
    texture = bake(source, args.size, args.lat, args.lon, args.radius, 1 if procedural else 2)
    t2 = time.perf_counter()
    for path, data in [(out, texture), (out.with_suffix('.disc.png'), preview(texture, args.radius))]:
        if not cv2.imwrite(str(path), data, [cv2.IMWRITE_PNG_COMPRESSION, 4]):
            raise OSError(path)
    meta = dict(source=args.source.name, credit=args.credit, source_wh=None if procedural else source.shape[1::-1],
                seed=str(planet.seed) if procedural else None,
                size=args.size, projection='azimuthal_equidistant', center_lat_deg=args.lat,
                center_lon_east_deg=args.lon, half_width_deg=args.radius, north_up=True,
                encoding='RGB8 sRGB', seconds=dict(load=round(t1-t, 2), bake=round(t2-t1, 2),
                save_and_preview=round(time.perf_counter()-t2, 2)))
    if procedural:
        save = out.with_suffix('.planet.json')
        if save.resolve() != args.source.resolve():
            save.write_text(planet.dump(), encoding='utf8')
        meta.update(kind=planet.kind, generator='v1', radius_m=planet.radius_m)
    out.with_suffix('.json').write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding='utf8')
    if args.rings:
        from rings import export, generate
        export(generate(planet.seed), planet, out.with_suffix(''))
    print(meta)


if __name__ == '__main__':
    main()
