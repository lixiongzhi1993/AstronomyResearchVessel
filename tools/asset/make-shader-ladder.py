#!/usr/bin/env python3
"""生成「着色器编译阶梯」的 GLSL 变体与宿主场景（只用于真机编译 / 帧时间实测）。

## 这个脚本解决什么问题

真机实测（BUG-0343 §9）证明：`uvec2` 手工模拟 64 位的次数决定 `libllvm-qgl.so`
的编译代价 —— 0 处 = 78 ms、45 处 = 40 639 ms、115 处 = `bad_alloc` + 运行时 SIGABRT。
要验证「32 位混洗能否把九段版压回可用区间」，必须先造出几份**只改哈希实现、
其它一切不变**的材质来量编译时间。

所以三个变体都从 `planetSurface.glsl` 机械派生，**不手改**：

| 变体 | 哈希 | 高度场八度 | 想回答 |
| --- | --- | --- | --- |
| `planetSurfaceL32Thin.glsl` | 32 位混洗 | 每段 3 层（共 27） | 32 位版的最小可编译单元是不是毫秒级 |
| `planetSurfaceL32Full.glsl` | 32 位混洗 | 原样（共 36） | **决定性问题**：九段版能否 <2 s |
| `planetSurfaceLUext.glsl` | 64 位 + `umulExtended` | 原样（共 36） | 若平台支持 ES 3.1，能否**保住现有地貌** |

## 硬约束：这些变体不是产品资源

- 32 位版的哈希**不等价**于 CPU `ValueNoise3.hash` ⇒ 高度场与碰撞不同源，
  违反 `landing-and-terrain.md` §5.5；只有真机探针可以用。
- 它们只挂在 `CompileLadderScene` 的三块 Plane 上，产品路径一律不引用。
- 生成物与脚本一起提交，`--check` 可校验「生成物与当前 `planetSurface.glsl` 一致」，
  避免源文件改了而变体停留在旧状态（那种情况下测出来的数字毫无意义）。

用法：
    python tools/asset/make-shader-ladder.py           # 重新生成
    python tools/asset/make-shader-ladder.py --check    # 只校验，不写盘
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
# 产品资产模块：`planetSurface.glsl` 与 `PlanetSurfaceScene.usda` 在这里（这两个是**产品**文件，
# 阶梯只是从它们派生，绝不能把它们也搬进阶梯模块）。
PRODUCT_ASSET_DIR = REPO_ROOT / "editor-asset" / "src" / "main" / "res3d" / "probe" / "Sources" / "Assets"
PRODUCT_SCENE_DIR = REPO_ROOT / "editor-asset" / "src" / "main" / "res3d" / "probe" / "Sources" / "Scenes"
# 阶梯模块（2026-12-10 拆出，只进 debug）：变体 GLSL 与阶梯场景都落在这里，
# 免得 14 份 20 万行副本跟着 release 出包。
ASSET_DIR = REPO_ROOT / "ladder-asset" / "src" / "main" / "res3d" / "ladder" / "Sources" / "Assets"
SCENE_DIR = REPO_ROOT / "ladder-asset" / "src" / "main" / "res3d" / "ladder" / "Sources" / "Scenes"
SOURCE_GLSL = PRODUCT_ASSET_DIR / "planetSurface.glsl"
SOURCE_SCENE = PRODUCT_SCENE_DIR / "PlanetSurfaceScene.usda"
LADDER_SCENE = SCENE_DIR / "CompileLadderScene.usda"

# 64 位哈希块的边界（起始注释行 → 下一节注释行之前）。两者都必须存在，否则源文件已改。
HASH_BLOCK_START = "// ─── 64 位（uvec2 高位在前）模拟"
HASH_BLOCK_END = "// smootherstep（CPU `ValueNoise3.smooth`）。"

# 九段高度场里的 `psSignedNoise(direction, <k>, <octaves>, <ridged>, …)` 调用数。
EXPECTED_BAND_CALLS = 9


# 第二处 64 位哈希：`psCellHash64`（worley 的三路 8 位抖动）。
# 它不在上面那一节里，但同样调用 `psSe64` / `psMul32` / `psShr` ——
# 32 位变体删掉那些助手之后它就成了未定义符号，必须在同一处一起换掉。
CELL_HASH64_OLD = """\
uvec2 psCellHash64(ivec3 cell, uvec2 seed)
{
    uvec2 h = psMul32(seed, 0x27D4EB2Fu);
    h = psXor64(h, psMul32(psSe64(cell.x), 0x9E3779B1u));
    h = psXor64(h, psMul32(psSe64(cell.y), 0x85EBCA77u));
    h = psXor64(h, psMul32(psSe64(cell.z), 0xC2B2AE3Du));
    h = psMul32(psXor64(h, psShr(h, 33u)), 0x7FEB352Du);
    h = psMul32(psXor64(h, psShr(h, 29u)), 0x846CA68Bu);
    return psXor64(h, psShr(h, 32u));
}
"""

CELL_HASH64_NEW = """\
uvec2 psCellHash64(ivec3 cell, uvec2 seed)
{
    // 32 位探针版：两次独立混洗拼出两字（worley 只读 3 个 8 位分量，32 位足够）。
    // 云团位置会与产品版不同 —— 本文件只用于编译 / ALU 探针。
    uint a = psHash32u(cell, seed);
    uint b = psHash32u(cell, psXor64(seed, uvec2(0x9E3779B9u, 0x85EBCA77u)));
    return uvec2(a, b);
}
"""


def _hash_block_32bit() -> str:
    """32 位混洗版哈希块：**只**替换实现，`psHash3` / `psCellHash64` 的签名与所有调用点保持不变。

    保持签名（`uvec2 seed`）是有意的：这样差异只有哈希本身，
    编译时间的对比不会被"改了多少行"污染。

    `psU64` / `psXor64` 保留：它们只拼种子常量，每次调用是两条按位运算，不是 64 位算术。

    混洗链的常数取自 `terrainChunk.glsl` 已在模拟器跑通的 `tcHashU32` 家族
    （KB 06 §4.0.4.4），不是新赌注。

    **不依赖 `uint(int)` 的右移语义**：Adreno 上 `uint(x)` 转换有过被忽略的记录
    （Khronos WebGL #2989），所以格号只参与乘法与异或 —— 这两者在补码下与有符号
    位型一致，转换是否生效都不影响结果。
    """
    return """\
