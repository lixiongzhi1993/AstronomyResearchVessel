package com.spacetraveler.interaction

import com.spacetraveler.avatar.HandSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抓握控制手仲裁的 JVM 锁（交接 §3.4「单手只能抓一件」）。
 *
 * 这些用例锁的是**仲裁顺序**，不是手感：双手同时握拳不许每帧换手，
 * 控制手仍然握着时不许被另一只手抢走，手消失时不许继续占着控制权。
 */
class HandOwnershipTest {

    @Test
    fun `两只手都不握拳时没有控制手`() {
        val result = resolveHandController(
            previous = null,
            rightFist = false,
            leftFist = false,
            rightUsable = true,
            leftUsable = true,
        )
        assertNull("没握拳就不该有控制手", result.controller)
        assertFalse(result.fistHeld)
        assertFalse(result.handoff)
    }

    @Test
    fun `只有左手握拳时控制手是左手`() {
        val result = resolveHandController(
            previous = null,
            rightFist = false,
            leftFist = true,
            rightUsable = true,
            leftUsable = true,
        )
        assertEquals(HandSide.LEFT, result.controller)
    }

    @Test
    fun `双手同时握拳时新手建立选右手`() {
        val result = resolveHandController(
            previous = null,
            rightFist = true,
            leftFist = true,
            rightUsable = true,
            leftUsable = true,
        )
        assertEquals("项目主手口径：右优先", HandSide.RIGHT, result.controller)
    }

    @Test
    fun `左手已经握着时右手也握拳不许抢走`() {
        val result = resolveHandController(
            previous = HandSide.LEFT,
            rightFist = true,
            leftFist = true,
            rightUsable = true,
            leftUsable = true,
        )
        assertEquals("控制手仍然握着就保持，否则双手每帧换手会抖", HandSide.LEFT, result.controller)
        assertFalse("保持不算接管", result.handoff)
    }

    @Test
    fun `控制手松开后另一只手握拳才接管并报 handoff`() {
        val result = resolveHandController(
            previous = HandSide.LEFT,
            rightFist = true,
            leftFist = false,
            rightUsable = true,
            leftUsable = true,
        )
        assertEquals(HandSide.RIGHT, result.controller)
        assertTrue("换手必须报一次接管（调用方复位跟随偏移）", result.handoff)
    }

    @Test
    fun `控制手失去手部数据时不能继续占着`() {
        val result = resolveHandController(
            previous = HandSide.RIGHT,
            // 去抖器可能还保持几帧拳：手没了就不能采信
            rightFist = true,
            leftFist = false,
            rightUsable = false,
            leftUsable = true,
        )
        assertNull("没有数据的手不能当控制手", result.controller)
    }

    @Test
    fun `没有数据的右手不参与仲裁即使它报握拳`() {
        val result = resolveHandController(
            previous = null,
            rightFist = true,
            leftFist = true,
            rightUsable = false,
            leftUsable = true,
        )
        assertEquals("右手缺数据时由左手接管", HandSide.LEFT, result.controller)
    }

    @Test
    fun `收回控制权不算接管`() {
        val result = resolveHandController(
            previous = null,
            rightFist = true,
            leftFist = false,
            rightUsable = true,
            leftUsable = true,
        )
        assertFalse("从无到有不叫换手", result.handoff)
        assertEquals("控制手=RIGHT（新建立）", result.reason)
    }
}
