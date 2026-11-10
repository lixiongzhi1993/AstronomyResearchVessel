"""把 flight-frames 导出的 PNG 序列整理成可评审的动图与对比图。

用法（在 `pre_dev_sky_lab` 下）：

    python tools/make_demo_assets.py

输入：`out/flight-<mode>-800/frame-%04d.png`（由 `flight-frames` 生成）
输出：
- `out/flight-<mode>-800.mp4`：整段飞行（800×450，10 fps，H.264）
- `out/flight-<mode>-800.gif`：同一段飞行的 GIF 预览（360×203，256 色）
- `out/flight-transition-compare.mp4` / `.gif`：physical / flash / cut 三列同步对照
- `out/flight-transition-compare.png`：换天窗口的静态联系表
- `out/flight-streaks-detail.png`：不同速度下的拖影细节裁切

脚本只做排版与缩放，不改变像素内容；帧本身由 Kotlin 渲染器确定性生成。
MP4 用 `imageio_ffmpeg` 自带的 ffmpeg 编码；GIF 用 Pillow 量化。
"""

from __future__ import annotations

import os
import subprocess
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "out"

MODES = ("physical", "flash", "cut")
FRAME_DIR = {mode: OUT / f"flight-{mode}-800" for mode in MODES}

# 换天发生在 t≈12.5 s（边界 55,000 ly，10 fps → 第 125 帧）。
TRANSITION_START = 105
TRANSITION_END = 150
TRANSITION_COLUMNS = (
    (120, "12.0s dome=0.32"),
    (123, "12.3s"),
    (125, "12.5s rise"),
    (126, "12.6s swap"),
    (127, "12.7s hold"),
    (129, "12.9s fall"),
    (132, "13.2s done"),
)

GIF_SIZE = (320, 180)
# H.264 要求宽高为偶数；225 是奇数会让 libx264 直接拒绝编码，所以取 202。
PANEL_SIZE = (360, 202)
LABEL_HEIGHT = 22
FRAME_MS = 100


def load_frame(mode: str, index: int) -> Image.Image:
    """读取某模式第 index 帧；缺失时抛错（宁可失败，不要静默产出半段动画）。"""
    path = FRAME_DIR[mode] / f"frame-{index:04d}.png"
    if not path.exists():
        raise FileNotFoundError(path)
    return Image.open(path).convert("RGB")