// ─── 32 位混洗哈希（编译链路探针版，**与 CPU 不同源**）──────────────────────
//
// 这一节替换的是原来的 `uvec2` 64 位手工模拟。动机见
// `docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md` §2：
// 九段高度场每像素要 288 次哈希，每次 64 位哈希约 290 条指令
// （GLSL ES 没有 `umulExtended`，只能 16 位分块做 32×32→64），
// 合计约 8 万条/像素 —— 那是"整块 GPU 只算这一件事也不够"的量级。
//
// 每次哈希约 14 条指令（6 乘 + 3 移位异或 + 4 异或），比上面少约 20 倍。
//
// ⚠️ 取到的随机数与 CPU `ValueNoise3.hash` **不相等**：山的位置与碰撞高度场会分家。
// 所以本文件只服务于编译 / ALU 探针（`CompileLadderScene`），不得进产品路径。

// 无符号 32 位 → 64 位（高位补 0）。只用于拼种子常量，不是 64 位算术。
uvec2 psU64(uint v) { return uvec2(0u, v); }

// 64 位种子的两个 32 位半字按位异或（只是种子的折叠加固，无位级要求）。
uvec2 psXor64(uvec2 a, uvec2 b) { return uvec2(a.x ^ b.x, a.y ^ b.y); }

