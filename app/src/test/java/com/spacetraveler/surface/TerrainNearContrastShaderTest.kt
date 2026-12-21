package com.spacetraveler.surface

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 近场材质（B1 / B2 / B3）的**结构性锁**。
 *
 * ## 为什么要锁结构
 *
 * 地形片元链路没有 Kotlin 副本（反照率细节全在 GLSL 里现算），所以能给的是
 * "改坏了会红"的结构判据。
 *
 * ## 2026-11-29 的两次修正，以及为什么最终回退
 *
 * 当天先怀疑"距离门没开"，把门改成像素足迹门（`1 − smoothstep(0.08, 0.30, footprintM)`），
 * 并追加 8 m 粗格降权、斑块 / 假遮蔽格宽收缩、1.5 m 脊沟砾石（B4）。A/B 读数**不支持**：
 * 近景带横向梯度 `0.72 → 0.25`（0.35×），均值只动 2.7 级 —— 画面从"豹纹"变成"更平"。
 *
 * 同一轮另两支探针互相矛盾（距离读 400–2000 m，足迹按窗面张角反推只对应 85–95 m），
 * 说明这些读数本身还不可信。因此 B4 全部回退（负责人 2026-11-29 拍板），
 * "凹凸"改由视差方案承担，见 `docs/plans/2026-11-29-nearfield-relief-techniques.md` §5 R1。
 *
 * 这些锁的目的不是"证明画面对了"，而是让**下一次改动不能悄悄走回头路**：
 * 足迹门、粗格降权、脊沟砾石若被重新引入，会先红一次，逼改动方拿读数说话。
 */
class TerrainNearContrastShaderTest {

    /** 着色器源文件（相对 `app/` 模块根，与 [TerrainMesoMaterialShaderTest] 同一约定）。 */
    private val shaderFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")

    /** 着色器源码；文件缺失直接失败（宁可构建红，也不要悄悄跳过）。 */
    private fun source(): String {
        assertTrue("着色器文件必须存在；若缺失，索引与结构锁都无意义", shaderFile.isFile)
        return shaderFile.readText()
    }

    /** 抽出全部 `const float TC_X = <字面量>;`。 */
    private fun constants(): Map<String, Double> =
        Regex("""const\s+float\s+(TC_[A-Z0-9_]+)\s*=\s*([-0-9.eE+]+)\s*;""")
            .findAll(source())
            .associate { match -> match.groupValues[1] to match.groupValues[2].toDouble() }

    /** 取一个 float 常量；缺失即失败。 */
    private fun constant(name: String): Double =
        constants()[name] ?: error("terrainChunk.glsl 里找不到常量 $name")

    /** 取一个 `const vec3` 常量（三个分量）。 */
    private fun vectorConstant(name: String): List<Double> {
        val match = Regex(
            """const\s+vec3\s+$name\s*=\s*vec3\(\s*([-0-9.eE+]+)\s*,\s*([-0-9.eE+]+)\s*,\s*([-0-9.eE+]+)\s*\)\s*;""",
        ).find(source()) ?: error("terrainChunk.glsl 里找不到 vec3 常量 $name")
        return match.groupValues.drop(1).map { it.toDouble() }
    }

    @Test
    fun `近场门必须按距离_足迹门不许悄悄回来`() {
        val text = source()
        assertTrue(
            "近场门必须由 distanceM 与两个距离常量算出来",
            Regex(
                """nearContrast\s*=\s*1\.0\s*-\s*smoothstep\(TC_NEAR_CONTRAST_START_M,\s*TC_NEAR_CONTRAST_FULL_M,\s*distanceM\)""",
            ).containsMatchIn(text),
        )
        // 2026-11-29 实测：足迹门把近景带横向梯度从 0.72 压到 0.25，负责人已拍板回退。
        assertTrue(
            "足迹门必须保持回退状态（`TC_NEAR_FOOTPRINT_*` 重新出现就意味着又一次未经验证的改动）",
            !Regex("""TC_NEAR_FOOTPRINT_FULL_M|TC_NEAR_FOOTPRINT_ZERO_M""").containsMatchIn(text),
        )
    }

