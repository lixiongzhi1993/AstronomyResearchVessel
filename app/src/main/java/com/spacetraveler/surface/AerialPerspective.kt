package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.planet.AtmosphereProfile
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * **空气透视**（aerial perspective）：眼睛与云之间那段大气，单独当成一层"天空色薄片"。
 *
 * ## 为什么需要它
 *
 * 云穹顶只画了云本身，没有画"云前面的空气"。于是两个后果：
 *
 * 1. 低仰角（3° 附近）视线要穿过 100–300 km 的云带，5 步步进必定积到 `α = 1`
 *    ⇒ 地平线是一条**纯白的墙**。2026-11-28 的临时办法是把 alpha 封在 0.36
 *    （`CloudDomeShading.farBandOpacityCap`），那是"压"而不是"算"。
 * 2. 远处云与近处云的**颜色**一样白，违反"远小近大"之外的另一条视觉规律：
 *    远处物体会被空气的散射光洗向天空色。
 *
 * ## 这层薄片为什么能"既洗淡云、又不动天空"
 *
 * 设 [alphaAt] 给出 α(仰角)，薄片颜色 = 天空色（材质基色取地平线色、顶点色取份额），
 * 合成是 `dst·(1−α) + 天空色·α`。而**天空在这个仰角上本来就是 `天空色·份额`**
 * （天空穹顶与 [AtmosphereSky.shareAt] 同一份曲线）。于是对空白天区：
 *
 * ```
 * 天空·(1−α) + 天空·α = 天空        // 恒等，一个像素都不变
 * ```
 *
 * 对云：`云·(1−α) + 天空·α` —— 正是空气透视要的形式。
 * **这条恒等性质是本设计成立的前提**：任何让薄片颜色偏离 `地平线色 × 份额` 的改动，
 * 都会让整片天空被二次叠加（BUG-0164 那类"天空越改越白"）。
 *
 * ## 为什么用"到云带的距离"而不是"到无限远"
 *
 * 薄片要代表的是**云前面的那段空气**，所以路径只到云带中面
 * （[CloudDeck.baseAltitudeM] 与 [CloudDeck.topAltitudeM] 的中值）。
 * 取到无限远会让天顶也走完一整根垂直柱（0.586 与 1 的差别），高仰角的云被过度洗白。
 *
 * ## 与 GLSL 的关系
 *
 * 两份 `planetSurface*.glsl` 的 `psSky` 走的是"整根视线"的解析近似（`column / 密度`），
 * **没有**这一层。T2 的合成式 `base·T + Σ` 与空气透视同形，未接这一层；
 * 本类目前只服务 T3 贴地穹顶（见 `docs/design/sky-scattering-and-ambient-research.md` §3.2）。
 *
 * ## 算法出处（`algorithm-provenance.mdc` 档 1）
 *
 * 指数大气的柱积分 `∫exp(−h/H)ds` 是教科书标准式；"RGB = 内散射、A = 视线透过率"
 * 的合成形态来自 Sébastien Hillaire 2020 *A Scalable and Production Ready Sky and
 * Atmosphere Rendering Technique* 的 Aerial Perspective LUT，
 * 转述见 Maxime Heckel, *On Rendering the Sky, Sunsets, and Planets*（2026-05-12）。
 * 本实现**没有**移植任何代码，只照公式重写；没有做 LUT，也没有做多次散射。
 */
object AerialPerspective {

    /**
     * 薄片不透明度的上限（0–1）：地平线处保留 38% 的云能透出来。
     *
     * 物理上贴地平线（≈0°）的视线要穿 250 km 以上的云带，透过率只剩几个百分点
     * ⇒ 云本该完全看不见。但画面需要"远处还有云"这条可读性（原则 2 让位于
     * 原则 3 的可读性，且不改任何模拟状态），所以封在 0.62。
     *
     * 取值依据（**推理，未实测**）：0.62 时地平线云仍留 38% 对比度，
     * 与上一轮 `farBandOpacityCap` 的 0.36 地板是同一量级；再高（0.75 以上）
     * 低仰角的云会退化成一条纯色带，与"白墙"只差一个色相。
     */
    const val MAX_ALPHA: Double = 0.62

    /**
     * 云带中面在上下沿之间的位置（0 = 下沿，1 = 上沿）。
     *
     * 取 0.5 而不是"底层 2 km"：四层云壳等距铺满整条带（`CloudDeck` 的换算），
     * 视线在带内的典型停留位置就是中面；取底层会让 11 km 厚的云带被当成一条薄片。
     */
    private const val DECK_MID_SHARE: Double = 0.5

