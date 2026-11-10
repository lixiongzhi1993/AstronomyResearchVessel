"""给连拍帧打分，挑出「确实拍到舷窗星空」的那一张。

## 为什么需要这一步

模拟器的空间层**不一定进截图**：静态场景连拍 10 张，通常只有 1–2 张含 3D 内容
（`E:\\KnowledgeBase\\pico-emulator\\05-observed-limits.md` C20）。
拿一张黑帧/旧帧去下"渲染坏了"的结论会反复踩坑，所以取证必须**连拍 + 逐帧打分**。

## 判据为什么是「孤立亮点」而不是「亮点数量」

舷窗星空在截图里的特征很窄：**整体极暗**，上面浮着**孤立**的小亮点。
只数"亮点数量"会把房间墙面、2D 面板的亮块、以及贴图噪声一起算进去 ——
实测有一帧亮像素占 27%、算出来 489 个"星点"，其实整屏是亮的房间，一个星点都没有。

所以主判据是「孤立亮点」：像素本身 >150，且 3×3 邻域里没有别的 >110 的像素。
星星是亚像素点，周围必然是黑的；房间与被照亮的面做不到这一点。

副判据是 `dark_ratio`（<20 的像素占比）：舷窗帧应该大面积是黑的。
两者都不满足时，本工具会明确说"没找到星空帧"，而不是硬挑一张最好的。

用法：
    python tools/emulator/analyze_frames.py [帧目录] [--keep 输出路径]
"""

from __future__ import annotations

import argparse
import pathlib
import sys

from PIL import Image
import numpy as np

# 星点自身的亮度下限：低于它基本只剩背景与 UI 边缘
DOT_BRIGHTNESS_THRESHOLD = 150

# 3×3 邻域内高于这个值就说明"附近还有别的东西"，不再算孤立
NEIGHBOUR_BRIGHTNESS_THRESHOLD = 110

# 暗背景判据：亮度低于它的像素算"深空黑"
DARK_BRIGHTNESS_THRESHOLD = 20

# 舷窗帧里深空黑至少占这么多，否则认为画面被房间/面板填满
MIN_DARK_RATIO_FOR_STARFIELD = 0.35


def isolated_dot_mask(luminance: np.ndarray) -> np.ndarray:
    """标出「孤立亮点」的位置。

    孤立 = 自身够亮，且 3×3 邻域（不含自身）内没有任何中等亮度的像素。
    用 numpy 的整幅移位求和实现，避免逐像素循环 ——
    同一件事用 PowerShell 的 `Bitmap.GetPixel` 跑 24 万次会超过 240 秒并被杀掉。
    """
    height, width = luminance.shape
    bright = luminance > DOT_BRIGHTNESS_THRESHOLD
    neighbour_bright = (luminance > NEIGHBOUR_BRIGHTNESS_THRESHOLD).astype(np.int16)

    padded = np.pad(neighbour_bright, 1)
    count_near = np.zeros((height, width), np.int16)
    for offset_y in (-1, 0, 1):
        for offset_x in (-1, 0, 1):
            if offset_x == 0 and offset_y == 0:
                continue
            count_near += padded[
                1 + offset_y : 1 + offset_y + height,
                1 + offset_x : 1 + offset_x + width,
            ]
    return bright & (count_near == 0)


def score_frame(path: pathlib.Path) -> dict[str, float]:
    """算一帧的统计量；读取失败时抛异常，由调用方记为该帧无效。"""
    with Image.open(path) as raw:
        pixels = np.asarray(raw.convert("RGB")).astype(np.float32)
    luminance = pixels.mean(axis=2)
    return {
        "mean": float(luminance.mean()),
        "dark_ratio": float((luminance < DARK_BRIGHTNESS_THRESHOLD).mean()),
        "isolated_dots": int(isolated_dot_mask(luminance).sum()),
    }


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frames_dir", nargs="?", default=r".tmp-shots/burst")
    parser.add_argument(
        "--keep",
        default="",
        help="最佳帧的副本输出路径（为空则不复制）",
    )
    arguments = parser.parse_args(argv)

    directory = pathlib.Path(arguments.frames_dir)
    frames = sorted(directory.glob("*.png"))
    if not frames:
        print(f"目录里没有 png：{directory}", file=sys.stderr)
        return 1

    results: list[tuple[pathlib.Path, dict[str, float]]] = []
    for frame in frames:
        try:
            results.append((frame, score_frame(frame)))
        except Exception as error:  # 坏帧（截图传输中断）直接跳过
            print(f"{frame.name}: 读取失败 -> {error}")

    if not results:
        print("没有任何可读的帧。", file=sys.stderr)
        return 1

    print(f"{'帧':<14}{'均值':>8}{'深空黑':>9}{'孤立亮点':>9}")
    for frame, stats in results:
        print(
            f"{frame.name:<14}{stats['mean']:8.2f}"
            f"{stats['dark_ratio'] * 100:8.2f}%{stats['isolated_dots']:9d}"
        )

    # 双重门：既要看到孤立亮点，背景也得真的是黑的
    starfield_frames = [
        (frame, stats)
        for frame, stats in results
        if stats["isolated_dots"] > 0 and stats["dark_ratio"] >= MIN_DARK_RATIO_FOR_STARFIELD
    ]
    if not starfield_frames:
        best_by_dots = max(results, key=lambda item: item[1]["isolated_dots"])
        print(
            "\n结论：**没有一帧满足「有孤立亮点 + 背景够黑」**，本次截图不足以判断星空渲染。\n"
            f"       孤立亮点最多的是 {best_by_dots[0].name}（{best_by_dots[1]['isolated_dots']} 个，"
            f"深空黑仅 {best_by_dots[1]['dark_ratio'] * 100:.1f}%）——"
            "亮背景说明画面被房间/面板占据，不是舷窗深空。\n"
            "       请重拍：让舷窗占满视野（或把平板移开），再连拍。"
        )
        return 2

    best_frame, best_stats = max(
        starfield_frames,
        key=lambda item: (item[1]["isolated_dots"], item[1]["dark_ratio"]),
    )
    print(
        f"\n最佳帧：{best_frame}  孤立亮点 {best_stats['isolated_dots']} 个 / "
        f"深空黑 {best_stats['dark_ratio'] * 100:.1f}%"
    )
    print("（判据是'舷窗星空在不在'，不是画质好坏；画质仍需人眼看图）")

    if arguments.keep:
        target = pathlib.Path(arguments.keep)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(best_frame.read_bytes())
        print(f"已复制到 {target}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