// 32 位混洗本体：返回原始 32 位值（`psCellHash64` 要拆三个 8 位抖动分量）。
uint psHash32u(ivec3 cell, uvec2 seed)
{
    uint h = seed.x * 0x9E3779B1u ^ seed.y * 0x85EBCA77u;
    h ^= uint(cell.x) * 0xC2B2AE3Du;
    h ^= uint(cell.y) * 0x27D4EB2Fu;
    h ^= uint(cell.z) * 0x165667B1u;
    h ^= h >> 15u;
    h *= 0x7FEB352Du;
    h ^= h >> 13u;
    h *= 0x846CA68Bu;
    h ^= h >> 16u;
    return h;
}

// 与 CPU 的 `ValueNoise3.hash` **不同源**的 32 位值噪声哈希（同 `tcHashU32` 家族常数）。
// 取 24 位：float32 的有效位就这么多，与 `tcHash01` 同一口径。
float psHash3(ivec3 cell, uvec2 seed)
{
    return float(psHash32u(cell, seed) & 0xFFFFFFu) / 16777216.0;
}

"""


def _hash_block_uext() -> str:
    """`umulExtended` 版哈希块：位级语义与现产品版**完全一致**，只把 32×32→64 换成一条指令。

    `umulExtended` 是 GLSL ES 3.10 的内置函数；MaterialX 自己的 int64 参考实现
    （`int64.glsl` 的 `umul64`）就是这种写法。若平台语言版本是 3.00，
    这份材质会在**解析期**失败（`loadFromAssetBundle` 返回 null），不会像 64 位手工模拟
    那样把 LLVM 编译器撑爆 —— 所以它排在阶梯最后、也是最"安全失败"的一档。
    """
    return """\
// ─── 64 位（uvec2 高位在前）模拟 · `umulExtended` 版 ──────────────────────
//
// 与现产品版 `planetSurface.glsl` 的差别**只有** `psMul32To64`：
// 原来把两个 32 位数各拆成高低 16 位做 4 次乘法 + 约 18 条移位/掩码/加法，
// 这里换成 GLSL ES 3.10 的 `umulExtended`（一条指令给出 64 位乘积的高低位）。
// 位级结果相同 ⇒ 若这条能通过，**地貌不必换实现**。
//
// 只用于编译探针；产品是否切过来取决于本变体的实测（见
// `docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md` §6 阶段 0 的 P4）。

// 有符号 32 位 → 64 位（符号扩展）。Kotlin 的 `Int * Long` 就是把 Int 符号扩展成 Long。
uvec2 psSe64(int v)
{
    uint lo = uint(v);
    uint hi = (v < 0) ? 0xFFFFFFFFu : 0u;
    return uvec2(hi, lo);
}

// 无符号 32 位 → 64 位（高位补 0）。
uvec2 psU64(uint v) { return uvec2(0u, v); }

uvec2 psXor64(uvec2 a, uvec2 b) { return uvec2(a.x ^ b.x, a.y ^ b.y); }

// 32×32 → 低 64 位乘积：高低位由 `umulExtended` 一次给出。
uvec2 psMul32To64(uint a, uint b)
{
    uint hi;
    uint lo;
    umulExtended(a, b, hi, lo);
    return uvec2(hi, lo);
}

// 64 位 × 32 位常量 → 低 64 位。
uvec2 psMul32(uvec2 a, uint c)
{
    return psMul32To64(a.y, c) + uvec2(a.x * c, 0u);
}

// 64 位逻辑右移（Kotlin 的 `ushr`）。
uvec2 psShr(uvec2 a, uint n)
{
    if (n == 0u) return a;
    if (n >= 64u) return uvec2(0u, 0u);
    if (n >= 32u)
    {
        return uvec2(0u, a.x >> (n - 32u));
    }
    return uvec2(a.x >> n, (a.y >> n) | (a.x << (32u - n)));
}

