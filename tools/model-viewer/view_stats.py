"""多视图质量体检：把「看起来暗淡 / 没有金纹 / 糊」变成可对比的数字。

为什么需要它：模型重建是本项目的反复动作（贴图脏了、金纹掉了、细节糊了），
如果只靠人眼主观说「好像好一点」，就永远不知道该重跑哪一步。这里给出四个指标：

- `coverage`：非背景像素占比。过小说明相机没框住模型（视图不可用于重建）。
- `meanValue`：模型区域的平均亮度（0–1）。用来判断「底部暗淡」这类问题。
- `goldRatio`：模型区域里金色像素占比。金色环带是这套涂装的核心识别特征。
- `sharpness`：灰度 Laplacian 方差。数值越高边缘越锐，用来判断「像 3D 扫描一样糊」。

所有指标都只在「模型区域」内统计：背景（浅灰纯色）会稀释亮度与锐度，
不剔除的话，一张空图反而「锐度」很高（背景与模型交界只有一圈硬边）。

用法：
    python tools/model-viewer/view_stats.py docs/resources/starship/views/*.png
    python tools/model-viewer/view_stats.py --json a.png b.png
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any, Dict, List

import numpy as np
from PIL import Image

# 背景是渲染时写入的中性灰 0x8f8f8f；容差保证 JPEG 压缩后仍能判出来。
# 可用 `--background` 覆盖：换过底色（例如早期用 0xf2f2f2）的旧图要显式指定。
BACKGROUND_RGB = (143, 143, 143)
BACKGROUND_TOLERANCE = 10

# 金色判据（HSV 度数 / 0–1）：
# 现实中抛光金色环带在 sRGB 里主要落在 35°–60°、饱和度 ≥0.25、明度 ≥0.30。
# 阈值取宽一点，是为了不把「暗金 / 哑光金」误判成中性灰（漏检金纹比误检更危险）。
GOLD_HUE_RANGE = (30.0, 65.0)
GOLD_MIN_SATURATION = 0.22
GOLD_MIN_VALUE = 0.28


def load_rgb(path: Path) -> np.ndarray:
    """读成 float32 RGB（0–1），并丢掉 alpha 通道。"""
    image = Image.open(path).convert("RGB")
    return np.asarray(image, dtype=np.float32) / 255.0


def model_mask(rgb: np.ndarray, background_rgb: tuple = BACKGROUND_RGB) -> np.ndarray:
    """非背景掩码：与背景色差超过容差即视为模型像素。"""
    background = np.array(background_rgb, dtype=np.float32) / 255.0
    distance = np.abs(rgb - background).max(axis=2)
    return distance > (BACKGROUND_TOLERANCE / 255.0)

def rgb_to_hsv(rgb: np.ndarray) -> np.ndarray:
    """向量化 RGB→HSV（返回 H 为度数，S/V 为 0–1）。"""
    max_channel = rgb.max(axis=2)
    min_channel = rgb.min(axis=2)
    delta = max_channel - min_channel

    hue = np.zeros_like(max_channel)
    nonzero = delta > 1e-6
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]

    # 按最大分量分三段算色相；除零用 nonzero 掩码挡住
    red_is_max = nonzero & (max_channel == r)
    green_is_max = nonzero & (max_channel == g) & ~red_is_max
    blue_is_max = nonzero & ~red_is_max & ~green_is_max

    hue[red_is_max] = ((g - b)[red_is_max] / delta[red_is_max]) % 6.0
    hue[green_is_max] = ((b - r)[green_is_max] / delta[green_is_max]) + 2.0
    hue[blue_is_max] = ((r - g)[blue_is_max] / delta[blue_is_max]) + 4.0
    hue *= 60.0

    saturation = np.where(max_channel > 1e-6, delta / np.maximum(max_channel, 1e-6), 0.0)
    return np.stack([hue, saturation, max_channel], axis=2)


def laplacian_variance(gray: np.ndarray) -> float:
    """灰度 Laplacian 方差。比「梯度均值」更贴近人眼对「糊」的感知。"""
    kernel = np.array([[0, 1, 0], [1, -4, 1], [0, 1, 0]], dtype=np.float32)
    height, width = gray.shape
    if height < 3 or width < 3:
        return 0.0
    # 直接切片累加 9 个邻域，避免引入 scipy 依赖
    response = np.zeros((height - 2, width - 2), dtype=np.float32)
    for row in range(3):
        for col in range(3):
            weight = kernel[row, col]
            if weight == 0.0:
                continue
            response += weight * gray[row : row + height - 2, col : col + width - 2]
    return float(response.var())


def analyze(path: Path, background_rgb: tuple = BACKGROUND_RGB) -> Dict[str, Any]:
    """算单张视图的全部指标。模型像素太少时只回报覆盖率并标记不可用。"""
    rgb = load_rgb(path)
    mask = model_mask(rgb, background_rgb)
    coverage = float(mask.mean())

    result: Dict[str, Any] = {
        "path": path.as_posix(),
        "coverage": round(coverage, 4),
        "usable": coverage >= 0.02,
    }
    if not result["usable"]:
        return result

    pixels = rgb[mask]
    hsv = rgb_to_hsv(rgb)
    hue = hsv[..., 0][mask]
    saturation = hsv[..., 1][mask]
    value = hsv[..., 2][mask]

    is_gold = (
        (hue >= GOLD_HUE_RANGE[0])
        & (hue <= GOLD_HUE_RANGE[1])
        & (saturation >= GOLD_MIN_SATURATION)
        & (value >= GOLD_MIN_VALUE)
    )

    gray = rgb[..., 0] * 0.299 + rgb[..., 1] * 0.587 + rgb[..., 2] * 0.114
    # 只在模型像素上算锐度：把背景替换成局部均值，避免外轮廓硬边虚高
    masked_gray = np.where(mask, gray, float(gray[mask].mean()))

    result.update(
        {
            "meanValue": round(float(pixels.mean()), 4),
            "p05Value": round(float(np.percentile(pixels, 5)), 4),
            "meanSaturation": round(float(saturation.mean()), 4),
            "goldRatio": round(float(is_gold.mean()), 4),
            "sharpness": round(laplacian_variance(masked_gray.astype(np.float32)), 6),
        }
    )
    return result


def main(argv: List[str]) -> int:
    parser = argparse.ArgumentParser(description="多视图质量体检（覆盖 / 亮度 / 金纹 / 锐度）")
    parser.add_argument("images", nargs="+", type=Path, help="视图 PNG 路径")
    parser.add_argument("--json", action="store_true", help="输出 JSON 而不是表格")
    parser.add_argument(
        "--background",
        default="8f8f8f",
        help="视图底色（十六进制，不含 #），默认 8f8f8f；早期 0xf2f2f2 的图要传 f2f2f2",
    )
    args = parser.parse_args(argv)

    raw_background = args.background.lstrip("#")
    background_rgb = tuple(int(raw_background[i : i + 2], 16) for i in (0, 2, 4))

    rows = []
    for path in args.images:
        if not path.is_file():
            print(f"跳过（不存在）：{path}", file=sys.stderr)
            continue
        rows.append(analyze(path, background_rgb))

    if args.json:
        print(json.dumps(rows, ensure_ascii=False, indent=2))
        return 0

    header = f"{'view':<22}{'cover':>7}{'meanV':>7}{'p05V':>7}{'sat':>7}{'gold':>7}{'sharp':>9}"
    print(header)
    print("-" * len(header))
    for row in rows:
        name = Path(row["path"]).name
        if not row["usable"]:
            print(f"{name:<22}{row['coverage']:>7.3f}{'—':>7}{'—':>7}{'—':>7}{'—':>7}{'—':>9}  模型占比过低")
            continue
        print(
            f"{name:<22}{row['coverage']:>7.3f}{row['meanValue']:>7.3f}"
            f"{row['p05Value']:>7.3f}{row['meanSaturation']:>7.3f}"
            f"{row['goldRatio']:>7.4f}{row['sharpness']:>9.5f}"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
