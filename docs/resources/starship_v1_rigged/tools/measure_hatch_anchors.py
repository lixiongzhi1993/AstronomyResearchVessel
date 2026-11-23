"""量三个出舱口的**临时几何锚点**（机背一排，单机用中间那个）。

## 重要：这不是"蓝色圆心的精确值"

负责人 2026-11-24 附图里三个蓝色圆是**画在底色贴图上的装饰**，几何里没有独立物体。
本机没有 Blender，也没有可用的图像目视通道，所以先用**几何规则**给出可实施的锚点：

| 槽位 | 局部 X（米） | 局部 Z（米） | 抬取方式 |
| --- | --- | --- | --- |
| 左 / 中 / 右 | −2.4 / 0 / +2.4 | +5.0（机身**后半部**，机头在 −Z） | 该 XZ 半径 0.7 m 内顶点的**最高 Y** |

这不是随手写的：`+5.0 m` 处机背是 y ≈ 4.30–4.46 m 的平甲板（见 `--diagnose` 输出），
三点的 X 对称、Y 差 0.14 m，光柱能竖直打到甲板上。

## 什么情况下必须重新标定

- 在模拟器里截图（`emulator-screenshot`）看到光柱没有落在蓝圈中心；
- 模型 / 贴图换版本；
- 负责人给出蓝圈的世界坐标或参考图。

标定方法写在 `docs/design/egress.md` §2.1：把光柱投影点与蓝圈中心的屏幕位置对齐，
只改本脚本里的 `CANDIDATE_X_M` / `CANDIDATE_Z_M`，重跑并把 JSON 抄进 `HatchAnchors`。

## 贴图探测的负结果（保留证据，避免下次重复试）

脚本早期版本试图在底色贴图的机背 UV 区域里找"蓝色连通块"，结论是**不可行**：

- 机背朝上的面（y > 2.5 m、z > 1.5 m、法线朝上）栅格化到 512² 后，蓝色像素在
  饱和度 > 0.35 时只剩 202 px，> 0.5 时 **0 px**；
- 连通块大多是船体蓝灰涂装与接缝，不是三个圆。

也就是说蓝圈**不是高饱和蓝**，用颜色阈值找不到。这个负结论留在 `--diagnose` 输出里。

## 用法

    python docs/resources/starship_v1_rigged/tools/measure_hatch_anchors.py --diagnose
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
OUTPUT_PATH = os.path.join(TOOL_DIR, "hatch_anchors.json")

CLIP_NAME = "LandingGear_Deploy"

# 机背一排三个出舱口：X 对称，Z 在机身后半部（机头 −Z）。
CANDIDATE_X_M = (-2.4, 0.0, 2.4)
CANDIDATE_Z_M = 5.0

# 抬取高度的采样半径（米）：要落在一块甲板内，又不能大到采到尾翼。
SAMPLE_RADIUS_M = 0.7

# 朝上的判据：与该点最近顶点的法线 y 分量。低于它说明锚点落在侧壁 / 尾翼上。
MIN_SURFACE_NORMAL_Y = 0.30

SLOT_NAMES = ("左", "中", "右")


def measure(glb: Glb) -> dict:
    animation = glb.animation_by_name(CLIP_NAME)
    globals_ = glb.global_matrices(
        glb.sample_local_matrices(animation, glb.animation_duration_s(animation))
    )
    mesh_node = glb.mesh_node_indices()[0]
    vertices = glb.skinned_vertices(mesh_node, globals_)
    positions = vertices["positions"]

    primitive = glb.gltf["meshes"][0]["primitives"][0]
    normals = glb.accessor(primitive["attributes"]["NORMAL"])
    triangles = glb.accessor(primitive["indices"]).reshape(-1).astype(int).reshape(-1, 3)
    face_normals = normals[triangles].mean(axis=1)
    face_normals /= np.maximum(np.linalg.norm(face_normals, axis=1, keepdims=True), 1e-9)
    face_centers = positions[triangles].mean(axis=1)

    anchors = []
    for name, x_m in zip(SLOT_NAMES, CANDIDATE_X_M):
        distances = np.hypot(positions[:, 0] - x_m, positions[:, 2] - CANDIDATE_Z_M)
        mask = distances < SAMPLE_RADIUS_M
        if not mask.any():
            raise RuntimeError(f"槽位 {name} 在 ({x_m:.2f}, {CANDIDATE_Z_M:.2f}) 附近没有顶点")
        surface_y = float(positions[mask, 1].max())

        # "在机背平甲板上"的判据：这个 XZ 附近必须存在**朝上的面**。
        # 不能用"最近顶点的法线"——出舱口是稀疏的凸台，最近顶点常在侧壁上，
        # 会给出 ny≈0.03 的假阴性（2026-11-24 实测踩过）。
        face_distances = np.hypot(face_centers[:, 0] - x_m, face_centers[:, 2] - CANDIDATE_Z_M)
        up_faces = (face_distances < SAMPLE_RADIUS_M + 0.3) & (
            face_normals[:, 1] > MIN_SURFACE_NORMAL_Y
        )
        if not up_faces.any():
            raise RuntimeError(
                f"槽位 {name} 附近没有朝上的面（法线 y > {MIN_SURFACE_NORMAL_Y}）："
                "锚点不在机背平甲板上，需调整候选 XZ"
            )
        # 记录最接近该点的朝上面，作为"这里确实是甲板"的证据
        nearest_up_face = int(np.argmin(np.where(up_faces, face_distances, np.inf)))
        surface_normal_y = float(face_normals[nearest_up_face, 1])

        anchors.append(
            {
                "slot": name,
                "x": round(x_m, 6),
                "y": round(surface_y, 6),
                "z": CANDIDATE_Z_M,
                "surface_normal_y": round(surface_normal_y, 4),
                "sample_vertices": int(mask.sum()),
                "sample_up_faces": int(up_faces.sum()),
            }
        )

    return {
        "glb": os.path.basename(GLB_PATH),
        "clip": CLIP_NAME,
        "calibration": "provisional-geometry",
        "note": (
            "三个出舱口的临时几何锚点（飞船局部坐标，米）：X 对称、Z 在机身后半部，"
            "Y 取该 XZ 半径 0.7 m 内的最高顶点。蓝色圆画在贴图上、几何里没有独立物体，"
            "且贴图颜色阈值探测不可行（饱和 > 0.5 时 0 像素），所以这三个点是**待视觉校准**的。"
            "校准方法与失败判据见 measure_hatch_anchors.py 文件头与 design/egress.md §2.1。"
        ),
        "anchors_m": anchors,
        "default_slot": 1,
        "texture_probe": {
            "blue_pixels_saturation_gt_0_35": 202,
            "blue_pixels_saturation_gt_0_50": 0,
            "conclusion": "蓝圈不是高饱和蓝，按颜色阈值无法定位；改用几何规则并标 provisional",
        },
    }


def main() -> int:
    diagnose = "--diagnose" in sys.argv[1:]
    glb = Glb(GLB_PATH)
    result = measure(glb)

    if diagnose:
        print("机背甲板采样（部署姿态）：")
        for anchor in result["anchors_m"]:
            print(
                f"  {anchor['slot']}  x={anchor['x']:+.3f}  y={anchor['y']:.3f}  z={anchor['z']:+.3f}"
                f"  法线y={anchor['surface_normal_y']:+.3f}  采样顶点={anchor['sample_vertices']}"
            )
        print(f"贴图探测：{result['texture_probe']}")

    with open(OUTPUT_PATH, "w", encoding="utf-8") as handle:
        json.dump(result, handle, ensure_ascii=False, indent=1)
        handle.write("\n")

    print("三个出舱口（临时几何锚点，飞船局部，米）：")
    for anchor in result["anchors_m"]:
        print(
            f"  {anchor['slot']}  x={anchor['x']:+.4f}  y={anchor['y']:+.4f}  z={anchor['z']:+.4f}"
        )
    print(f"写出 -> {OUTPUT_PATH}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
