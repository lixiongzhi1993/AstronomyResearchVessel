package com.spacetraveler.window.session

import com.spacetraveler.math.Vec3
import com.spacetraveler.room.WallPatch
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长按 Home 重置视野时舷窗吸附墙面 + 重叠挤出（设计 §6.2）的纯几何锁。
 */
class PortholeWallResnapTest {
    private val eye = Vec3(0f, 1.5f, 0f)

    private val frontFrame =
        PlaneFrame(
            originM = Vec3(0f, 1.5f, -2f),
            rightAxis = Vec3.RIGHT,
            upAxis = Vec3.UP,
            normalAxis = -Vec3.FORWARD,
            halfWidthM = 2f,
            halfHeightM = 1.5f,
        )
    private val frontWall =
        HostSurface(SurfaceKind.FRONT, frontFrame, frontFrame.toHostPlane(PlaneId(7)))

    /**
     * 右墙：法线 -X 指向房间内侧；局部 x 沿世界 +Z（从屋内看右墙，右手方向）。
     * 只开一块 `x∈[0.2, 1.5]` 的真实补丁，用来验证不会吸到门洞区域。
     */
    private val rightFrame =
        PlaneFrame(
            originM = Vec3(2f, 1.5f, 0f),
            rightAxis = Vec3(0f, 0f, 1f),
            upAxis = Vec3.UP,
            normalAxis = -Vec3.RIGHT,
            halfWidthM = 2f,
            halfHeightM = 1.5f,
        )
    private val rightWall =
        HostSurface(
            SurfaceKind.RIGHT,
            rightFrame,
            rightFrame.toHostPlane(PlaneId(8)),
            patches = listOf(WallPatch(0.2f, 1.5f, -1.45f, 1.45f)),
        )

    private val outline =
        listOf(
            Point2(-0.3f, -0.3f),
            Point2(0.3f, -0.3f),
            Point2(0.3f, 0.3f),
            Point2(-0.3f, 0.3f),
        )

    private fun window(
        id: Long,
        host: HostSurface = frontWall,
        anchor: Point2 = Point2(0f, 0f),
    ) = PortholeRecord(
        id = id,
        state = PortholeState.REAL,
        shapes = emptyList(),
        outline = outline.map { it + anchor },
        style = PortholeStyle(color = FrameColor.GOLD),
        host = host.hostPlane,
        anchor = anchor,
        autoInstalled = true,
    )

    private fun position(record: PortholeRecord, surfaces: List<HostSurface>): Vec3 =
        record.host!!.frameOn(surfaces)!!.toWorld(record.anchor)

    @Test
    fun nearestWallSnapsWindowIntoRealPatchAndClampsMargin() {
        // 窗原本浮在旧的临时平面上，位于右墙外侧 0.5 m；距前墙很远，最近的是右墙。
        val oldFrame =
            PlaneFrame(
                originM = Vec3(2.5f, 1.5f, 0f),
                rightAxis = Vec3.RIGHT,
                upAxis = Vec3.UP,
                normalAxis = -Vec3.FORWARD,
                halfWidthM = 2f,
                halfHeightM = 1.5f,
            )
        val floating = window(3).floating(oldFrame)
        val result =
            resnapRealWindowsToWalls(
                listOf(floating),
                listOf(frontWall, rightWall),
                eye,
            ).single()

        assertEquals(PlaneId(8), result.host?.planeId)
        assertTrue(result.isAttachedToWall)
        // 投影到右墙局部 x=0 落在补丁左边界外，夹到 0.2；y=0 留白内。
        assertEquals(0.2f, result.anchor.x, 0.0001f)
        assertEquals(0f, result.anchor.y, 0.0001f)
        assertEquals(0.36f, polygonArea(result.outline), 0.0001f)
    }

    @Test
    fun highestIdOverlappingWindowIsExtrudedTowardPlayerByTenCentimeterSteps() {
        val lower = window(2)
        val higher = window(5)
        val result =
            resnapRealWindowsToWalls(
                listOf(higher, lower),
                listOf(frontWall, rightWall),
                eye,
            )
        val byId = result.associateBy { it.id }
        val first = byId.getValue(2)
        val second = byId.getValue(5)
        assertTrue(first.isAttachedToWall)
        assertEquals(-2f, position(first, listOf(frontWall, rightWall)).z, 0.0001f)
        assertFalse(second.isAttachedToWall)
        assertEquals(-1.9f, position(second, listOf(frontWall, rightWall)).z, 0.0001f)
    }

    @Test
    fun windowsAlreadyInsideWallBoundsStayPutAndNonWallSurfacesAreIgnored() {
        val window = window(9, anchor = Point2(1.5f, 0.2f))
        val floorFrame =
            PlaneFrame(Vec3(0f, 0f, -2f), Vec3.RIGHT, Vec3.FORWARD, Vec3.UP, 2f, 2f)
        val floor =
            HostSurface(SurfaceKind.FLOOR, floorFrame, floorFrame.toHostPlane(PlaneId(9)))
        val result =
            resnapRealWindowsToWalls(
                listOf(window),
                listOf(frontWall, floor),
                eye,
            ).single()
        assertEquals(window, result)
    }
}
