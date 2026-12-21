package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 演示房间的几何（缺口 #3 的兜底）。
 *
 * 兜底房间必须**真的能用**：能被 `noseWall()` / `bestWall()` 选中、面高够装窗、
 * 地板天花板都在。这几条不满足的话，"使用演示房间"按钮就是一个更糟的空界面。
 */
class DemoRoomTest {

    @Test
    fun `demo room is tagged as demo so it can never be mistaken for a real scan`() {
        val scan = demoRoomScan()

        assertEquals(DEMO_ROOM_SOURCE, scan.source)
        assertTrue(scan.isDemoRoom)
    }

    @Test
    fun `demo room has four walls plus floor and ceiling`() {
        val scan = demoRoomScan()

        assertEquals(4, scan.walls.size)
        assertEquals(2, scan.horizontalSurfaces.size)
        assertNotNull(scan.horizontalSurface(HorizontalKind.FLOOR))
        assertNotNull(scan.horizontalSurface(HorizontalKind.CEILING))
    }

    @Test
    fun `every demo wall faces the room interior`() {
        val scan = demoRoomScan()

        scan.walls.forEach { wall ->
            // 法线必须朝原点（玩家脚下）：朝外的话窗会贴在墙背面，从房间里看不见
            val toCentre = Vec3(-wall.center.x, 0f, -wall.center.z)
            assertTrue(
                "墙面 ${wall.describe()} 的法线没有朝房间内",
                Vec3.dot(wall.normal, toCentre) > 0f,
            )
        }
    }

    @Test
    fun `demo walls are tall enough for the default window`() {
        val scan = demoRoomScan()

        scan.walls.forEach { wall ->
            assertTrue(
                "墙面 ${wall.describe()} 太矮，装不下 0.8 m 的窗",
                wall.canHost(windowWidth = 1.2f, windowHeight = 0.8f, sillHeight = 0.95f),
            )
        }
    }

    @Test
    fun `noseWall picks the front wall so the windscreen is not behind the player`() {
        val scan = demoRoomScan()

        val nose = scan.noseWall()

        assertNotNull(nose)
        // 前墙在 −Z（Stage 约定：−Z 是正前方）
        assertEquals(-2.6f, nose!!.center.z, 1e-4f)
        assertEquals(0f, nose.center.x, 1e-4f)
    }

    @Test
    fun `bestWall returns a host whose window rectangle stays on the surface`() {
        val scan = demoRoomScan()

        val wall = scan.bestWall(windowWidth = 1.2f, windowHeight = 0.8f, sillHeight = 0.95f)

        assertNotNull(wall)
        val centreY = wall!!.clampedWindowCenterY(windowHeight = 0.8f, sillHeight = 0.95f)
        val centre = wall.pointAtSurface(0f, centreY)
        assertEquals(1.35f, centre.y, 1e-4f)
        assertTrue(wall.containsWindow(centre, windowWidth = 1.2f, windowHeight = 0.8f))
    }

    @Test
    fun `floor sits at the player's feet and ceiling at the wall top`() {
        val scan = demoRoomScan()

        val floor = scan.horizontalSurface(HorizontalKind.FLOOR)!!
        val ceiling = scan.horizontalSurface(HorizontalKind.CEILING)!!

        assertEquals(0f, floor.center.y, 1e-4f)
        // 墙高 2.6 m：天花板必须与墙顶同高，否则"头顶那扇窗"会浮在空中或埋进墙里
        assertEquals(2.6f, ceiling.center.y, 1e-4f)
        assertEquals(floor.halfWidth, ceiling.halfWidth, 1e-4f)
        assertEquals(floor.halfHeight, ceiling.halfHeight, 1e-4f)
    }

    @Test
    fun `demo room is deterministic so readouts stay comparable across restarts`() {
        assertEquals(demoRoomScan(), demoRoomScan())
    }
}
