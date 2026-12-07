"""核对母星系贴图的**盘面朝向**与 `SkyNebulaBand.HOME_PANORAMA` 里写死的两个向量。

## 这两个向量是干什么的

星云的分布权重由"盘面法向 + 核球方向"决定（`universe/SkyNebulaBand.kt`）。
程序化天图的两个方向是构造出来的（`u = 0.5` 银心、+Z 银极），但**母星系贴图**不是：
它由 `bake_home_sky.py` 对齐到换天前那张 ESO 全景照片的朝向，而那张照片是**赤道系**的，
银河带在图上斜穿整张图。所以那两个方向必须**从图里量**，再写进代码。

## 什么时候要跑

| 情况 | 动作 |
| --- | --- |
| 重烘母星系贴图（换种子 / 换分辨率 / 换对齐参考） | 先 `--check`，失败就更新常量并重烘星云叠加层 |
| 平时 | `--check` 应当通过（角度差 < 3°） |
| 见 `--print` | 打印量出来的两个向量（单位向量，等距柱面坐标系：`u = 0.5` 是经度 0，`v = 0` 是北极，`y` 向上） |

## 判据

- **盘面**：按 `pole` 分箱，`|sin b| ≤ 0.05` 的平均亮度 ≥ 高纬（`|sin b| ≥ 0.5`）的 **3 倍**；
- **核球**：带内（`|sin b| ≤ 0.1`）朝 `bulge` 一侧（`cos θ > 0.6`）的亮度 > 反方向；
- **常量仍然对**：`SkyNebulaBand.kt` 里的 `HOME_PANORAMA` 两个向量与本次估计的夹角 < 3°。

```powershell
python tools/sky/inspect_band_orientation.py --check
python tools/sky/inspect_band_orientation.py --print
```
"""

from __future__ import annotations

import argparse
import math
import re
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))

import bake_home_sky as bake  # noqa: E402

# 仓库根 / 默认贴图（2K 档，与 `DEFAULT_HOME_SKY_ASSET_PATH` 同源）
REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_PANORAMA = REPO_ROOT / "app/src/main/assets/stars/home_galaxy_equirect_2048.jpg"

# 读取常量的源文件
BAND_SOURCE = REPO_ROOT / "app/src/main/java/com/spacetraveler/universe/SkyNebulaBand.kt"

# 判据阈值
PLANE_RATIO_MIN = 3.0
BULGE_RATIO_MIN = 1.0
ANGLE_TOLERANCE_DEGREES = 3.0


def constants_from_source(path: Path) -> tuple[np.ndarray, np.ndarray]:
    """从 Kotlin 源里读出 `HOME_PANORAMA` 的 `pole` / `bulge`。

    @param path `SkyNebulaBand.kt`
    @return `(pole, bulge)`，单位向量
    """
    text = path.read_text(encoding="utf-8")
    block = text.split("HOME_PANORAMA =", 1)[-1]

    def vector(name: str) -> np.ndarray:
        match = re.search(name + r"\s*=\s*floatArrayOf\(([^)]*)\)", block)
        if match is None:
            raise SystemExit(f"在 {path.name} 里找不到 {name}")
        values = [float(part.strip().rstrip("f")) for part in match.group(1).split(",")]
        return np.array(values, dtype=np.float64)

    return bake.unit(vector("pole")), bake.unit(vector("bulge"))


def plane_and_bulge_means(
    luminance: np.ndarray, pole: np.ndarray, bulge: np.ndarray
) -> tuple[float, float, float, float]:
    """按给定法向 / 核球方向统计亮度。

    @return `(盘面均值, 高纬均值, 朝核球一侧均值, 反方向均值)`
    """
    height, width = luminance.shape
    directions = bake.equirect_directions(width, height)
    sin_latitude = directions @ pole
    toward_bulge = directions @ bulge
    plane = np.abs(sin_latitude) <= 0.05
    high = np.abs(sin_latitude) >= 0.5
    band = np.abs(sin_latitude) <= 0.1
    near = band & (toward_bulge > 0.6)
    opposite = band & (toward_bulge < -0.6)
    return (
        float(luminance[plane].mean()),
        float(luminance[high].mean()),
        float(luminance[near].mean()),
        float(luminance[opposite].mean()),
    )


def angle_degrees(first: np.ndarray, second: np.ndarray) -> float:
    """两个单位向量的夹角（度）。"""
    return math.degrees(math.acos(max(-1.0, min(1.0, float(np.dot(first, second))))))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--panorama", type=Path, default=DEFAULT_PANORAMA)
    parser.add_argument("--print", action="store_true", help="打印量出来的两个向量")
    parser.add_argument("--check", action="store_true", help="核对代码里的常量仍与贴图一致")
    args = parser.parse_args()

    luminance = bake.read_luminance(args.panorama)
    # `estimate_frame` 返回 `(最亮方向, 带平面法向)`：前者是核球方向、后者是银极
    measured_bulge, measured_pole = bake.estimate_frame(args.panorama)
    if args.print:
        print(f"贴图   = {args.panorama}")
        print("pole   = (%0.5f, %0.5f, %0.5f)" % tuple(measured_pole))
        print("bulge  = (%0.5f, %0.5f, %0.5f)" % tuple(measured_bulge))

    code_pole, code_bulge = constants_from_source(BAND_SOURCE)
    plane, high, near, opposite = plane_and_bulge_means(luminance, code_pole, code_bulge)
    print(f"盘面 / 高纬 = {plane / high:.2f}（要求 ≥ {PLANE_RATIO_MIN}）")
    print(f"核球 / 反向 = {near / opposite:.2f}（要求 > {BULGE_RATIO_MIN}）")
    print(f"常量与本次估计的夹角：pole {angle_degrees(code_pole, measured_pole):.2f}° / "
          f"bulge {angle_degrees(code_bulge, measured_bulge):.2f}°（容差 {ANGLE_TOLERANCE_DEGREES}°）")

    if not args.check:
        return 0

    failures: list[str] = []
    if plane / high < PLANE_RATIO_MIN:
        failures.append(f"盘面对高纬只有 {plane / high:.2f} 倍 —— 常量已经不是这条带所在大圆的法向")
    if near / opposite <= BULGE_RATIO_MIN:
        failures.append(f"核球方向不比反方向亮（{near / opposite:.2f}）—— 内侧权重指向错了")
    for name, code, measured in (("pole", code_pole, measured_pole), ("bulge", code_bulge, measured_bulge)):
        drift = angle_degrees(code, measured)
        if drift > ANGLE_TOLERANCE_DEGREES:
            failures.append(f"{name} 与贴图实测差 {drift:.2f}°（> {ANGLE_TOLERANCE_DEGREES}°）")

    if failures:
        print("\n".join(["核对失败：", *[f"  - {item}" for item in failures]]))
        print("改法：更新 SkyNebulaBand.HOME_PANORAMA 的两个向量，然后重烘星云叠加层"
              "（HOME_NEBULA_BAKE=1，见 HomeNebulaOverlayAssetTest）")
        return 1
    print("核对通过")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
