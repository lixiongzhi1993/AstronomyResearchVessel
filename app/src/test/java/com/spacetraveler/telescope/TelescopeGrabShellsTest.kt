package com.spacetraveler.telescope

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 望远镜控制屏 / 支架凸体壳的纯函数锁（2026-12-08，`grab-interaction.md` §2.1）。
 *
 * 镜筒（胶囊）在 `TelescopeTubeGripTest` 里锁；这里锁另外两件：
 * - **屏**：旧实现是"到屏心 0.16 m 的球"，屏后 16 cm 的空气也能抓，且屏的四角抓不到；
 * - **支架**：旧实现是"水平半径 0.26 m + 高度区间 [0.03, 0.98]"两条手调闸，
 *   圆柱的上下端面永远判不进去（手从上方压下来摸不到支架）。
 */
class TelescopeGrabShellsTest {

    private val assembly = DoubleVec3(0.0, 0.0, 0.0)

    // ─────────────────── 控制屏 OBB ───────────────────

    /** 屏心在装配根 (0, 1.10, 0.22)，屏面 XY、厚度 Z。 */
    private val screenCenter = DoubleVec3(0.0, 1.10, 0.22)

    private fun screenShell(
        rotation: DoubleQuat = DoubleQuat.IDENTITY,
        scale: Double = 1.0,
    ): GrabShell.Box =
        TelescopeGrabShells.screenShellM(
            assemblyPositionM = assembly,
            assemblyRotation = DoubleQuat.IDENTITY,
            scale = scale,
            screenCenterLocalM = screenCenter,
            screenRotation = rotation,
        )

    @Test
    fun `屏壳半尺寸与资产一致`() {
        val shell = screenShell()
        assertEquals(0.1175f, shell.halfExtentsM.x, 1e-5f)
        assertEquals(0.10f, shell.halfExtentsM.y, 1e-5f)
        assertEquals(0.022f, shell.halfExtentsM.z, 1e-5f)
    }

    @Test
    fun `手贴在屏面前方 3 cm 算贴住`() {
        val shell = screenShell()
        val hand = Vec3(0f, 1.10f, 0.22f + 0.022f + 0.03f)
        assertEquals(0.03f, shell.gapM(hand), 1e-4f)
        assertTrue(shell.touches(hand))
    }

    @Test
    fun `手从屏背贴上来也算贴住`() {
        val shell = screenShell()
        val hand = Vec3(0f, 1.10f, 0.22f - 0.022f - 0.03f)
        assertEquals(0.03f, shell.gapM(hand), 1e-4f)
        assertTrue(shell.touches(hand))
    }

    @Test
    fun `手在屏后 16 cm 的空中抓不到`() {
        val shell = screenShell()
        val hand = Vec3(0f, 1.10f, 0.22f - 0.16f)
        assertTrue(shell.gapM(hand) > TelescopeGrabShells.REACH_M)
        assertFalse("旧球壳会在这里判成贴住", shell.touches(hand))
    }

    @Test
    fun `手在屏侧边外 3 cm 也算贴住`() {
        val shell = screenShell()
        val hand = Vec3(0.1175f + 0.03f, 1.10f, 0.22f)
        assertEquals(0.03f, shell.gapM(hand), 1e-4f)
        assertTrue(shell.touches(hand))
    }

