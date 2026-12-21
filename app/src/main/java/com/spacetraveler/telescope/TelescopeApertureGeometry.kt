package com.spacetraveler.telescope

import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.tan

/**
 * 球冠舷窗的几何结果（`plans/2026-11-30-telescope-development-plan.md` §5.1）。
 *
 * @param accepted 窗缘半径是否落在硬上限内
 * @param reason 一句话依据（日志 / 读数直接打印）
 * @param thetaDegrees 请求的指向半角（度，相对墙面法线）
 * @param thetaMaxDegrees 给定 `d`、`ρ`、窗半径上限时允许的最大指向半角（度）
 * @param objectiveHalfAngleDegrees 物镜边缘相对转轴的最大张角 `a`（度）
 * @param capRadiusM 球冠半径 `R`（米，球心在转轴上）
 * @param rimRadiusM 窗缘半径 `r`（米）
 * @param sagittaM 矢高 `sag = R − d`（米）
 * @param maxRimRadiusM 本次判定用的窗缘上限（米）
 */
data class TelescopeAperture(
    val accepted: Boolean,
    val reason: String,
    val thetaDegrees: Double,
    val thetaMaxDegrees: Double,
    val objectiveHalfAngleDegrees: Double,
    val capRadiusM: Double,
    val rimRadiusM: Double,
    val sagittaM: Double,
    val maxRimRadiusM: Double,
) {
    /** 恒等式自检：`R == hypot(d, r)`（需求原句"球面半径 = 转轴到窗缘距离"的字面表达）。 */
    fun capRadiusError(distanceM: Double, tolerance: Double = 1e-9): Boolean =
        kotlin.math.abs(capRadiusM - hypot(distanceM, rimRadiusM)) <= tolerance

    /** 一行日志：请求角、物镜边缘角、窗半径、余量。 */
    fun describe(distanceM: Double): String =
        String.format(
            Locale.US,
            "θ=%.2f° a=%.2f° r=%.3fm（限%.2f）R=%.3fm sag=%.3fm 余量=%.3fm θ_max=%.2f° 结论=%s（%s）",
            thetaDegrees,
            objectiveHalfAngleDegrees,
            rimRadiusM,
            maxRimRadiusM,
            capRadiusM,
            sagittaM,
            maxRimRadiusM - rimRadiusM,
            thetaMaxDegrees,
            if (accepted) "受理" else "拒绝",
            reason,
        )
}

/**
 * 舷窗球冠的纯几何：由"指向半角 θ + 物镜半径 ρ + 转轴到墙距 d"求窗缘半径与球面。
 *
 * ## 入瞳模型（不是"用眼睛看"）
 *
 * 窗框**不是**视场光栏；判据是"**物镜整体**始终落在窗孔内"：
 *
 * ```
 * a   = θ + asin(ρ / R)
 * R   = d / cos a
 * r   = d · tan a
 * sag = R − d
 * ```
 *
 * 把窗框当视场光栏会得出"±30° 需要 1.26 m 窗半径"（远超 0.60 m 上限）从而误判做不到
 * （方案 §5.1 开头）。
 *
 * ## 为什么迭代
 *
 * `R` 在等式两边出现。`ρ/R` 在 0.1 量级，5–8 次定点迭代就收敛到 1e-12；
 * 收敛后 `R = hypot(d, r)` 天然成立（因为 `r = d·tan a`、`R = d/cos a`）。
 */
object TelescopeApertureGeometry {

    /**
     * 窗缘半径硬上限（米）：与 `window/model/PortholeShapeLimits.MAX_SHAPE_RADIUS_M` 同值。
     *
     * 这里**不**直接引用那个类：本包是零 SDK / 零 window 依赖的纯领域，
     * 单位与口径（外接半径）由这条常量注明；改上限时两处一起改。
     */
    const val MAX_RIM_RADIUS_M: Double = 0.60

    /**
     * **望远镜专用窗**（第 7 扇）的窗缘半径上限（米）。
     *
     * ## 为什么不复用 [MAX_RIM_RADIUS_M]
     *
     * 0.60 是编辑器里玩家能加的**图元**上限（叠放、命中测试、平板滑块都按它算），
     * 望远镜这扇窗不进 `PortholeRegistry`、玩家也改不了它，所以按**物理上限**判：
     * 窗缘不能碰地、不能超天花板、不能超出墙面。
     *
     * ## 为什么是 1.10
     *
     * 设计点 `θ = 46°` 在眼高全档（`s = 0.79…1.02`）解出的窗缘是 `0.715…0.906 m`，
     * 上限留 ≈0.19 m 余量；`1.455·s + 1.10 = 2.58 m` 仍低于演示房间 2.6 m 墙高。
     * 真实房间更矮时 `accepted = false` 会如实拒绝（读数里能看到余量为负），
     * **不**在这里按墙高自动缩小 —— 那会让"窗多大"变成不可预期的量。
     */
    const val TELESCOPE_RIM_RADIUS_LIMIT_M: Double = 1.10

    /** 定点迭代次数：`ρ/R ≈ 0.1`，8 次已到双精度极限；留 12 次给极端参数。 */
    private const val ITERATIONS: Int = 12