// 与 CPU 的 `ValueNoise3.hash` 逐位一致（与产品版同一个混洗链，只换了乘法原语）。
float psHash3(ivec3 cell, uvec2 seed)
{
    uvec2 h = psMul32(seed, 0x27D4EB2Fu);
    h = psXor64(h, psMul32(psSe64(cell.x), 0x9E3779B1u));
    h = psXor64(h, psMul32(psSe64(cell.y), 0x85EBCA77u));
    h = psXor64(h, psMul32(psSe64(cell.z), 0xC2B2AE3Du));

    h = psMul32(psXor64(h, psShr(h, 33u)), 0x7FEB352Du);
    h = psMul32(psXor64(h, psShr(h, 29u)), 0x846CA68Bu);
    h = psXor64(h, psShr(h, 32u));

    uvec2 shifted = psShr(h, 11u);
    return (float(shifted.x) * 4294967296.0 + float(shifted.y)) / 9007199254740992.0;
}

"""


def _replace_hash_block(text: str, replacement: str) -> str:
    """把整块 64 位哈希实现换成 `replacement`（含 `psHash3`）。"""
    start = text.find(HASH_BLOCK_START)
    if start < 0:
        raise SystemExit(f"源文件里找不到哈希块起始标记：{HASH_BLOCK_START}")
    end = text.find(HASH_BLOCK_END, start)
    if end < 0:
        raise SystemExit(f"源文件里找不到哈希块结束标记：{HASH_BLOCK_END}")
    return text[:start] + replacement + text[end:]


def _set_band_octaves(text: str, octaves: int) -> str:
    """把九段高度场每段的 fBm 层数统一改成 `octaves`。

    只匹配 `psSignedNoise(direction, PS_EARTH_RADIUS_M / <波长>, <层数>, …)`，
    也就是 `psHeightM` 里那 9 个调用；`psSignedNoise` 的**定义**与其它噪声不动。
    """
    pattern = re.compile(r"(psSignedNoise\(direction, PS_EARTH_RADIUS_M / [0-9.]+, )(\d+)(,)")

    hits = 0
    out_lines = []
    for line in text.splitlines(keepends=True):
        def substitute(match: re.Match[str]) -> str:
            nonlocal hits
            hits += 1
            return f"{match.group(1)}{octaves}{match.group(3)}"

        out_lines.append(pattern.sub(substitute, line))

    if hits != EXPECTED_BAND_CALLS:
        raise SystemExit(
            f"高度场调用点数量不符：期望 {EXPECTED_BAND_CALLS} 个，实际匹配 {hits} 个 —— "
            f"源文件结构已改，先更新本脚本"
        )
    return "".join(out_lines)


def _extract_plane_block(lines: list[str], plane_name: str) -> tuple[int, int]:
    """按花括号配对找出 `def Plane "<plane_name>"` 的整块行号区间（含首尾）。"""
    header = f'def Plane "{plane_name}" ('
    start = next((i for i, line in enumerate(lines) if header in line), -1)
    if start < 0:
        raise SystemExit(f"场景里找不到 {header}")

    depth = 0
    opened = False
    for index in range(start, len(lines)):
        depth += lines[index].count("{") - lines[index].count("}")
        # `.usda` 的 `def Plane "X" (` 与真正开块的 `{` 不在同一行（中间有 apiSchemas），
        # 所以要等深度第一次变正之后才开始找闭合。
        if depth > 0:
            opened = True
        elif opened and depth == 0:
            return start, index
    raise SystemExit(f"{header} 的花括号没有闭合")


def _make_32bit_variant(source: str) -> str:
    """32 位变体的两处替换：哈希块 + `psCellHash64`（后者在文件另一处，签名必须保留）。"""
    replaced = _replace_hash_block(source, _hash_block_32bit())
    if CELL_HASH64_OLD not in replaced:
        raise SystemExit(
            "找不到 `psCellHash64` 的原始实现 —— 源文件结构已改，先更新 "
            "CELL_HASH64_OLD（它与 32 位变体共用 `psHash32u`，漏改会编译不过）"
        )
    return replaced.replace(CELL_HASH64_OLD, CELL_HASH64_NEW)


# `planetSurface` 里种子算完、球面求交之前的锚点行：分区探针的早退代码插在它后面。
EARLY_RETURN_ANCHOR = "    uvec2 ridgeSeed = psXor64(seed, uvec2(0x7BC69F20u, 0x40046AA8u));"

SKELETON_EARLY_RETURN = """\
    // ─── 分区探针：骨架版（只保留种子推导，其余全部早退）─────────────────────
    // 目的：问一句"驱动到底编译了文件里的哪部分"。若这一版仍然 30 s+，
    // 说明耗时与"调用了什么"无关（整份文件都被编译）；若掉到毫秒级，
    // 说明开销在被调用的那棵调用树上，可以按分区继续切。
    colorOut = vec3(0.5);
    return;
