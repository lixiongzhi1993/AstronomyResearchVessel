package com.spacetraveler.tablet.flight

import androidx.annotation.StringRes
import com.spacetraveler.R
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.warp.WarpPhase

/**
 * 驾驶台里**领域枚举**的界面文案（资源 id）。
 *
 * ## 为什么映射在 UI 层
 *
 * `ThrottleTier` / `WarpPhase` 是领域对象：注释、日志与调试读数都用它们的 `titleZh`
 * 中文名，JVM 单测也直接断言中文。若让枚举自己持有 `R.string.*`，领域层就绑上了
 * Android 资源，且"日志中文名"与"界面名字"会被迫合成一个字段 —— 切了英文以后
 * 日志也跟着变，排查时要按语言猜。
 *
 * 所以：**枚举留中文名给日志，界面文案在这里映射**。新增档位 / 相位时这里少一条
 * 会编译失败（`when` 穷尽），不会悄悄退回中文。
 *
 * @see com.spacetraveler.tablet.settings.SettingsLabels
 */

/** 档位名（档位阶梯每一行）。 */
@StringRes
fun ThrottleTier.titleRes(): Int =
    when (this) {
        ThrottleTier.SUBLIGHT -> R.string.tier_sublight
        ThrottleTier.SUPERCRUISE -> R.string.tier_supercruise
        ThrottleTier.JUMP_STELLAR -> R.string.tier_jump_stellar
        ThrottleTier.JUMP_SECTOR -> R.string.tier_jump_sector
        ThrottleTier.JUMP_GALACTIC -> R.string.tier_jump_galactic
        ThrottleTier.JUMP_INTERGALACTIC -> R.string.tier_jump_intergalactic
        ThrottleTier.JUMP_GROUP -> R.string.tier_jump_group
        ThrottleTier.JUMP_CLUSTER -> R.string.tier_jump_cluster
        ThrottleTier.JUMP_SUPERCLUSTER -> R.string.tier_jump_supercluster
        ThrottleTier.JUMP_OBSERVABLE -> R.string.tier_jump_observable
    }

/** 跃迁相位短标签（跃迁面板右上角那一格）。 */
@StringRes
fun WarpPhase.labelRes(): Int =
    when (this) {
        WarpPhase.IDLE -> R.string.flight_phase_idle
        WarpPhase.ALIGNING -> R.string.flight_phase_aligning
        WarpPhase.CHARGING -> R.string.flight_phase_charging
        WarpPhase.TRANSIT -> R.string.flight_phase_transit
        WarpPhase.ARRIVED -> R.string.flight_phase_arrived
        WarpPhase.MISSED -> R.string.flight_phase_missed
    }
