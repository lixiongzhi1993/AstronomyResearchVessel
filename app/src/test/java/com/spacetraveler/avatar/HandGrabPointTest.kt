package com.spacetraveler.avatar

import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureSynthesis
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `HandFrame.grabPointM` 的口径锁：**抓握判定点是真实掌心**（BUG-0328 根因 A）。
 *
 * ## 为什么这条用例存在
 *
 * 2026-12-09 真机：手（掌）贴在模型上仍然抓不到，而抓握体积就画在模型上。
 * 代码审查发现座舱与望远镜喂的是 `wrist.positionM`，其余五个模块喂的是掌心 ——
 * 同一次抓握存在**两个判定点**，腕在掌心后方 4–6 cm。日志只打"距=xx cm"，
 * 看不出点本身取错了。
 *
 * 所以这里锁四件事：
 * 1. 手部追踪取掌心（`PALM`），不是腕；
 * 2. 手部追踪缺掌心时判 **null**（不拿腕冒充，否则偏移会悄悄回来）；
 * 3. 手柄只有腕位姿，而那个位姿**就是握持点**（掌心）—— 不能要求掌心，否则手柄用户抓不到任何东西；
 * 4. 调试注入（合成 26 关节）与手部追踪同一口径。
 */
class HandGrabPointTest {

    /** 造一个只含给定关节的帧。 */
    private fun frameOf(
        source: HandSource,
        joints: Map<HandJointKind, Vec3>,
    ): HandFrame =
        HandFrame(
            side = HandSide.RIGHT,
            joints = joints.mapValues { (_, position) -> HandJointPose(position, FlightQuat.IDENTITY) },
            source = source,
        )

    @Test
    fun `手部追踪取掌心而不是腕`() {
        val palm = Vec3(0.10f, 1.20f, -0.60f)
        val wrist = Vec3(0.10f, 1.20f, -0.54f)
        val frame =
            frameOf(
                source = HandSource.HAND_TRACKING,
                joints =
                    mapOf(
                        HandJointKind.PALM to palm,
                        HandJointKind.WRIST to wrist,
                    ),
            )
        val point = frame.grabPointM
        assertNotNull(point)
        assertEquals("判定点必须是 PALM", palm.x, point!!.x, 1e-6f)
        assertEquals(palm.z, point.z, 1e-6f)
        assertTrue("判定点不能退回腕", point.z < wrist.z - 1e-3f)
    }

    @Test
    fun `手部追踪没有掌心时不拿腕冒充`() {
        val frame =
            frameOf(
                source = HandSource.HAND_TRACKING,
                joints = mapOf(HandJointKind.WRIST to Vec3(0.10f, 1.20f, -0.54f)),
            )
        assertNull("只有腕时必须判没有判定点（BUG-0328：腕冒充掌心就是偏移的来源）", frame.grabPointM)
    }

    @Test
    fun `手柄位姿即握持点`() {
        val grip = Vec3(-0.20f, 1.10f, -0.35f)
        val frame =
            frameOf(
                source = HandSource.CONTROLLER,
                joints = mapOf(HandJointKind.WRIST to grip),
            )
        val point = frame.grabPointM
        assertNotNull("手柄没有手指关节，判定点必须退回握持点，否则手柄用户抓不到任何东西", point)
        assertEquals(grip.x, point!!.x, 1e-6f)
        assertEquals(grip.y, point.y, 1e-6f)
        assertEquals(grip.z, point.z, 1e-6f)
    }

    @Test
    fun `调试注入与手部追踪同一口径`() {
        val palm = Vec3(0.22f, 1.25f, -0.38f)
        val frame = HandGestureSynthesis.frame(HandGesture.FIST, palmM = palm, side = HandSide.RIGHT)
        assertEquals(HandSource.INJECTED, frame.source)
        val point = frame.grabPointM
        assertNotNull(point)
        // 合成帧有完整 26 关节，所以判定点落在握持腔（指根 + 前推），比掌心更靠前
        assertEquals("侧向仍应与掌心对齐", palm.x, point!!.x, 0.02f)
        assertTrue("判定点必须在掌前方（合成手的指根在 −Z 侧），实际 $point", point.z < palm.z)
    }