"""

HEIGHT_ONLY_EARLY_RETURN = """\
    // ─── 分区探针：只有高度场（九段 fBm 全在，其余一切早退）─────────────────
    // 目的：把"程序化高度场"这一块从云 / 大气 / 地貌 / 着色链里单独拎出来量。
    {
        vec3 probeDir =
            normalize(quadCenterRel + fragPos.x * 2.0 * quadRight + fragPos.y * 2.0 * quadUp);
        float probeHeight =
            psHeightM(probeDir, footprintM, metersPerUnit, seaLevelM, amplitudeM,
                seed, ridgeSeed);
        colorOut = vec3(probeHeight * 0.5 + 0.5);
        return;
    }
"""


def _insert_early_return(source: str, early_return: str) -> str:
    """在 `planetSurface` 的种子行之后插入一段早退（分区探针用）。"""
    if EARLY_RETURN_ANCHOR not in source:
        raise SystemExit(f"找不到种子锚点行：{EARLY_RETURN_ANCHOR}")
    return source.replace(EARLY_RETURN_ANCHOR, EARLY_RETURN_ANCHOR + "\n" + early_return, 1)


# 求交段结束、调试档开始的锚点：这里 `camBody` / `rayBody` / `radius` 都已在作用域内，
# 可以"只调用一个子系统"做分区探针（`hitDirection` 还没算，探针拿 `rayBody` 顶替，
# 只为让那段代码可达，不参与语义判断）。
SINGLE_CALL_ANCHOR = "    // ─── 调试档 ───────────────────────────────────────────────────────────"

# 地形链（求交 → 高度 → 法线 → 反照率 → 受光）刚算完的那一行。
TERRAIN_DONE_ANCHOR = "    vec3 shaded = psShadeTerrain(albedo, normal, sunDirBody, hasAtmosphere);"

# 产品分支的最后一步：陆地 / 水面两条路都汇到这里上云。
FINAL_CLOUD_ANCHOR = "    shaded = psApplyCloudDecks("

CLOUDS_ONLY_EARLY_RETURN = """\
    // ─── 分区探针：只调云（体感最可疑的一档：`psApplyCloudDecks` 内有体积步进）───
    // 参数给常量，只为让整棵云调用树变得可达；读数只关心编译代价。
    colorOut = psApplyCloudDecks(
        vec3(0.5), camBody, rayBody, rayBody, radius, footprintM, cloudCoverage, sunDirBody,
        hazeColor, cloudSeed, cloudDeck, cloudDeckEdge.xy);
    return;
"""

HAZE_ONLY_EARLY_RETURN = """\
    // ─── 分区探针：只调临边大气（`psApplyLimbHaze` + `psLimbHaze`）──────────────
    colorOut = psApplyLimbHaze(
        vec3(0.5), psLimbHaze(clamp(dot(rayBody, rayBody), 0.0, 1.0)),
        rayBody, sunDirBody, hazeColor);
    return;
"""

TERRAIN_ONLY_EARLY_RETURN = """\
    colorOut = shaded;
    return;
"""

NO_CLOUD_EARLY_RETURN = """\
    // ─── 分区探针：全量减云（水面分支也走完，只把云与临边大气摘掉）─────────────
    colorOut = shaded;
    return;
"""

# 地形链里的两个中继点：法线算完 / 反照率算完。用它们把 1.2 s → 38 s 的跳变夹出来。
TERRAIN_NORMAL_ANCHOR = "    float heightRatio = height / max(amplitudeM, 1e-6);"

NORMAL_DONE_EARLY_RETURN = """\
    // ─── 分区探针：高度场 + 法线（含地貌、含 DEM 分支）就早退 ────────────────
    colorOut = normal * 0.5 + vec3(fract(height * 0.001) * 0.5);
    return;
