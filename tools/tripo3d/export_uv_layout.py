"""导出 GLB 的 UV 线框叠加图，用来判断「能不能在 2D 软件里改贴图」。

为什么需要它
------------
GLB 的贴图就是一张平面图，理论上用任何 2D 软件（Krita / Paint.NET / Photoshop）
都能改。但 2D 软件里看不到模型 —— 想画对位置，必须知道每个三角形摊在图的哪里。
这个脚本把 UV 线框叠在底色图上输出，2D 软件打开它就等于看到"船被摊平的参考图"。

顺带量三个数，直接决定 2D 路线可不可行：

| 指标 | 含义 | 判据 |
| --- | --- | --- |
| 覆盖率 | UV 占掉贴图面积的比例 | >60% 说明展得松散、有大量空白可利用 |
| 重叠率 | 有多少像素被 2 个以上三角形占用 | >5% 说明有镜像/叠 UV，2D 画一处会同时改到别处 |
| 岛数 | UV 上互不相连的块数 | 越多越难定位 |

用法：
    python tools/tripo3d/export_uv_layout.py <模型.glb> <输出.png> [--size 2048] [--no-albedo]
"""

from __future__ import annotations

import argparse
import io
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))
import glb_io  # noqa: E402


def _load(glb: Path) -> tuple[dict, bytes]:
    """读 GLB，返回 (glTF JSON, BIN 字节)。"""
    return glb_io.read_glb(glb)


def _uv_and_indices(doc: dict, binary: bytes) -> tuple[np.ndarray, np.ndarray]:
    """取出全部三角形的 UV 与顶点索引。"""
    primitives = glb_io.mesh_primitives(doc)
    uvs: list[np.ndarray] = []
    tris: list[np.ndarray] = []
    offset = 0
    for prim in primitives:
        attributes = prim["attributes"]
        if "TEXCOORD_0" not in attributes:
            raise SystemExit("这个 primitive 没有 TEXCOORD_0（没有 UV），无法判断")
        uv, _, _ = glb_io.accessor_view(doc, binary, attributes["TEXCOORD_0"])
        indices = glb_io.indices_of(doc, binary, prim)
        uvs.append(uv.astype(np.float64))
        tris.append(indices + offset)
        offset += len(uv)
    return np.vstack(uvs), np.vstack(tris)


def _raster_stats(
    uv: np.ndarray, tris: np.ndarray, resolution: int = 1024
) -> dict[str, float]:
    """把三角形真的光栅化，算出覆盖率与重叠率。

    不能用「三角形重心落在哪个像素」来估面积：一个三角形只有一个重心，
    7775 个三角形最多占 7775 个像素，覆盖率会被算成 0.2%（实际约 21%）。
    这里按每个三角形的 UV 包围盒做重心坐标测试，逐像素累加覆盖次数。
    """
    # UV 原点左下 → 图像原点左上，V 翻转；两侧都乘 resolution-1
    scale = resolution - 1
    xs = uv[:, 0] * scale
    ys = (1.0 - uv[:, 1]) * scale

    cover = np.zeros((resolution, resolution), dtype=np.int16)
    for tri in tris:
        x0, x1, x2 = xs[tri]
        y0, y1, y2 = ys[tri]
        min_x = max(0, int(np.floor(min(x0, x1, x2))))
        max_x = min(resolution - 1, int(np.ceil(max(x0, x1, x2))))
        min_y = max(0, int(np.floor(min(y0, y1, y2))))
        max_y = min(resolution - 1, int(np.ceil(max(y0, y1, y2))))
        if max_x < min_x or max_y < min_y:
            continue
        denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
        if abs(denom) < 1e-12:  # 退化三角形（UV 上是一条线）不占面积
            continue
        grid_y, grid_x = np.mgrid[min_y : max_y + 1, min_x : max_x + 1]
        px = grid_x + 0.5
        py = grid_y + 0.5
        w0 = ((y1 - y2) * (px - x2) + (x2 - x1) * (py - y2)) / denom
        w1 = ((y2 - y0) * (px - x2) + (x0 - x2) * (py - y2)) / denom
        w2 = 1.0 - w0 - w1
        inside = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
        cover[min_y : max_y + 1, min_x : max_x + 1] += inside.astype(np.int16)

    used = int((cover > 0).sum())
    overlapped = int((cover > 1).sum())
    return {
        "coveragePercent": 100.0 * used / (resolution * resolution),
        "overlapPercent": 100.0 * overlapped / max(used, 1),
    }


