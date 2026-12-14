"""Rebuild packaged Sol appearance assets with the offline v1 generators."""
import json
from pathlib import Path
import cv2
import numpy as np
from bake import bake, load_map
from planet import Planet, sampler
from rings import generate, oriented_seed, texture

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'app/src/main/assets/planet-v1'


def write(name, data):
    assert cv2.imwrite(str(OUT / name), data, [cv2.IMWRITE_JPEG_QUALITY, 96])


def global_map(seed, width=4096):
    paint = sampler(Planet(seed, 1))
    height = width // 2
    lon = ((np.arange(width,dtype='f')+.5)/width-.5)*2*np.pi
    lat = (.5-(np.arange(height,dtype='f')+.5)/height)*np.pi
    image = np.empty((height,width,3),np.uint8)
    for row in range(0,height,64):
        phi = lat[row:row+64,None]
        image[row:row+64] = paint((np.cos(phi)*np.cos(lon),
            np.broadcast_to(np.sin(phi),(len(phi),width)),np.cos(phi)*np.sin(lon)))
    return image


def sol_giant(seed, width=4096):
    """Sol-only art direction, separate from the v1 saved planet field."""
    cloud = cv2.cvtColor(global_map(seed, width), cv2.COLOR_BGR2GRAY)
    saturn = seed == 717536
    lat = (.5 - (np.arange(len(cloud)) + .5) / len(cloud))[:, None] * np.pi
    phase = np.sin(lat) * (42 if saturn else 32) + .003 * cloud
    belts = np.sin(phase) + .38 * np.sin(3.2 * phase)
    tone = np.clip(.52 + (cloud.astype('f') - 145) / 390 + .21 * belts, 0, 1)
    dark, light = ((142, 101, 66), (255, 242, 196)) if saturn else ((112, 49, 31), (255, 242, 215))
    return np.stack([lo + (hi-lo)*tone for lo, hi in zip(dark, light)][::-1], axis=2).astype('uint8')


def main():
    OUT.mkdir(exist_ok=True)
    for key, src, lat, lon in [(721619,'earth.jpg',23,10),(918292,'mars.tif',-12,-70)]:
        image = load_map(ROOT / '.tmp-earth-src' / src)
        write(f'{key}-global.jpg',cv2.resize(image,(4096,2048),interpolation=cv2.INTER_AREA))
        write(f'{key}-cap.jpg',bake(image,4096,lat,lon,52))
        del image
    # Sol ring presets use independent v1 seeds. Near-equatorial planes in body space.
    for name, seed in [('saturn',11),('uranus',5),('jupiter',3),('neptune',4)]:
        ring = generate(oriented_seed(seed,0,0))
        write(name+'.png',texture(ring))
        (OUT / (name+'.json')).write_text(json.dumps(dict(seed=str(ring.seed),
            inner=ring.bands[0].inner, outer=ring.bands[-1].outer,
            u=ring.u, v=ring.v, style=ring.style),indent=2),encoding='utf8')
    for gas in (717536,844791):
        write(f"{gas}-global.jpg",sol_giant(gas))
    seed = 23017355  # 妊神星, PlanetLanding.bodyScaleOf
    write(f'{seed}-cap.jpg',bake(sampler(Planet(seed,1)),4096,0,0,52,1))


if __name__ == '__main__':
    main()
