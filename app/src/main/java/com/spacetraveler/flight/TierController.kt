package com.spacetraveler.flight

/**
 * 档位状态机：**决定"这一帧该在哪个档"**。
 *
 * ## 职责边界（为什么单独一个类）
 *
 * | 谁 | 负责 |
 * | --- | --- |
 * | [ThrottleLever] | 档内：滑块行程 → 本档速度（纯函数） |
 * | **本类** | 档间：什么时候升档 / 降档（有状态，但**不碰动力学**） |
 * | [FlightDynamics] | 把目标速度积分成实际速度与位置 |
 *
 * 三者分开之后，"改手感"（曲线）、"改规则"（何时升档）、"改积分"（响应快慢）
 * 可以分别改、分别测。混在一起时，调一条曲线就会意外改变升档时机。
 *
 * ## 五条硬规则里本类负责的三条
 *
 * 1. **升档要确认，降档自动**：升档必须把滑块推到越界档**并且**速度真的爬满本档上限；
 *    降档只要把滑块拉到降档档位，不要求速度条件。
 * 2. **跃迁档之间升档不重新充能**：本类只在"非跃迁 → 跃迁"这一跳请求充能
 *    （[TierTransition.requiresCharge]），跃迁档之间不需要。
 * 3. **最高档不再升档**：[ThrottleTier.JUMP_CLUSTER] 到顶就停。
 * 4. **天体干扰范围内不升档**：`upshiftBlocked` 由组合根按最近天体表面高度算出
 *    （见 `SurfaceProximity.blocksUpshift`）。降档不受影响 —— 这条闸门只挡"加速"。
 *
 * ## 本类不知道的事
 *
 * 目标检索、跃迁时间线（充能 3 s / 退出 10 s）、落点选择 —— 那些在 M3 的
 * `WarpTransit` 里。本类只输出"该升到哪一档"，**不决定"什么时候真正进入跃迁"**。
 *
 * ## 线程约定
 *
 * 非线程安全，由 `FlightSession` 在 UI 线程独占调用（单一所有者）。
 *
 * @param initialTier 起始档位；默认亚光速
 */
class TierController(initialTier: ThrottleTier = ThrottleTier.SUBLIGHT) {

    /** 当前档位。只由 [advance] / [force] 改写。 */
    var tier: ThrottleTier = initialTier
        private set

    /**
     * 已在越界档"按住"了多久（秒，且速度已经爬满）。
     *
     * 离开越界档 / 速度掉下阈值 / 刚升过档时清零。界面可以拿它画升档进度条，
     * 日志用它证明"升档不是一推就发生"。
     */
    var overdriveHoldSeconds: Float = 0f
        private set

    /**
     * 已在降档档位停留了多久（秒）。
     *
     * 与 [overdriveHoldSeconds] 对称：升档要按住，降档也要**逐级**降。
     * 2026-11-01 实测缺陷：杆一拉到 0，四档会在 55 ms 内连降到底
     * （日志：`JUMP_CLUSTER → JUMP_GALAXY → JUMP_SYSTEM → SUPERCRUISE → SUBLIGHT`，
     * 时间戳跨度 15:46:01.481 → .536），玩家看不到任何"降档过程"，
     * 与设计文档里的"降档档位（1 s 过渡）"不符。
     */
    var downshiftHoldSeconds: Float = 0f
        private set

    /** 越界档按住进度 `0..1`（相对 [OVERDRIVE_DWELL_SECONDS]）。界面画进度条用。 */
    fun overdriveHoldFraction(): Float =
        (overdriveHoldSeconds / OVERDRIVE_DWELL_SECONDS).coerceIn(0f, 1f)

