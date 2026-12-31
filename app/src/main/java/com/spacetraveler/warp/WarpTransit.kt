package com.spacetraveler.warp

import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierController

/**
 * 跃迁时间线所处的阶段。
 *
 * ```
 *  IDLE ──begin──▶ ALIGNING ─0.6 s─▶ CHARGING ─3.0 s─▶ TRANSIT ─剩余 0─▶ ARRIVED
 *                     │                 │                 │
 *                     └──── abort ──────┴──── abort ──────┴──▶ IDLE（退出到超巡）
 *                                       └── 充能中越过目标 ──▶ MISSED
 * ```
 *
 * [WarpPhase.IDLE] 有两种含义，靠 [WarpTransit.target] 是否为空区分：
 * "看到了一个目标但还没推到底"与"什么都没有"。
 */
enum class WarpPhase {

    /** 没有跃迁在进行（`target != null` 表示"已锁定、等待升档"）。 */
    IDLE,

    /** 船头自动转向目标（玩家可以反向覆盖 → 取消）。 */
    ALIGNING,

    /** 3 秒对齐充能（需求明确要求的倒计时）。期间档位被挂起，不会入档。 */
    CHARGING,

    /** 已入档，在跃迁中。10 秒退出窗口打开后 [WarpTransit.countdownSeconds] 有值。 */
    TRANSIT,

    /**
     * 刚到站（剩余时间归零）的**瞬时判定**。
     *
     * 会话立刻按杆位二选一：减速过（不在越界档）→ 被行星系捕获；
     * 仍在越界档 → [WarpTransit.markOvershot] 改判"越过"，相位退回 [TRANSIT]。
     */
    ARRIVED,

    /** 充能期间就已经越过目标（近距离跃迁才会发生）。 */
    MISSED,
}

/**
 * 一帧推进后**发生了什么**。
 *
 * 为什么用事件而不是让调用方去比对前后 `phase`：
 * 调用方每次都要写"上一相位是什么"，而这个状态只有本类知道。
 * 返回事件让"入档 / 抵达"这些**一次性动作**（改档位、写落点）只发生一次。
 */
enum class WarpEvent {

    /** 什么都没变。 */
    NONE,

    /** 充能完成：调用方应把**自己挂起的那个档位**真正切上去。 */
    CHARGE_COMPLETE,

    /** 抵达目标：调用方应退出到超巡、更新所在层级（或在越界档时改判"越过"）。 */
    ARRIVED,

    /** 越过目标但没能完成充能：调用方应退出到超巡并保留在原来那一层。 */
    MISSED,

    /** 被主动取消（拉回油门 / 按确认键）。 */
    ABORTED,
}

