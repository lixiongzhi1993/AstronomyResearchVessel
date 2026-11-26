package com.spacetraveler.autopilot

import com.spacetraveler.landing.ReactionSpeedLaw
import kotlin.math.sqrt

/**
 * **横向扫掠限速律**：贴着天体表面横向移动时，速度上限 = 可见地面直径 ÷ [GROUND_SWEEP_SECONDS]。
 *
 * ## 为什么横向不能直接套 [ReactionSpeedLaw]
 *
 * 那条律的 `h` 是"到接触面还剩多少米"，它保证"任何时刻都还有 5 s 才撞上"。
 * 横向移动**没有接触面**：`h` 变成"到落点还剩多少弧长"，同一个 5 s 律会把绝对速度
 * 顶到没有意义的量级 —— 实测 3 123 km 弧长给出 625 km/s，而 200 km 高度上
 * 这意味着每帧跨约 10 km、约 5 s 就扫完整片可见地面（玩家看到"地面刷一下滑过去"）。
 *
 * 所以横向换一条**以可见尺度为基准**的律：
 *
 * ```
 * v ≤ 2 · √(h² + 2Rh) / GROUND_SWEEP_SECONDS     // h = 离地高度，R = 天体半径
 * ```
 *
 * 分子就是"地平线圆直径"：站得越高，看得越远，允许越快。这条式子正好是
 * "速度上限随尺度自动调节"在**横向**这一类的形式化：
 *
 * | 性质 | 表现 |
 * | --- | --- |
 * | 随高度自动变快 | 200 km 高度 ≈ 161 km/s；3 000 km 高度 ≈ 687 km/s |
 * | 与帧率无关 | 它是速度上限，不是"每帧位移比例"（后者换台设备手感就变） |
 * | 低空自动让位 | 5 m 高度算出 ≈ 798 m/s，而 [ReactionSpeedLaw] 在 5 m 只给 1 m/s，取小后仍是 1 m/s |
 *
 * 第三条最重要：**它只在残差异常大时才真正生效**。正常航线落点残差几十~几百 km 时，
 * 反应律本来就是更紧的那一条，行为与加它之前逐位相同。
 *
 * ## 与其它几条律的分工（不要合并）
 *
 * | 场景 | 用什么 | 为什么不能共用 |
 * | --- | --- | --- |
 * | 垂直降落 / 起飞 | [ReactionSpeedLaw] | 有接触面，`h` 就是高度 |
 * | 系内接近天体 | `navigation/ApproachCorridor` | 那是 AU 尺度、按闭合速度算，10 s 到撞上 |
 * | 跃迁距离降档 | `warp/WarpDistanceDescent` | 调的是**档位**，不是本帧速度 |
 * | 系内超巡上限 | `flight/SystemCruiseBand` | 按行星系直径定标（600 s 横穿） |
 * | 表面横向对准（本类） | 可见地面扫掠 | 没有接触面，量的是"看得清" |
 *
 * 五条律都遵循同一条原则（上限由距离 / 尺度算出，不给魔法数），但物理含义与单位不同，
 * 合并成一个 `when(kind)` 只会让每一类都失去自己的判据。
 */
object LateralSweepLaw {

    /**
     * 让"整片可见地面"扫过去至少用多少秒。
     *
     * 20 s 的取值理由：这是**感知**门槛，不是安全门槛。
     * 地面在 20 s 内扫完时，玩家还能看清落点大致在哪个方位（约每 4 s 走过 1/5 个可见圆盘）；
     * 压到 10 s 就已经是"刷"的感觉，40 s 则让上万公里的对准多花 30% 时间。
     *
     * 与 `ApproachCorridor.TIME_TO_IMPACT_SECONDS = 10 s` 有意不同：那一条是**防穿模**
     * 的安全门槛（撞上前还剩多久），本常量是**看得清**的门槛。两者不该共用一个数，
     * 否则改安全余量会连带改观感。
     */
    const val GROUND_SWEEP_SECONDS: Double = 20.0

    /**
     * 可见地面圆的**直径**（米）：`2 · √(h² + 2Rh)`。
     *
     * 这就是"地平线到地平线"的地表跨度（忽略折射与地形遮挡，只按球面几何）。
     * 站得越高看得越远：200 km 高约 3 218 km，3 000 km 高约 13 700 km。
     *
     * @param altitudeM 离接触面高度（米）；非有限或 ≤ 0 时返回 0
     * @param bodyRadiusM 天体半径（米）；非有限或 ≤ 0 时返回 0
     * @return 直径（米）
     */
    fun visibleGroundDiameterM(altitudeM: Double, bodyRadiusM: Double): Double {
        if (!altitudeM.isFinite() || altitudeM <= 0.0) return 0.0
        if (!bodyRadiusM.isFinite() || bodyRadiusM <= 0.0) return 0.0
        val horizonM = sqrt(altitudeM * altitudeM + 2.0 * bodyRadiusM * altitudeM)
        return 2.0 * horizonM
    }

    /**
     * 该高度下允许的最大横向速度（米/秒）。
     *
     * @param altitudeM 离接触面高度（米）
     * @param bodyRadiusM 天体半径（米）
     * @return 上限（米/秒）；**半径未知**时返回 [Double.NaN]（调用方据此退回"只走反应律"）
     */
    fun maxSpeedM(altitudeM: Double, bodyRadiusM: Double): Double {
        if (!altitudeM.isFinite() || !bodyRadiusM.isFinite() || bodyRadiusM <= 0.0) return Double.NaN
        // 读数 ≤ 0 = 船已经在地形 / 海面内部（**已知**状态，不是"未知"）：
        // 用 [MIN_SWEEP_ALTITUDE_M] 当有效高度，给一个有限的小上限。
        // 不能返回 NaN —— NaN 会让调用方退回反应律（`剩余 / 5 s`），实测 3 949 km 残差
        // 会给出 789 km/s，等于没有上限（BUG-0194 第二条根因）。
        val effectiveAltitudeM = altitudeM.coerceAtLeast(MIN_SWEEP_ALTITUDE_M)
        val diameterM = visibleGroundDiameterM(effectiveAltitudeM, bodyRadiusM)
        if (!diameterM.isFinite() || diameterM <= 0.0) return Double.NaN
        return diameterM / GROUND_SWEEP_SECONDS
    }

