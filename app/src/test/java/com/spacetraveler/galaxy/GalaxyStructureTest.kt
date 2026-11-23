// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyStructureTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import com.spacetraveler.math.DeterministicRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 宏观结构（主旋臂之外）的生成规则自检。
 *
 * 这里不锁"某个环半径等于多少 kpc"（那会随美术调参变化），只锁四件结构关系：
 * 1. 有实测资料的星系，结构必须来自星表、且包含该星系最有名的特征；
 * 2. 没有资料的星系，结构必须随 seed 变化，并且同一种特征出现不同科学构造；
 * 3. 无旋臂形态不能长出臂刺；
 * 4. 环不能跑到盘外（`GalaxyParameters` 的不变式，这里从生成侧再验一次）。
 */
class GalaxyStructureTest {

    /** 用该形态自己的随机布局造一颗配方，便于只观察结构随机。 */
    private fun buildRandom(shape: GalaxyShape, seed: Long): GalaxyParameters {
        val random = DeterministicRandom(seed)
        val layout = GalaxyArmLayout.randomFor(shape, random)
        return GalaxyFactory.build(
            shape = shape,
            layout = layout,
            seed = seed,
            random = random,
        )
    }

    @Test
    fun `银河系的宏观结构来自实测而不是随机`() {
        val features = GalaxyParameters.milkyWay(seed = 7L).features
        val kinds = features.map { it.kind }.toSet()

        assertTrue("银河系应有花生状核球：$kinds", GalaxyFeatureKind.BOXY_BULGE in kinds)
        assertTrue("银河系应有猎户臂一类的臂刺：$kinds", GalaxyFeatureKind.ARM_BRANCH in kinds)
        assertTrue("银河系外盘应增厚：$kinds", GalaxyFeatureKind.DISK_FLARE in kinds)
        assertTrue(
            "银河系的结构必须全部标成实测：${features.map { it.source }}",
            features.all { it.source == GalaxyFeatureSource.CATALOGUE },
        )
        assertTrue(
            "应保留猎户臂的科学名：${features.map { it.variant }}",
            features.any { it.variant.contains("猎户臂") },
        )
    }

    @Test
    fun `近邻星系的特征与各自最著名的观测结构对应`() {
        fun featuresOf(id: String): List<GalaxyFeature> {
            val known = requireNotNull(GalaxyArmCatalog.known(id)) { "星表里没有 $id" }
            return GalaxyFactory.build(known, seed = 7L).features
        }

        assertTrue("M51 应有羽状臂刺", featuresOf("m51").any { it.kind == GalaxyFeatureKind.ARM_BRANCH })
        assertTrue("M51 应有 HII 链", featuresOf("m51").any { it.kind == GalaxyFeatureKind.HII_CHAIN })
        assertTrue("M101 应有强 m=1 不对称", featuresOf("m101").any { it.kind == GalaxyFeatureKind.LOPSIDEDNESS })
        assertTrue("M31 应有 10 kpc 环", featuresOf("m31").any { it.kind == GalaxyFeatureKind.INNER_RING })
        assertTrue("M104 应有内盘环 / 尘埃环", featuresOf("m104").any { it.kind == GalaxyFeatureKind.INNER_RING })
        assertTrue("M87 应有活动核", featuresOf("m87").any { it.kind == GalaxyFeatureKind.NUCLEAR_CLUSTER })
        assertTrue("半人马 A 应有壳层 / 潮汐尾", featuresOf("cena").any { it.kind == GalaxyFeatureKind.TIDAL_TAIL })
        assertTrue("M83 应有核环", featuresOf("m83").any { it.kind == GalaxyFeatureKind.NUCLEAR_RING })
    }

    @Test
    fun `所有近邻星系都能按星表结构构建`() {
        // 这条会拦下"环半径写到盘外"一类的不变式违反；比逐项看代码可靠。
        GalaxyArmCatalog.knownGalaxies.forEach { known ->
            val parameters = GalaxyFactory.build(known, seed = 7L)
            assertTrue("${known.id} 的盘半径必须为正", parameters.diskRadiusKpc > 0.0)
        }
    }

    @Test
    fun `同一 seed 的结构完全一致`() {
        val first = buildRandom(GalaxyShape.BARRED_SPIRAL, 42L).features
        val second = buildRandom(GalaxyShape.BARRED_SPIRAL, 42L).features
        assertEquals("同 seed 的结构必须逐条相同", first, second)
    }

    @Test
    fun `随机结构随 seed 变化并覆盖多种科学构造`() {
        val kinds = mutableSetOf<GalaxyFeatureKind>()
        val variants = mutableSetOf<String>()
        var withFeatures = 0
        var withoutFeatures = 0

        for (seed in 1L..400L) {
            val features = buildRandom(GalaxyShape.BARRED_SPIRAL, seed).features
            if (features.isEmpty()) withoutFeatures++ else withFeatures++
            features.forEach {
                kinds += it.kind
                variants += it.variant
            }
        }

        assertTrue("随机结构不能总是空：有 $withFeatures 个、没有 $withoutFeatures 个", withFeatures > 0)
        assertTrue("随机结构也不能每个星系都有：没有结构的只有 $withoutFeatures 个", withoutFeatures > 0)
        assertTrue("400 个 seed 至少覆盖 4 类结构，实际 $kinds", kinds.size >= 4)
        assertTrue("同一种结构应出现不同科学构造，实际 ${variants.size} 种：$variants", variants.size >= 8)

        val allFeatures = (1L..400L).flatMap { buildRandom(GalaxyShape.BARRED_SPIRAL, it).features }
        assertTrue("400 个 seed 应有结构可检查", allFeatures.isNotEmpty())
        assertTrue(
            "随机结构必须标成随机档，不能冒充实测",
            allFeatures.all { it.source == GalaxyFeatureSource.RANDOM },
        )
    }

    @Test
    fun `无旋臂的形态不会长出臂刺`() {
        listOf(GalaxyShape.ELLIPTICAL, GalaxyShape.LENTICULAR).forEach { shape ->
            for (seed in 1L..120L) {
                val features = buildRandom(shape, seed).features
                assertTrue(
                    "$shape seed=$seed 不应有臂分支：${features.map { it.kind }}",
                    features.none { it.kind == GalaxyFeatureKind.ARM_BRANCH },
                )
            }
        }
    }

    @Test
    fun `环与臂刺的半径都落在盘内`() {
        for (shape in GalaxyShape.values()) {
            for (seed in 1L..120L) {
                val parameters = buildRandom(shape, seed)
                parameters.features.filterIsInstance<RingFeature>().forEach { ring ->
                    assertTrue(
                        "$shape seed=$seed 的环半径 ${ring.radiusKpc} 超出盘 ${parameters.diskRadiusKpc}",
                        ring.radiusKpc <= parameters.diskRadiusKpc * 1.02,
                    )
                }
                parameters.features.filterIsInstance<ArmBranchFeature>().forEach { branch ->
                    assertTrue(
                        "$shape seed=$seed 的臂刺窗口越界：${branch.startRadiusKpc}–${branch.endRadiusKpc}",
                        branch.startRadiusKpc < branch.endRadiusKpc &&
                            branch.endRadiusKpc <= parameters.diskRadiusKpc * 1.05,
                    )
                }
            }
        }
    }
}
