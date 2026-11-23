r"""一次量出「一帧里哪几块纯色板画出来了」：A/B 差值按颜色方向逐类 argmax 分类。

## 为什么需要它

验证「某个距离的东西还画不画」时，最省事的做法是**一次摆多块不同颜色的板**，
拍两张（关 / 开）求差，再看每块板各命中多少像素。判据不是"看图"，
而是**逐通道数像素** —— 模拟器的空间层出图不稳（KB C20 / C21 / C63），
单帧"看不见"永远不能当结论，而"开关前后的差值"可以。

## 三个必须知道的坑

1. **必须 argmax，不能逐类各自筛阈值**：纯红 (229,0,0) 与纯白 (1,1,1) 的方向余弦是
   **0.577**，阈值一松红板会被同时算成白板，读数表现为"每块都命中三万像素"、
   六类 bbox 完全相同 —— 看起来像全都画出来了，其实全是同一批像素。
2. **颜色表必须与板子的定义一致且顺序一致**（见
   `app/src/main/java/com/spacetraveler/universe/adapter/GalaxyDistanceChart.kt`
   的 `CHART_PANEL_COLORS`）。第 0 块按约定是对照组。
3. **亮背景上的白板会被判成蓝板**：加法在**线性空间**做、截图是 sRGB 编码，
   所以板压在银河带上时"加白光"在 sRGB 里表现为蓝通道涨得最多
   （实测差值 `(115,134,201)`）。这类散点只占蓝板读数的 5–8%，
   所以判据看**主区像素数**（bbox 内），不要看孤立像素。

## 用法

```bash
python tools/emulator/shot.py .tmp-shots/a-off.png --hide-panels --burst 3
.\tools\debug\send-command.ps1 "galaxy chart 5 300 1000 2000 3000 6000"
python tools/emulator/shot.py .tmp-shots/a-on.png --hide-panels --burst 3
python tools/emulator/classify_panels.py .tmp-shots/a-off.png .tmp-shots/a-on.png 5 300 1000 2000 3000 6000
```

输出每块板一行：`主区` 像素数 + 内缩 bbox（1%–99% 分位，避开孤立像素）+ 散点数。
**主区 0 px = 没画出来**（被裁掉 / 被遮挡 / 落到窗框外），三种原因要靠几何参数区分，
不要直接下"被远平面裁了"的结论。
"""
import sys

import numpy as np
from PIL import Image

# 与 CHART_PANEL_COLORS 逐项一致（顺序也一致）：白 / 红 / 绿 / 蓝 / 黄 / 品红
COLORS = [
    (255, 255, 255),
    (255, 0, 0),
    (0, 255, 0),
    (0, 0, 255),
    (255, 255, 0),
    (255, 0, 255),
]
PREFIXES = ["白", "红", "绿", "蓝", "黄", "品红"]

# 差值低于这个模长当噪声（模拟器截图编码抖动约 ±6–8）
MIN_MAGNITUDE = 12.0

# 方向余弦低于这个值不归任何一类（夹在两类之间的像素宁可丢掉）
MIN_COSINE = 0.75

# 找主区时的分格边长（像素）。一块板约 88×72 px ⇒ 8 px 的格子会连成 11×9 的一片
CLUSTER_CELL_PIXELS = 8


def label_of(distance_text: str) -> str:
    """距离的人读写法，与画廊里的 `formatChartDistance` 同规则（只用于打印）。"""
    meters = float(distance_text)
    if meters >= 1e9:
        return f"{meters:.0e}m"
    if meters >= 1000:
        return f"{meters / 1000:g}km"
    return f"{int(meters)}m"


def load_rgb(path: str) -> np.ndarray:
    """读成 float32 RGB 数组（差值运算要避免 uint8 回绕）。"""
    return np.asarray(Image.open(path).convert("RGB"), dtype=np.float32)


