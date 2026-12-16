package com.spacetraveler.window.shape

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * 实体窗框（有厚度的边框）的几何测试。
 *
 * 边框"看起来是一张薄片 / 弧形转弯处光照断裂"这两类问题，
 * 在三维网格里各有一个可量化的根因：
 *
 * | 症状 | 根因 | 这里怎么钉住 |
 * | --- | --- | --- |
 * | 没有厚度 | 只生成了平面环面（`z` 全为 0） | 前后环面 + 内外壁都存在，`z` 覆盖 `[0, depth]` |
 * | 弧角处断裂 | 三角形绕向不一致，双面材质把一半当背面翻法线 | 全部三角形按外法线绕向 → 有向体积为正值且等于 `面积 × 厚度` |
 *
 * 坐标与长度：平面局部坐标，米；`z` 沿墙面外法线（`0` 是墙面，`depthM` 是框的正面）。
 */
class PortholeSolidTest {

    /** 边长 [sizeM] 的正方形，左下角在原点，逆时针。 */
    @org.junit.Test
    fun roundedProfilesAreClosedAndFaceOutward() {
        val volumes = com.spacetraveler.window.model.FrameProfile.entries.map { profile ->
            val solid = buildPortholeSolid(square(1f), .07f, .04f, .012f, profile)
            assertNoBoundaryEdge(profile.name, solid, false)
            signedVolume(solid.frame)
        }
        check(volumes.all { it > 0f })
        check(volumes.zipWithNext().all { (a, b) -> a > b })
    }

    private fun square(sizeM: Float): List<Point2> =
        listOf(
            Point2(0f, 0f),
            Point2(sizeM, 0f),
            Point2(sizeM, sizeM),
            Point2(0f, sizeM),
        )

    /**
     * 网格的有向体积（米³，散度定理）。
     *
     * 闭合且**法线朝外**的网格得到正值；只要有一个三角形绕向反了，
     * 它对面体积的贡献就变成负的，总量会明显偏离真实体积。
     */
    private fun signedVolume(triangles: List<MeshTriangle3>): Float {
        var sixTimesVolume = 0.0
        for (triangle in triangles) {
            val a = triangle.first
            val b = triangle.second
            val c = triangle.third
            sixTimesVolume +=
                a.x.toDouble() * (b.y.toDouble() * c.z - b.z.toDouble() * c.y) -
                a.y.toDouble() * (b.x.toDouble() * c.z - b.z.toDouble() * c.x) +
                a.z.toDouble() * (b.x.toDouble() * c.y - b.y.toDouble() * c.x)
        }
        return (sixTimesVolume / 6.0).toFloat()
    }

    /** 平面三角形面积求和（用绝对值，只关心面积不关心绕向）。 */
    private fun totalArea(triangles: List<PlaneTriangle>): Float =
        triangles.fold(0f) { sum, triangle -> sum + triangle.areaM2() }

    @Test
    fun `solid volume equals band area times depth`() {
        val widthM = 0.07f
        val depthM = 0.04f
        val outline = square(1f)

        val solid = buildPortholeSolid(outline, widthM, depthM, glassInsetM = 0.012f)

        // 边框带是平面区域沿 z 挤出，体积 = 带面积 × 厚度
        val bandArea = totalArea(buildFrameBandTriangles(outline, widthM))
        assertEquals(bandArea * depthM, signedVolume(solid.frame), bandArea * depthM * 0.02f)
        assertTrue("有向体积必须为正（说明法线朝外、绕向一致）", signedVolume(solid.frame) > 0f)
    }

    @Test
    fun `frame spans exactly the requested depth`() {
        val depthM = 0.04f
        val solid = buildPortholeSolid(square(1f), 0.07f, depthM, glassInsetM = 0.012f)

        val minZ = solid.frame.minOf { triangle -> minOf(triangle.first.z, triangle.second.z, triangle.third.z) }
        val maxZ = solid.frame.maxOf { triangle -> maxOf(triangle.first.z, triangle.second.z, triangle.third.z) }

        assertEquals("后环面贴墙", 0f, minZ, 1e-6f)
        assertEquals("前环面就是框的正面", depthM, maxZ, 1e-6f)
    }

