package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.smoothstep
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/**
 * GPU 窗面天空模型（`planetSurface.glsl` / `planetSurfaceLite.glsl` 的 `psSky` v2）的
 * **Kotlin 镜像**。
 *
 * ## 它解决什么（BUG-0137）
 *
 * v1 的 `psSky` 只有"有大气 = 恒亮天蓝 / 无大气 = 黑"两个分支，**没有视点高度项**：
 * 60 km（已在大气之上）与 0 m 抬头同色，窗内 56% 的像素是同一块 (203,218,236)、
 * 亮度 std 只有 0.5 —— 整片舷窗因此像一块浅色板。
 *
 * v2 把天空辐亮度挂到眼高处的大气密度 `exp(-h/H)` 与斜程 `1/cosθ` 上，
 * 60 km ⇒ 8.6e-4（近太空黑）、20 km ⇒ 0.095、地面 ⇒ 1。
 *
 * ## 算法来源（`algorithm-provenance.mdc`）
 *
 * | 部分 | 出处 | 许可 |
 * | --- | --- | --- |
 * | Rayleigh 相位 `3/(16π)(1+μ²)`、Mie 相位 Henyey–Greenstein | Nishita et al. 1993（公开文献，档 1） | — |
 * | 斜程 `H / max(cosθ, x)` 与 `βR/βM` 数量级 | [shff/opengl_sky](https://github.com/shff/opengl_sky)（CPU 侧 [AtmosphericSky] 同一来源） | MIT |
 *
 * ## 与着色器的关系
 *
 * 这里的每个常量都必须与两份 GLSL 的 `PS_SKY_*` **逐值相同**，
 * 由 `SurfaceSkyTest` 直接解析着色器源文件比对。**只改一侧，测试立刻红**。
 * 本类不做 I/O、不依赖平台 SDK，可在 JVM 上完整测。
 *
 * ## 输出域
 *
 * 写进 [out] 的是**显示域**（0–1，已做过 `1−exp(−L)` 曝光），与着色器 `colorOut`
 * 同一口径；调用方不要再做一次色调映射。
 */
object SurfaceSky {

    /**
     * 大气标高（米）：密度每上升 8.5 km 衰减到 1/e。
     *
     * 取地球值。这条决定"多高算太空"：60 km ⇒ 8.6e-4（0.09% 的地面天空亮度），
     * 与"60 km 已在大气之上、抬头应是黑的"这一事实一致。
     */
    const val SCALE_HEIGHT_M: Double = 8500.0

    /**
     * 斜程下限（天顶余弦）：`1/0.03 ≈ 33` 倍垂直柱，≈ 真实地平线的空气质量。
     *
     * 不封顶会让平视（`cosθ → 0`）算出无穷光学厚度，地平线整条烧成纯白。
     */
    const val MIN_COS: Double = 0.03

    /**
     * 海平面**垂直**光学厚度（βR × H），逐通道 R/G/B。
     *
     * 蓝是红的 5.7 倍 ⇒ 长斜程下蓝先被散射掉，地平线自然发白、天顶保持深蓝。
     * 这是"一块平板"与"一片天空"的分界，**不要为了调色把它拉平**。
     */
    val TAU_RAYLEIGH: DoubleArray = doubleArrayOf(0.049, 0.115, 0.281)

    /** 海平面垂直光学厚度（Mie，标量）：悬浮尘 / 气溶胶。 */
    const val TAU_MIE: Double = 0.040

    /** Mie 相位各向异性（Henyey–Greenstein）：0.76 给出约 15° 的日晕。 */
    const val MIE_G: Double = 0.76

    /** Rayleigh 项标定：天顶 `(1−T) × 6` 量出显示色约 (0.35, 0.62, 0.89)。 */
    const val GAIN_RAYLEIGH: Double = 6.0

    /** Mie 项标定：已含 `1/(4π)` 相位归一化的倒数，正对太阳时压到近白。 */
    const val GAIN_MIE: Double = 15.0

    /** 尘霾色（`hazeColor` 端口）混进天空的比例：火星靠这一项从蓝变奶油色。 */
    const val HAZE_MIX: Double = 0.45

    /** 夜间天空底：不许纯黑，否则"入夜瞬间"窗面会像断片一样掉一档。 */
    const val NIGHT_FLOOR: Double = 0.012

    /** 太阳路径消光对天空的染色权重：1 = 整片天随落日变橙（过火）。 */
    const val SUN_TINT_MIX: Double = 0.85

    /** 太阳盘核心亮度（显示域之前）：6.0 与 v1 一致，肉眼即"一个小白点"。 */
    const val SUN_DISC_GAIN: Double = 6.0

    /** 太阳盘边缘的角余弦范围：`smoothstep(0.9990, 0.9997, μ)` ≈ 0.27° 的角半径。 */
    const val SUN_DISC_INNER_COS: Double = 0.9990

    /** 太阳盘外缘角余弦（与 [SUN_DISC_INNER_COS] 一起给出软边）。 */
    const val SUN_DISC_OUTER_COS: Double = 0.9997

    /** 无大气天体的天空色（与 GLSL 的 `vec3(0.02, 0.02, 0.03)` 同值）。 */
    const val AIRLESS_RED: Float = 0.02f

    /** 无大气天体的天空色（绿）。 */
    const val AIRLESS_GREEN: Float = 0.02f

    /** 无大气天体的天空色（蓝）。 */
    const val AIRLESS_BLUE: Float = 0.03f

