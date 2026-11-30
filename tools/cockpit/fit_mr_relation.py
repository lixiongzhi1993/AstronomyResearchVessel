"""Fit the relation between the roughness and metallic channels of an MR map.

Motivation: all three cockpit assets show `corr(R, M) = -1.000` exactly, which
cannot happen by chance on a hand-authored PBR map. A control console that mixes
brushed metal, painted panels and rubber grips needs at least two independent
axes; a map where "shinier" always means "more metallic" collapses them into
one, and that single axis is why the hardware reads as grey plastic.

This prints the fitted line so the re-grade in `regrade_material_map.py` can be
built on a measured fact instead of a guess.
"""

from __future__ import annotations

import io
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402


def main() -> int:
    """Print slope / intercept / R^2 of metallic vs roughness per asset."""
    for raw in sys.argv[1:]:
        path = pathlib.Path(raw)
        doc, binary = glb_io.read_glb(path)
        pbr = doc["materials"][0]["pbrMetallicRoughness"]
        texture = doc["textures"][pbr["metallicRoughnessTexture"]["index"]]
        blob = glb_io.image_bytes(doc, binary, texture["source"])
        plane = np.asarray(Image.open(io.BytesIO(blob)).convert("RGB"), dtype=np.float64) / 255.0

        roughness = plane[..., 1].ravel()
        metallic = plane[..., 2].ravel()

        slope, intercept = np.polyfit(roughness, metallic, 1)
        predicted = slope * roughness + intercept
        ss_res = float(((metallic - predicted) ** 2).sum())
        ss_tot = float(((metallic - metallic.mean()) ** 2).sum())
        r_squared = 1.0 - ss_res / ss_tot

        print(
            f"{path.stem:9} metallic = {slope:+.4f} * roughness + {intercept:+.4f}   "
            f"R^2={r_squared:.6f}  残差标准差={float(np.std(metallic - predicted)):.4f}"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
