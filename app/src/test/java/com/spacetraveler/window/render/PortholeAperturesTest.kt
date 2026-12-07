package com.spacetraveler.window.render

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 「吸附在墙上的舷窗 → 一个防墙壁遮挡的柱体」的纯函数契约（零 SDK）。
 *
 * 背景（2026-12-03 用户）：逐像素房间遮挡会把墙写进深度，吸在墙上的舷窗只要玻璃 / 窗框 /
 * 球冠不在墙面朝房间的那一侧，就会被墙整块挡掉。口径是**柱体**：截面 = 舷窗边框轮廓，
 * 沿墙法线两侧各 0.5 m。**只有吸附状态生效**；离墙的窗按普通虚拟物体被正常遮挡。
 *
 * 所以要在这里钉死三件事：截面用的是轮廓本身、柱体厚 1 m、离墙窗不产生挖孔区。
 */
class PortholeAperturesTest {

    /** 一面朝 `+Z` 的正墙：原点在 (0, 1.5, −2)，`x` 向右、`y` 向上、法线朝房间 `+Z`。 */
    private val frontFrame =
        PlaneFrame(
            originM = Vec3(0f, 1.5f, -2f),
            rightAxis = Vec3.RIGHT,
            upAxis = Vec3.UP,
            normalAxis = Vec3(0f, 0f, 1f),
            halfWidthM = 2f,
            halfHeightM = 1.5f,
        )

    private val frontPlaneId = PlaneId(42L)

    /**
     * 圆形舷窗：8 边形近似、半径 0.30 m、圆心在墙面坐标 (0.4, 0.2)。
     *
     * 用多边形而不是真圆，是因为注册表里的真实轮廓本来就是多边形（圆形窗也是采样出来的）。
     */
    private fun roundPorthole(
        id: Long = 1L,
        center: Point2 = Point2(0.4f, 0.2f),
        radiusM: Float = 0.30f,
        host: HostPlane? = HostPlane(planeId = frontPlaneId, halfWidthM = 2f, halfHeightM = 1.5f),
    ): PortholeRecord {
        val outline =
            (0 until 8).map { index ->
                val angle = index * (2.0 * Math.PI / 8.0)
                Point2(
                    center.x + (radiusM * cos(angle)).toFloat(),
                    center.y + (radiusM * sin(angle)).toFloat(),
                )
            }
        return PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = PortholeStyle(thickness = FrameThickness.MEDIUM),
            host = host,
            anchor = center,
        )
    }

    @Test
    fun `墙上舷窗生成一条柱体 截面用轮廓本身`() {
        val record = roundPorthole()
        val apertures = aperturesOfPortholes(listOf(record), mapOf(frontPlaneId to frontFrame), frontFrame)

        assertEquals("一扇吸附在墙上的窗必须有一条挖孔区", 1, apertures.size)
        val aperture = apertures.single()
        // 截面 = 轮廓逐点换算到 Stage，不是"重心 + 外接半径"的圆。
        assertEquals("截面点数应等于轮廓点数", record.outline.size, aperture.rimPolygonM.size)
        // 重心 = 墙面坐标 (0.4, 0.2) 换到 Stage：原点 (0,1.5,−2) + 右轴·0.4 + 上轴·0.2
        assertEquals(0.4f, aperture.centerM.x, 1e-3f)
        assertEquals(1.7f, aperture.centerM.y, 1e-3f)
        assertEquals(-2f, aperture.centerM.z, 1e-3f)
        assertEquals("柱子两侧各 0.5 m", 0.5f, aperture.halfThicknessM, 1e-6f)
        assertEquals("窗框带宽要算进截面余量", FrameThickness.MEDIUM.bandWidthM, aperture.bezelWidthM, 1e-6f)
        assertEquals("法线朝房间内侧", 1f, aperture.intoRoomNormal.z, 1e-6f)
    }

    @Test
    fun `离墙的窗没有防遮挡区间`() {
        // 2026-12-03 用户：只有在吸附到墙壁时生效；未吸附状态可以被所有物体和房间 mesh 遮挡。
        val floating = roundPorthole(host = null)
        assertTrue(
            "离墙窗不该挖任何墙",
            aperturesOfPortholes(listOf(floating), mapOf(frontPlaneId to frontFrame), frontFrame).isEmpty(),
        )
    }

    @Test
    fun `吸附着但这次没扫到那面墙时按渲染落面挖同一面`() {
        // 渲染侧对"找不到自己那面墙"的吸附窗会退回默认面（前墙）照样画出来；
        // 挖孔必须跟着同一面，否则墙上画着一扇窗、墙的深度却整块盖住它（BUG-0255 #2）。
        val record = roundPorthole()
        val apertures =
            aperturesOfPortholes(
                records = listOf(record),
                framesByPlane = emptyMap(),
                defaultFrame = frontFrame,
            )
        assertEquals(1, apertures.size)
        assertEquals(-2f, apertures.single().centerM.z, 1e-3f)
    }

    @Test
    fun `多扇窗各自一条柱体 顺序与注册表一致`() {
        val left = roundPorthole(id = 1L, center = Point2(-1.0f, 0f), radiusM = 0.25f)
        val right = roundPorthole(id = 2L, center = Point2(1.0f, 0f), radiusM = 0.35f)
        val apertures =
            aperturesOfPortholes(listOf(left, right), mapOf(frontPlaneId to frontFrame), frontFrame)

        assertEquals(2, apertures.size)
        assertEquals("顺序应与注册表一致", -1.0f, apertures[0].centerM.x, 1e-3f)
        assertEquals(1.0f, apertures[1].centerM.x, 1e-3f)
        assertTrue("大窗的截面外接半径要大于小窗", apertures[1].carveRadiusM > apertures[0].carveRadiusM)
    }

    @Test
    fun `轮廓半径覆盖每一个顶点`() {
        val outline = roundPorthole().outline
        val radiusM = outlineRadiusM(outline)
        assertTrue(radiusM > 0f)
        val center = outlinePolygonCenter(outline)
        for (point in outline) {
            val dx = point.x - center.x
            val dy = point.y - center.y
            val distance = kotlin.math.sqrt(dx * dx + dy * dy)
            assertTrue("半径必须包住每个轮廓点", distance <= radiusM + 1e-4f)
        }
    }

    @Test
    fun `轮廓点不足三个时没有挖孔区`() {
        val degenerate = roundPorthole().copy(outline = listOf(Point2(0f, 0f), Point2(0.1f, 0f)))
        assertTrue(
            aperturesOfPortholes(listOf(degenerate), mapOf(frontPlaneId to frontFrame), frontFrame).isEmpty(),
        )
        assertEquals(0f, outlineRadiusM(degenerate.outline), 1e-6f)
    }
}

/** 多边形面积重心（测试内自算，避免依赖被测实现）。 */
private fun outlinePolygonCenter(polygon: List<Point2>): Point2 {
    var doubledArea = 0f
    var weightedX = 0f
    var weightedY = 0f
    for (index in polygon.indices) {
        val current = polygon[index]
        val next = polygon[(index + 1) % polygon.size]
        val product = current.x * next.y - next.x * current.y
        doubledArea += product
        weightedX += (current.x + next.x) * product
        weightedY += (current.y + next.y) * product
    }
    val divisor = 3f * doubledArea
    return Point2(weightedX / divisor, weightedY / divisor)
}
