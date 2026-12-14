import json
from pathlib import Path
import tempfile
import unittest

import numpy as np

from package_save import restore
from package_sol import sol_giant
from planet import Planet
from rings import Ring, generate, oriented_seed


class PackageTests(unittest.TestCase):
    def test_rehydrate(self):
        planet = Planet(-(1 << 63), 4.353920652376816e17)
        ring = generate(oriented_seed(11, 32, 67))
        with tempfile.TemporaryDirectory() as tmp:
            a = restore(planet, ring, Path(tmp) / 'a', 35484408, 128)
            b = restore(Planet.parse(planet.dump()), Ring.parse(ring.dump()),
                        Path(tmp) / 'b', 35484408, 128)
            for name in ('manifest.json', 'global.jpg', 'cap.jpg', 'ring.png'):
                self.assertEqual((a/name).read_bytes(), (b/name).read_bytes())
            data = json.loads((a/'manifest.json').read_text())
            self.assertEqual(data['seed'], str(planet.seed))
            self.assertEqual(data['ring']['seed'], str(ring.seed))
            self.assertGreater(data['ring']['v'][1], .5)

    def test_no_ring(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = restore(Planet(0, 1), None, Path(tmp), width=128)
            self.assertFalse((path/'ring.png').exists())
            self.assertNotIn('ring', json.loads((path/'manifest.json').read_text()))

    def test_sol_warm_belts(self):
        for seed in (717536, 844791):
            bgr = sol_giant(seed, 256)
            self.assertGreater(bgr[:,:,2].mean(), bgr[:,:,0].mean() + 25)
            self.assertGreater(np.std(bgr.mean(axis=(1,2))), 12)
