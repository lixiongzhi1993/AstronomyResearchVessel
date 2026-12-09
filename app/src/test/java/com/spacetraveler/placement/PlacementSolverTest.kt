package com.spacetraveler.placement

import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * [PlacementSolver] 的纯函数用例（JVM，无 SDK）。
 *
 * 场景口径：标准房间，地板 `y = 0`，一面墙在 `z = -2 m`、法线 `+Z`（朝房间内）。
 */
class PlacementSolverTest {

    private val room =
        PlacementRoom(
            floorHeightM = 0f,
            walls =
                listOf(
                    PlacementWall(
                        centerM = Vec3(0f, 1.5f, -2f),
                        normal = Vec3(0f, 0f, 1f),
                        halfWidthM = 3f,
                        halfHeightM = 1.5f,
                    ),
                ),
        )

    @Test
    fun `向前下方抛出时落在地面并面向玩家`() {
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.FLOOR,
                originM = Vec3(0f, 1.5f, 0f),
                direction = Vec3(0f, -0.5f, -1f),
                room = room,
            )
        assertTrue(solve.valid)
        assertEquals(PlacementForm.FLOOR, solve.form)
        val position = solve.positionM!!
        assertEquals(0f, position.y, 1e-3f)
        // 落点在正前方 1.3~1.9 m：抛物线不是直线，只断言范围与朝向
        assertTrue(position.z < -1.2f && position.z > -2.0f)
        // 面向玩家：前向 = (sin yaw, 0, -cos yaw) 应指向 +Z
        val forwardZ = -kotlin.math.cos(solve.yawRadians)
        assertTrue("前向应朝 +Z（面向玩家），实际 $forwardZ", forwardZ > 0.9f)
    }

    @Test
    fun `星图 EITHER 在地面与墙面都允许放置`() {
        // 需求星图第 11 条：立方体可以放水平面，也可以贴墙固定。
        val floor =
            PlacementSolver.solve(
                form = PlacementForm.EITHER,
                originM = Vec3(0f, 1.5f, 0f),
                direction = Vec3(0f, -0.5f, -1f),
                room = room,
            )
        assertTrue(floor.valid)
        assertEquals(PlacementForm.FLOOR, floor.form)
        assertNull(floor.inwardNormalM)

        val wall =
            PlacementSolver.solve(
                form = PlacementForm.EITHER,
                originM = Vec3(0f, 1.2f, 0f),
                direction = Vec3(0f, 0f, -1f),
                room = room,
            )
        assertTrue(wall.valid)
        assertEquals(PlacementForm.WALL, wall.form)
        // 墙面法线朝房间内侧（+Z）：宿主用它把立方体中心从墙面往里推半个边长
        val inward = wall.inwardNormalM!!
        assertEquals(0f, inward.x, 1e-6f)
        assertEquals(1f, inward.z, 1e-6f)
        assertEquals("可放置", wall.reason)
    }

    @Test
    fun `射线正对墙时地面物品判为不可放置`() {
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.FLOOR,
                originM = Vec3(0f, 1.2f, 0f),
                direction = Vec3(0f, 0f, -1f),
                room = room,
            )
        assertFalse(solve.valid)
        assertEquals(PlacementForm.WALL, solve.form)
        assertEquals("前面是墙，放不下", solve.reason)
    }

    @Test
    fun `望远镜指向地面时不可放置`() {
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.WALL,
                originM = Vec3(0f, 1.5f, 0f),
                direction = Vec3(0f, -0.9f, -0.3f),
                room = room,
            )
        assertFalse(solve.valid)
        assertEquals(PlacementForm.FLOOR, solve.form)
        assertEquals("望远镜只能贴墙", solve.reason)
    }

    @Test
    fun `望远镜指向墙面时吸附到墙面并面向房间内侧`() {
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.WALL,
                originM = Vec3(0f, 1.5f, 0f),
                direction = Vec3(0f, 0.2f, -1f),
                room = room,
            )
        assertTrue(solve.valid)
        assertEquals(PlacementForm.WALL, solve.form)
        assertEquals(-2f, solve.positionM!!.z, 1e-3f)
        // 墙面法线 +Z ⇒ 前向 +Z ⇒ yaw = π
        assertEquals(PI.toFloat(), kotlin.math.abs(solve.yawRadians), 1e-3f)
    }

    @Test
    fun `落点太近时判为不可放置`() {
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.FLOOR,
                originM = Vec3(0f, 1.5f, 0f),
                direction = Vec3(0f, -0.85f, -0.2f),
                room = room,
            )
        assertFalse(solve.valid)
        assertTrue(solve.distanceM < PlacementSolver.MIN_REACH_M)
        assertTrue(solve.reason.startsWith("太近"))
    }

    @Test
    fun `零方向没有落点`() {
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.FLOOR,
                originM = Vec3(0f, 1.5f, 0f),
                direction = Vec3(0f, 0f, 0f),
                room = room,
            )
        assertNull(solve.positionM)
        assertFalse(solve.valid)
        assertEquals("没有指向", solve.reason)
    }

    @Test
    fun `地板高度不为零时按地板平面求解`() {
        val raised = room.copy(floorHeightM = 0.39f)
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.FLOOR,
                originM = Vec3(0f, 1.8f, 0f),
                direction = Vec3(0f, -0.4f, -1f),
                room = raised,
            )
        assertTrue(solve.valid)
        assertEquals(0.39f, solve.positionM!!.y, 1e-4f)
    }

    @Test
    fun `墙面矩形之外不当作墙`() {
        // 墙半宽 3 m：从 x = 5 m 侧向抛，落点在墙矩形之外 ⇒ 只可能落地面
        val solve =
            PlacementSolver.solve(
                form = PlacementForm.WALL,
                originM = Vec3(5f, 1.5f, 0f),
                direction = Vec3(0f, 0.25f, -1f),
                room = room,
            )
        assertFalse(solve.valid)
        assertEquals(PlacementForm.FLOOR, solve.form)
    }

    @Test
    fun `抛物线采样点数量与落地趋势`() {
        val points = PlacementTrajectory.points(Vec3(0f, 1.5f, 0f), Vec3(0f, 0f, -1f))
        assertEquals(PlacementTrajectory.STEPS + 1, points.size)
        assertTrue(points.first().y > points.last().y)
        assertTrue(points.last().z < points.first().z)
    }

    // ---- 沉浸星图立方体：虚影与确认放置同源（R12 / 用户 2026-12-08 第 3 条） ----------

    @Test
    fun `沉浸星图落地时中心抬到固定高度而不是半边长`() {
        val center =
            PlacementSolver.immersiveCubeCenterM(
                contactM = Vec3(0.5f, 0f, -1f),
                form = PlacementForm.FLOOR,
                cubeHalfM = 1f,
                floorY = 0f,
                centerHeightM = 1.45f,
                wallGapM = 0f,
            )
        // 这条正是 R12 的要点：虚影曾用"接触点 + 半高"= 1.0 m，比实物的 1.45 m 低 0.45 m
        assertEquals(1.45f, center.y, 1e-4f)
        assertEquals(0.5f, center.x, 1e-4f)
        assertEquals(-1f, center.z, 1e-4f)
    }

    @Test
    fun `沉浸星图落地时高度不跟着射线交点漂`() {
        val low =
            PlacementSolver.immersiveCubeCenterM(
                contactM = Vec3(0f, 0.1f, -1f),
                form = PlacementForm.FLOOR,
                cubeHalfM = 1f,
                floorY = 0.39f,
                centerHeightM = 1.45f,
                wallGapM = 0f,
            )
        assertEquals("落地 = 地板 + 中心高，与接触点高度无关", 1.84f, low.y, 1e-4f)
    }

    @Test
    fun `沉浸星图贴墙时沿内法线推半个边长加间隙`() {
        val center =
            PlacementSolver.immersiveCubeCenterM(
                contactM = Vec3(0f, 1.2f, -2f),
                form = PlacementForm.WALL,
                cubeHalfM = 1f,
                floorY = 0f,
                centerHeightM = 1.45f,
                wallGapM = 0.05f,
                inwardNormalM = Vec3(0f, 0f, 1f),
            )
        assertEquals("向房间内侧推 1.05 m", -0.95f, center.z, 1e-4f)
        assertEquals("高度保持接触点", 1.2f, center.y, 1e-4f)
    }

    @Test
    fun `沉浸星图贴墙时高度不允许低于底面贴地`() {
        val center =
            PlacementSolver.immersiveCubeCenterM(
                contactM = Vec3(0f, 0.1f, -2f),
                form = PlacementForm.WALL,
                cubeHalfM = 1f,
                floorY = 0f,
                centerHeightM = 1.45f,
                wallGapM = 0f,
                inwardNormalM = Vec3(0f, 0f, 1f),
            )
        assertEquals("立方体不许穿地板", 1f, center.y, 1e-4f)
    }

    @Test
    fun `虚影半长按沉浸形态取立方体_桌面沙盘仍是矮盒`() {
        val cube = ghostHalfExtentsM(HudInventoryItem.STAR_MAP, immersiveCubeHalfM = 1f)
        assertEquals(Vec3(1f, 1f, 1f), cube)
        val tabletop = ghostHalfExtentsM(HudInventoryItem.STAR_MAP, immersiveCubeHalfM = null)
        assertEquals(Vec3(0.411f, 0.50f, 0.409f), tabletop)
        // 其他物品不受沉浸形态影响
        assertEquals(
            ghostHalfExtentsM(HudInventoryItem.TELESCOPE),
            ghostHalfExtentsM(HudInventoryItem.TELESCOPE, immersiveCubeHalfM = 1f),
        )
    }

    @Test
    fun `其余三件虚影盒按资产实测包络_不再是旧的手写小盒`() {
        // 2026-12-08 用户第 2 条：盒子必须"刚好包裹此物体"，所以每个值都要能指到资产文档。
        // 平板 `assets/tablet/SOURCE.md`：0.6240 × 0.4320 × 0.0120 m
        assertEquals(Vec3(0.312f, 0.216f, 0.006f), ghostHalfExtentsM(HudInventoryItem.TABLET))
        // 望远镜 `assets/telescope/SOURCE.md`：0.846 × 1.602 × 1.391 m（整机含关节）
        assertEquals(Vec3(0.423f, 0.801f, 0.696f), ghostHalfExtentsM(HudInventoryItem.TELESCOPE))
        // 飞行器 `assets/vehicle/SOURCE.md`：机长/翼展 4.6 m、含天线高 2.564 m
        assertEquals(Vec3(2.30f, 1.282f, 2.30f), ghostHalfExtentsM(HudInventoryItem.HOVER_VEHICLE))
        // 星图桌面沙盘 `assets/starmap/SOURCE.md`：0.822 × 1.000 × 0.818 m
        assertEquals(
            Vec3(0.411f, 0.50f, 0.409f),
            ghostHalfExtentsM(HudInventoryItem.STAR_MAP, immersiveCubeHalfM = null),
        )
        // 防退回"每件都给 1 m 盒"：这四件的高度两两不同
        val heights =
            listOf(
                HudInventoryItem.TABLET,
                HudInventoryItem.TELESCOPE,
                HudInventoryItem.HOVER_VEHICLE,
            ).map { ghostHalfExtentsM(it).y }
        assertEquals("三件半高必须互不相同（同值说明又被写成了通用盒）", heights.size, heights.toSet().size)
    }

    @Test
    fun `驾驶组件的虚影盒是宽而扁的并盖住三件套并集包络`() {
        // 2026-12-08 BUG-0310：旧值 (0.60, 0.45, 0.25) 让虚影成了"高而窄的立方体"，
        // 玩家读不出真实占用空间。并集包络由资产实测推得：
        // X −0.702…0.764（宽 1.47 m）、Y 0…0.35（高 0.35 m）。
        // 2026-12-09（用户第 1 条）：两杆后移 0.30 m、摇杆与推杆左右对调后，深度并集变宽：
        // 仪表台 Z −1.256…−0.704、两杆 Z −0.674…−0.406 ⇒ 并集 −1.256…−0.406（深 0.85 m）。
        val half = ghostHalfExtentsM(HudInventoryItem.COCKPIT_GEAR)
        // 宽度必须盖住推杆那一侧（0.764）与摇杆那一侧（−0.702），且不夸张
        assertTrue("半宽 ${half.x} 应覆盖 0.764 m 的推杆外沿", half.x >= 0.764f && half.x <= 0.80f)
        // 高度必须盖住仪表台（0.35 m）但不许再高一倍
        assertTrue("半高 ${half.y} 应覆盖 0.35 m 的仪表台", half.y >= 0.175f && half.y <= 0.20f)
        // 深度必须盖住"仪表台最前 → 两杆最后"的整段（0.85 m）
        assertTrue("半深 ${half.z} 应覆盖 0.85 m 的并集进深", half.z >= 0.425f && half.z <= 0.47f)
        // 形态判据：宽是高的 3 倍以上（"扁平"的可断言版本）
        assertTrue("宽/高=${half.x / half.y} 应 ≥ 3（这是扁平盒的定义）", half.x / half.y >= 3f)
        // 体积与三件套并集同量级（1.5 × 0.35 × 0.85 m）
        assertTrue("盒高 2×${half.y} 应低于 0.45 m", 2f * half.y < 0.45f)
    }
}
