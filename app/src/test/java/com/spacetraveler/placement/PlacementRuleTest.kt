package com.spacetraveler.placement

import com.spacetraveler.cockpit.CockpitLayout
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 放置权威表（[PlacementRules]）的纯函数锁。
 *
 * 这张表要同时承担三件事，缺一条就会出现口径分裂：
 * 1. **R14 放置分工**（用户 2026-12-08 04:20）：驾驶组件凌空、望远镜只贴墙、星图跟手凌空、
 *    平板直接出现在眼前。以前 `placementFormOf` 说驾驶组件 `FLOOR`、
 *    `CabinPlacementCatalog` 说 `VOID_ALLOWED`、产品路径实际跟手凌空 —— 三份说法。
 * 2. **虚影盒 = 刚好包裹实物**（BUG-0310 不变式）：每个值都要能指到资产实测或装配并集。
 * 3. **放置方式**：跟手 / 抛物线 / 眼前出现 / 动作入口，决定"落点怎么算"。
 *
 * 判据写法都是"能指到常量或算式"，不写"看起来对"。
 */
class PlacementRuleTest {

    @Test
    fun `R14 四行分工逐件对上_驾驶组件凌空_望远镜只贴墙_星图跟手凌空_平板眼前出现`() {
        val cockpit = assertRule(HudInventoryItem.COCKPIT_GEAR)
        assertEquals("驾驶组件：跟手凌空", PlacementMode.HAND_FOLLOW, cockpit.mode)
        assertEquals("驾驶组件：不吸附任何承载面", PlacementForm.FREE, cockpit.surfaces)
        assertTrue("驾驶组件可以确认放置", cockpit.placeableByPointer)

        val telescope = assertRule(HudInventoryItem.TELESCOPE)
        assertEquals("望远镜：只贴墙", PlacementForm.WALL, telescope.surfaces)
        assertFalse("望远镜有自己的安装通道，不进 hud-4 布置", telescope.placeableByPointer)

        val starMap = assertRule(HudInventoryItem.STAR_MAP)
        assertEquals("星图：不吸附任何承载面", PlacementForm.FREE, starMap.surfaces)
        assertEquals("星图：跟手", PlacementMode.HAND_FOLLOW, starMap.mode)
        assertTrue("星图可以确认放置", starMap.placeableByPointer)

        val tablet = assertRule(HudInventoryItem.TABLET)
        assertEquals("平板：直接出现在眼前", PlacementMode.IN_FRONT, tablet.mode)
        assertNull("平板不落地，没有承载面要求", tablet.surfaces)
        assertFalse("平板不走布置模式", tablet.placeableByPointer)
    }

    @Test
    fun `动作入口没有实体_不画虚影也不落地`() {
        val browser = assertRule(HudInventoryItem.MEDIA_BROWSER)
        assertEquals(PlacementMode.ACTION_ONLY, browser.mode)
        assertNull(browser.surfaces)
        assertEquals("动作入口的虚影盒必须是零尺寸", Vec3.ZERO, browser.halfExtentsM)
        assertFalse(browser.placeableByPointer)
    }

    @Test
    fun `每一件 hud 物品都有登记_新增物品不会静默落回通用盒`() {
        // 判据：表的条目数 == 清单条目数，且逐件能查到。
        // 漏登记的表现不是崩溃，而是"虚影盒给了个看起来正常的 1 m 盒"（BUG-0310 的形态）。
        assertEquals(
            "PlacementRules 必须给每件 hud-4 物品各一行",
            HudInventoryItem.entries.size,
            PlacementRules.all.size,
        )
        for (item in HudInventoryItem.entries) {
            assertNotNull("缺登记：${item.id}", PlacementRules.find(item))
        }
    }

    @Test
    fun `虚拟影尺寸按资产实测包络_不是手写小盒`() {
        // 来源：`assets/*/SOURCE.md` 的尺寸表（每一条都写进对应条目的 envelopeSource）
        assertEquals(Vec3(0.312f, 0.216f, 0.006f), ghostHalfExtentsM(HudInventoryItem.TABLET))
        assertEquals(Vec3(0.423f, 0.801f, 0.696f), ghostHalfExtentsM(HudInventoryItem.TELESCOPE))
        assertEquals(Vec3(2.30f, 1.282f, 2.30f), ghostHalfExtentsM(HudInventoryItem.HOVER_VEHICLE))
        assertEquals(
            Vec3(0.34f, (0.695f + 0.34f + 0.05f + 0.34f) * 0.5f, 0.34f + 0.055f + 0.035f),
            ghostHalfExtentsM(HudInventoryItem.STAR_MAP, immersiveCubeHalfM = null),
        )
        // 沉浸形态由调用方覆盖：半长 = 显示范围立方体半边长
        assertEquals(
            Vec3(0.9f, 0.9f, 0.9f),
            ghostHalfExtentsM(HudInventoryItem.STAR_MAP, immersiveCubeHalfM = 0.9f),
        )
    }

    @Test
    fun `驾驶组件虚影盒盖住三件套并集包络_且由座舱常量重算一遍`() {
        val half = ghostHalfExtentsM(HudInventoryItem.COCKPIT_GEAR)
        val union = cockpitGearUnionHalfExtentsM()

        assertEquals(union.x, half.x, 1e-5f)
        assertEquals(union.y, half.y, 1e-5f)
        assertEquals(union.z, half.z, 1e-5f)

        // 形态判据：扁平（宽 ≥ 3 倍高）。旧值 1.20×0.90 的高窄盒就是在这里被挡住的。
        assertTrue("宽/高=${half.x / half.y} 应 ≥ 3", half.x / half.y >= 3f)
        // 高度必须与三件套实际高度同量级：半个仪表台（0.175 m），不是"一个立起来的箱子"
        assertTrue("半高 ${half.y} 应 ≤ 0.20 m", half.y <= 0.20f)
    }

