"""量三个出舱口**正下方那一片船体**的局部净空（人能不能在这儿站直）。

## 为什么不能直接用全船最低点

`landing_pose.json` 的 `belly_clearance_m = 0.6646 m` 是**全船 9 296 个非起落架顶点**的最低 Y
减三腿最低 Y。那个最低点落在 `x=+0.294 / z=−6.539`（机头侧龙骨），与出舱口（`z=+5.0`）
相距 11 m 以上。拿它判断"出舱口能不能站人"会把一次**不必要的外移**判成必要：

    2026-11-24 实测：全船 0.6646 m（判"站不直"）→ 外移 4.40 m 到机尾外侧
    同一模型的出舱口局部：中口 2.4283 m（≥ 2.2 m，站得直）→ 不该外移

## 口径

- 采样点 = `LandingGear_Deploy` 末帧（t = 2.0 s）的蒙皮后顶点；
- 分类 = 按**主导权重骨**排除三根起落架（与 `measure_landing_pose.py` 同一套口径）；
- 邻域 = 出舱口 XZ 半径 `STAND_RADIUS_M`（0.7 m ≈ 一个人 + 转身余量）；
- 局部净空 = 邻域内**船体**最低 Y − 三腿最低 Y（这才是"头顶到地面"的高度）。

## 输出

与本脚本同目录的 `hatch_clearance.json`；`ShipLandingGear.HATCH_LOCAL_CLEARANCE_M`
就是这份文件里三个口的**最小值**。改模型后必须重跑，否则那个常量会悄悄过期。

## 用法

    python docs/resources/starship_v1_rigged/tools/measure_hatch_clearance.py
"""

from __future__ import annotations

import json
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from glb_eval import Glb  # noqa: E402

TOOL_DIR = os.path.dirname(os.path.abspath(__file__))
ASSET_DIR = os.path.dirname(TOOL_DIR)
GLB_PATH = os.path.join(ASSET_DIR, "starship_v1_rigged.glb")
OUTPUT_PATH = os.path.join(TOOL_DIR, "hatch_clearance.json")

CLIP_NAME = "LandingGear_Deploy"

# 三根起落架的骨名：这些骨主导权重的顶点不是船体，不参与"头顶净空"。
GEAR_GROUPS = ("land.front", "land01.L", "land01.R")

# 三个出舱口（飞船局部 XZ，米）。Z 与 `hatch_anchors.json` 一致；X 由该文件量出并取整。
HATCHES = (("左", -2.4), ("中", 0.0), ("右", 2.4))
HATCH_Z_M = 5.0

# 站立占位半径（米）：0.7 m ≈ 一个人 + 转身余量，与 `measure_hatch_anchors.py` 同一取法。
STAND_RADIUS_M = 0.7

# 配对门框 `portal_frame_slim_v1.glb` 的外廓（米，资产实测）：
# 1.700 宽（X）× 2.200 高（Y）× 0.300 厚（Z）。舱外门竖立在出舱口前方，厚度方向沿飞船纵向。
DOOR_WIDTH_M = 1.700
DOOR_THICKNESS_M = 0.300
DOOR_HEIGHT_M = 2.200

# 足迹外扩（米）：门框边缘到船体也要留一点余量，避免"刚好擦着"被当成通过。
# 0.15 m 是保守取法：门框投影矩形与净开口之间本来就有一段框厚，再外扩 15 cm 足以覆盖偏差。
DOOR_FOOTPRINT_MARGIN_M = 0.15

# 门到出舱口的纵向距离档位（米）。
#
# 2026-12-01 用户定案：默认档由 1.20 m 改为 **2.00 m**（把门推到约 1.5 m 全景安全球之外，
# 让"跨过门平面"与"撞上护界"不再挤在同一小段距离里，见 BUG-0215）。
# 档位保留 1.20（上一版默认，作为对照）与 2.40（看推远的代价），1.60 是中间档。
# 判据仍是"足迹矩形内船体最低 Y − 三腿最低 Y ≥ 门高 + 5 cm"；**足迹内没有船体顶点**
# 表示门已经完全伸到船体之外（头顶是天空，那是最安全的情况），按通过记录。
DOOR_DISTANCES_M = (1.20, 1.60, 2.00, 2.40)

# 门框高度对应的净空门槛（米）：门高 2.200 + 0.05 施工余量。
# 取 0.05 而不是 0：船体蒙皮有厚度、落地姿态有毫米级姿态误差，零余量等于把误差算成穿模。
DOOR_CLEARANCE_REQUIRED_M = 2.250