/**
 * 跃迁时间线：**只负责时间与相位**，不碰动力学、不碰渲染、不知道星表。
 *
 * ## 职责边界（与 [com.spacetraveler.drive.TierController] 的分工）
 *
 * | 谁 | 负责 |
 * | --- | --- |
 * | `TierController` | 什么时候**想**升档（越界档 + 速度爬满） |
 * | **本类** | 升档之后**还要等多久**（对齐 0.6 s + 充能 3.0 s）、什么时候算抵达 |
 * | `FlightSession` | 把两者接起来：充能期间挂起档位迁移，完成后才真正入档 |
 *
 * 分开的理由：档位规则与跃迁时间线是两件事，改"充能几秒"不该动到"何时升档"。
 *
 * ## 线程约定
 *
 * 非线程安全，由 `FlightSession` 在 UI 线程独占调用（单一所有者）。
 *
 * ## 为什么"抵达"由剩余时间判定，而不是空间距离
 *
 * 宇宙尺度上位置会丢精度（ADR-0003 §4）。剩余时间 = 剩余距离 ÷ 当前速度，
 * 纯标量运算，跨 25 个数量级都稳定。
 *
 * ## 抵达的四道门（2026-11-02 修正）
 *
 * 需求原文的抵达流程是**四个串行的阶段**，此前只做了前两个半：
 *
 * | 阶段 | 判据 | 玩家能做什么 |
 * | --- | --- | --- |
 * | ① 等目标天体生成 | `targetReady == false` | 继续飞，HUD 写"正在加载目标天体" |
 * | ② 速度距离匹配补偿 | `targetReady` 且剩余时间 > 0 | 继续飞，HUD 写"匹配速度与距离…" |
 * | ③ **10 秒退出窗口** | ①②都满足 → 开窗，按**时间**倒计 [COUNTDOWN_SECONDS] | 拉杆 = 直接抵达；不动 = 窗口结束自动抵达 |
 * | ④ 到站判定 | 窗口结束（或窗口内拉杆） | 仍在越界档 → 越过目标；否则被捕获 |
 *
 * 旧实现把 ② 和 ③ 混成一个"剩余时间 ≤ 10 s"的条件：窗口开不开取决于**当前速度**，
 * 而退出动作本身就是减速 —— 一减速剩余时间变大，窗口立刻关掉。表现就是
 * "只有倒计时归零那一瞬间能退出"。所以 ③ 必须是一个**闩住的固定计时器**。
 */
class WarpTransit {

    /** 当前相位。只由 [setTarget] / [begin] / [tick] / [abort] / [reset] 改写。 */
    var phase: WarpPhase = WarpPhase.IDLE
        private set

    /** 当前这一**航段**锁定的目标；没有目标时为 `null`。 */
    var target: WarpTarget? = null
        private set

    /**
     * 导航显示用的目标：**玩家锁定那一刻的天文结构**。
     *
     * ## 为什么显示目标与飞行目标要分开（2026-11-15 决定）
     *
     * 分级下潜会把 [target] 换成下一级子结构（团 → 星系 → 行星系），但玩家在星图上
     * 锁的是一个**光点**：那个光点下面有多少个行星系、最后落在哪一个，他在锁定那一刻
     * 根本无从指定（也确实不该指定）。所以界面只报最初锁的那个结构名，
     * 实际落点由后台链条（[com.spacetraveler.warp.WarpLanding]）逐级解到某个行星系。
     *
     * [target] 决定船头与剩余距离，本字段只决定 HUD / 导航栏写谁。
     */
    var displayTarget: WarpTarget? = null
        private set

    /** 导航栏该显示的目标：有显示目标就用它，否则退回飞行目标。 */
    val navigationTarget: WarpTarget? get() = displayTarget ?: target

    /** 当前相位已经持续了多少秒。 */
    var phaseElapsedSeconds: Float = 0f
        private set

    /**
     * 抵达**退出窗口**还剩多少秒（只在窗口打开时非空，最大 [COUNTDOWN_SECONDS]）。
     *
     * HUD 用它显示"8.4 s 内可退出跃迁"；`null` 时不显示倒计时（不是显示 0）。
     *
     * ## 为什么不是"剩余距离 ÷ 当前速度"（2026-11-02 修正）
     *
     * 旧实现直接把 `remainingSeconds` 当倒计时：窗口是否打开依赖**当前速度**。
     * 而玩家的退出动作本身就是"拉杆减速" —— 一减速，剩余时间立刻变大，
     * 窗口在同一次操作里关掉了。表现就是"只有归零那一瞬间能退出跃迁"，
     * 其余时刻拉杆都会掉进虚空。现在窗口是一个**闩住**的 10 秒计时器，
     * 与速度无关，见 [tick]。
     */
    val countdownSeconds: Double? get() = exitWindowSecondsLeft

    /** 窗口剩余秒数（唯一真相）；`null` = 窗口还没打开。 */
    private var exitWindowSecondsLeft: Double? = null

