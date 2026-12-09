package com.spacetraveler.tablet

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CockpitGearFollow] 的纯函数用例（JVM，无 SDK）。
 *
 * 锁的是用户 2026-12-08 第 4 条的三条口径：
 * 1. 虚影中心 = 右手掌心 + 手前方向 × 0.20 m（**不贴地**）；
 * 2. 捏合**上升沿**当帧确认，持续捏着不重复确认；
 * 3. 手不可用 / 越界时不确认，且给出降级读数（不偷偷放到别处）。
 */
class CockpitGearFollowTest {

    /** 眼位（原点高处，与手相距约 0.5 m）。 */
    private val eyeM = Vec3(0f, 1.6f, 0f)

    @Test
    fun `中心在掌心沿手前方向前方二十厘米`() {
        val follow = CockpitGearFollow()
        val palm = Vec3(0f, 1.4f, -0.5f)
        // 指尖朝 −Z（正前方）伸出 0.10 m
        val hand = rightHand(palm = palm, tip = Vec3(0f, 1.4f, -0.6f))
        val step = follow.update(hand = hand, pinch = false, eyeM = eyeM)
        val center = step.centerM
        assertNotNull("手可用时必须有中心", center)
        assertEquals("X 不变", palm.x, center!!.x, 1e-4f)
        assertEquals("Y 不贴地：保持手的水平高度", palm.y, center.y, 1e-4f)
        assertEquals("沿手前方向推 0.20 m", palm.z - 0.20f, center.z, 1e-4f)
        assertTrue("掌心在眼前 0.5 m ⇒ 中心落在可放置范围内", step.valid)
    }

    @Test
    fun `捏合上升沿当帧确认_持续捏着不重复确认`() {
        val follow = CockpitGearFollow()
        val hand = rightHand(palm = Vec3(0f, 1.4f, -0.5f), tip = Vec3(0f, 1.4f, -0.6f))
        assertFalse("第一帧没捏", follow.update(hand, pinch = false, eyeM = eyeM).confirmed)
        assertTrue("上升沿确认", follow.update(hand, pinch = true, eyeM = eyeM).confirmed)
        assertFalse("持续捏着不再确认", follow.update(hand, pinch = true, eyeM = eyeM).confirmed)
        assertFalse("松手不确认", follow.update(hand, pinch = false, eyeM = eyeM).confirmed)
        assertTrue("再捏一次又是上升沿", follow.update(hand, pinch = true, eyeM = eyeM).confirmed)
    }

    @Test
    fun `手部不可用时没有中心_并给出降级读数`() {
        val follow = CockpitGearFollow()
        val step = follow.update(hand = null, pinch = true, eyeM = eyeM)
        assertNull("没有手就没有跟手中心（调用方必须退回射线）", step.centerM)
        assertFalse("手不可用时捏合不确认", step.confirmed)
        assertEquals(CockpitGearFollow.NO_HAND_NOTE, step.note)
        assertNull("越界 / 不可用时确认路径读到的中心也必须是空", follow.centerM)
    }

    @Test
    fun `有掌心但没有指尖时也判手部不可用`() {
        val follow = CockpitGearFollow()
        val hand =
            HandFrame(
                side = HandSide.RIGHT,
                joints =
                    mapOf(
                        HandJointKind.PALM to HandJointPose(Vec3(0f, 1.4f, -0.5f), FlightQuat.IDENTITY),
                    ),
                source = HandSource.HAND_TRACKING,
            )
        val step = follow.update(hand = hand, pinch = true, eyeM = eyeM)
        assertNull(step.centerM)
        assertEquals(CockpitGearFollow.NO_FORWARD_NOTE, step.note)
        assertFalse(step.confirmed)
    }

    @Test
    fun `越界时虚影转红且捏合不确认`() {
        val follow = CockpitGearFollow()
        // 手在眼前 6 m（超过 MAX_REACH_M = 4 m）
        val hand = rightHand(palm = Vec3(0f, 1.6f, -6f), tip = Vec3(0f, 1.6f, -6.1f))
        val step = follow.update(hand = hand, pinch = true, eyeM = eyeM)
        assertFalse("超出可放置距离", step.valid)
        assertFalse("越界时捏合不确认", step.confirmed)
        assertNull("越界时不给确认路径落点", step.centerM)
        assertTrue("必须给出原因", step.note.isNotEmpty())
    }

    @Test
    fun `reset 之后第一次捏合重新算上升沿`() {
        val follow = CockpitGearFollow()
        val hand = rightHand(palm = Vec3(0f, 1.4f, -0.5f), tip = Vec3(0f, 1.4f, -0.6f))
        follow.update(hand, pinch = true, eyeM = eyeM)
        assertFalse("捏着不放时不是上升沿", follow.update(hand, pinch = true, eyeM = eyeM).confirmed)
        follow.reset()
        assertTrue("reset 后重新算上升沿", follow.update(hand, pinch = true, eyeM = eyeM).confirmed)
    }

    @Test
    fun `降级读数只在变化时取走一次`() {
        val follow = CockpitGearFollow()
        follow.update(hand = null, pinch = false, eyeM = eyeM)
        assertEquals("第一次变化要取走", CockpitGearFollow.NO_HAND_NOTE, follow.consumeNoteLog())
        assertNull("内容没变就不再打", follow.consumeNoteLog())
        follow.update(
            hand = rightHand(palm = Vec3(0f, 1.4f, -0.5f), tip = Vec3(0f, 1.4f, -0.6f)),
            pinch = false,
            eyeM = eyeM,
        )
        assertEquals("恢复正常也要打一行（空串代表就绪）", "", follow.consumeNoteLog())
    }

    /**
     * 造一只右手：掌心 + 中指指尖（其余关节不需要）。
     *
     * @param palm 掌心（Stage 米）
     * @param tip 中指指尖（Stage 米）
     */
    private fun rightHand(palm: Vec3, tip: Vec3): HandFrame =
        HandFrame(
            side = HandSide.RIGHT,
            joints =
                mapOf(
                    HandJointKind.PALM to HandJointPose(palm, FlightQuat.IDENTITY),
                    HandJointKind.MIDDLE_TIP to HandJointPose(tip, FlightQuat.IDENTITY),
                ),
            source = HandSource.HAND_TRACKING,
        )
}
