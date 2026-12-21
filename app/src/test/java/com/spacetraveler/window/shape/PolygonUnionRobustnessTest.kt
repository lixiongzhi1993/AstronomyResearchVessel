package com.spacetraveler.window.shape

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 并集稳健性回归测试：控制点连续拖动时，轮廓会连续经过**近相切**的退化构型。
 *
 * 曾经的缺陷：六边形（半径 0.22 m）与八边形（半径 0.16 m）右上顶点几乎落在
 * 六边形边上时（错位 16 mm），交点被两条边各算一次、相差约 4e-5 m，
 * 拼接阶段在这两个"看起来同一点"的端点断链，并集返回空轮廓 —— 表现为舷窗整个消失。
 */
class PolygonUnionRobustnessTest {

    @Test
    fun `union stays non-empty while a polygon slides through tangency`() {
        val failures = ArrayList<Float>()
        // 0 → 60 mm，步长 0.25 mm：覆盖错位的连续区间，而不是抽 8 个点
        var offsetM = 0f
        while (offsetM <= 0.060f) {
            val hexagon = RegularPolygonShape(6, Point2(0f, 0f), 0.22f).outlinePolygon()
            val octagon = RegularPolygonShape(8, Point2(offsetM, 0f), 0.16f).outlinePolygon()
            val union = unionPolygons(listOf(hexagon, octagon))
            if (union.outerLoops.isEmpty()) failures += offsetM
            offsetM += 0.00025f
        }
        assertTrue("以下错位量下并集返回空轮廓：$failures", failures.isEmpty())
    }

    @Test
    fun `union keeps a single outline for a smoothly dragged octagon around a hexagon`() {
        val broken = ArrayList<String>()
        for (angleDegrees in 0 until 360 step 15) {
            for (distanceM in listOf(0.05f, 0.10f, 0.15f, 0.20f, 0.25f, 0.30f)) {
                val hexagon = RegularPolygonShape(6, Point2(0f, 0f), 0.22f).outlinePolygon()
                val angle = Math.toRadians(angleDegrees.toDouble())
                val octagon = RegularPolygonShape(
                    8,
                    Point2(
                        (distanceM * kotlin.math.cos(angle)).toFloat(),
                        (distanceM * kotlin.math.sin(angle)).toFloat(),
                    ),
                    0.16f,
                ).outlinePolygon()
                val union = unionPolygons(listOf(hexagon, octagon))
                if (union.outerLoops.isEmpty()) broken += "angle=$angleDegrees distance=$distanceM"
                // 八边形完全在六边形外时应当是两个独立外轮廓，其余情况应当是连通的一片
                val expectedConnected = distanceM <= 0.20f
                if (expectedConnected && union.outerLoops.size != 1) {
                    broken += "angle=$angleDegrees distance=$distanceM 外轮廓数=${union.outerLoops.size}"
                }
            }
        }
        assertTrue("并集轮廓异常：$broken", broken.isEmpty())
    }
}
