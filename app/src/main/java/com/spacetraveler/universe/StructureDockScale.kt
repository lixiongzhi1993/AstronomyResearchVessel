package com.spacetraveler.universe

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

/**
 * 停靠结构（星系团 / 星系）的**特征尺度**，以及"飞多远才看得出角径变了"这条判据（纯函数）。
 *
 * ## 它回答的问题（负责人 2026-11-16 口径）
 *
 * > 观测距截断，是在当前速度远低于对应天文结构尺度的时候才会出现。从第一性原则出发，
 * > 还是要看看飞船飞行 / 跃迁的距离是否达到对应天文结构尺寸的一定比例，以引起视觉变化。
 *
 * 所以"停靠构图钉在 60° 全角不动"不该是一条写死的截断，而应当是**几何的结论**：
 *
 * ```
 * 半角            θ(d) = atan(R / d)              R = 结构半径，d = 到结构中心的距离
 * 角径随距离的变化  dθ/dd = −R / (d² + R²)
 * 停靠时          d₀ = R / tan(30°) = 1.732 R  ⇒  dθ/dd = −1 / (4R) = −1 / (2D)
 * ```
 *
 * 换成一句话：**径向每走出结构直径的 1%，半角只变约 0.29°**。拿这条去量当前速度表
 * （[com.spacetraveler.drive.ThrottleTier]）与一个 20 Mly 的团（跨过一个 0.25° 重建步长
 * 要飞 170 kly，即直径的 0.87%）：
 *
 * | 速度 | 一秒的径向位移 | 占团直径 | 跨过一个 0.25° 重建步长要飞 |
 * | --- | --- | --- | --- |
 * | 亚光速 200 km/s | 2.1×10⁻¹¹ ly | 1×10⁻¹⁸ | 2.6×10⁸ 年 |
 * | 超巡满杆 200c | 6.3×10⁻⁶ ly | 3×10⁻¹³ | **870 年** |
 * | 星系团跃迁满杆 699 kly/s | 0.70 Mly | 3.5% | **0.25 s** |
 *
 * 超巡与团跃迁的每秒占比差 **11 个数量级**：**"停在团旁怎么飞都不动"是速度与结构尺度的
 * 比值造成的**，不是画面被钳制；只有跃迁档（星系群 / 团及以上）才够格让角径真的变化。
 *
 * ## 直径为什么按"成员数"估
 *
 * Cosmicflows-4 只有成员星系数 `Ngal`，没有团的半径列。这里用一个**数量级估算**：
 * 单星系取盘面直径，富团取 Abell 半径 `1.5 h⁻¹ Mpc` 的直径，中间按 `log₁₀N` 插值。
 * 估算只服务"要不要重建"这条判据，而判据结论在 ±2 倍误差下不变（见上表 12 个数量级的差），
 * 所以**不做更精细的拟合**，也不把它当成天文学结论写进任何资料区。
 *
 * ## 边界
 *
 * - 不碰 SDK、不读会话、不碰时钟 ⇒ 纯函数，JVM 可测；
 * - 不改变任何飞行真值（距离、速度、层级），只给**渲染角径**用。
 */
object StructureDockScale {

    /**
     * 单颗星系的特征直径（ly）。
     *
     * 银河系与仙女座这类盘状星系的可见盘面约 30 kpc（1 kpc = 3.26 kly）⇒ 约 98 kly，
     * 取整到 100 kly。停靠星系时构图占 60° 全角的就是这个"盘面"。
     */
    const val GALAXY_DIAMETER_LIGHT_YEARS: Double = 100_000.0

    /**
     * 富团的特征直径（ly）。
     *
     * 团的常用尺度是 Abell 半径 `1.5 h⁻¹ Mpc`（h ≈ 0.7）≈ 2.14 Mpc；直径 4.3 Mpc ≈ 14 Mly。
     * 室女座团（本设计停靠过的 PGC 41220 所在）的位力半径约 1.5 Mpc，同量级。
     */
    const val RICH_CLUSTER_DIAMETER_LIGHT_YEARS: Double = 14_000_000.0

    /**
     * 富团的参考成员数。
     *
     * `Ngal = 100` 对应上面那个 Abell 尺度。本星表 `Ngal` 的中位数是 **1**（38 053 个群里
     * 32 579 个只有一个成员），所以绝大多数"群"按单星系算，富团只是极少数 —— 与真实观测一致。
     */
    const val RICH_CLUSTER_MEMBER_COUNT: Int = 100

