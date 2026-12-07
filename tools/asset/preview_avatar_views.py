"""从 VRM / GLB 出正交四视图（CPU 光栅化），用于快速判读候选角色形象。

用法：
    python tools/asset/preview_avatar_views.py <model.vrm|.glb> <输出目录前缀>

输出：`<前缀>-front.png` / `-side.png` / `-back.png` / `-iso.png` / `-head.png`

为什么不用 Blender：本机没有 Blender，且这里的判据只是「轮廓、比例、贴图」，
不需要 PBR。逐网格取贴图在面心的颜色 + 平面明暗（Lambert 近似），足以对比候选模型。

VRM 0.x 是带 VRM 扩展的 glTF 二进制，trimesh 能直接读；材质按 `pbrMetallicRoughness`
的 `baseColorTexture` / `baseColorFactor` 取色，拿不到贴图时用中性灰。

注意：颜色偏暗只说明这里没有 gamma / 环境光，不代表资产本身偏暗。
"""

import os
import sys

import numpy as np
import trimesh
from PIL import Image


# 输出画布边长（像素）。900 够看轮廓与五官位置，再大只是文件更大。
CANVAS_PX = 900

# 整体提亮倍数（无单位）。VRM 贴图多为中低明度，屏幕上按 0.55–1.0 的明暗再乘一遍会过暗。
BRIGHTNESS_GAIN = 1.75

# 卡通着色（`--shading toon`）参数。
#
# 主光方向（世界空间，指向光源）：左上前方。这里只需要一个能同时照亮脸与身体的方位，
# 用来判断"明暗会不会被切成色阶"，不追求与运行时光照一致。
TOON_KEY_LIGHT = np.array([-0.45, 0.75, 0.55], dtype=np.float32)

# 色阶档数：3 档（亮 / 中 / 暗）是动画赛璐璐最常见的档数。
# 2 档太硬（脸颊会整块塌下去），4 档以上又接近平滑 Lambert、看不出色阶。
TOON_BANDS = 3

# 最暗一档的亮度乘数。0.55 ≈ 阴影面仍能看清五官与衣纹，不至于变成剪影。
TOON_DARK_LEVEL = 0.55


def _face_colors(geometry):
    """返回每个三角面的 RGB（0–1），以及是否有可用贴图。"""
    count = len(geometry.faces)
    uv = getattr(geometry.visual, "uv", None)
    material = getattr(geometry.visual, "material", None)
    texture = getattr(material, "baseColorTexture", None) if material is not None else None
    if texture is not None and uv is not None and len(uv) == len(geometry.vertices):
        albedo = np.asarray(texture.convert("RGB"), dtype=np.float32) / 255.0
        height, width, _ = albedo.shape
        face_uv = uv[geometry.faces].mean(axis=1)
        px = np.clip((face_uv[:, 0] % 1.0) * (width - 1), 0, width - 1).astype(int)
        py = np.clip((1.0 - (face_uv[:, 1] % 1.0)) * (height - 1), 0, height - 1).astype(int)
        return albedo[py, px], True
    if material is not None and getattr(material, "baseColorFactor", None) is not None:
        factor = np.asarray(material.baseColorFactor, dtype=np.float32).reshape(-1)
        return np.tile(factor[:3], (count, 1)), False
    return np.full((count, 3), 0.62, dtype=np.float32), False


def _scene_meshes(scene):
    """把场景摊平成 [(三角形顶点(N,3,3), 面颜色(N,3))]，含节点变换。"""
    result = []
    for node_name in scene.graph.nodes_geometry:
        transform, geometry_name = scene.graph[node_name]
        geometry = scene.geometry[geometry_name]
        if not hasattr(geometry, "faces") or len(geometry.faces) == 0:
            continue
        vertices = trimesh.transform_points(geometry.vertices, transform)
        triangles = vertices[geometry.faces]
        colors, _ = _face_colors(geometry)
        result.append((triangles, colors, geometry.face_normals @ transform[:3, :3].T))
    return result


def _shade_factor(dot_to_eye, normal, shading):
    """返回一个三角面的亮度乘数（已含整体提亮）。

    `lambert`：按"面朝向相机"的平滑明暗，用于快速判读形体（不代表运行时光照）。
    `toon`：用固定的世界主光算一条 N·L，再量化成 [TOON_BANDS] 档 —— 近似"赛璐璐材质"
    会把连续明暗切成色阶的效果，用来判断"要不要往这个方向做"。
    """
    if shading == "toon":
        lambert = float(np.dot(normal, TOON_KEY_LIGHT))
        lambert = max(0.0, min(1.0, lambert))
        band = min(TOON_BANDS - 1, int(lambert * TOON_BANDS))
        # 最暗档抬到 TOON_DARK_LEVEL，最亮档 = 1；中间档线性落在两者之间。
        level = TOON_DARK_LEVEL + (1.0 - TOON_DARK_LEVEL) * (band / max(1, TOON_BANDS - 1))
        return level * BRIGHTNESS_GAIN
    return (0.55 + 0.45 * float(dot_to_eye)) * BRIGHTNESS_GAIN


