package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [telescopeBlockedReason] 的文案锁。
 *
 * 判据不是"字好看"，而是三条可断言的性质：
 * 1. 永远有话说（没墙 / 一面墙 / 多面墙都不返回空串）；
 * 2. 说了「太窄」这件事时，必须带上**最宽那一面**的数字（带错墙会误导玩家去挪舷窗）；
 * 3. 必须给下一步（挪舷窗 / 换房间），否则玩家只能干瞪眼。
 */
class TelescopeBlockedReasonTest {
    @Test
    fun `房间还没有墙时不提宽度`() {
        val reason = telescopeBlockedReason(emptyList())
        assertTrue("必须说明放不下的原因", reason.contains("放不下"))
        assertTrue("没有墙时要说先扫墙", reason.contains("扫"))
        assertFalse("没有墙就不该出现宽度数字", reason.contains("m 已被"))
    }

    @Test
    fun `只有四面小墙时带最宽那面的读数`() {
        val reason = telescopeBlockedReason(listOf(1.2f, 2.06f, 0.8f))
        assertTrue("必须报出放不下的原因", reason.contains("舷窗占满"))
        assertTrue("必须带上最宽墙的读数（2.06），说明「$reason」", reason.contains("2.06"))
        assertFalse("不许报最小那面（0.8）", reason.contains("0.80"))
        assertTrue("必须给下一步", reason.contains("挪开舷窗") || reason.contains("更大的房间"))
    }

    @Test
    fun `宽度保留两位小数`() {
        assertEquals(
            "望远镜放不下：最宽墙 3.00 m 已被舷窗占满 · 挪开舷窗或换更大的房间",
            telescopeBlockedReason(listOf(3f)),
        )
    }
}
