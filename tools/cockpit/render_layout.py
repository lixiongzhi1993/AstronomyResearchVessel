"""把三件套摆在一起渲一张布局图，用来检查尺度与相对位置。

不是产品代码，只服务「这三个模型拼起来像不像一套飞行控制台」这一个判断：
- 中央仪表台放在原点，底面贴地（模型原点在几何中心，需要 +0.16 m）；
- 加速推杆在左前方（+Z 为左），缩放 0.60 并绕 Y 转 -90°，让推杆朝玩家（+X）伸出；
- 摇杆在右前方（-Z），保持 1:1。
相机从玩家一侧（+X）斜上方看。输出图只用于讨论布局，不当作画面验收。
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tripo3d"))
import render_preview as rp  # noqa: E402
import glb_io  # noqa: E402

ASSET_DIR = Path("app/src/main/assets/cockpit")

CONSOLE_NAME = "console.glb"
THROTTLE_NAME = "throttle.glb"
JOYSTICK_NAME = "joystick.glb"


def transform(triangles: list[dict], scale: float, yaw_degrees: float, translation: np.ndarray) -> None:
    """对一批三角形施加 缩放 → 绕 Y 旋转 → 平移（就地修改）。

    参数顺序刻意写死：先缩放再旋转不会把平移量也缩放，和场景里先建节点再摆位一致。
    """
    yaw = np.radians(yaw_degrees)
    rotation = np.array(
        [
            [np.cos(yaw), 0, np.sin(yaw)],
            [0, 1, 0],
            [-np.sin(yaw), 0, np.cos(yaw)],
        ]
    )
    for triangle in triangles:
        triangle["positions"] = (triangle["positions"] * scale) @ rotation.T + translation
        triangle["normals"] = triangle["normals"] @ rotation.T


def load(path: Path) -> list[dict]:
    doc, binary = glb_io.read_glb(path)
    return rp.gather_triangles(doc, binary)


def main() -> int:
    parser = argparse.ArgumentParser(description="三件套布局预览")
    parser.add_argument("output")
    parser.add_argument("--size", type=int, default=1200)
    parser.add_argument("--yaw", type=float, default=160.0)
    parser.add_argument("--pitch", type=float, default=24.0)
    parser.add_argument(
        "--assets",
        default=str(ASSET_DIR),
        help="三件套所在目录，默认 app/src/main/assets/cockpit（可指向旧版本目录做对比）",
    )
    args = parser.parse_args()

    asset_dir = Path(args.assets)
    console = load(asset_dir / CONSOLE_NAME)
    transform(console, 1.0, 0.0, np.array([0.0, 0.16, 0.0]))

    # 推杆：Tripo 产出的原始尺寸 1.000×0.611×0.818（宽轴在本地 X）。
    # 按 manifest 的 0.20 m 目标高度缩放 0.3274；绕 Y 转 +90° 让宽轴对齐 Z，
    # 与仪表台的 1.00 m 长边同向；摆在玩家（+X）右前方、台面高度。
    throttle_scale = 0.20 / 0.611
    throttle = load(asset_dir / THROTTLE_NAME)
    transform(throttle, throttle_scale, 90.0, np.array([0.38, 0.0, 0.42]))

    # 摇杆：原始 0.705×1.000×0.674，按 0.29 m 目标高度缩放 0.29；立在 +X 左前方。
    stick_scale = 0.29 / 1.0
    joystick = load(asset_dir / JOYSTICK_NAME)
    transform(joystick, stick_scale, 0.0, np.array([0.38, 0.0, -0.42]))

    triangles = console + throttle + joystick
    print(f"{len(triangles)} triangles")
    image = rp.render(triangles, args.size, args.yaw, args.pitch, 0.035)
    image.save(args.output)
    print(f"wrote {args.output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

