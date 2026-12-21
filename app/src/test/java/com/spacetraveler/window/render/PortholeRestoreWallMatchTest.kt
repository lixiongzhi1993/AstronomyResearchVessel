package com.spacetraveler.window.render

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「侧墙窗在房间重扫后按存档墙面尺寸找回」的纯函数契约（零 SDK）。
 *
 * 背景（2026-12-05）：[PortholeRestoreAttachmentTest] 修的是**前墙**窗 —— 离墙窗本来就画在
 * 默认面（前墙）上，按前墙矩形吸附不会挪动它。但左 / 右 / 后墙的窗没有这个前提：它们的
 * `anchor` / `outline` 是**原那面侧墙**的平面坐标，用前墙矩形判会挂错墙（坐标含义直接变）。
 *
 * 这里钉的口径：只认**存档 `host` 的半尺寸**与本次扫描某面墙一致、且轮廓仍落在该墙矩形内的窗；
 * 尺寸同时对上多面墙时不吸附（不猜），原本就悬浮的窗不进入本函数。
 */
class PortholeRestoreWallMatchTest {

    /** 一面朝 `+X` 的左墙：原点 `(−3, 1.3, 0)`、2.6 × 2.6 m（半尺寸 1.3 × 1.3）。 */
    private val leftFrame =
        PlaneFrame(
            originM = Vec3(-3f, 1.3f, 0f),
            rightAxis = Vec3(0f, 0f, -1f),
            upAxis = Vec3.UP,
            normalAxis = Vec3(1f, 0f, 0f),
            halfWidthM = 1.3f,
            halfHeightM = 1.3f,
        )

    /** 一面朝 `+Z` 的前墙：6 × 3 m（半尺寸 3 × 1.5），与左墙尺寸不同。 */
    private val frontFrame =
        PlaneFrame(
            originM = Vec3(0f, 1.5f, -3f),
            rightAxis = Vec3.RIGHT,
            upAxis = Vec3.UP,
            normalAxis = Vec3(0f, 0f, 1f),
            halfWidthM = 3f,
            halfHeightM = 1.5f,
        )

    private val leftPlaneId = PlaneId(101L)
    private val frontPlaneId = PlaneId(202L)
    private val twinLeftPlaneId = PlaneId(303L)

    private fun surface(kind: SurfaceKind, frame: PlaneFrame, planeId: PlaneId): HostSurface =
        HostSurface(kind = kind, frame = frame, hostPlane = frame.toHostPlane(planeId))

    private val leftSurface = surface(SurfaceKind.LEFT, leftFrame, leftPlaneId)
    private val frontSurface = surface(SurfaceKind.FRONT, frontFrame, frontPlaneId)

    /** 存档里记录的左墙（尺寸与本次扫描一致，只是平面 id 已经换了）。 */
    private val storedLeftHost =
        HostPlane(planeId = PlaneId(999L), halfWidthM = 1.3f, halfHeightM = 1.3f)