    /**
     * BUG-0333：平台在追踪尚未建立时会给"26 关节全压在 Stage 原点"的占位帧。
     *
     * 它会被分类器读成"四指全蜷 → 握拳"，抢走控制权，并把判定点变成世界原点
     * （真机日志：`左手=掌((0.00, 0.00, 0.00)) 距=88.5cm`）。这种帧必须判"没有手"。
     */
    @Test
    fun `全零占位手不算被追踪到`() {
        val joints =
            HandJointKind.entries.associateWith { Vec3.ZERO }
        val ghost = frameOf(HandSource.HAND_TRACKING, joints)
        assertFalse("26 关节全重合在 Stage 原点 = 占位帧，不能当手用", ghost.isTracked)
    }

    /**
     * BUG-0331：判定点是**握持腔**（指根连线），不是掌心。
     *
     * 用户 2026-12-09 真机："手在推杆前方约 10 cm" —— 掌心在杆后侧，拿掌心去够杆
     * 就得把手往前顶一个"掌心→指根"的距离。
     */
    @Test
    fun `有指根关节时判定点落在握持腔而不是掌心`() {
        val palm = Vec3(0.10f, 1.20f, -0.60f)
        // 四个指根在掌前一排（-Z 是前方），距掌心约 5 cm
        val knuckleZ = palm.z - 0.05f
        val frame =
            frameOf(
                source = HandSource.HAND_TRACKING,
                joints =
                    mapOf(
                        HandJointKind.PALM to palm,
                        HandJointKind.INDEX_PROXIMAL to Vec3(palm.x - 0.03f, palm.y, knuckleZ),
                        HandJointKind.MIDDLE_PROXIMAL to Vec3(palm.x - 0.01f, palm.y, knuckleZ),
                        HandJointKind.RING_PROXIMAL to Vec3(palm.x + 0.01f, palm.y, knuckleZ),
                        HandJointKind.LITTLE_PROXIMAL to Vec3(palm.x + 0.03f, palm.y, knuckleZ),
                    ),
            )
        val point = frame.grabPointM
        assertNotNull(point)
        // 必须比掌心更靠前（-Z），且总量在"掌心→指根 5 cm + 前推 3 cm"附近
        assertTrue("判定点必须在掌前方（-Z），实际 $point", point!!.z < palm.z - 0.05f)
        assertEquals("侧向不能被指根的对称平均带偏", palm.x, point.x, 1e-4f)
        assertEquals("高度不该跳", palm.y, point.y, 1e-4f)
        assertEquals(0.08f, palm.z - point.z, 1e-3f)
    }

    /** 指根不足 3 个时退回掌心：不拿单根手指的偏差当整只手。 */
    @Test
    fun `指根不足时判定点退回掌心`() {
        val palm = Vec3(0.10f, 1.20f, -0.60f)
        val frame =
            frameOf(
                source = HandSource.HAND_TRACKING,
                joints =
                    mapOf(
                        HandJointKind.PALM to palm,
                        HandJointKind.INDEX_PROXIMAL to Vec3(palm.x, palm.y, palm.z - 0.05f),
                    ),
            )
        assertEquals(palm.z, frame.grabPointM!!.z, 1e-6f)
    }

    @Test
    fun `真手一帧一定被判定为已追踪`() {
        val frame =
            frameOf(
                source = HandSource.HAND_TRACKING,
                joints =
                    mapOf(
                        HandJointKind.PALM to Vec3(0.10f, 1.20f, -0.60f),
                        HandJointKind.WRIST to Vec3(0.12f, 1.18f, -0.55f),
                        HandJointKind.INDEX_TIP to Vec3(0.10f, 1.21f, -0.68f),
                    ),
            )
        assertTrue(frame.isTracked)
    }

    @Test
    fun `手柄单关节离原点足够远也算已追踪`() {
        val frame =
            frameOf(
                source = HandSource.CONTROLLER,
                joints = mapOf(HandJointKind.WRIST to Vec3(-0.20f, 1.10f, -0.35f)),
            )
        assertTrue("手柄只有一个腕位姿，不能因为关节重合就判无效", frame.isTracked)
    }
}
