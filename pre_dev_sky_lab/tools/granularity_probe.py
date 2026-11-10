"""星点颗粒度探针：判断"星点多得能看出来"还是"糊成一片光"。

用法：
    python tools/granularity_probe.py out/galaxy-scene-seed7-1600x900.png

三个判据：
1. `peak_count`：真正的点状局部极大（比 8 邻域亮且高出局部中位数 0.02），
   这是"肉眼能数出来的星点"的近似；
2. `highpass_rms`：原图减 3 px 高斯模糊后的均方根，衡量高频细节总量；
3. `highpass_ratio`：高频能量 / 低频能量，太大说明全图噪点，太小说明糊。
"""

import sys

import numpy as np
from PIL import Image


def gaussian_blur(image: np.ndarray, sigma: float) -> np.ndarray:
    """可分离高斯模糊（边界用 reflect，避免黑边把边缘像素判成高频）。"""
    radius = max(1, int(round(sigma * 3)))
    offsets = np.arange(-radius, radius + 1, dtype=np.float64)
    kernel = np.exp(-0.5 * (offsets / sigma) ** 2)
    kernel /= kernel.sum()
    height, width = image.shape
    padded = np.pad(image, radius, mode="reflect")
    horizontal = np.zeros((padded.shape[0], width), dtype=np.float64)
    for index, weight in enumerate(kernel):
        horizontal += weight * padded[:, index:index + width]
    out = np.zeros_like(image)
    for index, weight in enumerate(kernel):
        out += weight * horizontal[index:index + height, :]
    return out


def local_median(image: np.ndarray, radius: int) -> np.ndarray:
    """(2r+1)² 邻域中位数，用排序后取中间值实现（图小，够用）。"""
    height, width = image.shape
    padded = np.pad(image, radius, mode="reflect")
    windows = np.lib.stride_tricks.sliding_window_view(padded, (2 * radius + 1, 2 * radius + 1))
    return np.median(windows.reshape(height, width, -1), axis=-1)


def ascii_map(image: np.ndarray, columns: int = 72) -> str:
    """把高频图压成字符图，用来定位颗粒集中在哪。"""
    height, width = image.shape
    rows = max(1, int(round(columns * height / width * 0.5)))
    ramp = " .:-=+*#%@"
    lines = []
    for row in range(rows):
        y0, y1 = row * height // rows, max((row + 1) * height // rows, row * height // rows + 1)
        chars = []
        for column in range(columns):
            x0, x1 = column * width // columns, max((column + 1) * width // columns, column * width // columns + 1)
            block = image[y0:y1, x0:x1].mean()
            chars.append(ramp[int(min(len(ramp) - 1, max(0, block ** 0.5 * (len(ramp) - 1))))])
        lines.append("".join(chars))
    return "\n".join(lines)


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    path = sys.argv[1]
    rgb = np.asarray(Image.open(path).convert("RGB"), dtype=np.float64) / 255.0
    luminance = 0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]

    low = gaussian_blur(luminance, 3.0)
    high = luminance - low
    high_rms = float(np.sqrt(np.mean(high ** 2)))
    low_rms = float(np.sqrt(np.mean(low ** 2)))
    print(f"尺寸: {luminance.shape[1]}x{luminance.shape[0]}")
    print(f"highpass_rms = {high_rms:.5f}")
    print(f"highpass_ratio = {high_rms / max(low_rms, 1e-9):.4f}")

    median = local_median(luminance, 2)
    peak = (luminance > np.roll(luminance, 1, 0)) & (luminance > np.roll(luminance, -1, 0))
    peak &= (luminance > np.roll(luminance, 1, 1)) & (luminance > np.roll(luminance, -1, 1))
    peak &= (luminance - median) > 0.02
    print(f"peak_count = {int(peak.sum())}（门槛：可见星点应 ≥ 2000）")
    print(f"peak_density = {peak.mean() * 100:.3f}%")

    print("\n高频强度图（越亮 = 颗粒越强）:")
    print(ascii_map(np.abs(high), 72))
    return 0


if __name__ == "__main__":
    sys.exit(main())