def render(meshes, eye_direction, up_hint, out_path, center, span, shading="lambert"):
    """正交投影 + z-buffer 光栅化一帧；span 是画面覆盖的世界尺寸（米）。"""
    eye = np.asarray(eye_direction, dtype=float)
    eye /= np.linalg.norm(eye)
    up = np.asarray(up_hint, dtype=float)
    up -= eye * np.dot(up, eye)
    up /= np.linalg.norm(up)
    right = np.cross(up, eye)

    image = np.zeros((CANVAS_PX, CANVAS_PX, 3), dtype=np.float32) + 0.09
    depth = np.full((CANVAS_PX, CANVAS_PX), -1e9, dtype=np.float32)

    for triangles, colors, normals in meshes:
        local = triangles - center
        screen_x = (local @ right) / span * CANVAS_PX + CANVAS_PX / 2
        screen_y = CANVAS_PX / 2 - (local @ up) / span * CANVAS_PX
        depth_axis = local @ eye
        facing = np.abs(normals @ eye)
        for index in range(len(triangles)):
            sx = screen_x[index]
            sy = screen_y[index]
            sz = depth_axis[index]
            x0 = max(0, int(sx.min()) - 1)
            x1 = min(CANVAS_PX - 1, int(sx.max()) + 1)
            y0 = max(0, int(sy.min()) - 1)
            y1 = min(CANVAS_PX - 1, int(sy.max()) + 1)
            if x1 <= x0 or y1 <= y0:
                continue
            grid_x, grid_y = np.meshgrid(np.arange(x0, x1 + 1), np.arange(y0, y1 + 1))
            det = (sy[1] - sy[2]) * (sx[0] - sx[2]) + (sx[2] - sx[1]) * (sy[0] - sy[2])
            if abs(det) < 1e-9:
                continue
            w0 = ((sy[1] - sy[2]) * (grid_x - sx[2]) + (sx[2] - sx[1]) * (grid_y - sy[2])) / det
            w1 = ((sy[2] - sy[0]) * (grid_x - sx[2]) + (sx[0] - sx[2]) * (grid_y - sy[2])) / det
            w2 = 1.0 - w0 - w1
            inside = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
            if not inside.any():
                continue
            zz = w0 * sz[0] + w1 * sz[1] + w2 * sz[2]
            region = depth[y0:y1 + 1, x0:x1 + 1]
            closer = inside & (zz > region)
            if not closer.any():
                continue
            region[closer] = zz[closer]
            # 贴图本身已是 sRGB 显示值，这里只做平面明暗 + 整体提亮；不提亮的话暗色衣装会糊进背景。
            shade = _shade_factor(facing[index], normals[index], shading)
            image[y0:y1 + 1, x0:x1 + 1][closer] = np.clip(colors[index] * shade, 0, 1)
    Image.fromarray((image * 255).astype(np.uint8)).save(out_path)
    print("wrote", out_path)


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 1
    source_path = sys.argv[1]
    prefix = sys.argv[2]
    # `--shading toon` 出"色阶版"对照图；默认 lambert 保持与历史图一致。
    shading = "toon" if "--shading" in sys.argv and sys.argv[sys.argv.index("--shading") + 1] == "toon" else "lambert"

    # .vrm 就是带 VRM 扩展的 glTF 二进制，但 trimesh 按扩展名分派会拒绝，这里强制走 glb 加载器。
    scene = trimesh.load(source_path, file_type="glb")
    if not hasattr(scene, "graph"):
        scene = trimesh.Scene(scene)
    meshes = _scene_meshes(scene)
    if not meshes:
        print("没有可渲染的网格")
        return 1

    all_triangles = np.concatenate([item[0] for item in meshes])
    low = all_triangles.reshape(-1, 3).min(axis=0)
    high = all_triangles.reshape(-1, 3).max(axis=0)
    center = (low + high) / 2.0
    height = float(high[1] - low[1])
    print("包围盒 min", low.round(4).tolist(), "max", high.round(4).tolist())
    print("三角面", sum(len(item[0]) for item in meshes), "网格数", len(meshes))

    body_span = height * 1.05
    views = {
        "front": ((0.0, 0.0, 1.0), (0.0, 1.0, 0.0)),
        "side": ((1.0, 0.0, 0.0), (0.0, 1.0, 0.0)),
        "back": ((0.0, 0.0, -1.0), (0.0, 1.0, 0.0)),
        "iso": ((0.9, 0.35, 0.9), (0.0, 1.0, 0.0)),
    }
    for name, (eye, up) in views.items():
        render(meshes, eye, up, f"{prefix}-{name}.png", center, body_span, shading)

    head_center = np.array([center[0], high[1] - height * 0.09, center[2]])
    render(meshes, (0.0, 0.0, 1.0), (0.0, 1.0, 0.0), f"{prefix}-head.png", head_center, height * 0.34, shading)
    return 0


if __name__ == "__main__":
    sys.exit(main())
