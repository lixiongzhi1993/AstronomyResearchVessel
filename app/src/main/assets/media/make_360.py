"""生成 360 等距柱状测试片（自建、无第三方素材）：验证球面朝向、UV 接缝与整圈视野。

判读约定（与 `MediaImmersiveRig` 的 UV 定义一致）：
- u = 0.5 正对玩家前方（世界 -Z）；u = 0.0 / 1.0 是背后接缝。
- u = 0.25 是玩家左方（世界 -X）；u = 0.75 是右方（世界 +X）。
- v = 0 天顶，v = 0.5 赤道（地平线），v = 1 脚底。
"""

import sys

import imageio.v2 as imageio
import numpy as np
from PIL import Image, ImageDraw, ImageFont

WIDTH = 2048
HEIGHT = 1024
FPS = 24
SECONDS = 6
FRAMES = FPS * SECONDS


def base_frame() -> Image.Image:
    y = np.linspace(0.0, 1.0, HEIGHT, dtype=np.float32)[:, None]
    sky = np.array([24, 40, 78], dtype=np.float32)
    horizon = np.array([210, 150, 96], dtype=np.float32)
    ground = np.array([42, 34, 30], dtype=np.float32)
    top = sky[None, :] * (1.0 - y) + horizon[None, :] * y
    bottom = horizon[None, :] * (1.0 - y) + ground[None, :] * y
    blend = np.where(y < 0.5, 1.0, 0.0)
    rows = top * blend + bottom * (1.0 - blend)
    band = np.exp(-((y - 0.5) ** 2) / (2 * 0.004**2))
    rows = rows * (1.0 - 0.55 * band) + np.array([10, 10, 12]) * (0.55 * band)
    img = np.repeat(rows[:, None, :], WIDTH, axis=1).astype(np.uint8)
    return Image.fromarray(img, "RGB")


def draw_grid(img: Image.Image, shift_deg: float) -> Image.Image:
    draw = ImageDraw.Draw(img)
    font = ImageFont.load_default(size=64)
    small = ImageFont.load_default(size=40)
    for deg in range(-180, 181, 30):
        x = int((deg + 180 + shift_deg) % 360 / 360 * WIDTH)
        major = deg in (-180, 0, 180)
        draw.line(
            [(x, 0), (x, HEIGHT)],
            fill=(120, 220, 255) if major else (90, 130, 160),
            width=5 if major else 2,
        )
    for lat in (-60, -30, 0, 30, 60):
        y = int((90 - lat) / 180 * HEIGHT)
        draw.line(
            [(0, y), (WIDTH, y)],
            fill=(120, 220, 255) if lat == 0 else (90, 130, 160),
            width=5 if lat == 0 else 2,
        )
    for u, text in ((0.0, "BACK"), (0.25, "LEFT"), (0.5, "FRONT"), (0.75, "RIGHT")):
        x = int(u * WIDTH)
        for dx in (-WIDTH, 0, WIDTH):
            if text == "FRONT":
                draw.text((x + dx - 110, HEIGHT // 2 - 210), text, font=font, fill=(255, 255, 255))
            else:
                draw.text((x + dx - 90, HEIGHT // 2 - 200), text, font=small, fill=(235, 235, 235))
    draw.text((12, 12), "TOP", font=small, fill=(255, 255, 255))
    draw.text((12, HEIGHT - 56), "BOTTOM", font=small, fill=(255, 255, 255))
    return img


def draw_marker(img: Image.Image, phase: float) -> Image.Image:
    draw = ImageDraw.Draw(img)
    x = int((phase % 1.0) * WIDTH)
    y = HEIGHT // 2 + 60
    draw.ellipse([x - 26, y - 26, x + 26, y + 26], fill=(255, 40, 40))
    draw.rectangle([0, 0, int(phase * WIDTH), 14], fill=(255, 220, 60))
    return img


def main(path: str) -> None:
    base = base_frame()
    writer = imageio.get_writer(
        path,
        fps=FPS,
        codec="libx264",
        quality=7,
        macro_block_size=1,
        ffmpeg_params=["-pix_fmt", "yuv420p"],
    )
    for index in range(FRAMES):
        phase = index / FRAMES
        frame = draw_marker(draw_grid(base.copy(), shift_deg=phase * 20.0), phase)
        writer.append_data(np.asarray(frame))
    writer.close()
    print("written", path, FRAMES, "frames")


if __name__ == "__main__":
    main(sys.argv[1])
