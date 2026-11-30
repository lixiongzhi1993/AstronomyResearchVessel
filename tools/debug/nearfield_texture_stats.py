"""近场高频能量对比：细贴图开/关两帧的局部对比度（3 px 拉普拉斯 + 局部标准差）。

用于 T4（照片细节贴图层）与 R1（视差遮挡）的**同机位 A/B 取证**：同一机位拍
「层开」「层关」两张，本脚本只量高频能量与整体亮度，回答两个问题：

  - 高频能量显著上升 ⇒ 贴图 / 位移真的进了片元（不只是改了整体亮度）；
  - 亮度均值变化 <±8 级 ⇒ 归一化没把地表整体拉亮 / 压暗。

用法（先 `cloud freeze on` 冻结云演化，再同机位连拍）：

    python tools/debug/nearfield_texture_stats.py <关闭帧.png> <开启帧.png>

判据：贴图层的 3×3 拉普拉斯能量与 5×5 局部 σ 应显著高于「层关」基线；
2026-11-29 实测 +498.7% / +794.0%，均值 +0.45 级（见
`docs/changes/2026-11-29-terrain-photo-detail-texture.md`）。
"""

import sys

import numpy as np
from PIL import Image


def load_gray(path):
    """读成灰度 float64。"""
    return np.asarray(Image.open(path).convert("L"), dtype=np.float64)


def ground_region(img):
    """去掉最上面 25% 与最下面 12%（天空 / 黑带），返回中段。"""
    h, _ = img.shape
    top = int(h * 0.25)
    bottom = int(h * 0.88)
    return img[top:bottom, :]


def high_freq_energy(gray):
    """3×3 拉普拉斯绝对均值：衡量 1–3 px 尺度的细节能量。"""
    lap = (
        4.0 * gray[1:-1, 1:-1]
        - gray[:-2, 1:-1]
        - gray[2:, 1:-1]
        - gray[1:-1, :-2]
        - gray[1:-1, 2:]
    )
    return float(np.abs(lap).mean())


def local_std(gray, radius=2):
    """(2r+1)² 方窗内的标准差均值：衡量 5 px 尺度的对比度。"""
    k = 2 * radius + 1
    pad = np.pad(gray, radius, mode="edge")
    mean = np.zeros_like(gray)
    sq = np.zeros_like(gray)
    for dy in range(k):
        for dx in range(k):
            win = pad[dy : dy + gray.shape[0], dx : dx + gray.shape[1]]
            mean += win
            sq += win * win
    mean /= k * k
    sq /= k * k
    var = np.maximum(sq - mean * mean, 0.0)
    return float(np.sqrt(var).mean())


def report(name, path):
    """量一张图并打印；返回 (地面均值, 拉普拉斯能量, 局部 σ)。"""
    img = load_gray(path)
    region = ground_region(img)
    surf = region[region > 4.0]
    print(
        f"{name}: 文件={path} 地面均值={surf.mean():.2f} "
        f"拉普拉斯={high_freq_energy(region):.3f} 局部σ={local_std(region):.3f}"
    )
    return surf.mean(), high_freq_energy(region), local_std(region)


if __name__ == "__main__":
    if len(sys.argv) < 3:
        print(__doc__)
        sys.exit(2)
    a = report("层关", sys.argv[1])
    b = report("层开", sys.argv[2])
    print()
    print(f"亮度均值变化 = {b[0] - a[0]:+.2f} 级（验收 ±8）")
    print(f"拉普拉斯能量变化 = {(b[1] / a[1] - 1.0) * 100:+.1f}%（应显著为正）")
    print(f"局部σ变化 = {(b[2] / a[2] - 1.0) * 100:+.1f}%（应显著为正）")
