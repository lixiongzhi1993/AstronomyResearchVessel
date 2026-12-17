"""母星系无星底图回归。运行 python tools/sky/test_home_sky.py。"""

import unittest
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter, map_coordinates

import bake_home_sky as bake


def band_patch(gray: np.ndarray, basis: np.ndarray, longitude: float) -> np.ndarray:
    """按烘焙参考系取 20° 方窗。第一处交叉光柱在经度约 78°、纬度约 −0.8°。"""
    # 每格 0.1°。用同一组方向检查三档，避开等距柱面在高纬的拉伸。
    offset = np.linspace(-10, 10, 201)
    lat, lon = np.deg2rad(-0.8 + offset[:, None]), np.deg2rad(longitude + offset)
    directions = np.stack(np.broadcast_arrays(
        np.cos(lat) * np.cos(lon), np.sin(lat), np.cos(lat) * np.sin(lon)
    ), axis=-1)
    x, y, z = np.moveaxis(directions @ basis.T, -1, 0)
    u = (np.arctan2(z, x) / (2 * np.pi) + 0.5) * gray.shape[1] - 0.5
    v = (0.5 - np.arcsin(y) / np.pi) * gray.shape[0] - 0.5
    patch = map_coordinates(gray, [v, u], order=1, mode="grid-wrap", output=np.float32)
    return gaussian_filter(patch, 3)  # 抑制 JPEG 和单个亮点，不让高频噪声充当云丝。


class HomeSkyTest(unittest.TestCase):
    def test_diffuse_light_is_repeatable_and_keeps_dark_sky_and_core(self):
        source = np.full((256, 512, 3), 68, np.float32)
        source[120:136, 100:164] = [238, 224, 209]
        source[120:136, 300:364] = 0
        first, second = source.copy(), source.copy()
        bake.diffuse_band(first)
        bake.diffuse_band(second)
        np.testing.assert_array_equal(first, second)
        np.testing.assert_array_equal(first[:80], source[:80])
        np.testing.assert_array_equal(first[128, 132], source[128, 132])
        self.assertEqual(first[128, 332].max(), 0)
        self.assertGreater(first[128, :80, 0].std(), 3)

    def test_panorama_halos_are_not_crossed_stripes(self):
        reference = Path(__file__).parent / "reference/milkyway_equirect_2048.jpg"
        basis = bake.frame_basis(*bake.estimate_frame(reference))
        for width in bake.OUTPUT_WIDTHS:
            with self.subTest(width=width):
                with Image.open(bake.ASSET_DIR / f"home_galaxy_equirect_{width}.jpg") as image:
                    self.assertEqual(image.size, (width, width // 2))
                    gray = np.asarray(image.convert("L"))
                gap = np.abs(gray[:, 0].astype(int) - gray[:, -1])
                self.assertLessEqual(gap.max(), 6, "经度接缝异常")
                for longitude in (78, 40, -56):
                    patch = band_patch(gray, basis, longitude)
                    self.assertGreater(patch.mean(), 15, "不能靠抹掉亮区消除十字")
                    # 规则十字可近似为横纵两条一维亮带的叠加。减去行均值与列均值，
                    # 检查剩下的二维起伏。旧图三个方窗的残差方差均小于 10%。
                    residual = patch - patch.mean(axis=0) - patch.mean(axis=1, keepdims=True) + patch.mean()
                    self.assertGreater(residual.var(), 0.10 * patch.var(), f"经度 {longitude}°")


if __name__ == "__main__":
    unittest.main()
