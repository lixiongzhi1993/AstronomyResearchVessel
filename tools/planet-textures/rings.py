"""Ring v1. Seed-only, planet-fixed annular color and opacity, no terrain."""
import argparse
from dataclasses import dataclass, asdict
import json
import math
from pathlib import Path

import cv2
import numpy as np

from planet import MASK, Planet, mix

STYLES = ('wide_ice', 'dark_ribbons', 'dust_veil', 'bright_arcs')
# Ring v1 assigns 42 bits to the pattern, 10 to inclination, 12 to the node.
PATTERN_MASK = (1 << 42) - 1


def pack_seed(pattern, tilt_code, node_code):
    if not (0 <= pattern <= PATTERN_MASK and 0 <= tilt_code < 1024 and 0 <= node_code < 4096):
        raise ValueError('ring seed field out of bounds')
    # Whiten the high bits so consecutive small planet seeds have diverse planes.
    bits = pattern | (((tilt_code | node_code << 10) ^ (mix(pattern) >> 42)) << 42)
    return bits if bits < 1 << 63 else bits - (1 << 64)


def fields(seed):
    if type(seed) is not int or not -(1 << 63) <= seed < 1 << 63:
        raise ValueError('Expected a signed 64-bit seed')
    pattern = seed & PATTERN_MASK
    plane = ((seed & MASK) ^ mix(pattern)) >> 42
    return pattern, plane & 1023, plane >> 10


def inclination(code):
    # Over half of default planes are equatorial or within three degrees.
    if code < 384:
        return 0.
    if code < 768:
        return (code - 383) / 128
    if code < 992:
        return 3 + (code - 767) * 87 / 225
    return 90.


def oriented_seed(seed, tilt, node):
    """Choose the closest representable plane while retaining the main bands."""
    if not 0 <= tilt <= 90 or not math.isfinite(node):
        raise ValueError('Expected tilt 0..90 and finite node longitude')
    code = min(range(1024), key=lambda i: abs(inclination(i) - tilt))
    return pack_seed(fields(seed)[0], code, round(node % 360 * 4096 / 360) % 4096)


@dataclass(frozen=True)
class Band:
    inner: float
    outer: float
    opacity: float
    rgb: tuple


@dataclass(frozen=True)
class Ring:
    seed: int
    style: str
    inclination_deg: float
    node_east_deg: float
    pole: tuple
    u: tuple
    v: tuple
    bands: tuple
    arcs: tuple

    def dump(self):
        return json.dumps({'seed': str(self.seed)})

    @classmethod
    def parse(cls, text):
        seed = json.loads(text)['seed']
        return generate(int(seed) if isinstance(seed, str) else seed)


def generate(seed):
    pattern, tilt_code, node_code = fields(seed)
    tilt = inclination(tilt_code)
    node = node_code * 360 / 4096
    i, a = map(math.radians, (tilt, node))
    # u lies on the equator, v points toward increasing latitude at u.
    u = (math.cos(a), 0., math.sin(a))
    v = (-math.sin(a)*math.cos(i), math.sin(i), math.cos(a)*math.cos(i))
    pole = tuple(float(x) for x in np.cross(v, u))
    rng = np.random.Generator(np.random.PCG64(mix(pattern ^ 0x52494E475F5631)))
    style = STYLES[int(rng.integers(4))]
    base = rng.uniform(1.16, 1.49)
    span = rng.uniform(.66, 1.32)
    if style == 'wide_ice':
        # Translucent inner ring, dense core, major division, outer ring and strand.
        cuts = [(0,.24,.34),(.246,.59,.92),(.66,.9,.71),(.932,.948,.51),(.98,1,.18)]
        tint = [237,218,183]
    elif style == 'dark_ribbons':
        cuts = [(x,x+rng.uniform(.011,.056),rng.uniform(.48,.9))
                for x in np.linspace(0,.93,int(rng.integers(6,11)))]
        tint = [129,144,168]
    elif style == 'dust_veil':
        cuts = [(0,.45,.19),(.46,.61,.44),(.627,.65,.66),(.67,1,.23)]
        tint = [206,159,128]
    else:
        cuts = [(0,.24,.16),(.36,.4,.48),(.48,.77,.24),(.87,.93,.2)]
        tint = [165,202,239]
    color = np.array(tint)*rng.uniform(.78,1.12,3)
    bands = []
    for lo,hi,opacity in cuts:
        rgb = tuple(int(x) for x in np.clip(color*rng.uniform(.72,1.13),0,255))
        bands.append(Band(base+span*lo,base+span*hi,opacity*rng.uniform(.82,1.05),rgb))
    arcs = ()
    if style == 'bright_arcs':
        center = rng.uniform(0,360)
        arcs = tuple(((center+j*32+rng.uniform(-5,5))%360, rng.uniform(4,11)) for j in range(4))
    return Ring(seed,style,tilt,node,pole,u,v,tuple(bands),arcs)


