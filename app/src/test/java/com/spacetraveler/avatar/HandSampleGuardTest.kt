package com.spacetraveler.avatar

import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureSynthesis
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandSampleGuardTest {
    private val guard = HandSampleGuard()
    private val right = HandGestureSynthesis.frame(HandGesture.FIST).copy(source = HandSource.HAND_TRACKING)

    @Test fun frozenSkeletonExpiresPerSideAndAnyNewJointMotionRecoversImmediately() {
        assertTrue(guard.accept(right, 0L))
        assertTrue(guard.accept(right.copy(joints = right.joints.toMap()), 1_499_000_000L))
        assertFalse(guard.accept(right, 1_500_000_000L))
        assertTrue(guard.accept(right.copy(side = HandSide.LEFT), 2_000_000_000L))
        assertFalse(guard.accept(right, 30_000_000_000L))
        val joint = right.joints.keys.first()
        val pose = right.joints.getValue(joint)
        val changed = pose.copy(positionM = pose.positionM + Vec3.RIGHT * 0.000001f)
        assertTrue(guard.accept(right.copy(joints = right.joints + (joint to changed)), 30_000_000_001L))
        guard.reset()
        assertTrue(guard.accept(right, 32_000_000_000L))
    }

    @Test fun brokenPosesRejectedWhileInjectedFramesHaveNoTimeout() {
        val bad = right.joints.mapValues { it.value.copy(positionM = Vec3(Float.NaN, 1f, 2f)) }
        assertFalse(guard.accept(right.copy(joints = bad), 0L))
        assertFalse(guard.accept(right.copy(joints = right.joints.mapValues { it.value.copy(positionM = Vec3.RIGHT) }), 0L))
        val injected = right.copy(source = HandSource.INJECTED)
        assertTrue(guard.accept(injected, 0L))
        assertTrue(guard.accept(injected, 40_000_000_000L))
    }

    @Test fun permissionCanArriveAfterControllerStartupFailureWithoutRecreatingSource() {
        for (throws in listOf(false, true)) {
            var granted = false
            var stopped = false
            var starts = 0
            val source = object : HandJointSource {
                override val label = "test"
                override fun start(): Boolean {
                    starts++
                    if (throws) error("controller unavailable")
                    return false
                }
                override fun sample() = if (granted && !stopped) listOf(right) else emptyList()
                override fun stop() { stopped = true }
            }.startForSampling { assertFalse(it.getOrDefault(false)) }
            assertTrue(source.sample().isEmpty())
            granted = true
            assertTrue(source.sample() == listOf(right))
            assertTrue(starts == 1)
            source.stop()
            assertTrue(source.sample().isEmpty())
        }
    }
}
