package com.spacetraveler.universe

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.star.StarExposure
import com.spacetraveler.universe.adapter.centralGlareIntensityAt
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 恒星眩光 / 视觉适应模型（`StarGlareModel`）。
 *
 * 锁四件事，每一条都对应一种"看着就不对"的画面：
 *
 * | 判据 | 不对时的现象 |
 * | --- | --- |
 * | 光通量守恒（`亮度 × 半角²` 恒定） | 靠近时恒星糊满视野还刺眼，或突然变成一个点 |
 * | 越近越暗、越大（单调） | 光源忽大忽小、忽明忽暗 |
 * | 交接到 3D 球时归零 | 换球那一帧闪一下 |
 * | 色温决定颜色 | 蓝超巨星画成黄色 |
 */
class StarGlareModelTest {

    @Test
    fun `正视时亮核半亮角与显示半角一致且外晕同心`() {
        val star = Vec3.FORWARD
        val glare = requireNotNull(StarGlareModel.glareOf(0.0027f, 5772f))
        val profile = StarGlareOptics.profile(star, star, glare.halfAngleDegrees)
        val radius = kotlin.math.tan(Math.toRadians(glare.halfAngleDegrees.toDouble()))
        assertEquals(0.5f, centralGlareIntensityAt((radius / profile.coreHalfSize).toFloat(), 0f), 0.01f)
        assertEquals(profile.scatterHalfWidth, profile.scatterHalfLength, 0.000001f)
        assertEquals(0f, profile.scatterOffset.length(), 0.000001f)
        assertEquals(1f, profile.coreGain, 0.00001f)
        // 亮度不能只集中在一个白点。离星心约 0.5° 时仍有可见的宽晕。
        val radiusInHalo = kotlin.math.tan(Math.toRadians(0.5)).toFloat() / profile.scatterHalfLength
        val halo = centralGlareIntensityAt(radiusInHalo, 0f) * profile.scatterGain
        assertTrue(halo in 0.50f..0.62f)
        assertTrue(profile.scatterGain < 0.70f)
    }

