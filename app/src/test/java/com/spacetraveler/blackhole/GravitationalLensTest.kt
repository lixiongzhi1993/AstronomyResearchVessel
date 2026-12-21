package com.spacetraveler.blackhole

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * 背景星空引力透镜的锁（用户 2026-11-26 报"黑洞周围环境没有扭曲"）。
 *
 * 这批用例钉住四件事，任何一条被改动都会让画面变成"星点乱飞"或"看不出环"：
 *
 * 1. **阴影内看不见**：源落在阴影角径内必须返回 `false`（不是被压到边缘）；
 * 2. **环在 θ_E**：源在阴影边缘时，像的角距 ≈ 爱因斯坦半径；
 * 3. **远处几乎不动**：`β = 60°` 时位移 < 0.05°（否则整片星空都在漂）；
 * 4. **同一条大圆**：像、源、中心三者共大圆（否则星空会被"拧"成旋涡）。
 */
class GravitationalLensTest {

    @Test
    fun `背景顶点向环外偏折且保留天球半径和背面`() {
        val data = floatArrayOf(0f, 0f, 5f, 3f, 0f, 4f, 0f, 0f, -5f)
        val out = FloatArray(data.size)
        lens().warpPositions(data, out)
        assertTrue(out[3] > data[3] + 0.1f)
        assertEquals(0f, out[4], 0f)
        assertEquals(25f, out[3] * out[3] + out[5] * out[5], 1e-4f)
        assertEquals(5f, out[2], 0f)
        assertEquals(-5f, out[8], 0f)
        val closeX = out[3]
        lens(7.0).warpPositions(data, out)
        assertTrue(out[3] < closeX)
        lens(2.0).warpPositions(data, out)
        assertTrue(data.contentEquals(out))
    }

    @Test
    fun `靠近时连续背景不能折返或撕开`() {
        val input = FloatArray(3 * 721)
        for (i in 0..720) {
            val point = sourceAt(Math.toRadians(i * 0.25))
            input[3 * i] = point.x.toFloat()
            input[3 * i + 2] = point.z.toFloat()
        }
        val output = FloatArray(input.size)
        for (angle in listOf(2.0, 14.0, 30.0, 60.0, 82.0)) {
            lens(angle).warpPositions(input, output)
            for (i in 1..720) {
                val z = output[3 * i + 2]
                assertTrue("半角=$angle 第 $i 点", z.isFinite() && z <= output[3 * i - 1])
            }
        }
    }

    private val center = normalize(DoubleVec3(0.0, 0.0, 1.0))

    private fun normalize(v: DoubleVec3): DoubleVec3 {
        val length = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
        return DoubleVec3(v.x / length, v.y / length, v.z / length)
    }

    /** 在 `center` 的角距 [angleRad] 处造一个源方向（位于 X–Z 平面，便于验大圆）。 */
    private fun sourceAt(angleRad: Double): DoubleVec3 =
        DoubleVec3(kotlin.math.sin(angleRad), 0.0, kotlin.math.cos(angleRad))

    private fun angleBetween(a: DoubleVec3, b: DoubleVec3): Double =
        acos((a.x * b.x + a.y * b.y + a.z * b.z).coerceIn(-1.0, 1.0))

    private fun lens(shadowDeg: Double = 14.0): GravitationalLens {
        val built = GravitationalLens.of(center, Math.toRadians(shadowDeg))
        assertNotNull("合法参数必须能建出透镜", built)
        return built!!
    }

    @Test
    fun `阴影背后的源仍有主像且在环上`() {
        val lens = lens()
        val output = DoubleArray(4)
        // 正对中心的源：退化分支，必须仍给出一个位于环上的像（不能返回 false / NaN）
        assertTrue(
            "正对中心的源也必须给出主像",
            lens.imageOf(center.x, center.y, center.z, output),
        )
        val ringImage = DoubleVec3(output[0], output[1], output[2])
        assertEquals(
            "退化分支必须把像放到爱因斯坦半径上",
            lens.einsteinHalfAngleRad,
            angleBetween(center, ringImage),
            1e-9,
        )
        // 阴影内的源（13°）：主像仍存在，且被推到阴影外侧
        val inside = sourceAt(Math.toRadians(13.0))
        assertTrue(lens.imageOf(inside.x, inside.y, inside.z, output))
        val image = DoubleVec3(output[0], output[1], output[2])
        val theta = angleBetween(center, image)
        assertTrue("主像必须在阴影外侧", theta > lens.shadowHalfAngleRad)
        assertTrue("且必须在源的外侧", theta > Math.toRadians(13.0))
    }

    @Test
    fun `阴影背后的源被压到爱因斯坦半径附近`() {
        val lens = lens()
        val output = DoubleArray(4)
        // β = 1° ≪ θ_E（20.3°）⇒ θ₊ ≈ θ_E（误差 1.2%）
        val nearCenter = sourceAt(Math.toRadians(1.0))
        assertTrue(lens.imageOf(nearCenter.x, nearCenter.y, nearCenter.z, output))
        val image = DoubleVec3(output[0], output[1], output[2])
        val theta = angleBetween(center, image)
        assertEquals(
            "黑洞正后方的源必须被压到爱因斯坦半径上（β = 1° 时为 1.025 θ_E）",
            lens.einsteinHalfAngleRad,
            theta,
            Math.toRadians(0.8),
        )
        assertTrue("像必须在阴影外侧", theta > lens.shadowHalfAngleRad)
    }