def _island_count(uv: np.ndarray, tris: np.ndarray, tolerance: float = 1e-4) -> int:
    """按「顶点索引 + UV 位置相同」把三角形并成 UV 岛，返回岛数。

    只按顶点索引并不可靠：Tripo 的导出会在接缝处把顶点拆开，
    所以还要看 UV 坐标是否真的相同，否则会把一整块算成几十个岛。
    """
    unique_vertices = np.unique(tris)
    index_of = {int(v): i for i, v in enumerate(unique_vertices)}
    quantized = np.round(uv[unique_vertices] / tolerance).astype(np.int64)

    parent = list(range(len(unique_vertices)))

    def find(node: int) -> int:
        while parent[node] != node:
            parent[node] = parent[parent[node]]
            node = parent[node]
        return node

    def union(a: int, b: int) -> None:
        root_a, root_b = find(a), find(b)
        if root_a != root_b:
            parent[root_b] = root_a

    # 1) 网格上同一条边 → 同一个岛（三角形内三个顶点互连）
    for tri in tris:
        a, b, c = (index_of[int(v)] for v in tri)
        union(a, b)
        union(b, c)

    # 2) UV 上重合的顶点 → 同一个岛（缝合接缝两侧）
    buckets: dict[tuple[int, int], int] = {}
    for local in range(len(unique_vertices)):
        key = (int(quantized[local, 0]), int(quantized[local, 1]))
        if key in buckets:
            union(local, buckets[key])
        else:
            buckets[key] = local
    return len({find(i) for i in range(len(unique_vertices))})


def render(
    uv: np.ndarray,
    tris: np.ndarray,
    size: int,
    albedo: Image.Image | None,
    *,
    wire_color: tuple[int, int, int] = (0, 220, 255),
) -> tuple[Image.Image, dict[str, float]]:
    """画 UV 线框叠加图，同时统计覆盖率 / 重叠率。

    UV 原点在左下（OpenGL 约定），图片原点在左上，所以 V 要翻转。
    """
    if albedo is not None:
        base = albedo.convert("RGB").resize((size, size), Image.LANCZOS)
        # 压暗底色，让线框看得清；不压到底，还能辨认哪块是机腹、哪块是舷窗
        base = Image.eval(base, lambda value: int(value * 0.35))
    else:
        base = Image.new("RGB", (size, size), (24, 26, 30))

    pixels = np.asarray(base).copy()
    u = np.clip(uv[:, 0], 0.0, 1.0)
    v = np.clip(uv[:, 1], 0.0, 1.0)
    x = u * (size - 1)
    y = (1.0 - v) * (size - 1)

    stats = _raster_stats(uv, tris, resolution=min(size, 1024))

    image = Image.fromarray(pixels)
    draw = ImageDraw.Draw(image)
    # 逐三角形画边；线宽 1 px，太粗会糊成一团看不出结构
    for tri in tris:
        points = [(x[tri[0]], y[tri[0]]), (x[tri[1]], y[tri[1]]), (x[tri[2]], y[tri[2]])]
        draw.polygon(points, outline=wire_color)
    return image, stats


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="导出 GLB 的 UV 线框叠加图")
    parser.add_argument("glb", help="输入模型")
    parser.add_argument("output", help="输出 PNG")
    parser.add_argument("--size", type=int, default=2048, help="输出边长（默认 2048）")
    parser.add_argument("--no-albedo", action="store_true", help="不叠底色，只画线框")
    args = parser.parse_args(argv)

    glb = Path(args.glb)
    if not glb.is_file():
        raise SystemExit(f"找不到模型：{glb}")
    doc, binary = _load(glb)
    uv, tris = _uv_and_indices(doc, binary)

    albedo = None
    if not args.no_albedo:
        try:
            albedo = Image.open(io.BytesIO(glb_io.image_bytes(doc, binary, 0)))
        except ValueError as error:
            print(f"[warn] 取不到底色贴图：{error}")

    image, stats = render(uv, tris, args.size, albedo)
    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    image.save(output, format="PNG", optimize=True)

    islands = _island_count(uv, tris)
    print(f"[ok  ] {output}  {args.size}x{args.size}  {output.stat().st_size/1024:.0f} KB")
    print(f"       UV 岛数        {islands}")
    print(f"       覆盖率         {stats['coveragePercent']:.1f}%（UV 占掉的贴图面积）")
    print(f"       重叠率         {stats['overlapPercent']:.1f}%（同一处被多个三角形占用）")
    print()
    print("判据：覆盖率低 + 重叠率接近 0 → 2D 软件改图可行；"
          "重叠率高 → 必须用 3D 绘制（改一处会同时改到别处）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
