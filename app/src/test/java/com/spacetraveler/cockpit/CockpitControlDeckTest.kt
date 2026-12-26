package com.spacetraveler.cockpit

import com.spacetraveler.cockpit.adapter.describeThrottle
import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.cockpit.CockpitControlLayout.Panel
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 座舱操作件的一帧编排（推杆卡位 + 速度按钮 + 摇杆模式 + 按钮反馈）。
 *
 * 判据：
 *
 * 1. 模式按钮点一次切一次，且**任一**面板上的 STICK_MODE 都算；
 * 2. 置灰按钮逐帧不生效（返回读数、不改任何状态）；
 * 3. 手抓推杆会撤销按钮命令（手动接管优先）；
 * 4. 没有手推摇杆时不产生通道（不抢平板 / 航线的输入），松手那一帧要求把所有轴写 0；
 * 5. 按钮视觉的 `enabled` 集合随档位变化。
 */
class CockpitControlDeckTest {

    @Test fun hiddenCockpitNeverReportsAStaleSlideAsThePilotInput() {
        val hidden = describeThrottle(0.61f, visible = false, modelLever = 0.5f, slideZ = 0f)
        assertTrue(hidden.contains("飞控杆位=0.610"))
        assertTrue(hidden.contains("回读杆位=—"))
        assertFalse(hidden.contains("0.500"))

        // 展开后必须仍能发现真正的模型偏差，不能用飞控值冒充关节回读。
        val lagging = describeThrottle(0.61f, visible = true, modelLever = 0.5f, slideZ = 0f)
        assertTrue(lagging.contains("回读杆位=0.500"))
        val deck = CockpitControlDeck()
        deck.beginAutopilot(0.5f)
        val after = step(deck, externalLever = 0.61f)
        assertEquals(0.61f, after.lever, 0f)
        val shown = describeThrottle(0.61f, true, after.lever, CockpitThrottleMotion.slideOffsetM(after.lever))
        assertTrue(shown.contains("回读杆位=0.610"))
    }

    /** 60 fps。 */
    private val dt = 1f / 60f

    @Test fun autopilotFollowsFlightControlsAndKeepsManualModeForTakeover() {
        val deck = CockpitControlDeck()
        deck.setStickMode(CockpitStickMode.STRAFE)
        deck.press(Panel.THROTTLE, Button.SPEED_MAX, ThrottleTier.SUBLIGHT, 1.0)
        deck.beginAutopilot(0.5f)
        for (lever in listOf(0.5f, 0.85f, 1f, 0f, 0.5f)) {
            val output = deck.step(null, null, null, ThrottleTier.SUPERCRUISE, lever, 2.0, dt, autopilot = true)
            assertEquals(lever, output.lever, 0.0001f)
            assertNull(output.channels)
            assertNull(output.speedLever)
            assertFalse(output.manualThrottle)
            assertEquals(CockpitStickMode.TURN, output.visual.mode)
            val axes = CockpitStickMapping.channels(CockpitStickMode.TURN, 0.7f, -0.5f)
            val shown = CockpitStickMapping.visualDeflection(output.visual.mode, axes, output.modeBlendFrom, output.modeBlendAmount)
            assertEquals(0.7f, shown.pitch, 0.0001f)
            assertEquals(-0.5f, shown.lateral, 0.0001f)
        }
        val stick = deck.step(null, 0.2f, 0.8f, ThrottleTier.SUPERCRUISE, 0.5f, 3.0, dt, autopilot = true)
        assertNotNull(stick.channels)
        assertEquals(CockpitStickMode.STRAFE, stick.visual.mode)
        assertFalse(stick.manualThrottle)
        val hand = deck.step(0.7f, null, null, ThrottleTier.SUPERCRUISE, 0.5f, 3.1, dt, autopilot = true)
        assertTrue(hand.manualThrottle)
        assertTrue(hand.lever > 0.5f)
        deck.press(Panel.THROTTLE, Button.SPEED_ZERO, ThrottleTier.SUPERCRUISE, 4.0)
        assertTrue(deck.step(null, null, null, ThrottleTier.SUPERCRUISE, hand.lever, 4.1, dt, autopilot = true).manualThrottle)
    }

