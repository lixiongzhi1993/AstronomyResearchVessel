package com.spacetraveler.locomotion

import com.spacetraveler.avatar.gesture.HandGesture

/**
 * 手枪指向移动的**状态机**（纯 Kotlin，帧驱动）。
 *
 * ## 为什么需要它而不是两个布尔量
 *
 * "指向"与"确认"有先后关系：必须先稳定地瞄准，拇指并拢才算确认；确认后即使手放松，
 * 目标也不能跟着抖。用两个布尔量写会出现"先并拢拇指也确认"和"确认后目标还在动"。
 *
 * ## 阶段
 *
 * ```
 * IDLE ──手枪瞄准稳定──> AIMING ──拇指并拢稳定──> CONFIRMED
 *  ^                       │                         │
 *  │                    手离开 3 帧              到点（notifyArrived）
 *  └──── 冷却结束 ──── COOLDOWN <── 世界平移完成 ── SETTLING
 * ```
 *
 * **AIMING 不产生位移**：食指只决定"去哪"，拇指并拢（[HandGesture.GUN_CONFIRM]）
 * 才把锁存的落点交给驱动。这是用户 2026-12-06 的原话口径 —— 指向是选择，
 * 并拢拇指是确认；两者混在一步会让"抬手看一眼"也变成一次移动。
 *
 * @param releaseFrames 手离开手枪姿势多少帧后取消瞄准（默认 3 ≈ 42 ms @72 Hz）
 * @param cooldownReleaseFrames 确认完成后要松手多少帧才允许再次瞄准（防止一次抬手触发两次）
 */
class GunPointController(
    private val releaseFrames: Int = 3,
    private val cooldownReleaseFrames: Int = 3,
) {

    /** 当前阶段（只读，日志 / 调试读数用）。 */
    var phase: GunPointPhase = GunPointPhase.IDLE
        private set

    /** 确认瞬间锁存的方向与推杆量：手放松后形象仍朝这个落点走。 */
    private var latched: GunAimSample = GunAimSample.NONE

    /** 最近一次可用样本（手短暂丢失时保持上一帧的瞄准，不闪）。 */
    private var lastSample: GunAimSample = GunAimSample.NONE

    /** 手离开手枪姿势的连续帧数。 */
    private var releaseCount: Int = 0

    /** 冷阶段里手仍然保持手枪姿势的连续帧数（用来等待松手）。 */
    private var cooldownHoldCount: Int = 0

    /**
     * 吃一帧手势与落点样本。
     *
     * @param gesture 稳定手势（[com.spacetraveler.avatar.gesture.HandGestureTracker] 的输出）
     * @param sample 本帧食指解出的落点；`null` / `usable = false` 表示不可用
     * @return 本帧移动命令
     */
    fun update(gesture: HandGesture, sample: GunAimSample?): GunPointCommand {
        when (phase) {
            GunPointPhase.IDLE -> {
                if (gesture == HandGesture.GUN_AIM && sample?.usable == true) {
                    phase = GunPointPhase.AIMING
                    lastSample = sample
                    releaseCount = 0
                    // 只预览落点弧，不喂位移量：确认之前形象原地不动
                    return command(active = true, sample = sample, confirmed = false, magnitude = 0f)
                }
                return GunPointCommand.INACTIVE
            }
            GunPointPhase.AIMING -> {
                when (gesture) {
                    HandGesture.GUN_CONFIRM -> {
                        if (lastSample.usable) {
                            latched = lastSample
                            phase = GunPointPhase.CONFIRMED
                            releaseCount = 0
                            return command(active = true, sample = latched, confirmed = true)
                        }
                    }
                    HandGesture.GUN_AIM -> {
                        // 只有"仍在瞄准"的帧才更新落点；确认帧必须锁存上一帧的落点
                        if (sample != null && sample.usable) lastSample = sample
                        releaseCount = 0
                        return command(active = true, sample = lastSample, confirmed = false, magnitude = 0f)
                    }
                    else -> Unit
                }
                // 既不是瞄准也不是确认：给 3 帧宽限，避免关节抖一帧就撤销落点
                releaseCount++
                if (releaseCount >= releaseFrames) {
                    phase = GunPointPhase.IDLE
                    lastSample = GunAimSample.NONE
                    return GunPointCommand.INACTIVE
                }
                return command(active = true, sample = lastSample, confirmed = false, magnitude = 0f)
            }
            GunPointPhase.CONFIRMED -> {
                // 已经锁定：只等"到点"信号，手势不再影响目标
                return command(active = true, sample = latched, confirmed = true)
            }
            GunPointPhase.SETTLING -> {
                // 本帧命令量归零，让驱动走"松杆 → 世界平移"那一段
                return GunPointCommand.INACTIVE
            }
            GunPointPhase.COOLDOWN -> {
                if (gesture == HandGesture.GUN_AIM || gesture == HandGesture.GUN_CONFIRM) {
                    // 还举着手枪：不重新瞄准，也不累计松手帧
                    cooldownHoldCount = 0
                } else {
                    cooldownHoldCount++
                    if (cooldownHoldCount >= cooldownReleaseFrames) {
                        phase = GunPointPhase.IDLE
                        cooldownHoldCount = 0
                        releaseCount = 0
                    }
                }
                return GunPointCommand.INACTIVE
            }
        }
    }

    /**
     * 通知"形象已经走到落点"。
     *
     * @return 本次是否真的触发了"开始世界平移"（只有 CONFIRMED 阶段为 `true`）
     */
    fun notifyArrived(): Boolean {
        if (phase != GunPointPhase.CONFIRMED) return false
        phase = GunPointPhase.SETTLING
        return true
    }

    /** 通知"世界平移已完成"：进入冷却，等玩家松手后才能再次瞄准。 */
    fun notifySettled() {
        if (phase != GunPointPhase.SETTLING) return
        phase = GunPointPhase.COOLDOWN
        cooldownHoldCount = 0
        latched = GunAimSample.NONE
    }

    /** 清空（换场景 / 关闭手势通道时调用）。 */
    fun reset() {
        phase = GunPointPhase.IDLE
        latched = GunAimSample.NONE
        lastSample = GunAimSample.NONE
        releaseCount = 0
        cooldownHoldCount = 0
    }

    /** 当前锁存的落点（调试读数用）。 */
    fun latchedSample(): GunAimSample = latched

    /**
     * 折成一帧命令。
     *
     * @param magnitude 本帧位移量；瞄准阶段显式传 0（只画预览，不走）
     */
    private fun command(
        active: Boolean,
        sample: GunAimSample,
        confirmed: Boolean,
        magnitude: Float = sample.stickMagnitude,
    ): GunPointCommand =
        GunPointCommand(
            active = active,
            magnitude = magnitude,
            yawRadians = sample.yawRadians,
            confirmed = confirmed,
            showIndicator = active,
            previewAim = if (!confirmed) sample.aim else HoloportAimResult.Idle,
        )
}

