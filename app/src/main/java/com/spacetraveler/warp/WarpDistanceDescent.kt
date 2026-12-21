package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierController

/**
 * 触界降档之后的**距离降档阶梯**（纯函数，由 [WarpDistanceDescentTest] 钉住）。
 *
 * ## 两条轴（负责人 2026-11-16 明确）
 *
 * | 轴 | 触发 | 一次降几档 | 谁负责 |
 * | --- | --- | --- | --- |
 * | **结构** | 抵达团 / 星系（触界） | 必降 1 档 | [WarpDescent.tierBelow] |
 * | **距离** | 剩余距离已经装不进下一档的 60 s 行程 | 最多 1 档 / 5 s | 本类 |
 *
 * 结构那一轴是演出的节拍（"又近了一层"），距离那一轴是把档位跟着剩余距离收下来。
 * 两者**不能合并成一跳**：一次掉五档看不出过程，也会把"玩家还在最高档"与
 * "已经降到行星系跃迁"这两帧之间的视觉差全部压掉。
 *
 * ## 为什么检查周期是 5 s
 *
 * 负责人原话：「在触界降档之后每 5 秒检测一次距离降档条件，如果符合距离降档条件则降一档」。
 * 5 s 同时是**速率上限**（每 5 s 最多降一档）与**检测周期**，所以实现成一个"节拍闸门"：
 * 节拍没到，即使距离条件早就成立也先不降。
 *
 * ## 为什么地板是 [ThrottleTier.JUMP_STELLAR]
 *
 * 最后一档（恒星际跃迁）**不自动降到行星系超巡**：那是"退出跃迁"这个动作，
 * 必须由玩家在靠近行星系时的 10 s 空窗期里拉杆决定（负责人 2026-11-16）。
 * 自动降到超巡等于替玩家取消了跃迁，落点是虚空 —— 与"到站"完全相反。
 *
 * ## 判据为什么用"下一档的标准"而不是"本档的标准"
 *
 * 剩余距离小于 `下一档满杆 60 s 的行程` 时，才不会出现"降到下一档之后要飞超过 60 s"
 * 的情形；反之（剩余距离还够下一档飞 60 s 以上）就不该降 —— 那会把这一段拖长。
 * 这与 [ThrottleTier.tierForDistance] 的"距离该用哪一档"是同一个判据：
 * `tierForDistance(剩余距离) < 当前档` ⇔ 剩余距离已经装不进当前档的下一档。
 */
object WarpDistanceDescent {

    /**
     * 距离降档的检测 / 速率周期（秒）。
     *
     * 5 s 取负责人原话的数值。调小会让档位连续掉（看不出阶梯），
     * 调大则接近目标时可能"还没来得及降就已经到站"。
     */
    const val CHECK_INTERVAL_SECONDS: Double = 5.0

    /** 自动降档的地板：恒星际跃迁。再往下是"退出跃迁"，只能由玩家决定。 */
    val AUTO_DESCENT_FLOOR: ThrottleTier = ThrottleTier.JUMP_STELLAR

    /**
     * 当前档位是否还允许自动降档。
     *
     * ## `reservedTiers`：给触界降档预留的档位（2026-11-16 负责人规则）
     *
     * 距离降档与触界降档争夺同一条阶梯。若距离降档先把档位花到恒星际跃迁，
     * 后面每一次触界（团 → 星系 → 行星系）都降不动了：`WarpDescent.tierBelow` 只能
     * 原地返回同一档，航段退化成"新档满杆 1 秒"—— 表现是团内每一跳都像瞬移。
     *
     * 所以分配顺序是 **先留触界、剩下的给距离**：
     * 距终点还有几层结构（团 → 星系 → 行星系 = 2 层），就预留几档。
     * 例：飞往星系团时 `reservedTiers = 2`，距离降档最低只到
     * `AUTO_DESCENT_FLOOR + 2`（= 星系内跃迁），剩下两档由两次触界各用掉一档。
     *
     * @param tier 当前档位
     * @param reservedTiers 预留给触界降档的档数（`0` = 不预留；负数按 0 处理）
     * @return `true` = 还剩"预留之外"的档可以降
     */
    fun isAutoDescentAllowed(tier: ThrottleTier, reservedTiers: Int = 0): Boolean {
        if (!tier.isJump) return false
        val reserved = reservedTiers.coerceAtLeast(0)
        return tier.ordinal - reserved > AUTO_DESCENT_FLOOR.ordinal
    }

    /**
     * 距离是否已经满足"该降一档"的条件（**不含**节拍判断）。
     *
     * @param remainingLightYears 到目标还剩多少光年
     * @param tier 当前档位
     * @param reservedTiers 预留给触界降档的档数（见 [isAutoDescentAllowed]）
     * @return `true` = 剩余距离已经装不进下一档的 60 s 行程，应当降一档
     */
    fun shouldDescend(
        remainingLightYears: Double,
        tier: ThrottleTier,
        reservedTiers: Int = 0,
    ): Boolean {
        if (!isAutoDescentAllowed(tier, reservedTiers)) return false
        if (!remainingLightYears.isFinite() || remainingLightYears <= 0.0) return false
        // 剩余距离该用哪一档：比当前档低就说明当前档已经"过剩"
        return ThrottleTier.tierForDistance(remainingLightYears).ordinal < tier.ordinal
    }

    /**
     * 这一帧"距离降档"要降到哪一档。
     *
     * @param remainingLightYears 到目标还剩多少光年
     * @param tier 当前档位
     * @param reservedTiers 预留给触界降档的档数（见 [isAutoDescentAllowed]）
     * @return 降一档后的档位（一定是跃迁档）；不满足条件时返回 `null`
     */
    fun descendTarget(
        remainingLightYears: Double,
        tier: ThrottleTier,
        reservedTiers: Int = 0,
    ): ThrottleTier? {
        if (!shouldDescend(remainingLightYears, tier, reservedTiers)) return null
        val lower = TierController.lower(tier)
        return lower.takeIf { it.isJump && it.ordinal < tier.ordinal }
    }
}
