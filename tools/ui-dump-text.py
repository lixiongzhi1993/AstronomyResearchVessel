"""把 uiautomator dump 里的可点节点与文本列出来（验证脚本用，不参与构建）。"""

import re
import sys

xml = open(sys.argv[1], encoding="utf-8").read()
for match in re.finditer(r"<node[^>]*>", xml):
    node = match.group(0)
    text = re.search(r'text="([^"]*)"', node)
    bounds = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    clickable = re.search(r'clickable="(\w+)"', node)
    if not (text and bounds):
        continue
    label = text.group(1).strip()
    if not label:
        continue
    left, top, right, bottom = (int(bounds.group(i)) for i in range(1, 5))
    center = ((left + right) // 2, (top + bottom) // 2)
    print(f"{label!r} bounds=({left},{top})-({right},{bottom}) center={center} clickable={clickable.group(1) if clickable else '?'}")