    @Test
    fun `近场门区间必须落在已标定的30与120米`() {
        val start = constant("TC_NEAR_CONTRAST_START_M")
        val full = constant("TC_NEAR_CONTRAST_FULL_M")
        assertTrue("近场门必须单调递增：$start → $full", start < full)
        // 这两个值是 B1 标定过的：改动等于重新标定整条近景曲线，必须同时改本锁与计划文档。
        assertTrue("全额阈值必须仍是 30 m：$start", start == 30.0)
        assertTrue("归零阈值必须仍是 120 m：$full", full == 120.0)
    }

    @Test
    fun `近场增量必须走mix_远处读数逐位不变`() {
        val text = source()
        assertTrue(
            "斑块强度必须 `mix(远处旧值, 近处新值, nearContrast)`",
            text.contains("mix(TC_PATCH_STRENGTH, TC_PATCH_STRENGTH_NEAR"),
        )
        assertTrue(
            "颗粒强度必须 `mix(TC_GRAIN_STRENGTH, TC_GRAIN_STRENGTH_NEAR, ...)`",
            text.contains("mix(TC_GRAIN_STRENGTH, TC_GRAIN_STRENGTH_NEAR"),
        )
    }

    @Test
    fun `B4的粗格降权与格宽收缩必须已被移除`() {
        val text = source()
        assertTrue(
            "8 m 粗格的近场降权必须已回退（`TC_NEAR_COARSE_SCALE` 那个 mix 不许残留）",
            !text.contains("TC_NEAR_COARSE_SCALE"),
        )
        assertTrue(
            "2 m 细格的近场加权必须已回退（`TC_NEAR_FINE_GAIN` 不许残留）",
            !text.contains("TC_NEAR_FINE_GAIN"),
        )
        assertTrue(
            "斑块格宽必须回到常量 `TC_PATCH_CELL_M`，不许再按 nearContrast 插值",
            text.contains("fragPos / TC_PATCH_CELL_M") && !text.contains("TC_PATCH_CELL_NEAR_M"),
        )
        assertTrue(
            "假遮蔽格宽必须回到 `TC_DETAIL_CELL_COARSE_M`，不许再按 nearContrast 插值",
            text.contains("fragPos / TC_DETAIL_CELL_COARSE_M") && !text.contains("TC_MOUND_CELL_NEAR_M"),
        )
    }

    @Test
    fun `脊沟砾石层必须整层移除_不许留半截`() {
        val text = source()
        assertTrue("`TC_GRAVEL_*` 常量必须全部删除", !text.contains("TC_GRAVEL_"))
        assertTrue(
            "砾石块必须整段删除（残留的 `float gravel = tcRidgedAt(` 会编译通过但没有任何门控）",
            !Regex("""float\s+gravel\s*=\s*tcRidgedAt\(""").containsMatchIn(text),
        )
    }

    @Test
    fun `近场斑块掩码必须比远处窄`() {
        val low = constant("TC_PATCH_EDGE_NEAR_LOW")
        val high = constant("TC_PATCH_EDGE_NEAR_HIGH")
        assertTrue("近场掩码边沿必须单调：$low → $high", low < high)
        assertTrue(
            "近场边沿必须比远处的 (0.45 → 0.85 = 0.40) 更窄，否则读不出石头边界：${high - low}",
            high - low < 0.30,
        )
        assertTrue("近场掩码下限必须抬到 0.45 以上（要让高段成片）：$low", low > 0.45)
    }

    @Test
    fun `近场强度必须抬升但不越过噪点上限`() {
        val patchFar = constant("TC_PATCH_STRENGTH")
        val patchNear = constant("TC_PATCH_STRENGTH_NEAR")
        val grainFar = constant("TC_GRAIN_STRENGTH")
        val grainNear = constant("TC_GRAIN_STRENGTH_NEAR")
        // 2026-11-29 第一次试做把斑块抬到 0.28：近景带被整体压暗 9 级、梯度只涨 0.13，
        // 因为 6 m 格的边沿在脚边有 30–60 px —— 提强度只等于"大片变暗"。所以斑块**不许**承担近场对比度。
        assertTrue(
            "斑块近场强度必须仍 ≤ 0.14（提上去只会整片变暗，实测过）：$patchNear",
            patchNear <= 0.14,
        )
        assertTrue("斑块近场不能比远处弱（那会引入方向不明的暗带）：$patchNear", patchNear >= patchFar * 0.999)
        assertTrue("近场颗粒必须比远处强：$grainNear > $grainFar", grainNear > grainFar)
        assertTrue(
            "颗粒近场上限 0.75（1σ 0.223 ⇒ ±17%，再高是雪花噪点）：$grainNear",
            grainNear <= 0.75,
        )
    }

