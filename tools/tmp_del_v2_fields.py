# -*- coding: utf-8 -*-
"""临时脚本：删除 PortholeEditorHost.kt 里 V2 专属字段声明（含 KDoc）。"""
import io

path = r"E:\pico\SpaceTraveler\app\src\main\java\com\spacetraveler\tablet\PortholeEditorHost.kt"
with io.open(path, encoding="utf-8") as f:
    lines = f.readlines()

def find_kdoc_start(index, lines):
    """从声明行往上找 KDoc 的 /** 行；没有 KDoc 就回到声明行。"""
    j = index
    while j >= 0:
        if lines[j].strip() == "/**":
            return j
        # 遇到空行或上一段代码（非注释、非缩进继续）就停，返回声明行本身
        if lines[j].strip() == "" or (
            not lines[j].strip().startswith("*") and not lines[j].strip().startswith("/")
        ):
            return index
        j -= 1
    return index

# 用「字段名声明」定位（每个字段名唯一）。
decl_markers = [
    "private val terrainLayerProbe = TerrainLayerProbe()",
    "private var terrainStreamProbeScope: CoroutineScope? = null",
    "private var terrainSurfaceRigBuildScope: CoroutineScope? = null",
    "private var terrainSurfaceRigBodyLabel: String? = null",
    "private var terrainSurfaceRigPath: TerrainPath? = null",
    "private var terrainPublishedLastFrame: Boolean = false",
    "private var terrainSurfaceRigSunDirection: DoubleVec3? = null",
    "private var terrainDebugFrameCounter: Int = 0",
]
# terrainSurfaceRig 字段本体：单独处理（它后面紧跟 buildScope，一起删）
rig_field = "private var terrainSurfaceRig: TerrainSurfaceRig? = null"
# terrainExitHandoverActive getter 结束行
handover_active_end = "        get() = terrainExitHandoverSinceNanos != 0L"

# 找声明行下标
index = {}
for i, l in enumerate(lines):
    for m in decl_markers:
        if l.strip() == m:
            index[m] = i
    if l.strip() == rig_field:
        index[rig_field] = i

# terrainHorizon 的 terrainHorizonSource 函数结束：找 "private fun terrainHorizonSource(" 的定义，往下找 "    }"
horizon_fn_def = None
for i, l in enumerate(lines):
    if "private fun terrainHorizonSource(): HorizonShadowSource {" in l:
        horizon_fn_def = i
        break
assert horizon_fn_def is not None

# 找 terrainHorizonSource 函数的结束 "    }"
horizon_fn_end = None
for i in range(horizon_fn_def, len(lines)):
    if lines[i] == "    }\n":
        horizon_fn_end = i
        break
assert horizon_fn_end is not None

# 构造删除区间（1-based 列表）
ranges = []

def add_range_by_marker(marker, end_extra_lines=0):
    """删除 marker 声明（含 KDoc）到声明行结束（含后续空行）。"""
    decl_i = index[marker]
    start = find_kdoc_start(decl_i, lines)
    # 结束 = 声明行 + 后面的空行
    end = decl_i
    # 把紧随其后的空行一并删除（避免双空行）
    while end + 1 < len(lines) and lines[end + 1] == "\n":
        end += 1
    ranges.append((start, end))

# 1. terrainLayerProbe
add_range_by_marker("private val terrainLayerProbe = TerrainLayerProbe()")
# 2. terrainStreamProbe*：从 terrainStreamProbe 声明往上找 KDoc，到 terrainStreamProbeScope 结束
tsprobe_decl = None
for i, l in enumerate(lines):
    if l.strip() == "private var terrainStreamProbe: TerrainStreamProbe? = null":
        tsprobe_decl = i
        break
assert tsprobe_decl is not None
tsprobe_start = find_kdoc_start(tsprobe_decl, lines)
tsprobe_end = index["private var terrainStreamProbeScope: CoroutineScope? = null"]
while tsprobe_end + 1 < len(lines) and lines[tsprobe_end + 1] == "\n":
    tsprobe_end += 1
ranges.append((tsprobe_start, tsprobe_end))

# 3. terrainSurfaceRig + buildScope：从 rig 字段往上找 KDoc，到 buildScope 结束
rig_start = find_kdoc_start(index[rig_field], lines)
build_end = index["private var terrainSurfaceRigBuildScope: CoroutineScope? = null"]
while build_end + 1 < len(lines) and lines[build_end + 1] == "\n":
    build_end += 1
ranges.append((rig_start, build_end))

# 4. terrainHorizon 整段：terrainHorizonControls 声明往上找 KDoc，到 terrainHorizonSource 函数结束 + 空行
horizon_controls_decl = None
for i, l in enumerate(lines):
    if l.strip() == "private val terrainHorizonControls = HorizonShadowControls()":
        horizon_controls_decl = i
        break
assert horizon_controls_decl is not None
horizon_start = find_kdoc_start(horizon_controls_decl, lines)
horizon_end = horizon_fn_end
while horizon_end + 1 < len(lines) and lines[horizon_end + 1] == "\n":
    horizon_end += 1
ranges.append((horizon_start, horizon_end))

# 5. terrainSurfaceRigBodyLabel
add_range_by_marker("private var terrainSurfaceRigBodyLabel: String? = null")
# 6. terrainSurfaceRigPath
add_range_by_marker("private var terrainSurfaceRigPath: TerrainPath? = null")
# 7. terrainPublishedLastFrame
add_range_by_marker("private var terrainPublishedLastFrame: Boolean = false")

# 8. terrainExitHandoverSinceNanos + Active getter：从 SinceNanos 声明往上找 KDoc，到 getter 结束
since_decl = None
for i, l in enumerate(lines):
    if l.strip() == "private var terrainExitHandoverSinceNanos: Long = 0L":
        since_decl = i
        break
assert since_decl is not None
since_start = find_kdoc_start(since_decl, lines)
active_end = None
for i in range(since_decl, len(lines)):
    if lines[i].strip() == handover_active_end.strip():
        active_end = i
        break
assert active_end is not None
while active_end + 1 < len(lines) and lines[active_end + 1] == "\n":
    active_end += 1
ranges.append((since_start, active_end))

# 9. terrainSurfaceRigSunDirection
add_range_by_marker("private var terrainSurfaceRigSunDirection: DoubleVec3? = null")
# 10. terrainDebugFrameCounter
add_range_by_marker("private var terrainDebugFrameCounter: Int = 0")

# 排序 + 去重叠，从后往前删
ranges.sort()
# 检查重叠
for a, b in zip(ranges, ranges[1:]):
    if b[0] <= a[1]:
        raise AssertionError("删除区间重叠：%s 与 %s" % (a, b))

to_delete = set()
for s, e in ranges:
    for k in range(s, e + 1):
        to_delete.add(k)

new_lines = [l for i, l in enumerate(lines) if i not in to_delete]
with io.open(path, "w", encoding="utf-8") as f:
    f.writelines(new_lines)

print("删除字段区间 %d 个，共删 %d 行，新文件 %d 行" % (len(ranges), len(to_delete), len(new_lines)))
for s, e in ranges:
    print("  [%d..%d]" % (s + 1, e + 1))
