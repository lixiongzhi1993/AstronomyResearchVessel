"""Version 1. The only identity input to the albedo field is a signed Kotlin Long."""
from dataclasses import dataclass
import json
import math

import numpy as np
from scipy.ndimage import map_coordinates

MASK = (1 << 64) - 1
KINDS = ('rock', 'ocean', 'ice', 'lava', 'gas', 'desert')


def mix(seed):
    # SplitMix64 finalizer. Odd multipliers and xor shifts permute all 64 bits.
    z = (seed + 0x9E3779B97F4A7C15) & MASK
    z = ((z ^ (z >> 30)) * 0xBF58476D1CE4E5B9) & MASK
    z = ((z ^ (z >> 27)) * 0x94D049BB133111EB) & MASK
    return z ^ (z >> 31)


@dataclass(frozen=True)
class Planet:
    seed: int
    volume_m3: float

    def __post_init__(self):
        if type(self.seed) is not int or not -(1 << 63) <= self.seed < (1 << 63):
            raise ValueError('seed must fit a signed 64-bit integer')
        if type(self.volume_m3) not in (int, float) or not math.isfinite(self.volume_m3) or self.volume_m3 <= 0:
            raise ValueError('volume_m3 must be positive and finite')

    @property
    def radius_m(self):
        return (self.volume_m3 / (4 * math.pi / 3)) ** (1 / 3)

    @property
    def kind(self):
        # Anchor the original demo seed to its rock appearance.
        return KINDS[(mix(self.seed) - mix(721619)) % len(KINDS)]

    def dump(self):
        # Avoid loss of the low bits in JSON clients limited to 53-bit integers.
        return json.dumps(dict(seed=str(self.seed), volume_m3=self.volume_m3))

    @classmethod
    def parse(cls, text):
        record = json.loads(text)
        seed = record['seed']
        return cls(int(seed) if isinstance(seed, str) else seed, record['volume_m3'])


# RGB gradients. Tightly spaced knots encode narrow coasts, fractures and lava veins.
PALETTES = {
    'ocean': [(0,'03122d'),(.38,'064677'),(.46,'1797a1'),(.48,'80d1bc'),
              (.49,'e5d2a5'),(.51,'618342'),(.63,'245640'),(.74,'97764e'),(.86,'c4b7a6'),(1,'edf9ff')],
    'ice': [(0,'04192e'),(.22,'165876'),(.34,'60bcbc'),(.54,'91becf'),(.7,'c0e2ed'),(1,'f9fffe')],
    'lava': [(0,'14131c'),(.35,'2c2432'),(.53,'382e32'),(.69,'742920'),
             (.8,'eb4316'),(.91,'ff941e'),(1,'fff1a2')],
    'gas': [(0,'38253b'),(.2,'814243'),(.41,'c68057'),(.59,'f1cd9c'),(.74,'ffe7cd'),(1,'a7b4cb')],
    'desert': [(0,'362335'),(.22,'7f4338'),(.42,'b36540'),(.6,'da9457'),(.8,'f1bf82'),(1,'ffecca')],
}


