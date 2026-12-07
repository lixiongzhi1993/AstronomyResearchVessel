"""一次性取证脚本：用**贴图里的暗色圆**定位 `console.glb` 的两块托盘盘面（模型坐标）。

做法：贴图是 UV 图集，托盘在贴图里是压暗的圆。先在图集里找暗色连通域，再把
"UV 质心落在该暗域里的面"映射回三维，按 XZ 求圆心与半径。这样得到的是**模型坐标**，
与渲染 / 相机无关。

用法：python tools/asset/probe_console_tray_blobs.py
用完即可删；不参与构建。
"""

import numpy as np
import trimesh
from scipy import ndimage

GLB = "app/src/main/assets/cockpit/console.glb"


def main():
    scene = trimesh.load(GLB)
    geo = list(scene.geometry.values())[0]
    texture = geo.visual.material.baseColorTexture
    tex = np.asarray(texture.convert("RGB")).astype(float) / 255.0
    th, tw = tex.shape[:2]
    lum = tex.mean(axis=2)
    uv = geo.visual.uv
    verts = geo.vertices
    faces = geo.faces
    normals = geo.face_normals

    dark = lum < 0.30
    labels, count = ndimage.label(dark)
    sizes = ndimage.sum(dark, labels, range(1, count + 1))
    order = np.argsort(sizes)[::-1]
    print("贴图暗域数", count, "最大几块的面积", [int(sizes[i]) for i in order[:8]])

    # 面 → UV 像素坐标
    fu = (uv[:, 0] % 1.0) * (tw - 1)
    fv = (1.0 - uv[:, 1] % 1.0) * (th - 1)
    face_u = fu[faces].mean(axis=1)
    face_v = fv[faces].mean(axis=1)
    face_label = labels[np.clip(face_v.astype(int), 0, th - 1), np.clip(face_u.astype(int), 0, tw - 1)]

    for rank, blob in enumerate(order[:8]):
        blob_id = blob + 1
        sel = face_label == blob_id
        if sel.sum() < 20:
            print("blob#%d 面积=%d 面数=%d（太少，跳过）" % (rank, sizes[blob], sel.sum()))
            continue
        pts = verts[faces[sel]].reshape(-1, 3)
        # 只取上表面（面法线朝上）的点
        up = normals[sel]
        upface = faces[sel][up[:, 1] > 0.3]
        if len(upface) == 0:
            print("blob#%d 面积=%d 面数=%d（没有朝上的面）" % (rank, sizes[blob], sel.sum()))
            continue
        pts = verts[upface].reshape(-1, 3)
        cx, cz = pts[:, 0].mean(), pts[:, 2].mean()
        dist = np.hypot(pts[:, 0] - cx, pts[:, 2] - cz)
        print(
            "blob#%d 面积=%d 面数=%d 朝上面=%d → 圆心=(x=%.4f, z=%.4f) 半径p95=%.4f 最大=%.4f "
            "y中位=%.4f y范围=[%.4f,%.4f]"
            % (
                rank,
                sizes[blob],
                sel.sum(),
                len(upface),
                cx,
                cz,
                np.percentile(dist, 95),
                dist.max(),
                np.median(pts[:, 1]),
                pts[:, 1].min(),
                pts[:, 1].max(),
            )
        )


if __name__ == "__main__":
    main()
