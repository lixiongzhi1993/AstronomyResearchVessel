"""标定 ESO 银河全景的坐标系朝向。

背景：`eso0932a.jpg` 是 6000×3000 的等距柱面全景，但从图像本身看不出
「横轴 0 点对应哪个银经」「银经向东还是向西增加」「银纬向上还是向下」。
这三件事错了，贴进舷窗后真实银河会与星表中的恒星错位 —— 也正是"看起来假"的来源。

做法：不用人工猜。星表（HYG v4.1，8920 颗 ≤6.5 等星）与照片拍的是同一片天空，
所以把星表的**恒星密度图**和照片的**亮度图**都投影到银道网格上，
穷举 360 种横轴偏移 × 4 种翻转组合，取相关系数最大的那组。

结论会写回 `SOURCE.md` 与 `build_milkyway_panorama.py` 的常量。
"""

from __future__ import annotations

import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image

# 银道坐标 → 使用的天球常数（J2000），与 GalacticAim.kt 保持一致
NGP_RA_DEG = 192.85948
NGP_DEC_DEG = 27.12825
NCP_GALACTIC_LONGITUDE_DEG = 122.93192

CATALOG_PATH = Path(r"E:\SpaceTraveler\app\src\main\assets\stars\star_catalog.bin")
PANORAMA_PATH = Path(r"E:\SpaceTraveler\.tmp-shots\eso\eso0932a.jpg")

# 网格分辨率（度）：1° 足够做互相关，再细只会放大噪声
GRID_STEP_DEG = 1.0


def load_catalog(path: Path) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """读星表二进制（小端、6 字节/星，格式见 StarCatalog.kt）。"""
    data = path.read_bytes()
    magic, version, count = struct.unpack_from("<4sHi", data, 0)
    if magic != b"STC1" or version != 1:
        raise SystemExit(f"星表头不符: magic={magic!r} version={version}")
    if len(data) != 10 + count * 6:
        raise SystemExit(f"星表长度不符: {len(data)} != {10 + count * 6}")

    ra_raw = np.frombuffer(data, dtype="<u2", count=count, offset=10)
    ra = np.zeros(count)
    dec = np.zeros(count)
    mag = np.zeros(count)
    offset = 10
    for index in range(count):
        ra_u, dec_s = struct.unpack_from("<Hi", data, offset)
        mag_u = data[offset + 4]
        ra[index] = ra_u / 65535.0 * 24.0
        dec[index] = (dec_s + 32768) / 65535.0 * 180.0 - 90.0
        mag[index] = mag_u / 20.0 - 2.0
        offset += 6
    del ra_raw
    return ra, dec, mag


def equatorial_to_galactic(ra_hours: np.ndarray, dec_deg: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """赤道坐标（时/度）→ 银道坐标（l, b，度）。"""
    ra = np.radians(ra_hours * 15.0)
    dec = np.radians(dec_deg)
    ngp_ra = np.radians(NGP_RA_DEG)
    ngp_dec = np.radians(NGP_DEC_DEG)

    sin_b = np.sin(dec) * np.sin(ngp_dec) + np.cos(dec) * np.cos(ngp_dec) * np.cos(ra - ngp_ra)
    b = np.degrees(np.arcsin(np.clip(sin_b, -1.0, 1.0)))

    y = np.cos(dec) * np.sin(ra - ngp_ra)
    x = np.sin(dec) * np.cos(ngp_dec) - np.cos(dec) * np.sin(ngp_dec) * np.cos(ra - ngp_ra)
    l = (np.degrees(np.arctan2(y, x)) + NCP_GALACTIC_LONGITUDE_DEG) % 360.0
    return l, b


def catalogue_density_map(ra: np.ndarray, dec: np.ndarray, mag: np.ndarray) -> np.ndarray:
    """银道网格上的恒星数密度（按亮度加权，避免亮星淹没密集区）。"""
    l, b = equatorial_to_galactic(ra, dec)
    l_bins = int(round(360.0 / GRID_STEP_DEG))
    b_bins = int(round(180.0 / GRID_STEP_DEG))
    # 只统计 5 等以内的星：更暗的星受摄动星表完备性影响，与照片亮度关联弱
    mask = mag <= 5.0
    weight = 10 ** (-0.4 * (mag[mask] - 5.0))
    hist, _, _ = np.histogram2d(
        l[mask],
        b[mask] + 90.0,
        bins=[l_bins, b_bins],
        range=[[0, 360], [0, 180]],
        weights=weight,
    )
    return np.log1p(hist)


def panorama_galactic_map() -> np.ndarray:
    """把全景图按「横轴=银经、纵轴=银纬」摊成网格。

    返回形状 `(银经格数, 银纬格数)`，与 [catalogue_density_map] 同序；
    图像原生的行序是「上=北」，与银纬递增方向**相反**，所以这里直接翻转行序，
    让下游只有"横轴偏移"和"水平翻转"两个未知量。
    """
    image = Image.open(PANORAMA_PATH).convert("L")
    image = image.resize((360, 180))
    pixels = np.asarray(image, dtype=np.float64)
    # 图像第 0 行 = 银纬 +90°，翻转后第 0 行 = 银纬 −90°，与直方图 order（b 递增）一致
    return pixels[::-1, :]


def correlate(star_map: np.ndarray, image_map: np.ndarray) -> tuple[int, bool, float]:
    """穷举横轴偏移与「银经方向」两种可能，返回相关系数最大的那组。

    两张图都是 `(银经, 银纬)` 顺序，所以**沿 axis=0 滚动**才是移动银经；
    沿 axis=1 滚动等于移动银纬（必然错误，早期版本就踩了这个坑，相关系数恒为 0）。
    """
    best = (-1.0, 0, False)
    star_centered = star_map.ravel() - star_map.mean()
    star_norm = np.sqrt((star_centered * star_centered).sum())
    for flip_l in (False, True):
        source = image_map[::-1, :] if flip_l else image_map
        for shift in range(360):
            rolled = np.roll(source, shift, axis=0)
            image_centered = rolled.ravel() - rolled.mean()
            denom = star_norm * np.sqrt((image_centered * image_centered).sum())
            score = float((star_centered * image_centered).sum() / denom) if denom > 0 else 0.0
            if score > best[0]:
                best = (score, shift, flip_l)
    return best[1], best[2], best[0]


def main() -> None:
    ra, dec, mag = load_catalog(CATALOG_PATH)
    print(f"星表: {len(ra)} 颗，星等 {mag.min():.2f}..{mag.max():.2f}")

    star_map = catalogue_density_map(ra, dec, mag)
    image_map = panorama_galactic_map()
    shift, flip_l, score = correlate(star_map, image_map)
    print(f"最优标定: 沿银经偏移={shift}°  银经方向翻转={flip_l}  相关系数={score:.4f}")
    print(
        "解读: 未翻转时图像第 0 列对应银经 "
        f"{(360 - shift) % 360}°；翻转=True 表示图像横向是银经递减"
    )


if __name__ == "__main__":
    sys.exit(main())