    /**
     * 目标天体已就绪、但飞行的**时间 / 距离还没对齐**（速度距离匹配补偿阶段）。
     *
     * 需求原文：「目标星体加载完成后额外等待时间，用于匹配跃迁速度与距离的计算，
     * 此时间长度可能为0」。这个阶段不属于退出窗口，玩家在此期间拉杆**不会被捕获**。
     */
    var awaitingDistanceMatch: Boolean = false
        private set

    /** 补偿阶段还剩多少秒（= 剩余距离 ÷ 当前速度）；不在该阶段时为 `null`。 */
    var matchingSecondsLeft: Double? = null
        private set

    /** 本次锁定是否需要 3 s 充能。 */
    private var needsCharge: Boolean = false

    /** 只在最终捕获窗口前预告，不能把中继航点的剩余时间当成退出提示。 */
    private var terminalLeg = false
    val exitLeadSeconds: Double?
        get() = if (terminalLeg && phase == WarpPhase.TRANSIT) matchingSecondsLeft else null

    val preparingJump: Boolean get() = needsCharge && isChargingUp

    /** 充能进度 `0..1`（HUD 画进度环用）。 */
    val chargeProgress: Float
        get() =
            when (phase) {
                WarpPhase.CHARGING -> (phaseElapsedSeconds / CHARGE_SECONDS).coerceIn(0f, 1f)
                WarpPhase.TRANSIT, WarpPhase.ARRIVED -> 1f
                else -> 0f
            }

    /** 对齐进度 `0..1`（HUD 画"正在对准"用）。 */
    val alignProgress: Float
        get() =
            when (phase) {
                WarpPhase.ALIGNING -> (phaseElapsedSeconds / ALIGN_SECONDS).coerceIn(0f, 1f)
                WarpPhase.IDLE -> 0f
                else -> 1f
            }

    /** 是否正在对齐或充能：这两段里**不许**再触发档位迁移。 */
    val isChargingUp: Boolean
        get() = phase == WarpPhase.ALIGNING || phase == WarpPhase.CHARGING

    /** 是否已在跃迁中。 */
    val isInTransit: Boolean get() = phase == WarpPhase.TRANSIT

    /**
     * 是否已经**越过**导航目标（没减速，直接飞过去了）。
     *
     * 越过之后停留时间仍是 `TRANSIT`，但**再也到不了站**：目标在身后，
     * 当前档位的速度又不足以抵达下一个同级目标，所以玩家拉回油门只能停在虚空。
     * 见 [markOvershot] 与 `docs/design/throttle-tiers-and-warp.md` §6.4。
     */
    var overshot: Boolean = false
        private set

    /**
     * 是否正处在**可捕获窗口**里：已在跃迁途中、还没越过目标、10 秒退出窗口已打开。
     *
     * 这个窗口就是"减速到站"的动作窗口（HUD 在那时提示"松油门 / 拉杆抵达"）：
     * 窗口内退出 = 被目标行星系捕获；窗口外退出 = 停在虚空。
     */
    val isWithinCaptureWindow: Boolean
        get() = phase == WarpPhase.TRANSIT && !overshot && exitWindowSecondsLeft != null

    /**
     * 剩余时间已归零、但**目标天体还没加载好**：飞船在门口等着，不进倒计时也不到站。
     *
     * ## 为什么"加载"要成为抵达的前置（负责人 2026-11-01）
     *
     * > 全速跃迁则在目标位置天体加载完成后立刻进入跃迁完成倒计时，
     * > 最低速不降档跃迁则需要在目标天体加载完成后需要 1 小时才能完成跃迁。
     *
     * 后者是**速度标定**（`v_min = D_max ÷ 3600 s`，见 `ThrottleTier`），不需要额外代码；
     * 前者需要一道门：窗外天体是组合根抵达后才摊出来的，倒计时却按剩余时间走 ——
     * 两者不同步时，会出现"倒计时走完了，窗外还是一颗星都没有"。
     *
     * 所以倒计时与抵达都要求 [tick] 的 `targetReady` 为真。等待期间：
     * 相位仍是 [WarpPhase.TRANSIT]、倒计时为 `null`、不越过、不落点。
     * 就绪之后立刻按剩余时间续上（剩余已 ≤ 0 的话当帧就到站）。
     */
    var awaitingTargetLoad: Boolean = false
        private set