def font(size: int) -> ImageFont.ImageFont:
    """等宽字体；找不到时退回 Pillow 默认位图字体。"""
    for name in ("consola.ttf", "DejaVuSansMono.ttf", "arial.ttf"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    return ImageFont.load_default()


def save_gif(mode: str) -> Path:
    """整段飞行的 GIF 预览；每帧量化到 256 色，避免真彩色调色板把体积撑爆。"""
    frames = []
    index = 0
    while (FRAME_DIR[mode] / f"frame-{index:04d}.png").exists():
        image = load_frame(mode, index).resize(GIF_SIZE, Image.LANCZOS)
        frames.append(image.quantize(colors=256, method=Image.Quantize.MEDIANCUT))
        index += 1
    if not frames:
        raise RuntimeError(f"{mode} 没有任何帧")
    path = OUT / f"flight-{mode}-800.gif"
    frames[0].save(
        path,
        save_all=True,
        append_images=frames[1:],
        duration=FRAME_MS,
        loop=0,
        optimize=True,
        disposal=2,
    )
    return path


def ffmpeg_executable() -> str:
    """拿到 imageio_ffmpeg 自带的 ffmpeg；找不到就给出可执行的安装提示。"""
    try:
        import imageio_ffmpeg
    except ImportError as error:  # pragma: no cover - 环境问题，不是逻辑分支
        raise RuntimeError("缺少 imageio-ffmpeg：`pip install imageio-ffmpeg`") from error
    return imageio_ffmpeg.get_ffmpeg_exe()


def encode_mp4(frames: list[Image.Image], path: Path, fps: int) -> Path:
    """把 RGB 帧经 stdin 喂给 ffmpeg，编码成 H.264（yuv420p，浏览器可直接播）。

    `-crf 20` 在星点密集的画面上仍能保留暗部层次；再高会把暗星抹成块。
    """
    if not frames:
        raise RuntimeError(f"没有帧可编码：{path.name}")
    width, height = frames[0].size
    command = [
        ffmpeg_executable(),
        "-y",
        "-loglevel",
        "error",
        "-f",
        "rawvideo",
        "-pix_fmt",
        "rgb24",
        "-s",
        f"{width}x{height}",
        "-r",
        str(fps),
        "-i",
        "-",
        "-an",
        "-c:v",
        "libx264",
        "-preset",
        "medium",
        "-crf",
        "20",
        "-pix_fmt",
        "yuv420p",
        str(path),
    ]
    process = subprocess.Popen(command, stdin=subprocess.PIPE)
    assert process.stdin is not None
    for frame in frames:
        process.stdin.write(frame.tobytes())
    process.stdin.close()
    if process.wait() != 0:
        raise RuntimeError(f"ffmpeg 编码失败：{path.name}")
    return path


def save_gif_and_mp4(mode: str) -> tuple[Path, Path]:
    """同一段帧同时出 GIF 预览与 MP4；两者必须来自同一批帧，避免"图里和视频里不一样"。"""
    gif_frames = []
    mp4_frames = []
    index = 0
    while (FRAME_DIR[mode] / f"frame-{index:04d}.png").exists():
        full = load_frame(mode, index)
        mp4_frames.append(full)
        gif_frames.append(full.resize(GIF_SIZE, Image.LANCZOS))
        index += 1
    if not gif_frames:
        raise RuntimeError(f"{mode} 没有任何帧")
    gif_path = OUT / f"flight-{mode}-800.gif"
    quantized = [frame.quantize(colors=256, method=Image.Quantize.MEDIANCUT) for frame in gif_frames]
    quantized[0].save(
        gif_path,
        save_all=True,
        append_images=quantized[1:],
        duration=FRAME_MS,
        loop=0,
        optimize=True,
        disposal=2,
    )
    mp4_path = encode_mp4(mp4_frames, OUT / f"flight-{mode}-800.mp4", fps=10)
    return gif_path, mp4_path


def transition_gif() -> tuple[Path, Path]:
    """三列同步对照：同一时刻三种切换策略并排，换天那一秒的差异一眼可见。"""
    frames = []
    label_font = font(15)
    for index in range(TRANSITION_START, TRANSITION_END + 1):
        canvas = Image.new(
            "RGB",
            (PANEL_SIZE[0] * 3, PANEL_SIZE[1] + LABEL_HEIGHT),
            (8, 10, 14),
        )
        draw = ImageDraw.Draw(canvas)
        for column, mode in enumerate(MODES):
            panel = load_frame(mode, index).resize(PANEL_SIZE, Image.LANCZOS)
            x = column * PANEL_SIZE[0]
            canvas.paste(panel, (x, LABEL_HEIGHT))
            draw.text(
                (x + 6, 4),
                f"{mode}  t={index / 10:.1f}s",
                fill=(200, 216, 240),
                font=label_font,
            )
        frames.append(canvas)
    gif_path = OUT / "flight-transition-compare.gif"
    quantized = [frame.quantize(colors=256, method=Image.Quantize.MEDIANCUT) for frame in frames]
    quantized[0].save(
        gif_path,
        save_all=True,
        append_images=quantized[1:],
        duration=FRAME_MS,
        loop=0,
        optimize=True,
        disposal=2,
    )
    mp4_path = encode_mp4(frames, OUT / "flight-transition-compare.mp4", fps=10)
    return gif_path, mp4_path


def transition_sheet() -> Path:
    """换天窗口的静态联系表：三行（策略）× 七列（时刻）。"""
    cell = (320, 180)
    label_height = 18
    gap = 6
    width = len(TRANSITION_COLUMNS) * cell[0] + (len(TRANSITION_COLUMNS) + 1) * gap
    height = len(MODES) * (cell[1] + label_height) + (len(MODES) + 1) * gap
    sheet = Image.new("RGB", (width, height), (8, 10, 14))
    draw = ImageDraw.Draw(sheet)
    small = font(13)
    for row, mode in enumerate(MODES):
        y = gap + row * (cell[1] + label_height + gap)
        draw.text((gap, y), mode, fill=(226, 236, 255), font=small)
        for column, (index, caption) in enumerate(TRANSITION_COLUMNS):
            x = gap + column * (cell[0] + gap)
            panel = load_frame(mode, index).resize(cell, Image.LANCZOS)
            sheet.paste(panel, (x, y + label_height))
            draw.text((x + 3, y + cell[1] + label_height + 2), caption, fill=(160, 180, 205), font=small)
    path = OUT / "flight-transition-compare.png"
    sheet.save(path)
    return path


def streak_detail() -> Path:
    """把不同速度下的画面中心裁一块放大，专门看"星点 → 拖影"的变化。"""
    samples = ((10, "1.0s / 55 ly/s"), (40, "4.0s / 827 ly/s"), (100, "10.0s / 3750 ly/s"))
    crop = (200, 75, 600, 375)  # 中心 400×300
    scale = 2
    cell = ((crop[2] - crop[0]) * scale, (crop[3] - crop[1]) * scale)
    label_height = 24
    gap = 8
    width = len(samples) * cell[0] + (len(samples) + 1) * gap
    height = cell[1] + label_height + gap * 2
    sheet = Image.new("RGB", (width, height), (8, 10, 14))
    draw = ImageDraw.Draw(sheet)
    label_font = font(16)
    for column, (index, caption) in enumerate(samples):
        frame = load_frame("physical", index)
        detail = frame.crop(crop).resize(cell, Image.LANCZOS)
        x = gap + column * (cell[0] + gap)
        sheet.paste(detail, (x, gap))
        draw.text((x + 4, gap + cell[1] + 4), caption, fill=(200, 216, 240), font=label_font)
    path = OUT / "flight-streaks-detail.png"
    sheet.save(path)
    return path


def main() -> None:
    """依次产出四类素材；打印体积，便于判断能否直接贴进文档。"""
    OUT.mkdir(parents=True, exist_ok=True)
    for mode in MODES:
        for path in save_gif_and_mp4(mode):
            print(f"{path.name}: {os.path.getsize(path) / 1e6:.1f} MB")
    for path in transition_gif():
        print(f"{path.name}: {os.path.getsize(path) / 1e6:.1f} MB")
    for producer in (transition_sheet, streak_detail):
        path = producer()
        print(f"{path.name}: {os.path.getsize(path) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
