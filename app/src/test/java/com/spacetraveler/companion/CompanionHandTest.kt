package com.spacetraveler.companion

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureSynthesis
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 蜂鸟的两种玩家手势（`CompanionHand.kt`）。
 *
 * 全部用**合成 26 关节**（`HandGestureSynthesis`）走产品分类器，不手搓阈值：
 * 这样"手势成立 / 不成立"的判据与舱内抓握、手枪指向是同一份实现，
 * 调参时不会出现两套口径（BUG-0302 / BUG-0305）。
 *
 * ## 关于"掌心朝上"怎么造
 *
 * `HandGestureSynthesis` 只保证手形（手指伸直 / 蜷缩），关节全落在一个平面里，
 * 而"哪一面是掌心"由**拇指侧**决定。所以测试里沿掌心的竖平面镜像一次 X，
 * 就把"掌心朝下"翻成"掌心朝上"（这条正是 `palmarNormalM` 的判据来源）。
 */
class CompanionHandTest {

    @Test
    fun `掌心朝上的张开手识别为落手`() {
        val frame = palmUp(HandGesture.OPEN_PALM)
        val target = CompanionHandGesture.classify(frame)
        assertNotNull("掌心朝上的张开手应被识别", target)
        assertEquals(CompanionHandKind.PALM_UP, target!!.kind)
        // 落点就是掌心（不是腕、不是指尖）：鸟要站在掌心里
        assertEquals(frame.palmM!!.x, target.pointM.x, 1e-4f)
        assertEquals(frame.palmM!!.y, target.pointM.y, 1e-4f)
        assertEquals(frame.palmM!!.z, target.pointM.z, 1e-4f)
        // 法线朝上：掌心向上时 dot(+Y) 接近 1
        assertTrue("掌心法线应朝上，实际 dot=${Vec3.dot(target.normalM, Vec3.UP)}", Vec3.dot(target.normalM, Vec3.UP) > 0.9f)
    }

    @Test
    fun `掌心朝下的张开手可落手背`() {
        // 同一只手不镜像：拇指侧反了 ⇒ 法线朝下，鸟不该落到手背上
        val frame = HandGestureSynthesis.frame(HandGesture.OPEN_PALM, side = HandSide.RIGHT)
        val normal = CompanionHandGesture.palmarNormalM(frame)
        assertNotNull("关节齐全时应能求出法线", normal)
        assertTrue("这一面的法线应朝下，实际 dot=${Vec3.dot(normal!!, Vec3.UP)}", Vec3.dot(normal, Vec3.UP) < -0.9f)
        assertEquals(CompanionHandKind.BACK_UP, CompanionHandGesture.classify(frame)?.kind)
    }

    @Test
    fun `握拳伸出食指识别为绕指`() {
        // GUN_AIM = 食指伸直、中指 / 无名指 / 小指蜷缩、拇指伸开：正是"握拳伸出食指"
        val frame = HandGestureSynthesis.frame(HandGesture.GUN_AIM, side = HandSide.RIGHT)
        val target = CompanionHandGesture.classify(frame)
        assertNotNull("握拳伸出食指应被识别", target)
        assertEquals(CompanionHandKind.INDEX_POINT, target!!.kind)
        val tip = frame.joints[HandJointKind.INDEX_TIP]!!.positionM
        assertEquals(tip.x, target.pointM.x, 1e-4f)
        assertEquals(tip.y, target.pointM.y, 1e-4f)
        assertEquals(tip.z, target.pointM.z, 1e-4f)
        assertEquals("指向手势没有掌心法线", Vec3.ZERO.x, target.normalM.x, 1e-6f)
    }

    @Test
    fun `握拳与剑指都不算蜂鸟手势`() {
        for (gesture in listOf(HandGesture.FIST, HandGesture.SWORD, HandGesture.NONE)) {
            assertNull(
                "$gesture 不应被蜂鸟当成落手或绕指",
                CompanionHandGesture.classify(HandGestureSynthesis.frame(gesture, side = HandSide.RIGHT)),
            )
        }
    }

