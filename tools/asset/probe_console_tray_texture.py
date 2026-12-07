"""一次性取证脚本：用**贴图取样**找出 `console.glb` 上两块压暗的圆形托盘盘面。

原理：GLB 带 baseColor 贴图，托盘在贴图里是压暗的圆。逐顶点按 UV 取样，取"明显更暗"
且位于上表面（法线朝上、y 接近上表面）的顶点，按 XZ 聚类，输出两块盘的圆心与半径。
用完即可删；不参与构建。
"""

import numpy as np
import trimesh
from PIL import Image

GLB = "app/src/main/assets/cockpit/console.glb"


def main():
    scene = trimesh.load(GLB)
    geo = list(scene.geometry.values())[
        0
    ]  # noqa: E501 - 只有一个节点
    mesh = scene.to_geometry()
    texture = geo.visual.material.baseColorTexture
    uv = geo.visual.uv
    print("贴图", texture.size, "顶点", len(mesh.vertices))

    tex = np.asarray(texture.convert("RGB")).astype(float) / 255.0
    th, tw = tex.shape[:2]
    cols = np.empty((len(uv), 3))
    cols[:] = np.nan
    # 逐面取样再摊到顶点：顶点 UV 直接可用（只有一个几何）
    vcols = np.zeros((len(uv), 3))
    cnt = np.zeros(len(uv))
    for tri in geo.faces:
        for v in tri:
            u, w = uv[v]
            x = int(np.clip(u % 1.0 * (tw - 1), 0, tw - 1))
            y = int(np.clip((1.0 - w % 1.0) * (th - 1), 0, th - 1))
            vcols[v] += tex[y, x]
            cnt[v] += 1
    cnt[cnt == 0] = 1
    vcols /= cnt[:, None]
    lum = vcols.mean(axis=1)

    verts = geo.vertices  # 与 uv 同索引
    print("亮度分位", np.round(np.percentile(lum, [1, 5, 25, 50, 75, 95, 99]), 3))

    dark = lum < np.percentile(lum, 35)
    # 只看"上表面"：法线朝上（用面法线取顶点所属面的平均 y 分量）
    fn = geo.face_normals
    up = np.zeros(len(verts))
    upc = np.zeros(len(verts))
    for f, tri in enumerate(geo.faces):
        for v in tri:
            up[v] += fn[f][1]
            upc[v] += 1
    upc[upc == 0] = 1
    up /= upc
    cand = dark & (up > 0.5)
    print("候选顶点", int(cand.sum()))

    pts = verts[cand][:, [0, 2]]
    # 简单聚类：按 x 分左右两簇（两块盘在 z 上是 ±0.32）
    for label, sel in (("z<0 右盘", pts[:, 1] < 0), ("z>0 左盘", pts[:, 1] > 0)):
        sub = pts[sel]
        if len(sub) < 20:
            print(label, "点太少", len(sub))
            continue
        cx, cz = sub.mean(axis=0)
        r = np.max(np.hypot(sub[:, 0] - cx, sub[:, 1] - cz))
        r90 = np.percentile(np.hypot(sub[:, 0] - cx, sub[:, 1] - cz), 95)
        print(
            "%s: 顶点=%d 圆心=(x=%.4f, z=%.4f) 最大半径=%.4f p95半径=%.4f"
            % (label, len(sub), cx, cz, r, r90)
        )
        # 圆心处的表面高度
        ys = verts[cand][sel][:, 1]
        print("    该簇 y 分位", np.round(np.percentile(ys, [5, 50, 95]), 4))


if __name__ == "__main__":
    main()
