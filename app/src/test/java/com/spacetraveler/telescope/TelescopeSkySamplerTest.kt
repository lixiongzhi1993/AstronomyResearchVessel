package com.spacetraveler.telescope

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.CatalogStar
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import kotlin.math.abs
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/**
 * [TelescopeSkySampler] 的回归锁。
 *
 * 这里断言的每一条都是**可复算的几何 / 光学判据**，不是"看起来对"：
 * 位置来自 `tan θ / tan(F/2)`，角径来自 `物理半角 × 倍率`，
 * 星等阈值来自 `m_lim = 6.5 + 5·log10(M)`。
 */
class TelescopeSkySamplerTest {

    /** 赤经 6h、赤纬 0° 对应天球方向 `(0, 0, −1)`（`celestialUnitDirection` 的约定）。 */
    private fun starAtCenter(magnitude: Float = 2.0f, colorIndex: Float = 0.65f) =
        CatalogStar(
            rightAscensionHours = 6f,
            declinationDegrees = 0f,
            magnitude = magnitude,
            colorIndex = colorIndex,
        )

    /** 在给定赤纬上的星：赤经 6h、赤纬 `dec` ⇒ 方向 `(0, sin dec, −cos dec)`。 */
    private fun starAtDeclination(decDegrees: Float, magnitude: Float = 2.0f) =
        CatalogStar(
            rightAscensionHours = 6f,
            declinationDegrees = decDegrees,
            magnitude = magnitude,
            colorIndex = 0.65f,
        )

    private fun bodyAtCenter(halfAngleDegrees: Float, physical: Float = halfAngleDegrees, bodyId: String? = null) =
        SkyBody(
            direction = Vec3(0f, 0f, -1f),
            halfAngleDegrees = halfAngleDegrees,
            red = 0.9f,
            green = 0.8f,
            blue = 0.6f,
            kind = SkyBodyKind.STAR,
            label = "测试恒星",
            bodyId = bodyId,
            physicalHalfAngleDegrees = physical,
        )

    @Test
    fun 正对轴线的恒星落在像面中心() {
        val observation = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 30.0, apertureDistanceM = 0.7)
        val frame = TelescopeSkySampler.sample(observation, listOf(starAtCenter()), emptyList())

