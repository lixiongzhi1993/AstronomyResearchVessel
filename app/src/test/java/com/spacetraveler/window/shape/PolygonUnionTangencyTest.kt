package com.spacetraveler.window.shape

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 并集在**近似相切**构型下的稳健性回归。
 *
 * 早期实现判定"这条边是否被别的图形盖住"用的是"向右侧偏移 0.2 mm 采样"。
 * 当两条边几乎贴住（间隙小于 0.2 mm）时，真正的并集边界会被误判成内部而丢弃，
 * 轮廓因此断链、`unionPolygons` 返回空 —— 表现是**舷窗整个消失**。
 *
 * 实测触发点：六边形（外接圆 0.22 m）与八边形（0.16 m）圆心距 **0.196 m**
 * （宽度约 0.3% 的位置区间，拖动控制点时"偶尔闪没"）。
 * 现在改用"中点是否严格落在某个环内部"判定，不再依赖偏移量。
 */
class PolygonUnionTangencyTest {

    /** 正六边形（r=0.22）与正八边形（r=0.16）圆心距从 0.18 m 扫到 0.50 m，全程不得为空。 */
    @Test
    fun `union is never empty while the octagon slides away from the hexagon`() {
        val emptyAt = ArrayList<Float>()
        var centerDistanceM = 0.18f
        while (centerDistanceM <= 0.50f) {
            val hexagon = RegularPolygonShape(6, Point2(0f, 0f), 0.22f).outlinePolygon()
            val octagon = RegularPolygonShape(8, Point2(centerDistanceM, 0f), 0.16f).outlinePolygon()
            val union = unionPolygons(listOf(hexagon, octagon))
            if (union.outerLoops.isEmpty()) emptyAt += centerDistanceM
            centerDistanceM += 0.0005f
        }
        assertTrue("以下圆心距下并集返回空轮廓：$emptyAt", emptyAt.isEmpty())
    }

    /** 曾经的必现点：圆心距 0.196 m 时并集必须非空，且两块仍相连（一片外轮廓）。 */
    @Test
    fun `the formerly failing 196 millimetre configuration yields one connected outline`() {
        val hexagon = RegularPolygonShape(6, Point2(0f, 0f), 0.22f).outlinePolygon()
        val octagon = RegularPolygonShape(8, Point2(0.196f, 0f), 0.16f).outlinePolygon()

        val union = unionPolygons(listOf(hexagon, octagon))

        assertTrue("并集为空（回归）", union.outerLoops.isNotEmpty())
        assertTrue("两块应当仍连成一片，实测外轮廓数=${union.outerLoops.size}", union.isSingleConnectedRegion())
    }

    /** 完全分离时必须是两条外轮廓，不能被误判成一片。 */
    @Test
    fun `fully separated shapes keep two outlines`() {
        val hexagon = RegularPolygonShape(6, Point2(0f, 0f), 0.22f).outlinePolygon()
        val octagon = RegularPolygonShape(8, Point2(0.60f, 0f), 0.16f).outlinePolygon()

        val union = unionPolygons(listOf(hexagon, octagon))

        assertTrue("分离后应有 2 条外轮廓，实测=${union.outerLoops.size}", union.outerLoops.size == 2)
    }
}
