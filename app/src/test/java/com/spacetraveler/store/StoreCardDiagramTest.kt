package com.spacetraveler.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天体收藏卡结构图的几何：**像素映射与命中判定**。
 *
 * 锁的是设计口径而不是具体数值：
 * 1. 相位角 0 = 右、逆时针为正（屏幕 y 向下）—— 画反了玩家会以为行星在另一侧；
 * 2. 半径按**短边**折算 —— 否则在宽屏页面上轨道会被压成椭圆；
 * 3. 轨道半径随 `orbitFraction` 单调增 —— 内圈天体不能被画到外圈外面；
 * 4. 点空白不选中、点两颗之间选更近的那颗 —— 否则"点一下随机换目标"。
 */
class StoreCardDiagramTest {

    @Test
    fun `中心天体可点选且不占用最内圈行星的位置`() {
        val star = StoreCardBody("center", "太阳", "恒星", isCenter = true)
        val planet = body("planet:0", 0f)
        val diagram = StoreCardDiagram.diagramBodies(listOf(star, planet))
        assertEquals(star, StoreCardDiagram.hitTest(diagram, 300f, 200f, 600, 400))
        assertEquals(0f, StoreCardDiagram.orbitRadiusPx(star, 600, 400), 0f)
        val point = StoreCardDiagram.pointPx(planet, 600, 400)
        assertEquals(planet, StoreCardDiagram.hitTest(diagram, point.x, point.y, 600, 400))
    }

    /** 一颗进图的行星：归一化半径 [fraction]、相位 [azimuthDegrees]。 */
    private fun body(
        key: String,
        fraction: Float,
        azimuthDegrees: Float = 0f,
        parentKey: String? = null,
    ): StoreCardBody =
        StoreCardBody(
            key = key,
            name = key,
            detail = "行星",
            orbitFraction = if (parentKey == null) fraction else null,
            azimuthDegrees = azimuthDegrees,
            parentKey = parentKey,
        )

    @Test
    fun `方位角0落在右侧同一水平线上`() {
        val point = StoreCardDiagram.pointPx(body("a", 0f), widthPx = 400, heightPx = 400)

        assertEquals(400f * 0.5f + 400f * StoreCardDiagram.INNER_FRACTION, point.x, 1e-3f)
        assertEquals(400f * 0.5f, point.y, 1e-3f)
    }

    @Test
    fun `方位角90落在上方而不是下方`() {
        val point = StoreCardDiagram.pointPx(body("a", 0f, azimuthDegrees = 90f), widthPx = 400, heightPx = 400)

        assertEquals(400f * 0.5f, point.x, 1e-3f)
        assertTrue("90° 应在上半屏（y 更小）", point.y < 400f * 0.5f)
        assertEquals(400f * 0.5f - 400f * StoreCardDiagram.INNER_FRACTION, point.y, 1e-3f)
    }

    @Test
    fun `轨道半径按短边折算_宽屏与高屏一致`() {
        val wide = StoreCardDiagram.orbitRadiusPx(body("a", 1f), widthPx = 900, heightPx = 400)
        val tall = StoreCardDiagram.orbitRadiusPx(body("a", 1f), widthPx = 400, heightPx = 900)

        assertEquals(wide, tall, 1e-3f)
        assertEquals(400f * StoreCardDiagram.OUTER_FRACTION, wide, 1e-3f)
    }

    @Test
    fun `内圈半径严格小于外圈`() {
        val inner = StoreCardDiagram.orbitRadiusPx(body("a", 0f), 400, 400)
        val middle = StoreCardDiagram.orbitRadiusPx(body("a", 0.5f), 400, 400)
        val outer = StoreCardDiagram.orbitRadiusPx(body("a", 1f), 400, 400)

        assertTrue(inner < middle)
        assertTrue(middle < outer)
    }

    @Test
    fun `点中天体自己的位置能选中它`() {
        val target = body("地球", 0.6f, azimuthDegrees = 37f)
        val point = StoreCardDiagram.pointPx(target, 500, 500)

        val hit = StoreCardDiagram.hitTest(listOf(target), point.x, point.y, 500, 500)

        assertEquals("地球", hit?.key)
    }

    @Test
    fun `点空白处不选中`() {
        val target = body("地球", 0.6f, azimuthDegrees = 37f)

        // 左下角离任何天体都远（轨道半径最大 0.46 × 500 ≈ 230 px，角上距离 ~250 px）
        val hit = StoreCardDiagram.hitTest(listOf(target), 5f, 5f, 500, 500)

        assertNull(hit)
    }

    @Test
    fun `两颗靠得近时选更近的那颗`() {
        val near = body("近", 0f)
        val far = body("远", 0.2f)
        val nearPoint = StoreCardDiagram.pointPx(near, 500, 500)
        val farPoint = StoreCardDiagram.pointPx(far, 500, 500)
        // 落在两颗之间、但明显更靠近"近"
        val probeX = nearPoint.x + (farPoint.x - nearPoint.x) * 0.2f

        val hit = StoreCardDiagram.hitTest(listOf(far, near), probeX, nearPoint.y, 500, 500)

        assertEquals("近", hit?.key)
    }

    @Test
    fun `卫星不进轨道图且能按母行星取回`() {
        val planet = body("planet:2", 0.4f)
        val moon = body("moon:月球", 0f, parentKey = "planet:2")
        val bodies = listOf(planet, moon)

        assertEquals(listOf("planet:2"), StoreCardDiagram.diagramBodies(bodies).map { it.key })
        assertEquals(listOf("moon:月球"), StoreCardDiagram.satellitesOf(bodies, "planet:2").map { it.key })
        assertTrue(StoreCardDiagram.satellitesOf(bodies, "planet:1").isEmpty())
        assertTrue(StoreCardDiagram.satellitesOf(bodies, null).isEmpty())
    }
}
