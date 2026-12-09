"""把 CDP `Page.captureScreenshot` 的落盘响应解码成图，并缩到适合人眼审阅的宽度。

## 为什么需要它

`browser_take_screenshot` 拿到的是**合成层**快照：查看器所在的标签在后台时，
requestAnimationFrame 被节流，WebGL 内容更新了但浏览器没有重新合成，
于是截图会停在旧帧（2026-12-06 实测：改了材质、`readPixels` 已确认像素变成目标色，
工具截图仍是旧画面）。

`Page.captureScreenshot` 走 CDP 直取，拿到的是当前帧；但它返回的 base64 超过
25000 字符会被工具落盘成 JSON，所以要这一步解码。

## 用法

    python tools/asset/_tmp_decode_shot.py <cdp-response.json> [--width 1200]

输出固定写在 `tools/asset/out/crystal_instruments/<同名>.png`，
方便直接被对话里的图片预览读到。
"""

from __future__ import annotations

import argparse
import base64
import json
from pathlib import Path

from PIL import Image

OUT_DIR = Path(__file__).resolve().parents[1] / "asset/out/crystal_instruments"


def find_data(node: object) -> str | None:
    """在任意嵌套结构里找第一个长 base64 数据。

    两种形态都要认：
    - `Page.captureScreenshot` → `{"result": {"data": "<base64>"}}`（裸 base64）
    - `Runtime.evaluate` 返回 `snapshot()` → `{"result": {"value": "data:image/png;base64,..."}}`
    """
    if isinstance(node, dict):
        for key, value in node.items():
            if key in ("data", "value") and isinstance(value, str) and len(value) > 1000:
                if value.startswith("data:"):
                    return value.split(",", 1)[1]
                return value
            found = find_data(value)
            if found:
                return found
    if isinstance(node, list):
        for value in node:
            found = find_data(value)
            if found:
                return found
    return None


def main() -> int:
    parser = argparse.ArgumentParser(description="解码 CDP 截图响应或 dataURL")
    parser.add_argument("response", type=Path, help="cdp-response-*.json 或 dataURL 文本")
    parser.add_argument("--width", type=int, default=1200, help="输出宽度（像素）")
    parser.add_argument("--name", default="shot", help="输出文件名（不含扩展名）")
    parser.add_argument("--out-dir", type=Path, default=OUT_DIR,
                        help=f"输出目录（默认 {OUT_DIR.relative_to(Path(__file__).resolve().parents[2])}）")
    args = parser.parse_args()

    raw = args.response.read_text(encoding="utf-8").strip()
    encoded = None
    if raw.startswith("data:"):
        # 查看器 `snapshot()` 的返回值：`data:image/png;base64,....`
        encoded = raw.split(",", 1)[1]
    else:
        document = json.loads(raw)
        encoded = find_data(document)
    if not encoded:
        raise SystemExit(f"{args.response} 里没有 base64 图像数据")

    args.out_dir.mkdir(parents=True, exist_ok=True)
    raw_path = args.out_dir / f"{args.name}_raw.png"
    raw_path.write_bytes(base64.b64decode(encoded))

    image = Image.open(raw_path).convert("RGB")
    if image.width > args.width:
        height = round(image.height * args.width / image.width)
        image = image.resize((args.width, height), Image.LANCZOS)
    output_path = args.out_dir / f"{args.name}.png"
    image.save(output_path)
    print(f"[ok  ] {output_path}  {image.width}x{image.height}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
