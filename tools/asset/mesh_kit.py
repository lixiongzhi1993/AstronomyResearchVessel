"""程序化建网格的共用小工具：无光照分量、每面独立 UV、4×4 图集。

**为什么独立成一个文件**：这是第二个程序化资产（第一个是天文望远镜 `build_telescope.py`）
用到同一套"硬边平板 + 每面一格贴图"的做法。按模块解耦规则，第二个实现出现时才抽接口，
抽出来的就是这份 —— 望远镜与飞船各自只保留"造型常量 + 图集配色"，不再各抄一份 Builder。

**这套做法的取舍（决定了几何长什么样）**：

| 选择 | 后果 |
| --- | --- |
| 每个面拆独立顶点 | 硬边、平面着色，同一个圆柱侧面有 32 条可见棱；换来的是 UV 可以"一面一格"，不需要真正的 UV 展开 |
| 每面贴一整格图集 | 贴图利用率低（一格 256² 只覆盖一个小面），但可以按面指定颜色/噪声，配色全靠图集 |
| 图集内缩 3 px | mip 采样跨格渗色被挡住；代价是每格可用面积略小 |

因此它适合**小尺寸机械件与工业造型**（望远镜、摇杆、飞船外壳），不适合曲面连续、需要
渐变贴图的有机形态。
"""

from __future__ import annotations

from pathlib import Path

import numpy as np
import trimesh
from PIL import Image, ImageDraw

# ---- 图集布局 --------------------------------------------------------------
# 1024² 切成 4×4 格，每格 256²。项目贴图预算 1024（ADR-0014 §2.4），这是上限内能放最多格子的分法。
ATLAS_PX = 1024
TILE_PX = 256
TILE_INSET_PX = 3
TILE_COLUMNS = ATLAS_PX // TILE_PX

# 圆柱段数：32 段在 0.19 m 直径上约 1.9 cm 一段，近看仍圆，面数可控。
CYLINDER_SEGMENTS = 32
SMALL_CYLINDER_SEGMENTS = 16


