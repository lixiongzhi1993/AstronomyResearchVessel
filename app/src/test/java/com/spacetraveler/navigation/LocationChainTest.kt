package com.spacetraveler.navigation

import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 驾驶台"所在层级"四级链条（星系团 / 星系 / 行星系 / 星体）的单测。
 *
 * ## 为什么这一层必须单测
 *
 * 链条的四种形态（四级齐全 / 缺 1 级 / 缺 2 级 / 全缺）里，**三种都带占位符 `-`**。
 * 靠人工看 HUD 验证"缺哪级该显示什么"几乎不可能（要真的飞到团外深空、团内虚空、
 * 星系内虚空各一次），而错一位（例如把 `-` 挤到中间）在界面上又不明显。
 */
class LocationChainTest {

    /** 名字表：只认识 id 里映射出的名字，其余返回 null（模拟"检索器查不到"）。 */
    private val names = mapOf("C1" to "Abell 3560", "G1" to "Abell 3560 G1", "S1" to "Abell 3560 G1-S3")

    private fun nameOf(id: String): String? = names[id]

    @Test
    fun `在行星系旁时四级齐全`() {
        val system: PlanetarySystem = PlanetarySystemGenerator.generate("S1")
        val chain = locationChainOf(WarpLocation("C1", "G1", "S1"), ::nameOf, system)
        assertEquals("Abell 3560", chain.clusterName)
        assertEquals("Abell 3560 G1", chain.galaxyName)
        assertEquals("Abell 3560 G1-S3", chain.planetarySystemName)
        assertEquals("恒星名 = 系统 id + A", "S1 A", chain.bodyName)
        assertTrue(chain.isComplete)
    }

    @Test
    fun `在星系内虚空时后两级是占位符`() {
        val chain = locationChainOf(WarpLocation(clusterId = "C1", galaxyId = "G1"), ::nameOf)
        assertEquals("Abell 3560 / Abell 3560 G1 / - / -", chain.readout)
        assertFalse(chain.isComplete)
    }

    @Test
    fun `在团内虚空时只有第一级`() {
        val chain = locationChainOf(WarpLocation(clusterId = "C1"), ::nameOf)
        assertEquals("Abell 3560 / - / - / -", chain.readout)
    }

    @Test
    fun `团外深空时四级全是占位符`() {
        assertEquals("- / - / - / -", locationChainOf(WarpLocation(), ::nameOf).readout)
        assertEquals("- / - / - / -", LocationChain.UNKNOWN.readout)
    }

    @Test
    fun `查不到名字的那一级显示占位符而不是 id`() {
        // 名字表里没有这个 id：不能把 id 泄漏到界面上
        val chain = locationChainOf(WarpLocation("C9", "G9"), ::nameOf)
        assertNull(chain.clusterName)
        assertNull(chain.galaxyName)
        assertEquals("- / - / - / -", chain.readout)
    }

    @Test
    fun `有系统 id 但没有名字时行星系这一级退回系统 id`() {
        val system = PlanetarySystemGenerator.generate("S7")
        val chain = locationChainOf(WarpLocation("C1", "G1", "S7"), ::nameOf, system)
        assertEquals("S7", chain.planetarySystemName)
        assertEquals("S7 A", chain.bodyName)
    }

    @Test
    fun `开局在银河系内时星系这一级有名字`() {
        // 银河系不在跃迁目标表里（它就是我们所在的那一个），星表反查必然查不到；
        // 组合根把 `HomeGalaxy.nameOf` 兜在检索器之后。少这一兜，开局唯一有值的格子是 `-`。
        val nameOf = { id: String -> names[id] ?: HomeGalaxy.nameOf(id) }
        assertEquals(
            "- / Milky Way / - / -",
            locationChainOf(WarpLocation(galaxyId = HomeGalaxy.ID), nameOf).readout,
        )
    }
}
