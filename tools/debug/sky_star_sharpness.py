"""天图星点锐度 A/B：同一张天图改点绘前后，星点峰值与摊开面积的变化。

判据（对应 2026-12-06 负责人要求"星心必须是不透明发光像素"）：
- 峰值分布：局部极大值的高度直方图，改后 1.0 附近（255）应明显变多；
- 摊开面积：每个峰值周围 ≥ 50% 峰值的像素个数，改后应趋近 1。
"""

import sys

from PIL import Image


def star_peaks(path: str):
    image = Image.open(path).convert("RGB")
    width, height = image.size
    pixels = image.load()

    def value(x: int, y: int) -> int:
        r, g, b = pixels[x % width, y]
        return max(r, g, b)

    peaks = []
    for y in range(height):
        for x in range(width):
            v = value(x, y)
            if v < 90:
                continue
            if v >= value(x - 1, y) and v >= value(x + 1, y) and v >= value(x, y - 1) and v >= value(x, y + 1):
                # 摊开面积：3×3 内 ≥ 50% 峰值的像素数
                spread = sum(
                    1
                    for dy in (-1, 0, 1)
                    for dx in (-1, 0, 1)
                    if 0 <= y + dy < height and value(x + dx, y + dy) >= v * 0.5
                )
                peaks.append((v, spread))
    return peaks


def report(name: str, peaks) -> None:
    if not peaks:
        print(f"{name}: 无星点")
        return
    values = sorted(p[0] for p in peaks)
    spreads = [p[1] for p in peaks]
    saturated = sum(1 for p in peaks if p[0] >= 250)
    print(
        f"{name}: 峰值数={len(peaks)} 中位峰值={values[len(values) // 2]} "
        f"≥250 的占 {saturated / len(peaks) * 100:.1f}% "
        f"平均摊开={sum(spreads) / len(spreads):.2f} px "
        f"单像素峰占 {sum(1 for s in spreads if s == 1) / len(spreads) * 100:.1f}%",
    )
    histogram = [0] * 9
    for value in values:
        histogram[min(8, value * 9 // 256)] += 1
    print("  峰值直方图(0-28,29-56,…,227-255):", histogram)


def main() -> None:
    for path in sys.argv[1:]:
        report(path, star_peaks(path))


if __name__ == "__main__":
    main()
