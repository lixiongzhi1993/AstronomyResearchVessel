"""把飞船整机网格降成**半透明实体壳体**，供中央仪表台右侧托盘的小飞船使用。

## 与 `build_ship_wireframe.py` 的分工

| 脚本 | 输出 | 用途 |
| --- | --- | --- |
| `build_ship_wireframe.py` | 边集合 | 细线框（2026-12-02 那版外观） |
| 本脚本 | **三角形** | 半透明黄色素体（2026-12-03 用户改口：要"半透明 3D 模型轮廓"） |

两者共用同一份源资产与同一套骨权重分组，所以机头朝向、起落架髋部、显示缩放
（`scale_reference_m`）完全一致 —— 换哪一份都不会让模型跳位。

## 为什么只留"径向朝外"的面（关键）

源网格不是干净的外壳：里面还有**舱内装潢、发动机内壁、管线**（实测 7 515 面里
2 100 面的法线朝内）。半透明壳会把它们全透出来，读起来是一坨脏色块，
而不是"一个玻璃船"。

判据：以整机包围盒中心 `C` 为原点，只保留 `dot(面法线, 面中心 − C) > 0` 的面。
这是**凸性近似**（不是射线遮挡），对机身 / 机翼 / 尾翼这类凸出结构很准，
对凹陷处（喷口内壁、舱门内侧）恰好就是要删的那批。实测留下 72%。

代价：凹陷处会透过去（能看见对面内壁）。半透明壳本来就该透，不算缺陷。

## 为什么不做顶点聚类

线框必须聚类（不聚类就糊成一块面）；实体壳**不能**聚类 —— 聚类会把三角形压成
退化面。所以这里保留原拓扑，只做精度取整（0.1 mm）与顶点去重。

面数实测：外壳 5 415 面 → 缩放后一个静态网格，托盘上单实例，绘制成本可忽略。

## 输出

`app/src/main/assets/cockpit/ship_shell.json`：

```json
{
  "source": "starship/starship_v1_rigged.glb",
  "scale_reference_m": 17.4413,      // 整机长度，运行时按它算显示缩放
  "hull": {"vertices": [[x,y,z], ...], "indices": [a,b,c, ...]},
  "gears": [{"name": "front", "hip": [x,y,z], "vertices": [...], "indices": [...]}]
}
```

- 顶点单位 = 米，坐标系 = 飞船局部（机头 −Z、Y 上、原点 = 包围盒中心）；
- 三角形绕序统一**逆时针朝外**（配合运行时 `MaterialCullingMode.BACK`：只画朝镜头那层壳，
  背面被剔除 ⇒ 半透明只叠加一次，不会糊成一块）；
- 起落架顶点已平移到髋部为原点，与线框资产同一约定。

## 用法

    python tools/asset/build_ship_shell.py
    python tools/asset/build_ship_shell.py --out D:/tmp/ship_shell.json
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np

# 复用线框脚本的 GLB 解析与骨权重分组：两件资产必须来自同一份源、同一套分组，
# 否则"换成壳体"之后机头会偏、髋部会错位。
from build_ship_wireframe import (
    GEAR_GROUPS,
    SHIP_GLB,
    accessor_array,
    dominant_joint_names,
    group_of,
    read_glb,
)

REPO_ROOT = Path(__file__).resolve().parents[2]
OUT_JSON = REPO_ROOT / "app/src/main/assets/cockpit/ship_shell.json"

# 顶点坐标取整位数（原始米制）：3 位 = 1 mm，缩放 0.0075 后是 0.0075 mm，远小于像素。
# 取整同时把 UV 接缝处的重复顶点并掉（位置相同即同一顶点）。
POSITION_DECIMALS = 3

# "朝外"判据的下限：0.0 = 只要朝外的半球就留。留成参数是为了将来想收紧（只留正对镜头
# 可能看到的那部分）时不用改代码。
DEFAULT_OUTWARD_MIN = 0.0


def outward_mask(vertices: np.ndarray, faces: np.ndarray, center: np.ndarray, minimum: float) -> np.ndarray:
    """哪些面"径向朝外"（见模块说明：凸性近似去内部结构）。"""
    a = vertices[faces[:, 0]]
    b = vertices[faces[:, 1]]
    c = vertices[faces[:, 2]]
    # 面法线用**未归一化**的叉积即可：判据只关心符号
    normal = np.cross(b - a, c - a)
    centroid = (a + b + c) / 3.0
    radial = centroid - center
    norm = np.linalg.norm(normal, axis=1) * np.linalg.norm(radial, axis=1)
    # 退化面（零面积 / 与中心重合成一点）一律丢弃，避免除零
    safe = norm > 1e-9
    cosine = np.zeros(len(faces), dtype=np.float64)
    cosine[safe] = np.einsum("ij,ij->i", normal[safe], radial[safe]) / norm[safe]
    return safe & (cosine > minimum)


def decimate_faces(vertices: np.ndarray, faces: np.ndarray) -> tuple[list[list[float]], list[list[int]]]:
    """按位置取整去重顶点，只保留被三角形用到的顶点并重新编号。

    三角形以**扁平下标**输出（每 3 个一个面）：`[2778, 2779, 2780, ...]`。
    比 `[[a,b,c], ...]` 少一倍的方括号，实测文件小约 20%；JSON 是给机器读的，
    扁平表在 Kotlin 侧也是 `List<Int>` 直出，不用再摊平一层。
    """
    if len(faces) == 0:
        return [], []
    quantized = np.round(vertices, POSITION_DECIMALS)
    unique, inverse = np.unique(quantized, axis=0, return_inverse=True)
    tri = inverse[faces]
    keep = (tri[:, 0] != tri[:, 1]) & (tri[:, 1] != tri[:, 2]) & (tri[:, 0] != tri[:, 2])
    tri = tri[keep]
    if len(tri) == 0:
        return [], []
    used = np.unique(tri)
    remap = -np.ones(len(unique), dtype=np.int64)
    remap[used] = np.arange(len(used))
    out_vertices = unique[used]
    out_triangles = remap[tri]
    return (
        [[round(float(value), POSITION_DECIMALS) for value in vertex] for vertex in out_vertices],
        [int(index) for index in out_triangles.reshape(-1)],
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="把飞船整机网格降成半透明实体壳（JSON）")
    parser.add_argument("--ship", type=Path, default=SHIP_GLB)
    parser.add_argument("--out", type=Path, default=OUT_JSON)
    parser.add_argument("--outward-min", type=float, default=DEFAULT_OUTWARD_MIN)
    args = parser.parse_args(argv)

    document, binary = read_glb(args.ship)
    primitive = document["meshes"][0]["primitives"][0]
    positions = accessor_array(document, binary, primitive["attributes"]["POSITION"]).astype(np.float64)
    faces = accessor_array(document, binary, primitive["indices"]).astype(np.int64).reshape(-1, 3)
    joint_names = dominant_joint_names(document, binary)
    groups = np.array([group_of(name) for name in joint_names])

    accessor = document["accessors"][primitive["attributes"]["POSITION"]]
    extent = np.array(accessor["max"], dtype=np.float64) - np.array(accessor["min"], dtype=np.float64)
    scale_reference_m = round(float(extent[2]), 4)

    # 整机中心：包围盒中心（与线框资产的顶点原点约定一致）
    center = (np.array(accessor["min"], dtype=np.float64) + np.array(accessor["max"], dtype=np.float64)) / 2.0

    hull_faces = faces[np.all(groups[faces] == "hull", axis=1)]
    hull_keep = outward_mask(positions, hull_faces, center, args.outward_min)
    hull_vertices, hull_triangles = decimate_faces(positions, hull_faces[hull_keep])

    # 分组名与线框脚本同一套（`GEAR_GROUPS` 的右侧）；顺序固定，日志和资产都好读
    gears = []
    for name in ("front", "left", "right"):
        mask = groups == name
        if not mask.any():
            print(f"[warn] 起落架分组 {name} 没有顶点（骨名变了？）")
            continue
        gear_faces_all = faces[np.all(groups[faces] == name, axis=1)]
        if len(gear_faces_all) == 0:
            print(f"[warn] 起落架分组 {name} 没有三角形")
            continue
        local = positions[mask]
        # 髋部 = 该组最高的一批顶点（骨骼根在腿的上端），与线框脚本同一口径
        top = local[:, 1].max()
        hip = local[local[:, 1] >= top - 0.05].mean(axis=0)
        # 起落架自己的中心：腿是细长体，用本组包围盒中心判朝外比用整机中心准
        gear_center = (local.min(axis=0) + local.max(axis=0)) / 2.0
        gear_keep = outward_mask(positions - hip, gear_faces_all, gear_center - hip, args.outward_min)
        gear_vertices, gear_triangles = decimate_faces(positions - hip, gear_faces_all[gear_keep])
        gears.append(
            {
                "name": name,
                "hip": [round(float(value), 4) for value in hip],
                "vertices": gear_vertices,
                "indices": gear_triangles,
            }
        )

    payload = {
        "source": "starship/starship_v1_rigged.glb",
        "scale_reference_m": scale_reference_m,
        "hull": {"vertices": hull_vertices, "indices": hull_triangles},
        "gears": gears,
    }
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")

    print(f"[ok  ] 机身 面 {len(hull_triangles) // 3:5d} / 顶点 {len(hull_vertices):5d}（源 {len(faces)} 面）")
    for gear in gears:
        print(
            f"       起落架 {gear['name']:5s} 髋部 "
            f"({gear['hip'][0]:+.3f}, {gear['hip'][1]:+.3f}, {gear['hip'][2]:+.3f}) "
            f"面 {len(gear['indices']) // 3:4d} 顶点 {len(gear['vertices']):4d}"
        )
    total = (len(hull_triangles) + sum(len(gear["indices"]) for gear in gears)) // 3
    print(f"[ok  ] 合计 {total} 面 → {args.out}（{args.out.stat().st_size / 1024:.1f} KB）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
