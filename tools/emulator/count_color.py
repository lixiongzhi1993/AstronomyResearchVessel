"""统计连拍帧里某个**标记色**的命中像素数。

## 为什么用颜色掩膜而不是"看图"

模拟器的空间层不是每帧都进截图（KB C20）：单张图"没有洋红"既可能是没渲染，
也可能是抓到了一张黑帧。所以判据是**连拍 N 张里有几张命中**，而不是某一帧长什么样。

这个工具也是"窗内几何被远平面裁光"那条探针的读数器：
Portal 清屏色设成纯洋红后，窗区出现洋红 ⇔ 窗内什么都没画出来。

## 用法

    python tools/emulator/count_color.py .tmp-shots/burstS0 --color 255,0,255
    python tools/emulator/count_color.py .tmp-shots/burstS0 --color ff00ff --tolerance 30

默认容差 40：模拟器合成 / 截图编码会把纯色压掉十几个单位，容差太小会假阴性。
"""

from __future__ import annotations

import argparse
import pathlib
import sys

import numpy as np
from PIL import Image

# 命中像素占整帧多少比例才算"确实看到了那块标记"（滤掉孤立噪点 / 贴图边缘）
MIN_RATIO_TO_REPORT = 0.0002


def parse_color(text: str) -> tuple[int, int, int]:
    """接受 `R,G,B`（十进制）或 `RRGGBB` / `RRGGBBAA`（十六进制）。"""
    if "," in text:
        parts = [int(part.strip()) for part in text.split(",")]
        if len(parts) != 3:
            raise ValueError(f"颜色要有三个分量：{text}")
        return parts[0], parts[1], parts[2]
    cleaned = text.strip().lstrip("#")
    if len(cleaned) not in (6, 8):
        raise ValueError(f"十六进制颜色要 6 或 8 位：{text}")
    return int(cleaned[0:2], 16), int(cleaned[2:4], 16), int(cleaned[4:6], 16)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frames_dir", nargs="?", default=r".tmp-shots/burst")
    parser.add_argument("--color", default="255,0,255", help="目标色：R,G,B 或 RRGGBB")
    parser.add_argument("--tolerance", type=int, default=40, help="每个通道的容差（0–255）")
    arguments = parser.parse_args(argv)

    try:
        red, green, blue = parse_color(arguments.color)
    except ValueError as error:
        print(error, file=sys.stderr)
        return 1

    directory = pathlib.Path(arguments.frames_dir)
    frames = sorted(directory.glob("*.png"))
    if not frames:
        print(f"目录里没有 png：{directory}", file=sys.stderr)
        return 1

    tolerance = arguments.tolerance
    print(
        f"目标色 ({red},{green},{blue}) 容差 ±{tolerance}  目录 {directory}  帧数 {len(frames)}"
    )
    print(f"{'帧':<12}{'命中像素':>10}{'占比':>10}{'该帧窗区均值':>14}")

    hits = 0
    ratios: list[float] = []
    for frame in frames:
        try:
            with Image.open(frame) as raw:
                pixels = np.asarray(raw.convert("RGB"), dtype=np.int16)
        except Exception as error:  # 坏帧跳过：截图中断产出的半张图不该中断整轮统计
            print(f"{frame.name:<12} 读取失败 -> {error}")
            continue
        mask = (
            (np.abs(pixels[:, :, 0] - red) <= tolerance)
            & (np.abs(pixels[:, :, 1] - green) <= tolerance)
            & (np.abs(pixels[:, :, 2] - blue) <= tolerance)
        )
        count = int(mask.sum())
        ratio = count / mask.size
        ratios.append(ratio)
        if ratio >= MIN_RATIO_TO_REPORT:
            hits += 1
        luminance = pixels.astype(np.float32).mean(axis=2)
        window_mean = float(luminance[mask].mean()) if count > 0 else float("nan")
        print(f"{frame.name:<12}{count:>10}{ratio * 100:>9.3f}%{window_mean:>14.2f}")

    if not ratios:
        print("没有任何可读的帧。", file=sys.stderr)
        return 1

    print()
    print(
        f"命中帧 {hits}/{len(ratios)}（单帧占比 ≥ {MIN_RATIO_TO_REPORT * 100:.2f}% 才算命中）；"
        f"最大单帧占比 {max(ratios) * 100:.3f}%"
    )
    if hits == 0:
        print(
            "结论：整轮没有一帧出现该颜色。\n"
            "      - 探针场景下：窗内几何**没有被裁光**（背景球正常渲染）；\n"
            "      - 也可能是这轮根本抓到了黑帧 —— 必须同时看有没有帧含 3D 内容（analyze_frames.py）。"
        )
    else:
        print(
            "结论：有帧出现该颜色 ⇒ 窗内那一块什么都没有（被裁光 / 清屏）——"
            "若这就是远平面探针，说明背景球半径超过了相机远平面。"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main(__import__("sys").argv[1:]))
