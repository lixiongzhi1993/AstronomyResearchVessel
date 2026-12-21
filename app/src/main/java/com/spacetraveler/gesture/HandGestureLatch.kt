package com.spacetraveler.gesture

/**
 * **一只手的**手势 / 目标锁存状态（`docs/design/interaction-arbitration.md` §4.7）。
 *
 * ## 为什么必须是"每手一份"
 *
 * 玩家有两只手，两只手可以同时各做一件事（一手掐捏点唱片、一手握拳扶平板）。
 * 旧的 `HandOwnership` 是**全局单一控制手**，同一时刻只有一只手能驱动抓握 ——
 * 那是"一只手抓握键"时代的产物。需求（2026-12-11）明确"一只手同一时间只能抓握一个物体"，
 * 反过来说就是**两只手各自都有一次机会**。
 *
 * @param kind 这只手当前的手势；`null` = 无手势
 * @param targetId 已锁存的目标；`null` = 有手势但手上没有东西
 * @param heldSinceSeconds 当前手势的起点（秒，调用方时钟）：只用于诊断与"这次握了多久"
 * @param pinchEndedAtSeconds 最近一次掐捏结束的时刻（秒）；`NaN` = 还没掐过。
 *   用途见 [HandGestureLatch] 的"掐捏后抑制握拳"。
 * @param abandonedThisGesture 本次手势里是否**已经**放掉过一个目标。
 *   为 `true` 时不许再采纳新目标（需求原话「一旦抓握，在手势变化之前抓握目标不会改变」）。
 */
data class HandGestureLatchState(
    val kind: GestureKind? = null,
    val targetId: String? = null,
    val heldSinceSeconds: Double = 0.0,
    val pinchEndedAtSeconds: Double = Double.NaN,
    val abandonedThisGesture: Boolean = false,
) {
    /** 这只手目前是否正握着一个目标。 */
    val hasTarget: Boolean get() = targetId != null
}

/**
 * 一次锁存推进的**事件**（日志与单测用；状态本身见 [HandGestureLatchState]）。
 */
enum class LatchEvent {

    /** 没有手势：什么都没发生（张掌 / 剑指 / 无数据）。 */
    IDLE,

    /** 手势换了（或从无到有），并且分配到了目标。 */
    ADOPTED,

    /** 手势换了，但本帧没有够得到的目标。 */
    ADOPTED_EMPTY,

    /** 手势没变，目标保持（锁存连续性）。 */
    HELD,

    /** 锁存的目标不再够得到 / 不再接受这种手势 → 放掉，且**不**改抓别的。 */
    RELEASED,

    /** 掐捏刚结束、握拳键还在保持期内 → 本次握拳被忽略（防两种手势串扰）。 */
    SUPPRESSED,
}

/**
 * 一次推进的完整结果。
 *
 * @param state 推进之后的状态
 * @param event 发生了什么
 */
data class LatchResult(
    val state: HandGestureLatchState,
    val event: LatchEvent,
)

/**
 * 单手**手势状态机 + 目标锁存**（纯函数、零 SDK、时间由调用方注入）。
 *
 * ## 三条规则（对应需求原话）
 *
 * 1. **一只手同一时刻只有一种状态** —— 输入是 [GestureKind]（已由 [GestureKind.resolve]
 *    压成唯一值），本类不会在两种手势之间"各做一半"。
 * 2. **一旦抓握，手势变化之前目标不变** —— 手势不变期间，只要锁存目标还能被
 *    [GestureRouting] 找到（`LATCH_CONTINUITY`），这里就只做 `HELD`；
 *    **目标失效时放掉，但绝不改抓第二件**（[LatchEvent.RELEASED]）。
 *    没有这一条，玩家把手从 A 挪到 B 时，B 会在半路被"抓"起来。
 * 3. **掐捏结束后 0.25 s 内的握拳不算抓握** —— 见 [PINCH_RELEASE_GRAB_SUPPRESS_SECONDS]。
 *
 * ## 为什么"目标失效就空手"而不是"改抓最近的"
 *
 * 抓握是**持续动作**：玩家手里有 A 时，手无意间掠过 B，正确的反应是"继续拿着 A"或
 * "A 掉了"，绝不是"把 A 换成 B"。这条也是 Unity XRI `XRInteractionGroup` 的连续性优先
 * 在单手层面的表述。
 */
object HandGestureLatch {

    /**
     * 掐捏结束之后抑制握拳的时长（秒）：0.25 s。
     *
     * 依据：[com.spacetraveler.tablet.CabinFistKeys] 的 `RELEASE_HOLD_SECONDS` = 0.25 s ——
     * 真机握拳会在 FIST 与手枪指向之间闪，所以握拳键在**松手后仍保持 0.25 s**。
     * 若不加抑制，玩家掐捏选中唱片、一松手，"仍成立的握拳"会立刻把唱片机整体抓走：
     * 观感是"我只是点了一下，整台琴跳起来了"。
     *
     * 抑制窗取与保持期**相同**的 0.25 s：保持期一过，握拳键回到真实读数，
     * 此时再握拳是玩家的新意图，必须生效。
     */
    const val PINCH_RELEASE_GRAB_SUPPRESS_SECONDS: Double = 0.25

