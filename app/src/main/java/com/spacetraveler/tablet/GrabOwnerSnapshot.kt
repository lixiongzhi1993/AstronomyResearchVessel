package com.spacetraveler.tablet

/**
 * 本帧的**跨模块唯一抓握持有者**快照（`null` = 空手）。
 *
 * ## 为什么要独立一个类
 *
 * 六个抓握模块共用同一个握拳键（见 `GrabHold.update(ownerPartId)`）：
 * 组合根必须在**帧首**把"上一帧谁抓着"固定下来，同一帧里 6 次 `update` 全读这一份；
 * 若各自去问 [GrabArbitrationHost]，读到的是"本帧推进之后"的持有者 ——
 * 抓着 B 经过 A 那一帧就会出现"A 被允许起抓"（BUG-0329 的原始形态）。
 *
 * 这份状态只有"帧首写一次、帧内读多次"一条生命周期，本身没有逻辑；
 * 独立成类是为了让组合根少一个可变字段（`HostBudgetTest` 的规模棘轮），
 * 与 [InstallRetryGate] / [AdaptiveFrameHost] 同一种处理方式。
 *
 * ## 线程
 *
 * 只在主线程帧循环里写读，不加锁。
 */
class GrabOwnerSnapshot {

    /** 上一帧结束时算出的持有者部位 id；`null` = 空手。 */
    private var partId: String? = null

    /** 帧首固定本帧的持有者。 */
    fun set(partId: String?) {
        this.partId = partId
    }

    /** 帧内读取本帧固定的持有者（六次 `update` 共读这一份）。 */
    fun get(): String? = partId
}