def sampler(planet):
    kind = planet.kind
    if kind == 'rock':
        return rocky_sampler(planet.seed & MASK)
    key = mix(planet.seed)
    # Independent RNG streams keep palette decisions separate from spatial noise.
    rng = np.random.Generator(np.random.PCG64(key))
    grid = rng.standard_normal((64, 64, 64), dtype=np.float32)
    shifts = rng.uniform(0, 64, (16, 3, 1, 1)).astype('f')
    params = np.random.Generator(np.random.PCG64(mix(key)))
    freq, bend, bias = params.uniform([1.6, .055, -.09], [4.1, .17, .09])
    bands = params.integers(23, 63)
    angle = params.uniform(-np.pi, np.pi)
    knots, colors = zip(*PALETTES[kind])
    rgb = np.array([list(bytes.fromhex(c)) for c in colors], dtype='f')
    if kind == 'gas' and key & 1:
        rgb = rgb[:, ::-1]
    rgb = rgb * params.uniform(.81, 1.13, 3)
    lut = np.stack([np.interp(np.linspace(0, 1, 1024), knots, c)
                    for c in rgb.T[::-1]], axis=1).clip(0, 255).astype('uint8')

    def paint(xyz):
        p = np.stack(xyz).astype('f')
        def noise(v, f, i):
            return map_coordinates(grid, v * np.float32(f) + shifts[i],
                                   order=1, mode='grid-wrap', prefilter=False)
        warp = np.stack([noise(p, 3, i) for i in range(3)])
        q = p + np.float32(bend) * warp
        macro = noise(q, freq, 3)
        detail = np.zeros_like(macro)
        for i in range(9):
            n = noise(q, 8 * 2**i, 4+i)
            detail += (.45 * .68**i) * n
            if i < 4:
                q += (.032 * .48**i) * warp * n
        field = macro + detail
        if kind == 'ocean':
            h = .49 + bias + .24 * field
            polar = np.clip((np.abs(p[1]) + .065 * field - .84) * 16, 0, 1)
            value = h * (1 - polar) + polar
        elif kind == 'ice':
            fissure = np.exp(-52 * np.abs(field + .14))
            value = .7 + bias + .19 * detail + .13 * macro - .54 * fissure
        elif kind == 'lava':
            seams = np.exp(-16 * np.abs(field + bias))
            secondary = np.exp(-36 * np.abs(warp[0] + .33 * detail))
            value = .26 + .19 * detail + .12 * macro + .8 * seams + .52 * secondary
        elif kind == 'gas':
            t = bands * (p[1] + .037 * warp[0] + .02 * field)
            value = .52 + bias + .22*np.sin(t) + .1*np.sin(3.7*t) + .19*detail + .09*macro
        else:
            wind = np.cos(angle)*q[0] + np.sin(angle)*q[2]
            value = .53 + bias + .22*field + .065*np.sin(225*wind + 8*detail) + .04*np.sin(36*field)
        return lut[np.rint(np.clip(value, 0, 1) * 1023).astype('int32')]
    return paint


def rocky_sampler(seed):
    """A continuous 3D color field shared by all caps of a fictional rocky planet."""
    from scipy.ndimage import map_coordinates
    rng = np.random.Generator(np.random.PCG64(seed))
    grid = rng.standard_normal((64, 64, 64), dtype=np.float32)
    shifts = rng.uniform(0, 64, (15, 3, 1, 1)).astype('f')
    palette = np.array([[19, 24, 33], [48, 57, 68], [105, 86, 78], [154, 98, 68],
                        [199, 143, 95], [229, 189, 141], [250, 227, 188]], dtype='f')

    def paint(xyz):
        p = np.stack(xyz).astype('f')
        def noise(coords, freq, index):
            return map_coordinates(grid, coords * freq + shifts[index],
                                   order=1, mode='grid-wrap', prefilter=False)
        warp = np.stack([noise(p, 3, j) for j in range(3)])
        q = p + .095 * warp
        zone = noise(q, 2.5, 3)
        field = zone * .64
        ridges = np.zeros_like(zone)
        for i in range(10):
            n = noise(q, 5.5 * 2**i, 4+i)
            field += (.49 * .64**i) * n
            ridges += (.42 * .73**i) * (1 - np.abs(n))
            if i < 4:
                q += (.035 * .46**i) * n[None, :, :] * warp
        # Narrow mineral strata and branching fractures follow the same field.
        strata = np.sin(42 * field + 4 * ridges) * .038
        cracks = np.exp(-np.abs(field + .24) * 65) * .16
        value = np.clip(.48 + .37 * field + .49 * (ridges - .77) + strata - cracks, 0, 1)
        indices = np.rint(value * 255).astype(np.uint8)
        return lut[indices]
    lut = np.stack([np.interp(np.linspace(0, 1, 256), np.linspace(0, 1, len(palette)), channel)
                    for channel in palette.T[::-1]], axis=1).astype(np.uint8)
    return paint
