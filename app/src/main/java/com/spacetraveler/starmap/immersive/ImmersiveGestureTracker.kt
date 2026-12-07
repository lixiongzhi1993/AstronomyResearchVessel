package com.spacetraveler.starmap.immersive

/**
 * 一帧握持手势的处理结果（组合根按它调会话）。
 *
 * @param delta 本帧增量；抓取开始 / 结束那一帧与"没有位移"时为 `null`
 * @param target 本帧锁定的抓取目标；没在握持时为 `null`
 * @param started 本帧是否是"刚握上"（抓取开始，增量从下一帧才有）
 * @param released 本帧是否是"刚松开"（组合根据此调 [ImmersiveChartSession.endGrip]）
 */
data class ImmersiveGestureStep(
    val delta: ImmersiveGestureDelta?,
    val target: ImmersiveGrabTarget?,
    val started: Boolean,
    val released: Boolean,
) {

    /** 本帧是否有任何需要写会话的动作。 */
    val isActive: Boolean
        get() = delta != null || released
}

/**
 * 握持会话的**帧间状态机**（纯逻辑，JVM 可测）。
 *
 * ## 为什么需要它
 *
 * [ImmersiveGesture] 只回答"这一帧相对上一帧变了多少"，它不知道：
 *
 * 1. 哪一帧是**抓取开始**（要在此刻用射线锁定"抓的是球还是空处"）；
 * 2. 哪一帧是**松手**（要调 [ImmersiveChartSession.endGrip] 决定坍缩 / 回弹）。
 *
 * 这两件事都是"跨帧的状态"，散落在组合根里就无法单测。本类把 `previous` 与
 * `target` 收在自己身上，组合根每帧只调一次 [step]。
 *
 * ## 为什么要"抓取开始那一刻锁定目标"
 *
 * 拖动过程中手会转、射线方向会变，如果每帧重判"现在指着球吗"，选中会在拖动中途
 * 被取消又恢复（`dragChartBy` 一旦跑到就清掉选中）。所以目标只在 [step] 返回
 * `started == true` 的那一帧由外部几何判定给出，之后整段握持沿用。
 *
 * ## 模拟器
 *
 * 平台不派发握持事件（KB C37），组合根读到"没有握持能力"时应直接调 [reset]，
 * 而不是把"恒为 false 的握持"喂进来 —— 否则第一帧就会被当成"松手"。
 */
class ImmersiveGestureTracker {

    /** 上一帧的输入；`null` = 上一帧没在握持（下一帧只建立基准）。 */
    private var previous: ImmersiveGestureInput? = null

    /** 本段握持锁定的抓取目标；不在握持时为 `null`。 */
    private var target: ImmersiveGrabTarget? = null

    /** 当前是否正握着（已锁定目标、还没松手）。 */
    val isHolding: Boolean get() = target != null

    /**
     * 丢弃基准与目标。
     *
     * 用在"这个输入源没有握持能力"（模拟器）与星图整体收起两个时机：
     * 下次握上时重新建立基准，不会因为中间隔了几秒而产生一次大跳。
     */
    fun reset() {
        previous = null
        target = null
    }

    /**
     * 推进一帧。
     *
     * @param current 本帧双手输入；`null` = 这一帧没有可用手势输入（视为松开）
     * @param targetIfPressed 若本帧是抓取开始，用它给出"抓住的是什么"。
     *   只在 `started == true` 的那一帧被调用一次（每帧都调会白白算射线求交）
     * @return 本帧结果
     */
    fun step(
        current: ImmersiveGestureInput?,
        targetIfPressed: () -> ImmersiveGrabTarget = { ImmersiveGrabTarget.EMPTY },
    ): ImmersiveGestureStep {
        if (current == null) {
            val wasHolding = target != null
            reset()
            return ImmersiveGestureStep(
                delta = null,
                target = null,
                started = false,
                released = wasHolding,
            )
        }

        val previousGripping = previous?.grippingHands ?: 0
        val gripping = current.grippingHands
        var started = false
        if (gripping > 0 && previousGripping == 0) {
            target = targetIfPressed()
            started = true
        }
        val released = gripping == 0 && previousGripping > 0
        if (released) target = null

        val delta = ImmersiveGesture.resolve(previous, current)
        previous = current
        return ImmersiveGestureStep(
            delta = delta,
            target = target,
            started = started,
            released = released,
        )
    }
}