def measure() -> dict:
    glb = Glb(GLB_PATH)
    animation = glb.animation_by_name(CLIP_NAME)
    duration_s = glb.animation_duration_s(animation)
    posed = glb.global_matrices(glb.sample_local_matrices(animation, duration_s))
    mesh_nodes = glb.mesh_node_indices()
    if len(mesh_nodes) != 1:
        raise ValueError(f"期望 1 个网格节点，实际 {len(mesh_nodes)}")
    data = glb.skinned_vertices(mesh_nodes[0], posed)

    joint_names = data["joint_names"]
    dominant = data["dominant_joint"]
    positions = data["positions"]

    gear_mask = np.zeros(len(dominant), dtype=bool)
    for name in GEAR_GROUPS:
        gear_mask |= dominant == joint_names.index(name)
    hull = positions[~gear_mask]

    gear_min_y = float(
        min(float(positions[dominant == joint_names.index(name), 1].min()) for name in GEAR_GROUPS)
    )
    hull_lowest = hull[int(np.argmin(hull[:, 1]))]

    hatches = {}
    for slot, hatch_x in HATCHES:
        distance = np.hypot(hull[:, 0] - hatch_x, hull[:, 2] - HATCH_Z_M)
        near = distance <= STAND_RADIUS_M
        if not near.any():
            raise ValueError(f"{slot}口邻域内没有船体顶点，半径 {STAND_RADIUS_M} m")
        neighbourhood = hull[near]
        deepest = neighbourhood[int(np.argmin(neighbourhood[:, 1]))]
        local_min_y = float(deepest[1])
        hatches[slot] = {
            "hatch_x_m": hatch_x,
            "hatch_z_m": HATCH_Z_M,
            "stand_radius_m": STAND_RADIUS_M,
            "hull_local_min_y_m": round(local_min_y, 6),
            "local_clearance_m": round(local_min_y - gear_min_y, 6),
            "deepest_at_m": [round(float(deepest[0]), 6), round(float(deepest[2]), 6)],
            "sample_vertices": int(near.sum()),
        }

    minimum_clearance = min(item["local_clearance_m"] for item in hatches.values())

    # 门框足迹：把门当作一块 1.7 × 0.3 m 的矩形立在出舱口前方，采样该矩形（外扩 0.15 m）
    # 之内**船体**的最低 Y。这与上面的圆形邻域是两个口径：圆只覆盖"人站的地方"，
    # 矩形覆盖"门框占的地方"，门宽 1.7 m 超出半径 0.7 m 的圆，必须单独量。
    door_footprint = []
    for distance_m in DOOR_DISTANCES_M:
        per_hatch = {}
        half_x = DOOR_WIDTH_M / 2.0 + DOOR_FOOTPRINT_MARGIN_M
        half_z = DOOR_THICKNESS_M / 2.0 + DOOR_FOOTPRINT_MARGIN_M
        for slot, hatch_x in HATCHES:
            footprint_z = HATCH_Z_M + distance_m
            inside = (np.abs(hull[:, 0] - hatch_x) <= half_x) & (
                np.abs(hull[:, 2] - footprint_z) <= half_z
            )
            if not inside.any():
                # 门已经完全伸到船体之外：头顶就是天空，不存在"撞机腹"这回事。
                # 记为"无遮挡"而不是抛异常 —— 抛异常会让"推远更安全"这个结论看不出来。
                per_hatch[slot] = {
                    "door_z_m": round(footprint_z, 6),
                    "hull_local_min_y_m": None,
                    "door_clearance_m": None,
                    "beyond_hull": True,
                    "deepest_at_m": None,
                    "sample_vertices": 0,
                }
                continue
            patch = hull[inside]
            lowest = patch[int(np.argmin(patch[:, 1]))]
            clearance = float(lowest[1]) - gear_min_y
            per_hatch[slot] = {
                "door_z_m": round(footprint_z, 6),
                "hull_local_min_y_m": round(float(lowest[1]), 6),
                "door_clearance_m": round(clearance, 6),
                "beyond_hull": False,
                "deepest_at_m": [round(float(lowest[0]), 6), round(float(lowest[2]), 6)],
                "sample_vertices": int(inside.sum()),
            }
        # 三个口都伸到船体之外时，这一档的最小净空记为 `None`（无遮挡），不参与下限比较。
        clearances = [
            item["door_clearance_m"]
            for item in per_hatch.values()
            if item["door_clearance_m"] is not None
        ]
        door_footprint.append(
            {
                "distance_m": distance_m,
                "hatches": per_hatch,
                "minimum_door_clearance_m": round(min(clearances), 6) if clearances else None,
            }
        )

    measured_clearances = [
        row["minimum_door_clearance_m"]
        for row in door_footprint
        if row["minimum_door_clearance_m"] is not None
    ]
    minimum_door_clearance = min(measured_clearances) if measured_clearances else None

    return {
        "glb": os.path.basename(GLB_PATH),
        "clip": CLIP_NAME,
        "sampled_time_s": round(duration_s, 6),
        "note": (
            "出舱口局部净空 = 该口 XZ 邻域（半径 stand_radius_m）内**船体**（非起落架顶点）"
            "最低 Y − 三腿最低 Y。这是'人能不能站在出舱口正下方并站直'的判据；"
            "不要用 landing_pose.json 的全船 belly_clearance_m（最低点在机头侧龙骨，与出舱口相距 11 m）。"
            "本文件由 measure_hatch_clearance.py 生成，改模型后必须重跑。"
        ),
        "gear_min_y_m": round(gear_min_y, 6),
        "hull_lowest_m": {
            "y_m": round(float(hull_lowest[1]), 6),
            "x_m": round(float(hull_lowest[0]), 6),
            "z_m": round(float(hull_lowest[2]), 6),
        },
        "hatches": hatches,
        "minimum_local_clearance_m": round(minimum_clearance, 6),
        "door_frame": {
            "asset": "portal_frame_slim_v1.glb",
            "width_m": DOOR_WIDTH_M,
            "height_m": DOOR_HEIGHT_M,
            "thickness_m": DOOR_THICKNESS_M,
            "footprint_margin_m": DOOR_FOOTPRINT_MARGIN_M,
            "required_clearance_m": DOOR_CLEARANCE_REQUIRED_M,
            "note": (
                "门框足迹 = 以 (口 X, 舱口 Z + 距离) 为中心、宽 door width、纵向 door thickness 的矩形，"
                "再四边外扩 footprint_margin_m。判据是矩形内**船体**最低 Y − 三腿最低 Y ≥ 门高 + 5 cm。"
                "圆口径（hatches）只覆盖人站的位置，门宽超出那个圆，两个口径都要看。"
            ),
            "distances": door_footprint,
            "minimum_door_clearance_m": (
                round(minimum_door_clearance, 6) if minimum_door_clearance is not None else None
            ),
            "passes": bool(
                minimum_door_clearance is not None
                and minimum_door_clearance >= DOOR_CLEARANCE_REQUIRED_M
            ),
        },
    }