    /**
     * 推进一帧，返回本帧的档位迁移结果。
     *
     * 迁移是**即时**的（本帧就生效）：速度的变化交给 [FlightDynamics] 的加速度斜坡，
     * 所以视觉上仍然是"冲上去"而不是瞬移。
     *
     * ## 升档为什么要"按住"
     *
     * 只要求"推到越界档 + 速度爬满"时，一次推到底会把五档一口气升完
     * （每档只要约 2 s 加速），玩家根本没有"我在选择进入哪一档"的感觉。
     * 所以额外要求**在越界档连续停留 [OVERDRIVE_DWELL_SECONDS]**：
     * 速度爬满之后还要再按住一会儿，升档才是刻意动作。松手 / 退回行程即清零重来。
     *
     * @param leverPosition 推力滑块位置 `0..1`
     * @param forwardSpeedKmPerSecond **当前**前进速度（km/s，带符号）。
     *   用实际速度而不是目标速度判断升档：滑块已经推到越界档但船还在加速时不该立刻升档
     * @param deltaSeconds 本帧秒数；`<= 0` 只判降档与规则，不累计按住时间
     * @param upshiftBlocked `true` = 本帧**禁止升档**（天体干扰范围内）。
     *   降档不受影响；按住时长会被清零，所以离开干扰范围后要重新按住一档的时间。
     * @return 迁移结果；没变化时 [TierTransition.NONE]
     */
    fun advance(
        leverPosition: Float,
        forwardSpeedKmPerSecond: Double,
        deltaSeconds: Float,
        upshiftBlocked: Boolean = false,
    ): TierTransition {
        val from = tier
        val position = leverPosition.coerceIn(0f, 1f)

        // 降档优先：滑块在降档档位就一律往下走，不再考虑升档条件。
        // 但要**逐级**降：先在降档档位停留 [DOWNSHIFT_STEP_SECONDS] 才走一档，
        // 否则杆一拉到底会在一帧之内连降四档（实测 55 ms），玩家看不到过程。
        if (ThrottleLever.isDownshiftRequested(from, position)) {
            overdriveHoldSeconds = 0f
            if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
                downshiftHoldSeconds += deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS)
            }
            // 容差是必要的：60 帧 × (1/60f) 的浮点累加可能得到 0.99999，
            // 差这一丁点就要多等一帧，读起来像"按住一秒没反应"。
            if (downshiftHoldSeconds + HOLD_TIME_EPSILON_SECONDS < DOWNSHIFT_STEP_SECONDS) {
                return TierTransition.NONE
            }
            // 一档走完清零：下一档要重新按住一秒，代价与"一档一秒"一致
            downshiftHoldSeconds = 0f
            val to = lower(from)
            if (to != from) {
                tier = to
                return TierTransition(
                    from = from,
                    to = to,
                    reason = TierShiftReason.DOWN_LEVER,
                    requiresCharge = false,
                    speedAtShiftKmPerSecond = forwardSpeedKmPerSecond,
                )
            }
            return TierTransition.NONE
        }
        // 离开降档档位就清零：下一次拉下来要重新按住
        downshiftHoldSeconds = 0f

        // 升档：必须同时满足"推到越界档"与"速度已爬满本档"（规则 1）
        if (!ThrottleLever.isOverdrive(position)) {
            overdriveHoldSeconds = 0f
            return TierTransition.NONE
        }
        // 天体干扰范围内禁止升档（规则 6）。按住时长清零：这个闸门是"整段按住都不算数"，
        // 不是"暂停计数"——否则玩家可以在范围边缘按住 1.7 s、飞出去的瞬间立刻升档。
        if (upshiftBlocked) {
            overdriveHoldSeconds = 0f
            return TierTransition.NONE
        }
        val band = from.speedBandKmPerSecond()
        if (forwardSpeedKmPerSecond < band.max * UPSHIFT_SPEED_FRACTION) {
            // 还没爬满：越界档这一帧只是把速度顶在上限，不升档（也不累计按住时间）
            overdriveHoldSeconds = 0f
            return TierTransition.NONE
        }
        // 最高档到顶就停（规则 5）
        val to = higher(from) ?: run {
            overdriveHoldSeconds = 0f
            return TierTransition.NONE
        }
        if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
            overdriveHoldSeconds += deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS)
        }
        if (overdriveHoldSeconds < OVERDRIVE_DWELL_SECONDS) return TierTransition.NONE

        // 按住时间够长了：真的升档。计数清零，下一档要重新按住
        overdriveHoldSeconds = 0f
        tier = to
        // 只有"非跃迁 → 跃迁"这一跳要充能（规则 2）
        val requiresCharge = !from.isJump && to.isJump
        return TierTransition(
            from = from,
            to = to,
            reason = TierShiftReason.OVERDRIVE_UPSHIFT,
            requiresCharge = requiresCharge,
            speedAtShiftKmPerSecond = forwardSpeedKmPerSecond,
        )
    }

    /**
     * 把档位直接摆到某个档（调试、跃迁落点、异常恢复用）。
     *
     * 不检查迁移规则：这是"宣布事实"，不是"请求迁移"。产品流程里不要用它代替 [advance]。
     *
     * @param newTier 目标档位
     */
    fun force(newTier: ThrottleTier) {
        tier = newTier
        overdriveHoldSeconds = 0f
    }

    companion object {

        /**
         * 升档所需的"速度达标比例"。
         *
         * 0.97 而不是 1.0：斜坡虽然能精确到达目标，但"这一帧刚踏到"与"上一帧还差一点"
         * 之间只有一帧的窗口，要求 1.0 会在帧率抖动时错过；留 3% 余量让判定稳定。
         */
        const val UPSHIFT_SPEED_FRACTION = 0.97

        /**
         * 升档需要在越界档**连续按住**的时间（秒）。
         *
         * 1.8 s 的依据：亚光速满行程按 `AccelerationModel.FULL_RAMP_SECONDS = 2.6 s`
         * 爬满，再加 1.8 s 才升档 —— 一档约 4.4 s，五档跑到最高约 22 s。
         * 旧的"爬满就升"约 2 s 一档、10 s 到顶，玩家反馈"升档太快"。
         * 调到 0.8 s 会重新变成连喷，调到 4 s 会让人以为杆失灵（没有任何反馈）。
         */
        const val OVERDRIVE_DWELL_SECONDS = 1.8f

    /**
     * "按住时长"判定的浮点容差（秒）。
     *
     * 按 60 fps 逐帧累加 `1/60f` 时，1 s 往往得到 `0.99999…`，与 1.0 差一个 ULP。
     * 不留容差就要多等一帧才降档，表现为"按住一秒没反应"。
     */
    private const val HOLD_TIME_EPSILON_SECONDS = 1e-3f

    /**
     * 每降一档需要在降档档位**连续停留**的时间（秒）。
         *
         * 1 s 来自设计文档「降档档位（1 s 过渡）」。
         * 缺陷背景（2026-11-01 实测）：不加这个门槛时，杆一拉到底会在 **55 ms** 内连降四档，
         * 每帧降一档，玩家完全看不到"我现在在哪一档"，而且速度来不及跟着变
         * （日志里四次迁移的判定速度全是 1.201e+20 km/s，一次都没降下来）。
         *
         * 取 1 s 而不是 1.8 s（升档的按住时长）：降档是回到安全态，允许更快；
         * 但必须慢到"一眼能看见档位在往下走"。
         */
        const val DOWNSHIFT_STEP_SECONDS = 1f

        /** 下一档（降一档）；已是最低档时返回原档（不变）。 */
        fun lower(tier: ThrottleTier): ThrottleTier =
            ThrottleTier.entries.getOrNull(tier.ordinal - 1) ?: tier

        /** 上一档（升一档）；已是最高档时返回 `null`。 */
        fun higher(tier: ThrottleTier): ThrottleTier? =
            ThrottleTier.entries.getOrNull(tier.ordinal + 1)
    }
}

