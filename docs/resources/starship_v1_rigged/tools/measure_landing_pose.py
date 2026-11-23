"""量 `starship_v1_rigged.glb` 的**放下姿态**：三点接地点 / 机腹净空 / 三点外接圆。

## 为什么必须在动画末帧量

`gear_group_envelope.json` 是 **rest pose** 的顶点坐标（前腿 Y 5.159–7.366，
比机顶 5.835 还高），那不是"放下"的姿态。旧 `LandingFootprint` 用"5 m ÷ 模型高 0.3472"
反推出 14.40 倍缩放与 3.333 m 足迹，也被整条作废（会得到一艘 96 m 的船）。
见 `docs/design/egress.md` §1.4 与 §9 V4。

本脚本直接对 GLB 求值：

1. 用 `glb_eval.Glb` 在 `LandingGear_Deploy` 的末帧（t = 2.0 s）采样；
2. 按 glTF 蒙皮公式求每个顶点在场景里的位置；
3. 以**主导权重骨**把顶点分成 `land.front` / `land01.L` / `land01.R` / 船体四类；
4. 每类取最低 2 cm 带内的顶点求 XZ 质心与最低 Y —— 单取一个最低顶点会被
   脚垫边缘的单个噪点带偏，2 cm 带是"接地面"而不是"最尖的那一点"。

## 输出

`landing_pose.json`（与本脚本同目录），字段含义见文件内 `note`。
脚本同时打印一份人读摘要，便于贴进设计文档 / 交接。

## 用法

    python docs/resources/starship_v1_rigged/tools/measure_landing_pose.py
"""

from __future__ import annotations

import json
import math
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from glb_eval import Glb  # noqa: E402

TOOL_DIR = os.path.dirname(os.path.abspath(__file__))
ASSET_DIR = os.path.dirname(TOOL_DIR)
GLB_PATH = os.path.join(ASSET_DIR, "starship_v1_rigged.glb")
OUTPUT_PATH = os.path.join(TOOL_DIR, "landing_pose.json")

CLIP_NAME = "LandingGear_Deploy"

# 三个接地点对应的骨名。子骨（land02.*）没有自己的关键帧，跟随父骨，不参与接地点判定。
GEAR_GROUPS = ("land.front", "land01.L", "land01.R")

# 接地面带厚度（米）：底部 2 cm 内的顶点视为"这一条腿的接地面"。
CONTACT_BAND_M = 0.02


def lowest_band(positions: np.ndarray) -> dict:
    """一组顶点里最低 `CONTACT_BAND_M` 带的 XZ 质心与最低 Y。"""
    minimum_y = float(positions[:, 1].min())
    mask = positions[:, 1] <= minimum_y + CONTACT_BAND_M
    band = positions[mask]
    return {
        "point_m": [float(band[:, 0].mean()), float(minimum_y), float(band[:, 2].mean())],
        "min_y_m": minimum_y,
        "band_vertex_count": int(mask.sum()),
        "band_span_m": {
            "x": [float(band[:, 0].min()), float(band[:, 0].max())],
            "z": [float(band[:, 2].min()), float(band[:, 2].max())],
        },
    }


def circumradius_and_center(points: np.ndarray) -> tuple[float, np.ndarray]:
    """三点在 XZ 平面上的外接圆（半径, 圆心）。公式 `R = abc / (4A)`。"""
    (ax, az), (bx, bz), (cx, cz) = points[:, [0, 2]]
    side_a = math.hypot(bx - cx, bz - cz)
    side_b = math.hypot(ax - cx, az - cz)
    side_c = math.hypot(ax - bx, az - bz)
    double_area = abs((bx - ax) * (cz - az) - (cx - ax) * (bz - az))
    area = double_area * 0.5
    if area <= 1e-9:
        return float("inf"), np.array([float("nan"), float("nan")])
    radius = side_a * side_b * side_c / (4.0 * area)
    # 外心：解 (x,y) 使得到三点等距（点在 XZ 平面）
    d = 2.0 * (ax * (bz - cz) + bx * (cz - az) + cx * (az - bz))
    ux = (
        (ax * ax + az * az) * (bz - cz)
        + (bx * bx + bz * bz) * (cz - az)
        + (cx * cx + cz * cz) * (az - bz)
    ) / d
    uz = (
        (ax * ax + az * az) * (cx - bx)
        + (bx * bx + bz * bz) * (ax - cx)
        + (cx * cx + cz * cz) * (bx - ax)
    ) / d
    return radius, np.array([ux, uz])