    private fun step(
        deck: CockpitControlDeck,
        tier: ThrottleTier = ThrottleTier.SUBLIGHT,
        handLever: Float? = null,
        handStickPitch: Float? = null,
        handStickYaw: Float? = null,
        externalLever: Float = ThrottleLever.ZERO_SPEED_POSITION,
        nowSeconds: Double = 1.0,
    ): CockpitControlDeck.Step =
        deck.step(handLever, handStickPitch, handStickYaw, tier, externalLever, nowSeconds, dt)

    @Test
    fun `面板与按钮不匹配时不执行任何动作`() {
        val deck = CockpitControlDeck()
        // 审查 R6：旧判据 `panel == Panel.STICK` 会把摇杆面板上的**任何**按钮都当模式键。
        val reading = deck.press(Panel.STICK, Button.SPEED_MIN, ThrottleTier.SUBLIGHT, 10.0)
        assertNotNull("不匹配要有读数，不能静默", reading)
        assertEquals("模式不能被一个不属于这块面板的按钮改掉", CockpitStickMode.TURN, deck.stickMode)
    }

    @Test
    fun `模式按钮点一次切一次`() {
        val deck = CockpitControlDeck()
        assertEquals(CockpitStickMode.TURN, deck.stickMode)

        assertNotNull(deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 10.0))
        assertEquals(CockpitStickMode.ROLL, deck.stickMode)