class Builder:
    """收集三角面：每面独立顶点（硬边平面着色 + 每面自带 UV）。"""

    def __init__(self) -> None:
        self.positions: list[np.ndarray] = []
        self.uvs: list[np.ndarray] = []
        self.faces: list[list[int]] = []

    # ---- 基础面 ----
    def add_quad(self, corners, tile: int, expected_normal=None) -> None:
        """加一个四边形（拆成两个三角面）。给了 `expected_normal` 就按它校正绕序。

        绕序校正不是洁癖：绕反的面在单面材质下直接消失，表现为"零件缺一块"。
        """
        quad = [np.asarray(corner, dtype=float) for corner in corners]
        if expected_normal is not None:
            computed = np.cross(quad[1] - quad[0], quad[2] - quad[1])
            if np.linalg.norm(computed) > 1e-12 and float(computed @ np.asarray(expected_normal)) < 0.0:
                quad = quad[::-1]
        base = len(self.positions)
        self.positions.extend(quad)
        self.uvs.extend(tile_corner_uvs(quad, tile))
        self.faces.append([base, base + 1, base + 2])
        self.faces.append([base, base + 2, base + 3])

    def add_triangle(self, corners, tile: int, expected_normal=None) -> None:
        """加一个三角面；绕序处理同 `add_quad`。"""
        triangle = [np.asarray(corner, dtype=float) for corner in corners]
        if expected_normal is not None:
            computed = np.cross(triangle[1] - triangle[0], triangle[2] - triangle[1])
            if np.linalg.norm(computed) > 1e-12 and float(computed @ np.asarray(expected_normal)) < 0.0:
                triangle = triangle[::-1]
        base = len(self.positions)
        self.positions.extend(triangle)
        self.uvs.extend(tile_corner_uvs(triangle + [triangle[2]], tile)[:3])
        self.faces.append([base, base + 1, base + 2])

    # ---- 结构件 ----
    def add_box(self, center, size, tile: int, face_tiles: dict | None = None) -> None:
        """轴对齐长方体；`face_tiles` 可给某个面单独指定贴图格（例如屏幕正面）。"""
        cx, cy, cz = (float(center[0]), float(center[1]), float(center[2]))
        hx, hy, hz = (size[0] * 0.5, size[1] * 0.5, size[2] * 0.5)
        x0, x1 = cx - hx, cx + hx
        y0, y1 = cy - hy, cy + hy
        z0, z1 = cz - hz, cz + hz
        faces = {
            "-x": ([x0, y0, z0], [x0, y0, z1], [x0, y1, z1], [x0, y1, z0]),
            "+x": ([x1, y0, z0], [x1, y1, z0], [x1, y1, z1], [x1, y0, z1]),
            "-y": ([x0, y0, z0], [x1, y0, z0], [x1, y0, z1], [x0, y0, z1]),
            "+y": ([x0, y1, z0], [x0, y1, z1], [x1, y1, z1], [x1, y1, z0]),
            "-z": ([x0, y0, z0], [x0, y1, z0], [x1, y1, z0], [x1, y0, z0]),
            "+z": ([x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1]),
        }
        normals = {
            "-x": (-1.0, 0.0, 0.0), "+x": (1.0, 0.0, 0.0),
            "-y": (0.0, -1.0, 0.0), "+y": (0.0, 1.0, 0.0),
            "-z": (0.0, 0.0, -1.0), "+z": (0.0, 0.0, 1.0),
        }
        for key, corners in faces.items():
            self.add_quad(corners, (face_tiles or {}).get(key, tile), normals[key])

    def add_cylinder(
        self,
        center,
        axis,
        radius: float,
        length: float,
        tile_side: int,
        tile_cap: int | None = None,
        segments: int = CYLINDER_SEGMENTS,
        radius_end: float | None = None,
    ) -> None:
        """沿任意轴的正圆柱 / 圆台（`radius_end` 给了就是圆台）。两端可选封盖。"""
        axis = np.asarray(axis, dtype=float)
        axis = axis / np.linalg.norm(axis)
        helper = np.array([0.0, 1.0, 0.0]) if abs(axis[1]) < 0.9 else np.array([1.0, 0.0, 0.0])
        side = np.cross(axis, helper)
        side /= np.linalg.norm(side)
        other = np.cross(axis, side)

        center = np.asarray(center, dtype=float)
        start = center - axis * (length * 0.5)
        end = center + axis * (length * 0.5)
        radius_b = radius if radius_end is None else radius_end
        angles = np.linspace(0.0, 2.0 * np.pi, segments, endpoint=False)

        def ring(origin, ring_radius):
            return [
                origin + side * (ring_radius * np.cos(angle)) + other * (ring_radius * np.sin(angle))
                for angle in angles
            ]

        ring_a = ring(start, radius)
        ring_b = ring(end, radius_b)
        for index in range(segments):
            following = (index + 1) % segments
            middle_angle = angles[index] + np.pi / segments
            outward = side * np.cos(middle_angle) + other * np.sin(middle_angle)
            self.add_quad(
                [ring_a[index], ring_a[following], ring_b[following], ring_b[index]],
                tile_side,
                outward,
            )

        if tile_cap is not None:
            for origin, ring_points, normal in ((start, ring_a, -axis), (end, ring_b, axis)):
                for index in range(segments):
                    following = (index + 1) % segments
                    self.add_triangle([origin, ring_points[index], ring_points[following]], tile_cap, normal)

    def add_beam(self, start, end, width_start: float, width_end: float, depth: float, tile: int) -> None:
        """两点之间的矩形截面梁（支架腿、撑杆、显示屏臂都用它）。"""
        start = np.asarray(start, dtype=float)
        end = np.asarray(end, dtype=float)
        axis = end - start
        length = np.linalg.norm(axis)
        axis /= length
        helper = np.array([0.0, 0.0, 1.0]) if abs(axis[2]) < 0.9 else np.array([1.0, 0.0, 0.0])
        side = np.cross(helper, axis)
        side /= np.linalg.norm(side)
        other = np.cross(axis, side)

        def corners(origin, width):
            return [
                origin - side * (width * 0.5) - other * (depth * 0.5),
                origin + side * (width * 0.5) - other * (depth * 0.5),
                origin + side * (width * 0.5) + other * (depth * 0.5),
                origin - side * (width * 0.5) + other * (depth * 0.5),
            ]

        low = corners(start, width_start)
        high = corners(end, width_end)
        for index in range(4):
            following = (index + 1) % 4
            edge = (low[following] - low[index])
            normal = np.cross(edge, high[index] - low[index])
            self.add_quad([low[index], low[following], high[following], high[index]], tile, normal)
        self.add_quad(low[::-1], tile, -axis)
        self.add_quad(high, tile, axis)

    def build(self) -> trimesh.Trimesh:
        """合成网格；闭合壳的有向体积为负时整体翻面（否则光照全反）。"""
        mesh = trimesh.Trimesh(
            vertices=np.asarray(self.positions, dtype=float),
            faces=np.asarray(self.faces, dtype=int),
            process=False,
        )
        if mesh.volume < 0:
            mesh.invert()
        return mesh

    def build_uv(self) -> np.ndarray:
        """与 `build()` 顶点一一对应的 UV 数组。"""
        return np.asarray(self.uvs, dtype=float)


