package com.spacetraveler.flight

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.universe.WarpTargetKind

/**
 * 档位 → "建议锁定的目标类别"（**无目标跃迁补锁**用，不是档位的定义）。
 *
 * ## 为什么它不再是"档位 ↔ 结构"的一一对应
 *
 * 2026-11-15 起档位由距离决定，同一个档在 3 kly 与 300 kly 两种航段上都可能出现，
 * 所以它答不了"我现在跨的是哪一级"。这里只给 `adoptTargetWhileTargetless`
 * 一个**兜底检索类别**（错过目标后越界档自动补锁时该找多大的东西），
 * 由速度量级反推：慢档找行星系、中档找星系、快档找团。
 *
 * 亚光速与超巡返回 `null`（它们不参与跃迁补锁）。
 *
 * ## 为什么放在 `flight` 而不是 `drive`
 *
 * 这是**跃迁调度**的语义（补锁 / 虚空退出），不是"档位本身"。
 * `drive` 必须保持为不依赖任何其它领域的叶子包：它若 import `universe`，
 * 就会与 `universe → drive`（强度按档位取色）重新成环 —— 2026-11-21 P1 已切开该环。
 */
val ThrottleTier.jumpTargetKind: WarpTargetKind?
    get() =
        when (this) {
            ThrottleTier.SUBLIGHT, ThrottleTier.SUPERCRUISE -> null
            ThrottleTier.JUMP_STELLAR,
            ThrottleTier.JUMP_SECTOR,
            ThrottleTier.JUMP_GALACTIC,
            -> WarpTargetKind.PLANETARY_SYSTEM
            ThrottleTier.JUMP_INTERGALACTIC, ThrottleTier.JUMP_GROUP -> WarpTargetKind.GALAXY
            ThrottleTier.JUMP_CLUSTER,
            ThrottleTier.JUMP_SUPERCLUSTER,
            ThrottleTier.JUMP_OBSERVABLE,
            -> WarpTargetKind.GALAXY_CLUSTER
        }

/**
 * 档位**正在跨越**的层级（虚空退出时的层级截断用）。
 *
 * 与 [jumpTargetKind] 同一个判据：档位不再对应结构，只能按速度量级反推
 * "这个速度下最粗的那一级结构已经不在话下"。
 */
val ThrottleTier.crossingKind: WarpTargetKind
    get() =
        when (this) {
            ThrottleTier.SUBLIGHT,
            ThrottleTier.SUPERCRUISE,
            ThrottleTier.JUMP_STELLAR,
            ThrottleTier.JUMP_SECTOR,
            ThrottleTier.JUMP_GALACTIC,
            -> WarpTargetKind.PLANETARY_SYSTEM
            ThrottleTier.JUMP_INTERGALACTIC, ThrottleTier.JUMP_GROUP -> WarpTargetKind.GALAXY
            ThrottleTier.JUMP_CLUSTER,
            ThrottleTier.JUMP_SUPERCLUSTER,
            ThrottleTier.JUMP_OBSERVABLE,
            -> WarpTargetKind.GALAXY_CLUSTER
        }
