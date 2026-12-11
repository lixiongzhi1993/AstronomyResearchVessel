package com.spacetraveler.room.occlusion

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「吸附在墙上的舷窗 → 一个防墙壁遮挡的柱体」的纯函数锁。
 *
 * 判据只钉"哪块三角形该挖 / 不该挖"，不钉具体三角形来自哪次扫描。口径（2026-12-03 用户）：
 * 截面 = 舷窗边框轮廓、厚度 = 沿墙法线两侧各 0.5 m（合计 1 m）、窗面夹在中间层。
 *
 * 用矩形轮廓（2.0 m × 0.4 m）而不是圆，是为了能区分"按轮廓挖"与"按外接圆挖"：
 * 矩形四角在外接圆之内、轮廓之外，必须保留。
 */
class PortholeApertureTest {

    /** 一面朝 +Z（玩家）的墙，轮廓中心在 (0, 1.5, 0)：2.0 m 宽 × 0.4 m 高的矩形。 */
    private fun rectangularAperture(marginM: Float = 0.1f): PortholeAperture =
        PortholeAperture(
            rimPolygonM =
                listOf(
                    Vec3(-1.0f, 1.3f, 0f),
                    Vec3(1.0f, 1.3f, 0f),
                    Vec3(1.0f, 1.7f, 0f),
                    Vec3(-1.0f, 1.7f, 0f),
                ),
            intoRoomNormal = Vec3(0f, 0f, 1f),
            bezelWidthM = 0f,
            clearanceM = marginM,
        )

    /** 墙面上的一个小三角形：中心 (x, y)，半径 [radiusM]，离窗面 [zM]。 */
    private fun wallTriangle(x: Float, y: Float, zM: Float = 0f, radiusM: Float = 0.02f): List<Vec3> =
        listOf(
            Vec3(x - radiusM, y - radiusM, zM),
            Vec3(x + radiusM, y - radiusM, zM),
            Vec3(x, y + radiusM, zM),
        )

    @Test
    fun `重心与柱体厚度按口径算`() {
        val aperture = rectangularAperture()
        assertEquals("矩形重心的 x", 0f, aperture.centerM.x, 1e-4f)
        assertEquals("矩形重心的 y", 1.5f, aperture.centerM.y, 1e-4f)
        assertEquals("柱体两侧各 0.5 m ⇒ 合计 1 m", 0.5f, aperture.halfThicknessM, 1e-6f)
        assertEquals("截面外接半径 = 对角线一半 + 余量", 1.12f, aperture.carveRadiusM, 1e-3f)
    }

    @Test
    fun `轮廓内的墙面三角形被挖掉`() {
        val (a, b, c) = wallTriangle(0f, 1.5f)
        assertTrue(rectangularAperture().shouldCarveTriangle(a, b, c))
    }

    @Test
    fun `轮廓四个角在外接圆内也要保留 说明按轮廓判而不是按圆判`() {
        // (0.95, 1.85) 离窗心 1.01 m < 外接半径 1.12 m，但在矩形外 0.15 m > 余量 0.1 m。
        val aperture = rectangularAperture()
        val (a, b, c) = wallTriangle(0.95f, 1.85f)
        assertTrue("这个点在旧的外接圆口径下会被挖", aperture.inPlaneDistanceToCenterM(a, b, c) < aperture.carveRadiusM)
        assertFalse("按轮廓口径必须保留", aperture.shouldCarveTriangle(a, b, c))
    }

    @Test
    fun `轮廓外但落在余量内的三角形要挖`() {
        // 离矩形上边（y = 1.7）只有 0.06 m < 余量 0.1 m。
        val (a, b, c) = wallTriangle(0f, 1.76f)
        assertTrue(rectangularAperture().shouldCarveTriangle(a, b, c))
    }

    @Test
    fun `离窗太远的墙面三角形保留`() {
        val (a, b, c) = wallTriangle(2.0f, 1.5f)
        assertFalse(rectangularAperture().shouldCarveTriangle(a, b, c))
    }

    @Test
    fun `垂直于墙面的地面三角形保留`() {
        // 地面三角形（法线 +Y）贴着窗心：它不该被当成"柱体里的墙体"挖掉。
        assertFalse(
            rectangularAperture().shouldCarveTriangle(
                Vec3(-0.1f, 0f, -0.1f),
                Vec3(0.1f, 0f, -0.1f),
                Vec3(0f, 0f, 0.1f),
            ),
        )
    }

    @Test
    fun `窗面两侧各半米内都挖 超出就不挖`() {
        val aperture = rectangularAperture()
        // 墙外 0.30 m：球冠玻璃鼓出墙外的那一段（球冠矢高约 0.40 m）必须挖。
        val outside = wallTriangle(0f, 1.5f, zM = -0.30f)
        assertTrue("墙外 0.30 m 在柱体内", aperture.shouldCarveTriangle(outside[0], outside[1], outside[2]))
        // 房间内侧 0.30 m：窗洞侧壁 / 贴墙床头板。
        val inside = wallTriangle(0f, 1.5f, zM = 0.30f)
        assertTrue("房间内侧 0.30 m 在柱体内", aperture.shouldCarveTriangle(inside[0], inside[1], inside[2]))
        // 两侧都到 0.60 m 超出 1 m 柱体 ⇒ 保留（那里不是窗洞）。
        val farOutside = wallTriangle(0f, 1.5f, zM = -0.60f)
        assertFalse(aperture.shouldCarveTriangle(farOutside[0], farOutside[1], farOutside[2]))
        val farInside = wallTriangle(0f, 1.5f, zM = 0.60f)
        assertFalse(aperture.shouldCarveTriangle(farInside[0], farInside[1], farInside[2]))
    }