    @Test
    fun `船不动只转头时主星亮度连续变化且仅散射层沿视线延伸`() {
        val star = Vec3.FORWARD
        val profiles = (0..70).map { degrees ->
            val gaze = FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(degrees.toDouble()).toFloat()).rotate(star)
            StarGlareOptics.profile(star, gaze, 0.15f).also { profile ->
                assertEquals(0f, Vec3.dot(star, profile.scatterOffset), 1e-6f)
                if (degrees > 0) assertTrue(Vec3.dot(gaze, profile.scatterOffset) > 0f)
            }
        }
        for ((a, b) in profiles.zipWithNext()) {
            assertTrue(b.coreGain < a.coreGain && b.scatterGain < a.scatterGain)
            assertEquals(a.coreHalfSize, b.coreHalfSize, 1e-6f)
            assertTrue(b.scatterHalfLength > a.scatterHalfLength && b.scatterHalfWidth < a.scatterHalfWidth)
            assertTrue(a.coreGain - b.coreGain < 0.03f)
        }
        assertTrue(profiles[35].scatterGain < profiles[0].scatterGain * 0.55f)
    }

    @Test
    fun `左右和上下扫过星心时外晕连续反向且没有固定方位`() {
        for (star in listOf(Vec3.FORWARD, Vec3.UP, Vec3.RIGHT)) {
            for (axis in listOf(Vec3.UP, Vec3.RIGHT, Vec3.FORWARD)) {
                if (axis == star) continue
                for (step in listOf(0.00001f, 0.2f, 0.5f)) {
                    val a = StarGlareOptics.profile(star, (star + axis * step).normalized(), 0.15f)
                    val b = StarGlareOptics.profile(star, (star - axis * step).normalized(), 0.15f)
                    assertTrue(Vec3.dot(a.scatterOffset, axis) > 0f)
                    assertEquals(0f, (a.scatterOffset + b.scatterOffset).length(), 1e-7f)
                    assertEquals(a.scatterGain, b.scatterGain, 1e-6f)
                    assertTrue(a.scatterOffset.length() <= step * 0.035f)
                }
            }
        }
    }

    @Test
    fun `近景正视亮度上升但保留距离曝光且转头主要改变外晕`() {
        val center = StarGlareOptics.alignment(Vec3.FORWARD, Vec3.FORWARD)
        val side = StarGlareOptics.alignment(Vec3.FORWARD, Vec3.RIGHT)
        assertEquals(side, StarGlareOptics.alignment(Vec3.FORWARD, -Vec3.FORWARD), 0f)
        val near = StarExposure.surfaceGain(14f)
        val brighter = StarGlareOptics.discGain(near, center)
        assertTrue(brighter > StarGlareOptics.discGain(near, side))
        assertTrue(brighter < StarGlareOptics.discGain(StarExposure.surfaceGain(4f), center))
        assertTrue(StarGlareOptics.coronaGain(center) - StarGlareOptics.coronaGain(side) > 0.4f)
    }

    /** 太阳真实角半角（1 AU，`asin(696 000 km / 149 597 871 km)`）。 */
    private val sunHalfAngleAtOneAu = 0.2665f

    /** 色温取太阳。 */
    private val sunKelvin = 5778f

    @Test
    fun `太阳在一天文单位处画的就是物理角径`() {
        val glare = StarGlareModel.glareOf(sunHalfAngleAtOneAu, sunKelvin)
        assertNotNull("1 AU 处必须有眩光", glare)
        // V7（BUG-0168）：圆面半角 = 本体物理半角，不再 √(θ² + G²) 放大成 0.843°
        assertEquals(
            "圆面半角必须恒等于本体物理半角 ${sunHalfAngleAtOneAu}°",
            sunHalfAngleAtOneAu,
            glare!!.halfAngleDegrees,
            1e-4f,
        )
        // 亮度按面积反比：G = 0.15°，(0.15/0.2665)² ≈ 0.317（光通量 L·Θ² = G² 守恒）
        val unity = StarGlareModel.GLARE_UNITY_HALF_ANGLE_DEG
        val (sunRed, sunGreen, sunBlue) = kelvinToRgb(sunKelvin)
        val tintMean = (sunRed + sunGreen + sunBlue) / 3f
        val expectedBrightness = tintMean * (unity / sunHalfAngleAtOneAu) * (unity / sunHalfAngleAtOneAu)
        val brightness = (glare.red + glare.green + glare.blue) / 3f
        assertEquals("1 AU 亮度必须 = 光色均值 × (G/θ)²", expectedBrightness, brightness, 2e-3f)
        assertTrue("亮度必须在 0.25–0.35 之间（实际 $brightness）", brightness in 0.25f..0.35f)
    }

    @Test
    fun `眩光角径恒等于恒星显示角径 不会画出第二个盘`() {
        // 旧实现会让眩光比本体大（1 AU 处 0.843° vs 0.267°），用户看到"两个太阳"。
        // 现在不论远近，眩光层与本体 impersonator 共用同一个半角。
        listOf(0.02f, 0.05f, 0.15f, 0.2665f, 0.6f, 1.2f).forEach { theta ->
            val glare = StarGlareModel.glareOf(theta, sunKelvin)
            assertNotNull("θ=${theta}° 应当还有眩光", glare)
            assertEquals(
                "θ=${theta}° 的眩光半角必须 = max(θ, G)",
                maxOf(theta, StarGlareModel.GLARE_UNITY_HALF_ANGLE_DEG),
                glare!!.halfAngleDegrees,
                1e-5f,
            )
        }
    }

    @Test
    fun `总光通量守恒 越近越大越暗`() {
        // 从 2 AU 一路贴近到 0.3 AU：θ 反比增大，亮度必须按 1/Θ² 掉
        // （2 AU 处 θ = 0.133° 已吃显示下限，所以第一个点的 Θ 也是 0.15°）
        val distancesAu = listOf(2.0, 1.0, 0.5, 0.3)
        val glares = distancesAu.map { distance ->
            val halfAngle = (sunHalfAngleAtOneAu / distance).toFloat()
            StarGlareModel.glareOf(halfAngle, sunKelvin)
        }
        val unity = StarGlareModel.GLARE_UNITY_HALF_ANGLE_DEG
        val fluxes = glares.map { glare ->
            val brightness = ((glare!!.red + glare.green + glare.blue) / 3f).toDouble()
            brightness * glare.halfAngleDegrees * glare.halfAngleDegrees
        }
        // 所有距离上 L·Θ² 必须相同（只验相对守恒，颜色归一化因子不影响这个比值）
        fluxes.zipWithNext().forEach { (previous, next) ->
            assertEquals("光通量必须守恒（$previous vs $next）", previous, next, previous * 0.02)
        }
        assertTrue(
            "光通量必须围绕 G²（${unity * unity}）而不是任意值",
            fluxes.all { kotlin.math.abs(it - unity * unity) < unity * unity * 0.2 },
        )
        // distancesAu 是**由远到近**，所以每对里 first 更远、second 更近
        glares.zipWithNext().forEach { (farther, closer) ->
            assertTrue(
                "越近半角越大（${farther!!.halfAngleDegrees}° vs ${closer!!.halfAngleDegrees}°）",
                closer.halfAngleDegrees > farther.halfAngleDegrees,
            )
            val closerBrightness = (closer.red + closer.green + closer.blue) / 3f
            val fartherBrightness = (farther.red + farther.green + farther.blue) / 3f
            assertTrue(
                "越近越暗（$closerBrightness vs $fartherBrightness）",
                closerBrightness < fartherBrightness,
            )
        }
    }

    @Test
    fun `眩光按面积反比变暗 到 1 5 度就不值得画`() {
        // V7 之后"外晕突然消失"这条（2026-11-26 负责人反馈）不再由 2° 一刀切控制：
        // 亮度 ∝ 1/θ²，1% 可见阈值落在 θ = G/√0.01 = 1.5°。
        val boundary = StarGlareModel.GLARE_UNITY_HALF_ANGLE_DEG / sqrt(StarGlareModel.HIDE_BELOW_BRIGHTNESS)
        assertEquals("可见阈值必须与 G 和 1% 自洽（≈1.5°）", 1.5f, boundary, 0.01f)
        assertNotNull("1.4° 的加法光还有 1.15%（> 1%）", StarGlareModel.glareOf(1.4f, sunKelvin))
        assertNull("1.6° 只剩 0.88%，低于 1% 阈值", StarGlareModel.glareOf(1.6f, sunKelvin))
        assertNull("2°（3D 恒星球接手）当然不画", StarGlareModel.glareOf(2.0f, sunKelvin))
        assertNull(
            "交接角 6° 必须归零",
            StarGlareModel.glareOf(StarGlareModel.HANDOFF_HALF_ANGLE_DEG, sunKelvin),
        )
        assertNull("更大当然也不画", StarGlareModel.glareOf(7.0f, sunKelvin))
        // 交接带必须整体落在 3D 球已出现的区间内（不能早于 2° 就开始压暗）
        assertTrue(
            "交接带起点必须 ≥ 2°",
            StarGlareModel.HANDOFF_START_FRACTION * StarGlareModel.HANDOFF_HALF_ANGLE_DEG >= 2f,
        )
    }

    @Test
    fun `按天体顶点色算的眩光与按色温算的一致量级`() {
        // 两条入口共用同一套亮度模型：颜色来自窗外那一帧（避免第二个颜色源）
        val (r, g, b) = kelvinToRgb(sunKelvin)
        val byColor = StarGlareModel.glareOfBody(sunHalfAngleAtOneAu, r, g, b)!!
        val byKelvin = StarGlareModel.glareOf(sunHalfAngleAtOneAu, sunKelvin)!!
        assertEquals(byKelvin.halfAngleDegrees, byColor.halfAngleDegrees, 1e-4f)
        assertEquals(byKelvin.red, byColor.red, 1e-4f)
        assertEquals(byKelvin.green, byColor.green, 1e-4f)
        assertEquals(byKelvin.blue, byColor.blue, 1e-4f)
        // 非法颜色不许算出 NaN
        assertNull(
            "NaN 颜色返回 null（宁可没有光斑，也不要把天球涂黑）",
            StarGlareModel.glareOfBody(sunHalfAngleAtOneAu, Float.NaN, 1f, 1f),
        )
    }

    @Test
    fun `色温越高越蓝`() {
        val cool = StarGlareModel.glareOf(sunHalfAngleAtOneAu, 3200f)!!
        val hot = StarGlareModel.glareOf(sunHalfAngleAtOneAu, 12000f)!!
        assertTrue(
            "12 000 K 的 B/R 必须高于 3 200 K（${hot.blue / hot.red} vs ${cool.blue / cool.red}）",
            hot.blue / hot.red > cool.blue / cool.red,
        )
    }

    @Test
    fun `退化输入返回 null`() {
        assertNull("角径 0（船在恒星中心）不画", StarGlareModel.glareOf(0f, sunKelvin))
        assertNull("负角径不画", StarGlareModel.glareOf(-1f, sunKelvin))
        assertNotNull("色温非法时退回太阳色，不能返回 null", StarGlareModel.glareOf(sunHalfAngleAtOneAu, 0f))
    }
}
