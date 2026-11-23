"""ASCII 剪影：看清星图桌的俯视 / 正视 / 侧视轮廓（取证用，看完即删）。"""
import numpy as np
import trimesh

path = r"tools/tripo3d/out/starmap/hologram_table/v1.glb"
scene = trimesh.load(path, force="scene")
verts_list, faces_list, offset = [], [], 0
for g in scene.geometry.values():
    verts_list.append(np.asarray(g.vertices, dtype=np.float64))
    faces_list.append(np.asarray(g.faces) + offset)
    offset += len(g.vertices)
verts = np.concatenate(verts_list)
faces = np.concatenate(faces_list)
tri = verts[faces]

def silhouette(i, j, cols=88, rows=34, flip_j=False, title=""):
    a = tri[:, :, i].copy()
    b = tri[:, :, j].copy()
    if flip_j:
        b = -b
    amin, amax = a.min(), a.max()
    bmin, bmax = b.min(), b.max()
    grid = np.zeros((rows, cols), dtype=bool)
    # 逐三角形：包围盒内判断重心
    for k in range(len(a)):
        ax, bx = a[k], b[k]
        x0 = int((ax.min() - amin) / (amax - amin) * (cols - 1))
        x1 = int((ax.max() - amin) / (amax - amin) * (cols - 1))
        y0 = int((bx.min() - bmin) / (bmax - bmin) * (rows - 1))
        y1 = int((bx.max() - bmin) / (bmax - bmin) * (rows - 1))
        for cy in range(y0, y1 + 1):
            for cx in range(x0, x1 + 1):
                px = amin + (cx / (cols - 1)) * (amax - amin)
                py = bmin + (cy / (rows - 1)) * (bmax - bmin)
                # 重心坐标
                v0 = (ax[1] - ax[0], bx[1] - bx[0])
                v1 = (ax[2] - ax[0], bx[2] - bx[0])
                v2 = (px - ax[0], py - bx[0])
                den = v0[0] * v1[1] - v1[0] * v0[1]
                if abs(den) < 1e-12:
                    continue
                u = (v2[0] * v1[1] - v1[0] * v2[1]) / den
                v = (v0[0] * v2[1] - v2[0] * v0[1]) / den
                if u >= -0.02 and v >= -0.02 and u + v <= 1.02:
                    grid[cy, cx] = True
    print(title)
    for r in range(rows - 1, -1, -1):
        print("".join("#" if grid[r, c] else "." for c in range(cols)))
    print()

silhouette(0, 1, flip_j=False, title="XY 正视（+X 右 / +Y 上）")
silhouette(2, 1, flip_j=False, title="ZY 侧视（+Z 右 / +Y 上；玩家在 +Z 侧）")
silhouette(0, 2, flip_j=True, title="XZ 俯视（+X 右 / -Z 上）")
