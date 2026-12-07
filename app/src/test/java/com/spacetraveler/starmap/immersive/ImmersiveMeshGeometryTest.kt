package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * `ImmersiveMeshGeometry` 的纯函数锁。
 *
 * 锁的是**能被肉眼推翻的形状**：棱有没有出立方体、圈是不是在正对玩家的平面里、
 * 虚线数对不对、球面点是不是都在半径上。渲染是否真的画出来，仍需模拟器截图。
 */
class ImmersiveMeshGeometryTest {

    /** 通用浮点余量：1e-4 米 = 0.1 mm，小于本项目任何有意义的星图尺寸。 */
    private val epsilonM: Float = 1e-4f

    /** 顶点是否全部是有限数（防 NaN / Infinity 进网格后整块不显示）。 */
    private fun requireFinite(mesh: ImmersiveMeshGeometry.ImmersiveMeshData) {
        for (index in mesh.positionsM.indices) {
            assertTrue("顶点分量必须是有限数，index=$index", mesh.positionsM[index].isFinite())
        }
    }

    /** 取出第 [vertexIndex] 个顶点。 */
    private fun vertexAt(mesh: ImmersiveMeshGeometry.ImmersiveMeshData, vertexIndex: Int): Vec3 {
        val base = vertexIndex * 3
        return Vec3(mesh.positionsM[base], mesh.positionsM[base + 1], mesh.positionsM[base + 2])
    }

    @Test
    fun `立方体 12 条棱各有一圈方形截面`() {
        val mesh = ImmersiveMeshGeometry.cubeEdgeBars(edgeM = 2.0, halfWidthM = 0.0035f)

        // 12 条棱 × 4 个侧面 × 正反两个绕序 × 2 个三角形。
        assertEquals(192, mesh.triangleCount)
        assertEquals(576, mesh.vertexCount)
        requireFinite(mesh)
    }

    @Test
    fun `立方体棱线不超出立方体加自身粗细`() {
        val edgeM = 2.0
        val halfWidthM = 0.0035f
        val mesh = ImmersiveMeshGeometry.cubeEdgeBars(edgeM = edgeM, halfWidthM = halfWidthM)
        val limit = (edgeM * 0.5).toFloat() + halfWidthM + epsilonM
        for (index in 0 until mesh.vertexCount) {
            val point = vertexAt(mesh, index)
            assertTrue("x 越界：$point", abs(point.x) <= limit)
            assertTrue("y 越界：$point", abs(point.y) <= limit)
            assertTrue("z 越界：$point", abs(point.z) <= limit)
        }
    }

    @Test
    fun `立方体边长或线宽非法时返回空网格`() {
        assertTrue(ImmersiveMeshGeometry.cubeEdgeBars(edgeM = 0.0).isEmpty())
        assertTrue(ImmersiveMeshGeometry.cubeEdgeBars(edgeM = -2.0).isEmpty())
        assertTrue(ImmersiveMeshGeometry.cubeEdgeBars(edgeM = Double.NaN).isEmpty())
        assertTrue(ImmersiveMeshGeometry.cubeEdgeBars(edgeM = 2.0, halfWidthM = 0f).isEmpty())
    }

    @Test
    fun `边界圈落在正对玩家的平面里且半径在内外半径之间`() {
        val center = Vec3(0.05f, 0.02f, -0.03f)
        val viewer = Vec3(0.05f, 0.02f, 1.2f)
        val frame = ImmersiveGeometry.billboardFacing(center, viewer)
        val inner = 0.20f
        val outer = 0.21f
        val mesh = ImmersiveMeshGeometry.billboardRing(
            centerM = center,
            frame = frame,
            innerRadiusM = inner,
            outerRadiusM = outer,
            segments = 72,
        )

        assertEquals(288, mesh.triangleCount)
        assertEquals(864, mesh.vertexCount)
        requireFinite(mesh)
        for (index in 0 until mesh.vertexCount) {
            val offset = vertexAt(mesh, index) - center
            // 环面法线方向的分量必须是 0：圈平面正对玩家。
            assertEquals("环点必须落在朝向平面内", 0f, Vec3.dot(offset, frame.normal), epsilonM)
            val radius = offset.length()
            assertTrue("半径 $radius 小于内半径", radius >= inner - epsilonM)
            assertTrue("半径 $radius 大于外半径", radius <= outer + epsilonM)
        }
    }

    @Test
    fun `边界圈参数非法时返回空网格`() {
        val center = Vec3(0f, 0f, 0f)
        val frame = ImmersiveGeometry.billboardFacing(center, Vec3(0f, 0f, 1f))
        assertTrue(
            ImmersiveMeshGeometry.billboardRing(center, frame, 0.2f, 0.2f).isEmpty(),
        )
        assertTrue(
            ImmersiveMeshGeometry.billboardRing(center, frame, 0.21f, 0.20f).isEmpty(),
        )
        assertTrue(
            ImmersiveMeshGeometry.billboardRing(center, frame, 0f, 0.21f).isEmpty(),
        )
        assertTrue(
            ImmersiveMeshGeometry.billboardRing(center, frame, 0.2f, 0.21f, segments = 2).isEmpty(),
        )
    }

