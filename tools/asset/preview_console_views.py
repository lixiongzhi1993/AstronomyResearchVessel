"""一次性取证脚本：用 CPU 正交渲染 `console.glb`（顶视 / 前视 / 等轴），看中间屏在哪。

用法：python tools/asset/preview_console_views.py
输出：tools/asset/out_console_*.png
"""

import numpy as np
import trimesh
from PIL import Image

GLB = "app/src/main/assets/cockpit/console.glb"
SIZE = 900


def render(mesh, eye_dir, up_hint, out, center=None, span=0.62):
    eye = np.asarray(eye_dir, dtype=float)
    eye /= np.linalg.norm(eye)
    up = np.asarray(up_hint, dtype=float)
    up = up - eye * np.dot(up, eye)
    up /= np.linalg.norm(up)
    right = np.cross(up, eye)
    if center is None:
        center = mesh.triangles_center.mean(axis=0)

    image = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    depth = np.full((SIZE, SIZE), -1e9, dtype=np.float32)

    tris = mesh.triangles
    normals = mesh.face_normals
    uv = mesh.visual.uv
    albedo = np.asarray(mesh.visual.material.baseColorTexture.convert("RGB"), dtype=np.float32) / 255.0
    ah, aw, _ = albedo.shape
    face_uv = uv[mesh.faces].mean(axis=1)
    ax = np.clip((face_uv[:, 0] % 1) * (aw - 1), 0, aw - 1).astype(int)
    ay = np.clip((1 - (face_uv[:, 1] % 1)) * (ah - 1), 0, ah - 1).astype(int)
    face_color = albedo[ay, ax]

    for k in range(len(tris)):
        p = tris[k] - center
        sx = (p @ right) / span * (SIZE / 2) + SIZE / 2
        sy = SIZE / 2 - (p @ up) / span * (SIZE / 2)
        z = p @ eye
        if z.max() < -0.25 or z.min() > 0.25:
            continue
        x0 = max(0, int(sx.min()) - 1)
        x1 = min(SIZE - 1, int(sx.max()) + 1)
        y0 = max(0, int(sy.min()) - 1)
        y1 = min(SIZE - 1, int(sy.max()) + 1)
        if x1 <= x0 or y1 <= y0:
            continue
        xs, ys = np.meshgrid(np.arange(x0, x1 + 1), np.arange(y0, y1 + 1))
        x0t, y0t = sx[0], sy[0]
        x1t, y1t = sx[1], sy[1]
        x2t, y2t = sx[2], sy[2]
        det = (y1t - y2t) * (x0t - x2t) + (x2t - x1t) * (y0t - y2t)
        if abs(det) < 1e-9:
            continue
        w0 = ((y1t - y2t) * (xs - x2t) + (x2t - x1t) * (ys - y2t)) / det
        w1 = ((y2t - y0t) * (xs - x2t) + (x0t - x2t) * (ys - y2t)) / det
        w2 = 1 - w0 - w1
        inside = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
        if not inside.any():
            continue
        zz = w0 * z[0] + w1 * z[1] + w2 * z[2]
        region_depth = depth[y0:y1 + 1, x0:x1 + 1]
        closer = inside & (zz > region_depth)
        if not closer.any():
            continue
        region_depth[closer] = zz[closer]
        light = abs(float(np.dot(normals[k], eye))) * 0.75 + 0.25
        color = np.clip(face_color[k] * light, 0, 1)
        image[y0:y1 + 1, x0:x1 + 1][closer] = color
    Image.fromarray((image * 255).astype(np.uint8)).save(out)
    print("wrote", out)


def main():
    scene = trimesh.load(GLB)
    mesh = scene.to_geometry()
    render(mesh, (1.0, 0.25, 0.0), (0, 1, 0), "tools/asset/out_console_front.png")
    render(mesh, (0.4, 1.0, 0.0), (1, 0, 0), "tools/asset/out_console_top.png")
    render(mesh, (1.0, 0.8, 0.7), (0, 1, 0), "tools/asset/out_console_iso.png")


if __name__ == "__main__":
    main()
