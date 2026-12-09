package com.spacetraveler.placement

import com.spacetraveler.cockpit.CockpitLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 舱内放置规则与体积碰撞的 JVM 锁。
 *
 * 这里只锁三件容易回退的事：
 * ① 三件套默认位不能重叠（旧值 0.46 的回归）；
 * ② 三类放置规则各自接受哪种承载面；
 * ③ 沉浸式星图"内部无体积"仍是显式数据，不靠调用方猜。
 */
class CabinPlacementTest {

    private fun footprintAt(base: CabinFootprint, x: Float, z: Float): CabinFootprint =
        base.copy(centerX = x, centerZ = z)

    @Test
    fun `旧横向位置 0_46 会让推杆压进仪表台侧面`() {
        val console = footprintAt(CabinFootprints.consoleAtOrigin, 0f, CabinFootprints.DEFAULT_CONSOLE_Z_M)
        // 2026-12-09：两杆整体后移 0.30 m 之后与仪表台**不再同深度**，同深度摆位已不成立。
        // 要复现"压进侧面"这个横向回归，必须把推杆放回**同一深度带**（仪表台那一层）：
        // 判据是横向 0.46 m 太近，与两杆现在站在哪一层无关。
        val oldThrottle = footprintAt(CabinFootprints.throttleAtOrigin, 0.46f, CabinFootprints.DEFAULT_CONSOLE_Z_M)
        assertTrue(
            "0.46 m 是用户报的默认重叠，判据必须能复现它",
            CabinCollision.overlaps(console, oldThrottle),
        )
    }

    @Test
    fun `当前默认摆位三件套互不重叠`() {
        val console = footprintAt(CabinFootprints.consoleAtOrigin, 0f, CabinFootprints.DEFAULT_CONSOLE_Z_M)
        val throttle =
            footprintAt(
                CabinFootprints.throttleAtOrigin,
                CockpitLayout.THROTTLE_POSITION_M.x.toFloat(),
                CabinFootprints.DEFAULT_CONTROL_Z_M,
            )
        val joystick =
            footprintAt(
                CabinFootprints.joystickAtOrigin,
                CockpitLayout.JOYSTICK_POSITION_M.x.toFloat(),
                CabinFootprints.DEFAULT_CONTROL_Z_M,
            )
        assertFalse("推杆不能压仪表台", CabinCollision.overlaps(console, throttle))
        assertFalse("摇杆不能压仪表台", CabinCollision.overlaps(console, joystick))
        assertFalse("推杆与摇杆不能互相重叠", CabinCollision.overlaps(throttle, joystick))
    }

    @Test
    fun `默认摆位对照 CockpitLayout 常量取值一致`() {
        // 2026-12-09：摇杆在 +X（右手）、推杆在 −X（左手）
        assertTrue(CockpitLayout.JOYSTICK_POSITION_M.x > 0.0)
        assertTrue(CockpitLayout.THROTTLE_POSITION_M.x < 0.0)
        assertTrue(
            "横向位置必须由足迹解出来（绝对值 > 0.584），不能写回 0.46",
            abs(CockpitLayout.THROTTLE_POSITION_M.x) >= 0.584,
        )
        assertEquals(
            "两杆同深度：都取 DEFAULT_CONTROL_Z_M",
            CabinFootprints.DEFAULT_CONTROL_Z_M.toDouble(),
            CockpitLayout.THROTTLE_POSITION_M.z,
            0.0,
        )
        assertEquals(
            CabinFootprints.DEFAULT_CONTROL_Z_M.toDouble(),
            CockpitLayout.JOYSTICK_POSITION_M.z,
            0.0,
        )
    }

    /**
     * 2026-12-09（用户第 1 条）：两杆后移 0.30 m 后，仪表台必须**整件落在两杆之前**，
     * 即两者深度区间不再重叠 —— 这就是「让中央仪表台单独前出一些」的可断言口径。
     *
     * 仪表台世界 z 半深 = 本地 x 半深 × `CONSOLE_SCALE`（绕 Y 转 −90° 后 x/z 互换）；
     * 两杆半球深取资产包络里较大的那个（推杆 0.134 m）。
     */
    @Test
    fun `仪表台整件落在两杆之前 深度区间不重叠`() {
        val consoleHalfZ = 0.552f * CockpitLayout.CONSOLE_SCALE * 0.5f
        val consoleMinZ = CabinFootprints.DEFAULT_CONSOLE_Z_M - consoleHalfZ
        val consoleMaxZ = CabinFootprints.DEFAULT_CONSOLE_Z_M + consoleHalfZ
        val controlZ = CabinFootprints.DEFAULT_CONTROL_Z_M
        val controlFrontZ = controlZ - CabinFootprints.throttleAtOrigin.halfDepth
        assertTrue(
            "仪表台后缘 ${consoleMaxZ} 必须仍在两杆前缘 ${controlFrontZ} 之前（−Z 方向）",
            consoleMaxZ < controlFrontZ,
        )
        // 两杆整体后移 0.30 m：与旧值 −0.84 的差值必须就是 0.30
        assertEquals("两杆后移量", 0.30f, controlZ - (-0.84f), 1e-5f)
        assertTrue("仪表台仍在两杆之后", consoleMinZ < controlZ)
    }

    @Test
    fun `三类放置规则归位`() {
        val voidIds = listOf("throttle", "joystick", "console", "tablet", "porthole")
        for (id in voidIds) {
            val spec = CabinPlacementCatalog.find(id)
            assertTrue("$id 应可虚空放置", spec?.rule == CabinPlacementRule.VOID_ALLOWED)
        }
        assertTrue(CabinPlacementCatalog.telescope.rule == CabinPlacementRule.WALL_ONLY)
        assertTrue(CabinPlacementCatalog.starMap.rule == CabinPlacementRule.WALL_OR_FLOOR)
        assertFalse("沉浸式星图内部无体积", CabinPlacementCatalog.starMap.hasVolume)
        assertTrue("望远镜有体积", CabinPlacementCatalog.telescope.hasVolume)
    }

    @Test
    fun `旋转足迹的分离轴判定`() {
        // 仪表台 −90° 后世界 x 半宽 = 本地 z 半宽 0.36；x=0.50 时推杆内缘会压进来
        val console = footprintAt(CabinFootprints.consoleAtOrigin, 0f, 0f)
        val near = footprintAt(CabinFootprints.throttleAtOrigin, 0.50f, 0f)
        val far = footprintAt(CabinFootprints.throttleAtOrigin, 0.60f, 0f)
        assertTrue(CabinCollision.overlaps(console, near))
        assertFalse(CabinCollision.overlaps(console, far))
    }

    @Test
    fun `gap 参数把贴边也算重叠`() {
        val a = CabinFootprint(0f, 0f, halfWidth = 0.10f, halfDepth = 0.10f)
        val b = CabinFootprint(0.25f, 0f, halfWidth = 0.10f, halfDepth = 0.10f)
        assertFalse(CabinCollision.overlaps(a, b))
        assertTrue(CabinCollision.overlaps(a, b, gap = 0.06f))
    }
}
