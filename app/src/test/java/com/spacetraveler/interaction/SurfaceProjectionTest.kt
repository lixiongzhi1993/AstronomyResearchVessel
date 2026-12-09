package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `projectOnSurface` / `rayPointOnPlane` 的边界（依据见
 * `docs/design/interaction-standard.md` §3）。
 *
 * 这些断言锁的是**标准输入链路里最容易漂移的一层**：落点 → 面内归一化坐标。
 * 它同时被"平台点击"和"调试注入"使用，一旦偏了，表现为"看得见按钮却点不中"
 * 或"点空白却触发了边缘按钮"。
 */
class SurfaceProjectionTest {

    // 一块正对 −Z 看过去的面：中心在原点前方 1 m，上方向是世界 +Y。
    private val center = Vec3(0f, 0f, -1f)
    private val toEye = Vec3(0f, 0f, 1f)
    private val up = Vec3.UP
    private val widthM = 0.92f
    private val heightM = 0.16f

    private fun project(point: Vec3, tolerance: Float = 1f): SurfacePoint? =
        projectOnSurface(
            centerM = center,
            toEye = toEye,
            upAxis = up,
            widthM = widthM,
            heightM = heightM,
            pointM = point,
            tolerance = tolerance,
        )

    /** 必须命中；没命中就是测试失败（比 `assertNotNull` + `!!` 的报错更可读）。 */
    private fun mustProject(point: Vec3, tolerance: Float = 1f): SurfacePoint =
        project(point, tolerance) ?: throw AssertionError("落点 ${point.describe()} 必然会落到面上，但没有命中")

    @Test
    fun `面中心投影到 u v 都是 0点5`() {
        val p = mustProject(center)
        assertEquals(0.5, p.u.toDouble(), 1e-4)
        assertEquals(0.5, p.v.toDouble(), 1e-4)
    }

    @Test
    fun `左上角是 u0 v0 右下角是 u1 v1`() {
        val right = Vec3.cross(up, toEye).normalized()
        val a = mustProject(center - right * (widthM / 2f) + up * (heightM / 2f))
        val b = mustProject(center + right * (widthM / 2f) - up * (heightM / 2f))
        assertEquals(0.0, a.u.toDouble(), 1e-3)
        assertEquals(0.0, a.v.toDouble(), 1e-3)
        assertEquals(1.0, b.u.toDouble(), 1e-3)
        assertEquals(1.0, b.v.toDouble(), 1e-3)
    }

    @Test
    fun `面外一厘米 容差 1 判不到`() {
        val outside = center + Vec3.cross(up, toEye).normalized() * (widthM / 2f + 0.01f)
        assertNull("容差 1 时超出半宽 1 cm 必须判不到", project(outside))
    }

    @Test
    fun `容差放大之后同一位置算命中`() {
        val outside = center + Vec3.cross(up, toEye).normalized() * (widthM / 2f + 0.01f)
        val p = mustProject(outside, tolerance = 1.08f)
        // 落点仍按**真实矩形**归一化：超出右边 → clamp 到 1
        assertEquals(1.0, p.u.toDouble(), 1e-3)
    }

    @Test
    fun `离面太远的点不归这一块面 防点穿`() {
        // 面板后面 20 cm 的点：平面内坐标在矩形里，但必须判不到
        assertNull("离面 20 cm 不能投影到本面，否则前面的 UI 会抢后面的点击", project(center + Vec3(0f, 0f, -0.2f)))
    }

    @Test
    fun `默认离面容差能吸收手部抖动`() {
        // 正面 3 cm：手部追踪抖动与面板厚度上限，必须仍算命中
        mustProject(center + Vec3(0f, 0f, 0.03f))
    }

    @Test
    fun `退化几何直接判不到而不是抛异常`() {
        assertNull(
            "法线为零向量时不能除以 0",
            projectOnSurface(
                centerM = center,
                toEye = Vec3.ZERO,
                upAxis = up,
                widthM = widthM,
                heightM = heightM,
                pointM = center,
            ),
        )
        assertNull(
            "宽为 0 的面不存在",
            projectOnSurface(
                centerM = center,
                toEye = toEye,
                upAxis = up,
                widthM = 0f,
                heightM = heightM,
                pointM = center,
            ),
        )
    }

    @Test
    fun `射线求交与点投影给出同一个落点`() {
        val origin = Vec3(0f, 0f, 0f)
        // 故意不给单位方向：函数内部必须自己归一化（未归一化会把落点推过面）
        val direction = (center + Vec3(0.2f, 0.03f, 0f)) * 3f
        val point =
            rayPointOnPlane(center, toEye, origin, direction)
                ?: throw AssertionError("射线必然打中面，但没有交点")
        val p = mustProject(point)
        // 0.2 m / 0.92 = 0.2174 → u = 0.5 + 0.2174 = 0.7174
        assertEquals(0.7174, p.u.toDouble(), 2e-3)
        assertEquals(0.3125, p.v.toDouble(), 2e-3)
    }

    @Test
    fun `背向射线判不到`() {
        assertNull(
            "面在 −Z，射线朝 +Z 是背向，不能算出面板后面的交点",
            rayPointOnPlane(center, toEye, Vec3(0f, 0f, 0f), Vec3(0f, 0f, 1f)),
        )
    }

    @Test
    fun `平行射线判不到`() {
        assertNull(rayPointOnPlane(center, toEye, Vec3(0f, 0f, 0f), Vec3(1f, 0f, 0f)))
    }
}