    @Test
    fun `退化正交基不产生网格`() {
        val broken = ImmersiveBillboardFrame(
            normal = Vec3(0f, 0f, 0f),
            right = Vec3(1f, 0f, 0f),
            up = Vec3(0f, 1f, 0f),
        )
        assertTrue(
            ImmersiveMeshGeometry.billboardQuad(Vec3.ZERO, broken, 0.1f, 0.1f).isEmpty(),
        )
    }

    @Test
    fun `公告板四边形四个角在右轴与上轴范围内`() {
        val center = Vec3(0.1f, -0.1f, 0.2f)
        val frame = ImmersiveGeometry.billboardFacing(center, center + Vec3(0f, 0f, 1f))
        val halfWidth = 0.04f
        val halfHeight = 0.012f
        val mesh = ImmersiveMeshGeometry.billboardQuad(center, frame, halfWidth, halfHeight)

        assertEquals(4, mesh.triangleCount)
        assertEquals(12, mesh.vertexCount)
        requireFinite(mesh)
        for (index in 0 until mesh.vertexCount) {
            val offset = vertexAt(mesh, index) - center
            assertEquals("必须在片平面内", 0f, Vec3.dot(offset, frame.normal), epsilonM)
            assertTrue(abs(Vec3.dot(offset, frame.right)) <= halfWidth + epsilonM)
            assertTrue(abs(Vec3.dot(offset, frame.up)) <= halfHeight + epsilonM)
        }
    }

    @Test
    fun `虚线按段长与间隔排满全程`() {
        val from = Vec3(0f, 0f, 0f)
        val to = Vec3(0f, 0f, 1f)
        val frame = ImmersiveBillboardFrame(
            normal = Vec3(0f, 1f, 0f),
            right = Vec3(1f, 0f, 0f),
            up = Vec3(0f, 0f, -1f),
        )
        val halfWidth = 0.002f
        val mesh = ImmersiveMeshGeometry.dashedLine(
            fromM = from,
            toM = to,
            frame = frame,
            halfWidthM = halfWidth,
            dashLengthM = 0.05f,
            gapLengthM = 0.05f,
        )

        // 1 m / (5 cm 段 + 5 cm 间隔) = 10 段；每段 2 个三角形 × 正反绕序。
        assertEquals(40, mesh.triangleCount)
        assertEquals(120, mesh.vertexCount)
        requireFinite(mesh)
        for (index in 0 until mesh.vertexCount) {
            val point = vertexAt(mesh, index)
            assertTrue("虚线必须落在 from..to 之间（z=$point）", point.z >= -epsilonM && point.z <= 1f + epsilonM)
            assertTrue("线宽方向的偏移超界：$point", abs(point.x) <= halfWidth + epsilonM)
            assertEquals("片平面法线方向不该有偏移", 0f, point.y, epsilonM)
        }
    }

    @Test
    fun `零长度虚线与非法线宽返回空网格`() {
        val frame = ImmersiveBillboardFrame(
            normal = Vec3(0f, 1f, 0f),
            right = Vec3(1f, 0f, 0f),
            up = Vec3(0f, 0f, -1f),
        )
        val point = Vec3(0.1f, 0.1f, 0.1f)
        assertTrue(
            ImmersiveMeshGeometry.dashedLine(point, point, frame, 0.002f, 0.05f, 0.05f).isEmpty(),
        )
        assertTrue(
            ImmersiveMeshGeometry.dashedLine(
                Vec3.ZERO, Vec3(0f, 0f, 1f), frame, 0.002f, 0f, 0.05f,
            ).isEmpty(),
        )
        assertTrue(
            ImmersiveMeshGeometry.dashedLine(
                Vec3.ZERO, Vec3(0f, 0f, 1f), frame, 0f, 0.05f, 0.05f,
            ).isEmpty(),
        )
    }

    @Test
    fun `球面光点所有顶点到球心距离等于半径`() {
        val center = Vec3(0.02f, -0.01f, 0.03f)
        val radius = 0.01f
        val mesh = ImmersiveMeshGeometry.sphereMarker(center, radius, segments = 12, rings = 8)

        // 12 经 × 8 纬 × 2 个三角形 × 正反绕序。
        assertEquals(384, mesh.triangleCount)
        assertEquals(1152, mesh.vertexCount)
        requireFinite(mesh)
        for (index in 0 until mesh.vertexCount) {
            val distance = vertexAt(mesh, index).distanceTo(center)
            assertEquals("球面点到球心距离必须等于半径", radius, distance, epsilonM)
        }
    }

    @Test
    fun `球面光点参数非法返回空网格`() {
        val center = Vec3.ZERO
        assertTrue(ImmersiveMeshGeometry.sphereMarker(center, 0f).isEmpty())
        assertTrue(ImmersiveMeshGeometry.sphereMarker(center, -0.01f).isEmpty())
        assertTrue(ImmersiveMeshGeometry.sphereMarker(center, 0.01f, segments = 2).isEmpty())
        assertTrue(ImmersiveMeshGeometry.sphereMarker(center, 0.01f, rings = 1).isEmpty())
    }

