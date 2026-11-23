"""跨带同片判据：同一机位 / 同一半角下，「天球圆面」与「球面代理」画的是不是同一片地貌。

## 为什么需要它

BUG-0171 的可见症状是**跨带换脸**：同一颗行星在 T0 圆面（着色器）与 T1 球面代理（顶点色）
上，同一经纬度落在不同位置（改前差 180° 经度）。

两层的光照模型不同（着色器 vs 顶点色），直接比亮度会被"太阳方向造成的亮暗梯度"主导 ——
那个梯度在两张图里本来就像，会给出一份假的高相关。所以本工具先做**高通**
（减去大尺度模糊），只留反照率 / 起伏花纹，再在**同一屏幕坐标网格**上求相关。

## 判据

| 读数 | 结论 |
| --- | --- |
| `corr(原样)` ≥ +0.30 且 `corr(绕心转180°)` 接近 0 | 同一片花纹 ⇒ 通过（退出码 0） |
| 两者都接近 0 | 本判据无分辨力（退出码 2，不要据此判缺陷） |
| 旋转后更高 | 体固系仍差 180° 经度 ⇒ 不通过（退出码 1） |

## 怎么拿到这两张图（模拟器）

1. 正常构建（`SKY_DISC_PLANETS_ENABLED = true`）：`tier lock sublight` → `lever 0` →
   `planet 20`，`shot.py --burst --hide-panels` 存一张（圆面）；
2. 把 `PortholeSpace.SKY_DISC_PLANETS_ENABLED` 临时改 `false` 重装（球面代理此时才可见），
   同样的摆位再拍一张；**验完必须改回 `true`**；
3. 两张图必须来自**同一机位**：`status` 里的船位与 `surface where` 的经纬度要一致。

## 用法

```powershell
python tools/emulator/ab_cross_band.py 圆面.png 代理.png
```
"""

import sys
import numpy as np
from PIL import Image
from scipy import ndimage

# 舷窗画面在 2064×2208 截图里的裁剪框（左, 上, 右, 下），只覆盖窗内、不含周围的房间
CROP = (400, 260, 2000, 1600)
# 采样网格边长（像素点）。96 已足够看清 4.3° 顶点间距级的花纹，又不至于把噪声当花纹
SIZE = 96
# 只取剪影内 85% 半径：边缘的抗锯齿与大气光晕会把相关系数拉低
FRACTION = 0.85
# 高通截止尺度（像素）。三档一起看，避免"某一个尺度碰巧对上了"
SIGMAS = (24.0, 48.0, 90.0)


def gray_crop(path):
    """读一张截图并裁到窗内，转灰度（花纹是亮度结构，色相受两层材质影响更大）。"""
    return np.asarray(Image.open(path).convert("L").crop(CROP)).astype(np.float64)


def detect_disc(gray):
    """用最大亮块估计天体剪影的圆心与半径（亮度加权重心 + 98 分位半径）。"""
    background = float(np.percentile(gray, 60))
    mask = gray > background + 18
    labels, count = ndimage.label(mask)
    if count == 0:
        raise SystemExit("裁剪框里没有连通的亮区，先确认截图里真的有天体")
    sizes = ndimage.sum(mask, labels, range(1, count + 1))
    component = labels == (int(np.argmax(sizes)) + 1)
    ys, xs = np.nonzero(component)
    weights = gray[ys, xs]
    cx = float((xs * weights).sum() / weights.sum())
    cy = float((ys * weights).sum() / weights.sum())
    radius = float(np.percentile(np.hypot(xs - cx, ys - cy), 98))
    return cx, cy, radius


def highpass(gray, sigma):
    """减去大尺度模糊：留下花纹，去掉太阳方向造成的整片亮暗梯度。"""
    return gray - ndimage.gaussian_filter(gray, sigma)


def sample_square(image, cx, cy, radius):
    """在剪影内按等距网格取样；两张图用同一圆心 / 半径，取样位置才逐个对应。"""
    step = 2 * radius * FRACTION / SIZE
    xs = cx - radius * FRACTION + (np.arange(SIZE) + 0.5) * step
    ys = cy - radius * FRACTION + (np.arange(SIZE) + 0.5) * step
    grid_x, grid_y = np.meshgrid(xs, ys)
    return ndimage.map_coordinates(image, [grid_y, grid_x], order=1)


def normalize(grid):
    """零均值单位方差，让相关系数不受两层整体对比度不同的影响。"""
    return (grid - grid.mean()) / (grid.std() + 1e-9)


def main(disc_path, proxy_path):
    disc_gray = gray_crop(disc_path)
    proxy_gray = gray_crop(proxy_path)
    disc_cx, disc_cy, disc_radius = detect_disc(disc_gray)
    proxy_cx, proxy_cy, proxy_radius = detect_disc(proxy_gray)
    print(
        f"圆心 圆面=({disc_cx:.0f},{disc_cy:.0f}) 代理=({proxy_cx:.0f},{proxy_cy:.0f}) "
        f"半径 {disc_radius:.0f} / {proxy_radius:.0f}px 半径比={proxy_radius / disc_radius:.3f}；"
        "半径比应接近 1（相差 > 10% 说明摆位不同，读数不可用）"
    )
    verdict_ok = True
    informative = False
    for sigma in SIGMAS:
        disc_hp = highpass(disc_gray, sigma)
        proxy_hp = highpass(proxy_gray, sigma)
        disc_samples = normalize(sample_square(disc_hp, disc_cx, disc_cy, disc_radius))
        proxy_samples = normalize(sample_square(proxy_hp, disc_cx, disc_cy, disc_radius))
        corr = float(np.mean(disc_samples * proxy_samples))
        corr_flipped = float(np.mean(disc_samples * np.rot90(proxy_samples, 2)))
        informative = informative or abs(corr) >= 0.30
        if corr < 0.30 or corr_flipped >= corr:
            verdict_ok = False
        print(
            f"sigma={sigma:5.1f}px  corr(原样)={corr:+.4f}  corr(绕心转180°)={corr_flipped:+.4f}"
        )
    if not informative:
        print("结论：本判据无分辨力（两张图里没有对得上的花纹），不要据此判缺陷")
        return 2
    if verdict_ok:
        print("结论：通过 —— 两个带画的是同一片花纹，且没有 180° 经度分叉")
        return 0
    print("结论：不通过 —— 花纹位置不对（疑似体固系分叉）")
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2]))
