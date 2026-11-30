"""天空云验收：用「开云 / 关云」两张同机位截图算可量判据。

## 为什么必须 A/B 相减

单张图分不出"云"和"淡蓝天空"：本项目的天空基色在地平线附近线性亮度就有 0.59–0.84，
而云核被 `CD_CLOUD_CORE_SUN` 压到 0.80 左右 —— 云与天空亮度同级，颜色只差几十级，
用"蓝色阈值"分类会同时把薄云判成天空、把雾判成云（2026-11-28 实测：按 `blue−red>15`
统计得到"83% 蓝天"，而分层诊断显示低云已经遮住 49%）。

相减就干净了：`surface world cloud off` 会把 `coverage` 拉成 0（云层步进空转），
其余参数（太阳、天空、地形、机位）完全一致，于是 `|on − off|` 就是**云自己的贡献**。

## 判据（对齐 `tellux-visual-alignment.md` §8）

| 量 | 目标 | 为什么 |
| --- | --- | --- |
| 云面积（Δ亮度 > 8 的天空像素占比） | 25%–55% | 云量 0.44 的"有洞云被"，不能整片白也不能几乎没有 |
| 云像素亮度中位 − 天空亮度中位 | ≥ +12 级 | 积云必须比天空亮一档（tellux 的云核接近白） |
| 云像素的蓝-红差 | ≤ 8 级 | 云是中性白/灰，不能是"蓝色云"（那等于没画） |
| 分带云面积（把天空竖向 4 等分） | 每带 ≥ 8% | 云要分带分布，不能只挂在地平线一条 |

用法：

    python tools/emulator/sky_cloud_acceptance.py on.png off.png
    python tools/emulator/sky_cloud_acceptance.py on.png off.png --sky-top 134 --sky-bottom 1100
"""

from __future__ import annotations

import argparse

import numpy as np
from PIL import Image

# 云像素的亮度差门槛（级）。8 级 ≈ 3% 全幅，低于它就是压缩噪声与轻微抖动。
CLOUD_DIFF_LEVEL = 8.0

# 判据上限 / 下限，与模块注释里的表逐项一致。
MIN_CLOUD_AREA = 0.25
MAX_CLOUD_AREA = 0.55
MIN_BRIGHTNESS_GAIN = 12.0
MAX_CLOUD_CHROMA = 8.0
MIN_BAND_AREA = 0.08

# 云核判据（2026-11-28 加）：**积云核必须接近白**。
#
# 基线（`CD_CLOUD_CORE_SUN = 0.66`）实测：云像素 p90 = 228、>232 的只有 0.2%，
# 读起来是"一层淡灰纱"而不是"一朵朵积云"。物理口径：积云反照率 0.9–0.95，
# 太阳在头顶时云核辐亮度 ≈ 0.9 × 直射，显示量程里就该落在 240 以上。
CLOUD_CORE_LEVEL = 232.0
MIN_CLOUD_CORE_P90 = 235.0
MIN_CLOUD_CORE_SHARE = 0.08

# 云内明暗跨度（p95 − p10，级）：**只做诊断，不判通过**。
#
# 2026-11-28 结论：这个量在本项目的取证机位上不可靠。可见天区只有 0–25° 仰角，
# 这个角度上视线要穿过 1.8–8.6 km 的云层，`1 − exp(−σ·ds)` 早就是 1 —— 云天然连成
# 一条"云被"，云顶 / 云底的差异被叠加压掉。它测不出"云团分不分得开"，
# 而"一片白墙"另有 **云面积上限 55%** 拦着（0.646 时判红，实测有效）。
# 保留这个数是为了看趋势（12 → 21 说明云底压暗确实起作用了）。
MIN_CLOUD_SPAN = 25.0


def load_rgb(path: str) -> np.ndarray:
    return np.asarray(Image.open(path).convert("RGB")).astype(np.float32)


def detect_sky_rows(image: np.ndarray) -> tuple[int, int]:
    """自动找出"天空带"的上下界。

    ## 判据（比"首个非黑行 / 最大行均值"稳）

    1. **顶**：从顶部跳过全黑行；再用"该行均值不能明显低于其后 10–40 行的中位数"
       跳过收起动画残留的面板边条（2026-11-28 实测：`hide-panels` 后第 134 行仍留一条
       68 级的暗边，直接用"首个非黑行"会把天空带起点抬到 UI 上，顶带假云面积 99%）。
    2. **底**：天空是逐行平滑的渐变（行内亮度标准差 0–3 级），地面有地形起伏
       （标准差 20+ 级）。取**第一行**标准差 > 12 的位置再往回退 2 行。

    这条判据不依赖"地面是什么颜色"：雪地、白砂、棕土都适用；只要求地平线以上是渐变天。
    两个实测剖面（2026-11-28 同一脚本两次运行，地平线分别落在 900 / 1020）都判对。
    """
    row_means = image.mean(axis=(1, 2))
    row_stds = image.mean(axis=2).std(axis=1)
    non_black = np.where(row_means > 6.0)[0]
    if non_black.size == 0:
        raise ValueError("整张图都是黑的：截图没拿到空间层内容")
    top = int(non_black[0])
    for index in range(top, min(top + 80, image.shape[0] - 41)):
        reference = float(np.median(row_means[index + 10 : index + 40]))
        if row_means[index] > 0.7 * reference:
            top = index
            break

    bottom = image.shape[0] - 1
    for index in range(top + 8, image.shape[0]):
        if row_stds[index] > 12.0:
            bottom = max(top + 8, index - 2)
            break
    return top, bottom


