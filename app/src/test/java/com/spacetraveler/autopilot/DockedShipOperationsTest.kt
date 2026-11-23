package com.spacetraveler.autopilot

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 停靠闸的回归锁（契约层）。
 *
 * ## 为什么这组断言重要
 *
 * 审查 #6 的现象是"停靠时输入全锁"只是日志：产品里没有任何一处真的拒绝意图。
 * 闸做在契约层之后，任何生产者（自动驾驶 / 手柄 / 未来的虚拟操纵杆）都过同一条路，
 * 所以这里的每一条断言都对应一个"新入口忘了判停靠"的未来缺陷。
 *
 * 关键不相容项：**梯子 / 跃迁 / 降落 / 导航在停靠时都必须被拒**，
 * 只有起飞可以过——否则停靠就还是"看起来锁了"。
 */
class DockedShipOperationsTest {

    /** 记录调用次数的假消费者。 */
    private class RecordingShip(var telemetry: ShipTelemetry = ShipTelemetry()) : ShipOperations {
        val calls = ArrayList<String>()

        override fun requestAttitude(yaw: Float, pitch: Float, roll: Float): Boolean {
            calls += "attitude"
            return true
        }

        override fun requestThrustLever(position: Float): Boolean {
            calls += "thrust"
            return true
        }

        override fun requestTier(tier: ThrottleTier): Boolean {
            calls += "tier"
            return true
        }

        override fun requestWaypointApproach(waypoint: ShipWaypoint): Boolean {
            calls += "approach"
            return true
        }

        override fun cancelWaypointApproach(): Boolean {
            calls += "cancel"
            return true
        }

        override fun requestLanding(): LandingAttempt {
            calls += "landing"
            return LandingAttempt.Accepted
        }

        override fun requestTakeoff(): Boolean {
            calls += "takeoff"
            return true
        }

        override fun abortLanding(): Boolean {
            calls += "abort"
            return true
        }

        override fun readTelemetry(): ShipTelemetry = telemetry
    }

    @Test
    fun `停靠时只放行起飞其余意图全部被拒`() {
        val delegate = RecordingShip()
        val gated = DockedShipOperations(delegate) { SurfacePhase.DOCKED }

        assertFalse(gated.requestAttitude(1f, 0f, 0f))
        assertFalse(gated.requestThrustLever(1f))
        assertFalse(gated.requestTier(ThrottleTier.SUPERCRUISE))
        assertFalse(gated.requestWaypointApproach(ShipWaypoint("地球")))
        val rejectedLanding = gated.requestLanding()
        assertEquals(
            "停靠态请求降落必须给出具体原因，而不是笼统的 false",
            LandingAttempt.Rejected(LandingRejectReason.ALREADY_DOCKED),
            rejectedLanding,
        )
        assertFalse("停靠态中止接近会把模式切回 FLIGHT，与阶段 DOCKED 自相矛盾", gated.abortLanding())
        assertTrue(gated.requestTakeoff())

        // 被拒的意图**不能**继续往消费者走：闸必须挡在调用的上游。
        assertEquals(listOf("takeoff"), delegate.calls)
    }

    @Test
    fun `未停靠时中止接近放行`() {
        val delegate = RecordingShip()
        val gated = DockedShipOperations(delegate) { SurfacePhase.DESCENT }

        assertTrue(gated.abortLanding())

        assertEquals(listOf("abort"), delegate.calls)
    }

    @Test
    fun `未停靠时降落放行而只有停靠才允许起飞`() {
        val delegate = RecordingShip()
        val gated = DockedShipOperations(delegate) { SurfacePhase.APPROACH }

        assertEquals(LandingAttempt.Accepted, gated.requestLanding())
        assertFalse(gated.requestTakeoff())
        assertTrue(gated.requestAttitude(0f, 0f, 1f))
        assertTrue(gated.requestTier(ThrottleTier.SUBLIGHT))
        assertTrue(gated.requestWaypointApproach(ShipWaypoint("地球")))

        assertEquals(
            listOf("landing", "attitude", "tier", "approach"),
            delegate.calls,
        )
    }

    @Test
    fun `起飞阶段也不能再次请求起飞`() {
        val delegate = RecordingShip()
        val gated = DockedShipOperations(delegate) { SurfacePhase.TAKEOFF }

        assertFalse(gated.requestTakeoff())
        assertFalse("被拒的起飞不能继续往消费者走", delegate.calls.isNotEmpty())
    }

    @Test
    fun `遥测的阶段与停靠标志以权威来源为准`() {
        // 消费者（采集处）把阶段写错：闸必须纠正，绝不能让它决定分支。
        val delegate =
            RecordingShip(
                ShipTelemetry(
                    surfacePhase = SurfacePhase.IDLE,
                    docked = false,
                    altitudeM = 5.0,
                    siteBodyLabel = "地球",
                    siteReady = true,
                ),
            )
        val gated = DockedShipOperations(delegate) { SurfacePhase.DOCKED }

        val telemetry = gated.readTelemetry()

        assertEquals(SurfacePhase.DOCKED, telemetry.surfacePhase)
        assertTrue(telemetry.docked)
        // 其余字段原样透传（闸不负责采数据）。
        assertEquals(5.0, telemetry.altitudeM, 0.0)
        assertEquals("地球", telemetry.siteBodyLabel)
        assertTrue(telemetry.siteReady)
    }
}