    /**
     * 把"到站"改判成"越过"：玩家到站时仍在越界档，说明他没减速。
     *
     * 只允许在刚判定 [WarpPhase.ARRIVED] 的那一刻调用（由会话在
     * `WarpEvent.ARRIVED` 分支里按杆位决定），否则会把一次真正的抵达吃掉。
     *
     * @return 是否真的改判了
     */
    fun markOvershot(): Boolean {
        if (phase != WarpPhase.ARRIVED) return false
        phase = WarpPhase.TRANSIT
        overshot = true
        exitWindowSecondsLeft = null
        awaitingTargetLoad = false
        awaitingDistanceMatch = false
        matchingSecondsLeft = null
        return true
    }

    /**
     * 越过目标之后、**升档真的发生的那一帧**把瞄准换成更大一级结构。
     *
     * ## 为什么必须在 TRANSIT 里换目标
     *
     * [setTarget] 只允许在 [WarpPhase.IDLE] 改主意（充能 3 秒里目标跳来跳去没人受得了）。
     * 而"越过之后锁更大一级"恰恰发生在跃迁途中 —— 玩家没松油门、档位往上走，
     * 目标从"前方的星系"变成"前方的星系团"。这是唯一被允许的中途换目标，
     * 所以单独开一个入口，**不放松 [setTarget] 的守卫**。
     *
     * 换目标后：清掉越过标记、剩余时间从新目标重新算（调用方负责把
     * "已飞距离"归零），相位保持 [WarpPhase.TRANSIT]，**不重新充能**。
     *
     * @param newTarget 更大一级的结构（星系 / 星系团）
     * @return 是否真的换掉了
     */
    fun relaunchTo(newTarget: WarpTarget): Boolean {
        if (phase != WarpPhase.TRANSIT || !overshot) return false
        target = newTarget
        // 越过之后重锁的是**更大一级**结构，显示目标也换成它
        displayTarget = newTarget
        overshot = false
        clearArrivalGates()
        phaseElapsedSeconds = 0f
        return true
    }

    /**
     * 抵达**航点**之后接着飞下一个子结构（团 → 星系 → 行星系，§4.1）。
     *
     * ## 为什么必须单开一个入口
     *
     * [setTarget] 只允许在 [WarpPhase.IDLE] 换目标（充能 3 秒里目标不能跳）；
     * [relaunchTo] 只允许在"越过之后升档"那个特定时机。而分级下潜发生在
     * **刚到站的那一帧**（[WarpPhase.ARRIVED]）—— 既不是 IDLE，也不是越过。
     *
     * 换目标后：清掉抵达三把门、相位回到 [WarpPhase.TRANSIT]（**不重新充能**，
     * 玩家没松过油门）、越过标记清掉。已飞距离由调用方归零（本类不持有它）。
     *
     * @param newTarget 下一级子结构（星系 / 行星系）
     * @return 是否真的续上了；相位不是 [WarpPhase.ARRIVED] 时返回 `false`
     */
    fun continueTo(newTarget: WarpTarget): Boolean {
        if (phase != WarpPhase.ARRIVED) return false
        target = newTarget
        // HUD 保留锁定时的结构名称，准星与距离跟着实际航段。
        displayTarget = displayTarget?.copy(direction = newTarget.direction, distanceLightYears = newTarget.distanceLightYears)
        overshot = false
        clearArrivalGates()
        phase = WarpPhase.TRANSIT
        phaseElapsedSeconds = 0f
        needsCharge = false
        return true
    }