    @Test
    fun `脚边砾石必须换色相_不是只压暗`() {
        val tint = vectorConstant("TC_STONE_TINT")
        assertTrue(
            "冷灰必须是 R < G < B（暖沙是 R > G > B，两边才有色相差）：$tint",
            tint[0] < tint[1] && tint[1] < tint[2],
        )
        val desaturate = constant("TC_STONE_DESATURATE")
        assertTrue("去饱和必须在 0.4–0.8（1 = 全灰，会与沙地平涂撞色）：$desaturate", desaturate in 0.4..0.8)
        val darken = constant("TC_STONE_DARKEN")
        assertTrue(
            "压暗必须在 0.85–0.95（0.88 那次把近景带压暗 9 级）：$darken",
            darken in 0.85..0.95,
        )
    }

    @Test
    fun `石缝提亮必须与石头压暗对称_否则平均亮度会漂`() {
        val brighten = constant("TC_NEAR_SAND_BRIGHTEN")
        assertTrue("石缝提亮必须在 1.0–1.12：$brighten", brighten in 1.0..1.12)
        assertTrue(
            "石缝必须用**反转的** smoothstep（补集）盖住石头之外的地方",
            Regex(
                """gapMask\s*=[\s\S]{0,160}smoothstep\(TC_STONE_THRESHOLD_HIGH,\s*TC_STONE_THRESHOLD_LOW,\s*stone01\)""",
            ).containsMatchIn(source()),
        )
    }

    @Test
    fun `脚边砾石必须由近场门控_且阈值成颗`() {
        val text = source()
        val low = constant("TC_STONE_THRESHOLD_LOW")
        val high = constant("TC_STONE_THRESHOLD_HIGH")
        assertTrue("石头阈值必须单调：$low → $high", low < high)
        assertTrue(
            "石头边沿必须窄（0.56→0.64 那次实测边沿仍有 8 px）：${high - low}",
            high - low <= 0.05,
        )
        assertTrue(
            "砾石权重必须含 `nearContrast`（否则 120 m 外的 0.5 m 格也叠一层）",
            Regex("""stoneWeight\s*=\s*nearContrast""").containsMatchIn(text),
        )
    }

    @Test
    fun `风成沙纹必须落在可见像素带_不能细到亚像素`() {
        val cell = constant("TC_RIPPLE_CELL_M")
        // 2026-11-29 实测：5 cm/px 时 4 m 格占 80 px —— 能读出"脊线"；1.6 m 只占 32 px 且更易闪。
        assertTrue("风纹横向格宽必须在 3–6 m（亚像素会变成闪噪）：$cell", cell in 3.0..6.0)
        val stretch = constant("TC_RIPPLE_STRETCH")
        assertTrue("沿风拉伸必须在 1.5–4：$stretch", stretch in 1.5..4.0)
    }

    @Test
    fun `风成沙纹必须只乘反照率_不改法线`() {
        val text = source()
        assertTrue("风纹必须乘进反照率：albedo *= rippleMul", text.contains("albedo *= rippleMul"))
        val block = Regex("""if \(nearContrast > 0\.002 && rippleOctaveFade[\s\S]*?\n        \}""")
            .find(text)?.value ?: ""
        assertTrue("风纹块必须能被定位（结构改动后要同步这条锁）", block.isNotEmpty())
        assertTrue(
            "风纹块里不许出现法线赋值（掠射下法线扰动会被光照放大成条纹噪声）",
            !Regex("""\bn\s*=""").containsMatchIn(block),
        )
        assertTrue(
            "风纹权重必须含 `nearContrast`（远带读数要逐位不变）",
            Regex("""rippleWeight\s*=[\s\S]{0,120}nearContrast""").containsMatchIn(text),
        )
    }
}