def texture(ring, width=4096, height=512):
    """BGRA, x increasing radius, y increasing angle from u toward v."""
    rng = np.random.Generator(np.random.PCG64(mix(ring.seed ^ 0x46494E45)))
    r0, r1 = ring.bands[0].inner, ring.bands[-1].outer
    r = r0 + (r1-r0)*(np.arange(width)+.5)/width
    angle = (np.arange(height)+.5)*360/height
    pixels = np.zeros((height,width,4),np.uint8)
    for band in ring.bands:
        mask = (r >= band.inner) & (r < band.outer)
        x = (r[mask]-band.inner)/(band.outer-band.inner)
        density = np.ones_like(x)
        for freq, amp in ((5,.18),(23,.13),(93,.1),(360,.065),(1100,.045)):
            n = max(3, round(freq*(band.outer-band.inner)/(r1-r0)))
            density += amp*np.interp(x,np.linspace(0,1,n),rng.standard_normal(n))
        for _ in range(4):
            density *= 1-rng.uniform(.35,1)*np.exp(-((x-rng.random())/rng.uniform(.002,.014))**2)
        edge = .19 if ring.style == 'dust_veil' else .022
        density *= np.clip(np.minimum(x,1-x)/edge,0,1)
        alpha = density[None,:] * band.opacity
        if ring.arcs and band == ring.bands[-1]:
            boost = sum(np.exp(-.5*(((angle-c+180)%360-180)/s)**2) for c,s in ring.arcs)
            alpha = alpha * (1 + 4*boost[:,None])
        pixels[:,mask,3] = np.rint(255*alpha.clip(0,1)).astype('uint8')
        pixels[:,mask,:3] = (np.array(band.rgb[::-1])*(.77+.23*density[:,None])).clip(0,255)
    return pixels


def preview(ring, atlas, planet, size=800):
    """Orthographic ray/plane intersection with the planet masking the far side."""
    from planet import sampler
    lat = math.radians(22)
    eye = np.array([math.cos(lat),math.sin(lat),0.])
    up = np.array([-math.sin(lat),math.cos(lat),0.])
    right = np.array([0.,0.,1.])
    extent = ring.bands[-1].outer * 1.06
    line = ((np.arange(size)+.5)/size*2-1)*extent
    x, y = np.meshgrid(line,-line)
    rad2 = x*x + y*y
    sky = np.zeros((size,size,3),np.float32) + [14,9,6]
    surface = rad2 <= 1
    h = np.sqrt(np.maximum(0,1-rad2))
    body = [x[surface]*a+y[surface]*b+h[surface]*c for a,b,c in zip(right,up,eye)]
    color = sampler(planet)([axis[None, :] for axis in body])[0]
    light = np.clip(.82*h[surface]-.43*x[surface]+.37*y[surface],0,1)
    sky[surface] = color*(.15+.85*light[:,None]**.65)
    pole = np.array(ring.pole)
    denom = eye@pole
    if abs(denom) > 1e-7:
        depth = -(x*(right@pole)+y*(up@pole))/denom
        r = np.sqrt(rad2+depth**2)
        start,end = ring.bands[0].inner,ring.bands[-1].outer
        valid = (r>=start)&(r<end)&(~surface|(depth>h))
        def project(axis):
            return x[valid]*(right@axis)+y[valid]*(up@axis)+depth[valid]*(eye@axis)
        theta = np.arctan2(project(ring.v),project(ring.u))
        col = ((r[valid]-start)/(end-start)*atlas.shape[1]).astype(int)
        row = ((theta/(2*np.pi)%1)*atlas.shape[0]).astype(int)%atlas.shape[0]
        tex = atlas[row,col]
        alpha = tex[:,3:4]/255.
        sky[valid] = sky[valid]*(1-alpha)+tex[:,:3]*alpha
    return sky.astype('uint8')


def export(ring, planet, prefix):
    prefix.parent.mkdir(parents=True, exist_ok=True)
    atlas = texture(ring)
    info = asdict(ring)
    info.update(seed=str(ring.seed), generator='ring-v1', planet_seed=str(planet.seed),
                radius_unit='planet_radius', arc_units='center_deg,sigma_deg')
    for suffix,data in [('.ring.png',atlas),('.preview.png',preview(ring,atlas,planet))]:
        if not cv2.imwrite(str(prefix)+suffix,data):
            raise OSError(prefix)
    Path(str(prefix)+'.ring.json').write_text(ring.dump(),encoding='utf8')
    Path(str(prefix)+'.geometry.json').write_text(json.dumps(info,indent=2),encoding='utf8')


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('prefix',type=Path)
    source = p.add_mutually_exclusive_group(required=True)
    source.add_argument('--seed',type=int)
    source.add_argument('--load',type=Path,help='A .planet.json or .ring.json record')
    p.add_argument('--planet',type=Path,help='Existing planet to display with a separate ring seed')
    p.add_argument('--plane',type=float,nargs=2,metavar=('TILT','NODE'))
    args = p.parse_args()
    planet = None
    if args.load:
        record = args.load.read_text(encoding='utf8')
        seed = Ring.parse(record).seed
        planet = Planet.parse(record) if 'volume_m3' in json.loads(record) else None
    else:
        seed = args.seed
    if args.plane:
        seed = oriented_seed(seed,*args.plane)
    if args.planet:
        planet = Planet.parse(args.planet.read_text(encoding='utf8'))
    elif planet is None:
        planet = Planet(seed,1)
    ring = generate(seed)
    if args.load and any(Path(str(args.prefix)+s).resolve()==args.load.resolve()
                         for s in ('.ring.json','.geometry.json')):
        p.error('Choose a new output prefix to preserve the input record')
    export(ring,planet,args.prefix)
    print(ring.seed,ring.style,ring.inclination_deg,ring.node_east_deg)


if __name__ == '__main__':
    main()
