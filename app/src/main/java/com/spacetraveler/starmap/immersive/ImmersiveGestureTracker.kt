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
 * 模拟器无手柄握持时可用舱内调试手验证实际的握拳与松开路径。
 */
class ImmersiveGestureTracker {

    private var spanM = 0.0

    /** 最后一次平移的基准；`null` = 上一帧没在握持（下一帧只建立基准）。 */
    private var previous: ImmersiveGestureInput? = null

    /** 本段握持锁定的抓取目标；不在握持时为 `null`。 */
    private var target: ImmersiveGrabTarget? = null

    /**
     * 输入和锚点均为内容空间米。只在起握或第二只手加入时检查范围，跨过边界仍可拖回。
     * 只取一种设备，来源切换会重新建立基准。
     */
    fun stepInCube(
        input: ImmersiveGestureInput,
        anchor: ImmersiveAnchor,
        state: ImmersiveChartState,
    ): ImmersiveGestureStep {
        val before = previous
        fun capture(hand: ImmersiveHand?, old: ImmersiveHand?): ImmersiveHand? {
            if (hand?.gripHeld != true || !hand.positionM.lengthSquared().isFinite()) return null
            val local = anchor.localHand(hand)
            return local.takeIf {
                old?.gripHeld == true || ImmersiveGrabRouter.canStart(local, state.params.cubeEdgeM)
            }
        }
        val wasController = (before?.left ?: before?.right)?.forward != null
        val controller = (input.left ?: input.right)?.forward != null
        if (before != null && input.mask != 0 && wasController != controller) return step(null)
        val captured = ImmersiveGestureInput(capture(input.left, before?.left), capture(input.right, before?.right))
        return step(captured) { ImmersiveGrabRouter.targetOf(state, captured) }
    }

    /** 当前是否正握着（已锁定目标、还没松手）。 */
    val isHolding: Boolean get() = target != null

    /**
     * 丢弃基准与目标。
     *
     * 用在"这个输入源没有握持能力"（模拟器）与星图整体收起两个时机：
     * 下次握上时重新建立基准，不会因为中间隔了几秒而产生一次大跳。
     */
    fun reset() {
        spanM = 0.0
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
        val before = previous
        if (current == null || current.mask == 0) {
            val held = isHolding
            reset()
            return ImmersiveGestureStep(null, null, started = false, released = held)
        }
        // 两手增减保留已锁定目标。单手直接换边时要重新命中，不能跨手相减。
        if (before == null || before.mask != current.mask) {
            val started = before == null || (before.mask and current.mask) == 0
            if (started) target = targetIfPressed()
            previous = current
            spanM = current.spanM
            return ImmersiveGestureStep(null, target, started, released = false)
        }
        val delta = ImmersiveGesture.resolve(before, current, spanM)
        if (delta != null && delta.panM.lengthSquared() > 0f) previous = current
        // 间距过小时丢弃比例基准，重新分开那一帧也不跳变。
        val span = current.spanM
        if (span < ImmersiveGesture.MIN_TWO_HAND_SPAN_M || spanM < ImmersiveGesture.MIN_TWO_HAND_SPAN_M ||
            (delta != null && delta.scaleFactor != 1.0)
        ) spanM = span
        return ImmersiveGestureStep(delta, target, started = false, released = false)
    }
}