    /**
     * 团直径的上限（ly）。
     *
     * 20 Mly ≈ 6 Mpc。本星表 `Ngal` 最大 278 时插值会外推到约 40 Mly，那已经比已知最富的团
     * （Coma 位力半径 ~2 Mpc）大一倍以上，所以封顶。封顶只让"远离"更早被看出来，
     * 不会让画面更糟。
     */
    const val MAX_CLUSTER_DIAMETER_LIGHT_YEARS: Double = 20_000_000.0

    /** 渲染半角下限（度）：0.5° 约等于"一颗星点"，再小就没有重建的意义。 */
    const val MIN_HALF_ANGLE_DEG: Double = 0.5

    /** 渲染半角上限（度）：89° 是"结构已经把整个视野盖住"的实际极限（90° 处 tan 发散）。 */
    const val MAX_HALF_ANGLE_DEG: Double = 89.0

    /**
     * 贴脸时的最小观测距离（以结构半径为单位）。
     *
     * `0.03 R` ⇒ 半角 88.3°，落在 [MAX_HALF_ANGLE_DEG] 以内；继续靠近只会更白一片，
     * 没有新信息，所以把距离夹住而不是让 `atan` 逼近 90°。
     */
    private const val MIN_DISTANCE_IN_RADII: Double = 0.03

    /**
     * 停靠构图的**停稳半角**（度）：与 `DockingSweep` 同源（30° 半角 / 60° 全角）。
     *
     * 不复制字面量：停稳角径改了，这里的"停靠距离"必须跟着改，否则几何与画面对不上。
     */
    val dockHalfAngleDeg: Double
        get() = DockingSweep.finalHalfAngleDeg.toDouble()

    /**
     * 结构的特征**直径**（ly）。
     *
     * | 目标 | 取法 |
     * | --- | --- |
     * | 星系 | [GALAXY_DIAMETER_LIGHT_YEARS]（盘面） |
     * | 星系团 / 群，有 `Ngal` | 按 `log₁₀N` 在单星系与富团之间插值，封顶 [MAX_CLUSTER_DIAMETER_LIGHT_YEARS] |
     * | 星系团 / 群，没有 `Ngal` | 按富团算：深空星表里的 Abell 团都没有成员数列，而它们不可能是"一个星系" |
     *
     * @param kind 目标类别（只有星系 / 团会被停靠）
     * @param memberCount 星表里的成员星系数；`null` / `<= 0` 表示没有这一列
     * @return 直径（ly，恒为正）
     */
    fun diameterLightYears(kind: WarpTargetKind, memberCount: Int?): Double =
        when (kind) {
            WarpTargetKind.GALAXY -> GALAXY_DIAMETER_LIGHT_YEARS
            WarpTargetKind.GALAXY_CLUSTER ->
                if (memberCount == null || memberCount <= 0) {
                    RICH_CLUSTER_DIAMETER_LIGHT_YEARS
                } else {
                    clusterDiameterOf(memberCount)
                }
            // 行星系 / 星体不会停靠（走 `ArrivalApproach` 的扑面），这里给单星系量级兜底，
            // 避免调用方拿到 0 之后除零
            else -> GALAXY_DIAMETER_LIGHT_YEARS
        }

    /**
     * 结构的特征**半径**（ly）= 直径的一半。
     *
     * @param kind 目标类别
     * @param memberCount 成员星系数（可空）
     */
    fun radiusLightYears(kind: WarpTargetKind, memberCount: Int?): Double =
        diameterLightYears(kind, memberCount) / 2.0

    /**
     * 停靠那一刻的**观测距离**（ly）：让结构正好占 [dockHalfAngleDeg] 半角。
     *
     * 由 `tan θ = R / d` 反解：`d₀ = R / tan θ`。此后所有"飞远了 / 靠近了"的角径变化
     * 都从这个起点沿径向累加。
     *
     * @param radiusLightYears 结构半径（ly）；非有限 / 非正时返回 0（调用方据此跳过几何）
     */
    fun dockingDistanceLightYears(radiusLightYears: Double): Double {
        if (!radiusLightYears.isFinite() || radiusLightYears <= 0.0) return 0.0
        return radiusLightYears / tan(Math.toRadians(dockHalfAngleDeg))
    }