    /**
     * **无目标跃迁**中重新捕获一个目标（§4.4 第 3 行："越界档自动捕获前方最近目标"）。
     *
     * 前提是目标已经被放开（[releaseOvershotTarget]）—— "朝目标跃迁中不自动重锁"
     * 这条没有被放宽：有目标时本方法返回 `false`。
     *
     * @param newTarget 新锁定的目标（由调用方按当前档的 `jumpTargetKind` 检索）
     * @return 是否真的锁上了；不在 TRANSIT / 已有目标 / 已越过时返回 `false`
     */
    fun adoptTarget(newTarget: WarpTarget): Boolean {
        if (phase != WarpPhase.TRANSIT || overshot || target != null) return false
        target = newTarget
        // 无目标跃迁里捕获到的就是这一次的新锁定，显示目标也是它
        displayTarget = newTarget
        clearArrivalGates()
        return true
    }

    /**
     * 越过目标之后**放开**锁定，进入"无目标跃迁"（§4.4 第 2 行）。
     *
     * 与 [reset] 的区别：不退出跃迁、不改相位，飞船继续以当前档与速度飞。
     * 目标清空之后 [tick] 的 `remainingSeconds == null` 分支会让时间线保持静止，
     * 直到 [adoptTarget] 重新给一个目标。
     *
     * @return 是否真的放开了；没有越过目标时返回 `false`（不允许拿它当"取消锁定"用）
     */
    fun releaseOvershotTarget(): Boolean {
        if (!overshot) return false
        target = null
        displayTarget = null
        overshot = false
        clearArrivalGates()
        return true
    }

    /** 是否有目标（含还没升档的"已锁定"）。 */
    val hasTarget: Boolean get() = target != null

    /**
     * 换一个锁定目标。
     *
     * 只在 [WarpPhase.IDLE] 生效：进入对齐之后**不能中途改主意**
     * （否则充能 3 秒里目标会跳来跳去，玩家永远不知道自己在等什么）。
     *
     * @param newTarget 新目标；`null` = 清掉锁定
     * @return 是否真的换了
     */
    fun setTarget(newTarget: WarpTarget?): Boolean {
        if (phase != WarpPhase.IDLE) return false
        if (target?.id == newTarget?.id) return false
        target = newTarget
        // 换锁 = 重新选"我要去哪一座天文结构"，显示目标跟着换
        displayTarget = newTarget
        clearArrivalGates()
        return true
    }

    /**
     * 用**同一个 id**的最新几何替换锁定目标，不动相位、不清到站闸门。
     *
     * ## 为什么不能复用 [setTarget]
     *
     * 星体的方向与距离随船位每帧变化（`systemBodyTargetsOf` 用 `SystemSkyFromCruise`
     * 的实时船位算出来），而 [setTarget] 对"同 id"直接返回 `false` —— 它表达的是
     * **换目标**（还会 `clearArrivalGates`）。锁着的那一颗要的是"还是它，只是它动了"，
     * 所以必须走这条单独的路。
     *
     * ## 不加这条路会怎样（BUG-0063）
     *
     * 锁定那一刻的 `direction` / `distanceLightYears` 留在目标里再也不变：
     * 目标光点钉在导航球面上不动，HUD 的"偏 X°"冻成一个常数。
     * 实测船位从 352 AU 飞到 363 AU（船头未变），读数一位都没变。
     *
     * @param fresh 同一 id 的最新星体目标（来自本帧的星体表）
     * @return 是否真的替换了；id 不一致、或当前没有锁定目标时返回 `false`
     */
    fun refreshLockedTargetGeometry(fresh: WarpTarget): Boolean {
        val current = target ?: return false
        if (current.id != fresh.id) return false
        target = fresh
        // 显示目标可能是同一条航段上更粗的一级（航点下潜之后），同 id 才一起刷新
        if (displayTarget?.id == fresh.id) displayTarget = fresh
        return true
    }

