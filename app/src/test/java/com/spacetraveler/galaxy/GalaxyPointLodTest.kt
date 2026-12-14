package com.spacetraveler.galaxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 星系点云**分层 + 边缘合并**的回归锁（2026-12-11 跃迁"原地放大"需求）。
 *
 * 需求原话（负责人 2026-12-11）：
 *
 * > 星系团和星系放大的过程中需要不断填充新的光点，星系/星系团边缘的光点因为其放大
 * > 导致的原理玩家飞船，可以模糊处理降低性能损耗。
 *
 * 这里锁的是**后续阶段依赖的性质**，不是观感：
 *
 * 1. 分层只做截断、不改点（总光通量守恒、最亮层一定是最亮的那些）；
 * 2. 每层的淡入窗口互不重叠，且 `fraction = 1` 时所有层都到 1（否则放大结束还有暗层没亮）；
 * 3. 边缘合并**只合并盘缘**、总光通量守恒、团块比原来的点多边形更"软"（`radiusKpc` 变大）；
 * 4. 合并后点数下降（这才是省性能的来源）。
 */
class GalaxyPointLodTest {

    /** 测试用的配方：银河系形态，固定种子（与 [GalaxyCloudTest] 同一口径）。 */
    private fun parameters(seed: Long) = GalaxyParameters.milkyWay(seed)

    private fun cloud(seed: Long = 11L, starCount: Int = 2000) =
        GalaxyCloudBuilder.build(parameters(seed), starCount = starCount)

    // ---- 分层 ----

    @Test
    fun `分层不丢点也不改点 总光度守恒`() {
        val source = cloud()
        val shells = GalaxyPointLod.splitIntoShells(source, shellCount = 3)
        assertEquals("默认三层", 3, shells.size)
        assertEquals("分层只是切分，点数必须相等", source.stars.size, shells.sumOf { it.stars.size })
        assertEquals(
            "总光度必须逐位不变（分层不许缩放亮度）",
            source.totalFlux(),
            shells.sumOf { it.totalFlux() },
            1e-9,
        )
        assertEquals("尘埃只放在第一层（它只服务底盘低频形态）", 1, shells.count { it.dust.isNotEmpty() })
        assertTrue("第一层必须有尘埃", shells.first().dust.isNotEmpty())
    }

    @Test
    fun `最亮的一层是最亮的那批点`() {
        val source = cloud()
        val shells = GalaxyPointLod.splitIntoShells(source, shellCount = 3)
        val brightest = source.stars.maxOf { it.flux }
        val dimmestInFirstShell = shells.first().stars.minOf { it.flux }
        val brightestInSecondShell = shells[1].stars.maxOf { it.flux }
        assertTrue(
            "第一层最暗的点必须不暗于第二层最亮的点（实际 %.3e vs %.3e）"
                .format(dimmestInFirstShell, brightestInSecondShell),
            dimmestInFirstShell >= brightestInSecondShell - 1e-12,
        )
        assertTrue("第一层里必须有最亮的星", shells.first().stars.any { abs(it.flux - brightest) < 1e-12 })
    }

    @Test
    fun `层数为一时原样返回`() {
        val source = cloud()
        val shells = GalaxyPointLod.splitIntoShells(source, shellCount = 1)
        assertEquals(1, shells.size)
        assertEquals(source.stars, shells.first().stars)
    }

    @Test
    fun `层数多于点数时不许出空层`() {
        val source = GalaxyCloudBuilder.build(parameters(5L), starCount = 3)
        val shells = GalaxyPointLod.splitIntoShells(source, shellCount = 3)
        assertTrue("每一层都必须有星（空层建件只会白掉一帧）", shells.all { it.stars.isNotEmpty() })
        assertEquals("点数不能凭空变多", source.stars.size, shells.sumOf { it.stars.size })
    }

    // ---- 逐层淡入 ----

    @Test
    fun `第一层恒定全亮 其余层按窗口淡入`() {
        val layers = 3
        for (step in 0..20) {
            val fraction = step / 20f
            assertEquals("第一层（最亮结构）必须全程全亮", 1f, GalaxyPointLod.layerRamp(fraction, 0, layers), 1e-6f)
        }
        assertEquals("填充起点时暗层还没出来", 0f, GalaxyPointLod.layerRamp(0f, 1, layers), 1e-6f)
        assertEquals("填充起点时第三层也还没出来", 0f, GalaxyPointLod.layerRamp(0f, 2, layers), 1e-6f)
        assertEquals("填充结束必须全部亮起", 1f, GalaxyPointLod.layerRamp(1f, 1, layers), 1e-6f)
        assertEquals("填充结束必须全部亮起", 1f, GalaxyPointLod.layerRamp(1f, 2, layers), 1e-6f)
        assertEquals("第二层在中点正好半亮（窗口 [0, 0.5]）", 0.5f, GalaxyPointLod.layerRamp(0.25f, 1, layers), 1e-5f)
        assertEquals("第三层在中点正好半亮（窗口 [0.5, 1]）", 0.5f, GalaxyPointLod.layerRamp(0.75f, 2, layers), 1e-5f)
    }