def acceptance(on_path: str, off_path: str, sky_top: int | None, sky_bottom: int | None) -> dict:
    on = load_rgb(on_path)
    off = load_rgb(off_path)
    if on.shape != off.shape:
        raise ValueError(f"两张图尺寸不同：{on.shape} vs {off.shape}")

    if sky_top is None or sky_bottom is None:
        sky_top, sky_bottom = detect_sky_rows(off)

    on_sky = on[sky_top:sky_bottom]
    off_sky = off[sky_top:sky_bottom]
    on_lum = on_sky.mean(axis=2)
    off_lum = off_sky.mean(axis=2)
    diff = np.abs(on_lum - off_lum)

    cloud_mask = diff > CLOUD_DIFF_LEVEL
    sky_mask = ~cloud_mask  # 同一片天里"没有被云改动"的像素 = 纯天空基线

    cloud_area = float(cloud_mask.mean())
    result = {
        "sky_top": sky_top,
        "sky_bottom": sky_bottom,
        "cloud_area": cloud_area,
        "cloud_lum_median": float(np.median(on_lum[cloud_mask])) if cloud_mask.any() else float("nan"),
        "sky_lum_median": float(np.median(off_lum[sky_mask])) if sky_mask.any() else float("nan"),
    }
    result["brightness_gain"] = result["cloud_lum_median"] - result["sky_lum_median"]
    if cloud_mask.any():
        cloud_rgb = on_sky[cloud_mask]
        cloud_values = on_lum[cloud_mask]
        result["cloud_chroma_blue_red"] = float(np.median(cloud_rgb[:, 2] - cloud_rgb[:, 0]))
        result["cloud_rgb_median"] = [float(v) for v in np.median(cloud_rgb, axis=0)]
        result["cloud_lum_p95"] = float(np.percentile(cloud_values, 95))
        result["cloud_lum_p10"] = float(np.percentile(cloud_values, 10))
        result["cloud_span"] = result["cloud_lum_p95"] - result["cloud_lum_p10"]
        result["cloud_core_share"] = float((cloud_values > CLOUD_CORE_LEVEL).mean() * cloud_area)
    else:
        result["cloud_chroma_blue_red"] = float("nan")
        result["cloud_rgb_median"] = [float("nan")] * 3
        result["cloud_lum_p95"] = float("nan")
        result["cloud_lum_p10"] = float("nan")
        result["cloud_span"] = float("nan")
        result["cloud_core_share"] = 0.0

    # 分带：把天空带竖向 4 等分（band 0 = 最高仰角）
    bands = []
    height = sky_bottom - sky_top
    for index in range(4):
        start = height * index // 4
        end = height * (index + 1) // 4
        band_mask = cloud_mask[start:end]
        bands.append(float(band_mask.mean()))
    result["band_cloud_area"] = bands

    checks = {
        "云面积在 25%–55%": MIN_CLOUD_AREA <= cloud_area <= MAX_CLOUD_AREA,
        "云比天空亮 ≥ 12 级": result["brightness_gain"] >= MIN_BRIGHTNESS_GAIN,
        "云是中性色（蓝−红 ≤ 8 级）": result["cloud_chroma_blue_red"] <= MAX_CLOUD_CHROMA,
        "每带都有云（≥ 8%）": min(bands) >= MIN_BAND_AREA,
        f"云核接近白（p95 ≥ {MIN_CLOUD_CORE_P90:.0f} 级）": result["cloud_lum_p95"] >= MIN_CLOUD_CORE_P90,
        f"白色云核占天空 ≥ {MIN_CLOUD_CORE_SHARE:.0%}": result["cloud_core_share"] >= MIN_CLOUD_CORE_SHARE,
    }
    result["checks"] = checks
    result["passed"] = all(checks.values())
    return result


def print_report(result: dict) -> None:
    print(f"天空带：y={result['sky_top']}..{result['sky_bottom']}")
    print(f"云面积={result['cloud_area']:.3f}")
    print(
        f"云亮度中位={result['cloud_lum_median']:.1f}  天空亮度中位={result['sky_lum_median']:.1f}"
        f"  差={result['brightness_gain']:+.1f}"
    )
    rgb = result["cloud_rgb_median"]
    print(
        f"云 RGB 中位=({rgb[0]:.0f}, {rgb[1]:.0f}, {rgb[2]:.0f})"
        f"  蓝−红={result['cloud_chroma_blue_red']:+.1f}"
    )
    print(
        f"云亮度 p10/p50/p95 = {result['cloud_lum_p10']:.1f} / {result['cloud_lum_median']:.1f}"
        f" / {result['cloud_lum_p95']:.1f}  跨度={result['cloud_span']:.1f}"
    )
    print(f"白色云核（>{CLOUD_CORE_LEVEL:.0f}）占天空 {result['cloud_core_share']:.1%}")
    print(f"分带云面积（高→低）= {['%.2f' % v for v in result['band_cloud_area']]}")
    for name, ok in result["checks"].items():
        print(f"  [{'通过' if ok else '不通过'}] {name}")
    print("结论：" + ("通过" if result["passed"] else "不通过"))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("on", help="开云的截图")
    parser.add_argument("off", help="关云的截图（同机位）")
    parser.add_argument("--sky-top", type=int, default=None)
    parser.add_argument("--sky-bottom", type=int, default=None)
    args = parser.parse_args()
    print_report(acceptance(args.on, args.off, args.sky_top, args.sky_bottom))


if __name__ == "__main__":
    main()
