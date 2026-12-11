"""天空灰雾 A/B 的像素统计（真机 spatial 截图逐张对比）。

用法：
    python tools/perf/analyze_haze_ab.py artifacts/device-logs/haze-ab

输出：每张图的上半幅（天空区）亮度 / 饱和度 / 灰度，以及相对基线的变化像素占比与平均绝对差。

为什么按"上半幅"统计而不是整幅：下半幅是地面（地形与雾），它自己也会吃掉变化；
本脚本只回答"天空这一块的灰雾是谁画的"，所以固定 `SKY_ROWS` 区域。
"""

import sys
from pathlib import Path

try:
    from PIL import Image
except ImportError:  # pragma: no cover - 环境缺依赖时直接告诉怎么装
    raise SystemExit("需要 pillow：pip install pillow")

SKY_ROWS = 0.45  # 只看画面上部 45%（天空区）
CHANGE_THRESHOLD = 8  # 单通道差 > 8 级算"这块像素变了"
SAT_EPS = 1.0


def load(path: Path) -> list[list[tuple[int, int, int]]]:
    """读成 RGB 像素表（只保留天空区，按行截断）。"""
    with Image.open(path) as image:
        rgb = image.convert("RGB")
        width, height = rgb.size
        rows = max(1, int(height * SKY_ROWS))
        pixels = rgb.load()
        return [[pixels[x, y] for x in range(0, width, 4)] for y in range(0, rows, 4)]


def stats(grid: list[list[tuple[int, int, int]]]) -> dict:
    """天空区的亮度、饱和度（max-min）与灰度占比。"""
    total = 0
    sum_luma = 0.0
    sum_sat = 0.0
    gray_count = 0
    for row in grid:
        for r, g, b in row:
            luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
            sat = max(r, g, b) - min(r, g, b)
            sum_luma += luma
            sum_sat += sat
            if sat <= SAT_EPS * 3:
                gray_count += 1
            total += 1
    return {
        "luma": sum_luma / total,
        "sat": sum_sat / total,
        "gray_share": 100.0 * gray_count / total,
    }


def diff(a: list[list[tuple[int, int, int]]], b: list[list[tuple[int, int, int]]]) -> dict:
    """两张同尺寸天空区网格的差异：变化像素占比与平均绝对差。"""
    changed = 0
    total = 0
    abs_sum = 0.0
    for row_a, row_b in zip(a, b):
        for (ra, ga, ba), (rb, gb, bb) in zip(row_a, row_b):
            delta = max(abs(ra - rb), abs(ga - gb), abs(ba - bb))
            if delta > CHANGE_THRESHOLD:
                changed += 1
            abs_sum += delta
            total += 1
    return {"changed_share": 100.0 * changed / total, "mean_abs": abs_sum / total}


def main(argv: list[str]) -> int:
    directory = Path(argv[1]) if len(argv) > 1 else Path("artifacts/device-logs/haze-ab")
    files = sorted(directory.glob("*.png"))
    if not files:
        raise SystemExit(f"{directory} 里没有 PNG")

    grids = {path.name: load(path) for path in files}
    print(f"{'图':<26}{'亮度':>8}{'饱和':>8}{'近灰占比%':>11}")
    for name, grid in grids.items():
        s = stats(grid)
        print(f"{name:<26}{s['luma']:>8.1f}{s['sat']:>8.1f}{s['gray_share']:>11.1f}")

    baseline_name = files[0].name
    baseline = grids[baseline_name]
    print(f"\n相对基线 {baseline_name}：")
    print(f"{'对比图':<26}{'变化像素%':>11}{'平均绝对差':>11}")
    for name, grid in grids.items():
        if name == baseline_name:
            continue
        d = diff(baseline, grid)
        print(f"{name:<26}{d['changed_share']:>11.1f}{d['mean_abs']:>11.2f}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
