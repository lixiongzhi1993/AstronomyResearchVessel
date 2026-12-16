package com.spacetraveler.window.render

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 舷窗抓握几何的纯函数用例（用户 2026-12-07 的两条抓握语义）。
 *
 * 四个判据各一组：
 * 1. 玻璃沿墙滑：只取平面内位移，法向分量被丢掉；
 * 2. 手到窗面矩形的距离：矩形内、侧向超出、法向远离三种形态；
 * 3. 自动吸附：20 cm / 20° 都在界内才命中；
 * 4. 落点出墙不吸附（否则 `attachWindowTo` 会把窗推到墙外，等于吸附失败）。
 */
class PortholeGrabGeometryTest {

    /** 前墙坐标系：面心在 (0, 1.5, −3)，法线 +Z（指向房间内侧），x 右、y 上。 */
    private val frontFrame =
        PlaneFrame(
            originM = Vec3(0f, 1.5f, -3f),
            rightAxis = Vec3(1f, 0f, 0f),
            upAxis = Vec3(0f, 1f, 0f),
            normalAxis = Vec3(0f, 0f, 1f),
            halfWidthM = 1.5f,
            halfHeightM = 1.2f,
        )

    /** 右侧墙坐标系：与前墙在 x=1.5 处相接，面心 (1.5, 1.5, −2)，法线 −X（指向房间内侧）。 */
    private val rightFrame =
        PlaneFrame(
            originM = Vec3(1.5f, 1.5f, -2f),
            rightAxis = Vec3(0f, 0f, -1f),
            upAxis = Vec3(0f, 1f, 0f),
            normalAxis = Vec3(-1f, 0f, 0f),
            halfWidthM = 2f,
            halfHeightM = 1.2f,
        )

    private val frontSurface = HostSurface(SurfaceKind.FRONT, frontFrame, frontFrame.toHostPlane(PlaneId(1L)))
    private val rightSurface = HostSurface(SurfaceKind.RIGHT, rightFrame, rightFrame.toHostPlane(PlaneId(2L)))

    /** 墙上那扇真实窗：正六边形，半径 0.4 m，落在前墙中心。 */
    private fun realWindow(radiusM: Float = 0.4f): PortholeRecord =
        PortholeRecord(
            id = 7L,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = RegularPolygonShape(
                sideCount = 6,
                center = Point2(0f, 0f),
                circumradiusM = radiusM,
                rotationRad = 0f,
            ).outlinePolygon(),
            style = PortholeStyle(),
            host = frontSurface.hostPlane,
            anchor = Point2(0f, 0f),
        )

    @Test
    fun gazePicksNearestOutlineAndGrabsFloatingGlassAsAFrame() {
        val eye = Vec3(0f, 1.5f, 0f)
        val far = realWindow()
        val nearer = frontFrame.copy(originM = Vec3(0f, 1.5f, -1f))
        val surface = HostSurface(SurfaceKind.FRONT, nearer, nearer.toHostPlane(PlaneId(3L)))
        val near = far.copy(id = 8L, host = surface.hostPlane)
        val surfaces = listOf(frontSurface, surface)
        val windows = listOf(far, near)
        val hit = requireNotNull(wallPortholeAtGaze(windows, surfaces, eye, Vec3.FORWARD))
        assertEquals(8L, hit.id)
        assertTrue(hit.glass)
        // 六边形外接矩形内的角落，已经超出玻璃和边框带。
        val corner = Vec3(0.39f, 0.34f, -1f).normalized()
        assertNull(wallPortholeAtGaze(listOf(near), surfaces, eye, corner))
        val floating = near.copy(host = surface.hostPlane.copy(spatialFrame = nearer))
        val pickup = requireNotNull(wallPortholeAtGaze(listOf(far, floating), surfaces, eye, Vec3.FORWARD))
        assertEquals(floating.id, pickup.id)
        assertFalse(pickup.glass)
        assertNull(wallPortholeAtGaze(listOf(floating.copy(host = null)), surfaces, eye, Vec3.FORWARD))
        val editing = floating.copy(state = PortholeState.EDITING, outline = emptyList())
        assertNull(wallPortholeAtGaze(listOf(editing), surfaces, eye, Vec3.FORWARD))
        assertNull(wallPortholeAtGaze(windows, surfaces, eye, -Vec3.FORWARD))
    }

