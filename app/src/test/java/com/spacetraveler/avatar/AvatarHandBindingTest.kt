package com.spacetraveler.avatar

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AvatarHandBinding]：手部数据 → 手挂件目标的换算。
 *
 * 三条都是"错了会很难查"的量：腕位姿退让量只该给手柄来源、坏数据必须拒绝、
 * 挂件局部轴必须与手柄瞄准轴对上（差一个 90° 时手会整体横过来，看起来像模型坏了）。
 */
class AvatarHandBindingTest {

    private fun frame(
        side: HandSide = HandSide.RIGHT,
        position: Vec3 = Vec3(0.2f, 1.2f, -0.3f),
        rotation: FlightQuat = FlightQuat.IDENTITY,
        source: HandSource = HandSource.CONTROLLER,
    ) = HandFrame(
        side = side,
        joints = mapOf(HandJointKind.WRIST to HandJointPose(position, rotation)),
        source = source,
    )

    @Test
    fun `手柄来源沿手的负X退到手腕`() {
        val target = AvatarHandBinding.targetOf(frame())
        checkNotNull(target)
        // 单位旋转下"手的 −X"就是世界 −X：位置只该在 X 上少 6 cm
        assertEquals(0.2f - AvatarHandBinding.WRIST_BACK_M, target.positionM.x, 1e-6f)
        assertEquals(1.2f, target.positionM.y, 1e-6f)
        assertEquals(-0.3f, target.positionM.z, 1e-6f)
        assertEquals(HandSource.CONTROLLER, target.source)
    }

    @Test
    fun `手部追踪不补腕位姿退让量`() {
        val target = AvatarHandBinding.targetOf(frame(source = HandSource.HAND_TRACKING))
        checkNotNull(target)
        assertEquals(0.2f, target.positionM.x, 1e-6f)
    }

    @Test
    fun `调试注入不补腕位姿退让量`() {
        val target = AvatarHandBinding.targetOf(frame(source = HandSource.INJECTED))
        checkNotNull(target)
        assertEquals(0.2f, target.positionM.x, 1e-6f)
    }

    @Test
    fun `坏坐标被拒绝`() {
        assertNull(AvatarHandBinding.targetOf(frame(position = Vec3(Float.NaN, 1f, 0f))))
        assertNull(AvatarHandBinding.targetOf(frame(position = Vec3(0f, Float.POSITIVE_INFINITY, 0f))))
    }

    @Test
    fun `超出房间尺度的手被拒绝`() {
        val far = Vec3(0f, 1f, -AvatarHandBinding.MAX_REACH_M - 0.1f)
        assertNull(AvatarHandBinding.targetOf(frame(position = far)))
    }

    @Test
    fun `没有腕关节的手返回空`() {
        val empty = HandFrame(side = HandSide.LEFT, joints = emptyMap(), source = HandSource.CONTROLLER)
        assertNull(AvatarHandBinding.targetOf(empty))
    }

    @Test
    fun `挂件局部X轴对齐到手柄瞄准方向`() {
        // 挂件几何 +X = 指尖；手柄局部 −Z = 瞄准方向。补偿之后应当正好对上。
        val a = AvatarHandBinding.PROP_ALIGNMENT.rotate(Vec3(1f, 0f, 0f))
        assertEquals(0f, a.x, 1e-6f)
        assertEquals(0f, a.y, 1e-6f)
        assertEquals(-1f, a.z, 1e-6f)
        // +Y 保持向上（不然手会侧翻）
        val up = AvatarHandBinding.PROP_ALIGNMENT.rotate(Vec3(0f, 1f, 0f))
        assertTrue(up.y > 0.999f)
    }
}
