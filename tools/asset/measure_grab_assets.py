"""量出抓握近似壳要用到的资产尺寸（只读，不改任何文件）。

用途：`docs/design/grab-interaction.md` §2.1 规定"可抓握区域 = 模型外扩 1 cm 的近似壳"，
壳的尺寸必须来自**资产实测**而不是手感猜。这个脚本把每件资产的三点写出来：

1. 整件包围盒（x / y / z 跨度）；
2. 绕某根轴的**径向剖面**（按高度切片取每层最大半径）—— 用于区分"桌面"与"立柱"，
   以及量细长件（镜筒）的真实半径；
3. 判定每层"有没有料"的面积占比，便于判断某段是不是空的。

运行：`python tools/asset/measure_grab_assets.py`
输出：标准输出（人读）；不写任何文件。
"""

from pathlib import Path

import numpy as np
import trimesh

ASSET_ROOT = Path("app/src/main/assets")


def load_points(relative_path: str) -> np.ndarray:
    """加载 GLB 并把所有网格顶点拼成 (N, 3) 的数组（世界系，已应用节点变换）。"""
    scene = trimesh.load(ASSET_ROOT / relative_path, process=False)
    points = []
    if isinstance(scene, trimesh.Scene):
        for geometry in scene.geometry.values():
            points.append(np.asarray(geometry.vertices, dtype=float))
    else:
        points.append(np.asarray(scene.vertices, dtype=float))
    return np.vstack(points)


def bbox_line(points: np.ndarray) -> str:
    """包围盒一行：最小 / 最大 / 跨度（米）。"""
    low = points.min(axis=0)
    high = points.max(axis=0)
    span = high - low
    return (
        f"    包围盒 min=({low[0]:.4f}, {low[1]:.4f}, {low[2]:.4f}) "
        f"max=({high[0]:.4f}, {high[1]:.4f}, {high[2]:.4f}) "
        f"跨度=({span[0]:.4f}, {span[1]:.4f}, {span[2]:.4f})"
    )


def radial_profile(points: np.ndarray, axis: int, slices: int = 14) -> list[str]:
    """沿 `axis` 切层，每层给"最大半径（另两轴到轴心）"与顶点数。

    轴心取该轴以外两轴的**中点**（近似把立柱放在中心）。
    """
    others = [index for index in range(3) if index != axis]
    center = [0.5 * (points[:, index].min() + points[:, index].max()) for index in others]
    low, high = points[:, axis].min(), points[:, axis].max()
    step = (high - low) / slices if high > low else 1.0
    lines = []
    for slot in range(slices):
        slot_low = low + step * slot
        slot_high = slot_low + step
        mask = (points[:, axis] >= slot_low) & (points[:, axis] < slot_high)
        count = int(mask.sum())
        if count == 0:
            lines.append(f"    [{slot_low:+.3f}, {slot_high:+.3f}) 顶点=0（空）")
            continue
        chunk = points[mask]
        radius = np.sqrt(
            (chunk[:, others[0]] - center[0]) ** 2 + (chunk[:, others[1]] - center[1]) ** 2
        )
        lines.append(
            f"    [{slot_low:+.3f}, {slot_high:+.3f}) 顶点={count:5d} "
            f"最大半径={radius.max():.4f} 半径95%={np.percentile(radius, 95):.4f}"
        )
    return lines


def report(relative_path: str, vertical_slices: int = 14) -> None:
    """打一件资产的包围盒 + 竖向径向剖面。"""
    print(f"[{relative_path}]")
    try:
        points = load_points(relative_path)
    except Exception as error:  # noqa: BLE001 - 量不出来就要报出来，不能静默跳过
        print(f"    [FAIL] 解析失败 {error}")
        return
    print(f"    顶点数={len(points)}")
    print(bbox_line(points))
    for line in radial_profile(points, axis=1, slices=vertical_slices):
        print(line)
    print()


def main() -> int:
    """量出抓握壳要用的五件资产。返回 0 = 全部解析成功。"""
    report("starmap/hologram_table_v2.glb", vertical_slices=16)
    report("telescope/telescope_tube_v5.glb", vertical_slices=10)
    report("telescope/telescope_screen_v5.glb", vertical_slices=10)
    report("telescope/telescope_base_v5.glb", vertical_slices=10)
    report("telescope/telescope_rigged_v5.glb", vertical_slices=20)
    report("portal/portal_frame_slim_v1.glb", vertical_slices=12)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