    /**
     * 仰角正弦的下限：`0.03 ≈ 1.72°`，与 [SkyOptics.airMassOf] 同一档。
     *
     * 贴地平线时 `1/sin` 会发散；0.03 对应斜程 ≈ 33 倍垂直柱，
     * 是这个尺度天空的常用截断（再低的值对这种分辨率的画面没有意义）。
     */
    private const val MIN_SIN_ELEVATION: Double = 0.03

    /**
     * 沿视线走 `distanceM` 米的**等效垂直柱数**（无量纲，1 = 一整根垂直大气柱）。
     *
     * ## 公式
     *
     * 指数大气 `ρ(h) = exp(−h/H)`，沿仰角 `ε` 的直射线走 `d` 米：
     *
     * ```
     * ∫₀^d ρ(h₀ + s·sinε) ds / H = ρ(h₀) · (1 − exp(−d·sinε / H)) / sinε
     * ```
     *
     * `sinε → 0` 时取极限 `ρ(h₀)·d/H`（纯水平路径）。`sinε < 0`（向下看）时
     * 括号与分母同时变号，结果仍为正 —— 不需要为"向下"写第二个分支。
     *
     * ## 为什么除以 H
     *
     * 剖面里的 `tauRayleighRgb` / `tauMie` 是**整根垂直柱**的光学厚度（`β·H`）。
     * 除以 H 之后，返回值可以直接乘上它们得到这段路径的光学厚度，
     * 不必在调用点再猜一次"标高是多少"。
     *
     * ## 与平面平行的差别
     *
     * 这是**平面平行**（不弯）的积分，不是球面辐射传输：仰角 3° 处它会比真实球面
     * 大气**少**算一点路径（真实大气的地平线斜程更大）。上一轮已经量过
     * "地平线是曲面还是平面"在本项目的尺度上不影响判据，故沿用平面平行，
     * 与 `psSky` / `SkyOptics.airMassOf` 保持同一口径。
     *
     * @param heightM 起点海拔（米，相对天体平均半径；负值按 0 处理）
     * @param elevationRad 视线仰角（弧度，地平线以上为正）
     * @param distanceM 沿视线走的距离（米，必须 > 0，否则返回 0）
     * @param scaleHeightM 标高（米，必须 > 0，否则返回 0 = 没有大气）
     * @return 等效垂直柱数，夹在 `[0, 33]`
     */
    fun pathAirMass(
        heightM: Double,
        elevationRad: Double,
        distanceM: Double,
        scaleHeightM: Double,
    ): Double {
        if (!(scaleHeightM > 0.0) || !scaleHeightM.isFinite()) return 0.0
        if (!(distanceM > 0.0) || !distanceM.isFinite()) return 0.0
        val altitude = if (heightM.isFinite() && heightM > 0.0) heightM else 0.0
        val density = exp(-altitude / scaleHeightM)
        // 地平线以下一律按地平线算（本层只描述"到云带"的路径，贴地往下看没有云）。
        // 夹到正数还顺手消掉了 sinε < 0 时"负除负"的符号分支。
        val sinElevation = max(sin(elevationRad), MIN_SIN_ELEVATION)
        val mass =
            if (sinElevation <= MIN_SIN_ELEVATION) {
                // 极限式：水平路径，密度在整段上近似不变
                density * distanceM / scaleHeightM
            } else {
                density * (1.0 - exp(-distanceM * sinElevation / scaleHeightM)) / sinElevation
            }
        return mass.coerceIn(0.0, MAX_AIR_MASS)
    }

    /**
     * 视线上"到云带中面"的距离（米）：`中面高度 / sin(仰角)`。
     *
     * 用平面三角而不是球面求交：云带只有 11 km 厚、天体半径 6371 km，
     * 两者在这一档尺度上的差（< 0.1%）远小于云量本身的不确定性。
     *
     * @param elevationRad 视线仰角（弧度）
     * @param deck 该天体的云带高度表
     * @return 距离（米）；仰角越低越长，地平线处被 [MIN_SIN_ELEVATION] 截断
     */
    fun deckDistanceM(elevationRad: Double, deck: CloudDeck): Double {
        val midAltitudeM = deck.baseAltitudeM + (deck.topAltitudeM - deck.baseAltitudeM) * DECK_MID_SHARE
        val sinElevation = max(sin(elevationRad), MIN_SIN_ELEVATION)
        return midAltitudeM / sinElevation
    }