def main() -> int:
    if not os.path.exists(GLB_PATH):
        print(f"[fail] 找不到 {GLB_PATH}", file=sys.stderr)
        return 2
    result = measure()
    with open(OUTPUT_PATH, "w", encoding="utf-8") as handle:
        json.dump(result, handle, ensure_ascii=False, indent=1)
        handle.write("\n")

    print(f"资产            : {result['glb']}")
    print(f"动画            : {result['clip']}（末帧采样 {result['sampled_time_s']} s）")
    print(f"三腿最低 Y      : {result['gear_min_y_m']:+.4f} m")
    lowest = result["hull_lowest_m"]
    print(
        f"船体最低 Y      : {lowest['y_m']:+.4f} m @ x={lowest['x_m']:+.3f} z={lowest['z_m']:+.3f}"
        f"  （全船净空 {lowest['y_m'] - result['gear_min_y_m']:.4f} m，**不是**出舱口判据）"
    )
    for slot, item in result["hatches"].items():
        print(
            f"{slot}口 x={item['hatch_x_m']:+.1f} z={item['hatch_z_m']:+.1f}: "
            f"局部净空 {item['local_clearance_m']:.4f} m "
            f"（船体最低 Y={item['hull_local_min_y_m']:+.4f} @ "
            f"x={item['deepest_at_m'][0]:+.3f} z={item['deepest_at_m'][1]:+.3f}）"
        )
    print(f"三口中最小      : {result['minimum_local_clearance_m']:.4f} m")
    door = result["door_frame"]
    print(
        f"门框            : {door['width_m']:.3f} × {door['height_m']:.3f} × {door['thickness_m']:.3f} m"
        f"（足迹外扩 {door['footprint_margin_m']:.2f} m，门槛 {door['required_clearance_m']:.2f} m）"
    )
    for row in door["distances"]:
        parts = []
        for slot, item in row["hatches"].items():
            clearance = item["door_clearance_m"]
            parts.append(f"{slot} {'无遮挡' if clearance is None else f'{clearance:.4f}'}")
        detail = "  ".join(parts)
        minimum = row["minimum_door_clearance_m"]
        minimum_text = "无遮挡" if minimum is None else f"{minimum:.4f} m"
        print(f"  距离 {row['distance_m']:.2f} m: 最小 {minimum_text}（{detail}）")
    verdict = "通过" if door["passes"] else "**不通过**"
    overall = door["minimum_door_clearance_m"]
    overall_text = "无遮挡" if overall is None else f"{overall:.4f} m"
    print(f"门框净空结论    : {verdict}（各档最小 {overall_text}）")
    print(f"写出 -> {OUTPUT_PATH}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