    /**
     * 有效高度的下限（米）：低于它按它算。
     *
     * 1 m 的依据：地平线直径 = 2·√(2Rh) ≈ 7.1 km（地球）⇒ 上限 ≈ 357 m/s。
     * 它只在"船已经在地形里"这种需要救援的状态下生效，比 0（把船钉死、落点对准永远
     * 收敛不了）与 NaN（退回反应律、变成 789 km/s）都更接近真实：既不能高速扫掠，
     * 也还能慢慢挪出来。
     */
    const val MIN_SWEEP_ALTITUDE_M: Double = 1.0

    /**
     * 一次落点对准允许花在"扫完可见地面"上的秒数（[visibleGroundDiameterM] 的时间预算）。
     *
     * 为什么需要它：本律是**速度上限**，不是"多久到达"。在 500 m 高度上它给 7.98 km/s，
     * 而 2 190 km 的横距要 274 s —— 比航线执行器的下降超时（240 s）还长，于是整段航点被
     * 判成超时（[BUG-0197](../../../../../../../docs/bugs/BUG-0197-route-descent-timeout-skips-waypoint.md)）。
     * 取 60 s：比 [GROUND_SWEEP_SECONDS] 宽 3 倍，仍远小于超时；意味着"对准到能看见落点"
     * 这件事最多爬升到让可见地面在 1 分钟内扫完的高度，而不是无限等。
     */
    const val ALIGN_SWEEP_BUDGET_SECONDS: Double = 60.0

    /**
     * 反解本律：要让 [remainingM] 在 [budgetSeconds] 内扫完，**至少**要多高（米，离接触面）。
     *
     * `速度上限 = 可见地面直径 / 20 s`，所以"在 B 秒内走完 remaining"要求
     * `直径 ≥ remaining × 20 / B`；再把 `直径 = 2√(h² + 2Rh)` 反解成
     * `h = √(R² + (直径/2)²) − R`。
     *
     * ## 为什么用它（而不是"动态放大超时"）
     *
     * 低空横移的慢是**设计**（可见地面直径 ÷ 20 s 是"看得清"的门槛，见类注释），
     * 放大超时只会让船在 500 m 高度上以 8 km/s 飞 4 分钟，画面是刷屏的地面。
     * 正确的飞行剖面是"先爬高再横移"，爬多高由这条反解给出 —— 这个高度是**由尺度算出来的**，
     * 不是新造的经验值。
     *
     * @param remainingM 到落点的大圆距离（米）
     * @param bodyRadiusM 天体半径（米）
     * @param budgetSeconds 时间预算（秒），默认 [ALIGN_SWEEP_BUDGET_SECONDS]
     * @return 需要的高度（米，≥ 0）；输入非有限 / 半径未知 / 预算非正时返回 [Double.NaN]
     *   （调用方据此**不要爬升**，保持原行为）
     */
    fun alignAltitudeM(
        remainingM: Double,
        bodyRadiusM: Double,
        budgetSeconds: Double = ALIGN_SWEEP_BUDGET_SECONDS,
    ): Double {
        if (!remainingM.isFinite() || remainingM <= 0.0) return Double.NaN
        if (!bodyRadiusM.isFinite() || bodyRadiusM <= 0.0) return Double.NaN
        if (!budgetSeconds.isFinite() || budgetSeconds <= 0.0) return Double.NaN
        val neededDiameterM = remainingM * GROUND_SWEEP_SECONDS / budgetSeconds
        val reachM = neededDiameterM / 2.0
        // h = √(R² + reach²) − R：比 reach²/(2R) 少一次近似，短距离也不会变成 0 或负数。
        val altitudeM = sqrt(bodyRadiusM * bodyRadiusM + reachM * reachM) - bodyRadiusM
        return if (altitudeM.isFinite() && altitudeM > 0.0) altitudeM else Double.NaN
    }

    /**
     * 横向对准本帧该走多快：反应律与扫掠律**取小**。
     *
     * 取小的两个理由，缺一不可：
     *
     * 1. 反应律保证"到落点还留 5 s"，落点不会冲过头（`GroundTrackAlign` 还会再夹一次末端）；
     * 2. 扫掠律保证"整片可见地面至少 20 s 扫完"，玩家不会看到地面刷屏。
     *
     * @param remainingM 到落点的大圆距离（米）
     * @param altitudeM 保持中的离地高度（米）
     * @param bodyRadiusM 天体半径（米）；`NaN` = 未知 ⇒ 只用反应律（与加本类之前一致）
     * @return 速度（米/秒），恒为正
     */
    fun cappedSpeedM(remainingM: Double, altitudeM: Double, bodyRadiusM: Double): Double {
        val reactionM = ReactionSpeedLaw.speedM(remainingM)
        val sweepCapM = maxSpeedM(altitudeM, bodyRadiusM)
        // 只有"半径未知"才退回反应律；"船在地形里"是已知状态，必须被扫掠律压住
        if (sweepCapM.isNaN() || sweepCapM <= 0.0) return reactionM
        return minOf(reactionM, sweepCapM)
    }
}
