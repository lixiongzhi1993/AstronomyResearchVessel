package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopeSystemMarkers]：64 个标记与"能否点选"的纯函数锁（方案 §5.6.1）。
 *
 * 平均间距的数字不是猜的：`F = 1°` 时盘直径 61.4 px、盘面积 2 965 px²，
 * `n = 64` ⇒ 6.81 px；`n = 128` ⇒ 4.81 px（糊）。这组数一旦被改，
 * "1° 档能逐个点选行星系"这个结论就不再成立。
 */
class TelescopeSystemMarkersTest {

    @Test
    fun `标记上限是六十四`() {
        assertEquals(64, TelescopeSystemMarkers.MARKER_LIMIT)
    }

    @Test
    fun `一度档的平均间距约六点八一像素`() {
        assertEquals(61.44, TelescopeSystemMarkers.discDiameterPx(1.0), 0.02)
        assertEquals(6.81, TelescopeSystemMarkers.markerSeparationPx(1.0, 64), 0.02)
        assertTrue(TelescopeSystemMarkers.isSelectable(1.0))
    }

    @Test
    fun `五个标记很稀松一百二十八个开始糊`() {
        assertEquals(24.35, TelescopeSystemMarkers.markerSeparationPx(1.0, 5), 0.05)
        assertEquals(4.81, TelescopeSystemMarkers.markerSeparationPx(1.0, 128), 0.02)
        assertFalse(TelescopeSystemMarkers.isSelectable(1.0, 128))
    }

    @Test
    fun `三十度档的星系盘只有两个像素`() {
        assertEquals(2.05, TelescopeSystemMarkers.discDiameterPx(30.0), 0.01)
        assertFalse(TelescopeSystemMarkers.isSelectable(30.0))
    }

    @Test
    fun `追加式扩容时前五项逐项相同`() {
        val systems = (1..64).map { "system-$it" }
        val five = TelescopeSystemMarkers.markersOf(systems, limit = 5)
        val sixtyFour = TelescopeSystemMarkers.markersOf(systems)
        assertEquals(5, five.size)
        assertEquals(64, sixtyFour.size)
        assertEquals(five, sixtyFour.take(5))
        assertEquals(systems, sixtyFour)
    }

    @Test
    fun `上限非正时返回空表`() {
        assertTrue(TelescopeSystemMarkers.markersOf(listOf("a"), limit = 0).isEmpty())
        assertTrue(TelescopeSystemMarkers.markersOf(listOf("a"), limit = -1).isEmpty())
    }
}