    @Test
    fun `玻璃沿墙滑只取平面内位移`() {
        val from = Vec3(0f, 1.5f, -2.5f)
        // 右 10 cm、上 5 cm、朝墙推 30 cm（法向分量必须被丢掉）
        val to = Vec3(0.10f, 1.55f, -2.8f)
        val delta = slideDeltaOnPlane(from, to, frontFrame)
        assertEquals(0.10f, delta.x, 1e-5f)
        assertEquals(0.05f, delta.y, 1e-5f)
    }

    @Test
    fun `手在窗面矩形里时距离等于离面距离`() {
        val shape = windowGrabShapeOf(realWindow(), frontFrame)
        assertNotNull(shape)
        val handle = requireNotNull(shape)
        // 窗心正前方 6 cm
        val hand = shape.centerM.plus(frontFrame.normalAxis.times(0.06f))
        assertEquals(0.06f, handGapToWindowM(handle, frontFrame, hand), 1e-4f)
    }

    @Test
    fun `手在矩形外时按欧氏距离算`() {
        val handle = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        // 沿 x 多走 10 cm（半宽 0.4 → 0.5），离面 0
        val hand = handle.centerM.plus(frontFrame.rightAxis.times(handle.halfWidthM + 0.10f))
        assertEquals(0.10f, handGapToWindowM(handle, frontFrame, hand), 1e-4f)
    }

    @Test
    fun `窗心离墙 15 cm 且基本正对时吸附到前墙`() {
        val center = frontFrame.originM.plus(frontFrame.normalAxis.times(0.15f))
        val snap = autoSnapTarget(center, frontFrame.normalAxis, listOf(frontSurface, rightSurface))
        assertNotNull(snap)
        assertEquals(SurfaceKind.FRONT, requireNotNull(snap).surface.kind)
        assertEquals(0.15f, requireNotNull(snap).distanceM, 1e-4f)
        assertTrue(requireNotNull(snap).angleDeg < 1f)
    }

    @Test
    fun `窗心离墙 25 cm 时不吸附`() {
        val center = frontFrame.originM.plus(frontFrame.normalAxis.times(0.25f))
        assertNull(autoSnapTarget(center, frontFrame.normalAxis, listOf(frontSurface, rightSurface)))
    }

    @Test
    fun `夹角 25 度时不吸附`() {
        val center = frontFrame.originM.plus(frontFrame.normalAxis.times(0.05f))
        val tilt = Math.toRadians(25.0).toFloat()
        val normal =
            Vec3(
                kotlin.math.sin(tilt),
                0f,
                kotlin.math.cos(tilt),
            )
        assertNull(autoSnapTarget(center, normal, listOf(frontSurface, rightSurface)))
    }

    @Test
    fun `夹角 10 度时吸附`() {
        val center = frontFrame.originM.plus(frontFrame.normalAxis.times(0.05f))
        val tilt = Math.toRadians(10.0).toFloat()
        val normal = Vec3(kotlin.math.sin(tilt), 0f, kotlin.math.cos(tilt))
        val snap = autoSnapTarget(center, normal, listOf(frontSurface, rightSurface))
        assertNotNull(snap)
        assertTrue(abs(requireNotNull(snap).angleDeg - 10f) < 0.5f)
    }

    @Test
    fun `落点投影出墙时不吸附`() {
        // 前墙半宽 1.5 m：窗心沿 x 走 1.7 m，投影出墙
        val center = frontFrame.originM.plus(frontFrame.rightAxis.times(1.7f)).plus(frontFrame.normalAxis.times(0.05f))
        assertNull(autoSnapTarget(center, frontFrame.normalAxis, listOf(frontSurface)))
    }