    /**
     * 解一次舷窗几何。
     *
     * @param distanceM 转轴到墙面距离 `d`（米，`> 0`）
     * @param objectiveRadiusM 物镜半径 `ρ`（米，`> 0`；整机缩放后 `0.095·s`）
     * @param thetaDegrees 指向半角 `θ`（度，`>= 0`）
     * @param maxRimRadiusM 窗缘半径上限（米；默认 [MAX_RIM_RADIUS_M]）
     */
    fun solve(
        distanceM: Double,
        objectiveRadiusM: Double,
        thetaDegrees: Double,
        maxRimRadiusM: Double = MAX_RIM_RADIUS_M,
    ): TelescopeAperture {
        require(distanceM.isFinite() && distanceM > 0.0) { "转轴到墙面距离必须为正，收到 $distanceM" }
        require(objectiveRadiusM.isFinite() && objectiveRadiusM > 0.0) {
            "物镜半径必须为正，收到 $objectiveRadiusM"
        }
        require(thetaDegrees.isFinite() && thetaDegrees >= 0.0) { "指向半角必须非负，收到 $thetaDegrees" }
        require(maxRimRadiusM.isFinite() && maxRimRadiusM > 0.0) { "窗缘上限必须为正，收到 $maxRimRadiusM" }

        val theta = Math.toRadians(thetaDegrees)
        val objectiveHalfAngle = solveObjectiveHalfAngle(distanceM, objectiveRadiusM, theta)
        val capRadius = distanceM / cos(objectiveHalfAngle)
        val rimRadius = distanceM * tan(objectiveHalfAngle)
        val sagitta = capRadius - distanceM
        val thetaMax = thetaMaxDegrees(distanceM, objectiveRadiusM, maxRimRadiusM)

        return TelescopeAperture(
            accepted = rimRadius <= maxRimRadiusM + RADIUS_EPSILON_M,
            reason = when {
                rimRadius > maxRimRadiusM + RADIUS_EPSILON_M ->
                    String.format(Locale.US, "窗缘 %.3fm 超过上限 %.2fm（把 θ 降到 ≤%.1f°）", rimRadius, maxRimRadiusM, thetaMax)
                else -> String.format(Locale.US, "窗缘 %.3fm 在 %.2fm 上限内", rimRadius, maxRimRadiusM)
            },
            thetaDegrees = thetaDegrees,
            thetaMaxDegrees = thetaMax,
            objectiveHalfAngleDegrees = Math.toDegrees(objectiveHalfAngle),
            capRadiusM = capRadius,
            rimRadiusM = rimRadius,
            sagittaM = sagitta,
            maxRimRadiusM = maxRimRadiusM,
        )
    }

    /**
     * 给定 `d` 与 `ρ` 时允许的最大指向半角（度）：`r` 刚好等于窗缘上限。
     *
     * 反解：`a_max = atan(r_max / d)`；`R_max = d / cos a_max`；`θ_max = a_max − asin(ρ / R_max)`。
     * 物镜本身已经比窗还大时返回 `0`（这一档装不下）。
     *
     * @param distanceM 转轴到墙面距离（米）
     * @param objectiveRadiusM 物镜半径（米）
     * @param maxRimRadiusM 窗缘上限（米）
     */
    fun thetaMaxDegrees(
        distanceM: Double,
        objectiveRadiusM: Double,
        maxRimRadiusM: Double = MAX_RIM_RADIUS_M,
    ): Double {
        if (distanceM <= 0.0 || objectiveRadiusM <= 0.0 || maxRimRadiusM <= 0.0) return 0.0
        val capAngle = atan(maxRimRadiusM / distanceM)
        val capRadius = distanceM / cos(capAngle)
        val ratio = (objectiveRadiusM / capRadius).coerceIn(0.0, 1.0)
        val thetaMax = capAngle - asin(ratio)
        return Math.toDegrees(thetaMax.coerceAtLeast(0.0))
    }

    /** 定点迭代求 `a = θ + asin(ρ / (d / cos a))`。 */
    private fun solveObjectiveHalfAngle(distanceM: Double, objectiveRadiusM: Double, thetaRadians: Double): Double {
        var capRadius = distanceM / cos(thetaRadians)
        var objectiveHalfAngle = thetaRadians
        repeat(ITERATIONS) {
            val ratio = (objectiveRadiusM / capRadius).coerceIn(0.0, 1.0)
            objectiveHalfAngle = thetaRadians + asin(ratio)
            // `a → 90°` 时 `cos a → 0`、`R → ∞`；夹住避免把 Inf 传进下游（设计点 θ ≤ 30° 根本碰不到）。
            if (cos(objectiveHalfAngle) < MIN_COSINE) {
                objectiveHalfAngle = kotlin.math.PI * 0.5 - MIN_COSINE
            }
            capRadius = distanceM / cos(objectiveHalfAngle)
        }
        return objectiveHalfAngle
    }

    /** `a` 的余弦下限：`R` 最大 ≈ `d / 1e-6`，足够大又不会 Inf。 */
    private const val MIN_COSINE: Double = 1e-6

    /**
     * 半径比较余量（米）。
     *
     * 取 `1e-9`：远小于任何有意义的几何量（毫米级），又足以吸收双精度迭代误差，
     * 免得"刚好等于 0.60"被浮点误差判成超限。
     */
    private const val RADIUS_EPSILON_M: Double = 1e-9
}
