package com.spacetraveler.portal

/**
 * 一次穿行请求的三个阶段（[BUG-0236](../../../../docs/bugs/BUG-0236-traversal-lock-no-failure-branch.md)）。
 *
 * | 阶段 | 含义 | 门接不接受新的穿行 |
 * | --- | --- | --- |
 * | [IDLE] | 没有在途请求 | ✅ |
 * | [PENDING] | 已请求切 Stage，**还不知道成败** | ❌（保持正面呈现，避免切走前闪一帧换侧） |
 * | [COMMITTED] | 平台已接受切换（一次性，不回头） | ❌（本 rig 随 Stage 销毁） |
 */
enum class PortalTraversalPhase {
    /** 空闲：可以发起新的穿行请求。 */
    IDLE,

    /** 已发出请求、等结果：这一段可能几百毫秒，也可能永远等不到（平台拒绝 / 回调丢失）。 */
    PENDING,

    /** 切换已被平台接受：一次性提交，**不允许**回退到 [IDLE]。 */
    COMMITTED,
}

/**
 * [PortalTraversalGate.request] 的结论。
 *
 * 三个值都带"为什么"，调用方据此打日志 —— "被拒"和"已提交"必须能区分，
 * 否则一次失败会被读成一次成功（BUG-0236 的教训 1）。
 */
enum class PortalTraversalRequest {
    /** 受理：门进入 [PortalTraversalPhase.PENDING]。 */
    ACCEPTED,

    /** 已有一个在途请求：不要重复发（否则会连开两次 Stage）。 */
    ALREADY_PENDING,

    /** 已提交切换：一次性，不再受理。 */
    ALREADY_COMMITTED,
}

/**
 * 穿行请求的**纯状态机**（无 SDK、无时钟，`nowNanos` 由调用方传）。
 *
 * ## 它解决什么
 *
 * 修 BUG-0236：穿行锁原来只有"置位"，复位入口 `clearTraversalPending()` 全工程零调用点，
 * 而 Stage 切换失败**没有任何结果事件**能回到门的 rig ⇒ 一次偶发失败被固化成永久锁。
 * 本类给 PENDING 加两条出口：
 *
 * 1. **明确结果**：[onFailed] 立刻回 [PortalTraversalPhase.IDLE]（配合 `EgressStageTransition`
 *    的返回值，失败时约 0.75 s 就能重试）；
 * 2. **超时兜底**：[tick] 在 [timeoutNanos] 之后无条件回 [PortalTraversalPhase.IDLE] ——
 *    即使回调丢了（rig 已销毁 / 请求被取消 / 平台不给结果），也不会把锁留给下一帧的自己。
 *
 * ## 为什么超时是权威
 *
 * 正确性不能寄托在"谁记得回调我"。回调只是**快路径**，超时才是**唯一不依赖调用方记性**的出口。
 * 成功路径上 rig 会随 Stage 一起销毁，所以超时把它复位也没有任何副作用。
 *
 * ## 一次性提交（U9）
 *
 * [PortalTraversalPhase.COMMITTED] 之后 [onFailed] / [tick] 都不再改变状态：
 * 一次成功的穿行不该被后到的失败事件或超时"撤回"，否则会出现"已经切走了却又解锁"。
 *
 * @param timeoutNanos [PortalTraversalPhase.PENDING] 的最长存续时间（纳秒）。
 *   默认 3.0 s = `openStage` 最多 3 次 × 250 ms（`EgressStageTransition` 的重试预算）
 *   再加约 2 s 余量；见 `docs/plans/2026-12-01-paired-portal-completion-plan.md` §12。
 */
class PortalTraversalGate(
    private val timeoutNanos: Long = DEFAULT_TIMEOUT_NANOS,
) {

    /** 当前阶段。只读；只有本类的方法能改。 */
    var phase: PortalTraversalPhase = PortalTraversalPhase.IDLE
        private set

    /** 进入 [PortalTraversalPhase.PENDING] 的时刻（纳秒）；不在 PENDING 时无意义。 */
    private var pendingSinceNanos: Long = 0L

    /** 本帧是否接受新的穿行（[PortalTraversalPhase.IDLE] 才接受）。 */
    val acceptsTraversal: Boolean
        get() = phase == PortalTraversalPhase.IDLE

    /**
     * 发起一次穿行请求。
     *
     * @param nowNanos 当前时刻（纳秒，单调时钟）
     * @return [PortalTraversalRequest.ACCEPTED] 时，本对象进入 [PortalTraversalPhase.PENDING]
     *   并记住起点；其余两个值**不改状态**
     */
    fun request(nowNanos: Long): PortalTraversalRequest =
        when (phase) {
            PortalTraversalPhase.IDLE -> {
                phase = PortalTraversalPhase.PENDING
                pendingSinceNanos = nowNanos
                PortalTraversalRequest.ACCEPTED
            }
            PortalTraversalPhase.PENDING -> PortalTraversalRequest.ALREADY_PENDING
            PortalTraversalPhase.COMMITTED -> PortalTraversalRequest.ALREADY_COMMITTED
        }

    /**
     * 平台已接受切换：一次性提交。
     *
     * 幂等：重复调用仍是 [PortalTraversalPhase.COMMITTED]。
     */
    fun onStageOpened() {
        phase = PortalTraversalPhase.COMMITTED
    }

    /**
     * 切换失败 / 被取消：回 [PortalTraversalPhase.IDLE]，让同一扇门可以马上再试。
     *
     * 对 [PortalTraversalPhase.COMMITTED] **无效**（一次成功的穿行不许被后到的失败撤回）。
     *
     * @return `true` = 本次调用真的解开了锁（调用方据此打一行"已复位"）
     */
    fun onFailed(): Boolean {
        if (phase != PortalTraversalPhase.PENDING) return false
        phase = PortalTraversalPhase.IDLE
        pendingSinceNanos = 0L
        return true
    }

    /**
     * 每帧推进：PENDING 超时则无条件回 [PortalTraversalPhase.IDLE]。
     *
     * @param nowNanos 当前时刻（纳秒，单调时钟）
     * @return `true` = 这一帧发生了**超时复位**（调用方据此打日志；正常路径恒为 `false`）
     */
    fun tick(nowNanos: Long): Boolean {
        if (phase != PortalTraversalPhase.PENDING) return false
        if (nowNanos - pendingSinceNanos < timeoutNanos) return false
        phase = PortalTraversalPhase.IDLE
        pendingSinceNanos = 0L
        return true
    }

    /** 在途请求已经等了多久（毫秒，≥ 0）；不在 PENDING 时为 `0`（日志用）。 */
    fun pendingMillis(nowNanos: Long): Long {
        if (phase != PortalTraversalPhase.PENDING) return 0L
        return ((nowNanos - pendingSinceNanos) / 1_000_000L).coerceAtLeast(0L)
    }

    companion object {
        /** [PortalTraversalPhase.PENDING] 的默认上限（纳秒）：3.0 s。 */
        const val DEFAULT_TIMEOUT_NANOS: Long = 3_000_000_000L
    }
}