    @Test
    fun `两墙都可吸附时取夹角更小的那面`() {
        // 墙角附近：离前墙 10 cm、离右墙 8 cm，窗面法线正对前墙
        val center = Vec3(1.42f, 1.5f, -2.9f)
        val snap = autoSnapTarget(center, frontFrame.normalAxis, listOf(frontSurface, rightSurface))
        assertNotNull(snap)
        assertEquals(SurfaceKind.FRONT, requireNotNull(snap).surface.kind)
    }

    @Test
    fun `墙角另一侧时吸附到右墙`() {
        val center = Vec3(1.42f, 1.5f, -2.9f)
        val snap = autoSnapTarget(center, rightFrame.normalAxis, listOf(frontSurface, rightSurface))
        assertNotNull(snap)
        assertEquals(SurfaceKind.RIGHT, requireNotNull(snap).surface.kind)
    }

    @Test
    fun `窗面法线朝墙里时不吸附`() {
        val center = frontFrame.originM.plus(frontFrame.normalAxis.times(0.1f))
        // 反着按上去：法线朝墙里（180° 反向），夹角按 0 算会吸上，这里必须拒
        assertNull(autoSnapTarget(center, frontFrame.normalAxis.times(-1f), listOf(frontSurface)))
    }

    @Test
    fun `没有法线时不吸附`() {
        val center = frontFrame.originM.plus(frontFrame.normalAxis.times(0.1f))
        assertNull(autoSnapTarget(center, Vec3.ZERO, listOf(frontSurface)))
    }

    @Test
    fun `空轮廓的窗没有抓握几何`() {
        val record = realWindow().copy(outline = emptyList(), shapes = emptyList())
        assertNull(windowGrabShapeOf(record, frontFrame))
    }

    @Test
    fun `边框宽度进入抓握几何`() {
        val thin = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        val thick =
            requireNotNull(
                windowGrabShapeOf(realWindow().copy(style = PortholeStyle(thickness = com.spacetraveler.window.model.FrameThickness.THICK)), frontFrame),
            )
        assertTrue(thick.bandWidthM > thin.bandWidthM)
    }

    @Test
    fun `墙面矩形判据与承载面一致`() {
        assertEquals(true, frontSurface.hostPlane.contains(Point2(1.4f, 1.1f)))
        assertEquals(false, frontSurface.hostPlane.contains(Point2(1.6f, 0f)))
    }

    // ─────────────────── 2026-12-08：玻璃薄盒 + 4 段框条 ───────────────────
    //
    // 这一组的判据全部是"掌心到物体表面 ≤ 手球 5.5 cm + 物体侧 1 cm"，
    // 也就是 `GrabShell.touches()`。用例要同时锁住两件事：
    //   a) 侧着 / 背面摸得到（旧的两条手调余量只算法向距离，从侧面绕过去抓不到）；
    //   b) 窗心那块空气不再是边框（旧判据手悬在窗心 10 cm 外也能开始攒 3 s 自锁定）。

    @Test
    fun `玻璃薄盒：手从墙背面按过来也算贴住`() {
        val shape = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        val glass = portholeGlassShellOf(shape, frontFrame)
        // 墙面 z = −3，法线 +Z 指向房间内侧；手在墙背后 3 cm
        val hand = shape.centerM.minus(frontFrame.normalAxis.times(0.03f))
        assertTrue(glass.touches(hand))
    }

    @Test
    fun `玻璃薄盒：手在窗面正前方 12 cm 时够不到`() {
        val shape = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        val glass = portholeGlassShellOf(shape, frontFrame)
        val hand = shape.centerM.plus(frontFrame.normalAxis.times(0.12f))
        assertEquals(0.118f, glass.gapM(hand), 1e-3f)
        assertEquals(false, glass.touches(hand))
    }

    @Test
    fun `外框四段：窗心正前方 6 cm 是空的`() {
        val shape = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        val frameShell = portholeFrameShellsOf(shape, frontFrame)
        val hand = shape.centerM.plus(frontFrame.normalAxis.times(0.06f))
        // 六边形半宽 0.4 m：手在窗心时到最近框条还有 0.4 m 上下，远大于 6.5 cm 门槛
        assertTrue(frameShell.gapM(hand) > 0.3f)
        assertEquals(false, frameShell.touches(hand))
    }

