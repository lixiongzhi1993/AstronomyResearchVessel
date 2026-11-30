"""Render material candidates in memory — no asset is written.

Why: the embedded metallic-roughness map turned out to be one-dimensional
(``metallic = a - b * roughness``, R^2 = 0.9998), so the only honest question is
"what would the model look like with a two-axis material". Answering it by
re-authoring three GLBs would commit to an approach the user has not approved
yet; answering it at render time costs nothing and keeps the assets untouched.

Three columns per row:
  1. 现状           —— 文件里的材质原样
  2. 调因子          —— roughnessFactor 0.65（唯一不改贴图能做的手段）
  3. 材质图重写      —— 金属度与粗糙度分离后「应该」的样子（仅内存演算）

Usage:
    python tools/cockpit/material_experiment.py tools/cockpit/out/material-candidates.png
"""

from __future__ import annotations

import argparse
import pathlib
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

OUT_DIR = pathlib.Path("tools/cockpit/out")
ASSETS = ["console", "throttle", "joystick"]
CELL = 430
GAP = 12
CAPTION = 22


def smoothstep(edge0: float, edge1: float, values: np.ndarray) -> np.ndarray:
    """标准 smoothstep：把 [edge0, edge1] 映射到 [0, 1]，用于「只有最亮的区域才算金属」。"""
    scaled = np.clip((values - edge0) / max(edge1 - edge0, 1e-6), 0.0, 1.0)
    return scaled * scaled * (3.0 - 2.0 * scaled)


def decouple(triangles: list[dict]) -> None:
    """把一维光泽信号展开成「金属度 + 粗糙度」两个独立轴（就地修改，不落盘）。

    原图里光泽越强金属度越高，导致橡胶握把和抛光金属共用一条曲线。这里做两件事：

    - 金属度只给「明显发亮」的区域：``smoothstep(0.35, 0.75, 1 - roughness)``，
      暗面与中调保持介质（金属度为 0），于是握把不会被当成金属；
    - 粗糙度整体压一档：``0.15 + 0.6 * roughness``，让金属析出高光，
      但保留原图的空间差异（哪块更粗糙仍然由原图决定）。
    """
    for triangle in triangles:
        gloss = 1.0 - triangle["roughness"]
        triangle["metallic"] = smoothstep(0.35, 0.75, gloss)
        triangle["roughness"] = np.clip(0.15 + 0.6 * triangle["roughness"], 0.06, 1.0)


def classify_by_albedo(triangles: list[dict]) -> None:
    """用基础色判断「这块是不是金属」，再把粗糙度单独给（就地修改，不落盘）。

    判据来自真实控制台的材质构成，而不是凑参数：

    - **中性色**（饱和度低）才有可能是金属；彩色喷漆面板不当金属；
    - **极暗**的像素是橡胶 / 缝隙 / 铭牌黑底，按介质 + 高粗糙处理；
    - 金属的粗糙度由原图光泽决定（原图的空间差异保留），但压低到金属该有的区间；
      介质的粗糙度略高，避免塑料反光比金属还亮。

    饱和度与明度都从逐顶点基础色取，因此每个 UV 岛内部仍会随贴图变化，
    不会退化成「整件一个常数」。
    """
    for triangle in triangles:
        color = np.asarray(triangle["colors"], dtype=np.float64)
        max_channel = color.max(axis=1)
        min_channel = color.min(axis=1)
        saturation = (max_channel - min_channel) / np.maximum(max_channel, 1e-6)
        value = max_channel

        neutral = 1.0 - np.clip(saturation / 0.18, 0.0, 1.0)
        bright_enough = smoothstep(0.06, 0.20, value)
        metal = neutral * bright_enough

        roughness = np.clip(triangle["roughness"], 0.06, 1.0)
        metal_roughness = np.clip(0.10 + 0.45 * roughness, 0.08, 0.55)
        dielectric_roughness = np.clip(0.30 + 0.70 * roughness, 0.25, 0.95)

        triangle["metallic"] = 0.90 * metal
        triangle["roughness"] = metal * metal_roughness + (1.0 - metal) * dielectric_roughness


def caption(draw: ImageDraw.ImageDraw, xy: tuple[int, int], text: str) -> None:
    """在图片上打一条带底色的说明文字。"""
    font = ImageFont.load_default()
    left, top = xy
    box = draw.textbbox((left, top), text, font=font)
    draw.rectangle((box[0] - 4, box[1] - 3, box[2] + 4, box[3] + 3), fill=(15, 17, 21))
    draw.text((left, top), text, font=font, fill=(235, 238, 242))


def main() -> int:
    """Assemble the candidate sheet."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output")
    args = parser.parse_args()

    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tripo3d"))
    import glb_io  # noqa: E402
    import render_preview as rp  # noqa: E402

    columns = [
        "1 现状（因子 1.0）",
        "2 调因子 roughness×0.65",
        "3 光泽轴展开（演算）",
        "4 按基础色分金属/介质（演算）",
    ]
    sheet = Image.new(
        "RGB",
        (GAP + len(columns) * (CELL + GAP), GAP + len(ASSETS) * (CELL + GAP + CAPTION)),
        (22, 25, 30),
    )
    draw = ImageDraw.Draw(sheet)

    for row, name in enumerate(ASSETS):
        doc, binary = glb_io.read_glb(pathlib.Path("app/src/main/assets/cockpit") / f"{name}.glb")
        top = GAP + row * (CELL + GAP + CAPTION)
        caption(draw, (GAP, top), name)

        # 第 1 列：原样
        triangles = rp.gather_triangles(doc, binary)
        sheet.paste(rp.render(triangles, CELL, 150.0, 18.0, 0.045), (GAP, top + CAPTION))

        # 第 2 列：只动 roughnessFactor（等价于 tune_material.py --roughness-factor 0.65）
        triangles = rp.gather_triangles(doc, binary)
        for triangle in triangles:
            triangle["roughness"] = np.clip(triangle["roughness"] * 0.65, 0.06, 1.0)
        sheet.paste(
            rp.render(triangles, CELL, 150.0, 18.0, 0.045), (GAP + CELL + GAP, top + CAPTION)
        )

        # 第 3 列：只沿原有光泽轴展开
        triangles = rp.gather_triangles(doc, binary)
        decouple(triangles)
        sheet.paste(
            rp.render(triangles, CELL, 150.0, 18.0, 0.045), (GAP + 2 * (CELL + GAP), top + CAPTION)
        )

        # 第 4 列：按基础色把金属与介质分开
        triangles = rp.gather_triangles(doc, binary)
        classify_by_albedo(triangles)
        sheet.paste(
            rp.render(triangles, CELL, 150.0, 18.0, 0.045), (GAP + 3 * (CELL + GAP), top + CAPTION)
        )

        for column, text in enumerate(columns):
            caption(draw, (GAP + column * (CELL + GAP), top + CAPTION + CELL - 15), text)

    sheet.save(args.output)
    print(f"wrote {args.output}  {sheet.size[0]}x{sheet.size[1]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
