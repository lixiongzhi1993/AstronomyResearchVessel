package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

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

    /** 太阳真实角半角（1 AU，`asin(696 000 km / 149 597 871 km)`）。 */
    private val sunHalfAngleAtOneAu = 0.2665f

    /** 色温取太阳。 */
    private val sunKelvin = 5778f

    @Test
    fun `太阳在一天文单位处是一个放大的圆盘`() {
        val glare = StarGlareModel.glareOf(sunHalfAngleAtOneAu, sunKelvin)
        assertNotNull("1 AU 处必须有眩光", glare)
        val expectedHalfAngle =
            sqrt(sunHalfAngleAtOneAu * sunHalfAngleAtOneAu + StarGlareModel.GLARE_FLOOR_HALF_ANGLE_DEG * StarGlareModel.GLARE_FLOOR_HALF_ANGLE_DEG)
        assertEquals("半角 = √(θ² + G²)", expectedHalfAngle, glare!!.halfAngleDegrees, 1e-3f)
        assertTrue(
            "眩光必须比恒星本体大（本体 ${sunHalfAngleAtOneAu}°，眩光 ${glare.halfAngleDegrees}°）",
            glare.halfAngleDegrees > sunHalfAngleAtOneAu * 2f,
        )
        val brightness = (glare.red + glare.green + glare.blue) / 3f
        assertTrue("亮度必须在 0.8–1.0 之间（实际 $brightness）", brightness in 0.8f..1f)
    }

    @Test
    fun `总光通量守恒 越近越大越暗`() {
        // 从 1 AU 一路贴近到 0.2 AU：θ 反比增大，亮度必须按 1/Θ² 掉
        // （0.2 AU 处 θ = 1.33°，已经进入交接淡出带，只验单调不验守恒）
        val distancesAu = listOf(1.0, 0.5, 0.3, 0.2)
        val glares = distancesAu.map { distance ->
            val halfAngle = (sunHalfAngleAtOneAu / distance).toFloat()
            StarGlareModel.glareOf(halfAngle, sunKelvin)
        }
        val fluxes = glares.map { glare ->
            val brightness = ((glare!!.red + glare.green + glare.blue) / 3f).toDouble()
            brightness * glare.halfAngleDegrees * glare.halfAngleDegrees
        }
        // 0.3 AU（θ = 0.89°，还没进交接淡出）以前必须严格守恒
        fluxes.take(3).zipWithNext().forEach { (previous, next) ->
            assertEquals("光通量必须守恒（$previous vs $next）", previous, next, previous * 0.02)
        }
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
    fun `眩光在交接带里淡到 0，而不是 2 度就断`() {
        // 2026-11-26 负责人反馈：恒星越大、外晕越突然消失（旧实现在 2° 一刀切）。
        // 现在交接带到 HANDOFF_HALF_ANGLE_DEG（6°）才归零，2° 仍在画。
        val atSphereHandoff = StarGlareModel.glareOf(2.0f, sunKelvin)
        assertNotNull("2° = 3D 恒星球接手，但眩光必须继续存在（只是更淡）", atSphereHandoff)
        assertNotNull("4° 仍在外晕里（很淡）", StarGlareModel.glareOf(4.0f, sunKelvin))
        assertNull(
            "6° = 交接角，眩光必须归零",
            StarGlareModel.glareOf(StarGlareModel.HANDOFF_HALF_ANGLE_DEG, sunKelvin),
        )
        assertNull("更大当然也不画", StarGlareModel.glareOf(7.0f, sunKelvin))
        // 交接必须是"淡到 0"，不是"突然关掉"
        val brightnessAtOneDegree = StarGlareModel.glareOf(1.0f, sunKelvin)!!.let { (it.red + it.green + it.blue) / 3f }
        val brightnessAtFourDegrees = StarGlareModel.glareOf(4.0f, sunKelvin)!!.let { (it.red + it.green + it.blue) / 3f }
        assertTrue(
            "4° 的亮度 $brightnessAtFourDegrees 必须远小于 1° 的 $brightnessAtOneDegree",
            brightnessAtFourDegrees < brightnessAtOneDegree * 0.2f,
        )
        // 交接带必须整体落在 3D 球已经出现的区间内：不能早于 2° 就开始压暗
        assertTrue(
            "交接带起点必须 ≥ 2°（换球之前不能压暗）",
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
