package com.spacetraveler.navsphere

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 标定物抓握状态机的锁：抓住的条件、松手后的回滞、拖动保持径向距离与旋转增量。
 *
 * 这套语义与 HUD 中央球（`HudDeckHubGrab`）同源：BUG-0023 就是"松手后指针还压在球上
 * ⇒ 下一帧又抓回来"造成的方位漂移。导航球这里提前把同一条锁钉住。
 */
class NavAnchorPoseTest {

    /** 眼睛位置（Stage，米）：站立时的典型眼高。 */
    private val eye = Vec3(0f, 1.65f, 0f)

    /** 标定物位置：正前方 0.8 m、眼高下方 0.28 m（与组合根的默认摆位一致）。 */
    private val anchorPosition = Vec3(0f, 1.37f, -0.8f)

    private val pose = ShipAnchorPose(positionM = anchorPosition, attitude = FlightQuat.IDENTITY)

    @Test
    fun `按住握持且指着模型时抓住`() {
        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        assertNull("抓住的那一帧不产生新位姿", drag.update(ray, pose, gripHeld = true))
        assertTrue("指着模型 + 按住握持 = 抓住", drag.grabbed)
    }

    @Test
    fun `没按住握持时指着也不抓`() {
        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        drag.update(ray, pose, gripHeld = false)
        assertFalse(drag.grabbed)
    }

    @Test
    fun `指着别处不会抓住`() {
        val drag = NavAnchorDrag()
        // 指向正前方（模型在下方 19°），超出 6° 容差
        drag.update(AnchorRay(originM = eye, direction = Vec3.FORWARD), pose, gripHeld = true)
        assertFalse(drag.grabbed)
    }

    @Test
    fun `松手后指针没离开模型就抓不回来`() {
        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        drag.update(ray, pose, gripHeld = true)
        assertTrue(drag.grabbed)

        // 松开握持：必须真的放手
        drag.update(ray, pose, gripHeld = false)
        assertFalse(drag.grabbed)

        // 指针仍压在模型上就又按住 ⇒ 不许重新抓（否则松手等于没松，BUG-0023）
        drag.update(ray, pose, gripHeld = true)
        assertFalse("松手后指针必须离开模型才允许再抓", drag.grabbed)

        // 指针离开 → 重新武装 → 再指回来就抓得住
        drag.update(AnchorRay(originM = eye, direction = Vec3.UP), pose, gripHeld = true)
        val grabbedAgain = drag.update(ray, pose, gripHeld = true)
        assertNull(grabbedAgain)
        assertTrue("指针离开过后必须能重新抓住", drag.grabbed)
    }

    @Test
    fun `拖动保持抓住时的径向距离`() {
        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        drag.update(ray, pose, gripHeld = true)
        val distanceAtGrab = (anchorPosition - eye).length()

        val moved = drag.update(turn(ray, 15f), pose, gripHeld = true)
        assertNotNull("抓住后每帧都应给出新位姿", moved)
        assertEquals(
            "新位置必须仍在同一条射线上、距离不变",
            distanceAtGrab.toDouble(),
            (moved!!.positionM - eye).length().toDouble(),
            1e-3,
        )
    }

    @Test
    fun `拖动是刚体旋转，且只由手的指向增量决定`() {
        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        drag.update(ray, pose, gripHeld = true)

        val startHeading = pose.attitude.rotate(Vec3.FORWARD)
        val turnedRay = turn(ray, 20f)
        val moved = drag.update(turnedRay, pose, gripHeld = true)!!
        val endHeading = moved.attitude.rotate(Vec3.FORWARD)

        // 判据不是"手转 20° 就转 20°"：`aligning` 取的是**最小旋转**（绕 dir₀×dir₁），
        // 抓住方向带 19° 俯角时这条轴不竖直，于是不同向量扫过的角度不同
        // （射线 18.87°、船头 17.80°）。把 20° 硬写进断言，会把正确实现判成错。
        // 真正该钉住的不变式是：船体整体按**同一个增量**旋转，且该增量把旧指向送到新指向。
        val delta = FlightQuat.aligning(ray.direction, turnedRay.direction)
        val expectedHeading = delta.rotate(startHeading)
        assertEquals(
            "船头必须等于'原船头乘上手的增量'（不是另算一个朝向）",
            0.0,
            NavSphereGeometry.angleBetweenDegrees(expectedHeading, endHeading).toDouble(),
            0.5,
        )
        assertEquals(
            "增量必须把抓住时的指向精确送到当前指向（否则模型会跟手打滑）",
            0.0,
            NavSphereGeometry.angleBetweenDegrees(
                delta.rotate(ray.direction), turnedRay.direction,
            ).toDouble(),
            1e-2,
        )
    }

