#!/usr/bin/env python
"""量 v1 / v2 火喉重绘的差别（READ-ONLY，不写任何文件）。

为什么要单独一个脚本：`SOURCE.md` 与修改报告里要写"改了多大"，不能靠"看起来红了"。
判据落在**喉部掩码内的像素统计**上（掩码取自 v1 的几何，v2 几何逐字节相同）：

- `R−G`：红通道减绿通道，衡量"红喉感"是否真的成立（原件的喉部其实是发灰的褐红）；
- `饱和度`：HSV 的 S 均值，衡量"够不够艳"，但单独看会骗人（压暗也能提高对比）；
- `亮度`：Rec.601 luma，用来确认重绘**没有把喉部压暗**（第一版栽在这里）；
- `粗糙度`：roughness 贴图在掩码内的均值，决定掠射角高光的强弱。

用法：
    python tools/asset/measure_hummingbird_gorget.py
"""

from __future__ import annotations

import importlib.util
import sys
from pathlib import Path

import numpy as np
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPT = REPO_ROOT / "tools/asset/repaint_hummingbird_gorget.py"
V1 = REPO_ROOT / "app/src/main/assets/companion/hummingbird_aa_v1.glb"
V2 = REPO_ROOT / "app/src/main/assets/companion/hummingbird_aa_v2.glb"


def load_module():
    """按路径导入重绘脚本，复用它的栅格化与掩码函数（只有一套判据）。"""
    spec = importlib.util.spec_from_file_location("repaint_gorget", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    sys.modules["repaint_gorget"] = module
    spec.loader.exec_module(module)
    return module


def albedo_rgb(module, glb) -> np.ndarray:
    """取 basecolor 的 float RGB 画布（0–255）。"""
    _, info, picture = module.image_of(glb, "basecolor")
    rgb = np.asarray(picture.convert("RGB"), dtype=np.float32)
    print(f"  basecolor 图 {info.get('name')} {picture.size}")
    return rgb


def rough_gray(module, glb) -> np.ndarray:
    """取 roughness 贴图的灰度画布（0–255），通道按原图取 R。"""
    _, info, picture = module.image_of(glb, "roughness")
    gray = np.asarray(picture.convert("L"), dtype=np.float32)
    print(f"  roughness 图 {info.get('name')} {picture.size}")
    return gray


def stats(rgb: np.ndarray, gray: np.ndarray, mask: np.ndarray, weight: np.ndarray) -> dict[str, float]:
    """在掩码内量四个量；粗糙度贴图分辨率更低，掩码按同一规则降采样。"""
    pixels = rgb[mask]
    red, green = pixels[:, 0], pixels[:, 1]
    maximum = pixels.max(axis=1)
    minimum = pixels.min(axis=1)
    saturation = np.where(maximum > 0, (maximum - minimum) / np.maximum(maximum, 1.0), 0.0)
    luma = 0.299 * red + 0.587 * pixels[:, 1] + 0.114 * pixels[:, 2]

    # 与 `darken_roughness` 完全同一规则：双线性降采样后取 0.5 阈值
    weight_low = np.asarray(
        Image.fromarray((weight * 255).astype(np.uint8)).resize(gray.shape[::-1], Image.BILINEAR)
    ).astype(np.float32) / 255.0
    mask_low = weight_low > 0.5

    return {
        "样本像素": float(mask.sum()),
        "R−G": float(np.mean(red - green)),
        "彩度": float(np.mean(maximum - minimum)),
        "饱和度": float(np.mean(saturation)),
        "亮度": float(np.mean(luma)),
        "粗糙度": float(gray[mask_low].mean()) / 255.0,
    }


def main() -> int:
    """打印 v1 / v2 在喉部掩码内的读数对照。"""
    module = load_module()
    v1 = module.Glb.load(V1)
    v2 = module.Glb.load(V2)

    print("v1：")
    rgb1 = albedo_rgb(module, v1)
    gray1 = rough_gray(module, v1)
    surface = module.rasterize_uv_space(v1, "Hummingbird_Body_Mesh", rgb1.shape[1], rgb1.shape[0])
    weight = module.gorget_weight(surface, rgb1)
    mask = weight > 0.5

    print("v2：")
    rgb2 = albedo_rgb(module, v2)
    gray2 = rough_gray(module, v2)

    before = stats(rgb1, gray1, mask, weight)
    after = stats(rgb2, gray2, mask, weight)
    print(f"\n喉部掩码（权重 > 0.5）：{int(before['样本像素'])} 像素\n")
    print(f"{'指标':<8}{'v1':>10}{'v2':>10}{'变化':>10}")
    for key in ("R−G", "彩度", "饱和度", "亮度", "粗糙度"):
        print(f"{key:<8}{before[key]:>10.3f}{after[key]:>10.3f}{after[key] - before[key]:>+10.3f}")
    print("\n注：HSV 饱和度在像素接近黑时会被放大（分母是 max 通道），")
    print("    所以判「红不红」看 R−G 与彩度，别只看饱和度。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
