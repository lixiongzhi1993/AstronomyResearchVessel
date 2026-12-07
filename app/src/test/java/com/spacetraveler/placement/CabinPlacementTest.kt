package com.spacetraveler.placement

import com.spacetraveler.cockpit.CockpitLayout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
        val oldThrottle = footprintAt(CabinFootprints.throttleAtOrigin, 0.46f, CabinFootprints.DEFAULT_CONTROL_Z_M)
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
        assertTrue(CockpitLayout.THROTTLE_POSITION_M.x > 0.0)
        assertTrue(CockpitLayout.JOYSTICK_POSITION_M.x < 0.0)
        assertTrue(
            "横向位置必须由足迹解出来（> 0.584），不能写回 0.46",
            CockpitLayout.THROTTLE_POSITION_M.x >= 0.584,
        )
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
