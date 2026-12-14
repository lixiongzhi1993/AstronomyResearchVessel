import json
import unittest
import numpy as np
from rings import Ring, fields, generate, oriented_seed, pack_seed, texture


class RingTests(unittest.TestCase):
    def test_bijection(self):
        for seed in [-2**63, 2**63-1, *range(-512, 512)]:
            self.assertEqual(pack_seed(*fields(seed)), seed)

    def test_planes(self):
        self.assertEqual(generate(11).inclination_deg, 0)
        for tilt, node in [(0, 0), (90, 45), (32, -71), (90, 180)]:
            ring = generate(oriented_seed(11, tilt, node))
            self.assertAlmostEqual(ring.inclination_deg, tilt, delta=.2)
            self.assertAlmostEqual(ring.node_east_deg, node % 360, delta=.045)
            self.assertEqual(ring.bands, generate(11).bands)
            self.assertEqual(ring.u[1], 0)
            basis = np.array([ring.u, ring.pole, ring.v])
            np.testing.assert_allclose(basis @ basis.T, np.eye(3), atol=1e-12)
            if tilt == 90:
                np.testing.assert_allclose(ring.v, [0,1,0], atol=1e-12)

    def test_seed_only(self):
        for seed in (-2**63, 2**63-1, 3, 11, 12, 9):
            ring = generate(seed)
            self.assertEqual(json.loads(ring.dump()), {'seed':str(seed)})
            restored = Ring.parse(ring.dump())
            self.assertEqual(ring, restored)
            np.testing.assert_array_equal(texture(ring,512,64), texture(restored,512,64))

    def test_physical_bounds(self):
        for seed in range(-128,128):
            ring = generate(seed)
            edge = 1
            for b in ring.bands:
                self.assertTrue(edge < b.inner < b.outer)
                self.assertTrue(0 < b.opacity <= 1)
                edge = b.outer

    def test_arcs_and_gaps(self):
        ring = generate(9)
        rgba = texture(ring)
        self.assertEqual(rgba.shape, (512,4096,4))
        self.assertTrue(np.any(np.ptp(rgba[:,:,3],axis=0)>80))
        self.assertTrue(np.any(np.all(rgba[:,:,3]==0,axis=0)))

    def test_distinct_profiles(self):
        seen = set()
        for seed in range(128):
            profile = texture(generate(seed),512,16).tobytes()
            self.assertNotIn(profile,seen)
            seen.add(profile)

    def test_invalid(self):
        for seed in (2**63,-2**63-1,True,1.0):
            with self.assertRaises(ValueError):
                generate(seed)
        with self.assertRaises(ValueError):
            oriented_seed(1, 91, 0)


if __name__ == '__main__':
    unittest.main()