    @Test
    fun `凌空物品不进抛物线求解_宁可不给落点也不吸到地板`() {
        val room = PlacementRoom(floorHeightM = 0f)
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.FREE,
                originM = Vec3(0f, 1.4f, 0f),
                direction = Vec3(0f, -0.4f, -1f), // 明确朝前下方，抛物线与地板必然相交
                room = room,
            )
        assertFalse("凌空物品不该由求解器给出落点", solve.valid)
        assertNull("也不该给出位置", solve.positionM)
        assertTrue("必须说清为什么不给：${solve.reason}", solve.reason.contains("凌空"))
    }

    @Test
    fun rotatedGearTouchesAllSixFacesOfPreviewWithoutFloorSnap() {
        val center = Vec3(2.1f, -0.2f, -1.3f)
        val yaw = (Math.PI / 2).toFloat()
        val roots = CockpitLayout.gearRootsAt(CockpitLayout.gearCenterForBox(center, yaw), yawRadians = yaw)
        val half = ghostHalfExtentsM(HudInventoryItem.COCKPIT_GEAR)
        // 偏航 +90° 将局部 +Z 转到 +X，局部 +X 转到 -Z。
        assertEquals(center.x - half.z, roots.consoleM.x.toFloat() - 0.276258f * CockpitLayout.CONSOLE_SCALE, 1e-5f)
        assertEquals(center.x + half.z, roots.throttleM.x.toFloat() + 0.134f, 1e-5f)
        assertEquals(center.z + half.x, roots.throttleM.z.toFloat() + 0.1635f, 1e-5f)
        assertEquals(center.z - half.x, roots.joystickM.z.toFloat() - 0.102f, 1e-5f)
        val consoleBottom = roots.consoleM.y.toFloat() + CockpitLayout.CONSOLE_LIFT_M -
            0.15999025f * CockpitLayout.CONSOLE_SCALE
        assertEquals(center.y - half.y, consoleBottom, 1e-5f)
        assertEquals(center.y + half.y, roots.joystickM.y.toFloat() + 0.29f, 1e-5f)
    }

    /**
     * 按座舱常量重算三件套**并集包络**的半尺寸（米）。
     *
     * 输入全部是产品常量与资产实测，不含任何"表里抄来的数"：
     * - 位置：`CockpitLayout.CONSOLE_POSITION_M` / `THROTTLE_POSITION_M` / `JOYSTICK_POSITION_M`
     *   （后两者落在 `CabinFootprints.DEFAULT_CONTROL_X_M/Z_M`）；
     * - 仪表台：局地 `0.552 × 0.320 × 1.000 m` × `CONSOLE_SCALE`，绕 Y 转 −90° ⇒ 世界 x/z 互换，
     *   再按 `CONSOLE_LIFT_M` 抬到"底面贴地"；
     * - 推杆 / 摇杆：`0.327 × 0.200 × 0.268` / `0.204 × 0.290 × 0.196`（`cockpit/SOURCE.md` 离线包络）。
     */
    private fun cockpitGearUnionHalfExtentsM(): Vec3 {
        val scale = CockpitLayout.CONSOLE_SCALE
        // 仪表台：世界 x 半 = 局地 z 半（转过 −90°），世界 z 半 = 局地 x 半
        val consoleHalfX = 1.000f * scale * 0.5f
        val consoleHalfZ = 0.552516f * scale * 0.5f
        val consoleCenterZ = CabinFootprints.DEFAULT_CONSOLE_Z_M
        val consoleHalfY = 0.3199805f * scale * 0.5f
        val consoleMinY = CockpitLayout.CONSOLE_LIFT_M - consoleHalfY
        val consoleMaxY = CockpitLayout.CONSOLE_LIFT_M + consoleHalfY
        // 推杆（左）/ 摇杆（右）：2026-12-09 两件左右对调
        val controlX = CabinFootprints.DEFAULT_CONTROL_X_M
        val controlZ = CabinFootprints.DEFAULT_CONTROL_Z_M
        val throttleHalf = Vec3(0.327f * 0.5f, 0.200f * 0.5f, 0.268f * 0.5f)
        val joystickHalf = Vec3(0.204f * 0.5f, 0.290f * 0.5f, 0.196f * 0.5f)
        val minX = minOf(-consoleHalfX, -controlX - throttleHalf.x, controlX - joystickHalf.x)
        val maxX = maxOf(consoleHalfX, -controlX + throttleHalf.x, controlX + joystickHalf.x)
        val minY = minOf(consoleMinY, 0f)
        // 两个底座的原点在底面，顶部高度是模型全高。
        val maxY = maxOf(consoleMaxY, throttleHalf.y * 2f, joystickHalf.y * 2f)
        val minZ = minOf(consoleCenterZ - consoleHalfZ, controlZ - throttleHalf.z)
        val maxZ = maxOf(consoleCenterZ + consoleHalfZ, controlZ + throttleHalf.z)
        return Vec3((maxX - minX) * 0.5f, (maxY - minY) * 0.5f, (maxZ - minZ) * 0.5f)
    }

    /** 取条目；缺失时按"表漏行"直接失败（不让 `!!` 藏在业务断言里）。 */
    private fun assertRule(item: HudInventoryItem): PlacementRule {
        val rule = PlacementRules.find(item)
        assertNotNull("PlacementRules 缺 ${item.id} 一行", rule)
        return requireNotNull(rule)
    }
}
