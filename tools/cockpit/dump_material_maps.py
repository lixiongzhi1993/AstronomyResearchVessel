"""Dump the authored metallic-roughness map so the *material* can be judged.

`material_probe.py` gives percentiles; this writes pictures. The question is
whether the MR map carries real spatial separation (metal housing vs rubber
grip) or is a near-uniform coat of paint. If it is near-uniform, no factor
multiplier can ever make the housing read as metal, and the fix has to be a
re-grade of the G/B channels — which is a material change, not an albedo change.

Outputs, per asset:
  <name>-mr-raw.png     原样的 G/B/AO 可视化
  <name>-mr-heat.png    粗糙度热力图（蓝=光滑，红=粗糙），看有没有区域划分
"""

from __future__ import annotations

import io
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402


def heatmap(values: np.ndarray) -> np.ndarray:
    """把 0–1 的标量场映射成蓝→青→黄→红，便于一眼看出区域边界。"""
    stops = np.array(
        [
            [0.00, 0.05, 0.30],
            [0.00, 0.65, 0.85],
            [0.95, 0.90, 0.15],
            [0.80, 0.10, 0.05],
        ],
        dtype=np.float32,
    )
    scaled = np.clip(values, 0.0, 1.0) * (len(stops) - 1)
    low = np.floor(scaled).astype(np.int32)
    high = np.minimum(low + 1, len(stops) - 1)
    weight = (scaled - low)[..., None]
    return (stops[low] * (1 - weight) + stops[high] * weight) * 255.0


def main() -> int:
    """Write the maps next to the GLBs' previews and print per-channel spread."""
    output_dir = pathlib.Path("tools/cockpit/out/material-maps")
    output_dir.mkdir(parents=True, exist_ok=True)

    for raw in sys.argv[1:]:
        path = pathlib.Path(raw)
        doc, binary = glb_io.read_glb(path)
        pbr = doc["materials"][0]["pbrMetallicRoughness"]
        texture = doc["textures"][pbr["metallicRoughnessTexture"]["index"]]
        blob = glb_io.image_bytes(doc, binary, texture["source"])
        source = Image.open(io.BytesIO(blob)).convert("RGB")
        plane = np.asarray(source, dtype=np.float32) / 255.0

        roughness = plane[..., 1]
        metallic = plane[..., 2]
        residual = float(np.abs(metallic - (1.0 - roughness)).max())
        print(
            f"{path.stem:9} 粗糙度 std={roughness.std():.3f} 金属度 std={metallic.std():.3f} "
            f"相关系数={np.corrcoef(roughness.ravel(), metallic.ravel())[0, 1]:+.3f} "
            f"|金属度-(1-粗糙度)|最大偏差={residual:.4f}"
        )

        source.save(output_dir / f"{path.stem}-mr-raw.png")
        Image.fromarray(heatmap(roughness).astype(np.uint8)).save(
            output_dir / f"{path.stem}-roughness-heat.png"
        )
        Image.fromarray(heatmap(metallic).astype(np.uint8)).save(
            output_dir / f"{path.stem}-metallic-heat.png"
        )
        print(f"           -> {output_dir / f'{path.stem}-metallic-heat.png'}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