/** 手枪指向的阶段。 */
enum class GunPointPhase {
    /** 没有手枪姿势。 */
    IDLE,

    /** 手枪瞄准中（落点随食指动）。 */
    AIMING,

    /** 已确认（落点锁存，形象走过去）。 */
    CONFIRMED,

    /** 已到点：本帧起命令归零，等待世界平移。 */
    SETTLING,

    /** 平移完成后的冷却（等玩家松手）。 */
    COOLDOWN,
}

/**
 * 手枪指向的一帧命令。
 *
 * @param active 本帧是否由手枪接管推杆（`false` 时调用方回落到摇杆）
 * @param magnitude 等价推杆量（0…1）
 * @param yawRadians 落点方位（弧度）
 * @param confirmed 是否已确认（确认后目标锁存）
 * @param showIndicator 是否画落点弧 / 落点圈
 * @param previewAim 瞄准阶段的落点预览（`Idle` = 不画）；确认后由驱动自己的
 *   `HoloportAim` 接管指示器，所以这里回到 `Idle`，避免同一帧画两遍
 */
data class GunPointCommand(
    val active: Boolean,
    val magnitude: Float,
    val yawRadians: Float,
    val confirmed: Boolean,
    val showIndicator: Boolean,
    val previewAim: HoloportAimResult = HoloportAimResult.Idle,
) {
    companion object {
        /** 不接管。 */
        val INACTIVE: GunPointCommand =
            GunPointCommand(
                active = false,
                magnitude = 0f,
                yawRadians = 0f,
                confirmed = false,
                showIndicator = false,
                previewAim = HoloportAimResult.Idle,
            )
    }
}
