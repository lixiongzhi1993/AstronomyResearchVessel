"""托盘探针读数：把"程序以为的托盘圆"和"模型上的暗色盘面"量成两个半径。

判据：
- 绿方块（8 个/盘）→ 圆心 + 半径（程序以为的圆）
- 圆心周围压暗像素 → 盘面圆（模型真实的盘）
- 两者半径之比 = 误差倍数；圆心差 = 偏移量

用法：python tools/emulator/tray_probe_stats.py .tmp-shots/xxx/best.png
"""

import sys

import numpy as np
from PIL import Image
from scipy import ndimage


def blobs(mask, min_size):
    labels, count = ndimage.label(mask)
    out = []
    for index in range(1, count + 1):
        ys, xs = np.nonzero(labels == index)
        if len(xs) < min_size:
            continue
        out.append((xs.mean(), ys.mean(), len(xs)))
    return out


def main(path):
    image = np.asarray(Image.open(path).convert("RGB")).astype(int)
    r, g, b = image[:, :, 0], image[:, :, 1], image[:, :, 2]
    green = (g > 110) & (r < g - 50) & (b < g - 50) & (r < 90)
    cubes = [c for c in blobs(green, 80)]
    print("绿方块", len(cubes), [(round(x), round(y), n) for x, y, n in cubes])
    if len(cubes) < 6:
        print("绿方块不足，无法拟合圆环")
        return
    points = np.array([[c[0], c[1]] for c in cubes])
    # 按 x 分成两个环（两个托盘在装配根里 x 一正一负）
    median_x = np.median(points[:, 0])
    for label, side in (("左托盘", points[:, 0] < median_x), ("右托盘", points[:, 0] >= median_x)):
        group = points[side]
        if len(group) < 3:
            print(label, "点太少", len(group))
            continue
        center = group.mean(axis=0)
        distances = np.hypot(group[:, 0] - center[0], group[:, 1] - center[1])
        radius = distances.mean()
        print(
            "%s: 绿环圆心=(%.0f,%.0f) 半径=%.1fpx 点数=%d 离散=%.1f%%"
            % (label, center[0], center[1], radius, len(group), 100 * distances.std() / max(radius, 1e-6))
        )
        # 盘面：圆心周围 2.4 倍绿环半径内的暗像素
        h, w = green.shape
        y0, y1 = int(max(0, center[1] - 2.4 * radius)), int(min(h, center[1] + 2.4 * radius))
        x0, x1 = int(max(0, center[0] - 2.4 * radius)), int(min(w, center[0] + 2.4 * radius))
        window = image[y0:y1, x0:x1].mean(axis=2)
        body = np.median(window)
        dark = window < body * 0.8
        # 只留最大的一团（盘面），去掉散点
        labels, count = ndimage.label(dark)
        if count == 0:
            print("   窗口里没有暗区")
            continue
        sizes = ndimage.sum(dark, labels, range(1, count + 1))
        big = int(np.argmax(sizes)) + 1
        ys, xs = np.nonzero(labels == big)
        area = len(xs)
        eq_radius = np.sqrt(area / np.pi)
        print(
            "   盘面: 面积=%d px 等效半径=%.1fpx 质心=(%.0f,%.0f) 与绿环圆心差=%.1fpx"
            % (area, eq_radius, xs.mean() + x0, ys.mean() + y0, np.hypot(xs.mean() + x0 - center[0], ys.mean() + y0 - center[1]))
        )
        print("   半径比 盘/环 = %.3f" % (eq_radius / max(radius, 1e-6)))


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else ".tmp-shots/tray-x/best.png")
