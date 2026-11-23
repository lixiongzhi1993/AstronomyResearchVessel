"""软件光栅渲染星图桌 GLB（无第三方渲染库；取证用，看完删）。

- 透视相机 + z-buffer + 面法线 Lambert
- 输出 3 张：斜视（玩家视角）、俯视、正视
"""
import numpy as np
import trimesh
from PIL import Image

PATH = r"tools/tripo3d/out/starmap/hologram_table/v1.glb"
W, H = 900, 700
FOV = 45.0

scene = trimesh.load(PATH, force="scene")
verts_list, faces_list, offset = [], [], 0
for g in scene.geometry.values():
    verts_list.append(np.asarray(g.vertices, dtype=np.float64))
    faces_list.append(np.asarray(g.faces) + offset)
    offset += len(g.vertices)
verts = np.concatenate(verts_list)
faces = np.concatenate(faces_list)
tri = verts[faces]

center = verts.mean(axis=0)
radius = np.linalg.norm(verts - center, axis=1).max()


def render(eye, target, up_hint=np.array([0.0, 1.0, 0.0]), name="out.png", base=(0.82, 0.84, 0.88)):
    eye = np.array(eye, dtype=np.float64)
    target = np.array(target, dtype=np.float64)
    fwd = target - eye
    fwd /= np.linalg.norm(fwd)
    right = np.cross(fwd, up_hint)
    if np.linalg.norm(right) < 1e-6:
        right = np.array([1.0, 0.0, 0.0])
    right /= np.linalg.norm(right)
    up = np.cross(right, fwd)

    f = 1.0 / np.tan(np.radians(FOV) * 0.5)
    rel = tri - eye
    cam = np.stack(
        [rel @ right, rel @ up, rel @ fwd], axis=-1
    )  # (n,3,3) per-vertex camera coords
    z = cam[:, :, 2]
    if (z <= 0.01).any():
        # 有点在相机后面：整体跳过（取证用，不需要裁剪）
        print("warn: vertex behind camera, skip", name)
        return
    xs = cam[:, :, 0] / cam[:, :, 2] * f
    ys = cam[:, :, 1] / cam[:, :, 2] * f
    px = (xs * 0.5 + 0.5) * W
    py = (1.0 - (ys * 0.5 + 0.5)) * H

    # 面法线光照
    n = np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0])
    n /= np.maximum(np.linalg.norm(n, axis=1, keepdims=True), 1e-12)
    light = np.array([0.4, 0.9, 0.5])
    light /= np.linalg.norm(light)
    shade = 0.35 + 0.65 * np.clip(n @ light, 0, 1)
    colors = np.clip(np.array(base)[None, :] * shade[:, None], 0, 1)

    img = np.ones((H, W, 3), dtype=np.float64)
    zbuf = np.full((H, W), np.inf)

    for t in range(len(faces)):
        x0, x1, x2 = px[t]
        y0, y1, y2 = py[t]
        minx = max(int(np.floor(min(x0, x1, x2))), 0)
        maxx = min(int(np.ceil(max(x0, x1, x2))), W - 1)
        miny = max(int(np.floor(min(y0, y1, y2))), 0)
        maxy = min(int(np.ceil(max(y0, y1, y2))), H - 1)
        if maxx <= minx or maxy <= miny:
            continue
        ygrid, xgrid = np.mgrid[miny : maxy + 1, minx : maxx + 1]
        den = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
        if abs(den) < 1e-9:
            continue
        w0 = ((y1 - y2) * (xgrid - x2) + (x2 - x1) * (ygrid - y2)) / den
        w1 = ((y2 - y0) * (xgrid - x2) + (x0 - x2) * (ygrid - y2)) / den
        w2 = 1.0 - w0 - w1
        mask = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
        if not mask.any():
            continue
        depth = w0 * z[t, 0] + w1 * z[t, 1] + w2 * z[t, 2]
        sub_z = zbuf[miny : maxy + 1, minx : maxx + 1]
        better = mask & (depth < sub_z)
        if not better.any():
            continue
        sub_z[better] = depth[better]
        sub_img = img[miny : maxy + 1, minx : maxx + 1]
        sub_img[better] = colors[t]

    Image.fromarray((img * 255).astype(np.uint8)).save(
        rf"tools/tripo3d/out/starmap/hologram_table/{name}"
    )
    print("saved", name)


# 玩家视角（Stage：桌子在 -Z 前方 1.05 m，眼在 1.6 m 高）
render((0.0, 1.55, 0.05), (0.0, 0.25, -0.35), name="v1-eye.png")
render((0.0, 1.6, 0.0), (0.0, 0.0, 0.0), name="v1-top.png", up_hint=np.array([0.0, 0.0, -1.0]))
render((0.0, 0.35, 1.6), (0.0, 0.15, 0.0), name="v1-front.png")
render((0.9, 0.9, 1.1), (0.0, 0.15, -0.1), name="v1-iso.png")
