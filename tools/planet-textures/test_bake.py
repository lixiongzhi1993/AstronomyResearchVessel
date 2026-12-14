import unittest
import json
import hashlib
from planet import Planet, sampler, KINDS

import numpy as np
from bake import bake, directions, preview, rocky_sampler, sample


class ProjectionTests(unittest.TestCase):
    def test_axes(self):
        np.testing.assert_allclose(directions(0, 0, 0, 0, 52), [1, 0, 0])
        np.testing.assert_allclose(directions(1, 0, 0, 0, 90), [0, 0, 1], atol=1e-7)
        np.testing.assert_allclose(directions(0, -1, 0, 0, 90), [0, 1, 0], atol=1e-7)

    def test_poles_and_corners(self):
        u = np.linspace(-1, 1, 17)
        for lat in (-90, 0, 90):
            p = directions(u[None, :], u[:, None], lat, 180, 52)
            np.testing.assert_allclose(np.linalg.norm(p, axis=0), 1, atol=1e-6)

    def test_date_line(self):
        src = np.zeros((4, 8, 3), np.uint8)
        src[:, 0] = 200
        for lon in (-180, 180):
            xyz = directions(np.zeros((1, 1)), np.zeros((1, 1)), 0, lon, 52)
            self.assertEqual(sample(src, xyz)[0, 0, 0], 100)

    def test_no_polar_wrap(self):
        src = np.zeros((4, 8, 3), np.uint8)
        src[0] = 220
        pixels = bake(src, 65, 90, 0, 52, 1)
        self.assertEqual(pixels[32, 32, 0], 220)

    def test_shared_meridian(self):
        paint = rocky_sampler(22)
        a = directions(np.array([[.5]]), np.array([[0.]]), 0, 0, 52)
        b = directions(np.array([[-.5]]), np.array([[0.]]), 0, 52, 52)
        np.testing.assert_allclose(a, b, atol=1e-6)
        np.testing.assert_array_equal(paint(a), paint(b))

    def test_reproducible_seed(self):
        def generate(seed):
            return bake(rocky_sampler(seed), 65, 23, 10, 52, 1)
        np.testing.assert_array_equal(generate(7), generate(7))
        self.assertFalse(np.array_equal(generate(7), generate(8)))

    def test_preview_center_and_silhouette(self):
        tex = np.full((65, 65, 3), 255, np.uint8)
        tex[32, 32] = 63
        disc = preview(tex, 52, 65)
        self.assertEqual(disc[32, 32, 0], 63)
        self.assertEqual(disc[0, 0, 0], 0)
        self.assertEqual(disc[32, 0, 0], 255)


class SeedTests(unittest.TestCase):
    def test_two_field_save(self):
        for seed in (-2**63, -1, 0, 2**63-1):
            p = Planet(seed, 4*np.pi/3)
            self.assertEqual(json.loads(p.dump()), {'seed': str(seed), 'volume_m3': p.volume_m3})
            self.assertEqual(Planet.parse(p.dump()), p)
            self.assertAlmostEqual(p.radius_m, 1.)

    def test_invalid_records(self):
        for seed, volume in [(2**63, 1), (-2**63-1, 1), (True, 1), (1, 0), (1, float('nan'))]:
            with self.assertRaises(ValueError):
                Planet(seed, volume)

    def test_kind_and_volume_independence(self):
        for seed, kind in zip([3, 2, 1, 19, 13, 5], KINDS):
            p = Planet(seed, 1.)
            self.assertEqual(p.kind, kind)
            a = bake(sampler(p), 65, 12, 33, 52, 1)
            b = bake(sampler(Planet(seed, 1e24)), 65, 12, 33, 52, 1)
            np.testing.assert_array_equal(a, b)

    def test_v1_reference(self):
        # Prevent silent appearance changes to existing two-field saves.
        frames = (bake(sampler(Planet(s, 1)), 32, 0, 0, 52, 1).tobytes()
                  for s in (3, 2, 1, 19, 13, 5))
        self.assertEqual(hashlib.sha256(b''.join(frames)).hexdigest(),
                         '0d2c251985122d1907c8fca07fda1e1a7ff40100f464575737d16dfed5623f06')

    def test_no_duplicate_samples(self):
        seen = set()
        for seed in [*range(-64, 64), -2**63, 2**63-1, 2**53, 2**53+1]:
            p = Planet(seed, 1.)
            pixels = bake(sampler(p), 32, 20, 45, 52, 1)
            digest = hashlib.sha256(pixels.tobytes()).digest()
            self.assertNotIn(digest, seen)
            seen.add(digest)

    def test_overlap_all_kinds(self):
        for seed in (3, 2, 1, 19, 13, 5):
            paint = sampler(Planet(seed, 1.))
            a = directions(np.array([[.5]]), np.array([[0.]]), 0, 0, 52)
            b = directions(np.array([[-.5]]), np.array([[0.]]), 0, 52, 52)
            np.testing.assert_array_equal(paint(a), paint(b))


if __name__ == '__main__':
    unittest.main()
