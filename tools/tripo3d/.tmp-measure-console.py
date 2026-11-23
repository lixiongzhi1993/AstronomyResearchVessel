"""侧屏（桌面上方那块斜屏）的朝向与尺寸量测。"""
import trimesh
import numpy as np

path = r"tools/tripo3d/out/starmap/hologram_table/v1.glb"
scene = trimesh.load(path, force="scene")
meshes = [g for g in scene.geometry.values()]
verts = np.concatenate([g.vertices for g in meshes], axis=0)
faces = []
offset = 0
for g in meshes:
    f = g.faces + offset
    faces.append(f)
    offset += len(g.vertices)
faces = np.concatenate(faces, axis=0)

tri = verts[faces]
centroids = tri.mean(axis=1)
# 面法线
n = np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0])
norm = np.linalg.norm(n, axis=1)
n = n / np.maximum(norm, 1e-12)[:, None]

sel = centroids[:, 1] > 0.36
print("console faces", sel.sum(), "of", len(faces))
cn = n[sel]
cc = centroids[sel]

# 屏幕面：法线接近水平向上倾斜 20°（|ny| 在 0.2..0.5），且朝 +Z（nz>0）或朝 -Z
for label, cond in [
    ("朝 +Z 倾斜", (cn[:, 2] > 0.5) & (np.abs(cn[:, 1]) > 0.15)),
    ("朝 -Z 倾斜", (cn[:, 2] < -0.5) & (np.abs(cn[:, 1]) > 0.15)),
    ("竖直朝 +Z", (cn[:, 2] > 0.8) & (np.abs(cn[:, 1]) < 0.15)),
    ("朝上", cn[:, 1] > 0.8),
]:
    sub = cc[cond]
    nn = cn[cond]
    if len(sub) == 0:
        print(label, "none")
        continue
    print(
        label,
        f"n={len(sub)} "
        f"x=({sub[:,0].min():.3f},{sub[:,0].max():.3f}) "
        f"y=({sub[:,1].min():.3f},{sub[:,1].max():.3f}) "
        f"z=({sub[:,2].min():.3f},{sub[:,2].max():.3f}) "
        f"n_mean={np.round(nn.mean(axis=0),3)} "
        f"area={0.5*norm[sel][cond.astype(bool)].sum():.4f}"
        if False
        else f"n={len(sub)} "
        f"x=({sub[:,0].min():.3f},{sub[:,0].max():.3f}) "
        f"y=({sub[:,1].min():.3f},{sub[:,1].max():.3f}) "
        f"z=({sub[:,2].min():.3f},{sub[:,2].max():.3f}) "
        f"n_mean={np.round(nn.mean(axis=0),3)}"
    )
