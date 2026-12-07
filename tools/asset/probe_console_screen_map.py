"""一次性取证脚本：把 `console.glb` 顶面（朝玩家的斜面）的**贴图亮度**画成 ASCII 图。

用来定位中间黑色屏幕的矩形范围。用法：python tools/asset/probe_console_screen_map.py
"""

import numpy as np
import trimesh

GLB = "app/src/main/assets/cockpit/console.glb"


def main():
    scene = trimesh.load(GLB)
    mesh = scene.to_geometry()
    uv = mesh.visual.uv
    material = mesh.visual.material
    image = getattr(material, "image", None) or material.baseColorTexture
    img = np.asarray(image.convert("RGB"), dtype=np.float32) / 255.0
    h, w, _ = img.shape

    normals = mesh.face_normals
    centers = mesh.triangles_center
    # 顶面：法线朝上且朝玩家
    top = (normals[:, 1] > 0.7) & (normals[:, 0] > 0.2)
    index = np.where(top)[0]
    print("top faces", len(index), "area", mesh.area_faces[index].sum())

    normal = np.array([0.4182, 0.9082, 0.0])
    right = np.array([0.0, 0.0, 1.0])
    up = np.cross(right, normal)
    center = np.array([0.02, 0.05, 0.0])

    rel = centers[index] - center
    u = rel @ right
    v = rel @ up
    tris = mesh.faces[index]
    face_uv = uv[tris].mean(axis=1)
    xs = np.clip((face_uv[:, 0] % 1.0) * (w - 1), 0, w - 1).astype(int)
    ys = np.clip((1.0 - (face_uv[:, 1] % 1.0)) * (h - 1), 0, h - 1).astype(int)
    lum = img[ys, xs].mean(axis=1)

    nu, nv = 56, 36
    u0, u1 = -0.28, 0.28
    v0, v1 = -0.22, 0.22
    grid = np.full((nv, nu), np.nan)
    for uu, vv, ll in zip(u, v, lum):
        i = int((uu - u0) / (u1 - u0) * (nu - 1))
        k = int((vv - v0) / (v1 - v0) * (nv - 1))
        if 0 <= i < nu and 0 <= k < nv:
            if np.isnan(grid[k, i]) or ll < grid[k, i]:
                grid[k, i] = ll
    chars = " .:-=+*#%@"
    print("luminance map（行 = up 方向，列 = z 方向；越暗越空）")
    for k in range(nv - 1, -1, -1):
        row = ""
        for i in range(nu):
            value = grid[k, i]
            row += " " if np.isnan(value) else chars[min(9, int(value * 9.999))]
        print("%+.3f|%s|" % (v0 + (v1 - v0) * k / (nv - 1), row))
    print("        z: %.3f .. %.3f" % (u0, u1))

    # 暗区（<0.08）在平面上的包围盒
    dark = lum < 0.08
    print("dark faces", dark.sum(), "area", mesh.area_faces[index][dark].sum())
    if dark.any():
        print("dark u %.4f..%.4f  v %.4f..%.4f" % (u[dark].min(), u[dark].max(), v[dark].min(), v[dark].max()))
        print("dark centroid u=%.4f v=%.4f" % (u[dark].mean(), v[dark].mean()))
        p = center + right * u[dark].mean() + up * v[dark].mean()
        print("dark centroid local", np.round(p, 4).tolist())


if __name__ == "__main__":
    main()
