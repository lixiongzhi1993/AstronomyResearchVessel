package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ShipManeuverMixer] 的纯函数判据（`P3-C9`）。
 *
 * ## 为什么这一组用例重要
 *
 * 审查 §3.2 的口径是"纯函数全绿但产品零调用 = 假信心"。这里反过来用：
 * 用一个**假虚拟操纵杆**生产者走完整条下发链，证明"新增一个输入源 = 新增一个类 + 注册一行"，
 * 且松手 / 注销 / 停靠拒绝这三种容易把船"卡在满舵"的情形都有断言。
 *
 * 所有断言只看 [ShipManeuverControl] 收到了什么 —— 不碰船位、姿态、阶段，
 * 所以能在 JVM 里跑，也不需要模拟器。
 */
class ShipManeuverMixerTest {

    @Test
    fun `单个假摇杆生产者_杆位原样交给契约`() {
        val control = RecordingManeuverControl()
        val mixer = ShipManeuverMixer(control)
        val stick = FakeManeuverProducer("virtual-stick", priority = 10)
        mixer.register(stick)

        stick.intent = ShipManeuverIntent(yaw = 0.4f, pitch = -0.25f, roll = 0f, thrustLever = 0.7f)
        val result = mixer.applyFrame()

        assertEquals(ManeuverFrameOutcome.DISPATCHED, result.outcome)
        assertEquals("virtual-stick", result.producerId)
        assertEquals(listOf(Triple(0.4f, -0.25f, 0f)), control.attitudes)
        assertEquals(listOf(0.7f), control.levers)
        assertEquals("virtual-stick", mixer.claimingProducer())
    }

    @Test
    fun `越界杆位在混音器里夹紧_生产者不用自己保证范围`() {
        val control = RecordingManeuverControl()
        val mixer = ShipManeuverMixer(control)
        val stick = FakeManeuverProducer("virtual-stick")
        mixer.register(stick)

        stick.intent = ShipManeuverIntent(yaw = 3.2f, pitch = -7f, roll = 1.5f, thrustLever = 2f)
        mixer.applyFrame()

        assertEquals(listOf(Triple(1f, -1f, 1f)), control.attitudes)
        assertEquals(listOf(1f), control.levers)
    }

    @Test
    fun `推力杆为null时_不动杆位`() {
        val control = RecordingManeuverControl()
        val mixer = ShipManeuverMixer(control)
        val stick = FakeManeuverProducer("virtual-stick")
        mixer.register(stick)

        stick.intent = ShipManeuverIntent(yaw = 0.1f)
        mixer.applyFrame()

        assertEquals(1, control.attitudes.size)
        assertTrue("null 杆位不许改推力杆", control.levers.isEmpty())
    }

    @Test
    fun `两个生产者_高优先级生效_同优先级后注册者生效`() {
        val control = RecordingManeuverControl()
        val mixer = ShipManeuverMixer(control)
        val script = FakeManeuverProducer("demo-script", priority = 0)
        val stick = FakeManeuverProducer("virtual-stick", priority = 10)
        mixer.register(script)
        mixer.register(stick)
        script.intent = ShipManeuverIntent(yaw = -0.9f)
        stick.intent = ShipManeuverIntent(yaw = 0.3f)

        val result = mixer.applyFrame()
        assertEquals("virtual-stick", result.producerId)
        assertEquals(listOf(Triple(0.3f, 0f, 0f)), control.attitudes)

        // 同优先级：后注册的赢（注册顺序就是接管顺序）。
        val first = FakeManeuverProducer("first", priority = 5)
        val second = FakeManeuverProducer("second", priority = 5)
        val samePriority = ShipManeuverMixer(RecordingManeuverControl())
        samePriority.register(first)
        samePriority.register(second)
        first.intent = ShipManeuverIntent(yaw = -1f)
        second.intent = ShipManeuverIntent(yaw = 1f)
        assertEquals("second", samePriority.applyFrame().producerId)
    }

    @Test
    fun `摇杆松手_只补一帧回中_之后不再写`() {
        val control = RecordingManeuverControl()
        val mixer = ShipManeuverMixer(control)
        val stick = FakeManeuverProducer("virtual-stick")
        mixer.register(stick)

        stick.intent = ShipManeuverIntent(yaw = 0.5f)
        mixer.applyFrame()
        stick.intent = null
        val release = mixer.applyFrame()

        assertEquals(ManeuverFrameOutcome.RELEASED, release.outcome)
        assertEquals(listOf(Triple(0.5f, 0f, 0f), Triple(0f, 0f, 0f)), control.attitudes)
        assertNull(mixer.claimingProducer())

        // 松手之后一帧都不该再写（否则每一帧都在和玩家的手抢杆）。
        val afterRelease = mixer.applyFrame()
        assertEquals(ManeuverFrameOutcome.IDLE, afterRelease.outcome)
        assertEquals(2, control.attitudes.size)
    }