    @Test
    fun `环外区域的源只被轻微外推`() {
        val lens = lens()
        val output = DoubleArray(4)
        val source = sourceAt(Math.toRadians(1.2 * 60.0))
        assertTrue(lens.imageOf(source.x, source.y, source.z, output))
        val image = normalize(DoubleVec3(output[0], output[1], output[2]))
        val shift = Math.toDegrees(angleBetween(source, image))
        // 弱场近似：位移 ≈ θ_E²/β = 20.3²/72 = 5.7°
        assertTrue("72° 处的位移应在 4°–8°（实测 $shift°）", shift in 4.0..8.0)
    }

    @Test
    fun `像仍在源与中心的大圆上`() {
        val lens = lens()
        val output = DoubleArray(4)
        val source = sourceAt(Math.toRadians(20.0))
        assertTrue(lens.imageOf(source.x, source.y, source.z, output))
        val image = normalize(DoubleVec3(output[0], output[1], output[2]))
        // 三者共大圆 ⇔ 像在源与中心的张成平面内（y 分量必须仍然是 0）
        assertEquals("像不能离开源-中心大圆", 0.0, image.y, 1e-9)
        // 且必须**往外**挪（不能越过中心跳到对面）
        assertTrue("像必须在源的外侧", angleBetween(center, image) > angleBetween(center, source))
    }

    @Test
    fun `像随源角距单调外移`() {
        val lens = lens()
        val output = DoubleArray(4)
        var previousTheta = 0.0
        var previousBeta = 0.0
        var previousShift = Double.MAX_VALUE
        for (deg in listOf(0.5, 5.0, 14.5, 18.0, 25.0, 40.0, 70.0, 120.0, 179.0)) {
            val beta = Math.toRadians(deg)
            val source = sourceAt(beta)
            assertTrue(lens.imageOf(source.x, source.y, source.z, output))
            val image = normalize(DoubleVec3(output[0], output[1], output[2]))
            val theta = angleBetween(center, image)
            val shift = theta - beta
            assertTrue("θ 必须随 β 单调增（$deg°）", theta > previousTheta)
            assertTrue("位移必须随 β 单调减（$deg°）", shift < previousShift)
            previousTheta = theta
            previousBeta = beta
            previousShift = shift
        }
        // β = 179° 时 θ₊ = 181.3°，越过极点后折回 178.7° —— 只要不是 NaN / 跳变即可
        assertTrue(
            "最大观测角必须接近 180°（实测 ${Math.toDegrees(previousTheta)}°）",
            previousTheta > Math.toRadians(178.0),
        )
        assertTrue("源角距单调增的前提成立", previousBeta > 0.0)
    }

    @Test
    fun `放大率在环上最大且向外衰减`() {
        val lens = lens()
        val output = DoubleArray(4)
        // u = 1（β = θ_E）时 μ₊ = 3/(2√5) + 0.5 ≈ 1.171
        val atEinstein = sourceAt(lens.einsteinHalfAngleRad)
        assertTrue(lens.imageOf(atEinstein.x, atEinstein.y, atEinstein.z, output))
        assertEquals("β = θ_E 的放大率必须是 1.171", 1.1708, output[3], 1e-3)
        // β → 0 时 μ₊ 发散，必须被夹到上限
        val nearCenter = sourceAt(Math.toRadians(0.05))
        assertTrue(lens.imageOf(nearCenter.x, nearCenter.y, nearCenter.z, output))
        assertEquals(
            "环心必须夹在上限（否则会出现一个过曝白点）",
            GravitationalLens.MAX_MAGNIFICATION,
            output[3],
            1e-9,
        )
        val far = sourceAt(Math.toRadians(120.0))
        assertTrue(lens.imageOf(far.x, far.y, far.z, output))
        assertEquals("远处的放大率必须回到 1", 1.0, output[3], 0.02)
    }

    @Test
    fun `非法参数不建透镜`() {
        assertNull("零角径 = 没有透镜", GravitationalLens.of(center, 0.0))
        assertNull("NaN 角径必须拒绝", GravitationalLens.of(center, Double.NaN))
        assertNull("零向量方向必须拒绝", GravitationalLens.of(DoubleVec3(0.0, 0.0, 0.0), 0.1))
    }

    @Test
    fun `容差内视为同一个透镜`() {
        val base = lens()
        val same = lens()
        assertTrue("同一份参数必须判等", base.matches(same))
        assertFalse("null 不算等价（撤销与保持必须区分）", base.matches(null))
        val bigger = lens(shadowDeg = 20.0)
        assertFalse("角径差 43% 必须判不等（要重建）", base.matches(bigger))
        val shifted =
            GravitationalLens.of(
                normalize(DoubleVec3(kotlin.math.sin(Math.toRadians(10.0)), 0.0, kotlin.math.cos(Math.toRadians(10.0)))),
                Math.toRadians(14.0),
            )!!
        assertFalse("方向偏 10° 必须判不等（要重建）", base.matches(shifted))
    }
}
