"""把 `adb shell uiautomator dump` 的结果读成「文本 → 屏幕坐标」。

为什么需要：空间层截图命中率低（KB C20），而 Compose 文本能被 uiautomator 完整读出
（KB C33）。要"点某个按钮"时，文本 + bounds 是唯一可靠的坐标来源。

用法：
    python tools/ui-texts.py .tmp-shots/ui.xml            # 列出全部文本与中心点
    python tools/ui-texts.py .tmp-shots/ui.xml 进入宇宙    # 只列包含关键词的
"""

import re
import sys

NODE = re.compile(r'<node[^>]*>')
TEXT = re.compile(r'text="([^"]*)"')
BOUNDS = re.compile(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')


def nodes(path: str):
    data = open(path, encoding="utf-8").read()
    seen = set()
    for raw in NODE.findall(data):
        text_match = TEXT.search(raw)
        bounds_match = BOUNDS.search(raw)
        if not text_match or not bounds_match:
            continue
        text = text_match.group(1)
        if not text.strip():
            continue
        left, top, right, bottom = (int(value) for value in bounds_match.groups())
        entry = (text, (left + right) // 2, (top + bottom) // 2, right - left, bottom - top)
        if entry in seen:
            continue
        seen.add(entry)
        yield entry


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    keyword = sys.argv[2] if len(sys.argv) > 2 else None
    for text, center_x, center_y, width, height in nodes(sys.argv[1]):
        if keyword and keyword not in text:
            continue
        print(f"{text!r:60s} 中心=({center_x},{center_y}) 尺寸={width}x{height}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