def tile_corner_uvs(corners, tile: int) -> list[np.ndarray]:
    """把一个面的四个角映射到某一格贴图，u 沿较长的那条边（避免长条面被拉糊）。"""
    corner_a, corner_b, corner_c, corner_d = corners[0], corners[1], corners[2], corners[3]
    edge_ab = np.linalg.norm(corner_b - corner_a) + np.linalg.norm(corner_d - corner_c)
    edge_bc = np.linalg.norm(corner_c - corner_b) + np.linalg.norm(corner_a - corner_d)
    if edge_ab >= edge_bc:
        local = [(0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0)]
    else:
        local = [(0.0, 0.0), (0.0, 1.0), (1.0, 1.0), (1.0, 0.0)]
    return [tile_uv(tile, u, v) for (u, v) in local]


def tile_uv(tile: int, u: float, v: float) -> np.ndarray:
    """格内 0…1 坐标 → 图集 UV（含内缩，防止 mip 跨格渗色）。"""
    column = tile % TILE_COLUMNS
    row = tile // TILE_COLUMNS
    inset = TILE_INSET_PX / ATLAS_PX
    span = TILE_PX / ATLAS_PX - 2.0 * inset
    # 图集按 PIL 行序（从上到下）画，glTF 的 v 向上 ⇒ 行号要翻过来
    origin_v = 1.0 - (row + 1) / TILE_COLUMNS
    return np.array([column / TILE_COLUMNS + inset + u * span, origin_v + inset + v * span])


class AtlasCanvas:
    """往 4×4 图集的某一格写像素；底色与自发光各一张图。"""

    def __init__(self, seed: int) -> None:
        # 固定种子：同一次构建必须出一模一样的贴图，否则每次构建的 sha256 都变，无法判断"改了没有"
        self.rng = np.random.default_rng(seed)
        self.base = np.zeros((ATLAS_PX, ATLAS_PX, 3), dtype=float)
        self.glow = np.zeros((ATLAS_PX, ATLAS_PX, 3), dtype=float)

    def write(self, tile: int, patch: np.ndarray, emissive: bool = False) -> None:
        """把一张 TILE_PX² 的图写进指定格；`emissive=True` 时同时写进自发光图。"""
        column = tile % TILE_COLUMNS
        row = tile // TILE_COLUMNS
        target = self.glow if emissive else self.base
        target[row * TILE_PX : (row + 1) * TILE_PX, column * TILE_PX : (column + 1) * TILE_PX] = patch

    def flat(self, color: np.ndarray, noise: float = 0.004) -> np.ndarray:
        """一整格的纯色 + 极轻噪声。

        **不做边缘压暗**：圆柱侧面与挤出侧面是"每段一个面、每面一张满格贴图"，
        边缘压暗会在侧面上重复出一圈圈细线（望远镜 v2 实测过，像罗纹）。
        """
        patch = np.broadcast_to(color, (TILE_PX, TILE_PX, 3)).copy()
        patch *= 1.0 + self.rng.normal(0.0, noise, size=(TILE_PX, TILE_PX, 1))
        return np.clip(patch, 0.0, 1.0)

    def images(self):
        """转成两张 PIL 图（底色 / 自发光）。"""
        albedo = Image.fromarray((np.clip(self.base, 0.0, 1.0) * 255).astype(np.uint8), mode="RGB")
        emissive = Image.fromarray((np.clip(self.glow, 0.0, 1.0) * 255).astype(np.uint8), mode="RGB")
        return albedo, emissive


# ---------------------------------------------------------------------------
# 验收工具（第二个程序化资产出现时从 `build_telescope.py` 抽上来的）
# ---------------------------------------------------------------------------
def mesh_color_by_face(mesh: trimesh.Trimesh, atlas: Image.Image) -> np.ndarray:
    """每个三角面的颜色 = 它 UV 重心落在的图集位置的像素值。"""
    pixels = np.asarray(atlas.convert("RGB"), dtype=float) / 255.0
    uv = np.asarray(mesh.visual.uv, dtype=float)
    faces = np.asarray(mesh.faces)
    centroid_uv = uv[faces].mean(axis=1)
    height, width = pixels.shape[:2]
    column = np.clip((centroid_uv[:, 0] * width).astype(int), 0, width - 1)
    # 图集按 PIL 行序，v 向上 ⇒ 行号要翻过来
    row = np.clip(((1.0 - centroid_uv[:, 1]) * height).astype(int), 0, height - 1)
    return pixels[row, column]


