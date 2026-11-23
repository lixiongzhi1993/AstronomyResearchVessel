"""用 PIL 画星图桌的三视图 + 一张简单着色透视（取证用，看完即删）。"""
import numpy as np
import trimesh
from PIL import Image, ImageDraw

path = r"tools/tripo3d/out/starmap/hologram_table/v1.glb"
scene = trimesh.load(path, force="scene")
verts_list = []
faces_list = []
offset = 0
for g in scene.geometry.values():
    verts_list.append(np.asarray(g.vertices, dtype=np.float64))
    faces_list.append(np.asarray(g.faces) + offset)
    offset += len(g.vertices)
verts = np.concatenate(verts_list)
faces = np.concatenate(faces_list)
tri = verts[faces]

SCALE = 700  # px / m
MARGIN = 40

def project(i, j, flip_j=True):
    a = tri[:, :, i]
    b = tri[:, :, j]
    if flip_j:
        b = -b
    return a, b

def draw_view(i, j, title, flip_j=True):
    a, b = project(i, j, flip_j)
    amin, amax = a.min(), a.max()
    bmin, bmax = b.min(), b.max()
    w = int((amax - amin) * SCALE) + 2 * MARGIN
    h = int((bmax - bmin) * SCALE) + 2 * MARGIN
    img = Image.new("RGB", (w, h), "white")
    d = ImageDraw.Draw(img)
    for k in range(len(a)):
        pts = []
        for p in range(3):
            x = MARGIN + (a[k, p] - amin) * SCALE
            y = MARGIN + (b[k, p] - bmin) * SCALE
            pts.append((x, y))
        d.polygon(pts, outline=(40, 40, 40))
    d.text((10, 10), title, fill=(0, 0, 0))
    return img

img_xz = draw_view(0, 2, "XZ top view (+X right, -Z up)")
img_xy = draw_view(0, 1, "XY front view (+X right, +Y up)", flip_j=False)
img_zy = draw_view(2, 1, "ZY side view (+Z right, +Y up)", flip_j=False)

# 拼接
total_w = img_xz.width + img_xy.width + img_zy.width
max_h = max(img_xz.height, img_xy.height, img_zy.height)
canvas = Image.new("RGB", (total_w, max_h), "white")
x = 0
for im in (img_xz, img_xy, img_zy):
    canvas.paste(im, (x, 0))
    x += im.width
out = r"tools/tripo3d/out/starmap/hologram_table/v1-views.png"
canvas.save(out)
print("saved", out, canvas.size)
