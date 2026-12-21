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

    // ------------------------------------------------------------------
    // 实体杆**模型**的偏折（用户 2026-12-09 第 1 / 2 条）
    // ------------------------------------------------------------------

    @Test
    fun `转向模式的模型偏折仍是俯仰与偏航`() {
        // 转向模式本来就对（用户明确要求别改坏）：前后 = 俯仰、左右 = 偏航
        val channels = CockpitStickMapping.channels(CockpitStickMode.TURN, pitchInput = 0.8f, lateralInput = -0.5f)
        val deflection = CockpitStickMapping.visualDeflection(CockpitStickMode.TURN, channels)
        assertEquals("回拉 = 抬头（杆顶向后）", 0.8f, deflection.pitch, 1e-6f)
        assertEquals("左推 = 杆顶向左", -0.5f, deflection.lateral, 1e-6f)
    }

    @Test
    fun `滚转模式的模型左右也跟着滚转`() {
        // 旧缺陷：模型只吃 yaw ⇒ 滚转模式里 lateral 恒 0，杆只有前后（用户第 1 条）
        val channels = CockpitStickMapping.channels(CockpitStickMode.ROLL, pitchInput = -0.6f, lateralInput = 0.7f)
        assertEquals("偏航确实为 0（旧实现就是在这里僵死的）", 0f, channels.yaw, 1e-6f)
        val deflection = CockpitStickMapping.visualDeflection(CockpitStickMode.ROLL, channels)
        assertEquals("前推 = 机头下俯（杆顶向前）", -0.6f, deflection.pitch, 1e-6f)
        assertEquals("右推 = 杆顶向右（滚动轴的那一路）", 0.7f, deflection.lateral, 1e-6f)
        val leftRoll = CockpitStickMapping.channels(CockpitStickMode.ROLL, pitchInput = 0f, lateralInput = -1f)
        assertEquals("左推 = 杆顶向左", -1f, CockpitStickMapping.visualDeflection(CockpitStickMode.ROLL, leftRoll).lateral, 1e-6f)
    }

    @Test
    fun `横移模式的模型两轴也都跟着平移轮盘`() {
        // 旧缺陷：模型只吃 pitch / yaw ⇒ 横移模式两路全 0，杆完全不动（用户第 2 条）
        val pushed = CockpitStickMapping.channels(CockpitStickMode.STRAFE, pitchInput = -1f, lateralInput = 0f)
        assertEquals("横移模式没有姿态通道（旧实现在这里把杆锁死）", 0f, pushed.pitch, 1e-6f)
        assertEquals("前推 = 垂直下降 ⇒ 杆顶向前", -1f, CockpitStickMapping.visualDeflection(CockpitStickMode.STRAFE, pushed).pitch, 1e-6f)

        val pulled = CockpitStickMapping.channels(CockpitStickMode.STRAFE, pitchInput = 1f, lateralInput = 0f)
        assertEquals("回拉 = 垂直上升 ⇒ 杆顶向后", 1f, CockpitStickMapping.visualDeflection(CockpitStickMode.STRAFE, pulled).pitch, 1e-6f)

        val right = CockpitStickMapping.channels(CockpitStickMode.STRAFE, pitchInput = 0f, lateralInput = 0.4f)
        val deflection = CockpitStickMapping.visualDeflection(CockpitStickMode.STRAFE, right)
        assertEquals("右推 = 水平右移 ⇒ 杆顶向右", 0.4f, deflection.lateral, 1e-6f)
        assertEquals("没有前后输入时杆不前后偏", 0f, deflection.pitch, 1e-6f)
    }

    @Test
    fun `松手（通道全零）时模型回正`() {
        for (mode in CockpitStickMode.entries) {
            val deflection = CockpitStickMapping.visualDeflection(mode, CockpitStickChannels())
            assertEquals("$mode 松手后前后回中", 0f, deflection.pitch, 1e-6f)
            assertEquals("$mode 松手后左右回中", 0f, deflection.lateral, 1e-6f)
        }
    }

    // ------------------------------------------------------------------
    // 平板转向轮盘的轴映射（用户 2026-12-09 第 1 条："转向轮盘保留俯仰、左右换成滚转"）
    // ------------------------------------------------------------------

    @Test
    fun `转向轮盘在转向模式接偏航_在滚转模式接滚转`() {
        val turn = CockpitStickMapping.rotatePadChannels(CockpitStickMode.TURN, pitchInput = 0.5f, lateralInput = -0.4f)
        assertEquals("转向模式：轮盘前后 = 俯仰", 0.5f, turn.pitch, 1e-6f)
        assertEquals("转向模式：轮盘左右 = 偏航", -0.4f, turn.yaw, 1e-6f)
        assertEquals("转向模式不写滚转", 0f, turn.roll, 1e-6f)

        val roll = CockpitStickMapping.rotatePadChannels(CockpitStickMode.ROLL, pitchInput = 0.5f, lateralInput = -0.4f)
        assertEquals("滚转模式：俯仰方向保留", 0.5f, roll.pitch, 1e-6f)
        assertEquals("滚转模式：左右换成滚转", -0.4f, roll.roll, 1e-6f)
        assertEquals("滚转模式不再写偏航", 0f, roll.yaw, 1e-6f)
    }

    @Test
    fun `横移模式只改实体杆的去向_转向轮盘仍是姿态轮盘`() {
        val strafe = CockpitStickMapping.rotatePadChannels(CockpitStickMode.STRAFE, pitchInput = 0.3f, lateralInput = 0.6f)
        assertEquals(0.3f, strafe.pitch, 1e-6f)
        assertEquals("轮盘仍是偏航：用户原话只说滚转模式换左右轴", 0.6f, strafe.yaw, 1e-6f)
        assertEquals(0f, strafe.roll, 1e-6f)
        assertEquals("转向轮盘不写平移通道（那是平移轮盘的地盘）", 0f, strafe.strafeRight, 1e-6f)
        assertEquals(0f, strafe.strafeUp, 1e-6f)
    }

    // ------------------------------------------------------------------
    // 切模式交叉渐变（审查 R5：满杆切模式不许让船瞬跳）
    // ------------------------------------------------------------------

    @Test
    fun `混合比例从零走到一且两端速度为水平`() {
        assertEquals("按下的那一帧还是旧映射", 0f, CockpitStickMapping.modeBlendAmount(0.0), 1e-6f)
        assertEquals(
            "过半时长已经走完一大半（smoothstep 中点 = 0.5）",
            0.5f,
            CockpitStickMapping.modeBlendAmount(CockpitStickMapping.MODE_BLEND_SECONDS / 2.0),
            1e-6f,
        )
        assertEquals("到时长就是新映射", 1f, CockpitStickMapping.modeBlendAmount(CockpitStickMapping.MODE_BLEND_SECONDS), 1e-6f)
        assertEquals("超时后保持 1", 1f, CockpitStickMapping.modeBlendAmount(10.0), 1e-6f)
        assertEquals("时钟异常按旧映射处理", 0f, CockpitStickMapping.modeBlendAmount(Double.NaN), 1e-6f)
    }

    @Test
    fun `通道混合是加权平均不会超过满舵`() {
        val turn = CockpitStickMapping.channels(CockpitStickMode.TURN, pitchInput = 1f, lateralInput = 1f)
        val roll = CockpitStickMapping.channels(CockpitStickMode.ROLL, pitchInput = 1f, lateralInput = 1f)
        val half = CockpitStickMapping.blend(turn, roll, amount = 0.5f)
        assertEquals("俯仰两边都是 1，混合后仍是 1", 1f, half.pitch, 1e-6f)
        assertEquals("偏航由 1 退到 0.5", 0.5f, half.yaw, 1e-6f)
        assertEquals("滚转由 0 涨到 0.5", 0.5f, half.roll, 1e-6f)
        assertEquals("两端取值之外不会有值", 0f, CockpitStickMapping.blend(turn, roll, 0f).roll, 1e-6f)
        assertEquals(1f, CockpitStickMapping.blend(turn, roll, 1f).roll, 1e-6f)
    }

    @Test
    fun `切模式那一帧杆模不回正而是保持原偏折`() {
        // 满左推：转向模式 = 偏航 1。
        val channels = CockpitStickChannels(pitch = 0f, yaw = 1f)
        val atStart =
            CockpitStickMapping.visualDeflection(
                mode = CockpitStickMode.ROLL,
                channels = channels,
                fromMode = CockpitStickMode.TURN,
                blendAmount = 0f,
            )
        assertEquals("混合比例为 0 时杆模仍是旧模式的样子（不许先回正）", 1f, atStart.lateral, 1e-6f)

        val midway =
            CockpitStickMapping.visualDeflection(
                mode = CockpitStickMode.ROLL,
                channels = channels,
                fromMode = CockpitStickMode.TURN,
                blendAmount = 0.5f,
            )
        assertEquals("过渡中杆模半倒", 0.5f, midway.lateral, 1e-6f)

        val atEnd =
            CockpitStickMapping.visualDeflection(
                mode = CockpitStickMode.ROLL,
                channels = channels,
                fromMode = CockpitStickMode.TURN,
                blendAmount = 1f,
            )
        assertEquals("过渡结束时新轴接管（这一帧滚转通道还没长起来）", 0f, atEnd.lateral, 1e-6f)
    }
}