    @Test
    fun `拖动是刚体旋转，不破坏姿态正交性`() {
        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        drag.update(ray, pose, gripHeld = true)
        val moved = drag.update(turn(ray, 20f), pose, gripHeld = true)!!

        val heading = moved.attitude.rotate(Vec3.FORWARD)
        val up = moved.attitude.rotate(Vec3.UP)
        // 不用 `Vec3.dot`：PICO SDK 的 Vector3 表面不稳定（同类问题见 NavSphereMesh 里的 lengthSquared）
        val headingUpDot = heading.x * up.x + heading.y * up.y + heading.z * up.z
        assertEquals("船头与船上方向必须仍然垂直（否则是缩放/剪切而非旋转）", 0.0,
            headingUpDot.toDouble(), 1e-3)
        assertEquals("前向必须是单位向量", 1.0, heading.length().toDouble(), 1e-3)
    }

    @Test
    fun `追踪丢失时保持抓住但不移动`() {
        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        drag.update(ray, pose, gripHeld = true)
        assertNull(drag.update(null, pose, gripHeld = true))
        assertTrue("追踪丢失不能顺手松手（否则模型会卡在半路）", drag.grabbed)
    }

    @Test
    fun `forceBegin 不判指向`() {
        val drag = NavAnchorDrag()
        // 指向正上方（完全没指着模型）：调试入口仍要抓住
        assertTrue(drag.forceBegin(AnchorRay(originM = eye, direction = Vec3.UP), pose))
        assertTrue(drag.grabbed)
    }

    @Test
    fun `forceBegin 对退化射线返回 false`() {
        val drag = NavAnchorDrag()
        assertFalse(drag.forceBegin(AnchorRay(originM = eye, direction = Vec3.ZERO), pose))
        assertFalse(drag.grabbed)
    }

    @Test
    fun `reset 回到从未抓过的状态`() {        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        drag.update(ray, pose, gripHeld = true)
        drag.reset()
        assertFalse(drag.grabbed)
        // reset 之后"指针还在模型上"也能立刻抓（场景切换不该要求玩家先挪开手）
        drag.update(ray, pose, gripHeld = true)
        assertTrue(drag.grabbed)
    }

    @Test
    fun `水平转动手柄会让模型平移`() {
        val drag = NavAnchorDrag()
        val ray = AnchorRay(originM = eye, direction = anchorPosition - eye)
        drag.update(ray, pose, gripHeld = true)
        val moved = drag.update(turn(ray, 20f), pose, gripHeld = true)!!
        val shift = (moved.positionM - anchorPosition).length()
        assertTrue("换指向后模型必须离开原位（实际位移 ${shift}m）", shift > 0.1f)
    }

    // ---------------------------------------------------------------- 抓握门控

    @Test
    fun `停稳且可见时允许抓握`() {
        assertTrue(
            anchorGripAllowed(
                gripPressed = true,
                anchorVisible = true,
                shipStationary = true,
                hubGrabbed = false,
            ),
        )
    }

    @Test
    fun `飞船没停稳时不允许抓握`() {
        // 负责人 2026-11-04：飞行期间禁止抓握调整，否则"一边转向一边重标定"两条路径同时写姿态
        assertFalse(
            "飞行中必须抓不到",
            anchorGripAllowed(
                gripPressed = true,
                anchorVisible = true,
                shipStationary = false,
                hubGrabbed = false,
            ),
        )
    }

    @Test
    fun `标定物隐藏时不允许抓握`() {
        assertFalse(
            "看不见的模型不该被抓",
            anchorGripAllowed(
                gripPressed = true,
                anchorVisible = false,
                shipStationary = true,
                hubGrabbed = false,
            ),
        )
    }

    @Test
    fun `中央球被同一个握持键抓走时不抢`() {
        assertFalse(
            anchorGripAllowed(
                gripPressed = true,
                anchorVisible = true,
                shipStationary = true,
                hubGrabbed = true,
            ),
        )
    }

    @Test
    fun `没按握持键就不抓`() {
        assertFalse(
            anchorGripAllowed(
                gripPressed = false,
                anchorVisible = true,
                shipStationary = true,
                hubGrabbed = false,
            ),
        )
    }

    /** 把射线方向绕世界 +Y 转 [degrees]（模拟玩家水平转手）。 */
    private fun turn(ray: AnchorRay, degrees: Float): AnchorRay {
        val radians = Math.toRadians(degrees.toDouble())
        val cosValue = kotlin.math.cos(radians).toFloat()
        val sinValue = kotlin.math.sin(radians).toFloat()
        val direction =
            Vec3(
                ray.direction.x * cosValue + ray.direction.z * sinValue,
                ray.direction.y,
                -ray.direction.x * sinValue + ray.direction.z * cosValue,
            )
        return ray.copy(direction = direction)
    }
}
