"""把手工改好的贴图装回 GLB（替换内嵌图片）。

配套 `extract_texture.py`：取出来改，再装回去。**只替换图片数据**，顶点、UV、材质因子
都不动，所以改完的贴图与原来的 UV 布局严格一致。

为什么不做「用 Blender 重新导出整个 GLB」：那会重排顶点、重算法线、可能拆点，
形体就悄悄变了。这里只换一个 bufferView 的字节，几何一个字节都不动。

替代入口：`tools/blender-glb/app.py` 的「仅贴图」导出模式走的是同一份实现
（`tools/tripo3d/glb_texture.py`），适合在 Blender 里直接画完就导出。

用法：
    python tools/tripo3d/replace_texture.py <输入.glb> <新贴图.png|jpg> <输出.glb>

注意：
- 输出不要覆盖输入（单文件格式，覆盖等于没有退路）
- 图片格式按魔数判定；Tripo 原图是 JPEG，改成 PNG 会更无损但更大
- 长宽比必须与原来一致，否则 UV 拉伸；尺寸可以改（例如 2048 → 1024 顺带压预算）
- 写出后会自动逐 accessor 校验几何未变（`glb_texture.verify_geometry_unchanged`）
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

TOOL_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOL_DIR))

import glb_texture  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="替换 GLB 内嵌贴图（几何不动）")
    parser.add_argument("glb", help="输入 GLB")
    parser.add_argument("texture", help="新贴图（.png / .jpg）")
    parser.add_argument("output", help="输出 GLB，不要与输入相同")
    parser.add_argument("--index", type=int, default=0, help="替换第几张（默认 0）")
    args = parser.parse_args(argv)

    try:
        report = glb_texture.patch_textures(
            args.glb,
            args.output,
            {args.index: Path(args.texture).read_bytes()},
        )
    except glb_texture.TexturePatchError as error:
        print(f"[fail] {error}")
        return 1

    print(f"[ok  ] {report.source.name} -> {report.output}")
    for line in report.lines(f"文件 {Path(args.texture).name}"):
        print(f"       {line}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
