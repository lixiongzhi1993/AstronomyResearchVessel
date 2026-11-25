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
     * @return 上限（米/秒）；几何非法时返回 [Double.NaN]（调用方据此退回"只走反应律"）
     */
    fun maxSpeedM(altitudeM: Double, bodyRadiusM: Double): Double {
        val diameterM = visibleGroundDiameterM(altitudeM, bodyRadiusM)
        if (!diameterM.isFinite() || diameterM <= 0.0) return Double.NaN
        return diameterM / GROUND_SWEEP_SECONDS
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
        if (!sweepCapM.isFinite() || sweepCapM <= 0.0) return reactionM
        return minOf(reactionM, sweepCapM)
    }
}
