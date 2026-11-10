"""把 GLB 内嵌的贴图导出成图片文件，方便用图像软件手工修。

为什么需要：本项目的 GLB 把 albedo 内嵌在 BIN 块里（`images[*].bufferView`），
手动处理贴图前必须先取出来；取出后还要能装回去，所以配套有 `replace_texture.py`。

用法：
    python tools/tripo3d/extract_texture.py <model.glb> <输出图片路径>
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

TOOL_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOL_DIR))

import glb_io  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="导出 GLB 内嵌贴图")
    parser.add_argument("glb", help="输入 GLB")
    parser.add_argument("output", help="输出图片路径（后缀要与内嵌格式一致，通常 .jpg）")
    parser.add_argument(
        "--index", type=int, default=0, help="第几张贴图（默认 0，albedo 通常是 0）"
    )
    args = parser.parse_args(argv)

    doc, binary = glb_io.read_glb(Path(args.glb).resolve())
    images = doc.get("images") or []
    if not images:
        raise SystemExit("这份 GLB 没有内嵌贴图")
    if args.index >= len(images):
        raise SystemExit(f"只有 {len(images)} 张贴图，取不到第 {args.index} 张")

    blob = glb_io.image_bytes(doc, binary, args.index)
    target = Path(args.output).resolve()
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(blob)

    mime = images[args.index].get("mimeType") or "未知"
    expected = {"image/jpeg": ".jpg", "image/png": ".png"}.get(mime)
    print(f"[ok  ] 贴图 {args.index}（{mime}，{len(blob) / 1024:.0f} KB）-> {target}")
    prim = glb_io.mesh_primitives(doc)[0]
    print(f"       顶点属性：{prim.get('attributes')}")
    if expected and target.suffix.lower() != expected:
        print(f"[warn] 内嵌格式是 {mime}，输出后缀却是 {target.suffix}：装回去时会按后缀推 MIME")
    return 0


if __name__ == "__main__":
    sys.exit(main())
