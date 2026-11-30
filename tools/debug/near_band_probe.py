"""贴地截图的**近景材质可辨识度**读数：按屏幕行带统计亮度与逐像素横向梯度。

为什么需要它：贴地取证（`ground-shoot.ps1`）拍到的相机站在山脊上俯视 9.7° 斜坡，
画面下部行带对应不同的真实距离 —— 同一张图里同时有脚边（< 10 m）、下坡中景
（百余米到几百米）和天空/远山。只报整幅均值会把「近景被压暗」与「天空变亮」抵消掉
（2026-11-29 实测：近景带掉 9 级，整幅只差 1.2 级）。

判据（2026-11-29 拟定，见 docs/plans/2026-11-29-terrain-nearfield-contrast.md）：

* `|dx|`（相邻像素亮度差的绝对值，单位：级/像素）在近景带应显著高于中景带 ——
  中景地面在屏幕上被压缩、每像素跨越大片地面，本来就不该有高频。
* 近景带**均值**变化必须落在 ±8 级以内（材质只改对比，不改整体明暗）。

用法：

    python tools/debug/near_band_probe.py .tmp-shots/near-b1b2-tuned.png [基线图]

带定义默认按 2208 行高的取证帧；`--rows` 可改（帧高变化时按比例换算更安全，
但取证序列是确定性的，所以这里用绝对行号并显式打印）。

输出为纯文本，便于直接贴进交接文档。
"""

import sys
from pathlib import Path

import numpy as np
from PIL import Image

# 取证帧（2064x2208）上的行带边界。来源：2026-11-29 距离探针（`probe-dist.png`）
# 把同一帧的距离场画成了灰度，再按地面距离换算出这些行。
#   * 1340–1580：< 10 m，脚边（贴地材质唯一能被看清的地方）
#   * 1580–1740：10–57 m，过渡带
#   * 1740–1980：343–727 m 下坡中景（2026-11-28 已标定，本轮不许回归）
#   * 0–1160：天空与远山，不参与地面判据
BANDS = [
    ("脚边<10m", 1340, 1580),
    ("过渡10-57m", 1580, 1740),
    ("中景343-727m", 1740, 1980),
]


def luminance(image_path: Path) -> np.ndarray:
    """读图并算亮度（0–255，Rec.601 权重），返回 float32 二维数组。"""
    with Image.open(image_path) as handle:
        rgb = np.asarray(handle.convert("RGB"), dtype=np.float32)
    return rgb[..., 0] * 0.299 + rgb[..., 1] * 0.587 + rgb[..., 2] * 0.114


def band_stats(luma: np.ndarray, start: int, end: int) -> dict:
    """一条行带的统计量。

    梯度只取横向差分（`|dI/dx|`）：贴地是掠射视角，纵向差分被透视压缩放大
    十几倍，纵向读数不能用于判断材质细节。
    """
    band = luma[start:end, :]
    gradient_x = np.abs(np.diff(band, axis=1))
    return {
        "mean": float(band.mean()),
        "std": float(band.std()),
        "grad_x_mean": float(gradient_x.mean()),
        "grad_x_p95": float(np.percentile(gradient_x, 95)),
    }


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print(__doc__)
        return 2
    target = Path(argv[1])
    baseline = Path(argv[2]) if len(argv) > 2 else None
    target_luma = luminance(target)
    baseline_luma = luminance(baseline) if baseline else None

    print(f"目标帧 {target}  {target_luma.shape[1]}x{target_luma.shape[0]}")
    if baseline:
        print(f"基线帧 {baseline}")
    header = f"{'行带':<16}{'行区间':<14}{'均值':>8}{'标准差':>9}{'|dx|均':>9}{'|dx|p95':>9}"
    if baseline_luma is not None:
        header += f"{'Δ均值':>8}{'|dx|倍':>8}"
    print(header)

    for name, start, end in BANDS:
        current = band_stats(target_luma, start, end)
        row = (
            f"{name:<16}{f'{start}-{end}':<14}{current['mean']:>8.2f}{current['std']:>9.2f}"
            f"{current['grad_x_mean']:>9.3f}{current['grad_x_p95']:>9.2f}"
        )
        if baseline_luma is not None:
            previous = band_stats(baseline_luma, start, end)
            delta = current["mean"] - previous["mean"]
            ratio = current["grad_x_mean"] / max(previous["grad_x_mean"], 1e-9)
            row += f"{delta:>+8.2f}{ratio:>8.2f}x"
        print(row)

    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
