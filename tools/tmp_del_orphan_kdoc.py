# -*- coding: utf-8 -*-
"""临时脚本：删除删除字段后残留的孤立 KDoc 注释块。"""
import io

path = r"E:\pico\SpaceTraveler\app\src\main\java\com\spacetraveler\tablet\PortholeEditorHost.kt"
with io.open(path, encoding="utf-8") as f:
    lines = f.readlines()

# 每个孤立 KDoc 的标识字符串（在 KDoc 内部某一行出现）。
markers = [
    "`SURFACE-LAYERS` 取证读数",
    "T3 流式调度探针",
    "T3 真几何地形 rig",
    "地形自阴影（地平线图）的",
    "T3 地形 rig 当前绑定的天体",
    "T3 地形 rig 当前用的",
    "上一帧 T3 地形块",
    "起飞退层交接的起始时刻",
    "T3 地形 rig 上一次",
    "T3 地形帧计数",
]

to_delete = set()
for m in markers:
    # 找到包含标识的行
    hit = None
    for i, l in enumerate(lines):
        if m in l:
            hit = i
            break
    assert hit is not None, "未找到标识：%s" % m
    # 单行 KDoc `/** ... */`：这一行本身可能就是 KDoc
    # 往上找 `/**`（可能是本行，也可能在上面）
    start = hit
    while start >= 0 and "/**" not in lines[start]:
        start -= 1
    # 往下找 `*/`
    end = start
    while end < len(lines) and "*/" not in lines[end]:
        end += 1
    # 删除 start..end（含）
    for k in range(start, end + 1):
        to_delete.add(k)

new_lines = [l for i, l in enumerate(lines) if i not in to_delete]
with io.open(path, "w", encoding="utf-8") as f:
    f.writelines(new_lines)

print("删除孤立 KDoc %d 块，共删 %d 行，新文件 %d 行" % (len(markers), len(to_delete), len(new_lines)))
