"""连拍帧差分：判断"窗外是否有东西在动"。

为什么需要它：飞行时姿态不变的话，天球是静止的，屏幕上唯一会动的就是**星尘**。
所以"相邻两帧在窗区内的差异"就是星尘是否在渲染、是否在流动的客观证据；
停住之后相邻两帧应当几乎完全相同。

用法：
    python tools/debug/burst_motion.py .tmp-shots/dust
"""

import sys
from pathlib import Path

import numpy as np
from PIL import Image


def luminance(path: Path) -> np.ndarray:
    image = Image.open(path).convert("RGB")
    return np.asarray(image, dtype=np.float32).mean(axis=2)


def main() -> None:
    directory = Path(sys.argv[1] if len(sys.argv) > 1 else ".tmp-shots/dust")
    frames = sorted(directory.glob("*.png"))
    if len(frames) < 2:
        print("至少需要两张截图")
        return

    lum = [luminance(path) for path in frames]
    for index in range(1, len(lum)):
        delta = np.abs(lum[index] - lum[index - 1])
        # 只统计"明显的亮度变化"，滤掉编码噪声
        changed = int(np.count_nonzero(delta > 12.0))
        print(
            f"{frames[index-1].name} -> {frames[index].name}: "
            f"mean|d|={delta.mean():6.2f}  changed_px={changed:7d}  max|d|={delta.max():6.1f}"
        )

    print()
    for index, path in enumerate(frames):
        bright = float(np.mean(lum[index]))
        peak = float(np.max(lum[index]))
        hot = int(np.count_nonzero(lum[index] > 90.0))
        print(f"{path.name}: mean={bright:6.2f} max={peak:6.1f} hot_px(>90)={hot:7d}")


if __name__ == "__main__":
    main()
