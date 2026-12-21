package com.spacetraveler.surface.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `cloud status` 的两项原始读数必须能把"为什么看不见云"分辨开（BUG-0226，2026-11-29）。
 *
 * ## 这条锁拦的是什么
 *
 * 修复前的读数是 `云量=0.00`，而"图层关了 / 覆盖度设成 0 / 天体没大气"三种原因都会得到它。
 * 现场看到云全没了，最自然的推断是着色器坏了，而真正的原因在另一条命令里（且
 * `cloud coverage off` 不会恢复图层）—— 本轮就为此白查了一轮材质有没有被打包。
 *
 * 所以判据不是"字串好看"，而是：**三种原因必须产生三个不同的字串**，
 * 且"关着"的那种必须自带恢复指令。
 */
class CloudStatusTextTest {

    /** 图层开着、用行星云量：最常见的正常态。 */
    @Test
    fun `图层开且用行星云量`() {
        assertEquals("图层=on 覆盖=行星", CloudStatusText.describe(layerVisible = true, coverageOverride = null))
    }

    /** 图层关着：必须把恢复指令印出来，不能只印 `off`。 */
    @Test
    fun `图层关着必须给出恢复指令`() {
        val text = CloudStatusText.describe(layerVisible = false, coverageOverride = null)
        assertTrue("关着时必须能被一眼认出：$text", text.contains("图层=off"))
        assertTrue("关着时必须带恢复指令：$text", text.contains("surface world cloud on"))
    }

    /** 覆盖度被正文改过：读数要看得出是哪一个值。 */
    @Test
    fun `覆盖度非空时印出数值`() {
        assertEquals("图层=on 覆盖=0.30", CloudStatusText.describe(layerVisible = true, coverageOverride = 0.30f))
    }

    /** 地表世界还没装配：读不到图层，不能假装是 `on` 或 `off`。 */
    @Test
    fun `读不到图层时印未知`() {
        assertEquals("图层=未知 覆盖=行星", CloudStatusText.describe(layerVisible = null, coverageOverride = null))
    }

    /**
     * 核心不变式：**三种"看不见云"的原因必须两两不同**。
     *
     * 这条如果退化成相等，BUG-0226 就会重现（现场只有一个 `云量=0.00` 可看）。
     */
    @Test
    fun `三种看不见云的原因读起来必须不同`() {
        val layerOff = CloudStatusText.describe(layerVisible = false, coverageOverride = null)
        val coverageZero = CloudStatusText.describe(layerVisible = true, coverageOverride = 0f)
        val normal = CloudStatusText.describe(layerVisible = true, coverageOverride = null)
        val three = setOf(layerOff, coverageZero, normal)
        assertEquals("三种情况必须产生三个不同字串，实际：$three", 3, three.size)
    }

    /** 覆盖度 0 与"用行星云量"不能长得一样（否则看不出是被谁压成 0 的）。 */
    @Test
    fun `覆盖度0与行星云量必须区分`() {
        val zero = CloudStatusText.describe(layerVisible = true, coverageOverride = 0f)
        val planet = CloudStatusText.describe(layerVisible = true, coverageOverride = null)
        assertTrue("$zero 与 $planet 不该相同", zero != planet)
        assertTrue("覆盖度 0 必须印出 0.00：$zero", zero.contains("0.00"))
    }
}
