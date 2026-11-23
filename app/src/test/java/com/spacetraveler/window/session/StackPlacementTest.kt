package com.spacetraveler.window.session

import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 叠加落点的纯逻辑测试（缺口 #31：「叠到上限时不越界」）。
 *
 * 判据只有两条：落点让**整块图元**留在墙面矩形内；没有合法落点时返回 `null`
 * 而不是叠在已有图元上（那样玩家会以为"点了没反应"）。
 */
class StackPlacementTest {

    /** 一面 6 × 3 m 的宽墙：0.26 m 半径的图元叠 6 块也走不到边。 */
    private val wideWall = HostPlane(PlaneId(1L), halfWidthM = 3f, halfHeightM = 1.5f)

    private fun circleAt(xM: Float, yM: Float = 0f) =
        EllipseShape.circle(Point2(xM, yM), 0.26f)

    @Test
    fun `the first shape sits on the base center`() {
        val center = stackedShapeCenterM(
            existingShapes = emptyList(),
            base = Point2(0.1f, 0.4f),
            enclosingRadiusM = 0.26f,
            host = wideWall,
        )

        assertEquals(0.1f, center!!.x, 1e-5f)
        assertEquals(0.4f, center.y, 1e-5f)
    }

    @Test
    fun `each stacked shape steps along x by the fixed step`() {
        val existing = listOf(circleAt(0f), circleAt(STACKED_SHAPE_STEP_M))

        val center = stackedShapeCenterM(existing, Point2(0f, 0.4f), 0.26f, wideWall)!!

        assertEquals(2 * STACKED_SHAPE_STEP_M, center.x, 1e-4f)
        assertEquals(0.4f, center.y, 1e-4f)
    }

    @Test
    fun `a narrow wall clamps the center so the whole shape stays inside`() {
        // 半宽 0.5 − 半径 0.26 − 留白 0.05 = 0.19：第三块起就该停在 0.19 m
        val narrow = HostPlane(PlaneId(2L), halfWidthM = 0.5f, halfHeightM = 1f)
        val existing = listOf(circleAt(0f), circleAt(STACKED_SHAPE_STEP_M))

        val center = stackedShapeCenterM(existing, Point2(0f, 0f), 0.26f, narrow)!!

        assertEquals(0.19f, center.x, 1e-4f)
        assertTrue(
            "整块图元应留在墙内：${center.x + 0.26f} > ${narrow.halfWidthM}",
            center.x + 0.26f <= narrow.halfWidthM + 1e-4f,
        )
    }

    @Test
    fun `a wall with no room left reports null instead of stacking on top of an existing shape`() {
        // 半宽 0.2 m 比半径 0.26 m 还小：夹取后只剩墙心，与已有图元重合
        val tiny = HostPlane(PlaneId(3L), halfWidthM = 0.2f, halfHeightM = 1f)

        val center = stackedShapeCenterM(listOf(circleAt(0f)), Point2(0f, 0f), 0.26f, tiny)

        assertNull(center)
    }

    @Test
    fun `a floating window keeps the plain step because there is no wall to clamp against`() {
        val existing = listOf(circleAt(0f), circleAt(STACKED_SHAPE_STEP_M), circleAt(2 * STACKED_SHAPE_STEP_M))

        val center = stackedShapeCenterM(existing, Point2(0f, 0f), 0.26f, host = null)!!

        assertEquals(3 * STACKED_SHAPE_STEP_M, center.x, 1e-4f)
    }
}