    /**
     * 开始跃迁时间线（对着已锁定的目标）。
     *
     * 档位由调用方自己挂起与恢复：本类只报告"充能完了"（[WarpEvent.CHARGE_COMPLETE]）。
     * 不让本类持有 `ThrottleTier` 是为了避免 `flight ⇄ warp` 循环依赖
     * （`modular-decoupling.mdc` 的依赖方向要求）。
     *
     * @param requiresCharge 是否需要 3 s 充能（"非跃迁 → 跃迁"这一跳为 true）
     * @return 是否真的开始了
     */
    fun begin(requiresCharge: Boolean): Boolean {
        if (phase != WarpPhase.IDLE || target == null) return false
        needsCharge = requiresCharge
        // 对齐永远先走：即使不需要充能，也要让玩家看清"锁的是谁"
        phase = WarpPhase.ALIGNING
        phaseElapsedSeconds = 0f
        clearArrivalGates()
        return true
    }

    /**
     * 推进一帧。
     *
     * @param deltaSeconds 距上一帧的秒数（`<= 0` 不推进）
     * @param remainingSeconds 到目标还剩多少秒；`null` = 不知道（速度为 0 / 没有目标）
     * @param targetReady 目标位置的天体**是否已经加载完成**；`false` 时不开倒计时、不到站，
     *   只把 [awaitingTargetLoad] 标起来（见该属性的注释）
     * @param exitWindowAllowed 本段终点**是否就是最终下行星系**（`true` 才开 10 s 退出窗口）。
     *   上级结构（星系团 / 星系）的到站是**航点**：那一刻要接着降档下潜，不是退出跃迁。
     *   见 [WarpEvent.ARRIVED] 与 `docs/design/galaxy-model-and-approach.md` §4.1。
     * @return 本帧发生的一次性事件，见 [WarpEvent]
     */
    fun tick(
        deltaSeconds: Float,
        remainingSeconds: Double?,
        targetReady: Boolean = true,
        exitWindowAllowed: Boolean = true,
    ): WarpEvent {
        if (deltaSeconds <= 0f || !deltaSeconds.isFinite()) return WarpEvent.NONE
        terminalLeg = exitWindowAllowed
        val delta = deltaSeconds.coerceAtMost(MAX_STEP_SECONDS)

        when (phase) {
            WarpPhase.ALIGNING -> {
                phaseElapsedSeconds += delta
                // 充能期间就已经飞过去了：只有"目标极近 + 速度极高"才会发生
                if (remainingSeconds != null && remainingSeconds < 0.0) return missed()
                if (phaseElapsedSeconds >= ALIGN_SECONDS) {
                    phaseElapsedSeconds = 0f
                    phase = if (needsCharge) WarpPhase.CHARGING else WarpPhase.TRANSIT
                }
            }

            WarpPhase.CHARGING -> {
                phaseElapsedSeconds += delta
                if (remainingSeconds != null && remainingSeconds < 0.0) return missed()
                if (phaseElapsedSeconds >= CHARGE_SECONDS) {
                    phaseElapsedSeconds = 0f
                    phase = WarpPhase.TRANSIT
                    // 走到这里说明充能刚好结束，倒计时从下一帧开始算
                    return WarpEvent.CHARGE_COMPLETE
                }
            }

            WarpPhase.TRANSIT -> {
                // 已经越过目标：不再有"到站"这回事，也不再显示倒计时
                if (overshot) {
                    awaitingTargetLoad = false
                    awaitingDistanceMatch = false
                    matchingSecondsLeft = null
                    exitWindowSecondsLeft = null
                    return WarpEvent.NONE
                }
                // ---- ① 窗口已打开：只按**时间**走，与速度、距离全部无关 ----
                // 这一段的语义是"飞船已经停在目标门口，10 秒内拉杆就是到站"。
                // 玩家会在这里减速甚至停车（剩余时间会变 null / 变大），所以窗口一旦打开
                // 就绝不能再拿"距离 ÷ 当前速度"重算，否则减速这个动作本身就把窗口关掉了。
                val windowLeft = exitWindowSecondsLeft
                if (windowLeft != null) {
                    awaitingTargetLoad = false
                    awaitingDistanceMatch = false
                    matchingSecondsLeft = null
                    val next = windowLeft - delta
                    if (next <= 0.0) {
                        phase = WarpPhase.ARRIVED
                        exitWindowSecondsLeft = 0.0
                        return WarpEvent.ARRIVED
                    }
                    exitWindowSecondsLeft = next
                    return WarpEvent.NONE
                }
                if (remainingSeconds == null) {
                    awaitingTargetLoad = false
                    return WarpEvent.NONE
                }
                // ---- ② 目标天体还没装好：门关着，不开窗口、不判到站 ----
                awaitingTargetLoad = !targetReady
                if (!targetReady) {
                    awaitingDistanceMatch = false
                    matchingSecondsLeft = null
                    return WarpEvent.NONE
                }
                // ---- ③ 装好了但"飞行时间还不满足当前速度与距离的计算"：补偿阶段 ----
                if (remainingSeconds > 0.0) {
                    awaitingDistanceMatch = true
                    matchingSecondsLeft = remainingSeconds
                    return WarpEvent.NONE
                }
                // ---- ④ 两个前提都满足：本段终点到了 ----
                // 本帧只开窗（HUD 立刻显示 10.0 s），倒计时从下一帧开始减
                awaitingDistanceMatch = false
                matchingSecondsLeft = null
                if (exitWindowAllowed) {
                    exitWindowSecondsLeft = COUNTDOWN_SECONDS
                    return WarpEvent.NONE
                }
                // 航点：**不开窗口**，直接判到站，让调用方降档转向下一级子结构。
                // 旧实现无论哪一级只要剩余归零就开窗，于是团 / 星系的到站被当成"终点"，
                // 玩家在最高档就看到 10 s 倒计时，拉杆跳出后落在虚空（2026-11-15 修正）。
                exitWindowSecondsLeft = null
                phase = WarpPhase.ARRIVED
                return WarpEvent.ARRIVED
            }

            WarpPhase.IDLE, WarpPhase.ARRIVED, WarpPhase.MISSED -> Unit
        }
        return WarpEvent.NONE
    }