"""

ALBEDO_DONE_EARLY_RETURN = """\
    // ─── 分区探针：再加反照率（`psBiome` + 色板 / 真实贴图 × 细节倍率）────────
    colorOut = albedo;
    return;
"""

# 法线链的三个成分：`psNormalAt`（程序化法线，内部 4× 高度场 + 4× 地貌）、
# `psDemNormalAt`（DEM 法线）、`psLfMeters`（地貌高度）。分开量，才知道是"某一个函数贵"
# 还是"同一个大树被内联成 4–5 份"才贵。
NORMAL_ONLY_EARLY_RETURN = """\
    // ─── 分区探针：只调 `psNormalAt`（内部 4× `psHeightM` + 4× `psLfMeters`）───
    colorOut = psNormalAt(
        rayBody, radius, footprintM, metersPerUnit, seaLevelM, amplitudeM, seed, ridgeSeed,
        landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune)
        * 0.5 + vec3(0.5);
    return;
"""

DEM_NORMAL_ONLY_EARLY_RETURN = """\
    // ─── 分区探针：只调 `psDemNormalAt`（DEM 四邻域）────────────────────────────
    colorOut = psDemNormalAt(
        rayBody, radius, footprintM, metersPerUnit, seed,
        probeDemNorth, probeDemSouth, probeDemEast, probeDemWest)
        * 0.5 + vec3(0.5);
    return;
"""

LANDFORM_ONLY_EARLY_RETURN = """\
    // ─── 分区探针：只调 `psLfMeters`（五类地貌，单次）───────────────────────────
    colorOut = vec3(fract(
        psLfMeters(rayBody, footprintM, radius, amplitudeM, seed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune)
        * 0.001));
    return;
"""


def _insert_at(source: str, anchor: str, snippet: str, *, after: bool) -> str:
    """在唯一锚点行之前 / 之后插入一段代码；锚点不唯一时直接报错，避免插错位置。"""
    hits = source.count(anchor)
    if hits != 1:
        raise SystemExit(f"锚点出现 {hits} 次（期望 1 次）：{anchor!r}")
    index = source.index(anchor)
    if not after:
        return source[:index] + snippet + source[index:]
    line_end = source.index("\n", index) + 1
    return source[:line_end] + snippet + source[line_end:]



def _ladder_scene(source_scene: str) -> str:
    """把产品材质块克隆成三份（每份只换名字、位置与 `sourceFile`）。"""
    lines = source_scene.splitlines(keepends=True)
    start, end = _extract_plane_block(lines, "PlanetSurface")
    block = "".join(lines[start : end + 1])

    header = """\
#usda 1.0
(
    customLayerData = {
        string Copyright = "SpaceTraveler 项目自建，无第三方来源"
        string RuntimeVersion = "Runtime V6.2.1.0.master.20260820"
        string Version = "Spatial Editor V6.2.0"
    }
    defaultPrim = "Root"
    metersPerUnit = 1
    upAxis = "Y"
)

