package com.spacetraveler.cockpit

import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 杆身抓握壳必须与**资产几何**对齐，并且跟着关节走（BUG-0331 / BUG-0331）。
 *
 * ## 两条判据的来源
 *
 * 1. 用户 2026-12-09："握持位置依然对不上"：壳按"中位竖直单胶囊"算，杆被推走 / 扳倒后
 *    壳就停在旧位置，而且单胶囊落在两条推杆握把**之间的空气**里；
 * 2. 用户 2026-12-09："手在推杆前方约 10 cm"：判定点原本是掌心（在杆的后侧），
 *    指根的修正见 `HandFrame.grabPointM`。
 *
 * 这里锁的是**壳**：形状、条数、以及随关节位移 / 旋转。
 */
class CockpitGrabShellMotionTest {

    private fun shellsOf(partId: String, motion: LeverShellMotion = LeverShellMotion()): List<GrabShell> =
        CockpitGrabEnvelope.shellsOf(partId, originM = Vec3.ZERO, motion = motion)

    @Test
    fun `推杆有两条握把盒 落在实物位置上`() {
        val boxes = shellsOf(GrabCatalog.throttleLever.id).map { it as GrabShell.Box }
        assertEquals("推杆是两条握把，必须登记两个壳（旧实现一根居中胶囊 = 两杆之间的空气）", 2, boxes.size)
        // 两条以中线对称，x = ±0.062（资产 THROTTLE_SLOT_CENTER_X_M）
        assertEquals(-0.062f, boxes[0].centerM.x, 1e-5f)
        assertEquals(0.062f, boxes[1].centerM.x, 1e-5f)
        // 握把盒：宽 0.050 / 深 0.150 按实物，高度只取甲板顶上 ≥ 6.5 cm 判据的那一段
        // （盒底 0.120 = 甲板顶 0.046 + 判定距离 + 余量，见 `CockpitGrabEnvelope` 注释）
        assertEquals(0.025f, boxes[0].halfExtentsM.x, 1e-5f)
        assertEquals(0.028f, boxes[0].halfExtentsM.y, 1e-5f)
        assertEquals(0.075f, boxes[0].halfExtentsM.z, 1e-5f)
        // 高度区间 y = 0.120…0.176（甲板之上 + 握把本体 + 喉箍）
        assertEquals(0.148f, boxes[0].centerM.y, 1e-5f)
        assertEquals(0f, boxes[0].centerM.z, 1e-5f)
    }

    @Test
    fun `推杆壳跟着滑架前推`() {
        val rest = shellsOf(GrabCatalog.throttleLever.id).map { it as GrabShell.Box }
        // 杆位 1 = 推到最前：局部 Z 偏移 −0.070（与 CockpitThrottleMotion 同源）
        val pushed = shellsOf(
            GrabCatalog.throttleLever.id,
            LeverShellMotion(slideOffsetM = CockpitThrottleMotion.slideOffsetM(1f)),
        ).map { it as GrabShell.Box }
        assertEquals(0f, rest[0].centerM.z, 1e-6f)
        assertEquals(-0.070f, pushed[0].centerM.z, 1e-6f)
        assertEquals(-0.070f, pushed[1].centerM.z, 1e-6f)
        // 只平移，不抬高也不改尺寸
        assertEquals(rest[0].centerM.y, pushed[0].centerM.y, 1e-6f)
        assertEquals(rest[0].halfExtentsM.z, pushed[0].halfExtentsM.z, 1e-6f)
    }

