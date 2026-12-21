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
     * 预热**还要多久**（秒）：`max(0, 预估总时长 − 已经等了多久)`。
     *
     * ## 为什么只能"外推"，不能"读进度"
     *
     * 官方没有任何进度 / 取消接口（perf 文档 §15.1：`loadFromAssetBundle` 是同步静态调用，
     * `grep -i cancel|abort|progress|isLoading` 在 api-reference 0 命中）。平台也不会回调
     * "编到第几遍"。所以只剩一个可用信号：**已经等了多久**，加上一个"这份图大概要多久"的预估
     * （本进程上一次实测 —— 见 `PlanetSurfaceShaderSurface.warmupRemainingSeconds`）。
     *
     * ## 两个误差方向都是安全的
     *
     * - 预估**偏大**：减速多持续几秒。预热一完成 [timeConstantSeconds] 立刻返回基准常数
     *   （`remainingWarmSeconds <= 0`），不会让玩家为编好的东西多等。
     * - 预估**偏小**：提前放行，退回今天的 CPU 光栅行为（帧率差但能动），不比现在更糟。
     *
     * @param expectedTotalSeconds 预估总时长（秒）；非正 / 非有限 ⇒ `0`（当"无需等待"）
     * @param elapsedSeconds 已经等了多久（秒）；非正 / 非有限 ⇒ 返回整个预估
     * @return 剩余秒数（≥ 0）
     */
    fun remainingSeconds(expectedTotalSeconds: Double, elapsedSeconds: Double): Double {
        if (!expectedTotalSeconds.isFinite() || expectedTotalSeconds <= 0.0) return 0.0
        if (!elapsedSeconds.isFinite() || elapsedSeconds <= 0.0) return expectedTotalSeconds
        return (expectedTotalSeconds - elapsedSeconds).coerceAtLeast(0.0)
    }

    /**
     * 接近段的时间常数：直接吃"目标几何 + 剩余预热秒"，不要求调用方先算换带距。
     *
     * 存在的理由是把两件容易接错的量绑在一起：换带距必须由**目标自己的半径**算
     * （[handoverDistanceM]），用错半径会让减速在错误的距离上结束（早收 = 藏不住，晚收 = 爬行）。
     *
     * @param remainingWarmSeconds 预热还要多久（秒），见 [remainingSeconds]
     * @param targetRadiusM 目标真实半径（米）
     * @param shipToTargetCenterM 眼到目标**中心**的距离（米）
     * @param baseSeconds 不藏预热时的基准常数（秒），与 `ApproachCorridor.TIME_TO_IMPACT_SECONDS` 同值
     * @param maxSeconds 藏的容忍上限（秒）
     * @return 时间常数（秒）
     */
    fun corridorTimeConstantSeconds(
        remainingWarmSeconds: Double,
        targetRadiusM: Double,
        shipToTargetCenterM: Double,
        baseSeconds: Double = 10.0,
        maxSeconds: Double = 80.0,
    ): Double {
        val base = if (baseSeconds.isFinite() && baseSeconds > 0.0) baseSeconds else 10.0
        // 半径 / 中心距读不到就**不猜**：直接按不减速处理。猜一个半径会让减速在错误的距离上
        // 结束（早收 = 藏不住；晚收 = 爬行），而且日志里看不出是猜的。
        if (!targetRadiusM.isFinite() || targetRadiusM <= 0.0) return base
        if (!shipToTargetCenterM.isFinite() || shipToTargetCenterM <= 0.0) return base
        val handover = handoverDistanceM(targetRadiusM)
        if (!(handover > 0.0)) return base
        // 已经进带（比换带边界还近）：**藏不住了**。这时按上限慢下来等于把玩家钉在原地
        // （2026-12-10 模拟器实测：52 km 高度 + 预热中，T 被判成 80 s，亚光速接近几乎停住）。
        // 正确的降级是照常飞、让窗面退回 CPU 光栅 —— 与 perf §14.3 "T_MAX 是出口不是目标"同一条。
        if (shipToTargetCenterM <= handover) return base
        return timeConstantSeconds(
            remainingWarmSeconds = remainingWarmSeconds,
            centerDistanceM = shipToTargetCenterM,
            handoverDistanceM = handover,
            baseSeconds = base,
            maxSeconds = maxSeconds,
        )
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
