package com.spacetraveler.window.shape

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 并集与外轮廓的几何测试。
 *
 * 这些结论一旦算错，表现是"融合后舷窗少一块""窗面破洞""边框缺一段"，
 * 在模拟器上只能靠肉眼看，很难判断是哪一步错的 —— 所以用纯几何单测钉住。
 *
 * 坐标系：舷窗平面的局部二维坐标，单位米。
 */
class PolygonUnionTest {

    /** 正方形（[minX], [minY]）为左下角、边长 [sizeM]。逆时针。 */
    private fun square(minX: Float, minY: Float, sizeM: Float): List<Point2> = listOf(
        Point2(minX, minY),
        Point2(minX + sizeM, minY),
        Point2(minX + sizeM, minY + sizeM),
        Point2(minX, minY + sizeM),
    )

    /** 矩形：两点确定对角。 */
    private fun rectangle(minX: Float, minY: Float, maxX: Float, maxY: Float): List<Point2> = listOf(
        Point2(minX, minY),
        Point2(maxX, minY),
        Point2(maxX, maxY),
        Point2(minX, maxY),
    )

    @Test
    fun `two overlapping squares merge into one outline with the union area`() {
        val result = unionPolygons(listOf(square(0f, 0f, 1f), square(0.5f, 0f, 1f)))

        assertEquals(1, result.outerLoops.size)
        assertTrue(result.holeLoops.isEmpty())
        assertEquals(1.5f, result.totalAreaM2(), 1e-3f)
        // 并集就是 1.5 × 1 的矩形，共线点应被清掉
        assertEquals(4, result.outerLoops.first().size)
    }

    @Test
    fun `two identical squares produce exactly one outline`() {
        val result = unionPolygons(listOf(square(0f, 0f, 1f), square(0f, 0f, 1f)))

        assertEquals(1, result.outerLoops.size)
        assertEquals(1f, result.totalAreaM2(), 1e-4f)
    }

    @Test
    fun `a fully contained square is absorbed`() {
        val result = unionPolygons(listOf(square(0f, 0f, 2f), square(0.5f, 0.5f, 0.4f)))

        assertEquals(1, result.outerLoops.size)
        assertEquals(4f, result.totalAreaM2(), 1e-4f)
    }

    @Test
    fun `squares sharing a whole edge leave no interior seam`() {
        val result = unionPolygons(listOf(square(0f, 0f, 1f), square(1f, 0f, 1f)))

        assertEquals(1, result.outerLoops.size)
        assertEquals(2f, result.totalAreaM2(), 1e-3f)
        // 共用边被丢掉，外轮廓是 2 × 1 的矩形
        assertEquals(4, result.outerLoops.first().size)
    }

    @Test
    fun `squares sharing part of an edge keep the outer boundary intact`() {
        // A 的上边 y=1 与 B 的上边 y=1 有一段共线重叠：若是整段被丢弃，外轮廓会裂开
        val result = unionPolygons(listOf(square(0f, 0f, 1f), square(0.5f, 0f, 1f)))

        assertEquals(1, result.outerLoops.size)
        assertEquals(1.5f, result.totalAreaM2(), 1e-3f)
        // 轮廓必须闭合：首尾点距离为 0（simplify 已去掉重复首点，用面积与顶点数间接验证）
        assertEquals(4, result.outerLoops.first().size)
    }

    @Test
    fun `disjoint squares produce two outer loops`() {
        val result = unionPolygons(listOf(square(0f, 0f, 1f), square(3f, 0f, 1f)))

        assertEquals(2, result.outerLoops.size)
        assertTrue(result.holeLoops.isEmpty())
        assertTrue(!result.isSingleConnectedRegion())
        assertEquals(2f, result.totalAreaM2(), 1e-3f)
    }

    @Test
    fun `closing the mouth of a U shape leaves a hole`() {
        // U 形（开口朝上，内腔 x∈[1,2]、y∈[1,3]）
        val uShape = listOf(
            Point2(0f, 0f),
            Point2(3f, 0f),
            Point2(3f, 3f),
            Point2(2f, 3f),
            Point2(2f, 1f),
            Point2(1f, 1f),
            Point2(1f, 3f),
            Point2(0f, 3f),
        )
        // 横条封住开口
        val bar = rectangle(0f, 2.5f, 3f, 3.5f)

        val result = unionPolygons(listOf(uShape, bar))

        assertEquals(1, result.outerLoops.size)
        assertEquals(1, result.holeLoops.size)
        // 孔洞是有向面积为负的环：x∈[1,2]、y∈[1,2.5]
        assertEquals(1.5f, -signedArea(result.holeLoops.first()), 1e-2f)
        // 外环包住孔洞：外轮廓是 [0,3] × [0,3.5] 的矩形（横条把顶边抬到 3.5）
        assertEquals(10.5f, result.totalAreaM2(), 1e-2f)
        // 真实并集面积（扣除孔洞）= 9：U 的 7 + 横条 3 − 重叠 1
        assertEquals(9f, result.totalAreaM2() - 1.5f, 1e-2f)
    }

    @Test
    fun `two circles union into a single barrel outline`() {
        val left = EllipseShape.circle(Point2(0f, 0f), 0.5f).outlinePolygon()
        val right = EllipseShape.circle(Point2(0.6f, 0f), 0.5f).outlinePolygon()

        val result = unionPolygons(listOf(left, right))

        assertEquals(1, result.outerLoops.size)
        assertTrue(result.holeLoops.isEmpty())
        // 两圆面积和 = 2πr² ≈ 1.5708；重叠部分（两圆交叠）面积扣除后应略小
        val singleCircleArea = polygonArea(left)
        val unionArea = result.totalAreaM2()
        assertTrue("并集面积应小于两圆之和", unionArea < singleCircleArea * 2f)
        assertTrue("并集面积应大于一个圆", unionArea > singleCircleArea)
        // 已知解析结果：r=0.5、圆心距 0.6 → 并集 = 2πr² − 透镜区 ≈ 1.3471 m²
        assertEquals(1.3471f, unionArea, 0.01f)
    }

    @Test
    fun `union of a single polygon returns it unchanged`() {
        val only = square(0f, 0f, 1f)
        val result = unionPolygons(listOf(only))

        assertNotNull(result.largestOuterLoop())
        assertEquals(1f, result.totalAreaM2(), 1e-5f)
    }

    @Test
    fun `empty input yields an empty result`() {
        val result = unionPolygons(emptyList())

        assertTrue(result.loops.isEmpty())
        assertTrue(result.largestOuterLoop() == null)
    }
}
