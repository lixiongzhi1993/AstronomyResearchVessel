"""把 Tripo 生成的底色贴图「调色」到指定配色规范，不改几何、不改 UV。

为什么需要这一步
----------------
Tripo 的 `/models/texture` 只能用自然语言描述涂装，实测**色相控制不稳定**：
同一条「灰白 + 金 + 暗红」的提示词，连续多次产出偏蓝、偏米黄、近纯白三种底色
（2026-11-06 实测 v11–v14）。原因是它按参考图配色 + 提示词自由生成，
没有可约束的色板参数。

而本项目对配色的要求是**可验收的**：磨砂灰白底 + 金色装饰 + 少量暗红/银，不许其它色。
所以把「生成」与「定色」拆成两步：Tripo 负责构图与纹样，本脚本负责把颜色锁进色板。

做法（逐像素，只动颜色）
------------------------
1. 按 HSV 色相把像素分类：金属金 / 暗红 / 其余（灰白与银共用中性通道）。
2. 金色、暗红重映射到固定色板，保留原像素的明度层次 —— 纹样细节不丢。
3. 其余像素**完全去饱和**成中性灰，再压进灰白区间：暗缝仍然暗（线要清晰），
   但整体不再是纯白（纯白是「塑料感」的直接来源）。
4. 叠一层极轻的颗粒噪声，模拟磨砂表面的微反光差异（纯色平涂才像塑料）。

用法：
    python tools/tripo3d/regrade_albedo.py <输入图> <输出.jpg|png> [--grain 0.012]

只处理颜色，不碰几何；写回模型用 `glb_texture.patch_textures`（逐 accessor 校验几何未变）。
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

try:
    import numpy as np
    from PIL import Image
except ImportError:  # pragma: no cover - 环境问题直接说清楚
    raise SystemExit("需要 numpy 与 Pillow：pip install numpy pillow")


# 目标色板。数值是 sRGB 0–255，注释写明它为什么是这个值。
PALETTE = {
    # 磨砂灰白：R=G=B 严格中性。纯白(≈0.95)会显得像塑料玩具，
    # 这里靠 BODY_VALUE_RANGE 把明度压到 0.62–0.90，读起来才是「灰白」
    "body_grey": (199, 199, 199),
    # 香槟金：比标准金 (#FFD700) 低饱和、略偏暗，避免廉价「塑料金」
    "gold": (198, 164, 104),
    # 酒红：够深、够饱和，能与灰白拉开又不抢金色
    "wine_red": (122, 34, 40),
}

# 色相判定区间（0–1，HSV 的 H）。实测 Tripo 的金纹落在 0.05–0.19（偏橙的金），
# 暗红落在 0.94–1.0 与 0–0.05 两端。
GOLD_HUE = (0.055, 0.185)
RED_HUE_HIGH = 0.94
RED_HUE_LOW = 0.045

# 判金/红还要求最低饱和度：否则暗部噪声会被误染成金（实测最容易误判的就是这里）
GOLD_MIN_SAT = 0.22
RED_MIN_SAT = 0.30

# 中性通道的明度压缩区间。上界卡在 0.90：超过就回到「纯白塑料」的观感
BODY_VALUE_RANGE = (0.62, 0.90)


def _to_hsv(rgb: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """向量化 RGB→HSV。入参 float32 的 0–1 数组，形状 (...,3)。"""
    maxc = rgb.max(axis=-1)
    minc = rgb.min(axis=-1)
    delta = maxc - minc
    value = maxc
    # 除零保护：delta 为 0 的像素饱和度就是 0，色相无意义（后面靠饱和度筛掉）
    sat = np.where(maxc > 0, delta / np.maximum(maxc, 1e-6), 0.0)
    hue = np.zeros_like(maxc)
    safe = np.maximum(delta, 1e-6)
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    hue = np.where(maxc == r, ((g - b) / safe) % 6.0, hue)
    hue = np.where(maxc == g, (b - r) / safe + 2.0, hue)
    hue = np.where(maxc == b, (r - g) / safe + 4.0, hue)
    hue = (hue / 6.0) % 1.0
    return hue, sat, value


def _tint(target: tuple[int, int, int], value: np.ndarray) -> np.ndarray:
    """按目标色的色相着色，但用给定明度重建 —— 保留原图明暗层次。"""
    shade = np.array([c / 255.0 for c in target], dtype=np.float32)
    base_value = float(shade.max()) or 1.0
    return shade[None, :] * (value[:, None] / base_value)


def regrade(
    source: Path,
    output: Path,
    *,
    grain: float = 0.012,
    seed: int = 20261106,
    jpeg_quality: int = 94,
    gold_min_sat: float = GOLD_MIN_SAT,
) -> dict[str, float]:
    """把一张底色图重映射到锁定色板，返回各类像素占比（用于验收）。

    `gold_min_sat` 决定「多暗的金还算金」：调高会把发灰的橄榄色像素打回灰白，
    用于把金色占比压回「装饰」而不是「半条船都是金」。
    """
    image = Image.open(source).convert("RGB")
    rgb = np.asarray(image, dtype=np.float32) / 255.0
    flat = rgb.reshape(-1, 3)
    hue, sat, value = _to_hsv(flat)

    is_gold = (hue >= GOLD_HUE[0]) & (hue <= GOLD_HUE[1]) & (sat >= gold_min_sat)
    # 红色在色相环上跨 0，必须两头都判，否则暗红只被识别一半
    is_red = ((hue >= RED_HUE_HIGH) | (hue <= RED_HUE_LOW)) & (sat >= RED_MIN_SAT) & ~is_gold

    out = np.zeros_like(flat)
    # 灰白：完全去色，只保留明度并压进区间
    low, high = BODY_VALUE_RANGE
    level = low + (high - low) * np.clip(value, 0.0, 1.0)
    out[:] = level[:, None]
    out[is_gold] = _tint(PALETTE["gold"], np.maximum(value[is_gold], 0.12))
    out[is_red] = _tint(PALETTE["wine_red"], np.maximum(value[is_red], 0.12))

    if grain:
        rng = np.random.default_rng(seed)
        # 颗粒只加在中性面上：金色/暗红保持纯净，脏不得
        noise = rng.normal(0.0, grain, size=(flat.shape[0], 1)).astype(np.float32)
        neutral = ~(is_gold | is_red)
        out[neutral] = out[neutral] + noise[neutral]

    result = Image.fromarray((np.clip(out, 0.0, 1.0).reshape(rgb.shape) * 255.0).astype(np.uint8))
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.suffix.lower() in (".jpg", ".jpeg"):
        # JPEG 质量 94：肉眼无可辨损失，体积比 PNG 小一个数量级（4096² 约 3 MB vs 28 MB）
        result.save(output, format="JPEG", quality=jpeg_quality, subsampling=0)
    else:
        result.save(output, format="PNG")

    total = float(flat.shape[0]) or 1.0
    return {
        "gold": 100.0 * float(is_gold.sum()) / total,
        "wine_red": 100.0 * float(is_red.sum()) / total,
        "body_grey": 100.0 * float((~is_gold & ~is_red).sum()) / total,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="把底色贴图调色到锁定色板（不改几何 / UV）")
    parser.add_argument("source", help="输入图（Tripo 导出的 albedo）")
    parser.add_argument("output", help="输出图（.jpg 体积小，.png 无损）")
    parser.add_argument("--grain", type=float, default=0.012, help="磨砂颗粒强度（0 关闭）")
    parser.add_argument("--seed", type=int, default=20261106, help="噪声种子，固定后可复现")
    parser.add_argument(
        "--gold-min-sat",
        type=float,
        default=GOLD_MIN_SAT,
        help="金色判定最低饱和度；调高会把发灰的橄榄色像素打回灰白，压金色占比",
    )
    args = parser.parse_args(argv)

    source = Path(args.source)
    if not source.is_file():
        raise SystemExit(f"找不到输入图：{source}")
    shares = regrade(
        source,
        Path(args.output),
        grain=args.grain,
        seed=args.seed,
        gold_min_sat=args.gold_min_sat,
    )
    print(f"[ok  ] {source.name} → {args.output}")
    for kind, share in shares.items():
        print(f"       {kind:<10} {share:5.2f}%")
    return 0


if __name__ == "__main__":
    sys.exit(main())
