package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import kotlin.math.sqrt
import com.spacetraveler.drive.ThrottleTier

/**
 * 行星系内**超巡语义船位**（相对主星，单位 AU）。
 *
 * ## 为什么需要这一层
 *
 * `FlightState.positionMeters` 只服务 HUD 里程，不进星空渲染。系内要「飞向行星」，
 * 必须有一份相对主星的可积分位置，才能重算窗外方向与半角（见 [SystemSkyFromCruise]）。
 *
 * ## 坐标约定
 *
 * - 原点 = 主星中心
 * - +Z = 到站时船头朝向的反方向（船在 −Z 一侧看着主星，与 Stage「−Z 前方」一致的本地系）
 * - 到站初始化：船在 `(0, 0, −arrivalDistanceAu)`，朝向主星（+Z）
 *
 * 这是**显示/导航用的语义平面**，不是完整开普勒轨道积分；**公转相位恒定、不随时间演化**
 * （2026-11-22 A8-② 拍板，理由与替代条件见 `docs/design/planetary-orbit-model.md` §5）。
 *
 * @param xAu 相对主星 X（AU）
 * @param yAu 相对主星 Y（AU）
 * @param zAu 相对主星 Z（AU）
 */
data class SystemCruiseState(
    val xAu: Double,
    val yAu: Double,
    val zAu: Double,
) {

    /** 到主星的距离（AU）。 */
    fun distanceToStarAu(): Double = sqrt(xAu * xAu + yAu * yAu + zAu * zAu)

    /**
     * 船在系内局部坐标系下的位置向量（AU）。
     *
     * 与 [Vec3] 同形，供方向归一化使用；分量是 float 投影，距离真值仍用 Double。
     */
    fun positionAu(): Vec3 = Vec3(xAu.toFloat(), yAu.toFloat(), zAu.toFloat())

    /**
     * 船在系内局部坐标系下的位置（AU，**双精度**）。
     *
     * 为什么必须有：30 AU 处 `Float` 的 ULP ≈ 3.6×10⁻⁶ AU ≈ **540 km**。
     * 窗外角径 / 逼停距离要在这个尺度上和"离地 5 m"的判据共存（`SurfaceContact`），
     * 用 Float 相减等于在 540 km 的噪声里找信号 —— 表现为"远日行星的角径忽大忽小"
     * 或"逼停高度随机"（缺口 #33、§3.1 远距 Float）。
     *
     * @return 与 [xAu] / [yAu] / [zAu] 同值的双精度向量
     */
    fun positionAuDouble(): DoubleVec3 = DoubleVec3(xAu, yAu, zAu)

    /**
     * 沿船头方向推进一段超巡位移。
     *
     * @param headingLocal 船头在系内局部系的单位方向（到站时为 +Z）
     * @param distanceAu 本帧走过的距离（AU，**可正可负**：负 = 倒车）
     * @return 新船位；位移为零或非有限时返回 this
     */
    fun advance(headingLocal: Vec3, distanceAu: Double): SystemCruiseState {
        // 判据必须容许**负位移**：超巡与亚光速都有倒车（`ThrottleTier.hasReverseSpeed`），
        // `reverseSpeedKmPerSecond` 返回负值、`distanceAuOf` 原样保留符号。
        // 旧判据 `> 0.0` 把倒车当成非法输入直接丢弃 ⇒ HUD 速度显示为负、窗外完全静止（BUG-0068）。
        if (distanceAu == 0.0 || !distanceAu.isFinite()) return this
        val h = headingLocal.normalized()
        if (h.lengthSquared() < 0.5f) return this
        return SystemCruiseState(
            xAu = xAu + h.x * distanceAu,
            yAu = yAu + h.y * distanceAu,
            zAu = zAu + h.z * distanceAu,
        )
    }

    companion object {

        /**
         * 到站停靠：船在主星正前方 [arrivalDistanceAu] 处，局部 −Z。
         *
         * @param arrivalDistanceAu 抵达距离（AU，> 0）
         */
        fun dockedAt(arrivalDistanceAu: Double): SystemCruiseState {
            val d = if (arrivalDistanceAu.isFinite() && arrivalDistanceAu > 0.0) arrivalDistanceAu else 0.1
            return SystemCruiseState(0.0, 0.0, -d)
        }

        /**
         * 光速换算：1 c ≈ 多少 AU/s。
         *
         * 1 AU = 149_597_870.7 km；c = 299_792.458 km/s ⇒ AU/s ≈ 0.002004。
         */
        const val AU_PER_SECOND_AT_C = 299_792.458 / 149_597_870.7

        /**
         * 把超巡前进速度（km/s）换成本帧位移（AU）。
         *
         * @param forwardKmPerSecond 前进速度（km/s）
         * @param deltaSeconds 帧时长（秒）
         */
        fun distanceAuOf(forwardKmPerSecond: Double, deltaSeconds: Double): Double {
            if (!(deltaSeconds > 0.0) || !forwardKmPerSecond.isFinite()) return 0.0
            val cFraction = forwardKmPerSecond / 299_792.458
            return cFraction * AU_PER_SECOND_AT_C * deltaSeconds
        }

        /**
         * 引力井限速：贴近落点时压低本帧语义位移，避免超巡标称速度（最高约 2001c）
         * 在一帧内把船从 14° 半角甩到远点（只剩轨道环 + 像素级 impostor）。
         *
         * 参考 Elite Dangerous 公开玩法形状（靠近恒星自动限速），**不**抄其数值表。
         * 在 [arrivalDistanceAu] 附近：每秒最多移动约 5% 落点距；越远越放开到请求位移。
         *
         * ## 只限幅度，不丢符号
         *
         * 限速是"每帧能走多远"，与往哪个方向走无关。倒车（负位移）同样要被井限速，
         * 但符号必须原样带出 —— 旧实现对负值直接 `return 0.0`，
         * 于是倒车时船位完全不动（BUG-0068）。
         *
         * @param requestedAu 本帧原始请求位移（AU，**可正可负**：负 = 倒车）
         * @param distanceToStarAu 当前到主星距离（AU）
         * @param arrivalDistanceAu 到站落点距（AU，> 0）
         * @param deltaSeconds 帧时长（秒）
         * @return 限速后的位移（AU，与 [requestedAu] 同号；输入为零 / 非有限时返回 0）
         */
        fun gravityWellCappedStepAu(
            requestedAu: Double,
            distanceToStarAu: Double,
            arrivalDistanceAu: Double,
            deltaSeconds: Double,
        ): Double {
            if (requestedAu == 0.0 || !requestedAu.isFinite()) return 0.0
            if (!(deltaSeconds > 0.0) || !distanceToStarAu.isFinite()) return requestedAu
            if (!(arrivalDistanceAu > 0.0) || !arrivalDistanceAu.isFinite()) return requestedAu
            val proximity = (distanceToStarAu / arrivalDistanceAu).coerceAtLeast(0.0)
            // 5× 落点距以内按井限速；以外不截断（深空超巡）
            if (proximity >= GRAVITY_WELL_FREE_PROXIMITY) return requestedAu
            // 井底：每秒 ≤ 落点距 × 5%；随 proximity 线性放到「自由」门槛
            val nearCapPerSec = arrivalDistanceAu * GRAVITY_WELL_NEAR_FRACTION_PER_SEC
            val t = (proximity / GRAVITY_WELL_FREE_PROXIMITY).coerceIn(0.0, 1.0)
            val capPerSec = nearCapPerSec + (nearCapPerSec * 40.0 - nearCapPerSec) * t
            val cappedMagnitude = kotlin.math.min(kotlin.math.abs(requestedAu), capPerSec * deltaSeconds)
            return if (requestedAu < 0.0) -cappedMagnitude else cappedMagnitude
        }

        /**
         * 超过该「落点距倍数」后不再截断超巡语义位移。
         *
         * 5×：抵达半角 14° → 约 2.8° 仍可能走真球；再远才允许全速离开。
         */
        const val GRAVITY_WELL_FREE_PROXIMITY = 5.0

        /**
         * 井底每秒最多走过落点距的比例。
         *
         * 0.05 ⇒ 约 20 s 才明显离开 14° 观景带，留给抵达逼近动画与玩家松杆。
         */
        const val GRAVITY_WELL_NEAR_FRACTION_PER_SEC = 0.05
    }
}
