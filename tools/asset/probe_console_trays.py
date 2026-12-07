"""一次性取证脚本：把 `console.glb` 的**上表面高度图**打出来（判断托盘里面到底在哪）。

用法：python tools/asset/probe_console_trays.py
输出：ASCII 高度图（模型局部 XZ，值 = 该处最高表面 y）+ 两个候选托盘中心的表面高度。
用完即可删；不参与构建。
"""

import numpy as np
import trimesh

GLB = "app/src/main/assets/cockpit/console.glb"
NX, NZ = 56, 100


def height_map(mesh, nx=NX, nz=NZ):
    lo, hi = mesh.bounds
    xs = np.linspace(lo[0], hi[0], nx)
    zs = np.linspace(lo[2], hi[2], nz)
    grid = np.full((nz, nx), -np.inf)
    tri = mesh.triangles
    for a, b, c in tri:
        x0, x1 = min(a[0], b[0], c[0]), max(a[0], b[0], c[0])
        z0, z1 = min(a[2], b[2], c[2]), max(a[2], b[2], c[2])
        i0 = np.searchsorted(xs, x0, "left")
        i1 = np.searchsorted(xs, x1, "right")
        k0 = np.searchsorted(zs, z0, "left")
        k1 = np.searchsorted(zs, z1, "right")
        if i1 <= i0 or k1 <= k0:
            continue
        det = (b[0] - a[0]) * (c[2] - a[2]) - (c[0] - a[0]) * (b[2] - a[2])
        if abs(det) < 1e-12:
            continue
        for k in range(k0, k1):
            z = zs[k]
            for i in range(i0, i1):
                x = xs[i]
                w1 = ((x - a[0]) * (c[2] - a[2]) - (c[0] - a[0]) * (z - a[2])) / det
                w2 = ((b[0] - a[0]) * (z - a[2]) - (x - a[0]) * (b[2] - a[2])) / det
                w0 = 1.0 - w1 - w2
                if w0 < -1e-6 or w1 < -1e-6 or w2 < -1e-6:
                    continue
                y = w0 * a[1] + w1 * b[1] + w2 * c[1]
                if y > grid[k, i]:
                    grid[k, i] = y
    return xs, zs, grid


def surface_at(mesh, x, z, n=41):
    """在 (x,z) 附近 n×n 采样，返回最高表面 y 与最低表面 y。"""
    tri = mesh.triangles
    span = 0.004
    xs = np.linspace(x - span, x + span, n)
    zs = np.linspace(z - span, z + span, n)
    best, worst = -np.inf, np.inf
    for a, b, c in tri:
        det = (b[0] - a[0]) * (c[2] - a[2]) - (c[0] - a[0]) * (b[2] - a[2])
        if abs(det) < 1e-12:
            continue
        for xx in xs:
            for zz in zs:
                w1 = ((xx - a[0]) * (c[2] - a[2]) - (c[0] - a[0]) * (zz - a[2])) / det
                w2 = ((b[0] - a[0]) * (zz - a[2]) - (xx - a[0]) * (b[2] - a[2])) / det
                w0 = 1.0 - w1 - w2
                if w0 < 0 or w1 < 0 or w2 < 0:
                    continue
                y = w0 * a[1] + w1 * b[1] + w2 * c[1]
                best = max(best, y)
                worst = min(worst, y)
    return best, worst


def main():
    scene = trimesh.load(GLB)
    mesh = scene.to_geometry()
    print("bounds", np.round(mesh.bounds, 4).tolist())
    xs, zs, grid = height_map(mesh)
    mask = np.isfinite(grid)
    lo = np.nanmin(np.where(mask, grid, np.nan))
    hi = np.nanmax(np.where(mask, grid, np.nan))
    chars = " .:-=+*#%@"
    print("surface y: %.4f .. %.4f" % (lo, hi))
    for k in range(0, len(zs), 2):
        row = ""
        for i in range(len(xs)):
            v = grid[k, i]
            if not np.isfinite(v):
                row += " "
            else:
                row += chars[int((v - lo) / (hi - lo + 1e-9) * (len(chars) - 1))]
        print("%+.3f|%s|" % (zs[k], row))
    print("      x: %.3f .. %.3f" % (xs[0], xs[-1]))
    for label, (x, z) in {
        "旧读法 左托盘": (0.0761, 0.3247),
        "旧读法 右托盘": (0.0707, -0.3232),
    }.items():
        b, w = surface_at(mesh, x, z)
        print("%s (x=%.4f, z=%.4f): 最高面 y=%.4f 最低面 y=%.4f" % (label, x, z, b, w))


if __name__ == "__main__":
    main()
