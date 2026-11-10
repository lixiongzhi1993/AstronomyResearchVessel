package com.spacetraveler.window.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [skyLayerVisibility] 的行为锁：星点 / 晕圈 / 轻量星点的可见性（BUG-0051）。
 *
 * ## 与 `universe.SkyLayerVisibilityTest` 的分工
 *
 * 那个锁的是"星点层**几何**是否可见"（球半径 / 星等阈值，BUG-0002 的成因之二）；
 * 这里锁的是"某一**档位**下该不该可见"（世界内容档的分档口径）。
 * 两者同名不同事，所以本类改名为 `WorldContentTierVisibilityTest` 以免混淆。
 *
 * ## 锁的是什么
 *
 * 这三层的可见性过去由三处各写一半（降档函数、图层补建、虚空档开关），谁最后写谁赢，
 * 于是出现两类只在特定时序下才复现的坏画面：
 *
 * | 时序 | 旧结果 | 现在 |
 * | --- | --- | --- |
 * | 降档期间全量星点层才补建出来 | 永远留在全量可见（下一次档位没变就不会再写） | 补建后立刻收敛成"限额" |
 * | 从虚空档回来 | 全量星点与限额星点**同时**可见（同一颗星画两遍、亮度翻倍） | 严格按档只留一套 |
 *
 * 所以这里钉住的第一条不变式是：**两套星点永远不同时可见**。
 */
class WorldContentTierVisibilityTest {

    @Test
    fun `全质量档开全量星点与晕圈并关掉限额层`() {
        val visibility = skyLayerVisibility(WorldContentTier.FULL, lightStarPointsReady = true, starCatalogAllowed = true)
        assertTrue("全质量档必须有星点", visibility.fullStarPoints)
        assertTrue("全质量档必须开晕圈", visibility.starHalos)
        assertFalse("两套星点不能同时可见（同一颗星会画两遍）", visibility.lightStarPoints)
    }

    @Test
    fun `轻量档且限额层已就绪时切到限额星点并关晕圈`() {
        val visibility = skyLayerVisibility(WorldContentTier.LIGHT, lightStarPointsReady = true, starCatalogAllowed = true)
        assertFalse("降档后不能再画全量星点", visibility.fullStarPoints)
        assertFalse("降档必须关晕圈（覆盖面积是核心的 4–25 倍）", visibility.starHalos)
        assertTrue("限额星点必须接上，否则窗外一颗星都没有", visibility.lightStarPoints)
    }

    @Test
    fun `轻量档但限额层没建好时退回全量星点且只关晕圈`() {
        // 宁可少降，也不要在主线程现建一份网格（那是一次几百毫秒的卡顿）
        val visibility = skyLayerVisibility(WorldContentTier.LIGHT, lightStarPointsReady = false, starCatalogAllowed = true)
        assertTrue("限额层没就绪时必须继续用全量星点，不能黑屏", visibility.fullStarPoints)
        assertFalse("晕圈该关还是要关（不依赖限额层）", visibility.starHalos)
        assertFalse(visibility.lightStarPoints)
    }

    @Test
    fun `虚空档下三层全部不可见与档位无关`() {
        // 虚空档是"HYG 星表不该存在"：降档逻辑不能以任何理由把它们打开
        WorldContentTier.entries.forEach { tier ->
            listOf(true, false).forEach { ready ->
                val visibility = skyLayerVisibility(tier, lightStarPointsReady = ready, starCatalogAllowed = false)
                assertFalse("$tier / ready=$ready：全量星点不该可见", visibility.fullStarPoints)
                assertFalse("$tier / ready=$ready：晕圈不该可见", visibility.starHalos)
                assertFalse("$tier / ready=$ready：限额星点不该可见", visibility.lightStarPoints)
            }
        }
    }

    @Test
    fun `任何组合下两套星点都不同时可见`() {
        // 档位 × 就绪 × 允许 的**全组合**：这条不变式一旦破了就是"亮度翻倍 + 闪烁"
        WorldContentTier.entries.forEach { tier ->
            listOf(true, false).forEach { ready ->
                listOf(true, false).forEach { allowed ->
                    val visibility = skyLayerVisibility(tier, lightStarPointsReady = ready, starCatalogAllowed = allowed)
                    assertFalse(
                        "$tier / ready=$ready / allowed=$allowed：两套星点同时可见",
                        visibility.fullStarPoints && visibility.lightStarPoints,
                    )
                }
            }
        }
    }

    @Test
    fun `同一状态重复计算结果完全相同`() {
        // 幂等：补建 / 虚空档切换 / 档位切换都会重复调用，结果不能取决于"上次算过什么"
        val first = skyLayerVisibility(WorldContentTier.LIGHT, lightStarPointsReady = true, starCatalogAllowed = true)
        val second = skyLayerVisibility(WorldContentTier.LIGHT, lightStarPointsReady = true, starCatalogAllowed = true)
        assertEquals(first, second)
    }
}