    /**
     * 眼高处相对海平面的大气密度。
     *
     * @param altitudeM 眼睛离地表高度（米，负数按 0 处理）
     * @return 0–1；60 km ⇒ 8.6e-4，20 km ⇒ 0.095，地面 ⇒ 1
     */
    fun densityAtAltitude(altitudeM: Double): Double =
        exp(-max(altitudeM, 0.0) / SCALE_HEIGHT_M)

    /**
     * 采样一片天空色（显示域，0–1）。
     *
     * @param rayUpness 单位视线在**当地天顶**方向上的分量（= GLSL 的 `rayBody.y`），−1–1
     * @param rayDotSun 单位视线与"指向太阳"的方向余弦（= GLSL 的 `dot(rayBody, sunDirBody)`），−1–1
     * @param sunUpness 指向太阳的方向在天顶上的分量（= GLSL 的 `sunDirBody.y`），−1–1
     * @param eyeAltitudeM 眼睛离地表高度（米）
     * @param hasAtmosphere false ⇒ 直接返回深空底色，不留太阳盘
     * @param hazeRed/Green/Blue 该天体气候档的白昼天空色（线性光）：只用来偏色，不改亮度
     * @param out 写入处（显示域 0–1）
     */
    fun sampleInto(
        rayUpness: Double,
        rayDotSun: Double,
        sunUpness: Double,
        eyeAltitudeM: Double,
        hasAtmosphere: Boolean,
        hazeRed: Double,
        hazeGreen: Double,
        hazeBlue: Double,
        out: MutableLinearRgb,
    ) {
        if (!hasAtmosphere) {
            out.set(AIRLESS_RED, AIRLESS_GREEN, AIRLESS_BLUE)
            return
        }

        val density = densityAtAltitude(eyeAltitudeM)
        // 斜程：垂直柱 / cosθ；平视封顶 33 倍（`up` 夹到 0 ⇒ 平视也走地平线分支）。
        val up = rayUpness.coerceIn(0.0, 1.0)
        val column = density / max(up, MIN_COS)

        // 逐通道单次散射占比：长斜程下蓝先被散射掉。
        val rayleighIn = DoubleArray(3) { 1.0 - exp(-TAU_RAYLEIGH[it] * column) }
        val mieIn = 1.0 - exp(-TAU_MIE * column)

        val mu = rayDotSun.coerceIn(-1.0, 1.0)
        val phaseRayleigh = 1.0 + mu * mu
        val mieDenom = max(1.0 + MIE_G * MIE_G - 2.0 * MIE_G * mu, 1e-4)
        val phaseMie = (1.0 - MIE_G * MIE_G) / (4.0 * PI * mieDenom.pow(1.5))

        // 太阳自身路径的消光：落日只剩红通道 ⇒ 天空被染暖。
        val sunTransmit = DoubleArray(3) {
            exp(-TAU_RAYLEIGH[it] / max(sunUpness, MIN_COS))
        }
        // 昼夜：太阳落到地平线下 0.10 完全入夜（−0.10 → 0.08 是暮光带）。
        val day = smoothStep(-0.10, 0.08, sunUpness)

        // 尘霾色只改偏色不改亮度：先归一化到峰值 1。
        val hazePeak = max(hazeRed, max(hazeGreen, hazeBlue))
        val hazeSafe = if (hazePeak > 1e-3) hazePeak else 1e-3
        val hazeUnitR = hazeRed / hazeSafe
        val hazeUnitG = hazeGreen / hazeSafe
        val hazeUnitB = hazeBlue / hazeSafe

        val rayleighTint = doubleArrayOf(
            mix(1.0, hazeUnitR * 1.35, HAZE_MIX),
            mix(1.0, hazeUnitG * 1.35, HAZE_MIX),
            mix(1.0, hazeUnitB * 1.35, HAZE_MIX),
        )
        val mieTint = doubleArrayOf(
            mix(1.0, hazeUnitR * 1.15, HAZE_MIX),
            mix(1.0, hazeUnitG * 1.15, HAZE_MIX),
            mix(1.0, hazeUnitB * 1.15, HAZE_MIX),
        )

        val channel = DoubleArray(3) { index ->
            val rayleigh = GAIN_RAYLEIGH * rayleighIn[index] * phaseRayleigh * rayleighTint[index]
            val mie = GAIN_MIE * mieIn * phaseMie * mieTint[index]
            (rayleigh + mie) * mix(1.0, sunTransmit[index], SUN_TINT_MIX) * day
        }

        // 曝光：与 CPU 侧 AtmosphericSky 同为 1−exp(−L)。
        val sky = DoubleArray(3) { index ->
            val exposed = 1.0 - exp(-channel[index])
            max(exposed, NIGHT_FLOOR * (1.0 - day))
        }

        // 太阳盘：角半径 ≈0.27°，透过大气后按消光染色。
        val sunDisc = smoothStep(SUN_DISC_INNER_COS, SUN_DISC_OUTER_COS, mu) * day
        val discScale = sunDisc * SUN_DISC_GAIN
        out.red = (sky[0] + 1.00 * sunTransmit[0] * discScale).toFloat()
        out.green = (sky[1] + 0.95 * sunTransmit[1] * discScale).toFloat()
        out.blue = (sky[2] + 0.85 * sunTransmit[2] * discScale).toFloat()
    }

    /** 显示域的感知亮度（Rec. 709 权重）：测试用，判"这块天空有多亮"。 */
    fun luminance(red: Double, green: Double, blue: Double): Double =
        0.2126 * red + 0.7152 * green + 0.0722 * blue

    private fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    /** 与 GLSL `smoothstep` 同式。 */
    private fun smoothStep(edge0: Double, edge1: Double, x: Double): Double {
        if (edge0 == edge1) return if (x < edge0) 0.0 else 1.0
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }
}