    /**
     * 给定半径与观测距离时的**半角**（度）。
     *
     * 结构内部（距离 < 半径）会算出 > 45° 的角，直到距离夹到 `0.03 R` 时的 88.3°；
     * 调用方再用 [clampHalfAngleDeg] 夹到渲染可用的区间。
     *
     * @param radiusLightYears 结构半径（ly）；非正 / 非有限时返回 [dockHalfAngleDeg]
     * @param distanceLightYears 到结构中心的观测距离（ly）；非有限按 0 处理
     */
    fun halfAngleDegrees(radiusLightYears: Double, distanceLightYears: Double): Double {
        if (!radiusLightYears.isFinite() || radiusLightYears <= 0.0) return dockHalfAngleDeg
        val distance = if (distanceLightYears.isFinite()) distanceLightYears else 0.0
        val clamped = distance.coerceAtLeast(radiusLightYears * MIN_DISTANCE_IN_RADII)
        return Math.toDegrees(atan(radiusLightYears / clamped))
    }

    /**
     * 把半角夹进渲染可用的区间 `[MIN_HALF_ANGLE_DEG, MAX_HALF_ANGLE_DEG]`。
     *
     * @param halfAngleDeg 原始半角（度）
     */
    fun clampHalfAngleDeg(halfAngleDeg: Double): Double =
        if (!halfAngleDeg.isFinite()) {
            dockHalfAngleDeg
        } else {
            halfAngleDeg.coerceIn(MIN_HALF_ANGLE_DEG, MAX_HALF_ANGLE_DEG)
        }

    /**
     * 径向位移占**结构直径**的比例（无量纲，取绝对值）。
     *
     * 这是负责人口径里那句"位移是否达到结构尺寸的一定比例"的直接度量：
     * `1e-13` = 完全看不出来，`0.01` 以上 = 角径已经跨过重建步长。
     *
     * @param radialTravelLightYears 径向累计位移（ly，符号无关；靠近 / 远离都按比例算）
     * @param diameterLightYears 结构直径（ly）；非正时返回 0
     */
    fun travelledFraction(radialTravelLightYears: Double, diameterLightYears: Double): Double {
        if (!diameterLightYears.isFinite() || diameterLightYears <= 0.0) return 0.0
        if (!radialTravelLightYears.isFinite()) return Double.POSITIVE_INFINITY
        return abs(radialTravelLightYears) / diameterLightYears
    }

    /**
     * **看不出变化**的位移上限：角径变化还不到一个重建步长时，占结构直径的比例。
     *
     * 由 `dθ/dd = 1 / (2D)` 反解：`Δd / D = 2 · Δθ`（弧度）。30° 半角、0.25° 步长时
     * 约 **0.83%**。低于这个比例，窗外构图不必重建 —— 这就是"截断"的定量含义，
     * 它由几何与重建步长共同决定，**不是**一个凭感觉定的钳制系数。
     *
     * @param halfAngleDeg 当前半角（度）
     * @param stepDeg 构图重建的角径步长（度，见 `DOCKED_COMPOSITION_STEP_DEG`）
     */
    fun visibleTravelFraction(halfAngleDeg: Double, stepDeg: Double): Double {
        val angle = halfAngleDeg.coerceIn(1.0, MAX_HALF_ANGLE_DEG)
        val step = if (stepDeg.isFinite()) stepDeg.coerceAtLeast(0.0) else 0.0
        if (step <= 0.0) return 0.0
        // 归一化到 R = 1：比例与半径无关
        val near = 1.0 / tan(Math.toRadians(angle))
        val far = 1.0 / tan(Math.toRadians((angle + step).coerceAtMost(MAX_HALF_ANGLE_DEG)))
        return abs(near - far) / 2.0
    }

    /**
     * 以 `Ngal` 插值团直径：`N = 1` 落到单星系，`N = 100` 落到 [RICH_CLUSTER_DIAMETER_LIGHT_YEARS]。
     *
     * 用 `log₁₀N` 而不是线性：成员数从 1 到 278 跨 2.4 个数量级，线性插值会让 1→10 的团
     * 一步从 100 kly 跳到 1.4 Mly，而 10→100 又几乎不动。
     *
     * @param memberCount 成员星系数（调用方保证 > 0）
     */
    private fun clusterDiameterOf(memberCount: Int): Double {
        val richness = memberCount.toDouble().coerceAtLeast(1.0)
        val exponent = ln(richness) / ln(RICH_CLUSTER_MEMBER_COUNT.toDouble())
        val grown =
            GALAXY_DIAMETER_LIGHT_YEARS *
                (RICH_CLUSTER_DIAMETER_LIGHT_YEARS / GALAXY_DIAMETER_LIGHT_YEARS).pow(exponent)
        return grown.coerceIn(GALAXY_DIAMETER_LIGHT_YEARS, MAX_CLUSTER_DIAMETER_LIGHT_YEARS)
    }
}