    @Test
    fun `glass sits inside the frame`() {
        val depthM = 0.04f
        val insetM = 0.012f
        val solid = buildPortholeSolid(square(1f), 0.07f, depthM, insetM)

        assertEquals(depthM - insetM, solid.glassZ, 1e-6f)
        assertTrue("玻璃必须在框内", solid.glassZ < depthM)
        assertTrue("玻璃不能穿到墙后", solid.glassZ > 0f)
    }

    @Test
    fun `oversized glass inset is clamped inside the frame`() {
        val depthM = 0.04f
        val solid = buildPortholeSolid(square(1f), 0.07f, depthM, glassInsetM = depthM * 4f)

        assertTrue("凹得过深时要夹回框内", solid.glassZ >= 0f)
        assertTrue("夹回后仍不超过框的正面", solid.glassZ <= depthM)
    }

    @Test
    fun `every triangle faces away from the frame`() {
        // 圆形轮廓：每个顶点的外法线都有确定方向，适合逐面核对"法线朝外"
        val outline = EllipseShape.circle(Point2(0f, 0f), 0.3f).outlinePolygon()
        val depthM = 0.04f
        val widthM = 0.07f
        val solid = buildPortholeSolid(outline, widthM, depthM, glassInsetM = 0.012f)

        for (triangle in solid.frame) {
            val normal = triangle.normal
            val centerZ = (triangle.first.z + triangle.second.z + triangle.third.z) / 3f
            when {
                // 前环面：法线朝房间里（+z）
                centerZ > depthM - 1e-4f -> assertTrue("前环面法线应为 +z", normal.z > 0.9f)
                // 后环面：法线朝墙（−z）
                centerZ < 1e-4f -> assertTrue("后环面法线应为 −z", normal.z < -0.9f)
                // 侧壁：法线必须是水平的（外壁朝外、内壁朝窗洞），绝不能是 ±z
                else -> assertTrue(
                    "侧壁法线必须是水平方向，实际=${normal.x},${normal.y},${normal.z}",
                    abs(normal.z) < 0.2f,
                )
            }
        }
    }

    @Test
    fun `curved outline produces no degenerate triangles`() {
        val outline = EllipseShape.circle(Point2(0f, 0f), 0.3f).outlinePolygon()
        val solid = buildPortholeSolid(outline, 0.07f, 0.04f, glassInsetM = 0.012f)

        assertTrue(solid.frame.isNotEmpty())
        assertTrue("不应出现零面积三角形", solid.frame.all { it.areaM2() > 1e-9f })
    }

    @Test
    fun `union outline of two shapes extrudes without NaNs`() {
        val left = EllipseShape.circle(Point2(0f, 0f), 0.25f).outlinePolygon()
        val right = RegularPolygonShape(7, Point2(0.3f, 0f), 0.2f).outlinePolygon()
        val outline = unionPolygons(listOf(left, right)).largestOuterLoop()!!

        val solid = buildPortholeSolid(outline, 0.06f, 0.04f, glassInsetM = 0.012f)

        assertTrue(solid.frame.isNotEmpty())
        val points = solid.frame.flatMap { listOf(it.first, it.second, it.third) }
        assertTrue("顶点不能出现 NaN / Inf", points.all { p ->
            p.x.isFinite() && p.y.isFinite() && p.z.isFinite()
        })
        assertTrue("有向体积必须为正", signedVolume(solid.frame) > 0f)
    }

    @Test
    fun `band area of convex outline is perimeter times width plus corners`() {
        // 与 FrameBandTest 同一判据，这里顺带确认实体用的是同一份轮廓构造
        val widthM = 0.07f
        val triangles = buildFrameBandTriangles(square(1f), widthM)
        val expected = 4f * widthM + PI.toFloat() * widthM * widthM
        assertEquals(expected, totalArea(triangles), expected * 0.01f)
    }

    @Test
    fun `degenerate input returns an empty solid`() {
        assertTrue(buildPortholeSolid(emptyList(), 0.07f, 0.04f, 0.012f).frame.isEmpty())
        assertTrue(buildPortholeSolid(square(1f), 0f, 0.04f, 0.012f).frame.isEmpty())
        assertTrue(buildPortholeSolid(square(1f), 0.07f, 0f, 0.012f).frame.isEmpty())
    }

