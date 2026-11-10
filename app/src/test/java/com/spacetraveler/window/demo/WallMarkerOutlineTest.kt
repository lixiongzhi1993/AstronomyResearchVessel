package com.spacetraveler.window.demo

import com.spacetraveler.room.WallPatch
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonArea
import com.spacetraveler.window.shape.signedArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 整墙标点采样与凸包轮廓的几何测试（纯 Kotlin，不依赖模拟器）。
 *
 * 单位一律米，坐标是墙面平面局部坐标（原点在墙心，x 右、y 上）。
 */
class WallMarkerOutlineTest {

    @Test
    fun `fully covered wall yields a rectangle covering the inset area`() {
        val outline =
            markedWallOutline(
                markedWallSamplePoints(halfWidthM = 2f, halfHeightM = 1.5f, edgeInsetM = 0.12f),
            )

        assertEquals(4, outline.size)
        assertTrue("轮廓必须是逆时针", signedArea(outline) > 0f)
        // 矩形面积 = (4 - 2×0.12) × (3 - 2×0.12)
        val expectedArea = (2f - 0.12f) * 2f * (1.5f - 0.12f) * 2f
        assertEquals(expectedArea, polygonArea(outline), 1e-3f)
        assertEquals(1.88f, outline.maxOf { it.x }, 1e-4f)
        assertEquals(1.38f, outline.maxOf { it.y }, 1e-4f)
    }

    @Test
    fun `wall without mesh patches is treated as fully covered`() {
        val outline = markedWallOutline(markedWallSamplePoints(2f, 1.5f, 0.1f, patches = emptyList()))
        val expectedArea = (2f - 0.1f) * 2f * (1.5f - 0.1f) * 2f
        assertEquals(expectedArea, polygonArea(outline), 1e-3f)
    }

    @Test
    fun `missing half of the wall shrinks the hull to the covered half`() {
        // 只有左半边有墙皮：门洞 / 走廊就在右半边
        val leftHalf = WallPatch(minU = -9f, maxU = 0f, minV = -9f, maxV = 9f)
        val outline =
            markedWallOutline(
                markedWallSamplePoints(halfWidthM = 2f, halfHeightM = 1.5f, edgeInsetM = 0.1f, patches = listOf(leftHalf)),
            )

        assertTrue("凸包不应越过门洞", outline.all { it.x <= 1e-3f })
        assertEquals(-1.9f, outline.minOf { it.x }, 1e-4f)
        val expectedArea = 1.9f * (1.4f * 2f)
        assertEquals(expectedArea, polygonArea(outline), 1e-2f)
    }

    @Test
    fun `covered corner only keeps a single marker point`() {
        // 仅右上角有墙皮：只要采样点真的压在那块补丁上，凸包就不该出现
        val tinyCorner = WallPatch(minU = 1.2f, maxU = 2f, minV = 0.9f, maxV = 1.5f)
        val points =
            markedWallSamplePoints(halfWidthM = 2f, halfHeightM = 1.5f, edgeInsetM = 0.1f, patches = listOf(tinyCorner))

        assertTrue("补丁太小时采样点不足 3 个", points.size < 3)
        assertNull(HullShape.fromPoints(points))
    }

    @Test
    fun `wall smaller than the inset produces no markers`() {
        assertTrue(markedWallSamplePoints(halfWidthM = 0.1f, halfHeightM = 0.1f, edgeInsetM = 0.12f).isEmpty())
        assertNull(HullShape.fromPoints(emptyList<Point2>()))
    }

    @Test
    fun `markers never leave the inset rectangle`() {
        val points = markedWallSamplePoints(halfWidthM = 3f, halfHeightM = 2f, edgeInsetM = 0.18f)
        assertNotNull(points)
        assertTrue(points.all { kotlin.math.abs(it.x) <= 2.82f + 1e-4f })
        assertTrue(points.all { kotlin.math.abs(it.y) <= 1.82f + 1e-4f })
    }
}