    /**
     * 主动取消跃迁（拉回油门 / 按确认键）。
     *
     * 铁律：**取消也落在超巡**（方案 §7.1），由调用方负责切档。
     *
     * @param retainTarget `true` = **保留锁定**（中途跳出跃迁，目标还在前方）。
     *   目标锁定的解除只有三条路：手动解除、抵达目的地、错过目的地（2026-11-15 决定）。
     *   半路拉杆退出不是其中任何一条，所以旧实现"abort 顺手清目标"会把玩家的锁定偷走 ——
     *   跳出后重新推杆还得再锁一次。
     * @return 是否真的取消了一个进行中的跃迁
     */
    fun abort(retainTarget: Boolean = false): Boolean {
        if (phase != WarpPhase.ALIGNING && phase != WarpPhase.CHARGING && phase != WarpPhase.TRANSIT) {
            return false
        }
        val keptTarget = if (retainTarget) target else null
        val keptDisplayTarget = if (retainTarget) displayTarget else null
        resetToIdle()
        target = keptTarget
        displayTarget = keptDisplayTarget
        return true
    }

    /** 清空（抵达 / 错过之后调用，让下一个目标可以重新锁定）。 */
    fun reset() {
        resetToIdle()
    }

    /** 把相位拨回 IDLE 并清掉目标相关的一切。 */
    private fun resetToIdle() {
        phase = WarpPhase.IDLE
        target = null
        displayTarget = null
        overshot = false
        awaitingTargetLoad = false
        phaseElapsedSeconds = 0f
        clearArrivalGates()
        needsCharge = false
    }