    /** 一扇原本吸附在左墙上的窗（坐标是左墙平面坐标）。 */
    private fun leftWallPorthole(
        id: Long = 1L,
        host: HostPlane? = storedLeftHost,
    ): PortholeRecord =
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline =
                listOf(
                    Point2(-0.9f, -0.9f),
                    Point2(0.9f, -0.9f),
                    Point2(0.9f, 0.9f),
                    Point2(-0.9f, 0.9f),
                ),
            style = PortholeStyle(),
            host = host,
            anchor = Point2(0f, 0.1f),
        )

    /** `reconcileHosts` 失配后的同一条记录：`host` 已置空。 */
    private fun detachedOf(record: PortholeRecord): PortholeRecord = record.copy(host = null)

    @Test
    fun `侧墙窗按存档尺寸找回 位置不动`() {
        val before = leftWallPorthole()
        val result =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(before),
                reconciled = listOf(detachedOf(before)),
                surfaces = listOf(frontSurface, leftSurface),
            )

        val repaired = result.records.single()
        assertEquals("必须吸回左墙，而不是默认前墙", leftPlaneId, repaired.host?.planeId)
        assertEquals(before.anchor, repaired.anchor)
        assertEquals(before.outline, repaired.outline)
        assertEquals(1, result.reattached.size)
        assertEquals(SurfaceKind.LEFT, result.reattached.single().kind)
        assertTrue(result.ambiguousIds.isEmpty())
    }

    @Test
    fun `尺寸对得上但轮廓出墙的窗保持悬浮`() {
        val before = leftWallPorthole().copy(outline = listOf(Point2(2.0f, 0f), Point2(2.4f, 0f), Point2(2.4f, 1f)))
        val result =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(before),
                reconciled = listOf(detachedOf(before)),
                surfaces = listOf(leftSurface),
            )

        assertNull("轮廓出墙不能吸（玩家布置不能自己跑）", result.records.single().host)
        assertTrue(result.reattached.isEmpty())
        assertTrue(result.ambiguousIds.isEmpty())
    }

    @Test
    fun `尺寸同时对上两面墙时不吸 记入 ambiguous`() {
        // 对称房间：左右墙尺寸相同，仅凭尺寸无法区分，宁可保持悬浮也不猜
        val twinLeft =
            surface(
                kind = SurfaceKind.LEFT,
                frame = leftFrame.copy(originM = Vec3(3f, 1.3f, 0f), normalAxis = Vec3(-1f, 0f, 0f)),
                planeId = twinLeftPlaneId,
            )
        val before = leftWallPorthole()
        val result =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(before),
                reconciled = listOf(detachedOf(before)),
                surfaces = listOf(leftSurface, twinLeft),
            )

        assertNull(result.records.single().host)
        assertTrue(result.reattached.isEmpty())
        assertEquals(listOf(1L), result.ambiguousIds)
    }

    @Test
    fun `尺寸差超过容差不吸`() {
        val before = leftWallPorthole().copy(host = storedLeftHost.copy(halfWidthM = 2.6f))
        val result =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(before),
                reconciled = listOf(detachedOf(before)),
                surfaces = listOf(leftSurface),
            )

        assertNull(result.records.single().host)
    }

    @Test
    fun `原本就悬浮的窗不进入本函数`() {
        // 存档里没有 host 行的窗：坐标是默认面（前墙）的，必须留给前墙兜底
        val floating = leftWallPorthole(host = null)
        val result =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(floating),
                reconciled = listOf(floating),
                surfaces = listOf(leftSurface),
            )

        assertNull(result.records.single().host)
        assertTrue(result.reattached.isEmpty())
    }

    @Test
    fun `这次已经匹配到墙的窗原样保留`() {
        val before = leftWallPorthole()
        val matched = before.copy(host = leftSurface.hostPlane)
        val reconciled = listOf(matched)
        val result =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(before),
                reconciled = reconciled,
                surfaces = listOf(leftSurface),
            )

        assertEquals(leftPlaneId, result.records.single().host?.planeId)
        assertSame("没有失配窗时不该重建列表", reconciled, result.records)
    }

    @Test
    fun `多扇窗各自判定 互不影响`() {
        val left = leftWallPorthole(id = 1L)
        val front = leftWallPorthole(id = 2L, host = frontSurface.hostPlane).copy(
            outline =
                listOf(
                    Point2(-2f, -1f),
                    Point2(2f, -1f),
                    Point2(2f, 1f),
                    Point2(-2f, 1f),
                ),
        )
        val result =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(left, front),
                reconciled = listOf(detachedOf(left), detachedOf(front)),
                surfaces = listOf(frontSurface, leftSurface),
            )

        assertEquals(leftPlaneId, result.records[0].host?.planeId)
        assertEquals(frontPlaneId, result.records[1].host?.planeId)
        assertEquals(2, result.reattached.size)
    }

    @Test
    fun `轮廓出墙的侧墙窗 两道自愈都不吸`() {
        // 2026-12-05 模拟器实测的组合缺陷：侧墙窗失配后轮廓超出侧墙、却恰好落在前墙矩形内，
        // 前墙兜底会按"轮廓在前墙内"把它吸过去 —— 等于把窗从侧墙挪到前墙。
        val overhang =
            leftWallPorthole().copy(
                outline = listOf(Point2(-2f, -1f), Point2(2f, -1f), Point2(2f, 1f), Point2(-2f, 1f)),
            )
        val byStored =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(overhang),
                reconciled = listOf(detachedOf(overhang)),
                surfaces = listOf(frontSurface, leftSurface),
            )
        val final =
            attachFloatingToFrontWall(
                beforeReconcile = listOf(overhang),
                reconciled = byStored.records,
                frontSurface = frontSurface,
            )

        assertNull("两道自愈都不能把侧墙窗吸到前墙", final.single().host)
    }

    @Test
    fun `两表长度不一致时立刻失败`() {
        val before = leftWallPorthole()
        val thrown =
            runCatching {
                attachFloatingToStoredWall(
                    beforeReconcile = listOf(before),
                    reconciled = emptyList(),
                    surfaces = listOf(leftSurface),
                )
            }.exceptionOrNull()

        assertTrue("调用方配错记录时必须在恢复前失败，而不是静默丢窗", thrown is IllegalArgumentException)
    }
}