/** 档位迁移的原因（日志 / HUD 提示用）。 */
enum class TierShiftReason {

    /** 没有迁移。 */
    NONE,

    /** 滑块推到越界档且速度爬满 → 升一档。 */
    OVERDRIVE_UPSHIFT,

    /** 滑块拉到降档档位 → 降一档。 */
    DOWN_LEVER,
}

/**
 * 一帧的档位迁移结果。
 *
 * @param from 迁移前档位
 * @param to 迁移后档位（与 [from] 相同表示没迁移）
 * @param reason 原因
 * @param requiresCharge 这次升档是否需要 3 s 对齐充能（只有"非跃迁 → 跃迁"为 true）
 * @param speedAtShiftKmPerSecond 判定迁移那一刻的**实际前进速度**（km/s）。
 *   必须记录判定时值，不能用"这一帧结束后的状态"去读：升档后速度会立刻朝新档目标冲，
 *   读帧末值会让日志写出"亚光速 → 超巡，迁移时速度 5 亿 km/s"这种自相矛盾的数字。
 */
data class TierTransition(
    val from: ThrottleTier,
    val to: ThrottleTier,
    val reason: TierShiftReason,
    val requiresCharge: Boolean,
    val speedAtShiftKmPerSecond: Double = 0.0,
) {

    /** 这一帧档位是否真的变了。 */
    val changed: Boolean get() = from != to

    companion object {
        /** 没有迁移。 */
        val NONE =
            TierTransition(
                from = ThrottleTier.SUBLIGHT,
                to = ThrottleTier.SUBLIGHT,
                reason = TierShiftReason.NONE,
                requiresCharge = false,
            )
    }
}