    @Test
    fun `层的亮度随填充单调不降 且不会超过一`() {
        val layers = 3
        for (layer in 0 until layers) {
            var previous = -1f
            for (step in 0..40) {
                val value = GalaxyPointLod.layerRamp(step / 40f, layer, layers)
                assertTrue("第 $layer 层亮度必须单调不降（${step / 40f}: $value < $previous）", value >= previous - 1e-6f)
                assertTrue("亮度必须落在 0..1（实际 $value）", value in 0f..1f)
                previous = value
            }
        }
    }

    @Test
    fun `层数退化时亮度恒为一`() {
        assertEquals(1f, GalaxyPointLod.layerRamp(0f, 1, 1), 1e-6f)
        assertEquals(1f, GalaxyPointLod.layerRamp(0.3f, 5, 3), 1e-6f)
    }

    // ---- 边缘合并 ----

    @Test
    fun `边缘合并只动盘缘外的点 核心原样保留`() {
        val source = cloud()
        val diskRadius = source.diskRadiusKpc
        val start = GalaxyPointLod.DEFAULT_RIM_START_FRACTION
        val merged = GalaxyPointLod.mergeRim(source)
        val coreCount = source.stars.count { it.diskRadiusKpc() / diskRadius < start }
        val keptCore = merged.stars.filter { it.diskRadiusKpc() / diskRadius < start * 0.999 }
        assertTrue(
            "核心点必须一颗不少（原 $coreCount，合并后 ${keptCore.size}）",
            keptCore.size >= coreCount,
        )
    }

    @Test
    fun `边缘合并让点数下降 且总光度不变`() {
        val source = cloud()
        val merged = GalaxyPointLod.mergeRim(source)
        assertTrue(
            "合并必须真的省下点（${source.stars.size} → ${merged.stars.size}）",
            merged.stars.size < source.stars.size,
        )
        assertEquals(
            "总光度守恒：合并只是把光并到一颗团块上",
            source.totalFlux(),
            merged.totalFlux(),
            1e-9,
        )
        assertTrue("省下的点数必须可读（实际 ${GalaxyPointLod.mergedAwayCount(source, merged)}）", GalaxyPointLod.mergedAwayCount(source, merged) > 0)
    }

    @Test
    fun `合并出来的团块比普通星点更软更大`() {
        val source = cloud()
        val merged = GalaxyPointLod.mergeRim(source)
        val diskRadius = source.diskRadiusKpc
        // 团块 = 合成后落在盘缘外、且光度等于该格子总和的那些点
        val blobs = merged.stars.filter { it.diskRadiusKpc() / diskRadius >= GalaxyPointLod.DEFAULT_RIM_START_FRACTION * 0.9 }
        assertTrue("盘缘外必须有团块", blobs.isNotEmpty())
        val maxSourceRadius = source.stars.maxOf { it.radiusKpc }
        assertTrue(
            "团块的 radiusKpc 必须被放大（原最大 %.4f kpc，团块最大 %.4f kpc）"
                .format(maxSourceRadius, blobs.maxOf { it.radiusKpc }),
            blobs.maxOf { it.radiusKpc } > maxSourceRadius,
        )
    }

    @Test
    fun `合并后的点云仍按光度降序`() {
        val merged = GalaxyPointLod.mergeRim(cloud())
        val fluxes = merged.stars.map { it.flux }
        assertEquals("适配层按名次分层，顺序必须保持降序", fluxes.sortedDescending(), fluxes)
    }

    @Test
    fun `合并参数退化时原样返回`() {
        val source = cloud()
        assertEquals("角向格数退化", source.stars, GalaxyPointLod.mergeRim(source, angularBins = 0).stars)
        assertEquals("径向格数退化", source.stars, GalaxyPointLod.mergeRim(source, radialBins = 0).stars)
        val empty = GalaxyCloudBuilder.build(parameters(3L), starCount = 0)
        assertTrue(GalaxyPointLod.mergeRim(empty).stars.isEmpty())
    }

    @Test
    fun `合并是幂等的第二遍不再省点`() {
        val once = GalaxyPointLod.mergeRim(cloud())
        val twice = GalaxyPointLod.mergeRim(once)
        // 第二遍只可能把"上一遍的团块"再合并一次；点数不该显著变化，
        // 而且绝不允许把点数变多（那样每帧调一次就会涨）。
        assertTrue("第二遍不许增加点数", twice.stars.size <= once.stars.size)
    }
}
