# -*- coding: utf-8 -*-
"""临时脚本：删除 PortholeEditorHost.kt 里 terrainRigOrCreate 死函数。"""
import io

path = r"E:\pico\SpaceTraveler\app\src\main\java\com\spacetraveler\tablet\PortholeEditorHost.kt"
with io.open(path, encoding="utf-8") as f:
    lines = f.readlines()

start = None
for i, l in enumerate(lines):
    if l.strip() == "private fun terrainRigOrCreate(space: PortholeSpace): TerrainSurfaceRig? {":
        # 往上找 KDoc 的 /**
        j = i
        while j >= 0 and lines[j].strip() != "/**":
            j -= 1
        start = j
        break
assert start is not None, "未找到 terrainRigOrCreate"

# 往下找函数结束的 "    }"（缩进 4 空的 }）
end = None
for i in range(start, len(lines)):
    if lines[i] == "    }\n":
        end = i
        break
assert end is not None, "未找到 terrainRigOrCreate 结束"

# 删除 start..end（含），保留其后的空行
new_lines = lines[:start] + lines[end + 1:]
with io.open(path, "w", encoding="utf-8") as f:
    f.writelines(new_lines)

print("删除 terrainRigOrCreate：start=%d end=%d 删除 %d 行，新文件 %d 行"
      % (start, end, end - start + 1, len(new_lines)))