    @Test
    fun `屏转过 90 度后判据跟着屏面走`() {
        // 绕 Y 转 90°：屏面厚度方向从 +Z 变成 +X
        val rotated =
            screenShell(
                rotation = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, Math.toRadians(90.0)),
            )
        // 屏面新法线 +X：x 方向 3 cm 处算贴住
        assertTrue(rotated.touches(Vec3(0.022f + 0.03f, 1.10f, 0.22f)))
        // 原来的 +Z 方向现在是屏面内长边：0.1175 之外 3 cm 才贴着
        assertTrue(rotated.touches(Vec3(0f, 1.10f, 0.22f + 0.1175f + 0.03f)))
    }

    @Test
    fun `掌心在镜筒与控制屏与支架的实体内部也算贴住`() {
        // 可抓握区 = 实体 ∪ 外扩 1 cm（2026-12-08 复核口径）。
        // 三个部位各取一个"实体内部"点：镜筒俯仰轴原点、屏心、支架柱身，
        // 距离必须是 0 —— 若实现成表面外的薄壳，这三处都会读到正距离。
        val tube =
            TelescopeGrabShells.tubeShellM(
                assemblyPositionM = assembly,
                assemblyRotation = DoubleQuat.IDENTITY,
                scale = 1.0,
                angles = TelescopeMountAngles(yawRadians = 0.0, pitchRadians = 0.0),
            )
        val insideTube = Vec3(0f, TelescopeTubeGrip.PITCH_AXIS_LOCAL_M.y.toFloat(), 0f)
        assertEquals("镜筒轴内距离 0", 0f, tube.gapM(insideTube), 1e-4f)
        assertTrue("镜筒轴内算贴住", tube.touches(insideTube))

        val insideScreen = Vec3(0f, 1.10f, 0.22f)
        assertEquals("控制屏体内距离 0", 0f, screenShell().gapM(insideScreen), 1e-4f)
        assertTrue("控制屏体内算贴住", screenShell().touches(insideScreen))

        val insideStand = Vec3(0f, 0.50f, 0f)
        assertEquals("支架柱体内距离 0", 0f, standShell().gapM(insideStand), 1e-4f)
        assertTrue("支架柱体内算贴住", standShell().touches(insideStand))
    }

    // ─────────────────── 支架圆柱 ───────────────────

    private fun standShell(scale: Double = 1.0): GrabShell.Cylinder =
        TelescopeGrabShells.standShellM(assemblyPositionM = assembly, scale = scale)

    @Test
    fun `支架壳是竖直圆柱`() {
        val shell = standShell()
        assertEquals(Vec3.UP, shell.axisM)
        assertEquals(0.20f, shell.radiusM, 1e-5f)
        // [0.03, 0.98] ⇒ 中心 0.505、半高 0.475
        assertEquals(0.505f, shell.centerM.y, 1e-5f)
        assertEquals(0.475f, shell.halfHeightM, 1e-5f)
    }

    @Test
    fun `手贴立柱侧面算贴住`() {
        val shell = standShell()
        val hand = Vec3(0.20f + 0.03f, 0.50f, 0f)
        assertEquals(0.03f, shell.gapM(hand), 1e-4f)
        assertTrue(shell.touches(hand))
    }

    @Test
    fun `手从支架顶面压下来也能抓到（旧双闸漏掉的形态）`() {
        val shell = standShell()
        // 顶端 0.98，手在正上方 3 cm
        val hand = Vec3(0f, 0.98f + 0.03f, 0f)
        assertEquals(0.03f, shell.gapM(hand), 1e-4f)
        assertTrue(shell.touches(hand))
    }

    @Test
    fun `手在支架上方 25 cm 抓不到`() {
        val shell = standShell()
        assertFalse(shell.touches(Vec3(0f, 1.23f, 0f)))
    }

    @Test
    fun `手在底座外侧半米抓不到`() {
        val shell = standShell()
        // 旧判据水平 0.26 m 就命中；圆柱壳要求真的贴到柱面（0.20 + 6.5 cm）
        assertFalse(shell.touches(Vec3(0.50f, 0.20f, 0f)))
    }

    @Test
    fun `支架壳随整机缩放`() {
        val shell = standShell(scale = 2.0)
        assertEquals(0.40f, shell.radiusM, 1e-5f)
        // [0.06, 1.96] ⇒ 中心 1.01、半高 0.95
        assertEquals(1.01f, shell.centerM.y, 1e-5f)
        assertEquals(0.95f, shell.halfHeightM, 1e-5f)
    }
}