def largest_cluster(rows: np.ndarray, columns: np.ndarray, cell: int = 8) -> tuple:
    """按 `cell` 像素分格，做 8 邻域连通，返回最大簇的格子掩码与它的外接框。

    ## 为什么不能直接用 min / max 或分位数

    亮背景上的白板会被判成蓝板（见模块文档第 3 条），这些散点铺满整条银河带，
    用 min/max 会把包围盒撑到 430×127，看起来像"蓝板画得到处都是"；
    1%–99% 分位也不够（散点数量与真板相当）。分格 + 连通后，真板是**一整片密格子**，
    散点各自成不了气候（零星格子不连通），于是"最大簇"就是那块板。

    @return `(成员格子掩码, 外接框)`，外接框是 `(行下, 行上, 列左, 列右)`；无像素时掩码为 `None`
    """
    if len(rows) == 0:
        return None, (0, -1, 0, -1)
    row_cells = rows // cell
    column_cells = columns // cell
    shape = (int(row_cells.max()) + 1, int(column_cells.max()) + 1)
    grid = np.zeros(shape, dtype=np.int64)
    np.add.at(grid, (row_cells, column_cells), 1)

    visited = np.zeros(shape, dtype=bool)
    best_cells, best_bbox, best_size = None, (0, -1, 0, -1), -1
    for start_row, start_column in zip(*np.nonzero(grid > 0)):
        if visited[start_row, start_column]:
            continue
        stack = [(start_row, start_column)]
        visited[start_row, start_column] = True
        members = []
        size = 0
        while stack:
            current_row, current_column = stack.pop()
            members.append((current_row, current_column))
            size += int(grid[current_row, current_column])
            for delta_row in (-1, 0, 1):
                for delta_column in (-1, 0, 1):
                    next_row = current_row + delta_row
                    next_column = current_column + delta_column
                    if not (0 <= next_row < shape[0] and 0 <= next_column < shape[1]):
                        continue
                    if visited[next_row, next_column] or grid[next_row, next_column] == 0:
                        continue
                    visited[next_row, next_column] = True
                    stack.append((next_row, next_column))
        if size > best_size:
            best_size = size
            member_rows = np.asarray([item[0] for item in members])
            member_columns = np.asarray([item[1] for item in members])
            best_cells = np.zeros(shape, dtype=bool)
            best_cells[member_rows, member_columns] = True
            best_bbox = (
                int(member_rows.min() * cell),
                int(member_rows.max() * cell + cell - 1),
                int(member_columns.min() * cell),
                int(member_columns.max() * cell + cell - 1),
            )
    return best_cells, best_bbox


def classify(off_path: str, on_path: str, distances) -> int:
    off = load_rgb(off_path)
    on = load_rgb(on_path)
    if off.shape != on.shape:
        print(f"尺寸不一致：{off.shape} vs {on.shape}")
        return 2
    if len(distances) > len(COLORS):
        print(f"最多 {len(COLORS)} 块板（配色表长度）")
        return 2

    delta = on - off
    magnitude = np.linalg.norm(delta, axis=2)
    # 归一化方向：只有方向能区分"哪一块板"，强度会被加法饱和吃掉
    normalized = delta / np.maximum(magnitude, 1e-6)[:, :, None]

    palette = np.asarray(COLORS[: len(distances)], dtype=np.float32)
    palette /= np.linalg.norm(palette, axis=1)[:, None]
    cosines = normalized @ palette.T
    best = np.argmax(cosines, axis=2)
    best_cos = np.max(cosines, axis=2)

    significant = magnitude > MIN_MAGNITUDE
    matched = significant & (best_cos > MIN_COSINE)
    print(
        f"差值显著像素（|Δ|>{MIN_MAGNITUDE:.0f}）：{int(significant.sum())} / {magnitude.size}"
        f"   归到某块板：{int(matched.sum())}"
    )
    for index, distance in enumerate(distances):
        mask = matched & (best == index)
        name = f"{PREFIXES[index]}{label_of(distance)}"
        count = int(mask.sum())
        if count == 0:
            print(f"  {name:12s} 主区        0 px   -> 没画出来（被裁 / 被遮挡 / 落在窗框外）")
            continue
        rows, columns = np.nonzero(mask)
        member_cells, (row_low, row_high, column_low, column_high) = largest_cluster(rows, columns, CLUSTER_CELL_PIXELS)
        inside = member_cells[rows // CLUSTER_CELL_PIXELS, columns // CLUSTER_CELL_PIXELS]
        print(
            f"  {name:12s} 主区 {int(inside.sum()):7d} px   "
            f"bbox y[{row_low},{row_high}] x[{column_low},{column_high}]  "
            f"宽高={column_high - column_low + 1}×{row_high - row_low + 1}  "
            f"散点={count - int(inside.sum())}  "
            f"平均强度={magnitude[mask].mean():.0f} 平均余弦={best_cos[mask].mean():.2f}"
        )
    return 0


def main(argv) -> int:
    if len(argv) < 2:
        print(__doc__)
        return 2
    return classify(argv[0], argv[1], argv[2:] or ["5", "30", "300", "6000"])


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
