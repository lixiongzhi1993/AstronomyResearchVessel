"""判断一张等距柱面天图里有没有"烘焙进去的点星"，并给出亮度分位。

用法：python tools/sky/inspect_star_content.py <图> [<图> ...]

为什么需要它：`tools/sky/README.md` 记着同一个输出文件名被"带 + 星点"和"只烤带"
两版共用，烘焙前必须核对来源。这里用可复现的数值代替肉眼：
点星 = 单像素（1–2 px）比周围 5 px 中位数亮一个数量级的像素。
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
from PIL import Image


def report(path: Path) -> None:
    rgb = np.asarray(Image.open(path).convert("RGB"), dtype=np.float32) / 255.0
    gray = rgb @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    # 3×3 邻域中位数：点星会把自己从这个中位数里"甩出去"。
    padded = np.pad(gray, 1, mode="edge")
    neighbours = np.stack(
        [padded[dy : dy + gray.shape[0], dx : dx + gray.shape[1]] for dy in range(3) for dx in range(3)]
    )
    local_median = np.median(neighbours, axis=0)
    spike = gray - local_median
    hot = (spike > 0.05) & (gray > 0.06)
    print(
        "{}: {}x{}  平均亮度={:.4f} p97={:.3f} p99.9={:.4f}  "
        "点星像素={}（{:.4f}%）".format(
            path.name,
            gray.shape[1],
            gray.shape[0],
            float(gray.mean()),
            float(np.quantile(gray, 0.97)),
            float(np.quantile(gray, 0.999)),
            int(hot.sum()),
            100.0 * float(hot.mean()),
        )
    )


if __name__ == "__main__":
    for argument in sys.argv[1:]:
        report(Path(argument))