    @Test
    fun `注销认领中的生产者_下一帧补回中`() {
        val control = RecordingManeuverControl()
        val mixer = ShipManeuverMixer(control)
        val stick = FakeManeuverProducer("virtual-stick")
        mixer.register(stick)
        stick.intent = ShipManeuverIntent(pitch = 0.8f)
        mixer.applyFrame()

        assertTrue(mixer.unregister("virtual-stick"))
        val result = mixer.applyFrame()

        assertEquals(ManeuverFrameOutcome.RELEASED, result.outcome)
        assertEquals("virtual-stick", result.producerId)
        assertEquals(Triple(0f, 0f, 0f), control.attitudes.last())
        assertFalse(mixer.isClaiming())
    }

    @Test
    fun `删掉假摇杆后_其他生产者照常工作`() {
        val control = RecordingManeuverControl()
        val mixer = ShipManeuverMixer(control)
        val stick = FakeManeuverProducer("virtual-stick", priority = 10)
        val script = FakeManeuverProducer("demo-script", priority = 0)
        mixer.register(stick)
        mixer.register(script)
        stick.intent = ShipManeuverIntent(yaw = 1f)
        script.intent = ShipManeuverIntent(yaw = -1f)
        mixer.applyFrame()

        // 组合根删掉一行注册 = 摇杆从产品里消失，其他生产者不受影响。
        mixer.unregister("virtual-stick")
        assertEquals(listOf("demo-script"), mixer.producerIds())
        val result = mixer.applyFrame()
        assertEquals("demo-script", result.producerId)
        assertEquals(Triple(-1f, 0f, 0f), control.attitudes.last())
    }

    @Test
    fun `停靠态被契约拒绝_不认领_闸开后立刻能开船`() {
        val control = RecordingManeuverControl(accept = false)
        val mixer = ShipManeuverMixer(control)
        val stick = FakeManeuverProducer("virtual-stick")
        mixer.register(stick)
        stick.intent = ShipManeuverIntent(yaw = 0.6f)

        val rejected = mixer.applyFrame()
        assertEquals(ManeuverFrameOutcome.REJECTED, rejected.outcome)
        assertFalse("被拒不锁存", mixer.isClaiming())

        // 闸放开：同一帧的意图立刻能下发（下一帧再 poll 一次）。
        control.accept = true
        val accepted = mixer.applyFrame()
        assertEquals(ManeuverFrameOutcome.DISPATCHED, accepted.outcome)
        assertEquals(Triple(0.6f, 0f, 0f), control.attitudes.last())
    }

    @Test
    fun `没有生产者_一帧都不写给下沉`() {
        val control = RecordingManeuverControl()
        val mixer = ShipManeuverMixer(control)

        repeat(3) { assertEquals(ManeuverFrameOutcome.IDLE, mixer.applyFrame().outcome) }
        assertTrue(control.attitudes.isEmpty())
        assertTrue(control.levers.isEmpty())
    }

    @Test
    fun `每个生产者每帧只poll一次`() {
        val mixer = ShipManeuverMixer(RecordingManeuverControl())
        val stick = FakeManeuverProducer("virtual-stick")
        val script = FakeManeuverProducer("demo-script")
        mixer.register(stick)
        mixer.register(script)
        stick.intent = ShipManeuverIntent(yaw = 0.2f)
        script.intent = ShipManeuverIntent(yaw = -0.2f)

        mixer.applyFrame()

        assertEquals(1, stick.pollCount)
        assertEquals(1, script.pollCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `重复注册同一个id会抛_不让注销语义含糊`() {
        val mixer = ShipManeuverMixer(RecordingManeuverControl())
        mixer.register(FakeManeuverProducer("virtual-stick"))
        mixer.register(FakeManeuverProducer("virtual-stick"))
    }
}

/**
 * 测试用的**假操作生产者**：想推哪根杆就赋值，`intent = null` 表示松手。
 *
 * 它就是"虚拟操纵杆"这条未来输入源的最小形态 —— 只实现 [ShipManeuverProducer]，
 * 不认识飞控、不认识宿主。
 */
private class FakeManeuverProducer(
    override val producerId: String,
    override val priority: Int = 0,
) : ShipManeuverProducer {

    /** 本帧要发的杆位；`null` = 松手。 */
    var intent: ShipManeuverIntent? = null

    /** 被 poll 的次数，用来断言"每帧只采集一次"。 */
    var pollCount: Int = 0

    override fun pollManeuver(): ShipManeuverIntent? {
        pollCount += 1
        return intent
    }
}

/**
 * 记录用的假下沉：把每条命令原样存下来，供断言"契约收到了什么"。
 *
 * `accept = false` 用来模拟停靠闸 / 没有飞行会话的拒绝。
 */
private class RecordingManeuverControl(
    var accept: Boolean = true,
) : ShipManeuverControl {

    /** 收到的姿态命令（yaw, pitch, roll），按调用顺序。 */
    val attitudes = mutableListOf<Triple<Float, Float, Float>>()

    /** 收到的推力杆位置，按调用顺序。 */
    val levers = mutableListOf<Float>()

    override fun requestAttitude(yaw: Float, pitch: Float, roll: Float): Boolean {
        if (!accept) return false
        attitudes += Triple(yaw, pitch, roll)
        return true
    }

    override fun requestThrustLever(position: Float): Boolean {
        if (!accept) return false
        levers += position
        return true
    }
}
