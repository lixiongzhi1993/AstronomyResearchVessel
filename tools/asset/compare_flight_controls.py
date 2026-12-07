"""把现役 Tripo 资产与程序化重建版并排渲成对照图（同一机位、同一取景口径）。

为什么要有这个脚本：程序化重建的验收标准是"贴合现役外观"，而这件事没有可断言的数字 ——
只能把两件放在同一张图里看。写成脚本而不是一次性命令，是为了下一版改完能原样重跑，
而不是"上次怎么拼的想不起来了"。

渲染复用 `tools/cockpit/render_preview.py` 的软光栅（它支持 GLB 内嵌贴图 + MR 贴图逐像素采样），
不另写一套 —— 两件用同一个渲染器才比得出差别。

用法：
    python tools/asset/compare_flight_controls.py
    python tools/asset/compare_flight_controls.py --out-dir tools/asset/out/flight_controls
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from PIL import Image, ImageDraw

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT_DIR = REPO_ROOT / "tools/asset/out/flight_controls"
LIVE_ASSET_DIR = REPO_ROOT / "app/src/main/assets/cockpit"

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "cockpit"))
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tripo3d"))

import glb_io  # noqa: E402
from render_preview import gather_triangles, render  # noqa: E402

# 两档机位：
# - "iso"（yaw 35 / pitch 20）看整体剪影，判断"是滑块还是直杆"最直观；
# - "front"（yaw 0 / pitch 6）从玩家正面看，判断握把的前后长度与甲板比例。
VIEWS = {
    "iso": (35.0, 20.0),
    "front": (0.0, 6.0),
}


def render_glb(path: Path, yaw: float, pitch: float, size: int) -> Image.Image:
    """用统一机位渲一张正交图；`render` 会按包围盒自动取景。"""
    doc, binary = glb_io.read_glb(path)
    triangles = gather_triangles(doc, binary)
    return render(triangles, size, yaw, pitch, 0.045)


def label(image: Image.Image, text: str, height: int = 34) -> Image.Image:
    """在图片顶部加一条标题带，避免拼图后分不清哪边是哪边。"""
    canvas = Image.new("RGB", (image.width, image.height + height), (232, 234, 238))
    canvas.paste(image, (0, height))
    ImageDraw.Draw(canvas).text((12, 10), text, fill=(40, 44, 50))
    return canvas


def build_comparison(live_path: Path, new_path: Path, title: str, out_path: Path, size: int) -> None:
    """一列一个视角：左 = 现役 Tripo，右 = 程序化重建。"""
    columns = []
    for view_name, (yaw, pitch) in VIEWS.items():
        live = label(render_glb(live_path, yaw, pitch, size), f"{title} · 现役 Tripo · {view_name}")
        new = label(render_glb(new_path, yaw, pitch, size), f"{title} · 重建 v3 · {view_name}")
        pair = Image.new("RGB", (live.width + new.width, live.height), (255, 255, 255))
        pair.paste(live, (0, 0))
        pair.paste(new, (live.width, 0))
        columns.append(pair)

    sheet = Image.new("RGB", (columns[0].width, sum(pair.height for pair in columns)), (255, 255, 255))
    offset = 0
    for pair in columns:
        sheet.paste(pair, (0, offset))
        offset += pair.height
    sheet.save(out_path)
    print(f"[ok  ] 对照图 {out_path}  ({sheet.width}×{sheet.height})")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="现役 Tripo 资产 vs 程序化重建版的对照图")
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    parser.add_argument("--version", type=int, default=3, help="重建版版本号（对应 flight_*_vN.glb）")
    parser.add_argument("--size", type=int, default=620)
    args = parser.parse_args(argv)

    pairs = (
        ("throttle", LIVE_ASSET_DIR / "throttle.glb", f"flight_throttle_v{args.version}.glb", "推力总距杆"),
        ("stick", LIVE_ASSET_DIR / "joystick.glb", f"flight_stick_v{args.version}.glb", "飞行摇杆"),
    )
    for role, live_path, new_name, title in pairs:
        new_path = args.out_dir / new_name
        if not new_path.exists():
            print(f"[skip] 缺少 {new_path}，先跑 build_flight_controls.py")
            continue
        build_comparison(live_path, new_path, title, args.out_dir / f"compare_{role}.png", args.size)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