    /**
     * 推进一只手一帧。
     *
     * @param previous 上一帧的状态（第一帧传 [HandGestureLatchState] 默认值）
     * @param kind 本帧唯一的手势；`null` = 无手势
     * @param routedTargetId 本帧 [GestureRouting] 给出的目标；`null` = 没分配
     * @param nowSeconds 单调时钟（秒）；非有限值按"不推进"处理
     * @param suppressSeconds 掐捏后抑制握拳的时长（秒）；只用于覆盖测试
     * @return 见 [LatchResult]
     */
    fun next(
        previous: HandGestureLatchState,
        kind: GestureKind?,
        routedTargetId: String?,
        nowSeconds: Double,
        suppressSeconds: Double = PINCH_RELEASE_GRAB_SUPPRESS_SECONDS,
    ): LatchResult {
        // 时钟异常：保持原状（宁可这一帧不动作，也不要用 NaN 污染 heldSince）
        if (!nowSeconds.isFinite()) return LatchResult(previous, LatchEvent.IDLE)

        // ① 无手势：清空，但记住"掐捏刚结束"的那一刻
        val pinchEndedAt = if (previous.kind == GestureKind.PINCH && kind != GestureKind.PINCH) {
            nowSeconds
        } else previous.pinchEndedAtSeconds
        if (kind == null) {
            return LatchResult(
                HandGestureLatchState(pinchEndedAtSeconds = pinchEndedAt),
                LatchEvent.IDLE,
            )
        }

        // ② 掐捏 → 握拳的串扰抑制（见 PINCH_RELEASE_GRAB_SUPPRESS_SECONDS）
        if (kind == GestureKind.GRAB) {
            val pinchedAt = pinchEndedAt
            if (pinchedAt.isFinite() && nowSeconds - pinchedAt <= suppressSeconds) {
                // 抑制期间：手势视为无（不抓任何东西），但"掐捏刚结束"的时刻保留
                return LatchResult(
                    HandGestureLatchState(pinchEndedAtSeconds = pinchedAt),
                    LatchEvent.SUPPRESSED,
                )
            }
        }

        // ③ 手势变了：开一段新的持有（目标由本帧分配决定），"已放弃"标记清零
        if (kind != previous.kind) {
            val state =
                HandGestureLatchState(
                    kind = kind,
                    targetId = routedTargetId,
                    heldSinceSeconds = nowSeconds,
                    pinchEndedAtSeconds = pinchEndedAt,
                    abandonedThisGesture = false,
                )
            return LatchResult(
                state,
                if (routedTargetId != null) LatchEvent.ADOPTED else LatchEvent.ADOPTED_EMPTY,
            )
        }

        // ④ 手势没变：锁存期间只认同一个目标
        val held = previous.targetId
        return when {
            // 本帧分配就是这个目标：保持
            held != null && held == routedTargetId ->
                LatchResult(
                    previous.copy(heldSinceSeconds = previous.heldSinceSeconds),
                    LatchEvent.HELD,
                )
            // 有锁存但本帧分配不到它（手走开 / 目标失效）：放掉，**本手势内不再抓别的**
            held != null ->
                LatchResult(
                    previous.copy(targetId = null, abandonedThisGesture = true),
                    LatchEvent.RELEASED,
                )
            // 本手势已经放掉过一个目标：保持空手，直到手势变化
            previous.abandonedThisGesture -> LatchResult(previous, LatchEvent.IDLE)
            // 之前空手（还没抓过）：本帧分配到了就开始持有
            routedTargetId != null ->
                LatchResult(
                    previous.copy(targetId = routedTargetId),
                    LatchEvent.ADOPTED,
                )
            // 一直空手
            else -> LatchResult(previous, LatchEvent.IDLE)
        }
    }

    /** 一行读数（调试通道用）：`右手 PINCH→record#3 已 1.2 s` 这种形态。 */
    fun describe(state: HandGestureLatchState): String {
        val kind = state.kind?.name ?: "无手势"
        val target = state.targetId ?: "—"
        return "$kind → $target"
    }

    /**
     * **无状态**版本的手势串扰抑制：掐捏结束后的抑制窗内，把 `GRAB` 降级为"无手势"。
     *
     * ## 为什么单独有一个无状态函数
     *
     * [next] 需要"分配层给出的目标"才能推进（它管的是锁存）。而有些消费者只关心手势种类
     * （例如天体唱片机：它自己决定抓乐器 / 点唱片），不参与全局目标分配。这些消费者不能
     * 为了拿一个抑制判断就搭上一整套锁存状态，所以把这条规则单独抽出来。
     *
     * ## 判据
     *
     * 掐捏的手形同样满足握拳判据（握拳只要求四指蜷起），而握拳键还带 0.25 s 松手保持
     * （`CabinFistKeys.RELEASE_HOLD_SECONDS`）。不抑制的后果：玩家掐捏点完唱片、一松手，
     * "仍成立的握拳"当帧产生上升沿，整台唱片机被拎起来。
     *
     * @param kind 本帧由 [GestureKind.resolve] 给出的手势
     * @param pinchEndedAtSeconds 最近一次掐捏结束的时刻（秒）；`NaN` = 还没掐过
     * @param nowSeconds 本帧时刻（秒，与 [pinchEndedAtSeconds] 同一时钟）
     * @param suppressSeconds 抑制窗长度（秒）
     * @return 抑制期内 `GRAB` 返回 `null`；其余原样返回
     */
    fun suppressGrabAfterPinch(
        kind: GestureKind?,
        pinchEndedAtSeconds: Double,
        nowSeconds: Double,
        suppressSeconds: Double = PINCH_RELEASE_GRAB_SUPPRESS_SECONDS,
    ): GestureKind? {
        if (kind != GestureKind.GRAB) return kind
        if (!pinchEndedAtSeconds.isFinite() || !nowSeconds.isFinite()) return kind
        return if (nowSeconds - pinchEndedAtSeconds <= suppressSeconds) null else kind
    }
}