// ─── 着色器编译阶梯（**只用于真机编译 / ALU 实测**，不进产品路径）────────────
//
// 五块 Plane 的节点图与产品 `PlanetSurfaceMaterial` **逐字相同**，只有
// `CustomFunction.inputs:sourceFile` 指向不同的 GLSL 变体（见
// `tools/asset/make-shader-ladder.py`）：
//
//   LadderSkeleton  ↔ planetSurfaceLSkeleton.glsl   只留种子，其余早退（分区基线）
//   LadderHeight    ↔ planetSurfaceLHeight.glsl     只留九段高度场
//   LadderTerrain   ↔ planetSurfaceLTerrain.glsl    地形链走完就早退（到受光为止）
//   LadderNormal    ↔ planetSurfaceLNormal.glsl     高度场 + 法线就早退
//   LadderAlbedo    ↔ planetSurfaceLAlbedo.glsl     再加反照率就早退
//   LadderNorm      ↔ planetSurfaceLNorm.glsl       只调 `psNormalAt`
//   LadderDemNorm   ↔ planetSurfaceLDemNorm.glsl    只调 `psDemNormalAt`
//   LadderLf        ↔ planetSurfaceLLf.glsl         只调 `psLfMeters`
//   LadderClouds    ↔ planetSurfaceLClouds.glsl     只调云调用树
//   LadderHaze      ↔ planetSurfaceLHaze.glsl       只调临边大气
//   LadderNoCloud   ↔ planetSurfaceLNoCloud.glsl    全量减云（水面分支也走完）
//   Ladder32Thin    ↔ planetSurfaceL32Thin.glsl     32 位哈希、每段 3 层
//   Ladder32Full    ↔ planetSurfaceL32Full.glsl     32 位哈希、九段原样
//   LadderUext      ↔ planetSurfaceLUext.glsl       64 位 + `umulExtended`（已判定不可用）
//
// 为什么必须克隆**整份**节点图而不是新建小材质：`CustomFunction` 的端口顺序
// 就是 GLSL 形参顺序，少一个端口整份材质会静默降级（KB 06 §4.0.4）。
// 要量"九段版本体"的编译代价，端口与节点图都必须与产品一致。
//
// 本场景由脚本生成，**不要手改**：改了就与 `planetSurface.glsl` 脱钩。
def Xform "Root"
{
    reorder nameChildren = ["LadderSkeleton", "LadderHeight", "LadderNorm", "LadderDemNorm", "LadderLf", "LadderNormal", "LadderAlbedo", "LadderTerrain", "LadderClouds", "LadderHaze", "LadderNoCloud", "Ladder32Thin", "Ladder32Full", "LadderUext"]

"""
    variants = [
        ("LadderSkeleton", "planetSurfaceLSkeleton.glsl", "(-13, 1.5, -6)"),
        ("LadderHeight", "planetSurfaceLHeight.glsl", "(-11, 1.5, -6)"),
        ("LadderNorm", "planetSurfaceLNorm.glsl", "(-9, 1.5, -6)"),
        ("LadderDemNorm", "planetSurfaceLDemNorm.glsl", "(-7, 1.5, -6)"),
        ("LadderLf", "planetSurfaceLLf.glsl", "(-5, 1.5, -6)"),
        ("LadderNormal", "planetSurfaceLNormal.glsl", "(-3, 1.5, -6)"),
        ("LadderAlbedo", "planetSurfaceLAlbedo.glsl", "(-1, 1.5, -6)"),
        ("LadderTerrain", "planetSurfaceLTerrain.glsl", "(1, 1.5, -6)"),
        ("LadderClouds", "planetSurfaceLClouds.glsl", "(3, 1.5, -6)"),
        ("LadderHaze", "planetSurfaceLHaze.glsl", "(5, 1.5, -6)"),
        ("LadderNoCloud", "planetSurfaceLNoCloud.glsl", "(7, 1.5, -6)"),
        ("Ladder32Thin", "planetSurfaceL32Thin.glsl", "(9, 1.5, -6)"),
        ("Ladder32Full", "planetSurfaceL32Full.glsl", "(11, 1.5, -6)"),
        ("LadderUext", "planetSurfaceLUext.glsl", "(13, 1.5, -6)"),
    ]

    body = []
    for name, glsl, translate in variants:
        cloned = block.replace("PlanetSurface", name)
        cloned = cloned.replace(
            "asset inputs:sourceFile = @../Assets/planetSurface.glsl@",
            f"asset inputs:sourceFile = @../Assets/{glsl}@",
        )
        cloned = cloned.replace(
            "float3 xformOp:translate = (0, 1.5, -2)",
            f"float3 xformOp:translate = {translate}",
        )
        if f"@../Assets/{glsl}@" not in cloned:
            raise SystemExit(f"克隆 {name} 时 sourceFile 没换成功")
        body.append(cloned)

    return header + "\n".join(body) + "}\n"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="只校验生成物是否最新，不写盘")
    args = parser.parse_args()

    source = SOURCE_GLSL.read_text(encoding="utf-8")
    scene_source = SOURCE_SCENE.read_text(encoding="utf-8")

    outputs: dict[Path, str] = {}
    variant_32bit = _make_32bit_variant(source)
    outputs[ASSET_DIR / "planetSurfaceL32Thin.glsl"] = _set_band_octaves(variant_32bit, 3)
    outputs[ASSET_DIR / "planetSurfaceL32Full.glsl"] = variant_32bit
    outputs[ASSET_DIR / "planetSurfaceLUext.glsl"] = _replace_hash_block(source, _hash_block_uext())
    outputs[ASSET_DIR / "planetSurfaceLSkeleton.glsl"] = _insert_early_return(source, SKELETON_EARLY_RETURN)
    outputs[ASSET_DIR / "planetSurfaceLHeight.glsl"] = _insert_early_return(
        variant_32bit, HEIGHT_ONLY_EARLY_RETURN
    )
    outputs[ASSET_DIR / "planetSurfaceLTerrain.glsl"] = _insert_at(
        variant_32bit, TERRAIN_DONE_ANCHOR, TERRAIN_ONLY_EARLY_RETURN, after=True
    )
    outputs[ASSET_DIR / "planetSurfaceLNormal.glsl"] = _insert_at(
        variant_32bit, TERRAIN_NORMAL_ANCHOR, NORMAL_DONE_EARLY_RETURN, after=False
    )
    outputs[ASSET_DIR / "planetSurfaceLAlbedo.glsl"] = _insert_at(
        variant_32bit, TERRAIN_DONE_ANCHOR, ALBEDO_DONE_EARLY_RETURN, after=False
    )
    outputs[ASSET_DIR / "planetSurfaceLClouds.glsl"] = _insert_at(
        variant_32bit, SINGLE_CALL_ANCHOR, CLOUDS_ONLY_EARLY_RETURN, after=False
    )
    outputs[ASSET_DIR / "planetSurfaceLHaze.glsl"] = _insert_at(
        variant_32bit, SINGLE_CALL_ANCHOR, HAZE_ONLY_EARLY_RETURN, after=False
    )
    outputs[ASSET_DIR / "planetSurfaceLNoCloud.glsl"] = _insert_at(
        variant_32bit, FINAL_CLOUD_ANCHOR, NO_CLOUD_EARLY_RETURN, after=False
    )
    outputs[ASSET_DIR / "planetSurfaceLNorm.glsl"] = _insert_at(
        variant_32bit, SINGLE_CALL_ANCHOR, NORMAL_ONLY_EARLY_RETURN, after=False
    )
    outputs[ASSET_DIR / "planetSurfaceLDemNorm.glsl"] = _insert_at(
        variant_32bit, SINGLE_CALL_ANCHOR, DEM_NORMAL_ONLY_EARLY_RETURN, after=False
    )
    outputs[ASSET_DIR / "planetSurfaceLLf.glsl"] = _insert_at(
        variant_32bit, SINGLE_CALL_ANCHOR, LANDFORM_ONLY_EARLY_RETURN, after=False
    )
    outputs[LADDER_SCENE] = _ladder_scene(scene_source)

    stale = []
    for path, content in outputs.items():
        current = path.read_text(encoding="utf-8") if path.exists() else None
        if current != content:
            stale.append(path)
        if not args.check:
            path.write_text(content, encoding="utf-8")

    if args.check and stale:
        for path in stale:
            print(f"过期：{path.relative_to(REPO_ROOT)}")
        print("重新生成：python tools/asset/make-shader-ladder.py")
        return 1

    for path in outputs:
        size = outputs[path].count("\n")
        print(f"{'校验通过' if args.check else '已写入'}：{path.relative_to(REPO_ROOT)}  {size} 行")
    return 0


if __name__ == "__main__":
    sys.exit(main())