    @Test
    fun `外框四段：手搭在左边框外沿上算贴住`() {
        val shape = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        val frameShell = portholeFrameShellsOf(shape, frontFrame)
        val bandHalf = shape.bandWidthM * 0.5f
        // 框条中心在法线方向偏移半个厚度、自身再半个厚度 → 正面在 0.04 m；
        // 手放在正面外 5 mm（模拟"手指搭在框的正面"）
        val hand =
            shape.centerM
                .minus(frontFrame.rightAxis.times(shape.halfWidthM + bandHalf))
                .plus(frontFrame.normalAxis.times(PORTHOLE_FRAME_HALF_DEPTH_M * 2f + 0.005f))
        assertEquals(0.005f, frameShell.gapM(hand), 1e-3f)
        assertTrue(frameShell.touches(hand))
    }

    @Test
    fun `外框四段：手从左侧绕到框的侧面也算贴住`() {
        val shape = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        val frameShell = portholeFrameShellsOf(shape, frontFrame)
        // 手在框的外侧、与框同一深度：只差 2 cm 侧向间隙 → 1 cm 外扩 + 5.5 cm 手球够得到
        val hand =
            shape.centerM
                .minus(frontFrame.rightAxis.times(shape.halfWidthM + shape.bandWidthM + 0.02f))
                .plus(frontFrame.normalAxis.times(PORTHOLE_FRAME_HALF_DEPTH_M))
        assertEquals(0.02f, frameShell.gapM(hand), 1e-3f)
        assertTrue(frameShell.touches(hand))
    }

    @Test
    fun `外框四段：手在窗心背面 6 cm 也不算框条`() {
        val shape = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        val frameShell = portholeFrameShellsOf(shape, frontFrame)
        val hand = shape.centerM.minus(frontFrame.normalAxis.times(0.06f))
        assertEquals(false, frameShell.touches(hand))
    }

    @Test
    fun `玻璃与框条的实体内部也算贴住_窗心空气仍然不算框`() {
        // 可抓握区 = 实体 ∪ 外扩 1 cm（2026-12-08 复核口径）：
        // 玻璃薄盒与框条长方体的内部距离恒为 0；窗心那块空气不在任何框条体内。
        val shape = requireNotNull(windowGrabShapeOf(realWindow(), frontFrame))
        val glass = portholeGlassShellOf(shape, frontFrame)
        assertEquals("玻璃盒中心（实体内部）距离 0", 0f, glass.gapM(shape.centerM), 1e-6f)
        assertTrue("掌心落在窗面上算贴住", glass.touches(shape.centerM))

        val frame = portholeFrameShellsOf(shape, frontFrame)
        val insideStrip =
            shape.centerM
                .minus(frontFrame.rightAxis.times(shape.halfWidthM + shape.bandWidthM * 0.5f))
                .plus(frontFrame.normalAxis.times(PORTHOLE_FRAME_HALF_DEPTH_M))
        assertEquals("左边框条体内距离 0", 0f, frame.gapM(insideStrip), 1e-4f)
        assertTrue("框条体内算贴住", frame.touches(insideStrip))
        assertTrue("窗心不在框条体内（框是环状，空腔是设计口径）", frame.gapM(shape.centerM) > 0.3f)
    }

    @Test
    fun `外框四段：边框带宽退化时没有可抓区域`() {
        val degenerate =
            WindowGrabShape(
                centerM = Vec3(0f, 1.5f, -3f),
                halfWidthM = 0.4f,
                halfHeightM = 0.3f,
                bandWidthM = 0f,
            )
        val frameShell = portholeFrameShellsOf(degenerate, frontFrame)
        assertTrue(frameShell is GrabShell.Compound && frameShell.shells.isEmpty())
        assertEquals(Float.MAX_VALUE, frameShell.gapM(degenerate.centerM), 0f)
    }
}