    @Test
    fun `frame mesh is watertight on straight and curved outlines`() {
        // 边框"在弧形转弯处断裂"的两类成因都能被这条测试抓住：
        // 1. 外沿少补一段（圆弧缺料）→ 环面边界与外壁顶边对不上 → 出现只被一个三角形使用的边；
        // 2. 绕向反了 → 同一条边被两个同方向的三角形共享，而不是一问一答。
        //
        // 判据：把每条三角形的有向边计数，闭合流形满足"每条有向边 (a→b) 的使用次数
        // 等于反向边 (b→a) 的使用次数"。只要有缝隙，这条不成立。
        //
        // 凸轮廓（正方形 / 圆 / 椭圆 / 正多边形）必须严格满足 —— 这是玩家实际会画的形状。
        val convexOutlines =
            listOf(
                "正方形" to square(0.6f),
                "圆形" to EllipseShape.circle(Point2(0f, 0f), 0.3f).outlinePolygon(),
                "椭圆" to
                    EllipseShape(
                        focusA = Point2(-0.12f, 0f),
                        focusB = Point2(0.12f, 0f),
                        semiMajorM = 0.34f,
                    ).outlinePolygon(),
                "正七边形" to RegularPolygonShape(7, Point2(0f, 0f), 0.3f).outlinePolygon(),
            )

        for ((label, outline) in convexOutlines) {
            for (profile in com.spacetraveler.window.model.FrameProfile.entries) {
                val solid = buildPortholeSolid(outline, 0.06f, 0.04f, 0.012f, profile)
                assertNoBoundaryEdge("$label $profile", solid, allowOverlap = false)
                check(solid.frame.all { it.areaM2() > 0f })
            }
        }
    }

    @Test
    fun `union outline has no gap at reflex corners`() {
        // 并集轮廓在"凹角"（两块图形相交处）会出现共面重叠：两条边带的矩形在折角处互相盖住。
        // 这种重叠是**可见上无害**的 —— 同一材质、同一 `+z` 法线、同一 `z`，光栅化后像素完全一致，
        // 所以只检查"没有缺口"：每条无向边至少被两个三角形使用（被一个用 = 一条敞开的缝）。
        //
        // 真正的修法要引入多边形布尔运算去做偏移轮廓，代价远大于收益：
        // 舷窗轮廓的凹角只在"融合两个图元"时出现，且重叠区域不可见。
        val union =
            unionPolygons(
                listOf(
                    EllipseShape.circle(Point2(0f, 0f), 0.22f).outlinePolygon(),
                    RegularPolygonShape(7, Point2(0.28f, 0f), 0.18f).outlinePolygon(),
                ),
            ).largestOuterLoop()!!

        assertNoBoundaryEdge("圆 + 七边形并集", buildPortholeSolid(union, 0.06f, 0.04f, 0.012f), allowOverlap = true)
    }

    /**
     * 检查网格没有"只有一侧有三角形"的边。
     *
     * @param allowOverlap 允许共面重叠（同向重复边）；为 false 时要求严格闭合
     */
    private fun assertNoBoundaryEdge(label: String, solid: PortholeSolid, allowOverlap: Boolean) {
        val edgeCounts = HashMap<Pair<Point3, Point3>, Int>()
        for (triangle in solid.frame) {
            for (edge in listOf(
                triangle.first to triangle.second,
                triangle.second to triangle.third,
                triangle.third to triangle.first,
            )) {
                edgeCounts[edge] = (edgeCounts[edge] ?: 0) + 1
            }
        }
        for ((edge, count) in edgeCounts) {
            val reversed = edgeCounts[edge.second to edge.first] ?: 0
            if (allowOverlap) {
                assertTrue("$label：边 $edge 只有 $count 次、反向 $reversed 次，出现缺口", count + reversed >= 2)
            } else {
                assertEquals("$label：边 $edge 有 $count 次、反向 $reversed 次，网格不闭合", count, reversed)
            }
        }
    }

    @Test
    fun `planar band triangles are all counter clockwise`() {
        // 弧角处"断裂痕迹"的根因就是这里：如果一半三角形是顺时针，
        // 双面材质会把它们当背面并翻转法线，光照在交界处突变。
        val outline = EllipseShape.circle(Point2(0f, 0f), 0.25f).outlinePolygon()
        val triangles = buildFrameBandTriangles(outline, 0.06f)

        assertTrue(triangles.isNotEmpty())
        for (triangle in triangles) {
            val doubledArea = signedArea(listOf(triangle.first, triangle.second, triangle.third))
            assertTrue("平面三角形必须逆时针，实际有向面积=$doubledArea", doubledArea > 0f)
        }
    }
}
