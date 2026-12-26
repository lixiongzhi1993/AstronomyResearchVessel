package com.spacetraveler.universe

import com.spacetraveler.universe.ProceduralSkyFallback
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 程序化天图"没绑上时该显示什么"的回归锁（缺口 #22 后半）。
 *
 * 最要紧的一条：**烘焙失败必须改黑底**，不许继续显示上一颗星系的天。
 * 这条一旦被改回"保留当前底图"，玩家到站后看到的是别处的天空，而日志一切正常
 * —— 只有对着星空看才发现，属于最难查的那类错误。
 */
class ProceduralSkyFallbackTest {

    @Test
    fun `烘好了就换成这张天图`() {
        assertEquals(
            ProceduralSkyFallback.Backdrop.SHOW_BAKED_SKY,
            ProceduralSkyFallback.backdropFor(ProceduralSkyFallback.BakeStatus.READY),
        )
    }

    @Test
    fun `还在烘时保留当前底图`() {
        // 还在烘是有界的（白光窗口 + 后台秒级），保留上一片天比"天空施工中"更好
        assertEquals(
            ProceduralSkyFallback.Backdrop.KEEP_PREVIOUS,
            ProceduralSkyFallback.backdropFor(ProceduralSkyFallback.BakeStatus.BAKING),
        )
    }

    @Test
    fun `烘焙失败必须改黑底而不是留着上一颗星系的天`() {
        assertEquals(
            ProceduralSkyFallback.Backdrop.BLACK_SKY,
            ProceduralSkyFallback.backdropFor(ProceduralSkyFallback.BakeStatus.FAILED),
        )
    }

    @Test
    fun `每个状态都有唯一做法且不含空值`() {
        val backdrops = ProceduralSkyFallback.BakeStatus.entries.map(ProceduralSkyFallback::backdropFor)
        assertEquals("三种阶段必须给出三种不同做法", 3, backdrops.toSet().size)
    }

    @Test
    fun `直切和折返只复用本星系的已绑天图`() {
        val first = GalaxySkyBakeOrder.entry("group/g1")
        val second = GalaxySkyBakeOrder.entry("group/g10")
        assertEquals(false, ProceduralSkyFallback.canReuse(null, first.galaxyId))
        assertEquals(true, ProceduralSkyFallback.canReuse(first.key, first.galaxyId))
        assertEquals(false, ProceduralSkyFallback.canReuse(first.key, second.galaxyId))
        assertEquals(false, ProceduralSkyFallback.canReuse(second.key, first.galaxyId))
        assertEquals(true, ProceduralSkyFallback.canReuse(second.key, second.galaxyId))
    }
}
