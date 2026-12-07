package com.spacetraveler.placement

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
}
