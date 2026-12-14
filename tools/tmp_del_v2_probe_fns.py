# -*- coding: utf-8 -*-
"""临时脚本：删除 PortholeEditorHost.kt 里三个 V2 专属调试函数（terrainPinningLine / setTerrainHorizonLine / terrainHorizonLine）。"""
import io

path = r"E:\pico\SpaceTraveler\app\src\main\java\com\spacetraveler\tablet\PortholeEditorHost.kt"
with io.open(path, encoding="utf-8") as f:
    lines = f.readlines()

def find_kdoc_start(index, lines):
    """从函数定义行往上找 KDoc 的 /** 行。"""
    j = index
    while j >= 0 and lines[j].strip() != "/**":
        j -= 1
    return j

def find_fn_end(start, lines):
    """从函数体开始往下找缩进 4 空的 }（函数结束）。"""
    for i in range(start, len(lines)):
        if lines[i] == "    }\n":
            return i
    raise AssertionError("未找到函数结束")

# 定位三个函数定义行
pin_def = None
horizon_set_def = None
horizon_show_def = None
for i, l in enumerate(lines):
    if "private fun terrainPinningLine(" in l:
        pin_def = i
    if "private fun setTerrainHorizonLine(" in l:
        horizon_set_def = i
    if "private fun terrainHorizonLine(" in l:
        horizon_show_def = i

assert pin_def is not None, "未找到 terrainPinningLine"
assert horizon_set_def is not None, "未找到 setTerrainHorizonLine"
assert horizon_show_def is not None, "未找到 terrainHorizonLine"

# 三个函数是连续的：从 terrainPinningLine 的 KDoc 到 terrainHorizonLine 的结束
start = find_kdoc_start(pin_def, lines)
end = find_fn_end(horizon_show_def, lines)

new_lines = lines[:start] + lines[end + 1:]
with io.open(path, "w", encoding="utf-8") as f:
    f.writelines(new_lines)

print("删除三个 V2 调试函数：start=%d end=%d 删除 %d 行，新文件 %d 行"
      % (start, end, end - start + 1, len(new_lines)))