    /**
     * 清掉抵达相关的三把门：加载等待、速度距离补偿、10 秒退出窗口。
     *
     * 三者在语义上是一串前置条件，任何"换目标 / 重新开始 / 抵达 / 越过 / 被取消"
     * 都必须一起清 —— 只清一部分会留下"窗口还开着但目标已经换了"这种幽灵状态。
     */
    private fun clearArrivalGates() {
        awaitingTargetLoad = false
        awaitingDistanceMatch = false
        matchingSecondsLeft = null
        exitWindowSecondsLeft = null
    }

    /** 记一次"越过目标"。 */
    private fun missed(): WarpEvent {
        phase = WarpPhase.MISSED
        clearArrivalGates()
        return WarpEvent.MISSED
    }

    /**
     * 跃迁时间线此刻的**结构化状态**（不给措辞）。
     *
     * 说得清"现在在等什么"比说得漂亮重要：玩家在充能时最想知道的是"还要几秒"。
     * 那句话由 `readout.ReadoutTexts.warpStatus` 按界面语言渲染；
     * 日志仍取中文那一份（`readout.statusText()` 扩展）。
     */
    fun status(): WarpStatus =
        WarpStatus(
            phase = phase,
            targetName = navigationTarget?.name,
            // 星体只能锁定、不能跃迁（`WarpTargetKind.isCelestialBody`）：
            // 写成"推到底升档"会让玩家推杆后以为控件失灵
            targetIsCelestialBody = target?.kind?.isCelestialBody == true,
            secondsLeft =
                when (phase) {
                    WarpPhase.ALIGNING -> (ALIGN_SECONDS - phaseElapsedSeconds).toDouble()
                    WarpPhase.TRANSIT -> exitWindowSecondsLeft
                    else -> null
                },
            elapsedSeconds = phaseElapsedSeconds.toDouble(),
            totalSeconds = CHARGE_SECONDS.toDouble(),
            overshot = overshot,
            awaitingTargetLoad = awaitingTargetLoad,
            awaitingDistanceMatch = awaitingDistanceMatch,
            matchingSecondsLeft = matchingSecondsLeft,
        )

    /** 状态文本里的目标名：优先显示最初锁定的天文结构（见 [displayTarget]）。 */
    private fun displayNameOf(fallback: String = ""): String = navigationTarget?.name ?: fallback

    companion object {

        /**
         * 船头自动对准目标的时间（秒）。
         *
         * 0.6 s 取方案 §6.3 区间 0.4–1.2 s 的中间：太短像瞬移（玩家反应不过来自己
         * 已经被转过去了），太长会以为卡住。玩家在这段时间里反向推杆即可取消。
         */
        const val ALIGN_SECONDS = 0.6f

        /**
         * 充能时长（秒）：**需求明确要求 3 秒**，不是可调手感参数。
         *
         * 它是"升档要确认"的物理体现：3 秒足够看清目标名与距离，
         * 也短到不会被读成卡顿。
         */
        const val CHARGE_SECONDS = 3.0f

        /** 抵达倒计时窗口（秒）：需求原文"10 秒退出倒计时"。 */
        const val COUNTDOWN_SECONDS = 10.0

        /** 单步最大 dt（秒），与 `FlightDynamics.MAX_STEP_SECONDS` 同值。 */
        const val MAX_STEP_SECONDS = 0.1f

        /** 秒数文本：一位小数。 */
        fun formatSeconds(seconds: Float): String =
            String.format(java.util.Locale.US, "%.1f s", seconds.coerceAtLeast(0f))

        /** 秒数文本（`Double` 版本）：一位小数。 */
        fun formatSeconds(seconds: Double): String =
            String.format(java.util.Locale.US, "%.1f s", seconds.coerceAtLeast(0.0))
    }
}
