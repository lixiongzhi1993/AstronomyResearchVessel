"""量一下星图桌 GLB 的桌面与侧屏几何（一次性取证脚本，用完即删）。"""
import sys
import trimesh
import numpy as np

path = r"tools/tripo3d/out/starmap/hologram_table/v1.glb"
mesh = trimesh.load(path, force="scene")
geoms = list(mesh.geometry.values())
allv = np.concatenate([g.vertices for g in geoms], axis=0)
print("geoms", len(geoms), "verts", len(allv))
lo = allv.min(axis=0)
hi = allv.max(axis=0)
print("min", np.round(lo, 4), "max", np.round(hi, 4), "size", np.round(hi - lo, 4))

# 桌面区域：找 y 最高的那层（顶面）
y_max = hi[1]
print("y_max", y_max)

# 按高度分带统计半径与方位角
r = np.hypot(allv[:, 0], allv[:, 2])
az = np.degrees(np.arctan2(allv[:, 2], allv[:, 0]))
for lo_y, hi_y in [(0.30, 0.36), (0.20, 0.30), (0.36, 0.5), (0.0, 0.2), (-0.5, 0.0)]:
    sel = (allv[:, 1] >= lo_y) & (allv[:, 1] < hi_y)
    if sel.sum() == 0:
        print(f"band {lo_y}..{hi_y}: empty")
        continue
    print(
        f"band {lo_y}..{hi_y}: n={sel.sum()} r_max={r[sel].max():.3f} "
        f"r_med={np.median(r[sel]):.3f} az_mean={np.median(az[sel]):.1f} "
        f"az_range=({az[sel].min():.0f},{az[sel].max():.0f})"
    )