    @Test
    fun `摇杆由轴杆胶囊与握把盒两段组成`() {
        val shells = shellsOf(GrabCatalog.joystickLever.id)
        assertEquals("轴杆 + 握把两段，不能再用一根粗胶囊代替", 2, shells.size)
        val shaft = shells[0] as GrabShell.Capsule
        val grip = shells[1] as GrabShell.Box
        // 轴杆：0.130 → 0.198，半径 0.0115（资产 STICK_SHAFT_RADIUS_M）。
        // 下端不是球心 0.086：即时抓握无条件压过自锁定，从 0.086 起会把整个壳座 /
        // 皮碗都抢走（用户 2026-12-09 第 4 条），抬到 0.130 才让底座稳定可抓。
        assertEquals(0.130f, shaft.aM.y, 1e-5f)
        assertEquals(0.198f, shaft.bM.y, 1e-5f)
        assertEquals(0.0115f, shaft.radiusM, 1e-5f)
        // 握把：0.044 × 0.076 × 0.060，中心 0.236（= (0.198 + 0.274) / 2）
        assertEquals(0.022f, grip.halfExtentsM.x, 1e-5f)
        assertEquals(0.038f, grip.halfExtentsM.y, 1e-5f)
        assertEquals(0.030f, grip.halfExtentsM.z, 1e-5f)
        assertEquals(0.236f, grip.centerM.y, 1e-5f)
    }

    @Test
    fun `摇杆壳绕着枢轴倒而不是平移`() {
        // 枢轴 (0, 0.086, 0)，绕 +X 转 18°：杆顶向 +Z 倒
        // （`CockpitStickMotion` 的口径：正俯仰 = 向后倒 = 抬头）
        val tilt = FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), 18f * Math.PI.toFloat() / 180f)
        val pivot = Vec3(0f, 0.086f, 0f)
        val tilted = shellsOf(
            GrabCatalog.joystickLever.id,
            LeverShellMotion(pivotM = pivot, tilt = tilt),
        )
        val grip = tilted[1] as GrabShell.Box
        // 握把整体倒向前方：z > 0，且高度下降
        assertTrue("握把应倒向 +Z，实际 ${grip.centerM}", grip.centerM.z > 0.02f)
        assertTrue("握把应低于竖直位置，实际 ${grip.centerM.y}", grip.centerM.y < 0.2361f)
        // 支点在球心、胶囊下端在球心上方 0.044 m：绕枢轴转 18° 之后它必须仍在球心的
        // 正上方那一圈上（y ≈ 0.086 + 0.044·cos18°、z ≈ 0.044·sin18°），而不是被平移过去
        val restShaft = shellsOf(GrabCatalog.joystickLever.id)[0] as GrabShell.Capsule
        val movedShaft = tilted[0] as GrabShell.Capsule
        assertEquals("胶囊下端到枢轴的距离不变", 0.044f, (movedShaft.aM - pivot).length(), 1e-3f)
        val expectedY = 0.086f + 0.044f * Math.cos(Math.toRadians(18.0)).toFloat()
        assertEquals("胶囊下端跟着枢轴倒（y）", expectedY, movedShaft.aM.y, 1e-3f)
        assertTrue("胶囊下端跟着枢轴倒向 +Z，实际 ${movedShaft.aM}", movedShaft.aM.z > 0.01f)
        // 刚体运动：轴杆长度不变
        assertEquals((restShaft.bM - restShaft.aM).length(), (movedShaft.bM - movedShaft.aM).length(), 1e-4f)
        assertEquals(restShaft.radiusM, movedShaft.radiusM, 1e-6f)
    }

    @Test
    fun `没有枢轴时摇杆壳保持竖直`() {
        val shaft = shellsOf(GrabCatalog.joystickLever.id)[0] as GrabShell.Capsule
        assertEquals(0f, shaft.aM.x, 1e-6f)
        assertEquals(0f, shaft.aM.z, 1e-6f)
        assertEquals(0f, shaft.bM.x, 1e-6f)
        assertEquals(0f, shaft.bM.z, 1e-6f)
    }

    @Test
    fun `根姿态会把壳一起转走`() {
        // 仪表台式的 −90° 根朝向：壳必须跟着转，否则"看得见的杆抓不到"
        val yaw90 = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), (Math.PI / 2).toFloat())
        val boxes = CockpitGrabEnvelope.shellsOf(
            partId = GrabCatalog.throttleLever.id,
            originM = Vec3(1f, 2f, 3f),
            rotation = yaw90,
        ).map { it as GrabShell.Box }
        // 两条握把的 x 偏移转到 z 上，且平移到根位置
        assertNotEquals(0f, boxes[0].centerM.z)
        assertEquals(2f, boxes[0].centerM.y - 0.148f, 1e-4f)
    }
}
