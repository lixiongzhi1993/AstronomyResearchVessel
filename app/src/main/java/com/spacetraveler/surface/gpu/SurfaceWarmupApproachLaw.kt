package com.spacetraveler.surface.gpu

import kotlin.math.ln
import kotlin.math.sin

/**
 * 把"剩余预热时间"翻译成**接近段限速的时间常数**（纯函数，JVM 可测）。
 *
 * ## 为什么需要它（用户 2026-12-10 拍板的产品形态）
 *
 * > "可以接受一次 loading(8–10 s)甚至更长时间都可以，但是不允许黑屏加载。
 * > 可以卡飞船的速度，让飞船提速减慢，保持一段时间画面基本不变，
 * > 在此期间内让用户无感 loading。"
 *
 * 也就是说：**不设 loading 页**，而是让飞船在接近行星时按一条更慢的曲线飞行，
 * 用真实的逼近过程把着色器编译时间吃掉。画面全程是 T1 球面代理（低模球），
 * 不是黑的、也不跑 CPU 光栅。
 *
 * ## 为什么是"对数距离 / 时间常数"这一条律
 *
 * 接近走廊本来就是指数逼近（`ApproachCorridor`）：
 *
 * ```
 * d(t) = d₀ · e^(−t / T)        ⇒        t = T · ln(d₀ / dHandover)
 * ```
 *
 * 要在 `t` 秒内恰好从 `d₀` 磨到换带边界，时间常数必须是
 *
 * ```
 * T = remainingSeconds / ln(d₀ / dHandover)
 * ```
 *
 * `T` 越大越慢。**预热先完成就先放行**（`remainingSeconds` 归零即回到 [baseSeconds]），
 * 所以玩家不会为"已经编好的东西"多等一秒钟。
 *
 * ## 窗口不够时必须降级，不许硬减速
 *
 * `ln(d₀ / dHandover)` 很小时（已经贴脸了），同样的 `remainingSeconds` 会算出巨大的 `T`
 * —— 那等于把船钉在原地，是把编译成本转成"游戏卡住"。所以钳到 [maxSeconds]，
 * 超了就承认这次藏不住，退回 CPU 光栅（帧率差但能动）。
 */
object SurfaceWarmupApproachLaw {

    /**
     * T2 换带角（半角，度）：从这一角度起窗外由 GPU 窗面 / CPU 光栅接管，不再画 T1 球面代理。
     *
     * 取 **27.7°**：这是房间尺度算出来的**保角径上限**（`PortholeSpace.surfaceShellHandoverDeg()`，
     * 推导见 `CelestialDepthCompression.kt`），不是设计里写死的 60°。
     * 换房间尺寸 / 窗尺寸时这个数会变，届时**必须重标**，否则减速会算错落点。
     */
    const val HANDOVER_HALF_ANGLE_DEGREES = 27.7

    /**
     * 换带处的**中心距**（米）：`d = R / sin(27.7°)`。
     *
     * @param radiusM 天体半径（米）
     * @return 中心距（米）；`radiusM` 非法时返回 `0.0`（调用方按"已在带内"处理）
     */
    fun handoverDistanceM(radiusM: Double): Double {
        if (!radiusM.isFinite() || radiusM <= 0.0) return 0.0
        val sinHalf = sin(HANDOVER_HALF_ANGLE_DEGREES * kotlin.math.PI / 180.0)
        if (!(sinHalf > 0.0)) return 0.0
        return radiusM / sinHalf
    }

    /**
     * 本帧该用的时间常数（秒）。
     *
     * @param remainingWarmSeconds 预热还要多久（秒）；`0` 或负 = 已就绪（立刻按 [baseSeconds] 飞）
     * @param centerDistanceM 当前眼到天体**中心**的距离（米）
     * @param handoverDistanceM 换带处的中心距（米），见 [handoverDistanceM]
     * @param baseSeconds 不藏预热时的正常时间常数（秒），默认 10 s —— 与
     *   `ApproachCorridor.TIME_TO_IMPACT_SECONDS` 同值
     * @param maxSeconds 藏的容忍上限（秒）。用户 2026-12-10 选 **80 s**：按
     *   `perf §14.2`，从 4° 半角起 `T=80` 正好藏住 152 s，而起始速度仍在超巡量级内
     * @return 时间常数（秒）；入参非法时返回 [baseSeconds]（限速器不是闸门，不替调用方做决定）
     */
    fun timeConstantSeconds(
        remainingWarmSeconds: Double,
        centerDistanceM: Double,
        handoverDistanceM: Double,
        baseSeconds: Double = 10.0,
        maxSeconds: Double = 80.0,
    ): Double {
        if (!baseSeconds.isFinite() || baseSeconds <= 0.0) return 10.0
        if (!maxSeconds.isFinite() || maxSeconds < baseSeconds) return baseSeconds
        if (!remainingWarmSeconds.isFinite() || remainingWarmSeconds <= 0.0) return baseSeconds
        if (!centerDistanceM.isFinite() || centerDistanceM <= 0.0) return baseSeconds
        if (!handoverDistanceM.isFinite() || handoverDistanceM <= 0.0) return maxSeconds
        // 已经进带（比换带边界还近）：没有"对数距离"可用，只能按容忍上限慢下来
        val ratio = centerDistanceM / handoverDistanceM
        if (!(ratio > 1.0)) return maxSeconds
        val logRatio = ln(ratio)
        if (!(logRatio > 1e-6)) return maxSeconds
        val required = remainingWarmSeconds / logRatio
        if (!required.isFinite()) return maxSeconds
        return required.coerceIn(baseSeconds, maxSeconds)
    }
}
