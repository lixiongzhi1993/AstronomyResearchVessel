"""把 ESO 银河全景重投影成工程用的赤道等距柱面贴图。

## 为什么要重投影

工程里星空的贴图约定（见 `StarMapTexture.kt`）是**赤道坐标**等距柱面：

- 横轴 = 赤经（0h → 24h，`u = RA/24`）
- 纵轴 = 赤纬（+90° → −90°，`v = (90 − dec)/180`）

而 `eso0932a.jpg` 是**银道坐标**等距柱面。两者不是简单平移关系，
直接当贴图用会让真实银河与星表恒星错位几十度 —— 那比程序化银河更假。

## 源图的坐标系（实测标定，不是文档抄来的）

见 `calibrate_panorama_frame.py`：星表密度图与照片亮度图互相关 + 两个独立地标校验得出

| 量 | 值 |
| --- | --- |
| 横轴 | 银经**递减**：第 0 列 = 银经 `PANORAMA_ORIGIN_GALACTIC_LONGITUDE_DEG` |
| 纵轴 | 银纬递增（图像上方 = 银纬 +90°） |
| 校验 | LMC(280.5,−32.9) → 列 0.728；银心最亮列 0.498；SMC 亦吻合 |

## 用法

```powershell
python tools/eso/build_milkyway_panorama.py --width 2048
python tools/eso/build_milkyway_panorama.py --width 4096   # 先在模拟器量 RSS 再上
```

产物：`app/src/main/assets/stars/milkyway_equirect_<W>.jpg`
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

import numpy as np
from PIL import Image

# ── 天球常数（J2000），与 GalacticAim.kt 保持一致 ──
NGP_RA_DEG = 192.85948
NGP_DEC_DEG = 27.12825
NCP_GALACTIC_LONGITUDE_DEG = 122.93192

# ── 源图标定结果（见 calibrate_panorama_frame.py 输出）──
PANORAMA_ORIGIN_GALACTIC_LONGITUDE_DEG = 182.6
# 源图横向是银经递减；改这个符号就等价于"镜像"
PANORAMA_LONGITUDE_DECREASES_TO_RIGHT = True

SOURCE_PATH = Path(r"E:\SpaceTraveler\.tmp-shots\eso\eso0932a.jpg")
ASSET_DIR = Path(r"E:\SpaceTraveler\app\src\main\assets\stars")

# 输出 JPEG 质量：银河是低频渐变，质量 92 与 100 肉眼无差，体积差一半
JPEG_QUALITY = 92


def equatorial_to_galactic(ra_deg: np.ndarray, dec_deg: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """赤道（度）→ 银道（l, b，度）。与 `GalacticAim.kt` 同一组公式。"""
    ra = np.radians(ra_deg)
    dec = np.radians(dec_deg)
    ngp_ra = np.radians(NGP_RA_DEG)
    ngp_dec = np.radians(NGP_DEC_DEG)

    sin_b = np.sin(dec) * np.sin(ngp_dec) + np.cos(dec) * np.cos(ngp_dec) * np.cos(ra - ngp_ra)
    b = np.degrees(np.arcsin(np.clip(sin_b, -1.0, 1.0)))

    y = np.cos(dec) * np.sin(ra - ngp_ra)
    x = np.sin(dec) * np.cos(ngp_dec) - np.cos(dec) * np.sin(ngp_dec) * np.cos(ra - ngp_ra)
    l = (np.degrees(np.arctan2(y, x)) + NCP_GALACTIC_LONGITUDE_DEG) % 360.0
    return l, b


def bilinear_sample(source: np.ndarray, xs: np.ndarray, ys: np.ndarray) -> np.ndarray:
    """双线性采样。`xs` 是列号（沿横轴循环），`ys` 是行号（已夹紧）。"""
    height, width = source.shape[:2]
    x0 = np.floor(xs).astype(np.int64) % width
    x1 = (x0 + 1) % width
    y0 = np.clip(np.floor(ys).astype(np.int64), 0, height - 1)
    y1 = np.clip(y0 + 1, 0, height - 1)
    fx = (xs - np.floor(xs))[..., None]
    fy = (ys - np.floor(ys))[..., None]

    top = source[y0, x0] * (1 - fx) + source[y0, x1] * fx
    bottom = source[y1, x0] * (1 - fx) + source[y1, x1] * fx
    return top * (1 - fy) + bottom * fy


def reproject(width: int) -> Image.Image:
    """生成 `width × width/2` 的赤道等距柱面贴图。"""
    height = width // 2
    source = np.asarray(Image.open(SOURCE_PATH).convert("RGB"), dtype=np.float32)
    source_height, source_width = source.shape[:2]

    # 输出网格：横轴赤经、纵轴赤纬（北在上）
    u = (np.arange(width, dtype=np.float64) + 0.5) / width
    v = (np.arange(height, dtype=np.float64) + 0.5) / height
    ra_deg = u * 360.0
    dec_deg = 90.0 - v * 180.0
    ra_grid, dec_grid = np.meshgrid(ra_deg, dec_deg)

    l_grid, b_grid = equatorial_to_galactic(ra_grid, dec_grid)

    if PANORAMA_LONGITUDE_DECREASES_TO_RIGHT:
        column_fraction = (PANORAMA_ORIGIN_GALACTIC_LONGITUDE_DEG - l_grid) % 360.0 / 360.0
    else:
        column_fraction = (l_grid - PANORAMA_ORIGIN_GALACTIC_LONGITUDE_DEG) % 360.0 / 360.0
    row_fraction = (90.0 - b_grid) / 180.0

    sampled = bilinear_sample(
        source,
        column_fraction * source_width,
        row_fraction * source_height,
    )
    return Image.fromarray(np.clip(sampled, 0, 255).astype(np.uint8), mode="RGB")


def report_alignment(image: Image.Image) -> None:
    """重投影后自检：银道面应当落在"正弦曲线"上，而不是横线。"""
    array = np.asarray(image.convert("L"), dtype=np.float32)
    height, width = array.shape
    positions = []
    for x in range(0, width, max(1, width // 64)):
        column = array[:, x]
        positions.append(int(np.argmax(column)))
    positions = np.array(positions, dtype=np.float64) / height * 180.0
    print(
        "自检：每列最亮行换算成赤纬后 最小={:.1f}° 最大={:.1f}° 标准差={:.1f}°"
        .format(positions.min(), positions.max(), positions.std())
    )
    print("（赤道坐标下银道面必须随赤经上下起伏；标准差接近 0 说明重投影没生效）")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--width", type=int, default=2048, help="输出贴图宽度（高度取一半）")
    args = parser.parse_args()

    if args.width % 2 != 0:
        raise SystemExit("宽度必须是偶数（等距柱面 2:1）")
    if not SOURCE_PATH.exists():
        raise SystemExit(f"源图不存在：{SOURCE_PATH}（先运行下载步骤）")

    image = reproject(args.width)
    ASSET_DIR.mkdir(parents=True, exist_ok=True)
    output = ASSET_DIR / f"milkyway_equirect_{args.width}.jpg"
    image.save(output, quality=JPEG_QUALITY, optimize=True, subsampling=0)
    size_mb = output.stat().st_size / (1024 * 1024)
    print(f"已生成 {output}  {image.width}x{image.height}  {size_mb:.2f} MB")
    report_alignment(image)


if __name__ == "__main__":
    sys.exit(main())
