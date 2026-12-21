package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 锚点模型手抓握的纯函数锁（用户 2026-12-08）。
 *
 * 三条要求各有一组用例：
 * 1. 可见时是**自锁定**握持（握拳满 3 s 才抓）；
 * 2. **不可见则不可操作**（不充能、抓不住；已抓住时立刻放下）；
 * 3. 抓住后跟手平移 + 跟手腕转（1° 步进量化）。
 */
class NavAnchorHandGrabTest {

    /** 锚点模型中心（米，Stage）：玩家前方 0.6 m、高 1.2 m。 */
    private val anchorPose =
        ShipAnchorPose(
            positionM = Vec3(0f, 1.2f, -0.6f),
            attitude = FlightQuat.IDENTITY,
        )

    /** 掌心贴在机身上（偏离中心 5 cm，仍在 12 cm 抓握球内）。 */
    private val handOnAnchor = Vec3(0.05f, 1.2f, -0.6f)

    /** 距离中心 0.3 m 的手：摸不到。 */
    private val handFarAway = Vec3(0.3f, 1.2f, -0.6f)

    private fun yawDegrees(quat: FlightQuat): Float {
        val aligned = if (quat.w < 0f) FlightQuat(-quat.x, -quat.y, -quat.z, -quat.w) else quat
        val xyz = sqrt(aligned.x * aligned.x + aligned.y * aligned.y + aligned.z * aligned.z)
        return Math.toDegrees((2f * atan2(xyz, aligned.w)).toDouble()).toFloat()
    }

