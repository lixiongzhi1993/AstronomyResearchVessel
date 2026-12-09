package com.spacetraveler.cockpit

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 摇杆三种操作模式与"两路输入 → 飞行通道"的唯一换算（用户 2026-12-09 需求第 3 条）。
 *
 * 判据：
 *
 * 1. 点一次切一次：转向 → 滚转 → 横移 → 转向（永远回到默认）；
 * 2. 转向模式：前后 = 俯仰、左右 = 偏航，滚转与平移通道必须为 0；
 * 3. 滚转模式：前后仍是俯仰（与转向模式相同）、左右变成滚转 —— 两个轴**同时生效**（斜推是组合动作）；
 * 4. 横移模式：**前推 = 垂直向下**（+pitch 是回拉 = 向上），左右 = 水平平移，姿态通道必须为 0。
 */
class CockpitStickModeTest {

    @Test
    fun `点一次切一次并回到转向模式`() {
        assertEquals(CockpitStickMode.ROLL, CockpitStickMode.TURN.next())
        assertEquals(CockpitStickMode.STRAFE, CockpitStickMode.ROLL.next())
        assertEquals(CockpitStickMode.TURN, CockpitStickMode.STRAFE.next())
        assertEquals("默认必须是转向模式", "转向模式", CockpitStickMode.TURN.labelZh)
    }

    @Test
    fun `转向模式接俯仰与偏航`() {
        val channels = CockpitStickMapping.channels(CockpitStickMode.TURN, pitchInput = 0.8f, lateralInput = -0.5f)
        assertEquals(0.8f, channels.pitch, 1e-6f)
        assertEquals(-0.5f, channels.yaw, 1e-6f)
        assertEquals("转向模式不滚转", 0f, channels.roll, 1e-6f)
        assertEquals("转向模式不平移", 0f, channels.strafeRight, 1e-6f)
        assertEquals("转向模式不平移", 0f, channels.strafeUp, 1e-6f)
    }

    @Test
    fun `滚转模式的前后仍是俯仰左右变成滚转`() {
        val channels = CockpitStickMapping.channels(CockpitStickMode.ROLL, pitchInput = 0.8f, lateralInput = -0.5f)
        assertEquals("回拉仍然抬头（与转向模式一致）", 0.8f, channels.pitch, 1e-6f)
        assertEquals("左推变成左滚", -0.5f, channels.roll, 1e-6f)
        assertEquals("滚转模式没有偏航", 0f, channels.yaw, 1e-6f)
        assertEquals("滚转模式不平移", 0f, channels.strafeRight, 1e-6f)
        assertEquals("滚转模式不平移", 0f, channels.strafeUp, 1e-6f)
    }

    @Test
    fun `滚转模式下斜推是俯仰与滚转的组合动作`() {
        // 斜向前推（前推 = 负 pitch、右推 = 正 lateral）：机头下压 + 右滚同时成立
        val channels = CockpitStickMapping.channels(CockpitStickMode.ROLL, pitchInput = -0.6f, lateralInput = 0.6f)
        assertEquals("机头下压", -0.6f, channels.pitch, 1e-6f)
        assertEquals("同时右滚", 0.6f, channels.roll, 1e-6f)
    }

    @Test
    fun `横移模式前推是垂直向下回拉是垂直向上`() {
        val pushing = CockpitStickMapping.channels(CockpitStickMode.STRAFE, pitchInput = -1f, lateralInput = 0f)
        assertEquals("前推 = 垂直向下", -1f, pushing.strafeUp, 1e-6f)
        val pulling = CockpitStickMapping.channels(CockpitStickMode.STRAFE, pitchInput = 1f, lateralInput = 0f)
        assertEquals("回拉 = 垂直向上", 1f, pulling.strafeUp, 1e-6f)
        assertEquals("横移不改变船头朝向", 0f, pulling.pitch, 1e-6f)
        assertEquals("横移不改变船头朝向", 0f, pulling.roll, 1e-6f)
        assertEquals("横移不改变船头朝向", 0f, pulling.yaw, 1e-6f)
    }

    @Test
    fun `横移模式的左右是水平平移`() {
        val right = CockpitStickMapping.channels(CockpitStickMode.STRAFE, pitchInput = 0f, lateralInput = 1f)
        assertEquals(1f, right.strafeRight, 1e-6f)
        assertEquals("横移的左右不许变成转向", 0f, right.yaw, 1e-6f)
    }

    @Test
    fun `输入被夹紧到正负一`() {
        val channels = CockpitStickMapping.channels(CockpitStickMode.TURN, pitchInput = 3f, lateralInput = -3f)
        assertEquals(1f, channels.pitch, 1e-6f)
        assertEquals(-1f, channels.yaw, 1e-6f)
    }
}
