package com.spacetraveler.planet

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

/**
 * 太阳方向的光学厚度（"候选 A"）：**光斜着穿过大气时，短波先被吃掉多少**。
 *
 * ## 为什么需要这条
 *
 * 之前所有天空计算都用平面平行近似 `airMass = 1 / max(sin 仰角, 下限)`：
 * 分母一旦夹到下限（GLSL 侧 `PS_SKY_MIN_COS = 0.03`），斜程就不再随太阳下行而变长。
 * 后果是太阳压到 1°–3° 之后，"红通道继续被吃"的因果断了 —— 暮光停在"偏橙"，
 * 到不了"深红"。本对象把这条因果补回：**太阳越低，它走的气柱越长，逐通道衰减越狠**。
 *
 * ## 算法与出处（档 1：公开文献）
 *
 * - 空气质量（相对垂直柱）用 Kasten & Young 1989 的**闭合式**（F. Kasten, A. T. Young,
 *   *Revised optical air mass tables and approximation formula*, Applied Optics 28(22), 1989）：
 *   `m(θ) = 1 / (cos θ + 0.50572·(96.07995° − θ)^(−1.6364))`，θ = 天顶角。
 *   选闭合式而不是数值积分，是为了 **Kotlin 与 GLSL 逐值同源**（`planetSurface.glsl`
 *   里有一份同样的三行），不必维护两个积分器，也不会出现"CPU 与着色器算得不一样"。
 * - 消光律 `T(λ) = exp(−τ(λ)·m)`：Beer–Lambert，τ 取 [AtmosphereProfile] 的海平面垂直厚度。
 *
 * ## 拟合的是地球大气（重要限制）
 *
 * Kasten–Young 的系数里已经含了地球的标高与半径。火星（H≈11 km）、金星（H≈15 km）
 * 的斜程曲线形状与地球不同，本项目沿用同一几何，只换 τ —— 这是**已知简化**，
 * 影响的是"低太阳角下的渐变速度"，不影响白昼色（`m = 1` 时与天体无关）。
 *
 * ## 多次散射折算（唯一一个标定常数）
 *
 * 纯单次散射在太阳贴地平线时给出 `T ≈ 1e-5`（三通道全黑），与观测不符：
 * 真实暮光里看到的光有相当一部分是**多次散射**补回来的，衰减远没有这么极端。
 * 所以斜程按 [MULTIPLE_SCATTER_PATH_SHARE] 折算：只把"多出来的那部分气柱"
 * 记 35%，垂直到天顶那一段照旧全额。该系数**只改暮光的深度**，白昼（m=1）恒等于 1。
 */
object SunPathOptics {

    /**
     * 地平线（天顶角 90°）处的空气质量：Kasten–Young 式在 θ=90° 的取值。
     *
     * 逐值 ≈ 37.90。与"球面积分 + 无折射"的 Chapman 值（√(πR/2H) ≈ 34.4）差约 10%：
     * 差额来自 Kasten–Young 含了大气折射（真实日落时光线被压低约 0.5°）。
     */
    const val HORIZON_AIR_MASS: Double = 37.90

    /**
     * 多次散射折算份额：斜程里"超出天顶那一段"只记 35%。
     *
     * 取值依据：太阳贴地平线时单次散射蓝通道 `exp(−0.325×37.9) ≈ 4e-6`（全黑），
     * 取 0.35 后变为 `exp(−0.325×(1 + 36.9×0.35)) ≈ 0.015` —— 深红里还剩一点冷色，
     * 落到夜面气辉（`AtmosphereSky.NIGHT_SKY_AIRGLOW`）时自然过渡到蓝紫。
     * 调大 ⇒ 暮光整体更暗更快入夜；调小 ⇒ 暮光偏亮、红色不够深。白昼不受影响。
     */
    const val MULTIPLE_SCATTER_PATH_SHARE: Double = 0.35

    /**
     * 暮光的逐通道下限：相对透过率不低于它。
     *
     * 为什么需要：纯指数衰减在"贴地太阳 + 厚尘埃"（火星 τ=0.9）时会把三个通道
     * 一起压到 1e-5 —— 天空直接变纯黑，而真实暮光里多次散射始终留着一层暗辉。
     * 取 2% 的依据：它比夜面气辉（`NIGHT_SKY_AIRGLOW` 约 0.14 的显示值）低一个量级，
     * 所以不会在日落时"提前点亮夜空"，但足够把"深红"与"纯黑"分开。
     */
    const val TWILIGHT_FLOOR: Double = 0.02