def measure(glb: Glb, clip_name: str) -> dict:
    animation = glb.animation_by_name(clip_name)
    duration_s = glb.animation_duration_s(animation)

    rest_globals = glb.global_matrices()
    posed_globals = glb.global_matrices(glb.sample_local_matrices(animation, duration_s))

    mesh_nodes = glb.mesh_node_indices()
    if len(mesh_nodes) != 1:
        raise ValueError(f"期望 1 个网格节点，实际 {len(mesh_nodes)}")

    def vertices(globals_: dict[int, np.ndarray]) -> dict:
        return glb.skinned_vertices(mesh_nodes[0], globals_)

    rest = vertices(rest_globals)
    posed = vertices(posed_globals)

    joint_names = posed["joint_names"]
    dominant = posed["dominant_joint"]
    positions = posed["positions"]

    gear_joint_indices = {name: joint_names.index(name) for name in GEAR_GROUPS}
    gear_vertex_mask = np.zeros(len(dominant), dtype=bool)
    contacts: dict[str, dict] = {}
    for name, joint_index in gear_joint_indices.items():
        mask = dominant == joint_index
        gear_vertex_mask |= mask
        if not mask.any():
            raise ValueError(f"{name} 没有主导权重顶点")
        contacts[name] = lowest_band(positions[mask])
        contacts[name]["vertex_count"] = int(mask.sum())

    hull_mask = ~gear_vertex_mask
    hull = lowest_band(positions[hull_mask])
    hull["vertex_count"] = int(hull_mask.sum())

    contact_points = np.array([contacts[name]["point_m"] for name in GEAR_GROUPS])
    radius_m, center_xz = circumradius_and_center(contact_points)

    gear_min_y = float(min(contacts[name]["min_y_m"] for name in GEAR_GROUPS))
    belly_clearance_m = hull["min_y_m"] - gear_min_y

    rest_contacts = {}
    rest_dominant = rest["dominant_joint"]
    # rest pose 的骨名与 posed 相同（同一 skin），但位置不同
    for name in GEAR_GROUPS:
        joint_index = joint_names.index(name)
        rest_contacts[name] = float(rest["positions"][rest_dominant == joint_index, 1].min())

    deployed_mask = positions[:, 1] < 0.0
    return {
        "glb": os.path.basename(GLB_PATH),
        "clip": clip_name,
        "clip_duration_s": round(duration_s, 6),
        "sampled_time_s": round(duration_s, 6),
        "note": (
            "接地点 = 该骨主导权重顶点里最低 2 cm 带的 XZ 质心与最低 Y（飞船局部坐标，米）。"
            "净空 = 船体（非起落架顶点）最低 Y − 三腿最低 Y。"
            "外接圆 = 三个接地点的 XZ 外接圆，用作降落足迹半径。"
            "本文件由 measure_landing_pose.py 生成，改模型后必须重跑。"
        ),
        "joint_names": joint_names,
        "contact_points_m": {
            name: {
                "x": round(contacts[name]["point_m"][0], 6),
                "y": round(contacts[name]["point_m"][1], 6),
                "z": round(contacts[name]["point_m"][2], 6),
                "vertex_count": contacts[name]["vertex_count"],
                "band_vertex_count": contacts[name]["band_vertex_count"],
            }
            for name in GEAR_GROUPS
        },
        "contact_points_rest_pose_y_m": {
            name: round(value, 6) for name, value in rest_contacts.items()
        },
        "gear_min_y_m": round(gear_min_y, 6),
        "hull_min_y_m": round(hull["min_y_m"], 6),
        "belly_clearance_m": round(belly_clearance_m, 6),
        "footprint_radius_m": round(radius_m, 6),
        "footprint_center_m": [round(float(center_xz[0]), 6), round(float(center_xz[1]), 6)],
        "deployed_bbox_m": {
            "min": [round(float(value), 6) for value in positions.min(axis=0)],
            "max": [round(float(value), 6) for value in positions.max(axis=0)],
            "size": [
                round(float(value), 6) for value in (positions.max(axis=0) - positions.min(axis=0))
            ],
        },
        "vertices_total": int(positions.shape[0]),
        "vertices_below_origin_after_deploy": int(deployed_mask.sum()),
    }


def main() -> int:
    if not os.path.exists(GLB_PATH):
        print(f"[fail] 找不到 {GLB_PATH}", file=sys.stderr)
        return 2
    glb = Glb(GLB_PATH)
    result = measure(glb, CLIP_NAME)
    with open(OUTPUT_PATH, "w", encoding="utf-8") as handle:
        json.dump(result, handle, ensure_ascii=False, indent=1)
        handle.write("\n")

    print(f"资产      : {result['glb']}")
    print(f"动画      : {result['clip']} 时长 {result['clip_duration_s']} s（在末帧采样）")
    print("三点接地（飞船局部，米）:")
    for name, point in result["contact_points_m"].items():
        print(f"  {name:10s} x={point['x']:+.4f}  y={point['y']:+.4f}  z={point['z']:+.4f}")
    print(f"三腿最低 Y: {result['gear_min_y_m']:+.4f} m")
    print(f"船体最低 Y: {result['hull_min_y_m']:+.4f} m")
    print(f"机腹净空  : {result['belly_clearance_m']:.4f} m")
    print(f"足迹半径  : {result['footprint_radius_m']:.4f} m")
    print(f"足迹圆心  : x={result['footprint_center_m'][0]:+.4f}  z={result['footprint_center_m'][1]:+.4f}")
    print(f"放下姿态包围盒: {result['deployed_bbox_m']['size']} (X × Y × Z)")
    print(f"rest pose 三腿最低 Y: {result['contact_points_rest_pose_y_m']}")
    print(f"写出 -> {OUTPUT_PATH}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
