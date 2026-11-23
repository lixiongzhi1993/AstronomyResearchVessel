"""切掉星图桌模型**中央那块立起来的斜屏**，只留一张白金属圆桌。

## 为什么要切（而不是重新生成一个模型）

Tripo 出的 `hologram_table_v1.glb` 里，那块"承载虚拟操作界面的斜屏"并不在桌沿，
而是**立在桌面中圈正上方**（量测：面心 (−0.028, +0.430, −0.096)，桌面半径 0.411、
桌面上表面 y = 0.339）。实机表现就是：用户说的「小控制屏在桌子正中间」。
全息星球一旦按需求浮到桌面上空，这块立屏还会从球心穿出来。

用户 2026-11-14 的选择是「切掉中央斜屏，桌沿外另建一个程序化凸台托住面板」——
即这张 GLB 只提供桌子本体，承载面板的凸台由代码建（见 `StarMapConsoleMount`）。

## 只改索引，不动顶点与贴图

切面之后**顶点表原样保留**（多出来的顶点没人引用，GPU 不会画），
贴图 / 材质 / 采样器一个字节都不碰 —— 这条是本脚本刻意采用的写法：
用 trimesh 重导出会把内嵌 JPEG 重新编码，贴图观感会跟着变，对照组就失效了。

## 判据（为什么是这两个数）

实测该模型的三角形按 y 分层：

| y 区间 | 半径 | 是什么 |
| --- | --- | --- |
| 0.30–0.35 | 0.039–0.414 | 桌面圆盘与桌沿（**要保留**） |
| 0.345–0.50 | 0.041–0.198 | 中央立屏（**要切除**） |

所以「`y > 0.345` 且 `到桌轴的距离 < 0.25`」能只命中立屏：桌沿在半径 0.40 之外，
桌面内圈最高只到 y = 0.35。两个阈值都可以用参数覆盖，换模型必须重新量。

用法：

    python tools/tripo3d/strip_console.py \
        app/src/main/assets/starmap/hologram_table_v1.glb \
        tools/tripo3d/out/starmap/hologram_table/v1_plain.glb
"""

from __future__ import annotations

import argparse
import json
import shutil
from pathlib import Path

import numpy as np

import glb_io

# 立屏的最低处（模型米，原点在几何中心）。桌面内圈最高 0.35，取 0.345 留 5 mm 余量。
DEFAULT_CUT_Y = 0.345

# 立屏离桌轴最远处（模型米）。桌面在 0.40 之外，0.25 只命中立屏。
DEFAULT_MAX_RADIUS = 0.25


def strip_console(source: Path, target: Path, cut_y: float, max_radius: float) -> dict:
    """切除中央立屏，写出一份新 GLB，返回统计读数。"""
    doc, binary = glb_io.read_glb(source)
    primitives = glb_io.mesh_primitives(doc)
    if len(primitives) != 1:
        raise ValueError(f"本工具只处理单 primitive 的模型，这份有 {len(primitives)} 个")

    primitive = primitives[0]
    positions, _, _ = glb_io.accessor_view(doc, binary, primitive["attributes"]["POSITION"])
    triangles = glb_io.indices_of(doc, binary, primitive)

    corners = positions[triangles]
    centroids = corners.mean(axis=1)
    radius = np.hypot(centroids[:, 0], centroids[:, 2])
    removed = (centroids[:, 1] > cut_y) & (radius < max_radius)
    kept = triangles[~removed]

    before_min = positions.min(axis=0).round(4).tolist()
    before_max = positions.max(axis=0).round(4).tolist()

    indices_accessor = doc["accessors"][primitive["indices"]]
    if indices_accessor.get("byteOffset", 0) != 0:
        raise ValueError("索引 accessor 带 byteOffset，本工具不支持（换模型要重新实现）")
    component = indices_accessor["componentType"]
    dtype = np.dtype(glb_io.DTYPE_BY_COMPONENT[component])
    packed = kept.astype(dtype).tobytes()

    view_index = indices_accessor["bufferView"]
    new_binary, _ = glb_io.rebuild_bin(doc, binary, replaced={view_index: packed})
    indices_accessor["count"] = int(kept.size)

    glb_io.write_glb(target, doc, new_binary)

    kept_corners = positions[kept]
    return {
        "source": str(source),
        "target": str(target),
        "trianglesBefore": int(len(triangles)),
        "trianglesRemoved": int(removed.sum()),
        "trianglesAfter": int(len(kept)),
        "bboxBefore": [before_min, before_max],
        "bboxAfter": [kept_corners.min(axis=0).round(4).tolist(), kept_corners.max(axis=0).round(4).tolist()],
        "textureBytes": len(glb_io.image_bytes(doc, binary, 0)),
        "fileBytes": Path(target).stat().st_size,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="原始 GLB")
    parser.add_argument("target", type=Path, help="输出 GLB")
    parser.add_argument("--cut-y", type=float, default=DEFAULT_CUT_Y, help="切除平面高度（模型米）")
    parser.add_argument(
        "--max-radius",
        type=float,
        default=DEFAULT_MAX_RADIUS,
        help="只切这个半径以内的三角形（把桌沿排除在外）",
    )
    arguments = parser.parse_args()
    if arguments.source.resolve() == arguments.target.resolve():
        raise SystemExit("输出路径不能等于输入路径（不覆盖原始资产）")
    target = Path(arguments.target)
    if target.parent != Path(".") and not target.parent.exists():
        target.parent.mkdir(parents=True, exist_ok=True)
    report = strip_console(arguments.source, target, arguments.cut_y, arguments.max_radius)
    print(json.dumps(report, indent=2, ensure_ascii=False))
    if report["trianglesRemoved"] == 0:
        print("⚠️ 一个三角形都没切掉：阈值与模型不匹配，别把这份产物装进 assets")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