    @Test
    fun `没有手与手柄来源都不识别`() {
        assertNull("空帧", CompanionHandGesture.classify(null))
        assertNull(
            "空关节",
            CompanionHandGesture.classify(
                HandFrame(side = HandSide.RIGHT, joints = emptyMap(), source = HandSource.INJECTED),
            ),
        )
        // 手柄只有腕位姿：不能拿它猜手势（与分类器同一条口径）
        val controller =
            HandFrame(
                side = HandSide.RIGHT,
                joints =
                    mapOf(
                        HandJointKind.WRIST to
                            HandJointPose(positionM = Vec3(0.2f, 1.2f, -0.4f), rotation = com.spacetraveler.math.FlightQuat.IDENTITY),
                    ),
                source = HandSource.CONTROLLER,
            )
        assertNull("手柄帧", CompanionHandGesture.classify(controller))
    }

    @Test
    fun `落点在掌心上方一厘米`() {
        val palm = Vec3(0.2f, 1.2f, -0.4f)
        val land = CompanionHandGesture.landPointM(palm)
        assertEquals(palm.x, land.x, 1e-6f)
        assertEquals(palm.z, land.z, 1e-6f)
        assertEquals(CompanionHandGesture.PALM_LAND_UP_M, land.y - palm.y, 1e-6f)
    }

    @Test
    fun `绕指目标在指尖水平半径与上方高度上`() {
        val tip = Vec3(0.1f, 1.3f, -0.5f)
        val at0 = CompanionHandGesture.orbitPointM(tip, 0f)
        assertEquals(tip.x + CompanionHandGesture.FINGER_ORBIT_RADIUS_M, at0.x, 1e-4f)
        assertEquals(tip.z, at0.z, 1e-4f)
        assertEquals(tip.y + CompanionHandGesture.FINGER_ORBIT_HEIGHT_M, at0.y, 1e-4f)
        // 转 90°：落到 +Z 一侧，水平半径不变
        val at90 = CompanionHandGesture.orbitPointM(tip, (PI / 2).toFloat())
        assertEquals(tip.x, at90.x, 1e-4f)
        assertEquals(tip.z + CompanionHandGesture.FINGER_ORBIT_RADIUS_M, at90.z, 1e-4f)
        val radius = Math.hypot((at90.x - tip.x).toDouble(), (at90.z - tip.z).toDouble()).toFloat()
        assertEquals(CompanionHandGesture.FINGER_ORBIT_RADIUS_M, radius, 1e-4f)
    }

    @Test
    fun `左右手镜像的法线符号相反`() {
        val right = HandGestureSynthesis.frame(HandGesture.OPEN_PALM, side = HandSide.RIGHT)
        val asLeft = right.copy(side = HandSide.LEFT)
        val rightNormal = CompanionHandGesture.palmarNormalM(right)!!
        val leftNormal = CompanionHandGesture.palmarNormalM(asLeft)!!
        assertEquals("同一份几何换手必须翻号（否则左手掌心向上会被判成向下）", -1f, Vec3.dot(rightNormal, leftNormal), 1e-4f)
    }

    /**
     * 造一只**掌心朝上**的合成手：先合成指定手形，再沿掌心竖平面镜像 X。
     *
     * @param gesture 想要的 26 关节手形
     * @return 右手的掌心朝上帧（关节位置为 Stage 量，测试只看相对几何）
     */
    private fun palmUp(gesture: HandGesture): HandFrame {
        val base = HandGestureSynthesis.frame(gesture, side = HandSide.RIGHT)
        val axisX = base.palmM?.x ?: 0f
        return base.copy(
            joints =
                base.joints.mapValues { (_, joint) ->
                    joint.copy(
                        positionM =
                            Vec3(
                                axisX * 2f - joint.positionM.x,
                                joint.positionM.y,
                                joint.positionM.z,
                            ),
                    )
                },
        )
    }
}
