"""一次性取证脚本：量 `console.glb` **中间黑色屏幕**的模型局部平面（中心 / 法线 / 宽高）。

用法：python tools/asset/probe_console_screen.py
输出：候选面的法线、中心、包围盒、宽高（模型局部米），以及贴图暗区统计。

判据：中间屏是仪表台斜面上一块**朝玩家（+X）且上仰**的深色矩形。做法：
1. 读贴图，找暗像素（RGB 都低）；
2. 只看法线朝 +X、|normal.y| 在 0.7..1 之间的三角面；
3. 取 UV 质心落在暗区内的面，按面积加权求中心与平均法线；
4. 在主方向上投影求宽高。
用完即可删；不参与构建。
"""

import numpy as np
import trimesh

GLB = "app/src/main/assets/cockpit/console.glb"


def load():
    scene = trimesh.load(GLB)
    mesh = scene.to_geometry()
    return mesh


def texture_darkness(mesh):
    """返回 (uv, 每个三角面的平均亮度 0..1)；没有贴图时返回 None。"""
    uv = getattr(mesh.visual, "uv", None)
    if uv is None:
        return None
    image = None
    mat = getattr(mesh.visual, "material", None)
    if mat is not None:
        image = getattr(mat, "image", None)
        base = getattr(mat, "baseColorTexture", None)
        if image is None and base is not None:
            image = base
    if image is None:
        return None
    arr = np.asarray(image.convert("RGB"), dtype=np.float32) / 255.0
    h, w, _ = arr.shape
    tris = mesh.faces
    face_uv = uv[tris].mean(axis=1)
    xs = np.clip((face_uv[:, 0] % 1.0) * (w - 1), 0, w - 1).astype(int)
    # trimesh 的 UV 原点在左下，PIL 图像原点在左上
    ys = np.clip((1.0 - (face_uv[:, 1] % 1.0)) * (h - 1), 0, h - 1).astype(int)
    lum = arr[ys, xs].mean(axis=1)
    return face_uv, lum, arr


def main():
    mesh = load()
    print("bounds", np.round(mesh.bounds, 4).tolist())
    normals = mesh.face_normals
    areas = mesh.area_faces
    centers = mesh.triangles_center
    print("faces", len(normals))

    darkness = texture_darkness(mesh)
    if darkness is None:
        print("no texture / uv")
        face_uv = None
        lum = np.ones(len(normals))
    else:
        face_uv, lum, arr = darkness
        print("texture shape", arr.shape, "darkest faces lum", np.round(np.sort(lum)[:5], 3))

    # 朝向玩家（+X 分量大）且大致朝上（y 正）的面
    facing = normals[:, 0] > 0.25
    top = normals[:, 1] > 0.6
    # 中间区域：夹在两托盘之间
    mid = np.abs(centers[:, 2]) < 0.27
    candidates = np.where(facing & top & mid)[0]
    print("candidates near middle:", len(candidates))
    if len(candidates) == 0:
        return
    order = candidates[np.argsort(-areas[candidates])]
    for index in order[:12]:
        normal = normals[index]
        center = centers[index]
        print(
            "  area=%.5f n=(%.3f,%.3f,%.3f) c=(%.4f,%.4f,%.4f) lum=%.3f"
            % (areas[index], normal[0], normal[1], normal[2], center[0], center[1], center[2], lum[index])
        )

    dark = candidates[lum[candidates] < 0.12]
    print("dark candidate faces:", len(dark), "total area %.5f" % areas[dark].sum())
    if len(dark) == 0:
        dark = candidates[lum[candidates] < 0.2]
        print("fallback <0.2:", len(dark), "total area %.5f" % areas[dark].sum())
    if len(dark) == 0:
        return

    weights = areas[dark]
    center = np.average(centers[dark], axis=0, weights=weights)
    normal = np.average(normals[dark], axis=0, weights=weights)
    normal /= np.linalg.norm(normal)
    print("screen center local =", np.round(center, 4).tolist())
    print("screen normal local =", np.round(normal, 4).tolist())

    # 平面内基：右向 = +Z（跨左右托盘），上向 = normal × right
    right = np.array([0.0, 0.0, 1.0])
    right = right - normal * np.dot(right, normal)
    right /= np.linalg.norm(right)
    up = np.cross(right, normal)
    up /= np.linalg.norm(up)

    points = mesh.triangles[dark].reshape(-1, 3)
    rel = points - center
    u = rel @ right
    v = rel @ up
    print("screen width (Z span) = %.4f  height = %.4f" % (u.max() - u.min(), v.max() - v.min()))
    print("screen u range %.4f .. %.4f  v range %.4f .. %.4f" % (u.min(), u.max(), v.min(), v.max()))

    # 屏幕四周的暗区边界（按暗面顶点）
    print("right axis =", np.round(right, 4).tolist(), "up axis =", np.round(up, 4).tolist())

    # 装配根换算（CockpitLayout：x*s、y*s+0.175、z*s）
    s = 1.0944
    assembly = np.array([center[0] * s, center[1] * s + 0.175, center[2] * s])
    print("screen center assembly =", np.round(assembly, 4).tolist())


if __name__ == "__main__":
    main()