    // ---- 圆角矩形（沉浸星图 HUD 背板） ----

    @Test
    fun `圆角矩形四条直边的中点恰在半宽半高上`() {
        val widthM = 0.28
        val heightM = 0.1866667
        val mesh = ImmersiveMeshGeometry.roundedRect(widthM, heightM, cornerRadiusM = 0.0066)
        requireFinite(mesh)
        // 三角扇 28 个三角形 × 正反绕序；累加器不去重顶点 ⇒ 每三角形 3 个顶点
        assertEquals(28 * 2, mesh.triangleCount)
        assertEquals(28 * 2 * 3, mesh.vertexCount)

        var maxAbsX = 0f
        var maxAbsY = 0f
        for (index in 0 until mesh.vertexCount) {
            val point = vertexAt(mesh, index)
            assertEquals("背板必须在 z=0 平面上", 0f, point.z, epsilonM)
            maxAbsX = maxOf(maxAbsX, abs(point.x))
            maxAbsY = maxOf(maxAbsY, abs(point.y))
        }
        assertEquals("最右点必须是半宽（圆角不能吃掉尺寸）", widthM.toFloat() * 0.5f, maxAbsX, epsilonM)
        assertEquals("最高点必须是半高", heightM.toFloat() * 0.5f, maxAbsY, epsilonM)
    }

    @Test
    fun `圆角矩形四角被切掉而不是露出方角`() {
        val widthM = 0.28
        val heightM = 0.1866667
        val radiusM = 0.0066
        val mesh = ImmersiveMeshGeometry.roundedRect(widthM, heightM, radiusM)
        val halfWidth = (widthM * 0.5).toFloat()
        val halfHeight = (heightM * 0.5).toFloat()
        val radius = radiusM.toFloat()
        for (index in 0 until mesh.vertexCount) {
            val point = vertexAt(mesh, index)
            assertTrue("超出矩形轮廓：$point", abs(point.x) <= halfWidth + epsilonM)
            assertTrue("超出矩形轮廓：$point", abs(point.y) <= halfHeight + epsilonM)
            // 只有落在"角区"（两条直边的延长范围之外）的点才受半径约束；扇心 (0,0) 不受约束
            val inCornerX = abs(point.x) > halfWidth - radius
            val inCornerY = abs(point.y) > halfHeight - radius
            if (!inCornerX || !inCornerY) continue
            val cornerX = if (point.x >= 0f) halfWidth - radius else -halfWidth + radius
            val cornerY = if (point.y >= 0f) halfHeight - radius else -halfHeight + radius
            val dx = point.x - cornerX
            val dy = point.y - cornerY
            val distance = sqrt(dx * dx + dy * dy)
            assertTrue(
                "圆角半径 $radiusM 之外的周界点会露出方角：$point 距角心 $distance",
                distance <= radius + epsilonM,
            )
        }
    }

    @Test
    fun `圆角矩形参数非法返回空网格`() {
        assertTrue(ImmersiveMeshGeometry.roundedRect(0.0, 0.2, 0.006).isEmpty())
        assertTrue(ImmersiveMeshGeometry.roundedRect(0.2, -0.1, 0.006).isEmpty())
        assertTrue(ImmersiveMeshGeometry.roundedRect(0.2, 0.1, 0.006, segmentsPerCorner = 0).isEmpty())
        assertTrue(ImmersiveMeshGeometry.roundedRect(Double.NaN, 0.1, 0.006).isEmpty())
    }

    @Test
    fun `圆角半径超过短边一半时按短边一半截断而不是自交`() {
        val mesh = ImmersiveMeshGeometry.roundedRect(0.28, 0.10, cornerRadiusM = 9.0)
        requireFinite(mesh)
        // 半径被截到 0.05 ⇒ 上下直边长度为零的胶囊，仍是闭合扇
        assertEquals(28 * 2, mesh.triangleCount)
        for (index in 0 until mesh.vertexCount) {
            val point = vertexAt(mesh, index)
            assertTrue("x 越界：$point", abs(point.x) <= 0.14f + epsilonM)
            assertTrue("y 越界：$point", abs(point.y) <= 0.05f + epsilonM)
        }
    }

    @Test
    fun `极值段数被夹到安全上限而不是无限分配`() {
        val frame = ImmersiveGeometry.billboardFacing(Vec3.ZERO, Vec3(0f, 0f, 1f))
        val ring = ImmersiveMeshGeometry.billboardRing(
            centerM = Vec3.ZERO,
            frame = frame,
            innerRadiusM = 0.20f,
            outerRadiusM = 0.21f,
            segments = Int.MAX_VALUE,
        )
        assertNotNull(ring)
        assertEquals(2048 * 4, ring.triangleCount)
    }
}