    /**
     * 仰角 `elevationRad` 处的薄片不透明度（0–[MAX_ALPHA]）。
     *
     * `α = min(MAX_ALPHA, 1 − exp(−τ_lum · 等效柱数))`，其中
     * `τ_lum = 亮度(Rayleigh) + Mie + 亮度(臭氧)`：消光项按 Rec.709 权重折成一个标量，
     * 因为**顶点 alpha 只有一个通道**，逐通道透过率表达不了（见文件头的恒等性质：
     * 只要颜色 = `地平线色 × 份额`，单通道 alpha 就足以让天空保持恒等）。
     *
     * 臭氧要算进来：它只吸收不散射，正是"远处物体变暗"的一部分；漏掉它会让
     * 暮光时地平线的云比天空亮一档。
     *
     * @param elevationRad 仰角（弧度，地平线以上为正；≤ 0 按地平线处理）
     * @param eyeAltitudeM 眼睛海拔（米）
     * @param profile 该天体的大气剖面；`null` / 无散射 ⇒ 返回 0（真空里没有空气透视）
     * @param deck 云带高度表（决定"到云有多远"）
     * @return 不透明度（0–[MAX_ALPHA]）
     */
    fun alphaAt(
        elevationRad: Double,
        eyeAltitudeM: Double,
        profile: AtmosphereProfile?,
        deck: CloudDeck,
    ): Double {
        val air = profile ?: return 0.0
        val tau = extinctionLuminance(air)
        if (tau <= 0.0) return 0.0
        val distanceM = deckDistanceM(elevationRad, deck)
        val mass = pathAirMass(eyeAltitudeM, elevationRad, distanceM, air.scaleHeightM)
        val absorbed = 1.0 - exp(-tau * mass)
        return absorbed.coerceIn(0.0, MAX_ALPHA)
    }

    /**
     * 把剖面的消光折成一个 Rec.709 亮度标量（无量纲）。
     *
     * Mie 的 `tauMie` 在本项目的剖面上同时当散射与消光用（没有单独的吸收项），
     * 所以直接相加；臭氧只有吸收，也相加。
     *
     * @param profile 大气剖面；`null` 或无散射 ⇒ 0
     * @return `0.2126·τR_R + 0.7152·τR_G + 0.0722·τR_B + τMie + 亮度(τOzone)`
     */
    fun extinctionLuminance(profile: AtmosphereProfile?): Double {
        if (profile == null || !profile.hasScattering) return 0.0
        val rayleigh = profile.tauRayleighRgb
        val ozone = profile.tauOzoneRgb
        val rayleighLuminance =
            WEIGHT_RED * safeTauChannel(rayleigh, 0) +
                WEIGHT_GREEN * safeTauChannel(rayleigh, 1) +
                WEIGHT_BLUE * safeTauChannel(rayleigh, 2)
        val ozoneLuminance =
            WEIGHT_RED * safeTauChannel(ozone, 0) +
                WEIGHT_GREEN * safeTauChannel(ozone, 1) +
                WEIGHT_BLUE * safeTauChannel(ozone, 2)
        // Mie 只有标量：它本身已按"气溶胶"的灰体近似给定，不再拆通道
        return rayleighLuminance + safeTau(profile.tauMie) + ozoneLuminance
    }

    /** 取数组中某通道的 τ；越界 / 非正 / 非有限一律按 0（没有这一项）。 */
    private fun safeTauChannel(taus: DoubleArray, channel: Int): Double =
        safeTau(taus.getOrElse(channel) { 0.0 })

    /** 单值 τ 的净化：非正 / 非有限一律按 0（没有这一项）。 */
    private fun safeTau(tau: Double): Double = if (tau.isFinite() && tau > 0.0) tau else 0.0

    /**
     * 等效垂直柱数的上限：`33`，与 [SkyOptics.airMassOf] 同一个截断。
     *
     * 取 33 的理由见 `SkyOptics.airMassOf` 的注释（≈87.7° 仰角的一阶近似上限）。
     * 这里必须是同一个数：两处取不同值时，"天空有多白"与"云被洗多白"会各说各话。
     */
    private const val MAX_AIR_MASS: Double = 33.0

    // Rec.709 亮度权重，与 `SkyOptics.luminanceOf` / `SurfaceAmbientLightModel` 同一组
    private const val WEIGHT_RED: Double = 0.2126
    private const val WEIGHT_GREEN: Double = 0.7152
    private const val WEIGHT_BLUE: Double = 0.0722
}
