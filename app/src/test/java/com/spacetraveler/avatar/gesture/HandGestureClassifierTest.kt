package com.spacetraveler.avatar.gesture

import com.spacetraveler.avatar.HandSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * [HandGestureClassifier] + [HandGestureSynthesis]：合成关节 → 分类回同一个手势。
 *
 * 这是"手势语义"的唯一回归锁：阈值若被调坏，合成手会先失败，而不是等到真机上
 * 抓不住东西才发现。
 */
class HandGestureClassifierTest {

    private fun recognized(gesture: HandGesture): HandGestureEvidence =
        HandGestureClassifier.classify(HandGestureSynthesis.frame(gesture))

    @Test
    fun `合成张掌被判为张掌`() {
        assertEquals(HandGesture.OPEN_PALM, recognized(HandGesture.OPEN_PALM).gesture)
    }

    @Test
    fun `合成握拳被判为握拳`() {
        val evidence = recognized(HandGesture.FIST)
        assertEquals(HandGesture.FIST, evidence.gesture)
        assertEquals(FingerPose.CURLED, evidence.indexPose)
        assertEquals(FingerPose.CURLED, evidence.littlePose)
    }

    @Test
    fun `合手枪指向被判为指向且食指尖朝前`() {
        val evidence = recognized(HandGesture.GUN_AIM)
        assertEquals(HandGesture.GUN_AIM, evidence.gesture)
        assertEquals(FingerPose.EXTENDED, evidence.indexPose)
        assertEquals(FingerPose.EXTENDED, evidence.thumbPose)
        val direction = evidence.indexDirection
        assertNotNull(direction)
        // 合成手的手指朝向局部 −Z；Stage 坐标下 −Z 是正前方
        assertTrue("食指应指向 −Z，实际 ${direction!!.describe()}", direction.z < -0.9f)
    }

    @Test
    fun `合手枪确认被判为确认且拇指并拢`() {
        val evidence = recognized(HandGesture.GUN_CONFIRM)
        assertEquals(HandGesture.GUN_CONFIRM, evidence.gesture)
        assertEquals(FingerPose.EXTENDED, evidence.indexPose)
        assertEquals(FingerPose.CURLED, evidence.thumbPose)
        assertTrue(
            "拇指尖应贴近食指根部，实际比例 ${evidence.thumbToIndexBaseRatio}",
            evidence.thumbToIndexBaseRatio < 0.45f,
        )
    }

    @Test
    fun `合捏合被判为捏合`() {
        val evidence = recognized(HandGesture.PINCH)
        assertEquals(HandGesture.PINCH, evidence.gesture)
        assertTrue(
            "拇指尖与食指尖应对上，实际比例 ${evidence.thumbToIndexTipRatio}",
            evidence.thumbToIndexTipRatio < 0.32f,
        )
    }

    @Test
    fun `左手镜像后仍被判为同一手势`() {
        val frame = HandGestureSynthesis.frame(HandGesture.GUN_AIM, side = HandSide.LEFT)
        assertEquals(HandGesture.GUN_AIM, HandGestureClassifier.classify(frame).gesture)
    }

    @Test
    fun `手柄帧没有手指关节时不给手势`() {
        val controllerFrame =
            com.spacetraveler.avatar.HandFrame(
                side = HandSide.RIGHT,
                joints =
                    mapOf(
                        com.spacetraveler.avatar.HandJointKind.WRIST to
                            com.spacetraveler.avatar.HandJointPose(
                                positionM = com.spacetraveler.math.Vec3(0f, 1f, 0f),
                                rotation = com.spacetraveler.math.FlightQuat.IDENTITY,
                            ),
                    ),
                source = com.spacetraveler.avatar.HandSource.CONTROLLER,
            )
        assertEquals(HandGesture.NONE, HandGestureClassifier.classify(controllerFrame).gesture)
    }

    @Test
    fun `空帧不给手势`() {
        assertEquals(HandGesture.NONE, HandGestureClassifier.classify(null).gesture)
    }

    @Test
    fun `尺度落在人类手掌范围内`() {
        for (gesture in HandGesture.entries) {
            val evidence = recognized(gesture)
            assertTrue("${gesture.name} 尺度=${evidence.scaleM}", evidence.scaleM in 0.04f..0.18f)
        }
    }

    @Test
    fun `捏合与手枪确认不会互相误判`() {
        val pinch = recognized(HandGesture.PINCH)
        val confirm = recognized(HandGesture.GUN_CONFIRM)
        assertTrue(
            "捏合的距离比例应明显小于确认：${pinch.thumbToIndexTipRatio} vs ${confirm.thumbToIndexTipRatio}",
            abs(pinch.thumbToIndexTipRatio - confirm.thumbToIndexTipRatio) > 0.25f,
        )
    }
}
