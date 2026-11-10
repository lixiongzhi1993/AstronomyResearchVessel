"""连拍帧的**分区差分**：证明"窗里的东西在动"，且动的是窗而不是 HUD。

## 为什么需要它

模拟器截不到稳定的空间层（KB C20），单张截图不能说"没渲染"；而
KB C29 的解法是**前后两帧求差**：只有窗所在区域有差异，其余为 0。
那条证据不依赖"看懂图"，只依赖数字 —— 我这把尺子就是它的通用版。

## 怎么读输出

把画面切成 `cols × rows` 格，逐格算相邻帧的平均绝对亮度差：

- 窗区格子明显 > 0（几十以上），其余接近 0 → **窗里有会动的内容**（星空在跟姿态转）；
- 全图都接近 0 → 场景没更新，或窗内没有任何几何（两种要用日志区分）；
- 只有一个小角落 > 0 → 那是 HUD 读数在变，**不是窗外**。

用法：
    python tools/debug/grid_motion.py .tmp-shots/burst60km
    python tools/debug/grid_motion.py .tmp-shots/burst60km --cols 8 --rows 6
"""

from __future__ import annotations

import argparse
import pathlib

import numpy as np
from PIL import Image

# 低于这个亮度差算编码噪声：JPEG/WebP 与模拟器合成都会带来 1–3 的抖动
NOISE_FLOOR = 4.0


def luminance(path: pathlib.Path) -> np.ndarray:
    """读出灰度图（float32）；截图损坏时抛异常，由调用方跳过。"""
    with Image.open(path) as raw:
        return np.asarray(raw.convert("RGB"), dtype=np.float32).mean(axis=2)


def grid_delta(a: np.ndarray, b: np.ndarray, cols: int, rows: int) -> np.ndarray:
    """返回 `rows × cols` 的分格平均绝对差。"""
    height, width = a.shape
    cell_w = width // cols
    cell_h = height // rows
    result = np.zeros((rows, cols), dtype=np.float32)
    for row in range(rows):
        for col in range(cols):
            y0, y1 = row * cell_h, (row + 1) * cell_h
            x0, x1 = col * cell_w, (col + 1) * cell_w
            result[row, col] = float(np.abs(a[y0:y1, x0:x1] - b[y0:y1, x0:x1]).mean())
    return result


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frames_dir", nargs="?", default=r".tmp-shots/burst")
    parser.add_argument("--cols", type=int, default=6, help="横向格数")
    parser.add_argument("--rows", type=int, default=4, help="纵向格数")
    arguments = parser.parse_args(argv)
    directory = pathlib.Path(arguments.frames_dir)
    frames = sorted(directory.glob("*.png"))
    if len(frames) < 2:
        print(f"至少需要两张截图：{directory}", flush=True)
        return 1

    images = []
    names = []
    for frame in frames:
        try:
            images.append(luminance(frame))
            names.append(frame.name)
        except Exception as error:  # 坏帧直接跳过，别让一张传输中断毁掉整轮
            print(f"{frame.name}: 读取失败 -> {error}")

    stacked = []
    for index in range(1, len(images)):
        delta = grid_delta(images[index - 1], images[index], arguments.cols, arguments.rows)
        stacked.append(delta)
        moved = int(np.count_nonzero(delta > NOISE_FLOOR))
        print(
            f"{names[index - 1]:>10} -> {names[index]:<10} "
            f"全图={delta.mean():6.2f} 最大格={delta.max():6.2f} 活跃格={moved}/{delta.size}"
        )
        print("      " + " ".join(f"{value:7.2f}" for value in delta.max(axis=0)))

    if not stacked:
        return 1

    # 汇总：逐格的**最大**差值 —— 判断"哪里动过"，比平均更能顶住个别黑帧
    maximum = np.maximum.reduce(stacked)
    print()
    print(f"逐格最大差值（{arguments.cols} 列 × {arguments.rows} 行）：")
    for row in range(arguments.rows):
        print("  " + " ".join(f"{maximum[row, col]:7.2f}" for col in range(arguments.cols)))

    overall = float(maximum.max())
    active = int(np.count_nonzero(maximum > NOISE_FLOOR))
    print()
    print(f"全图最大格差 {overall:.2f}；超过噪声底（{NOISE_FLOOR}）的格子 {active}/{maximum.size}")
    if overall <= NOISE_FLOOR:
        print("结论：整轮连拍没有任何区域变化 —— 场景没更新，或窗内没有可动内容（两者需日志区分）。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(__import__("sys").argv[1:]))
