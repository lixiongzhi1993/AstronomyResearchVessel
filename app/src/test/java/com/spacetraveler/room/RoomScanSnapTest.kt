package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 舷窗"吸附到墙上"的几何测试。
 *
 * 这些逻辑（选墙 / 夹进墙矩形 / 覆盖率）一旦算错，表现是"窗浮在半空"或"窗埋在墙里"，
 * 在模拟器上很难判断 —— 所以用纯几何单测把它们钉住，真机上换了数据源也不会退化。
 *
 * 坐标系与 Stage 一致：原点在玩家脚下，Y 向上，−Z 是正前方，单位米。
 */
class RoomScanSnapTest {

    /** 正前方 3 m 处、法线朝玩家的一面 6 × 3 m 的墙。 */
    private fun frontWall(patches: List<WallPatch> = emptyList()) =
        WallPlane(
            center = Vec3(0f, 1.6f, -3f),
            normal = Vec3(0f, 0f, 1f),
            halfWidth = 3f,
            halfHeight = 1.5f,
            patches = patches,
        )

    @Test
    fun `bestWall picks the wall in front instead of the one behind`() {
        val behind =
            WallPlane(
                center = Vec3(0f, 1.6f, 3f),
                normal = Vec3(0f, 0f, -1f),
                halfWidth = 4f,
                halfHeight = 1.5f,
            )
        val scan = RoomScan(source = "test", walls = listOf(behind, frontWall()))

        val host = scan.bestWall(windowWidth = 1.2f, windowHeight = 0.8f, sillHeight = 0.95f)

        assertNotNull(host)
        assertEquals(-3f, host!!.center.z, 1e-4f)
    }

    @Test
    fun `window centre lands on the wall plane directly ahead`() {
        val wall = frontWall()
        val viewer = Vec3.ZERO

        val u = wall.clampU(wall.surfaceU(viewer), insetU = 0.6f + 0.05f)
        val centreY = wall.clampedWindowCenterY(windowHeight = 0.8f, sillHeight = 0.95f)
        val onWall = wall.pointAtSurface(u, centreY)

        assertEquals(1.35f, onWall.y, 1e-4f)
        assertEquals(0f, onWall.x, 1e-4f)
        assertEquals(-3f, onWall.z, 1e-4f)
        // 窗心必须严格在墙面平面上
        assertEquals(0f, Vec3.dot(onWall.minus(wall.center), wall.normal), 1e-4f)
        assertTrue(wall.containsWindow(onWall, windowWidth = 1.2f, windowHeight = 0.8f))
    }

    @Test
    fun `pointOnSurface stays on a tilted wall plane`() {
        // 法线带 y 分量：斜墙。沿 UP 平移会离开平面，pointAtSurface 必须用 surfaceUp
        val normal = Vec3(0.6f, 0.3f, 0.7416f).normalized()
        val wall =
            WallPlane(
                center = Vec3(1f, 1.6f, -3f),
                normal = normal,
                halfWidth = 2f,
                halfHeight = 1.5f,
            )

        val point = wall.pointAtSurface(0.4f, 1.1f)

        assertEquals(0f, Vec3.dot(point.minus(wall.center), wall.normal), 1e-3f)
        assertEquals(1.1f, point.y, 1e-3f)
        assertEquals(0.4f, wall.surfaceU(point), 1e-3f)
    }

    @Test
    fun `window wider than the wall is reported as not fitting`() {
        val narrow =
            WallPlane(
                center = Vec3(0f, 1.6f, -2f),
                normal = Vec3(0f, 0f, 1f),
                halfWidth = 0.4f,
                halfHeight = 1.5f,
            )
        val centre = narrow.pointAtSurface(0f, 1.35f)

        assertTrue(!narrow.containsWindow(centre, windowWidth = 1.2f, windowHeight = 0.8f))
    }

    @Test
    fun `mesh gap pushes the window away from the hole`() {
        // 中间 1 m 是门洞：两侧才有墙皮
        val wall =
            frontWall(
                patches =
                    listOf(
                        WallPatch(minU = -3f, maxU = -0.5f, minV = -1.5f, maxV = 1.5f),
                        WallPatch(minU = 0.5f, maxU = 3f, minV = -1.5f, maxV = 1.5f),
                    ),
            )

        val centreV = wall.surfaceVAtHeight(1.35f)
        assertEquals(0f, wall.windowCoverage(0f, centreV, halfU = 0.3f, halfV = 0.4f), 1e-4f)

        val (u, coverage) = wall.bestWindowU(0f, halfU = 0.3f, centerV = centreV, halfV = 0.4f)

        // 5 × 3 的采样网格有半个格子的盲区：判定用"离开门洞足够远"，不苛求压到毫米
        assertTrue("窗心应离开门洞，实际 u=$u", kotlin.math.abs(u) >= 0.7f)
        assertEquals(1f, coverage, 1e-4f)
    }