def render_preview(parts, out_path: Path, size: int = 900, views=None, focus=None) -> None:
    """软光栅预览：2×2 拼图（侧 / 前 / 俯 / 等轴），面颜色取自 UV 落在的图集格。

    为什么自己算而不是用查看器：查看器要起服务 + 浏览器截图（一回合几十秒），
    而且导出四视图是正交裁切，细节小到看不清。这里直接给 900 px、带明暗的图，
    改一行就能重出，用于文档与自查。

    `focus=(视角名, 中心点, 视野边长米)` 时只出一张放大图，用来核对关节 / 目镜 / 屏幕这类小结构。
    """
    views = views or {
        "side(+X)": (np.array([1.0, 0.0, 0.0]), np.array([0.0, 1.0, 0.0])),
        "rear(+Z)": (np.array([0.0, 0.0, 1.0]), np.array([0.0, 1.0, 0.0])),
        "top(+Y)": (np.array([0.0, 1.0, 0.0]), np.array([0.0, 0.0, 1.0])),
        "iso": (np.array([0.80, 0.42, -0.62]), np.array([0.0, 1.0, 0.0])),
    }
    triangles = np.vstack([np.asarray(mesh.triangles, dtype=float) for mesh, _, _ in parts])
    colors = np.vstack([mesh_color_by_face(mesh, atlas) for mesh, atlas, _ in parts])
    light = np.array([0.32, 0.86, -0.40])
    light /= np.linalg.norm(light)
    normals = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
    normals /= np.maximum(np.linalg.norm(normals, axis=1, keepdims=True), 1e-9)
    shade = 0.42 + 0.58 * np.abs(normals @ light)
    shaded = np.clip(colors * shade[:, None], 0.0, 1.0)

    if focus is not None:
        view_name, focus_center, focus_span = focus
        views = {view_name: views[view_name]}

    columns = 1 if focus is not None else 2
    sheet = Image.new("RGB", (size * columns, size * columns), (232, 234, 238))
    for slot, (name, (forward, up)) in enumerate(views.items()):
        forward = forward / np.linalg.norm(forward)
        right = np.cross(up, forward)
        right /= np.linalg.norm(right)
        down = np.cross(forward, right)
        projected = np.stack([triangles @ right, triangles @ down], axis=2)
        if focus is None:
            center_2d = np.zeros(2)
            span = np.abs(projected.reshape(-1, 2)).max() * 2.12
        else:
            center_2d = np.array([float(np.asarray(focus_center, dtype=float) @ right), float(np.asarray(focus_center, dtype=float) @ down)])
            span = focus_span
        pixels = ((projected - center_2d) / span + 0.5) * (size - 16) + 8
        depth = triangles @ forward
        tile = Image.new("RGB", (size, size), (232, 234, 238))
        draw = ImageDraw.Draw(tile)
        for index in np.argsort(-depth.mean(axis=1)):
            points = [tuple(pixels[index][corner]) for corner in range(3)]
            draw.polygon(points, fill=tuple(int(value * 255) for value in shaded[index]))
        draw.text((10, 10), name if focus is None else f"{name} · zoom", fill=(90, 96, 104))
        sheet.paste(tile, ((slot % columns) * size, (slot // columns) * size))
    sheet.save(out_path)
    print(f"[ok  ] 预览 {out_path}")


def mirror_report(mesh: trimesh.Trimesh) -> dict[str, float]:
    """左右镜像量化（顶点近邻口径）。只报数不设门槛：允许造型本身左右不对称。"""
    from scipy.spatial import cKDTree

    vertices = np.asarray(mesh.vertices, dtype=float)
    mirrored = vertices * np.array([-1.0, 1.0, 1.0])
    distances, _ = cKDTree(vertices).query(mirrored)
    return {
        "max_mirror_error_m": round(float(distances.max()), 5),
        "mean_mirror_error_m": round(float(distances.mean()), 5),
        "mirror_error_over_1mm": int((distances > 1e-3).sum()),
    }