        assertEquals(1, frame.starCount)
        assertEquals(1, frame.spots.size)
        val spot = frame.spots.first()
        assertTrue("x 应为 0，实际 ${spot.x}", abs(spot.x) < 1e-9)
        assertTrue("y 应为 0，实际 ${spot.y}", abs(spot.y) < 1e-9)
        assertNull(frame.fullFrame)
    }

    @Test
    fun 偏离轴线的恒星按切平面正切投影摆位() {
        val observation = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 30.0, apertureDistanceM = 0.7)
        val frame = TelescopeSkySampler.sample(observation, listOf(starAtDeclination(5f)), emptyList())

        val spot = frame.spots.single()
        // 期望：tan(5°) / tan(15°) ≈ 0.3222；上方（+y）
        val expected = Math.tan(Math.toRadians(5.0)) / Math.tan(Math.toRadians(15.0))
        assertTrue("y 期望 $expected，实际 ${spot.y}", abs(spot.y - expected) < 1e-6)
        assertTrue(abs(spot.x) < 1e-9)
    }

    @Test
    fun 视场外的恒星不入画() {
        val observation = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 10.0, apertureDistanceM = 0.7)
        val frame = TelescopeSkySampler.sample(observation, listOf(starAtDeclination(20f)), emptyList())

        assertEquals(0, frame.starCount)
        assertTrue(frame.spots.isEmpty())
    }

    @Test
    fun 放大后可见极限星等提高_暗星才入画() {
        // 0.2° off axis：30° 档在圈内，0.1° 档也在圈内（0.05° 半角）—— 但 0.2 > 0.05，
        // 所以用一个 0.02° 的偏移，保证两档都在视场内。
        val nearAxis = starAtDeclination(0.02f, magnitude = 9.5f)
        val wide = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 30.0, apertureDistanceM = 0.7)
        val zoomed = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 0.1, apertureDistanceM = 0.7)

        assertEquals(0, TelescopeSkySampler.sample(wide, listOf(nearAxis), emptyList()).starCount)
        assertEquals(1, TelescopeSkySampler.sample(zoomed, listOf(nearAxis), emptyList()).starCount)
    }

    @Test
    fun 衍射极限档星点半径按一除以视场增长() {
        val wide = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 3.0, apertureDistanceM = 0.7)
        val narrow = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 0.01, apertureDistanceM = 0.7)

        val wideRadius = TelescopeSkySampler.spotRadiusNormalized(wide)
        val narrowRadius = TelescopeSkySampler.spotRadiusNormalized(narrow)
        // 0.01° 档 R_px = 0.1036/0.01 = 10.36 px；30°/3° 档被最小可见半径夹住
        val minimum = TelescopeSkySampler.MIN_SPOT_RADIUS_PX
        assertTrue(abs(wideRadius - minimum / 256.0) < 1e-9)
        assertTrue(abs(narrowRadius - 10.36 / 256.0) < 1e-9)
        assertTrue(narrowRadius > wideRadius)
    }

    @Test
    fun 最小可见半径不能是亚像素() {
        // 2026-12-02 用户截图：0.9 px 的星点在目镜里整块纯黑。下限必须大于 1 px。
        assertTrue(TelescopeSkySampler.MIN_SPOT_RADIUS_PX > 1.0)
    }

    @Test
    fun 星等亮度过显示伽马后暗星仍然可见() {
        // 物理亮度（未过伽马）5–6.5 等低到加法混合下看不见
        assertTrue(TelescopeSkySampler.brightnessOf(6.5f) < 0.05)
        // 显示伽马把暗星抬到读得出的区间，且仍保持"越暗越小"的单调关系
        assertTrue(TelescopeSkySampler.displayIntensityOf(6.5f) > 0.10)
        assertTrue(TelescopeSkySampler.displayIntensityOf(6.5f) < 0.30)
        assertTrue(TelescopeSkySampler.displayIntensityOf(0f) > TelescopeSkySampler.displayIntensityOf(6.5f))
        // 1 等 ≈ 1，不能溢出到 >1 的值（顶点色会饱和）
        listOf(-1f, 0f, 2f, 4f, 6.5f).forEach {
            val value = TelescopeSkySampler.displayIntensityOf(it)
            assertTrue("星等 $it 亮度越界：$value", value in 0.0..1.0)
        }
    }

    @Test
    fun 空放大段星点变淡() {
        val wide = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 30.0, apertureDistanceM = 0.7)
        val narrow = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 0.01, apertureDistanceM = 0.7)

        assertEquals(1.0, TelescopeSkySampler.spotIntensityScale(wide), 1e-9)
        // 下限 0.06 是显示下限（不是物理值）：再暗就看不出像面上有东西
        assertTrue(TelescopeSkySampler.spotIntensityScale(narrow) <= 0.06 + 1e-9)
    }

    @Test
    fun 天体角径按倍率放大且铺满时给整帧色() {
        // 物理半角 0.27° 的恒星（太阳量级）在 0.1° 档：半角 ×300 = 81° ≥ 视场半角 0.05° ⇒ 铺满
        val observation = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 0.1, apertureDistanceM = 0.7)
        val frame = TelescopeSkySampler.sample(observation, emptyList(), listOf(bodyAtCenter(0.6f, physical = 0.27f)))

        assertNotNull(frame.fullFrame)
        assertTrue(abs(frame.fullFrame!![0] - 0.9) < 1e-6)
        assertTrue("铺满时不再单画圆盘", frame.spots.isEmpty())
    }

    @Test
    fun 铺满视场的天体带上身份_准星才能瞄准与锁定它() {
        // 铺满时天体不进 spots，但准星 / 锁定都要能认出"画面里就是它"
        val observation = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 0.1, apertureDistanceM = 0.7)
        val body = bodyAtCenter(0.6f, physical = 0.27f, bodyId = "test/star")
        val frame = TelescopeSkySampler.sample(observation, emptyList(), listOf(body))

        val spot = frame.fullFrameSpot
        assertNotNull("铺满时必须留一份带身份的光点", spot)
        assertEquals("测试恒星", spot!!.label)
        assertEquals("test/star", spot.bodyId)
        assertEquals(0.0, spot.distanceFromCenter, 1e-9)
        assertTrue(spot.isBody)
    }

    @Test
    fun 天体在宽视场画成圆盘且半径按正切放大() {
        // 物理半角 5°，30° 档（M=1）⇒ 半径 tan5°/tan15° ≈ 0.322
        val observation = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 30.0, apertureDistanceM = 0.7)
        val frame = TelescopeSkySampler.sample(observation, emptyList(), listOf(bodyAtCenter(5f)))

        val spot = frame.spots.single()
        assertTrue(spot.isBody)
        val expected = Math.tan(Math.toRadians(5.0)) / Math.tan(Math.toRadians(15.0))
        assertTrue("半径期望 $expected，实际 ${spot.radius}", abs(spot.radius - expected) < 1e-6)
    }

    @Test
    fun 同样的输入得到同样的指纹_换档则指纹变化() {
        val stars = listOf(starAtCenter(), starAtDeclination(3f))
        val first = TelescopeSkySampler.sample(
            TelescopeObservation(com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), 30.0, 0.7),
            stars,
            emptyList(),
        )
        val second = TelescopeSkySampler.sample(
            TelescopeObservation(com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), 30.0, 0.7),
            stars,
            emptyList(),
        )
        val zoomed = TelescopeSkySampler.sample(
            TelescopeObservation(com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), 10.0, 0.7),
            stars,
            emptyList(),
        )

        assertEquals(first.signature, second.signature)
        assertTrue(first.signature != zoomed.signature)
    }

    @Test
    fun 星表为空时只有天体_不会抛异常() {
        val observation = TelescopeObservation(axis = com.spacetraveler.math.DoubleVec3(0.0, 0.0, -1.0), fieldDegrees = 30.0, apertureDistanceM = 0.7)
        val frame = TelescopeSkySampler.sample(observation, emptyList(), emptyList())

        assertEquals(0, frame.starCount)
        assertEquals(0, frame.bodyCount)
        assertTrue(frame.spots.isEmpty())
        assertNull(frame.fullFrame)
    }
}



