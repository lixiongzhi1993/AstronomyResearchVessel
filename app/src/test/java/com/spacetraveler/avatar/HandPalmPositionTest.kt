package com.spacetraveler.avatar

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `HandFrame.palmM` / [palmPositionOf] 的口径锁（BUG-0305）。
 *
 * ## 这条用例为什么存在
 *
 * 真机上出现过"手势分类器判出握拳、四个抓握适配器 `手贴到` 0 条"：
 * 分类器走「PALM → 五掌骨平均」，抓握走「PALM → 腕」。同一条手部数据因此可以给出
 * **两个不同的掌心**，而腕在掌心后方 4–6 cm —— 恰好是抓握容差（9.5 cm）里最要命的那几厘米。
 *
 * 这里锁三件事：
 * 1. 有 `PALM` 时两种取法必须给出同一个点；
 * 2. `PALM` 缺失时必须用五掌骨平均，**不能**退回腕；
 * 3. 掌骨少于 3 个时返回 `null`（宁可判"没有掌心"，也不要拿腕冒充）。
 */
class HandPalmPositionTest {

    /** 造一个只含给定关节的帧（其余关节不填，模拟平台只给部分关节）。 */
    private fun frameOf(joints: Map<HandJointKind, Vec3>): HandFrame =
        HandFrame(
            side = HandSide.RIGHT,
            joints =
                joints.mapValues { (_, position) ->
                    HandJointPose(positionM = position, rotation = FlightQuat.IDENTITY)
                },
            source = HandSource.HAND_TRACKING,
        )

    @Test
    fun `有 PALM 时直接用 PALM`() {
        val palm = Vec3(0.10f, 1.20f, -0.50f)
        val frame =
            frameOf(
                mapOf(
                    HandJointKind.PALM to palm,
                    // 掌骨故意放在别处：只要 PALM 在，就不该被平均结果影响
                    HandJointKind.INDEX_METACARPAL to Vec3(0.20f, 1.20f, -0.50f),
                    HandJointKind.LITTLE_METACARPAL to Vec3(0.00f, 1.20f, -0.50f),
                    HandJointKind.MIDDLE_METACARPAL to Vec3(0.10f, 1.20f, -0.50f),
                ),
            )
        val result = frame.palmM
        assertNotNull(result)
        assertEquals(palm.x, result!!.x, 1e-6f)
        assertEquals(palm.y, result.y, 1e-6f)
        assertEquals(palm.z, result.z, 1e-6f)
    }

    @Test
    fun `PALM 缺失时取五掌骨平均而不是腕`() {
        val wrist = Vec3(0f, 1.15f, -0.40f)
        val frame =
            frameOf(
                mapOf(
                    HandJointKind.WRIST to wrist,
                    HandJointKind.THUMB_METACARPAL to Vec3(0.02f, 1.20f, -0.50f),
                    HandJointKind.INDEX_METACARPAL to Vec3(0.03f, 1.20f, -0.50f),
                    HandJointKind.MIDDLE_METACARPAL to Vec3(0.01f, 1.20f, -0.50f),
                    HandJointKind.RING_METACARPAL to Vec3(-0.01f, 1.20f, -0.50f),
                    HandJointKind.LITTLE_METACARPAL to Vec3(-0.02f, 1.20f, -0.50f),
                ),
            )
        val result = frame.palmM
        assertNotNull("五个掌骨齐全时必须能算出掌心", result)
        // 五掌骨 x 的平均 = (0.02+0.03+0.01-0.01-0.02)/5 = 0.006
        assertEquals("掌心不能被腕拉走", 0.006f, result!!.x, 1e-5f)
        assertEquals(1.20f, result.y, 1e-5f)
        assertEquals(-0.50f, result.z, 1e-5f)
    }

    @Test
    fun `掌骨不足三个时判没有掌心`() {
        val frame =
            frameOf(
                mapOf(
                    HandJointKind.WRIST to Vec3(0f, 1.15f, -0.40f),
                    HandJointKind.INDEX_METACARPAL to Vec3(0.03f, 1.20f, -0.50f),
                    HandJointKind.MIDDLE_METACARPAL to Vec3(0.01f, 1.20f, -0.50f),
                ),
            )
        assertNull("只有两颗掌骨时不要拿平均值冒充掌心", frame.palmM)
    }

    @Test
    fun `没有任何手心关节时返回 null`() {
        val frame = frameOf(mapOf(HandJointKind.WRIST to Vec3(0f, 1.15f, -0.40f)))
        assertNull("只有腕不算有掌心（这条保证抓握不会悄悄用腕判定）", frame.palmM)
    }

    @Test
    fun `palmPositionOf 与 HandFrame 属性同源`() {
        val joints =
            mapOf(
                HandJointKind.PALM to
                    HandJointPose(positionM = Vec3(0.1f, 1.2f, -0.5f), rotation = FlightQuat.IDENTITY),
            )
        val frame = HandFrame(HandSide.LEFT, joints, HandSource.HAND_TRACKING)
        assertEquals(palmPositionOf(joints)!!.x, frame.palmM!!.x, 1e-6f)
    }
}
