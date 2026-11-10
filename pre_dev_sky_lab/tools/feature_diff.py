"""同 seed、同机位的 A/B 亮度差：确认"新增结构到底画出来没有"。

典型用法（关掉二级结构作为对照）：

    python tools/feature_diff.py \
        out/galaxy-scene-barred_spiral-seed10-1920x1080-macro.png \
        out/galaxy-scene-barred_spiral-seed10-1920x1080-baseline.png

输出三组数：
1. 全图平均亮度差与增亮 / 变暗像素比例；
2. 以图心为圆心的径向平均差值，以及差值最大的若干半径；
3. 若给出 `--expect-radius`，打印该半径附近的差值，用于核对环是否落在
   理论投影半径上。

注意：粒子层会因结构采样重排而整体错位，所以"变暗像素"不等于结构本身变暗；
判断结构是否存在，看**径向差值有没有峰**，不要看单个像素。
"""

import argparse

import numpy as np
from PIL import Image

LUMINANCE_WEIGHTS = np.array([0.2126, 0.7152, 0.0722])


def load_luminance(path: str) -> np.ndarray:
    """把 PNG 转成线性亮度近似（sRGB 值 / 255，未做 gamma 还原）。"""
    rgb = np.asarray(Image.open(path).convert("RGB"), dtype=np.float64) / 255.0
    return rgb @ LUMINANCE_WEIGHTS


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("with_features", help="带二级结构的图")
    parser.add_argument("baseline", help="关掉二级结构的对照图（同 seed、同机位）")
    parser.add_argument("--center", default=None, help="图心像素 x,y（默认图正中）")
    parser.add_argument("--top", type=int, default=8, help="打印多少个径向差值峰")
    parser.add_argument("--expect-radius", type=float, default=None, help="期望出现环的投影半径（px）")
    arguments = parser.parse_args()

    with_features = load_luminance(arguments.with_features)
    baseline = load_luminance(arguments.baseline)
    if with_features.shape != baseline.shape:
        raise SystemExit(f"两张图尺寸不同：{with_features.shape} vs {baseline.shape}")

    height, width = with_features.shape
    if arguments.center:
        center_x, center_y = (float(value) for value in arguments.center.split(","))
    else:
        center_x = width / 2.0 - 0.5
        center_y = height / 2.0 - 0.5

    difference = with_features - baseline
    print(f"平均亮度：结构 {with_features.mean():.4f}  对照 {baseline.mean():.4f}  "
          f"差 {difference.mean():+.4f}")
    print(f"增亮 >0.01 的像素 {float((difference > 0.01).mean()) * 100:.2f}%  "
          f"变暗 <-0.01 的像素 {float((difference < -0.01).mean()) * 100:.2f}%")

    yy, xx = np.mgrid[0:height, 0:width]
    radius = np.sqrt((xx - center_x) ** 2 + (yy - center_y) ** 2).astype(int)
    counts = np.bincount(radius.ravel())
    sums = np.bincount(radius.ravel(), weights=difference.ravel())
    profile = sums / np.maximum(counts, 1)

    inner = 24
    outer = min(height, width) // 2 - 24
    candidates = list(range(inner, outer))
    peaks = sorted(candidates, key=lambda index: profile[index], reverse=True)[: arguments.top]
    print("径向差值最大的半径（px, diff）：" +
          ", ".join(f"({int(index)}, {profile[index]:.4f})" for index in peaks))

    if arguments.expect_radius is not None:
        expected = int(round(arguments.expect_radius))
        window = range(max(inner, expected - 12), min(outer, expected + 13))
        best = max(window, key=lambda index: profile[index])
        print(f"期望半径 {expected} px：窗口内峰值 ({best}, {profile[best]:.4f})，"
              f"期望处 {profile[expected]:.4f}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
