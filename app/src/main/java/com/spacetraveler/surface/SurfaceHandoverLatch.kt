package com.spacetraveler.surface

/**
 * **T1 球面代理 → T2 窗面贴图**的接管判定，带"进带时锁定阈值"。
 *
 * ## 为什么需要一个有状态的判定器
 *
 * T2 的接管阈值不是一个固定角：它是"球面代理还能保角径的上限"
 * （`CelestialDepthCompression.maxFaithfulHalfAngleDeg`），而这个上限取决于
 * **眼到窗的距离** —— 玩家在房间里往前走 0.5 m，阈值就会从 27.7° 抬到 31.3°。
 *
 * 于是"站在临界角上来回走两步"就会在 T1 / T2 之间反复硬切：
 * 阈值漂移（≈ 3.6°/0.5 m）与消抖带宽（`BAND_HYSTERESIS_DEG` = 2°）是同一量级。
 * 而走动只应影响"眼到窗的舒适度"，不该改变"该用哪种画法"。
 *
 * 所以：**决定进带的那一刻把阈值锁住**，整个 T2 期间都用这个锁定的值判退出；
 * 退出后才重新按当前房间尺度取样。下一次下降（换一颗天体 / 重新逼近）会重新锁一次。
 *
 * ## 为什么做成类而不是两个字段
 *
 * 锁定 / 退出 / 重新进带是三条互相依赖的状态转移，散在组合根里最容易漏掉
 * "退出时没清锁"。这里把它变成可 JVM 单测的纯状态机（`SurfaceHandoverLatchTest`）。
 *
 * ## 线程约束
 *
 * 只由组合根的单一线程每帧调用（`modular-decoupling.mdc` §三：单一所有者）。
 *
 * @param hysteresisDeg 退出回滞（度）。进入要 `角度 ≥ 阈值`，退出要 `角度 < 阈值 − 回滞`。
 */
class SurfaceHandoverLatch(
    private val hysteresisDeg: Double = SurfaceBandSpec.BAND_HYSTERESIS_DEG,
) {

    /** 本帧是否处于 T2（由 [update] 写）。 */
    var isActive: Boolean = false
        private set

    /**
     * 进带时锁定的接管阈值（度）；`null` = 还没锁（不在带内）。
     *
     * 对外只读：日志需要打印"这次用的是哪个阈值"，测试需要断言锁定真的发生了。
     */
    var latchedEnterDegrees: Double? = null
        private set

    /**
     * 推进一帧。
     *
     * @param liveEnterDegrees 本帧按房间尺度算出的接管阈值（度）
     * @param halfAngleDegrees 本帧最宽天体的**物理**半角（度）
     * @return 本帧是否在 T2 带内（与 [isActive] 相同）
     */
    fun update(liveEnterDegrees: Double, halfAngleDegrees: Double): Boolean {
        val latched = latchedEnterDegrees
        if (latched == null) {
            isActive = halfAngleDegrees >= liveEnterDegrees
            if (isActive) latchedEnterDegrees = liveEnterDegrees
            return isActive
        }
        // 带内：只认**锁定值**。走动 / 站位变化不再改变"该用哪种画法"。
        isActive = halfAngleDegrees >= latched - hysteresisDeg
        if (!isActive) latchedEnterDegrees = null
        return isActive
    }

    /** 强制退出（天体消失 / 着色器构造失败 / 场景拆掉）：清锁，下一次重新取样。 */
    fun reset() {
        isActive = false
        latchedEnterDegrees = null
    }

    /**
     * 本帧实际生效的进入阈值（度）：带内是锁定值，带外是实时值。
     *
     * 只用于日志与"退出阈值"的显示，不参与判定 —— 判定在 [update] 里一次算完。
     *
     * @param liveEnterDegrees 本帧按房间尺度算出的接管阈值（度）
     */
    fun effectiveEnterDegrees(liveEnterDegrees: Double): Double =
        latchedEnterDegrees ?: liveEnterDegrees
}
