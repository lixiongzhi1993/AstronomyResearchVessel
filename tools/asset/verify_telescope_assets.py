"""校验工程内望远镜 v5 资产能正常解析、面数与关节层级未损坏。

用途：并发跑过 `build_telescope.py` 之后确认导出文件没被写坏（半截文件在 trimesh 里会直接抛）。
另含一条**回归锁**（BUG-0242）：整机 GLB 里屏幕的静止姿态必须挂在 `Screen` 网格节点上，
否则屏面会朝墙（与设计差 154°）。只读，不改任何东西。
"""

from pathlib import Path

import numpy as np
import trimesh

ASSET_DIR = Path("app/src/main/assets/telescope")

EXPECTED_FACES = {
    "telescope_base_v5.glb": 916,
    "telescope_fork_v5.glb": 432,
    "telescope_tube_v5.glb": 1728,
    "telescope_arm_v5.glb": 252,
    "telescope_screen_v5.glb": 242,
    "telescope_rigged_v5.glb": 3570,
}

# 整机必须带的关节节点（运行时按名字找的锚点）
EXPECTED_JOINTS = ("YawJoint", "PitchJoint", "ScreenArmJoint", "ScreenWristJoint")

# 屏幕面法线的设计值（世界系）：静止姿态 RotY(+168°) · RotX(+23°) 作用在网格的本地 −Z 上。
# 容差 1e-2 只用来吸收 float32 导出的舍入，不是"大概对就行"。
EXPECTED_SCREEN_NORMAL = np.array([-0.191, 0.391, 0.900])
SCREEN_NORMAL_TOLERANCE = 1e-2


def screen_world_normal(scene: trimesh.Scene, node_name: str = "Screen") -> np.ndarray | None:
    """沿节点父链累乘局部矩阵，返回该节点本地 −Z 在世界系的方向；节点缺失返回 None。"""
    parents = scene.graph.transforms.parents
    edge_data = scene.graph.transforms.edge_data
    if node_name not in scene.graph.nodes:
        return None

    node_to_world = np.eye(4)
    node = node_name
    while True:
        parent = parents.get(node, scene.graph.base_frame)
        matrix = np.asarray(edge_data[(parent, node)]["matrix"], dtype=float)
        node_to_world = matrix @ node_to_world
        if parent == scene.graph.base_frame:
            break
        node = parent
    return node_to_world[:3, :3] @ np.array([0.0, 0.0, -1.0])


def main() -> int:
    """逐个加载并核对面数；整机额外核对关节节点名与屏幕法线。返回 0 表示全部通过。"""
    failed = 0
    for name, expected in EXPECTED_FACES.items():
        path = ASSET_DIR / name
        try:
            scene = trimesh.load(path, process=False)
        except Exception as error:  # noqa: BLE001 - 校验脚本要把任何解析失败都报出来
            print(f"[FAIL] {name}: 解析失败 {error}")
            failed += 1
            continue

        if isinstance(scene, trimesh.Scene):
            faces = sum(len(geometry.faces) for geometry in scene.geometry.values())
            nodes = {str(node) for node in scene.graph.nodes}
        else:
            faces, nodes = len(scene.faces), set()

        status = "ok" if faces == expected else "FAIL"
        if faces != expected:
            failed += 1
        print(f"[{status:4s}] {name:28s} 面={faces:5d}（应 {expected}） B={path.stat().st_size}")

        if name == "telescope_rigged_v5.glb":
            missing = [joint for joint in EXPECTED_JOINTS if joint not in nodes]
            if missing:
                print(f"[FAIL] 缺关节节点：{missing}")
                failed += 1
            else:
                print(f"       关节齐全：{', '.join(EXPECTED_JOINTS)}")

            normal = screen_world_normal(scene)
            if normal is None:
                print("[FAIL] 缺 Screen 节点，屏幕无法绕腕球心翻")
                failed += 1
            else:
                # 归一化后比较方向，避免"节点带缩放"这种意外把判据带偏
                normal = normal / np.linalg.norm(normal)
                error = float(np.linalg.norm(normal - EXPECTED_SCREEN_NORMAL))
                status = "ok" if error <= SCREEN_NORMAL_TOLERANCE else "FAIL"
                if error > SCREEN_NORMAL_TOLERANCE:
                    failed += 1
                print(
                    f"[{status:4s}] 屏幕静止法线 = {np.round(normal, 3)}"
                    f"（应 {np.round(EXPECTED_SCREEN_NORMAL, 3)}，误差 {error:.4f}）"
                )

    print("PASS" if failed == 0 else f"{failed} 项失败")
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
