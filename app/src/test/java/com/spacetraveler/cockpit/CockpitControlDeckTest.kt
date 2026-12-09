package com.spacetraveler.cockpit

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

    /** 60 fps。 */
    private val dt = 1f / 60f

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
        // 手抓住推杆并把它停在 0.2：命令作废，杆跟手
        val grabbed = step(deck, handLever = 0.2f, nowSeconds = 10.1)
        assertEquals(0.2f, grabbed.lever, 1e-4f)
        // 松手后杆停在 0.2，不会被"点过的 Max"继续拉走（组合根下一帧把 0.2 读回来当外部杆位）
        val released = step(deck, externalLever = 0.2f, nowSeconds = 10.2)
        assertEquals(0.2f, released.lever, 1e-4f)
    }

    @Test
    fun `外部改动在闸空闲时同步进来`() {
        val deck = CockpitControlDeck()
        val out = step(deck, externalLever = 0.7f, nowSeconds = 10.0)
        assertEquals("平板 / 航线改过的杆位要能同步到座舱", 0.7f, out.lever, 1e-4f)
    }

    @Test
    fun `没有手推摇杆时不给通道松手那帧要求写零`() {
        val deck = CockpitControlDeck()
        val idle = step(deck)
        assertNull("没有手在推摇杆时不许抢输入", idle.channels)
        assertFalse(idle.stickZeroed)

        val driving = step(deck, handStickPitch = 0.5f, handStickYaw = -0.25f)
        assertNotNull(driving.channels)
        assertEquals(0.5f, driving.channels!!.pitch, 1e-6f)
        assertEquals(-0.25f, driving.channels.yaw, 1e-6f)
        assertFalse("还在推的时候不需要写零", driving.stickZeroed)

        val released = step(deck)
        assertNull(released.channels)
        assertTrue("松手那一帧必须把所有转向 / 平移轴写回 0", released.stickZeroed)

        val afterwards = step(deck)
        assertFalse("写零只要求一帧", afterwards.stickZeroed)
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
        assertEquals("左手杆位要落在手给出的位置", 0.62f, both.lever, 1e-4f)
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
        assertEquals(0.62f, next.lever, 1e-4f)
        assertNotNull(next.channels)
        assertFalse("两手同时在操作时不给「松手写零」", next.stickZeroed)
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
