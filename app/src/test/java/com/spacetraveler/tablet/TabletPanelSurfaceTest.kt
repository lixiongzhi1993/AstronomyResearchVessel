package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 平板屏幕面命中判定的纯函数测试（JVM）。
 *
 * ## 为什么这组用例必须存在
 *
 * 这组判据唯一的产品用途是**让 3D 兜底光标让位**：判错一侧，
 * 要么平板前面又冒出第二枚光点（BUG-0272 原样复现），要么玩家指着平板时自己的光标
 * 整块消失（比双光标更像"手柄坏了"）。所以正/背/侧/越界四种形态都要钉住。
 *
 * ## 坐标
 *
 * 用例把面板摆在 Stage 原点、正面朝 +Z（观察者站在 +Z 一侧、朝 −Z 看），
 * 这是 `attachSettingsTablet` 在 `facing = (0,0,1)` 时给出的同一帧基：
 * `right = +X`、`up = +Y`、`normal = +Z`。
 */
class TabletPanelSurfaceTest {

    private val center = Vec3.ZERO
    private val normal = Vec3(0f, 0f, 1f)
    private val right = Vec3(1f, 0f, 0f)
    private val up = Vec3(0f, 1f, 0f)

    /** 观察者站在面板正前方 0.8 m（与平板默认摆放距离一致）。 */
    private val eye = Vec3(0f, 0f, 0.8f)

    @Test
    fun `正对面板中心命中 u=v=0_5`() {
        val point =
            TabletPanelSurface.pointAtRay(
                originM = eye,
                directionM = -Vec3(0f, 0f, 1f),
                centerM = center,
                normal = normal,
                right = right,
                up = up,
            )
        assertNotNull("正对面板中心必须命中", point)
        assertEquals(0.5f, point!!.u, UV_EPSILON)
        assertEquals(0.5f, point.v, UV_EPSILON)
    }

    @Test
    fun `屏幕右边缘之内命中且 u 趋近 1`() {
        val halfWidth = TabletPanelSurface.panelWidthM() * 0.5f
        val point =
            TabletPanelSurface.pointAtRay(
                originM = Vec3(halfWidth * 0.98f, 0f, 0.8f),
                directionM = -Vec3(0f, 0f, 1f),
                centerM = center,
                normal = normal,
                right = right,
                up = up,
            )
        assertNotNull("边缘内侧必须命中", point)
        assertTrue("u 应接近 1（屏幕右端）：${point!!.u}", point.u > 0.95f)
        assertEquals("v 应仍在中间", 0.5f, point.v, 0.01f)
    }

    @Test
    fun `屏幕右边缘之外不命中`() {
        val halfWidth = TabletPanelSurface.panelWidthM() * 0.5f
        val point =
            TabletPanelSurface.pointAtRay(
                originM = Vec3(halfWidth + 0.01f, 0f, 0.8f),
                directionM = -Vec3(0f, 0f, 1f),
                centerM = center,
                normal = normal,
                right = right,
                up = up,
            )
        assertNull("越过屏幕右边 1 cm 就不该算命中（那是 8 mm 边框之外）", point)
    }

    @Test
    fun `上边缘对应 v 趋近 0`() {
        val halfHeight = TabletPanelSurface.panelHeightM() * 0.5f
        val point =
            TabletPanelSurface.pointAtRay(
                originM = Vec3(0f, halfHeight * 0.98f, 0.8f),
                directionM = -Vec3(0f, 0f, 1f),
                centerM = center,
                normal = normal,
                right = right,
                up = up,
            )
        assertNotNull("上边缘内侧必须命中", point)
        assertTrue("v 应接近 0（屏幕上端）：${point!!.v}", point.v < 0.05f)
    }

    @Test
    fun `从背面射入不命中`() {
        val point =
            TabletPanelSurface.pointAtRay(
                originM = Vec3(0f, 0f, -0.8f),
                directionM = Vec3(0f, 0f, 1f),
                centerM = center,
                normal = normal,
                right = right,
                up = up,
            )
        assertNull("面板背面不是可点面：射线朝正面走不算命中", point)
    }

    @Test
    fun `与面板近乎平行不命中`() {
        val point =
            TabletPanelSurface.pointAtRay(
                originM = Vec3(-0.4f, 0f, 0.02f),
                directionM = Vec3(1f, 0f, 0f),
                centerM = center,
                normal = normal,
                right = right,
                up = up,
            )
        assertNull("与面板夹角小于约 3° 时落点不可信，不应算命中", point)
    }

    @Test
    fun `面板在射线后方不命中`() {
        val point =
            TabletPanelSurface.pointAtRay(
                originM = Vec3(0f, 0f, 0.8f),
                directionM = Vec3(0f, 0f, 1f),
                centerM = center,
                normal = normal,
                right = right,
                up = up,
            )
        assertNull("射线朝远离面板的一侧，交点落在起点后方", point)
    }

    @Test
    fun `零方向不命中且不出 NaN`() {
        val point =
            TabletPanelSurface.pointAtRay(
                originM = eye,
                directionM = Vec3.ZERO,
                centerM = center,
                normal = normal,
                right = right,
                up = up,
            )
        assertNull(point)
    }

    private companion object {
        /** UV 容差：一个像素级（面板 608 px 宽 ⇒ 1 px ≈ 0.0016）。 */
        const val UV_EPSILON = 0.01f
    }
}
