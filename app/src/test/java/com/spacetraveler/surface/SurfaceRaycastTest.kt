package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SurfaceRaycast` 的**几何事实锁**：射线与平均球面求交、以及"屏幕角 → 地表角"的换算。
 *
 * ## 为什么这些都能量出来
 *
 * T2 只有一句话的验收："靠近时地表会放大，地平线向下弯"。它等价于两条可算的性质：
 *
 * 1. 命中点**真的在球面上**（`|p − 球心| = R`，不是"差不多在一个平面"）；
 * 2. 命中点的法线相对"次观察点"偏转的地表角 `α` 满足 `sinβ = sinψ / sinθ` 且 `α = β − ψ`
 *    —— 这条决定了同一块地表在 1000 km 与 5 m 高度占的**纹素数**差多少。
 *
 * 数值约定：眼睛放在原点，球心放在 `toCenter × 眼距`，于是"命中点"就是 `t × ray`。
 */
class SurfaceRaycastTest {

    /** 地球半径（米）。 */
    private val radiusM = BodyScale.EARTH_RADIUS_M

    /** 眼睛看向 −Z：球心在这一侧。 */
    private val toCenter = DoubleVec3(0.0, 0.0, -1.0)

    /** 在"看向球心"的轴上偏 ψ 角构造一条射线（绕 +Y 轴，即向 +X 偏）。 */
    private fun rayAt(psiRad: Double): DoubleVec3 =
        DoubleVec3(sin(psiRad), 0.0, -cos(psiRad)).normalized()

    /** 物理半角 `sinθ = R / d`。 */
    private fun sinTheta(eyeDistanceM: Double): Double = radiusM / eyeDistanceM

    /** 眼距 d 下"正对球心"的射线必须打在次观察点上。 */
    @Test
    fun `正对球心命中次观察点`() {
        val eyeDistance = radiusM * 3.0
        val hit = SurfaceRaycast.hit(rayAt(0.0), toCenter, eyeDistance, radiusM)
        assertNotNull("正对球心必须命中", hit)
        val found = hit!!
        // 距离就是"眼距 − 半径"
        assertEquals(eyeDistance - radiusM, found.distanceM, 1e-3)
        // 法线指向眼睛，即 −toCenter
        assertEquals(0.0, found.surfaceNormal.distanceTo(-toCenter), 1e-12)
    }

    /** 任意命中点都必须**精确**落在球面上（相对误差 < 1e-12）。 */
    @Test
    fun `命中点精确落在球面上`() {
        val eyeDistance = radiusM * 2.5
        val horizon = asin(sinTheta(eyeDistance))
        // 从正对着到贴近地平线扫一遍，包含掠射极限附近
        val fractions = listOf(0.0, 0.1, 0.5, 0.8, 0.95, 0.999, 0.999999)
        for (fraction in fractions) {
            val psi = horizon * fraction
            val ray = rayAt(psi)
            val hit = SurfaceRaycast.hit(ray, toCenter, eyeDistance, radiusM)
            assertNotNull("ψ=$psi（${fraction * 100}% 地平角）必须命中", hit)
            val point = ray * hit!!.distanceM
            val toCenterVector = toCenter * eyeDistance
            val radiusError = abs((point - toCenterVector).length() - radiusM)
            assertTrue(
                "命中点偏离球面 $radiusError m（ψ=${fraction * 100}% 地平角）",
                radiusError < radiusM * 1e-12,
            )
            // 法线 = (命中点 − 球心) / R
            val expectedNormal = (point - toCenterVector).normalized()
            assertEquals(
                "法线与径向不一致（ψ=${fraction * 100}% 地平角）",
                0.0,
                hit.surfaceNormal.distanceTo(expectedNormal),
                1e-9,
            )
        }
    }

    /** 地表角 `α = β − ψ`，其中 `sinβ = sinψ / sinθ`；`α` 必须等于法线与次观察点法线的夹角。 */
    @Test
    fun `地表角等于法线相对次观察点的偏转`() {
        val eyeDistance = radiusM * 4.0
        val theta = asin(sinTheta(eyeDistance))
        val nadir = -toCenter
        for (fraction in listOf(0.0, 0.2, 0.5, 0.75, 0.9, 0.99)) {
            val psi = theta * fraction
            val hit = SurfaceRaycast.hit(rayAt(psi), toCenter, eyeDistance, radiusM)!!
            val beta = asin(sin(psi) / sin(theta))
            val alpha = beta - psi
            val measured = acos(DoubleVec3.dot(hit.surfaceNormal, nadir).coerceIn(-1.0, 1.0))
            assertEquals("ψ=${fraction * 100}% 观测角处的地表角", alpha, measured, 1e-9)
        }
    }

    /**
     * 掠射极限：射线越接近地平线，命中点越接近"与视线相切"的位置 ——
     * 此时法线与射线几乎垂直（`cos 入射角 → 0`），这正是"远处地面被压扁成一条线"的来源。
     */
    @Test
    fun `掠射处法线与射线接近垂直`() {
        val eyeDistance = radiusM * 2.0
        val theta = asin(sinTheta(eyeDistance))
        val psi = theta * (1.0 - 1e-7)
        val ray = rayAt(psi)
        val hit = SurfaceRaycast.hit(ray, toCenter, eyeDistance, radiusM)!!
        val cosIncidence = DoubleVec3.dot(hit.surfaceNormal, -ray)
        assertTrue("掠射处 cos 入射角 = $cosIncidence，应接近 0", abs(cosIncidence) < 1e-3)
    }

    /**
     * 地平线处的地表角极限是 `90° − θ`（真实地平距角，"地平线向下弯"就是它）。
     *
     * 容差 0.01°：`asin` 在自变量趋近 1 时条件数很差（`asin(1−δ) ≈ 90° − √(2δ)`），
     * 取 `ψ = θ(1−1e-9)` 时这一项本身就带来约 0.0026° 的偏差。
     */
    @Test
    fun `地平线处地表角趋于九十度减半角`() {
        val eyeDistance = radiusM * 1.5
        val theta = asin(sinTheta(eyeDistance))
        val nadir = -toCenter
        val hit = SurfaceRaycast.hit(rayAt(theta * (1.0 - 1e-9)), toCenter, eyeDistance, radiusM)!!
        val measured = acos(DoubleVec3.dot(hit.surfaceNormal, nadir).coerceIn(-1.0, 1.0))
        assertEquals(Math.toDegrees(Math.PI / 2 - theta), Math.toDegrees(measured), 0.01)
    }

    /**
     * 地平线以外必须返回 null（面积为零，画出来只是一条锯齿）。
     *
     * **不测"恰好等于地平线"**：那一点由 `sinψ² ≥ sinθ²` 的浮点比较决定，
     * `sin/cos` 的一次舍入就能把它推到任一侧 —— 断言它等于在断言 libm 的实现细节。
     */
    @Test
    fun `地平线以外不命中`() {
        val eyeDistance = radiusM * 2.0
        val theta = asin(sinTheta(eyeDistance))
        assertNull("地平线以外不应命中", SurfaceRaycast.hit(rayAt(theta * 1.01), toCenter, eyeDistance, radiusM))
        assertNull("背离球心不应命中", SurfaceRaycast.hit(rayAt(Math.PI), toCenter, eyeDistance, radiusM))
    }

    /** 眼睛在球面上或球内：没有"地表"可言，必须返回 null（否则会算出负距离）。 */
    @Test
    fun `眼睛在球面或球内不命中`() {
        assertNull("眼睛恰在球面", SurfaceRaycast.hit(rayAt(0.0), toCenter, radiusM, radiusM))
        assertNull("眼睛在球内", SurfaceRaycast.hit(rayAt(0.0), toCenter, radiusM * 0.5, radiusM))
        assertNull("眼距非有限", SurfaceRaycast.hit(rayAt(0.0), toCenter, Double.NaN, radiusM))
    }

    /** 距离随偏角单调增大：这是"越靠边越远"的几何前提（否则地面会向外翻）。 */
    @Test
    fun `距离随偏角单调增大`() {
        val eyeDistance = radiusM * 3.0
        val theta = asin(sinTheta(eyeDistance))
        var previous = -1.0
        for (step in 0..20) {
            val psi = theta * (step / 20.0) * 0.999
            val hit = SurfaceRaycast.hit(rayAt(psi), toCenter, eyeDistance, radiusM)!!
            assertTrue("ψ=${step / 20.0} 处距离 ${hit.distanceM} 应大于前一个 $previous", hit.distanceM > previous)
            previous = hit.distanceM
        }
        // 正对时的距离下界：眼距 − 半径
        assertEquals(
            eyeDistance - radiusM,
            SurfaceRaycast.hit(rayAt(0.0), toCenter, eyeDistance, radiusM)!!.distanceM,
            1e-6,
        )
    }

    /** 一条射线在"正对"与"掠射"之间的距离差必须远大于 1 m —— 否则曲率看不出来。 */
    @Test
    fun `中心到地平线的距离差体现曲率`() {
        val eyeDistance = radiusM + 1_000.0
        val theta = asin(sinTheta(eyeDistance))
        val center = SurfaceRaycast.hit(rayAt(0.0), toCenter, eyeDistance, radiusM)!!.distanceM
        val edge = SurfaceRaycast.hit(rayAt(theta * (1.0 - 1e-9)), toCenter, eyeDistance, radiusM)!!.distanceM
        // 理论：√(d² − R²) ≈ 112.9 km（1 km 高看地球的边缘距离）
        assertTrue("中心 ${center / 1000} km 到边缘 ${edge / 1000} km 的差应大于 100 km", edge - center > 100_000.0)
        // 容差 1%：擦到地平线时距离对 ψ 的导数发散（t ∝ √(θ−ψ)），最后一次舍入就能带来百米级偏差
        val expectedEdge = sqrt(eyeDistance * eyeDistance - radiusM * radiusM)
        assertEquals(expectedEdge, edge, expectedEdge * 0.01)
    }
}