    /**
     * 太阳方向的空气质量（相对垂直柱，天顶 = 1，地平线 = [HORIZON_AIR_MASS]）。
     *
     * @param sinSunElevation 太阳仰角的正弦（= 太阳方向 · 天顶方向）；**地平线以下按 0 处理**：
     *   太阳沉下去之后直射光被地球挡住，再"加长气柱"没有物理意义，暮光亮度交给昼夜因子。
     * @return `[1, HORIZON_AIR_MASS]`
     */
    fun airMassOf(sinSunElevation: Double): Double {
        if (!sinSunElevation.isFinite()) return HORIZON_AIR_MASS
        val sin = sinSunElevation.coerceIn(-1.0, 1.0)
        // Kasten–Young 的 θ 是**天顶角**（天顶 0°、地平线 90°），而调用方给的是仰角正弦。
        val zenithDegrees = (90.0 - Math.toDegrees(asin(sin.coerceIn(0.0, 1.0)))).coerceIn(0.0, 90.0)
        val denominator =
            cos(Math.toRadians(zenithDegrees)) +
                0.50572 * (96.07995 - zenithDegrees).pow(-1.6364)
        return (1.0 / denominator).coerceIn(1.0, HORIZON_AIR_MASS)
    }

    /**
     * 太阳方向三条消光（Rayleigh + Mie + 臭氧）的垂直光学厚度之和，逐通道。
     *
     * @param profile 该天体的大气剖面（`tauRayleighRgb` / `tauMie` / `tauOzoneRgb`）
     * @param out 写入处（R/G/B）
     */
    fun verticalOpticalDepthInto(profile: AtmosphereProfile, out: MutableLinearRgb) {
        out.red = (profile.tauRayleighRgb[0] + profile.tauMie + profile.tauOzoneRgb[0]).toFloat()
        out.green = (profile.tauRayleighRgb[1] + profile.tauMie + profile.tauOzoneRgb[1]).toFloat()
        out.blue = (profile.tauRayleighRgb[2] + profile.tauMie + profile.tauOzoneRgb[2]).toFloat()
    }

    /**
     * 太阳方向的**相对**透过率：`T(当前高度角) / T(天顶)`，逐通道，天顶恒为 1。
     *
     * 用相对值而不是绝对值，是因为调用点已经有各自标定好的白昼亮度
     * （穹顶基色、`AtmosphericSky.sampleInto` 的 `day_extinction`）。
     * 相除之后：**白昼逐值不变**（不推翻任何既有白昼判据），
     * 太阳越低，红留得比蓝多 ⇒ 天空逐帧红移、同时按真实比例变暗。
     *
     * @param profile 该天体的大气剖面
     * @param sinSunElevation 太阳仰角正弦（地平线以下按 0 处理，见 [airMassOf]）
     * @param out 写入处（R/G/B，各 ∈ (0, 1]）
     */
    fun transmittanceRatioInto(
        profile: AtmosphereProfile,
        sinSunElevation: Double,
        out: MutableLinearRgb,
    ) {
        val airMass = airMassOf(sinSunElevation)
        // 超出天顶的那一段气柱只按多次散射折算；m = 1 时指数为 0 ⇒ 三个通道都是 1。
        val excessPath = (airMass - 1.0) * MULTIPLE_SCATTER_PATH_SHARE
        out.red = twilightFloorMix(profile.tauRayleighRgb[0] + profile.tauMie + profile.tauOzoneRgb[0], excessPath)
        out.green = twilightFloorMix(profile.tauRayleighRgb[1] + profile.tauMie + profile.tauOzoneRgb[1], excessPath)
        out.blue = twilightFloorMix(profile.tauRayleighRgb[2] + profile.tauMie + profile.tauOzoneRgb[2], excessPath)
    }

    /**
     * 单通道的"相对透过率 + 暮光下限"：`floor + (1 − floor)·exp(−τ·excessPath)`。
     *
     * @param verticalTau 该通道的垂直光学厚度（Rayleigh + Mie + 臭氧）
     * @param excessPath 超出天顶的那段折算气柱（天顶为 0 ⇒ 返回 1）
     * @return `[TWILIGHT_FLOOR, 1]`
     */
    private fun twilightFloorMix(verticalTau: Double, excessPath: Double): Float {
        val transmittance = exp(-verticalTau * excessPath)
        return (TWILIGHT_FLOOR + (1.0 - TWILIGHT_FLOOR) * transmittance).toFloat()
    }

    /**
     * [transmittanceRatioInto] 的不可变版本（新建一个颜色）。
     *
     * @param profile 该天体的大气剖面
     * @param sinSunElevation 太阳仰角正弦
     * @return 逐通道相对透过率，天顶 `(1,1,1)`
     */
    fun transmittanceRatioOf(profile: AtmosphereProfile, sinSunElevation: Double): LinearRgb {
        val out = MutableLinearRgb()
        transmittanceRatioInto(profile, sinSunElevation, out)
        return LinearRgb(out.red, out.green, out.blue)
    }
}