    @Test
    fun `横跨窗洞但顶点都在轮廓外的长条三角形也要挖掉`() {
        // 三个顶点都在轮廓外，但三角形把窗心包在里面。
        assertTrue(
            rectangularAperture().shouldCarveTriangle(
                Vec3(-1.6f, 1.5f, 0f),
                Vec3(1.6f, 1.5f, 0f),
                Vec3(0f, 2.9f, 0f),
            ),
        )
    }

    @Test
    fun `反面的墙面三角形同样挖掉`() {
        // 扫描锚点常包含墙的两侧；背面法线 −Z 也要算墙面，否则窗洞背后仍留一层深度。
        assertTrue(
            rectangularAperture().shouldCarveTriangle(
                Vec3(0f, 1.6f, 0f),
                Vec3(0.1f, 1.4f, 0f),
                Vec3(-0.1f, 1.4f, 0f),
            ),
        )
    }

    @Test
    fun `不是水平法线的一侧墙也能判断`() {
        // 一面朝 +X 的墙（窗心 x=0）：换一个平面基之后仍要能求出窗洞。
        val sideWall =
            PortholeAperture(
                rimPolygonM =
                    listOf(
                        Vec3(0f, 1.0f, -0.5f),
                        Vec3(0f, 1.0f, 0.5f),
                        Vec3(0f, 2.0f, 0.5f),
                        Vec3(0f, 2.0f, -0.5f),
                    ),
                intoRoomNormal = Vec3(1f, 0f, 0f),
                bezelWidthM = 0f,
                clearanceM = 0f,
            )
        assertTrue(
            sideWall.shouldCarveTriangle(
                Vec3(0f, 1.4f, -0.1f),
                Vec3(0f, 1.4f, 0.1f),
                Vec3(0f, 1.6f, 0f),
            ),
        )
        assertFalse(
            sideWall.shouldCarveTriangle(
                Vec3(0f, 1.4f, 2f),
                Vec3(0f, 1.4f, 2.2f),
                Vec3(0f, 1.6f, 2.1f),
            ),
        )
    }

    @Test
    fun `圆形窗缘由等分多边形采样而来`() {
        val circle =
            PortholeAperture.circle(
                centerM = Vec3(0f, 1.5f, 0f),
                intoRoomNormal = Vec3(0f, 0f, 1f),
                radiusM = 0.838f,
                bezelWidthM = 0.035f,
            )
        assertEquals("采样段数", 24, circle.rimPolygonM.size)
        assertEquals("圆心", 0f, circle.centerM.x, 1e-4f)
        assertTrue("外接半径要略大于窗缘半径", circle.carveRadiusM > 0.838f)
        val (a, b, c) = wallTriangle(0f, 1.5f)
        assertTrue("窗心处的面要挖", circle.shouldCarveTriangle(a, b, c))
    }

    @Test
    fun `轮廓不足三个点时一条都不挖`() {
        val degenerate =
            PortholeAperture(
                rimPolygonM = listOf(Vec3(0f, 1.5f, 0f), Vec3(0.1f, 1.5f, 0f)),
                intoRoomNormal = Vec3(0f, 0f, 1f),
            )
        assertFalse(degenerate.hasUsableShape)
        val (a, b, c) = wallTriangle(0f, 1.5f)
        assertFalse(degenerate.shouldCarveTriangle(a, b, c))
    }

    /**
     * 预筛（`mayTouchBox`）只许"确定碰不到"才拒绝，绝不能把该挖的锚点漏掉。
     *
     * 背景（BUG-0356）：48 个锚点每次全量扫三角形要 1.9–2.2 s，其中 39 个离窗很远。
     * 预筛用球形外包做 O(1) 拒绝，所以它的正确性判据只有两条：**远处一定拒**、
     * **碰到柱体的盒一定放行**（放行多了只是慢，拒绝错了就是墙上多一块遮挡）。
     */
    @Test
    fun `预筛只拒绝确定碰不到柱体的包围盒`() {
        val aperture = rectangularAperture()
        // 柱体：窗心 (0,1.5,0)、外接半径 1.12 m、沿法线两侧各 0.5 m ⇒ 球半径 1.62 m。
        val sphereRadius = aperture.carveRadiusM + aperture.halfThicknessM

        // 贴着窗心的盒：必须放行。
        assertTrue(
            "窗心处 10 cm 的盒要放行",
            aperture.mayTouchBox(
                Vec3(-0.05f, 1.45f, -0.05f),
                Vec3(0.05f, 1.55f, 0.05f),
            ),
        )
        // 盒到窗心的最近点正好落在球面上：保守起见要放行（等号算相交）。
        assertTrue(
            "最近点正好在球面上要放行",
            aperture.mayTouchBox(
                Vec3(sphereRadius, 1.5f, 0f),
                Vec3(sphereRadius + 0.1f, 1.6f, 0.1f),
            ),
        )
        // 离窗心 5 m 的盒：一定碰不到。
        assertFalse(
            "5 m 外的盒要拒绝",
            aperture.mayTouchBox(
                Vec3(5f, 5f, 5f),
                Vec3(5.2f, 5.2f, 5.2f),
            ),
        )
        // 退化的舷窗（没有形状）：不参与挖孔，也就不放行任何盒。
        val degenerate =
            PortholeAperture(
                rimPolygonM = listOf(Vec3(0f, 1.5f, 0f), Vec3(0.1f, 1.5f, 0f)),
                intoRoomNormal = Vec3(0f, 0f, 1f),
            )
        assertFalse(
            "没有形状的舷窗不挖孔",
            degenerate.mayTouchBox(Vec3(-0.05f, 1.45f, -0.05f), Vec3(0.05f, 1.55f, 0.05f)),
        )
    }
}
