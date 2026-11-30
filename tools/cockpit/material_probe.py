"""Report material-level facts that a texture re-author cannot fix.

Three cockpit assets are already textured to the user's liking, so the remaining
quality levers are in the glTF *material* block: the metallic/roughness factors
that scale the authored MR map, and `doubleSided`. Both need evidence before
changing anything, hence this probe:

- **Manifold check** decides whether `doubleSided` can be turned off. A closed
  solid can be single-sided (halves fill rate and stops the inside of the shell
  from being lit as if it were the outside); a shell with open borders would
  show holes the moment culling is enabled.
- **MR percentiles** say whether the authored map is already near the wanted
  range, i.e. how much a factor multiplier would have to do.

Nothing here renders; it only reads accessors and images.

Usage:
    python tools/cockpit/material_probe.py app/src/main/assets/cockpit/*.glb
"""

from __future__ import annotations

import io
import pathlib
import sys
from collections import Counter

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402


def manifold_report(doc: dict, binary: bytes) -> dict:
    """Count edges shared by 1 / 2 / 3+ triangles and report degenerate faces.

    A watertight solid has every edge shared by exactly 2 triangles. Edges with
    one user are borders (open shell), and 3+ is non-manifold (T-junction or
    overlapping geometry) — both make single-sided rendering unsafe.
    """
    positions = np.asarray(glb_io.accessor_view(doc, binary, 0)[0])
    indices = np.asarray(glb_io.accessor_view(doc, binary, 3)[0]).ravel().astype(np.int64)

    # Weld by rounded position: Tripo splits vertices per UV island, so raw
    # index-based edges would report every UV seam as a border.
    keys = np.round(positions, 5)
    _, welded = np.unique(keys, axis=0, return_inverse=True)
    welded_indices = welded[indices]

    triangles = welded_indices.reshape(-1, 3)
    degenerate = 0
    edges: Counter = Counter()
    for a, b, c in triangles:
        if a == b or b == c or a == c:
            degenerate += 1
            continue
        for u, v in ((a, b), (b, c), (c, a)):
            edges[(min(u, v), max(u, v))] += 1

    usage = Counter(edges.values())
    return {
        "triangles": int(len(triangles)),
        "vertices": int(len(positions)),
        "welded_vertices": int(welded.max() + 1),
        "edges": len(edges),
        "border_edges": int(usage.get(1, 0)),
        "manifold_edges": int(usage.get(2, 0)),
        "nonmanifold_edges": int(sum(count for users, count in usage.items() if users > 2)),
        "degenerate_triangles": degenerate,
    }


def mr_report(doc: dict, binary: bytes) -> dict:
    """Percentiles of the authored metallic-roughness map (G=rough, B=metal)."""
    pbr = doc["materials"][0].get("pbrMetallicRoughness", {})
    result = {
        "metallicFactor": pbr.get("metallicFactor", 1.0),
        "roughnessFactor": pbr.get("roughnessFactor", 1.0),
        "doubleSided": doc["materials"][0].get("doubleSided", False),
    }
    if "metallicRoughnessTexture" not in pbr:
        return result
    texture = doc["textures"][pbr["metallicRoughnessTexture"]["index"]]
    blob = glb_io.image_bytes(doc, binary, texture["source"])
    image = np.asarray(Image.open(io.BytesIO(blob)).convert("RGB"), dtype=np.float32) / 255.0
    for name, channel in (("roughness", 1), ("metallic", 2)):
        plane = image[..., channel]
        result[name] = {
            "p10": float(np.percentile(plane, 10)),
            "median": float(np.percentile(plane, 50)),
            "p90": float(np.percentile(plane, 90)),
            "mean": float(plane.mean()),
        }
    return result


def main() -> int:
    """Print the probe for every GLB given on the command line."""
    for raw in sys.argv[1:]:
        path = pathlib.Path(raw)
        doc, binary = glb_io.read_glb(path)
        print(f"\n=== {path.name}")
        for key, value in manifold_report(doc, binary).items():
            print(f"  {key:22} {value}")
        material = mr_report(doc, binary)
        print(f"  doubleSided            {material['doubleSided']}")
        print(f"  metallicFactor         {material['metallicFactor']}")
        print(f"  roughnessFactor        {material['roughnessFactor']}")
        for name in ("roughness", "metallic"):
            if name not in material:
                continue
            stats = material[name]
            print(
                f"  {name:22} p10={stats['p10']:.3f} median={stats['median']:.3f} "
                f"p90={stats['p90']:.3f} mean={stats['mean']:.3f}"
            )
    return 0


if __name__ == "__main__":
    sys.exit(main())
