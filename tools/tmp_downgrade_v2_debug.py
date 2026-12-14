# -*- coding: utf-8 -*-
"""临时脚本：把 PortholeEditorHost.kt 里的 V2 地形调试命令降级为「已废弃」提示。"""
import io

path = r"E:\pico\SpaceTraveler\app\src\main\java\com\spacetraveler\tablet\PortholeEditorHost.kt"
with io.open(path, encoding="utf-8") as f:
    lines = f.readlines()

# 行号（1-based）。替换 9685..9830 这一段（SetTerrainReliefDepth 到 TerrainStatus）。
# 先按内容定位，避免行号偏移。
start = None
end = None
for i, l in enumerate(lines):
    if "is DebugCommand.SetTerrainReliefDepth -> {" in l:
        start = i
    if "is DebugCommand.TerrainStatus -> {" in l:
        # TerrainStatus 块结束的 "            }" 之后再找下一个 "            is DebugCommand."
        for j in range(i, min(i + 30, len(lines))):
            if j > i and lines[j].strip().startswith("is DebugCommand."):
                end = j
                break
        break

assert start is not None and end is not None, "未找到调试命令块"

replacement = '''            is DebugCommand.SetTerrainReliefDepth ->
                "surface relief 倍率：随 V2 多阶段地形废弃（深度由 CDLOD 位置纯函数决定，不再有槽位端口可调）"
            is DebugCommand.SetTerrainDetailTextureMix ->
                "surface texture 权重：随 V2 多阶段地形废弃（CDLOD 单一树无细节贴图层）"
            is DebugCommand.SetTerrainDetailMacroStrength ->
                "surface macro 强度：随 V2 多阶段地形废弃（CDLOD 单一树无宏观贴图层）"
            is DebugCommand.SetShipLampGain ->
                String.format(
                    Locale.US,
                    "surface lamp 增益：CDLOD 用固定增益（ShipLamp.DEFAULT_GAIN=%.2f），调试覆盖随 V2 废弃",
                    ShipLamp.DEFAULT_GAIN,
                )
            is DebugCommand.SetTerrainPath ->
                "地形路径：随 V2 废弃（CDLOD 单一树只有一条路径，无 tiled/ring 之分）"
            is DebugCommand.SetTerrainEdgeBand ->
                "地形边界带：随 V2 废弃（CDLOD 无块边界，顶点 morph 无缝）"
            is DebugCommand.SetTerrainSeamStitch ->
                "地形接缝缝合：随 V2 废弃（CDLOD 顶点着色器 morph 消除接缝，无需 CPU 缝合）"
            DebugCommand.TerrainStatus ->
                "地形路径=CDLOD 单一树（V2 tiled/ring 已废弃）" +
                    (cdlodSurfaceRig?.let { "（读数：${it.describe()}）" } ?: "（还没有 CDLOD 地形）")
'''

new_lines = lines[:start] + [replacement] + lines[end:]
with io.open(path, "w", encoding="utf-8") as f:
    f.writelines(new_lines)

print("替换调试命令块：start=%d end=%d（1-based %d..%d），新文件 %d 行"
      % (start, end, start + 1, end, len(new_lines)))
