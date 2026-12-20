package com.spacetraveler.window.model

import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图元尺寸上限的纯逻辑测试（缺口 #31）。
 *
 * 锁的是三件事：外接半径怎么算、超出范围时缩放而不改形状、凸包（复制真实窗）不被夹。
 * 这三条都在 `window/model`，不依赖 Compose 与 SDK，所以能当回归测试跑。
 */
class PortholeShapeLimitsTest {

    @Test
    fun `only squares can exceed the original radius and rotation preserves the side limit`() {
        val center = Point2(0.3f, -0.2f)
        val square = RegularPolygonShape(4, center, 3f, rotationRad = 0.4f)
        val clamped = clampedToSizeRange(square) as RegularPolygonShape
        assertEquals(center, clamped.center)
        assertEquals(square.rotationRad, clamped.rotationRad, 0f)
        val vertices = clamped.outlinePolygon()
        for (i in vertices.indices) {
            assertEquals(2.5f, vertices[i].distanceTo(vertices[(i + 1) % 4]), 1e-5f)
        }
        val smaller = square.copy(circumradiusM = 1.2f)
        assertSame(smaller, clampedToSizeRange(smaller))
        for (sides in listOf(3, 5, 6, 7, 8)) {
            val other = clampedToSizeRange(square.copy(sideCount = sides))
            assertEquals(0.60f, enclosingRadiusMOf(other), 1e-5f)
        }
        assertEquals(0.60f, enclosingRadiusMOf(clampedToSizeRange(EllipseShape.circle(center, 3f))), 1e-5f)
    }

    @Test
    fun `polygon enclosing radius is its circumradius`() {
        val shape = RegularPolygonShape(6, Point2(0.2f, -0.1f), 0.3f)

        assertEquals(0.3f, enclosingRadiusMOf(shape), 1e-5f)
    }

    @Test
    fun `circle enclosing radius is its radius`() {
        val shape = EllipseShape.circle(Point2(0f, 0f), 0.25f)

        assertEquals(0.25f, enclosingRadiusMOf(shape), 1e-5f)
    }

    @Test
    fun `hull enclosing radius reaches its farthest vertex`() {
        // 3 × 2 矩形：重心在原点，最远顶点是角点 (1.5, 1)，距离 ≈ 1.803
        val hull = HullShape.fromPoints(
            listOf(
                Point2(-1.5f, -1f),
                Point2(1.5f, -1f),
                Point2(1.5f, 1f),
                Point2(-1.5f, 1f),
            ),
        )!!

        assertEquals(1.8028f, enclosingRadiusMOf(hull), 1e-3f)
    }

    @Test
    fun `a shape larger than the cap is scaled down and keeps its other parameters`() {
        val shape = RegularPolygonShape(7, Point2(0.3f, -0.2f), 2f, rotationRad = 0.4f)

        val clamped = clampedToSizeRange(shape) as RegularPolygonShape

        assertEquals(MAX_SHAPE_RADIUS_M, clamped.circumradiusM, 1e-5f)
        assertEquals(7, clamped.sideCount)
        assertEquals(0.4f, clamped.rotationRad, 1e-6f)
        // 缩放支点是自身重心：中心不该被挪动
        assertEquals(0.3f, clamped.center.x, 1e-4f)
        assertEquals(-0.2f, clamped.center.y, 1e-4f)
    }

    @Test
    fun `a shape smaller than the floor is scaled up`() {
        val shape = EllipseShape.circle(Point2(0f, 0f), 0.02f)

        val clamped = clampedToSizeRange(shape) as EllipseShape

        assertEquals(MIN_SHAPE_RADIUS_M, clamped.effectiveSemiMajorM, 1e-5f)
    }

    @Test
    fun `a hull copied from a real window is never clamped`() {
        // 默认整墙观察窗的凸包远大于 0.6 m 半径；复制它必须原样保留（否则是静默篡改）
        val hull = HullShape.fromPoints(
            listOf(
                Point2(-1.6f, -0.9f),
                Point2(1.6f, -0.9f),
                Point2(1.6f, 0.9f),
                Point2(-1.6f, 0.9f),
            ),
        )!!
        assertTrue(enclosingRadiusMOf(hull) > MAX_SHAPE_RADIUS_M)

        assertSame(hull, clampedToSizeRange(hull))
    }
}