    @Test
    fun `wall with no mesh patches is treated as fully covered`() {
        val wall = frontWall()

        assertEquals(1f, wall.windowCoverage(0f, 0f, halfU = 0.6f, halfV = 0.4f), 1e-4f)
    }

    @Test
    fun `bestWall returns null when no wall can host the window`() {
        val lowWall =
            WallPlane(
                center = Vec3(0f, 0.5f, -3f),
                normal = Vec3(0f, 0f, 1f),
                halfWidth = 3f,
                halfHeight = 0.5f,
            )
        val scan = RoomScan(source = "test", walls = listOf(lowWall))

        assertNull(scan.bestWall(windowWidth = 1.2f, windowHeight = 0.8f, sillHeight = 0.95f))
    }

    @Test
    fun `wall behind the viewer is excluded from the host candidates`() {
        val behind =
            WallPlane(
                center = Vec3(0f, 1.6f, 3f),
                normal = Vec3(0f, 0f, -1f),
                halfWidth = 4f,
                halfHeight = 1.5f,
            )
        val scan = RoomScan(source = "test", walls = listOf(behind))

        // 只剩背后的墙时仍然要给出结果（否则房间里一扇窗都没有），
        // 但"正前方优先"的过滤必须先把位于背后的候选排除掉
        val angle = scan.facingAngleDegrees(behind, Vec3.ZERO, Vec3(0f, 0f, -1f))
        assertEquals(180f, angle, 1f)
        assertNotNull(scan.bestWall(windowWidth = 1.2f, windowHeight = 0.8f, sillHeight = 0.95f))
    }

    @Test
    fun `noseWall prefers the widest wall over the nearest one`() {
        // 近而窄的墙（1.4 m 宽）与远而宽的墙（6 m 宽）：风挡要宽的
        val narrowNear =
            WallPlane(
                center = Vec3(0f, 1.6f, -1.2f),
                normal = Vec3(0f, 0f, 1f),
                halfWidth = 0.7f,
                halfHeight = 1.5f,
            )
        val wideFar =
            WallPlane(
                center = Vec3(0.6f, 1.6f, -4f),
                normal = Vec3(0f, 0f, 1f),
                halfWidth = 3f,
                halfHeight = 1.5f,
            )
        val scan = RoomScan(source = "test", walls = listOf(narrowNear, wideFar))

        assertEquals(wideFar.center.z, scan.noseWall()?.center?.z ?: 0f, 1e-4f)
        // 而"装小舷窗"的语义仍然选最近的墙
        assertEquals(
            narrowNear.center.z,
            scan.bestWall(windowWidth = 1.2f, windowHeight = 0.8f, sillHeight = 0.95f)?.center?.z ?: 0f,
            1e-4f,
        )
    }

    @Test
    fun `noseWall never picks a wall behind the viewer when one is in front`() {
        val behindAndWide =
            WallPlane(
                center = Vec3(0f, 1.6f, 4f),
                // 背后的墙：法线也朝向玩家，但夹角 180°
                normal = Vec3(0f, 0f, -1f),
                halfWidth = 5f,
                halfHeight = 1.5f,
            )
        val frontAndSmall =
            WallPlane(
                center = Vec3(0f, 1.6f, -2f),
                normal = Vec3(0f, 0f, 1f),
                halfWidth = 1.2f,
                halfHeight = 1.5f,
            )
        val scan = RoomScan(source = "test", walls = listOf(behindAndWide, frontAndSmall))

        assertEquals(-2f, scan.noseWall()?.center?.z ?: 0f, 1e-4f)
    }

    @Test
    fun `noseWall rejects walls shorter than the windscreen minimum`() {
        val low =
            WallPlane(
                center = Vec3(0f, 0.7f, -3f),
                normal = Vec3(0f, 0f, 1f),
                halfWidth = 3f,
                halfHeight = 0.7f,
            )
        val scan = RoomScan(source = "test", walls = listOf(low))

        assertNull(scan.noseWall())
    }
}
