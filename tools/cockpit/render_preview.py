"""极简软件光栅化预览：把 GLB 渲成 PNG，用来人工判断模型外观是否符合预期。

只做「看外观」这一件事，不追求真实感：
- 支持节点变换、子节点树、基础色因子 / 基础色贴图、逐顶点法线；
- 光照 = 主光 + 天光环境 + 一点高光 + 边缘补光，够分辨深色金属与塑料；
- 正交相机，自动按包围盒取景，背景是深色渐变。

用途：在没有 Blender / GPU 渲染器的机器上，快速确认重涂后的贴图、材质因子、
三角形是否明显破面。不是美术效果图，不要拿它当画面验收依据。
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tripo3d"))
import glb_io  # noqa: E402

COMPONENT_DTYPES = {5120: "<i1", 5121: "<u1", 5122: "<i2", 5123: "<u2", 5125: "<u4", 5126: "<f4"}
COMPONENT_NORM = {5120: 127.0, 5121: 255.0, 5122: 32767.0, 5123: 65535.0}
COMPONENT_COUNT = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}


def read_accessor(doc: dict, binary: bytes, index: int) -> np.ndarray:
    """把 accessor 读成 float 数组；归一化整型按 glTF 规则还原到 [-1, 1] / [0, 1]。"""
    accessor = doc["accessors"][index]
    view = doc["bufferViews"][accessor["bufferView"]]
    raw = glb_io.buffer_view_bytes(doc, binary, accessor["bufferView"])
    comps = COMPONENT_COUNT[accessor["type"]]
    dtype = np.dtype(COMPONENT_DTYPES[accessor["componentType"]])
    base = accessor.get("byteOffset", 0)
    stride = view.get("byteStride", 0)
    count = accessor["count"]
    if stride:
        out = np.zeros((count, comps), dtype=np.float64)
        for row in range(count):
            out[row] = np.frombuffer(raw, dtype=dtype, count=comps, offset=base + row * stride)
    else:
        out = np.frombuffer(raw, dtype=dtype, count=count * comps, offset=base).reshape(count, comps)
    out = out.astype(np.float64)
    if accessor.get("normalized"):
        out /= COMPONENT_NORM[accessor["componentType"]]
        if accessor["componentType"] in (5120, 5122):
            out = np.clip(out, -1.0, 1.0)
    return out


def node_matrix(node: dict) -> np.ndarray:
    """列主序 4x4 变换：T * R * S。"""
    if "matrix" in node:
        return np.array(node["matrix"], dtype=np.float64).reshape(4, 4).T
    translation = np.array(node.get("translation", [0, 0, 0]), dtype=np.float64)
    scale = np.array(node.get("scale", [1, 1, 1]), dtype=np.float64)
    x, y, z, w = node.get("rotation", [0, 0, 0, 1])
    rotation = np.array(
        [
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w), 0],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w), 0],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y), 0],
            [0, 0, 0, 1],
        ],
        dtype=np.float64,
    )
    matrix = np.eye(4)
    matrix[:3, :3] = rotation[:3, :3] * scale
    matrix[:3, 3] = translation
    return matrix


def load_texture(doc: dict, binary: bytes, texture_index: int | None) -> np.ndarray | None:
    """读 baseColor 贴图为 float RGB 数组；没有贴图返回 None。"""
    if texture_index is None:
        return None
    texture = doc["textures"][texture_index]
    image = doc["images"][texture["source"]]
    blob = glb_io.image_bytes(doc, binary, texture["source"])
    import io

    return np.asarray(Image.open(io.BytesIO(blob)).convert("RGB"), dtype=np.float64) / 255.0


def sample_texture(image: np.ndarray, uv: np.ndarray) -> np.ndarray:
    """最近邻采样，v 轴翻转（glTF 约定 v 向下）。"""
    height, width = image.shape[:2]
    x = np.clip((uv[:, 0] % 1.0) * (width - 1), 0, width - 1).astype(int)
    y = np.clip((uv[:, 1] % 1.0) * (height - 1), 0, height - 1).astype(int)
    return image[y, x]


def gather_triangles(doc: dict, binary: bytes) -> list[dict]:
    """遍历场景节点树，输出世界空间三角形（顶点、法线、UV、材质）。"""
    materials = doc.get("materials", [])
    triangles: list[dict] = []

    def walk(node_index: int, parent: np.ndarray) -> None:
        node = doc["nodes"][node_index]
        world = parent @ node_matrix(node)
        if "mesh" in node:
            mesh = doc["meshes"][node["mesh"]]
            for primitive in mesh["primitives"]:
                if primitive.get("mode", 4) != 4:
                    continue
                attributes = primitive["attributes"]
                positions = read_accessor(doc, binary, attributes["POSITION"])
                normals = (
                    read_accessor(doc, binary, attributes["NORMAL"])
                    if "NORMAL" in attributes
                    else np.zeros_like(positions)
                )
                uvs = (
                    read_accessor(doc, binary, attributes["TEXCOORD_0"])
                    if "TEXCOORD_0" in attributes
                    else np.zeros((len(positions), 2))
                )
                indices = (
                    read_accessor(doc, binary, primitive["indices"]).astype(int).ravel()
                    if "indices" in primitive
                    else np.arange(len(positions))
                )
                material = materials[primitive["material"]] if "material" in primitive else {}
                pbr = material.get("pbrMetallicRoughness", {})
                base = np.array(pbr.get("baseColorFactor", [1, 1, 1, 1])[:3], dtype=np.float64)
                texture = load_texture(
                    doc, binary, pbr["baseColorTexture"]["index"] if "baseColorTexture" in pbr else None
                )
                # metallic / roughness 可能是常量因子，也可能带一张贴图（glTF 规定
                # 最终值 = factor x 贴图通道），这里必须逐顶点采样，否则「预览说有金属光泽」
                # 而真实资产没有金属贴图，或者反过来。
                metallic_factor = float(pbr.get("metallicFactor", 1.0))
                roughness_factor = float(pbr.get("roughnessFactor", 1.0))
                mr_texture = (
                    load_texture(doc, binary, pbr["metallicRoughnessTexture"]["index"])
                    if "metallicRoughnessTexture" in pbr
                    else None
                )
                # 顶点法线用逆转置变换；只取旋转，避免非均匀缩放把方向拉歪。
                normal_matrix = np.linalg.inv(world[:3, :3]).T
                positions_world = positions @ world[:3, :3].T + world[:3, 3]
                normals_world = normals @ normal_matrix.T
                normals_world /= np.maximum(np.linalg.norm(normals_world, axis=1, keepdims=True), 1e-9)

                for start in range(0, len(indices), 3):
                    trio = indices[start : start + 3]
                    if len(trio) < 3:
                        break
                    colors = np.tile(base, (3, 1))
                    if texture is not None:
                        colors = colors * sample_texture(texture, uvs[trio])
                    metallic = np.full((3, 1), metallic_factor)
                    roughness = np.full((3, 1), roughness_factor)
                    if mr_texture is not None:
                        sampled = sample_texture(mr_texture, uvs[trio])
                        roughness = roughness * sampled[:, 1:2]  # G = roughness
                        metallic = metallic * sampled[:, 2:3]  # B = metallic
                    triangles.append(
                        {
                            "positions": positions_world[trio],
                            "normals": normals_world[trio],
                            "colors": colors,
                            "metallic": metallic,
                            "roughness": roughness,
                            "double_sided": bool(material.get("doubleSided", False)),
                            "emissive": np.array(material.get("emissiveFactor", [0, 0, 0]), dtype=np.float64),
                        }
                    )
        for child in node.get("children", []):
            walk(child, world)

    for scene in doc.get("scenes", [{"nodes": []}]):
        for root in scene.get("nodes", []):
            walk(root, np.eye(4))
    return triangles


def interpolate_vertex_scalar(values, w0: np.ndarray, w1: np.ndarray, w2: np.ndarray) -> np.ndarray:
    """把逐顶点标量（形状 (3,1) 或单值）插值成逐像素数组。

    clay 模式会把 `metallic` / `roughness` 覆盖成常数，所以这里同时接受
    单值输入：形状 (1,) 或标量都按「整片统一值」处理。
    """
    array = np.asarray(values, dtype=np.float64)
    if array.ndim == 0 or array.shape[0] == 1:
        return np.full((len(w0), 1), float(array.reshape(-1)[0]))
    return w0[:, None] * array[0] + w1[:, None] * array[1] + w2[:, None] * array[2]


def camera_rays(yaw_deg: float, pitch_deg: float) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """正交相机的右 / 上 / 视线方向（单位向量，世界坐标）。"""
    yaw = np.radians(yaw_deg)
    pitch = np.radians(pitch_deg)
    forward = np.array([np.cos(pitch) * np.cos(yaw), np.sin(pitch), np.cos(pitch) * np.sin(yaw)])
    right = np.cross(np.array([0.0, 1.0, 0.0]), forward)
    right /= np.linalg.norm(right)
    up = np.cross(forward, right)
    return right, up, forward


# 两盏平行光 + 一个解析环境。数值是「看起来对」的固定值，不追求物理量纲：
# 目的是让「同一网格换材质参数」产生可判读的差异，而不是复现某个具体场景。
LIGHT_DIRECTIONS = (
    ((-0.45, 0.75, -0.5), 2.35),   # 主光：左上前方
    ((0.60, 0.15, 0.75), 0.80),    # 补光：右后方，压掉死黑
)
# 环境：上方天光（偏冷）+ 下方地面反光（偏暖灰）。真引擎里由 IBL 提供，
# 这里用一个渐变近似，好让金属有「上亮下暗」的反射结构。
ENV_SKY = np.array([0.34, 0.38, 0.45])
ENV_GROUND = np.array([0.11, 0.10, 0.10])

lights = []
for raw_direction, intensity in LIGHT_DIRECTIONS:
    direction = np.array(raw_direction, dtype=np.float64)
    direction /= np.linalg.norm(direction)
    lights.append((direction, intensity))
env_sky = ENV_SKY
env_ground = ENV_GROUND


def shade_cook_torrance(
    normals: np.ndarray,
    view_direction: np.ndarray,
    base_color: np.ndarray,
    metallic: np.ndarray,
    roughness: np.ndarray,
    light_list: list[tuple[np.ndarray, float]],
    sky: np.ndarray,
    ground: np.ndarray,
) -> np.ndarray:
    """Cook-Torrance（GGX + Schlick）：返回逐像素线性 RGB。

    为什么值得换掉旧的 pow(NdotH) 高光：老公式的强度与粗糙度耦合在一个经验指数里，
    金属度只乘一个常数，结果「调低粗糙度」在金属和橡胶上亮度变化几乎一样，
    没法判断材质分层有没有变好。这里按 PBR 拆开：

    - ``F0 = mix(0.04, baseColor, metallic)`` —— 金属的反射色就是固有色
    - ``kD = (1 - F) * (1 - metallic)`` —— 金属没有漫反射
    - 环境项：漫反射取法线方向的天/地混合，高光取反射方向的天/地混合并按粗糙度
      向均值收敛（粗糙度的本质就是反射模糊度）

    全部是逐像素数组运算，没有分支，保持软件渲染的速度可接受。
    """
    normal = normals / np.maximum(np.linalg.norm(normals, axis=1, keepdims=True), 1e-9)
    view = np.broadcast_to(view_direction, normal.shape)
    view = view / np.maximum(np.linalg.norm(view, axis=1, keepdims=True), 1e-9)
    ndotv = np.clip((normal * view).sum(axis=1, keepdims=True), 1e-4, 1.0)

    f0 = 0.04 + (base_color - 0.04) * metallic
    alpha = np.maximum(roughness * roughness, 1e-4)

    total = np.zeros_like(base_color)
    for light_direction, intensity in light_list:
        light = np.broadcast_to(light_direction, normal.shape)
        ndotl = np.clip((normal * light).sum(axis=1, keepdims=True), 0.0, 1.0)
        half = light + view
        half /= np.maximum(np.linalg.norm(half, axis=1, keepdims=True), 1e-9)
        ndoth = np.clip((normal * half).sum(axis=1, keepdims=True), 0.0, 1.0)
        vdoth = np.clip((view * half).sum(axis=1, keepdims=True), 0.0, 1.0)

        # GGX 法线分布
        distribution = alpha / (np.pi * ((ndoth * ndoth * (alpha - 1.0) + 1.0) ** 2) + 1e-7)
        # Schlick 菲涅尔
        fresnel = f0 + (1.0 - f0) * ((1.0 - vdoth) ** 5)
        # Smith 几何项（Schlick-GGX 近似）
        k = ((roughness + 1.0) ** 2) / 8.0
        geometry = (ndotv / (ndotv * (1.0 - k) + k + 1e-7)) * (
            ndotl / (ndotl * (1.0 - k) + k + 1e-7)
        )
        specular = distribution * fresnel * geometry / (4.0 * ndotv * ndotl + 1e-6)
        diffuse = (1.0 - fresnel) * (1.0 - metallic) * base_color / np.pi
        total += (diffuse + specular) * ndotl * intensity

    # 环境高光：反射方向决定取天还是地；粗糙度把它往「平均环境」拉，等价于模糊反射
    reflection = 2.0 * (normal * view).sum(axis=1, keepdims=True) * normal - view
    up_fraction = np.clip(reflection[:, 1:2] * 0.5 + 0.5, 0.0, 1.0)
    reflected = ground + (sky - ground) * up_fraction
    average = (sky + ground) * 0.5
    blur = np.clip(roughness, 0.0, 1.0)
    reflected = reflected * (1.0 - blur) + average * blur
    fresnel_env = f0 + (np.maximum(1.0 - roughness, f0) - f0) * (
        1.0 - ndotv
    ) ** 5
    total += reflected * fresnel_env

    # 环境漫反射：法线朝上收天光，朝下收地面反光
    irradiance_fraction = np.clip(normal[:, 1:2] * 0.5 + 0.5, 0.0, 1.0)
    irradiance = ground + (sky - ground) * irradiance_fraction
    total += irradiance * (1.0 - metallic) * base_color

    return total


def render(
    triangles: list[dict],
    size: int,
    yaw: float,
    pitch: float,
    background: float,
    albedo_only: bool = False,
    cull_backfaces: bool = False,
) -> Image.Image:
    """正交投影 + Z-buffer + Cook-Torrance 着色，返回 PNG 图像。

    ``cull_backfaces`` 只对材质声明 ``doubleSided = false`` 的三角形生效 —— 这样
    「把双面改成单面是否会露洞」可以直接渲出来看，而不是靠猜。
    """
    points = np.concatenate([t["positions"] for t in triangles])
    center = (points.min(0) + points.max(0)) / 2
    extent = float(np.max(points.max(0) - points.min(0)))

    right, up, forward = camera_rays(yaw, pitch)
    camera_origin = center - forward * extent * 3.0
    scale = size / (extent * 1.18)

    color_buffer = np.zeros((size, size, 3), dtype=np.float64)
    depth_buffer = np.full((size, size), np.inf)
    yy = np.linspace(-1, 1, size)
    gradient = np.clip((yy + 1) / 2, 0, 1)[:, None]
    color_buffer[:] = (background * (1 - gradient[:, :, None]) + background * 0.35 * gradient[:, :, None])

    # 光照与材质在 shade_cook_torrance 里统一处理；这里只留视线方向
    view_direction = -forward

    for triangle in triangles:
        world = triangle["positions"]
        normal = np.cross(world[1] - world[0], world[2] - world[0])
        if np.linalg.norm(normal) < 1e-12:
            continue
        if cull_backfaces and not triangle.get("double_sided", False):
            # 背面剔除：法线背对视线就整片跳过。单面材质下露出的洞会显示成背景，
            # 这正是我们想验证的东西。
            if float(normal @ view_direction) <= 0.0:
                continue
        camera_space = np.stack([(world - camera_origin) @ right, (world - camera_origin) @ up, (world - camera_origin) @ forward], axis=1)
        screen = np.stack([size / 2 + camera_space[:, 0] * scale, size / 2 - camera_space[:, 1] * scale], axis=1)
        depth = camera_space[:, 2]

        min_x = max(int(np.floor(screen[:, 0].min())), 0)
        max_x = min(int(np.ceil(screen[:, 0].max())), size - 1)
        min_y = max(int(np.floor(screen[:, 1].min())), 0)
        max_y = min(int(np.ceil(screen[:, 1].max())), size - 1)
        if min_x > max_x or min_y > max_y:
            continue
        xs = np.arange(min_x, max_x + 1) + 0.5
        ys = np.arange(min_y, max_y + 1) + 0.5
        grid_x, grid_y = np.meshgrid(xs, ys)

        x0, y0 = screen[0]
        x1, y1 = screen[1]
        x2, y2 = screen[2]
        denominator = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
        if abs(denominator) < 1e-12:
            continue
        w0 = ((y1 - y2) * (grid_x - x2) + (x2 - x1) * (grid_y - y2)) / denominator
        w1 = ((y2 - y0) * (grid_x - x2) + (x0 - x2) * (grid_y - y2)) / denominator
        w2 = 1 - w0 - w1
        inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
        if not inside.any():
            continue
        pixel_depth = w0 * depth[0] + w1 * depth[1] + w2 * depth[2]
        region_depth = depth_buffer[min_y : max_y + 1, min_x : max_x + 1]
        visible = inside & (pixel_depth < region_depth)
        if not visible.any():
            continue
        region_depth[visible] = pixel_depth[visible]

        interpolated_normal = (
            w0[visible, None] * triangle["normals"][0]
            + w1[visible, None] * triangle["normals"][1]
            + w2[visible, None] * triangle["normals"][2]
        )
        interpolated_normal /= np.maximum(np.linalg.norm(interpolated_normal, axis=1, keepdims=True), 1e-9)
        base_color = (
            w0[visible, None] * triangle["colors"][0]
            + w1[visible, None] * triangle["colors"][1]
            + w2[visible, None] * triangle["colors"][2]
        )

        # 逐像素插值金属度 / 粗糙度：贴图驱动的材质不能用三角形上的单一常量，
        # 否则同一块金属面会整体变成一个光泽值，看不出「亮面金属 + 暗面橡胶」的分布。
        metallic = interpolate_vertex_scalar(triangle["metallic"], w0[visible], w1[visible], w2[visible])
        roughness = interpolate_vertex_scalar(triangle["roughness"], w0[visible], w1[visible], w2[visible])
        roughness = np.clip(roughness, 0.06, 1.0)
        shaded = shade_cook_torrance(
            interpolated_normal,
            view_direction,
            base_color,
            metallic,
            roughness,
            lights,
            env_sky,
            env_ground,
        ) + triangle["emissive"]
        if albedo_only:
            shaded = base_color
        color_buffer[min_y : max_y + 1, min_x : max_x + 1][visible] = np.clip(shaded, 0, 1)

    color_buffer = np.clip(color_buffer, 0, 1) ** (1 / 2.2)
    image = Image.fromarray((color_buffer * 255).astype(np.uint8))

    # 按投影后的顶点包围盒裁一次：正交取景用的是最长边，宽扁 / 细高的模型会留大片空白。
    projected_x = (points - camera_origin) @ right
    projected_y = (points - camera_origin) @ up
    left = size / 2 + projected_x.min() * scale
    right_px = size / 2 + projected_x.max() * scale
    top = size / 2 - projected_y.max() * scale
    bottom = size / 2 - projected_y.min() * scale
    margin = max(right_px - left, bottom - top) * 0.06
    box = (
        max(int(left - margin), 0),
        max(int(top - margin), 0),
        min(int(right_px + margin), size),
        min(int(bottom + margin), size),
    )
    return image.crop(box)


def main() -> int:
    parser = argparse.ArgumentParser(description="GLB 软件渲染预览")
    parser.add_argument("source")
    parser.add_argument("output")
    parser.add_argument("--size", type=int, default=720)
    parser.add_argument("--yaw", type=float, default=35.0)
    parser.add_argument("--pitch", type=float, default=22.0)
    parser.add_argument("--clay", action="store_true", help="统一灰模，用来看形状而不是材质")
    parser.add_argument("--albedo", action="store_true", help="只显示基础色，不做光照，用来查贴图 / 颜色")
    parser.add_argument(
        "--cull",
        action="store_true",
        help="按材质的 doubleSided 做背面剔除（单面材质会露出洞，用来验证能不能关双面）",
    )
    args = parser.parse_args()

    doc, binary = glb_io.read_glb(Path(args.source))
    triangles = gather_triangles(doc, binary)
    if args.clay:
        for triangle in triangles:
            triangle["colors"] = np.full((3, 3), 0.62)
            triangle["metallic"] = 0.0
            triangle["roughness"] = 0.55
            triangle["emissive"] = np.zeros(3)
    print(f"{len(triangles)} triangles")
    image = render(
        triangles,
        args.size,
        args.yaw,
        args.pitch,
        0.045,
        albedo_only=args.albedo,
        cull_backfaces=args.cull,
    )
    image.save(args.output)
    print(f"wrote {args.output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