    private fun yaw(degrees: Float): FlightQuat =
        FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(degrees.toDouble()).toFloat())

    /** 握拳贴住，一直推到刚满 3 s（返回满时长那一帧）。 */
    private fun chargeToGrab(grab: NavAnchorHandGrab): NavAnchorHandGrab.Step {
        grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, gripHeld = true, nowSeconds = 0.0)
        // 3 s 门槛内不该抓住
        val beforeFull = grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, true, 2.99)
        assertFalse("2.99 s 还不到 3 s，不许提前抓住", beforeFull.justGrabbed)
        assertFalse(grab.grabbed)
        val stepped = grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, true, 3.01)
        assertTrue("满 3 s 当帧抓住", stepped.justGrabbed)
        assertTrue(grab.grabbed)
        return stepped
    }

    @Test
    fun chargeLabelUsesTheRealPalmEvenWhenTheHitPointIsCalibrated() {
        val grab = NavAnchorHandGrab()
        grab.handAdjust = { _, _ -> handOnAnchor }
        grab.update(anchorPose, true, handFarAway, null, true, 0.0)
        assertEquals(handFarAway, grab.charge?.handM)
        grab.update(anchorPose, false, handFarAway, null, true, 0.1)
        assertNull(grab.charge)
    }

    @Test
    fun `握拳贴住满 3 秒才抓住`() {
        val grab = NavAnchorHandGrab()
        val step = chargeToGrab(grab)
        // 抓住那一帧不改位姿：模型不该"跳"到手上
        assertEquals(anchorPose, step.pose)
    }

    @Test
    fun `没握拳时贴住一直不抓`() {
        val grab = NavAnchorHandGrab()
        var t = 0.0
        while (t <= 5.0) {
            val step = grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, false, t)
            assertFalse("张开手不许充能", step.justGrabbed)
            assertFalse(grab.grabbed)
            t += 0.25
        }
    }

    @Test
    fun `手离得远时贴不住也不充能`() {
        val grab = NavAnchorHandGrab()
        val step = grab.update(anchorPose, true, handFarAway, FlightQuat.IDENTITY, true, 0.0)
        assertFalse(step.justGrabbed)
        assertEquals(0f, step.progress, 1e-6f)
        assertEquals(0f, grab.progress(), 1e-6f)
    }

    @Test
    fun `计时中途手移开就重新计时`() {
        val grab = NavAnchorHandGrab()
        grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, true, 0.0)
        grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, true, 1.0)
        // 手移开一帧：时长清零
        grab.update(anchorPose, true, handFarAway, FlightQuat.IDENTITY, true, 1.5)
        val after = grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, true, 2.0)
        assertFalse("重新计时后 2 s 不该抓住", after.justGrabbed)
        assertEquals(0f, after.progress, 1e-6f)
    }

    @Test
    fun `抓住后跟手平移且保持抓起时的偏移`() {
        val grab = NavAnchorHandGrab()
        chargeToGrab(grab)
        // 手向右挪 0.10 m：模型跟着挪 0.10 m（不是跳到掌心，偏移 5 cm 保持不变）
        val movedHand = Vec3(0.15f, 1.2f, -0.6f)
        val step = grab.update(anchorPose, true, movedHand, FlightQuat.IDENTITY, true, 3.5)
        assertNotNull("抓住时每帧都要给新位姿", step.pose)
        assertEquals(0.10f, step.pose!!.positionM.x, 1e-4f)
        assertEquals(1.2f, step.pose.positionM.y, 1e-4f)
        assertEquals(-0.6f, step.pose.positionM.z, 1e-4f)
    }

    @Test
    fun `抓住后跟手腕转并按 1 度步进量化`() {
        val grab = NavAnchorHandGrab()
        chargeToGrab(grab)
        // 手腕转 37.4°：模型转 37°（1° 步进，四舍五入）
        val step = grab.update(anchorPose, true, handOnAnchor, yaw(37.4f), true, 3.5)
        assertNotNull(step.pose)
        assertEquals(37f, yawDegrees(step.pose!!.attitude), 1e-3f)
        // 手腕再转到 37.6°：跨到 38°
        val more = grab.update(anchorPose, true, handOnAnchor, yaw(37.6f), true, 4.0)
        assertEquals(38f, yawDegrees(more.pose!!.attitude), 1e-3f)
    }

    @Test
    fun `松手即锁定在当前位姿`() {
        val grab = NavAnchorHandGrab()
        chargeToGrab(grab)
        val dragged = grab.update(anchorPose, true, Vec3(0.15f, 1.2f, -0.6f), yaw(10f), true, 3.5)
        val released = grab.update(anchorPose, true, Vec3(0.15f, 1.2f, -0.6f), yaw(10f), false, 4.0)
        assertTrue("松手那一帧要报 justReleased", released.justReleased)
        assertFalse(grab.grabbed)
        assertNull("松手后不再写位姿，模型留在被放下的姿态", released.pose)
        assertNotNull(dragged.pose)
        assertFalse("松手后也不该继续占用输入", grab.isBusy())
    }

    @Test
    fun `不可见时充能一半也放下且不抓住`() {
        val grab = NavAnchorHandGrab()
        grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, true, 0.0)
        val hidden = grab.update(anchorPose, anchorVisible = false, handOnAnchor, FlightQuat.IDENTITY, true, 1.5)
        assertFalse("没抓住过，不该报 justReleased", hidden.justReleased)
        assertEquals(0f, hidden.progress, 1e-6f)
        // 收起模型后再握多久都不许抓住（不可见则不可操作）
        var t = 1.75
        while (t <= 6.0) {
            val step = grab.update(anchorPose, false, handOnAnchor, FlightQuat.IDENTITY, true, t)
            assertFalse(step.justGrabbed)
            assertFalse(grab.grabbed)
            t += 0.25
        }
    }

    @Test
    fun `抓住后模型被隐藏立刻放下`() {
        val grab = NavAnchorHandGrab()
        chargeToGrab(grab)
        val hidden = grab.update(anchorPose, anchorVisible = false, handOnAnchor, yaw(30f), true, 3.5)
        assertTrue("抓住状态下隐藏必须报 justReleased", hidden.justReleased)
        assertNull(hidden.pose)
        assertFalse(grab.grabbed)
        assertFalse(grab.isBusy())
    }

    @Test
    fun `重新显示后要重新握满 3 秒`() {
        val grab = NavAnchorHandGrab()
        chargeToGrab(grab)
        grab.update(anchorPose, anchorVisible = false, handOnAnchor, yaw(30f), true, 3.5)
        // 再显示：握拳只过了 1 s，不许立刻又抓住
        val shown = grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, true, 4.5)
        assertFalse(shown.justGrabbed)
        assertFalse(grab.grabbed)
        val after = grab.update(anchorPose, true, handOnAnchor, FlightQuat.IDENTITY, true, 7.6)
        assertTrue("从重新开始算满 3 s 后抓住", after.justGrabbed)
    }

    @Test
    fun `手腕旋转数据缺失时只平移不拧回去`() {
        val grab = NavAnchorHandGrab()
        chargeToGrab(grab)
        val rotated = grab.update(anchorPose, true, handOnAnchor, yaw(20f), true, 3.5)
        assertEquals(20f, yawDegrees(rotated.pose!!.attitude), 1e-3f)
        // 下一帧手腕数据丢失（null）：保持上一帧姿态，不能归零
        val lost = grab.update(rotated.pose!!, true, handOnAnchor, handQuat = null, true, 4.0)
        assertEquals(20f, yawDegrees(lost.pose!!.attitude), 1e-3f)
    }
}
