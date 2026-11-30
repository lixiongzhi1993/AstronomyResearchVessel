# -*- coding: utf-8 -*-
"""把一张 CC0 照片地表材质压成"细节贴图层"（反照率亮度图 + 切线空间法线图）。

## 为什么要压成"细节层"而不是直接用原图

T3 地形块的底色是**天体决定的**（生物群系色板 / 地球顶点色 / 地貌省）。同一套地表要同时
出现在暖沙、冷岩、赭红火星上，所以贴图只能贡献**相对起伏**：

    albedo *= mix(1.0, texLum / mean, weight)

因此这里把颜色图压成灰度（保留亮度结构、丢掉色相），再把亮度均值对到 0.5（sRGB 编码空间），
法线图原样保留（OpenGL 约定，+Y 指向 V 增大方向）。

## 输入

一张 ambientCG 的 1K-JPG zip（`<asset>_1K-JPG_Color.jpg` / `_NormalGL.jpg`）。
用法：

    python tools/asset/make-ground-detail.py <zip> <输出目录> [--size 512] [--tile-m 1.5]

## 输出

* `detail_albedo_512.png`：8 位灰度存成 RGB（三通道相同），均值 ≈ 0.5
* `detail_normal_512.png`：8 位 RGB 切线空间法线
* `detail.txt`：均值读数（sRGB 编码空间与线性空间各一个），`TerrainMeshPool` 的
  `detailTexMean` 参数按它填 —— 平台是否对贴图做 sRGB 解码**未核实**，
  所以两个值都记下来，运行期只需要一次 A/B 就能定下来用哪个（不必重打包）。
"""

from __future__ import annotations

import argparse
import io
import zipfile
from pathlib import Path

from PIL import Image, ImageStat


def srgb_to_linear(value: float) -> float:
    """sRGB 编码值（0–1）→ 线性值。用于给出"若平台解码 sRGB"时的均值。"""
    if value <= 0.04045:
        return value / 12.92
    return ((value + 0.055) / 1.055) ** 2.4


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("zip_path", type=Path, help="ambientCG 1K-JPG 压缩包")
    parser.add_argument("out_dir", type=Path, help="输出目录（通常是 app/src/main/assets/ground）")
    parser.add_argument("--size", type=int, default=512, help="输出边长（默认 512）")
    parser.add_argument("--contrast", type=float, default=1.15, help="围绕均值的对比度增益")
    parser.add_argument("--tile-m", type=float, default=1.5, help="这张贴图在世界里的物理边长（米），只写进 detail.txt")
    args = parser.parse_args()

    args.out_dir.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(args.zip_path) as archive:
        names = archive.namelist()
        color_name = next(n for n in names if n.endswith("_Color.jpg"))
        normal_name = next(n for n in names if n.endswith("_NormalGL.jpg"))
        color = Image.open(io.BytesIO(archive.read(color_name))).convert("RGB")
        normal = Image.open(io.BytesIO(archive.read(normal_name))).convert("RGB")

    size = args.size
    color = color.resize((size, size), Image.LANCZOS)
    normal = normal.resize((size, size), Image.LANCZOS)

    # 亮度 → 围绕均值拉对比度 → 夹到 [0,1]。灰度图三通道相同，省体积且避免色相污染底色。
    gray = color.convert("L")
    mean = ImageStat.Stat(gray).mean[0] / 255.0
    lut = []
    for i in range(256):
        v = i / 255.0
        v = mean + (v - mean) * args.contrast
        lut.append(int(round(max(0.0, min(1.0, v)) * 255.0)))
    gray = gray.point(lut)
    mean_after = ImageStat.Stat(gray).mean[0] / 255.0
    std_after = ImageStat.Stat(gray).stddev[0] / 255.0

    rgb = Image.merge("RGB", (gray, gray, gray))
    rgb.save(args.out_dir / f"detail_albedo_{size}.png", optimize=True)
    normal.save(args.out_dir / f"detail_normal_{size}.png", optimize=True)

    linear_mean = srgb_to_linear(mean_after)
    (args.out_dir / "detail.txt").write_text(
        f"尺寸={size}\n"
        f"物理边长={args.tile_m} m（节点图里 1/{args.tile_m} 的乘性基向量必须与它一致）\n"
        f"均值(sRGB 编码空间)={mean_after:.4f}\n"
        f"均值(线性空间)={linear_mean:.4f}\n"
        f"原图均值(sRGB)={mean:.4f}\n"
        f"对比度增益={args.contrast}\n"
        # 亮度标准差 = 这一层"起伏有多强"的量化读数。换图时用它对齐上一版的幅度，
        # 否则 A/B 会把"换了材质"与"顺手调了对比度"混在一起。
        f"对比度(std, sRGB)={std_after:.4f}\n",
        encoding="utf-8",
    )
    print(f"albedo 均值 sRGB={mean_after:.4f} 线性={linear_mean:.4f}")
    print(f"输出：{args.out_dir}")


if __name__ == "__main__":
    main()
