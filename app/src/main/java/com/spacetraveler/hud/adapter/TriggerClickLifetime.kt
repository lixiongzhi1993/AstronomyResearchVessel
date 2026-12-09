package com.spacetraveler.hud.adapter

/**
 * 一次待消费点击的**寿命判定**（纯函数，无 SDK、JVM 可测）。
 *
 * ## 为什么要单独抽出来（2026-12-09，BUG-0326）
 *
 * 点击槽里同时住着两类来源，它们的"有效期"口径**不一样**：
 *
 * | 来源 | 何时写入 | 何时消费 | 有效口径 |
 * | --- | --- | --- | --- |
 * | 自建注入（手部捏合 / `hud click`） | 帧首（`flushHandClick`） | 同帧帧末（`ST/updateHud`） | **帧内**：只有为它排队的那一帧有效 |
 * | 真实手柄扳机（SDK 回调线程） | 随时 | 下一帧 | 墙钟 **0.25 s** 内，防幽灵点击 |
 *
 * 旧实现把两类都按墙钟 0.25 s 判。重帧（星图 / 建窗 / 装望远镜，实测可到 1 s 以上）里，
 * 帧首注入的点击在帧末消费时已经"超龄"，于是**每一次捏合都被当成过期丢掉** ——
 * 表现为"手势一开始好用，场景一重就失灵"。这个判定几乎全部是算术，抽成纯函数就能锁住。
 *
 * ## 判据顺序
 *
 * 1. 没有待消费点击 → [TriggerClickLifetime.NONE]；
 * 2. 自建注入：属于**本帧** → [TriggerClickLifetime.LATE_ACCEPT]（若已超龄）或
 *    [TriggerClickLifetime.ACCEPT]；属于**更早的帧** → [TriggerClickLifetime.EXPIRE]
 *    （它该在帧首被清掉，这里只是兜底）；
 * 3. 真实扳机：超过 `maxAgeSeconds` → [TriggerClickLifetime.EXPIRE]，否则 ACCEPT。
 */
enum class TriggerClickLifetime {
    /** 没有待消费的点击。 */
    NONE,

    /** 正常接受（无论哪种来源）。 */
    ACCEPT,

    /** 本帧注入但已超过墙钟年龄：按帧内口径仍然接受（旧口径会丢）。 */
    LATE_ACCEPT,

    /** 作废：跨帧的自建点击，或超龄的真实扳机。 */
    EXPIRE,
}

/**
 * 判定一次待消费点击的寿命。
 *
 * @param hasClick 点击槽里是否有待消费的点击
 * @param injectedFrame 自建注入发生在哪一帧；`-1` = 真实扳机 / 没有注入
 * @param currentFrame 当前帧序号（由帧首 `beginFrame` 推进；0 = 帧循环还没开始）
 * @param ageSeconds 距写入时刻的墙钟秒数（真实扳机用；自建注入只用于记 [TriggerClickLifetime.LATE_ACCEPT]）
 * @param maxAgeSeconds 真实扳机的年龄上限（秒）
 * @return 该点击这一帧的寿命
 */
fun triggerClickLifetime(
    hasClick: Boolean,
    injectedFrame: Long,
    currentFrame: Long,
    ageSeconds: Double,
    maxAgeSeconds: Double,
): TriggerClickLifetime {
    if (!hasClick) return TriggerClickLifetime.NONE
    if (injectedFrame >= 0L) {
        // 自建注入：只有"为它排队的那一帧"有意义。跨帧即是幽灵点击。
        if (injectedFrame != currentFrame) return TriggerClickLifetime.EXPIRE
        return if (ageSeconds > maxAgeSeconds) {
            TriggerClickLifetime.LATE_ACCEPT
        } else {
            TriggerClickLifetime.ACCEPT
        }
    }
    return if (ageSeconds > maxAgeSeconds) {
        TriggerClickLifetime.EXPIRE
    } else {
        TriggerClickLifetime.ACCEPT
    }
}
