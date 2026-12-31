package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-TEST 写入去重不能改变跟随、裁切、组件替换或失败重试的结果。 */
class HudTransformWriterTest {
    private data class Target(val name: String)
    private val writer = HudTransformWriter<Target>()
    private val target = Target("panel")
    private val pose = HudPanelPose(Vec3.FORWARD, Vec3.RIGHT, Vec3.UP)
    private var writes = 0

    private fun record(
        component: Target? = target,
        input: HudPanelPose = pose,
        width: Float = 1f,
        height: Float = 1f,
        offset: Float = 0f,
    ) = writer.write(component, input, width, height, offset) { writes++ }

    @Test fun equalGeometryMayBeReusedOnlyOnTheSameComponent() {
        record()
        repeat(100) { record(input = pose.copy()) }
        assertEquals(1, writes)
        val other = target.copy()
        record(other)
        record(other)
        assertEquals(2, writes)
        record(null)
        record(other)
        writer.invalidate()
        record(other)
        assertEquals(4, writes)
    }

    @Test fun eachTransformInputIsSignificantEvenAtOneFloatStep() {
        record()
        val next = Math.nextUp(1f)
        record(width = next)
        record(width = next, height = next)
        record(width = next, height = next, offset = 0.001f)
        assertEquals(4, writes)
        record()
        val moved = pose.copy(centerM = Vec3(0f, 0f, -next))
        val turned = moved.copy(toEye = Vec3.FORWARD)
        record(input = moved)
        record(input = turned)
        record(input = turned.copy(upAxis = Vec3.RIGHT))
        assertEquals(8, writes)
    }

    @Test fun partialFailureCannotMakeEitherTheOldOrNewPoseReusable() {
        record()
        val moved = pose.copy(centerM = Vec3.RIGHT)
        for (retry in listOf(pose, moved)) {
            val failed = runCatching { writer.write(target, moved, 1f, 1f) { error("scale") } }
            assertTrue(failed.isFailure)
            record(input = retry)
            record(input = retry)
        }
        assertEquals(3, writes)
    }

    @Test fun dampedFollowAndPortalAnimationMatchEveryFrame() {
        val slot = HudPanelSlot.HUD_4
        var previous: HudPanelPose? = null
        var committed: Pair<HudPanelPose, HudPanelCrop>? = null
        repeat(600) { i ->
            val eye = Vec3(if (i in 140..240) 0.03f else 0f, 1.65f, 0f)
            val goal = hudDeckSlotPose(eye, slot, if (i in 240..320) 25f else 0f)
            val current = followHudPanelPose(previous, goal, 1f / 60f)
            previous = current
            val reveal = when (i) {
                in 40..69 -> (i - 40) / 30f
                in 70..329 -> 1f
                in 330..359 -> (360 - i) / 30f
                else -> 0f
            }
            val crop = hudPanelCrop(reveal, slot.side, 0.37f)
            writer.write(target, current, crop.widthM, 0.24f, crop.centerOffsetM) {
                committed = current to crop
                writes++
            }
            assertEquals("frame=$i", current to crop, committed)
        }
        assertTrue("writes=$writes", writes in 60..599)
    }
}
