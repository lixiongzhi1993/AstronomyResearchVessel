#!/usr/bin/env python3
"""黑洞观感调参的**批量扫参**：同一机位下只变一两个旋钮，用数字挑，而不是靠印象。

## 为什么要有它

`prototype_lens.py` 的算法与工程内 Kotlin 版逐字对应，所以调参可以先用 Python 扫，
挑定之后再改 Kotlin 的常量（每个候选值都重新编译一次 Gradle 是几分钟，扫 6 个组合就是一小时）。

## 扫什么

| 旋钮 | 影响 | 判据（来自 `inspect_preview.py`） |
| --- | --- | --- |
| `--peak-k` | `T_PEAK_DISPLAY`：画面温度峰值 | 两侧 `B/R` 差要**看得见**（`hue_spread` ≥ 0.08） |
| `--exposure` | 色调映射曝光 | `disk_mean` 40–120、`saturated` < 2% |
| 倾角 | 盘的开合 | 由产品构图定（72°），不在这一类扫 |

## 用法

```powershell
python tools/blackhole/tune_sweep.py --out .tmp-shots/bh-sweep --peak-k 8000 7000 9500 --exposure 0.85 1.10
```

> 2026-11-25 定版值：`T_PEAK_DISPLAY = 8000 K`、`DEFAULT_EXPOSURE = 1.10`
> （24000 K 时多普勒两侧都钳在蓝色平台，`blue_side_ratio ≈ 1.00`，色差读不出来）。

每个组合出一张 PNG + 一行读数，最后按 `hue_spread` 与 `disk_mean` 打一个排序建议。
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "blackhole"))

import prototype_lens as lens  # noqa: E402
from inspect_preview import load_luminance, radial_profile, shadow_radius_px  # noqa: E402


def readout(path: Path) -> dict[str, float]:
    """一张预览图的关键读数（与 `inspect_preview.py` 同口径，另加色相展布）。"""
    from PIL import Image

    with Image.open(path) as image:
        rgb = np.asarray(image.convert("RGB"), dtype=np.float64)
    luminance = load_luminance(path)
    height, width = luminance.shape
    cy, cx = (height - 1) / 2.0, (width - 1) / 2.0
    ys, xs = np.mgrid[0:height, 0:width]
    radius = np.hypot(ys - cy, xs - cx)
    shadow = shadow_radius_px(luminance)
    _, peak_profile = radial_profile(luminance)

    band = (radius >= shadow * 1.02) & (radius <= shadow * 1.6)
    disk = luminance[band]
    left = band & (xs < cx)
    right = band & (xs > cx)
    left_mean = float(luminance[left].mean()) if left.any() else 0.0
    right_mean = float(luminance[right].mean()) if right.any() else 0.0
    brighter, dimmer = max(left_mean, right_mean), min(left_mean, right_mean)

    bright_mask = band & (xs > cx) if right_mean >= left_mean else band & (xs < cx)
    dim_mask = band & (xs < cx) if right_mean >= left_mean else band & (xs > cx)
    bright_pixels = rgb[bright_mask]
    dim_pixels = rgb[dim_mask]

    def blue_red_mean(pixels: np.ndarray) -> float:
        if pixels.size == 0:
            return 0.0
        return float((pixels[:, 2].mean()) / max(pixels[:, 0].mean(), 1e-6))

    bright_ratio = blue_red_mean(bright_pixels)
    dim_ratio = blue_red_mean(dim_pixels)
    return {
        "shadow": shadow,
        "disk_mean": float(disk.mean()) if disk.size else 0.0,
        "disk_max": float(disk.max()) if disk.size else 0.0,
        "saturated": float((rgb.max(axis=2) >= 255.0).mean() * 100.0),
        "asymmetry": (brighter - dimmer) / brighter if brighter > 0 else 0.0,
        "hue_spread": bright_ratio / max(dim_ratio, 1e-6) - 1.0,
        "peak_profile_top": float(peak_profile.max()),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="黑洞观感扫参")
    parser.add_argument("--out", default=".tmp-shots/bh-sweep", help="输出目录")
    parser.add_argument("--inclination", type=float, default=72.0, help="盘面倾角（度）")
    parser.add_argument("--size", type=int, default=200, help="边长（纹素）；扫参用小图即可")
    parser.add_argument("--peak-k", type=float, nargs="+", default=[8_000.0, 7_000.0, 9_500.0])
    parser.add_argument("--exposure", type=float, nargs="+", default=[0.85, 1.10])
    parser.add_argument("--seed", type=lambda v: int(v, 0), default=0x5EA7)
    args = parser.parse_args()

    from PIL import Image

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    rows = []
    for peak_k in args.peak_k:
        # 模块级常量：`disk_temperature` 每次调用都读它，所以直接改就行
        lens.T_PEAK_DISPLAY = peak_k
        for exposure in args.exposure:
            image, hits = lens.render(args.inclination, size=args.size, exposure=exposure, seed=args.seed)
            name = f"i{int(args.inclination):02d}-T{int(peak_k)}-e{exposure:.2f}.png"
            path = out_dir / name
            Image.fromarray((np.clip(image, 0.0, 1.0) * 255.0).astype(np.uint8)).save(path)
            values = readout(path)
            rows.append((peak_k, exposure, values, name))
            print(
                f"T={peak_k:6.0f}K e={exposure:4.2f}  "
                f"盘 mean={values['disk_mean']:5.1f} max={values['disk_max']:3.0f} "
                f"饱和={values['saturated']:4.2f}%  不对称={values['asymmetry']:.3f}  "
                f"色相展布={values['hue_spread']:+.3f}  命中像素={hits}  {name}",
            )

    print("\n按「色相展布够大 + 盘不过曝」排序：")
    for peak_k, exposure, values, name in sorted(
        rows,
        key=lambda row: (row[2]["hue_spread"] >= 0.08, -abs(row[2]["disk_mean"] - 80.0)),
        reverse=True,
    ):
        print(
            f"  T={peak_k:6.0f}K e={exposure:4.2f}  "
            f"色相展布={values['hue_spread']:+.3f} 盘 mean={values['disk_mean']:.1f} "
            f"饱和={values['saturated']:.2f}%  {name}",
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
