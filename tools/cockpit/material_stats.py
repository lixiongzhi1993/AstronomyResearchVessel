"""Compare how a roughness-factor change moves the specular response.

The user asked for better *materials* while keeping the albedo untouched, so the
only legal knob is ``roughnessFactor`` (metallic is already at 1.0 and the map's
blue channel caps it). This prints, per variant, how much of the silhouette
carries a highlight, which is the measurable difference between "matte plastic"
and "polished metal".

Numbers are from the offline rasteriser, so they are a *relative* judge only —
the absolute look still has to be confirmed in the simulator.
"""

from __future__ import annotations

import pathlib
import sys

import numpy as np

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402
import render_preview as rp  # noqa: E402

LUMA = np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)

VARIANTS = (
    ("r1.00", "app/src/main/assets/cockpit/{name}.glb"),
    ("r0.80", "tools/cockpit/out/mat_r080/{name}.glb"),
    ("r0.65", "tools/cockpit/out/mat_r065/{name}.glb"),
)


def measure(path: pathlib.Path) -> dict:
    """Render one asset and summarise its luminance distribution on the model."""
    doc, binary = glb_io.read_glb(path)
    triangles = rp.gather_triangles(doc, binary)
    image = np.asarray(rp.render(triangles, 620, 150.0, 18.0, 0.045).convert("RGB"), dtype=np.float32) / 255.0
    # 背景是 0.045 的深色渐变，超过这个容差就算模型像素
    on_model = np.abs(image - 0.045).max(axis=2) > 0.03
    luma = (image @ LUMA)[on_model]
    return {
        "mean": float(luma.mean()),
        "std": float(luma.std()),
        "p99": float(np.percentile(luma, 99)),
        "highlight": float((luma > 0.85).mean() * 100.0),
        "clipped": float((luma > 0.99).mean() * 100.0),
    }


def main() -> int:
    """Print one row per asset per variant."""
    for name in ("console", "throttle", "joystick"):
        print(f"\n{name}")
        for tag, pattern in VARIANTS:
            path = pathlib.Path(pattern.format(name=name))
            if not path.exists():
                print(f"  {tag}  缺少 {path}")
                continue
            stats = measure(path)
            print(
                f"  {tag}  mean={stats['mean']:.3f}  std={stats['std']:.3f}  "
                f"p99={stats['p99']:.3f}  高光>0.85={stats['highlight']:5.2f}%  "
                f"过曝={stats['clipped']:.2f}%"
            )
    return 0


if __name__ == "__main__":
    sys.exit(main())
