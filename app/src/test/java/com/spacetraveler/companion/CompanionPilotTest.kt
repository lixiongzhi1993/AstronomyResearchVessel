package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行为编排（模式 → 目标 → 帧）的纯 JVM 测试。
 *
 * ## 断言的是"行为口径"
 *
 * 每一条都对应设计里的一句话：待机不可见、唤醒会淡入、跟头有滞后、引导更靠前、
 * 收起先淡出、栖停没有固定锚点时停在待机位。不锁具体坐标，只锁关系。
 */
class CompanionPilotTest {

    private val frame = 1f / 60f
    private val eye = Vec3(0f, 1.6f, 0f)
    private val forward = Vec3.FORWARD

    /** 跑 `seconds` 秒，返回最后一帧。 */
    private fun runSeconds(pilot: CompanionPilot, seconds: Float): CompanionFrame {
        var last = pilot.advance(frame, eye, forward)
        repeat((seconds / frame).toInt() - 1) { last = pilot.advance(frame, eye, forward) }
        return last
    }

    @Test
    fun `初始待机不可见`() {
        val pilot = CompanionPilot()
        val frame = pilot.advance(this.frame, eye, forward)
        assertEquals(CompanionMode.OFF, pilot.mode)
        assertTrue("待机不应显示：visibility=${frame.visibility}", frame.visibility < 0.5f)
    }

    @Test
    fun `待机超过淡出时长后完全隐藏`() {
        val pilot = CompanionPilot()
        val last = runSeconds(pilot, CompanionSpec.HIDE_DELAY_SECONDS + 0.2f)
        assertEquals(0f, last.visibility, 1e-3f)
        assertTrue(!last.visible)
    }

    @Test
    fun `唤醒后淡入到完全不透明`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.HOVER)
        val last = runSeconds(pilot, CompanionSpec.FADE_SECONDS + 0.2f)
        assertEquals(1f, last.visibility, 1e-3f)
        assertTrue(last.visible)
    }

    @Test
    fun `唤醒后不在玩家脸前出现`() {
        // 第一帧就直接出现在待机位，而不是从 Stage 原点（脚下）飞上来
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.HOVER)
        val first = pilot.advance(frame, eye, forward)
        assertTrue(
            "首帧位置应已离眼位 ${first.positionM.distanceTo(eye)}",
            first.positionM.distanceTo(eye) > CompanionSpec.HEAD_KEEPOUT_RADIUS_M,
        )
        assertTrue("首帧不应在脚下 y=${first.positionM.y}", first.positionM.y > 1.2f)
    }

    @Test
    fun `悬停模式最终停在悬停点`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.HOVER)
        val last = runSeconds(pilot, 2f)
        val hover = CompanionHover.hoverPoint(eye, forward, Vec3.UP)
        // 抖动只有 1.5 cm，所以 4 cm 的门槛不会被抖动打破
        assertTrue(
            "2 s 后应停在悬停点附近，实际偏差 ${last.positionM.distanceTo(hover)}",
            last.positionM.distanceTo(hover) < 0.04f,
        )
        assertTrue(last.settled)
        assertEquals(CompanionClip.HOVER, last.clip)
    }

    @Test
    fun `引导模式比悬停更靠前`() {
        val hover = CompanionPilot().apply { request(CompanionMode.HOVER) }.let {
            runSeconds(it, 2f).positionM
        }
        val lead = CompanionPilot().apply { request(CompanionMode.LEAD) }.let {
            runSeconds(it, 2f).positionM
        }
        assertTrue("引导点 (${lead.z}) 应比悬停点 (${hover.z}) 更远", lead.z < hover.z - 0.3f)
    }

    @Test
    fun `栖停模式可见且播收翅片段`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.PERCH)
        val last = runSeconds(pilot, 2.5f)
        assertTrue("栖停应可见：${last.visibility}", last.visibility > 0.99f)
        assertEquals(CompanionClip.PERCHED, last.clip)
    }

    @Test
    fun `跟头有滞后 转身后不立刻贴脸`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.FOLLOW)
        runSeconds(pilot, 1.5f)
        // 玩家突然向右转 90°：眼位不动、前向变 +X
        val turned = Vec3(1f, 0f, 0f)
        val before = pilot.advance(frame, eye, turned).positionM
        val target = CompanionHover.hoverPoint(eye, turned, Vec3.UP)
        assertTrue(
            "第一帧不应直接到新点（差 ${before.distanceTo(target)}）",
            before.distanceTo(target) > 0.2f,
        )
        // 但 2 s 内要跟上
        var last = before
        repeat(120) { last = pilot.advance(frame, eye, turned).positionM }
        assertTrue("2 s 后应已跟上，差 ${last.distanceTo(target)}", last.distanceTo(target) < 0.05f)
    }

    @Test
    fun `收起时先淡出而不是瞬移消失`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.HOVER)
        runSeconds(pilot, 1.5f)
        pilot.request(CompanionMode.OFF)
        val mid = runSeconds(pilot, CompanionSpec.HIDE_DELAY_SECONDS * 0.5f)
        assertTrue("淡出中途应仍可见：${mid.visibility}", mid.visibility in 0.05f..0.95f)
        val end = runSeconds(pilot, CompanionSpec.HIDE_DELAY_SECONDS)
        assertEquals(0f, end.visibility, 1e-2f)
    }

    @Test
    fun `同模式重复请求不重置淡入`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.HOVER)
        repeat(60) {
            pilot.request(CompanionMode.HOVER) // 每帧都调一次
            pilot.advance(frame, eye, forward)
        }
        val after = pilot.advance(frame, eye, forward)
        assertTrue("1 s 后应已淡入完成：${after.visibility}", after.visibility > 0.99f)
    }

    @Test
    fun `暂停帧不推进`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.HOVER)
        runSeconds(pilot, 1f)
        val before = pilot.advance(frame, eye, forward)
        val paused = pilot.advance(0f, eye, forward)
        assertEquals(before.positionM, paused.positionM)
        assertEquals(before.yawRadians, paused.yawRadians, 1e-6f)
    }

    @Test
    fun `前向退化时仍有合法输出`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.HOVER)
        val result = pilot.advance(frame, eye, Vec3.ZERO)
        assertTrue(!result.positionM.x.isNaN() && !result.yawRadians.isNaN())
    }

    @Test
    fun `悬停时面朝玩家`() {
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.HOVER)
        runSeconds(pilot, 2f)
        val expected = CompanionFlight.yawLookingAt(
            CompanionHover.hoverPoint(eye, forward, Vec3.UP),
            eye,
        )
        val last = pilot.advance(frame, eye, forward)
        assertEquals(expected, last.yawRadians, 0.15f)
    }

    @Test
    fun `限速在行为层依然成立`() {
        // 从舱尾一路召唤到眼前：弹簧层已经限速，这里确认编排层没有额外瞬移
        val pilot = CompanionPilot()
        pilot.request(CompanionMode.LEAD)
        var previous = pilot.advance(frame, eye, forward).positionM
        var maxStep = 0f
        repeat(120) {
            val next = pilot.advance(frame, eye, forward).positionM
            maxStep = maxOf(maxStep, next.distanceTo(previous))
            previous = next
        }
        assertTrue("单帧位移 $maxStep 超过 V_MAX·dt", maxStep <= CompanionSpec.MAX_SPEED_MPS * frame + 0.005f)
    }
}