        assertNotNull(deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 10.5))
        assertEquals(CockpitStickMode.STRAFE, deck.stickMode)

        assertNotNull(deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 11.0))
        assertEquals(CockpitStickMode.TURN, deck.stickMode)
    }

    @Test
    fun `同一按钮在抑制窗口内只算一次按下`() {
        val deck = CockpitControlDeck()
        assertNotNull(deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 10.0))
        assertNull(
            "0.1 s 内的重复按下必须被吞掉（切模式不能被手抖连切两下）",
            deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 10.1),
        )
        assertEquals(CockpitStickMode.ROLL, deck.stickMode)
    }

    @Test
    fun `置灰的速度按钮不执行也不改状态`() {
        val deck = CockpitControlDeck()
        val reading = deck.press(Panel.THROTTLE, Button.SPEED_MIN, ThrottleTier.JUMP_STELLAR, 10.0)
        assertNotNull("置灰按钮要给出一行读数（好让玩家知道为什么没反应）", reading)
        assertTrue("读数里应写明不可用", reading!!.contains("不可用"))

        // 之后若干帧：杆一动不动（没有命令在跑）
        var out = step(deck, tier = ThrottleTier.JUMP_STELLAR)
        repeat(30) { out = step(deck, tier = ThrottleTier.JUMP_STELLAR) }
        assertEquals(ThrottleLever.ZERO_SPEED_POSITION, out.lever, 1e-4f)
    }

    @Test
    fun `速度按钮让杆逐帧滑到零速点而不是瞬移`() {
        val deck = CockpitControlDeck()
        deck.step(null, null, null, ThrottleTier.SUBLIGHT, 0.9f, 1.0, dt) // 先让闸同步到 0.9
        assertNotNull("非置灰按钮应被接受", deck.press(Panel.THROTTLE, Button.SPEED_ZERO, ThrottleTier.SUBLIGHT, 10.0))

        val first = step(deck, nowSeconds = 10.0)
        assertTrue("第一帧必须还在 0.9 与 0.5 之间", first.lever in 0.8f..0.9f)
        assertTrue(first.lever < 0.9f)

        var out = first
        repeat(120) { out = step(deck, nowSeconds = 10.0 + it * dt) }
        assertEquals("最终停在零速点", ThrottleLever.ZERO_SPEED_POSITION, out.lever, 1e-4f)
    }

    @Test
    fun `手抓推杆会撤销按钮命令`() {
        val deck = CockpitControlDeck()
        assertNotNull(deck.press(Panel.THROTTLE, Button.SPEED_MAX, ThrottleTier.SUBLIGHT, 10.0))
        // 目标在 0.2，手动接管当帧就要向后走，松手即停。
        val grabbed = step(deck, handLever = 0.2f, nowSeconds = 10.1)
        assertEquals(0.5f - 0.47f * dt / 2f, grabbed.lever, 1e-6f)
        val released = step(deck, externalLever = grabbed.lever, nowSeconds = 10.2)
        assertEquals(grabbed.lever, released.lever, 0f)
    }

    @Test
    fun `外部改动在闸空闲时同步进来`() {
        val deck = CockpitControlDeck()
        val out = step(deck, externalLever = 0.7f, nowSeconds = 10.0)
        assertEquals("平板 / 航线改过的杆位要能同步到座舱", 0.7f, out.lever, 1e-4f)
    }

    @Test
    fun `没有手推摇杆时不给通道 松手那一刻用 null 表达`() {
        val deck = CockpitControlDeck()
        val idle = step(deck)
        assertNull("没有手在推摇杆时不许抢输入", idle.channels)

        val driving = step(deck, handStickPitch = 0.5f, handStickYaw = -0.25f)
        assertNotNull(driving.channels)
        assertEquals(0.5f, driving.channels!!.pitch, 1e-6f)
        assertEquals(-0.25f, driving.channels.yaw, 1e-6f)

        // 松手唯一的表达就是 `channels == null`（组合根据此让出 MANUAL 源），
        // 不再另发一个"写零"旗标 —— 写 0 会压住平板与自动驾驶的意图。
        val released = step(deck)
        assertNull("松手那一帧必须交出通道", released.channels)
    }

    @Test
    fun `摇杆通道跟着模式走`() {
        val deck = CockpitControlDeck()
        deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 10.0) // → 滚转
        val rolling = step(deck, handStickPitch = 0.4f, handStickYaw = 0.6f, nowSeconds = 10.5)
        assertEquals(0.4f, rolling.channels!!.pitch, 1e-6f)
        assertEquals(0.6f, rolling.channels.roll, 1e-6f)

        deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 11.0) // → 横移
        val strafing = step(deck, handStickPitch = -0.4f, handStickYaw = 0.6f, nowSeconds = 11.5)
        assertEquals("-0.4 = 前推 = 垂直向下", -0.4f, strafing.channels!!.strafeUp, 1e-6f)
        assertEquals(0.6f, strafing.channels.strafeRight, 1e-6f)
    }

    @Test
    fun `两只手同一帧同时推杆与推摇杆互不抢占`() {
        val deck = CockpitControlDeck()
        deck.press(Panel.THROTTLE, Button.SPEED_MAX, ThrottleTier.SUPERCRUISE, 10.0)
        // 左手把推杆拉到 0.62，右手同时把摇杆推到 -0.5 / +0.8：同一帧两路输入都必须成立
        val both =
            step(
                deck,
                tier = ThrottleTier.SUPERCRUISE,
                handLever = 0.62f,
                handStickPitch = -0.5f,
                handStickYaw = 0.8f,
                nowSeconds = 10.2,
            )
        assertEquals("左手限速前推", 0.5f + 0.46f * dt / 4f, both.lever, 1e-6f)
        assertNotNull("右手摇杆通道不能被左手抓推杆顶掉", both.channels)
        assertEquals(-0.5f, both.channels!!.pitch, 1e-6f)
        assertEquals(0.8f, both.channels.yaw, 1e-6f)

        // 再走一帧：两路都还在，说明不是"谁后到谁赢"的单手仲裁
        val next =
            step(
                deck,
                tier = ThrottleTier.SUPERCRUISE,
                handLever = 0.62f,
                handStickPitch = -0.5f,
                handStickYaw = 0.8f,
                nowSeconds = 10.22,
            )
        assertEquals(0.5f + 0.46f * 2f * dt / 4f, next.lever, 1e-6f)
        assertNotNull(next.channels)
    }

    @Test
    fun `按钮视觉的可用集合随档位变化`() {
        val deck = CockpitControlDeck()
        val sublight = step(deck, tier = ThrottleTier.SUBLIGHT)
        assertTrue(sublight.visual.enabled.contains(Button.SPEED_MIN))
        assertTrue(sublight.visual.enabled.contains(Button.SPEED_ZERO))
        assertTrue(sublight.visual.enabled.contains(Button.SPEED_MAX))
        assertTrue(sublight.visual.enabled.contains(Button.STICK_MODE))
        assertEquals(CockpitStickMode.TURN, sublight.visual.mode)

        val jump = step(deck, tier = ThrottleTier.JUMP_STELLAR)
        assertFalse("跃迁档没有后退速度", jump.visual.enabled.contains(Button.SPEED_MIN))
        assertFalse("跃迁档不存在 0 速", jump.visual.enabled.contains(Button.SPEED_ZERO))
        assertTrue("本档最高速一直有意义", jump.visual.enabled.contains(Button.SPEED_MAX))
    }

    @Test
    fun `满杆切模式时通道在四分之一秒内交叉渐变`() {
        val deck = CockpitControlDeck()
        // 满左右推、转向模式
        val before = step(deck, handStickPitch = 0f, handStickYaw = 1f, nowSeconds = 10.0)
        assertEquals(1f, before.channels!!.yaw, 1e-6f)
        assertEquals(0f, before.channels.roll, 1e-6f)
        assertNull("平时不在过渡", before.modeBlendFrom)

        deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 10.0)
        assertEquals(CockpitStickMode.ROLL, deck.stickMode)

        val start = step(deck, handStickPitch = 0f, handStickYaw = 1f, nowSeconds = 10.0)
        assertEquals("按下那一帧还是旧映射（不许瞬跳）", 1f, start.channels!!.yaw, 1e-6f)
        assertEquals("新轴从 0 开始长", 0f, start.channels.roll, 1e-6f)
        assertEquals(CockpitStickMode.TURN, start.modeBlendFrom)
        assertEquals(0f, start.modeBlendAmount, 1e-6f)

        val mid =
            step(
                deck,
                handStickPitch = 0f,
                handStickYaw = 1f,
                nowSeconds = 10.0 + CockpitStickMapping.MODE_BLEND_SECONDS / 2.0,
            )
        assertEquals("偏航退一半", 0.5f, mid.channels!!.yaw, 1e-6f)
        assertEquals("滚转涨一半", 0.5f, mid.channels.roll, 1e-6f)

        val end =
            step(
                deck,
                handStickPitch = 0f,
                handStickYaw = 1f,
                nowSeconds = 10.0 + CockpitStickMapping.MODE_BLEND_SECONDS,
            )
        assertEquals("偏航完全让位", 0f, end.channels!!.yaw, 1e-6f)
        assertEquals("滚转接管满舵", 1f, end.channels.roll, 1e-6f)
        assertNull("过渡结束就清掉旧模式", end.modeBlendFrom)
    }

    @Test
    fun `松手时过渡不会把旧模式留到下一次抓杆`() {
        val deck = CockpitControlDeck()
        deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 10.0)
        // 过渡期内松手：这一帧没有通道，过渡按时间自然走完
        val released = step(deck, nowSeconds = 10.05)
        assertNull(released.channels)
        val later = step(deck, handStickPitch = 0f, handStickYaw = 1f, nowSeconds = 11.0)
        assertNull("时间过了就不再混合", later.modeBlendFrom)
        assertEquals("新抓住就是新映射", 1f, later.channels!!.roll, 1e-6f)
    }

    @Test
    fun `复位清掉卡位 命令 震动 模式`() {
        val deck = CockpitControlDeck()
        deck.press(Panel.STICK, Button.STICK_MODE, ThrottleTier.SUBLIGHT, 10.0)
        deck.press(Panel.THROTTLE, Button.SPEED_MAX, ThrottleTier.SUBLIGHT, 20.0)
        // 推进到越界档卡位，让震动状态也非零
        repeat(30) { step(deck, nowSeconds = 20.0 + it * dt) }

        deck.reset()
        assertEquals(CockpitStickMode.TURN, deck.stickMode)
        val out = step(deck, nowSeconds = 30.0)
        assertEquals(ThrottleLever.ZERO_SPEED_POSITION, out.lever, 1e-4f)
        assertEquals("复位后不许还在震", 0f, out.shakeM.length(), 1e-6f)
    }
}
