package com.spacetraveler.avatar

/**
 * 形象此刻的动作（状态机的外部可见档位）。
 *
 * 只有四档：站 / 走 / 跑 / 跳。手势不在这里 —— 它不和移动互斥
 * （可以一边走一边抓东西），走叠加层或"播放后驻留"，见 `avatar-and-locomotion.md` §2.2。
 */
enum class AvatarActivity {
    /** 站着（速度低于判据）。 */
    IDLE,

    /** 走（慢速位移）。 */
    WALK,

    /** 跑（快速位移）。 */
    RUN,

    /** 跳跃片段正在播（一次性，播完自动回到按速度判定的那一档）。 */
    JUMP,
}

/**
 * 一帧的输入（纯数据，无 SDK）。
 *
 * @param deltaSeconds 本帧时长（秒）；非正 / 非有限按 0 处理
 * @param speedMps 形象本帧的**水平速度**（米/秒，来自 `HoloportStep.avatarSpeedMps`）
 * @param jumpRequested 跳跃键是否按下（电平；内部按上升沿触发，不按"按住就跳"）
 * @param availableClips 资产里实际存在的片段名集合：缺哪段就降级哪段，不崩
 */
data class AvatarMotionInput(
    val deltaSeconds: Double,
    val speedMps: Double,
    val jumpRequested: Boolean,
    val availableClips: Set<String>,
)

/**
 * 一帧的输出：**要播哪一段、多快、换没换**。
 *
 * @param activity 本帧档位
 * @param clip 要播的片段（已按 [AvatarRig.CLIPS] 解析；降级时是 [AvatarRig.IDLE]）
 * @param playbackRate 播放速率倍数（`AnimationPlaybackController.setSpeed` 的值）
 * @param changed 本帧是否**换了片段**（只有换片段才需要 `playAnimation` + 交叉淡入）
 * @param degraded 本帧想要的片段不存在，已降级到待机
 */
data class AvatarMotionOutput(
    val activity: AvatarActivity,
    val clip: AvatarRig.Clip,
    val playbackRate: Float,
    val changed: Boolean,
    val degraded: Boolean,
)

/**
 * 形象动作状态机：**速度 → 片段 → 播放速率**（纯 Kotlin，无 SDK，可 JVM 单测）。
 *
 * ## 为什么不是"按键选走 / 跑"
 *
 * 位移来自 `HoloportDriver`（摇杆推多远走多远），所以档位必须由**实测速度**反推：
 * 推杆过 `RUN_STICK_THRESHOLD` ⇒ 3.2 m/s ⇒ 跑；走到落点站住 ⇒ 速度 0 ⇒ 站。
 * 按键选档会与"到点自动停"打架（按键说在跑，速度是 0，脚在原地跑）。
 *
 * ## 播放速率为什么要乘一个倍数
 *
 * 交付件的预设片段是**演示节奏**（走 2.37 s 一圈），而人体走一圈约 1.05 s。
 * 只调 `setSpeed(速度/1.4)` 会让脚明显拖地（0.42 倍速）。所以：
 *
 * ```
 * rate = clamp(速度 / 片段基准速度, 0.6, 1.6) × (片段原长 / 目标循环长)
 * ```
 *
 * 后一项是资产常数（[AvatarRig.Clip.playbackRateAtBase]），前一项是玩家速度的影响。
 * 0.6–1.6 的夹取是设计稿定值：超出这个范围不是"走得快"，是"脚在滑"。
 */
class AvatarMotion {

    /** 当前档位（只由 [advance] 写）。 */
    var activity: AvatarActivity = AvatarActivity.IDLE
        private set

    /** 跳跃片段剩余时长（秒）；> 0 表示正在跳。 */
    private var jumpRemainingS: Double = 0.0

    /** 上一帧跳跃键是否按下：用来取**上升沿**，按住不连跳。 */
    private var wasJumpRequested: Boolean = false

    /**
     * 推进一帧。
     *
     * @param input 本帧输入
     * @return 本帧要写的片段与速率（含"换没换片段"）
     */
    fun advance(input: AvatarMotionInput): AvatarMotionOutput {
        val dt = sanitizedDelta(input.deltaSeconds)
        val jumpEdge = input.jumpRequested && !wasJumpRequested
        wasJumpRequested = input.jumpRequested

        if (jumpRemainingS > 0.0) {
            jumpRemainingS = (jumpRemainingS - dt).coerceAtLeast(0.0)
        } else if (jumpEdge) {
            // 只在"已经落地"时起跳：空中再来一次会把片段从中间重播（观感像抽帧）
            jumpRemainingS = AvatarRig.JUMP.cycleSeconds
        }
        val next = if (jumpRemainingS > 0.0) AvatarActivity.JUMP else activityForSpeed(input.speedMps)
        val previous = activity
        activity = next

        val wanted = clipFor(next)
        val degraded = wanted.clipName !in input.availableClips
        val actual = if (degraded) AvatarRig.IDLE else wanted
        val rate = playbackRateOf(next, input.speedMps) * actual.playbackRateAtBase
        return AvatarMotionOutput(
            activity = next,
            clip = actual,
            playbackRate = rate.coerceIn(MIN_PLAYBACK_RATE, MAX_PLAYBACK_RATE),
            changed = next != previous || degraded,
            degraded = degraded,
        )
    }

    /**
     * 外部把档位强制归零（出舱落地 / 世界平移之后）。
     *
     * 为什么需要：对齐那一帧形象"瞬间站到玩家脚下"，此时若还挂着跳跃剩余时长，
     * 会看到一格"刚落地的姿势"从别处飘过来。
     */
    fun reset() {
        activity = AvatarActivity.IDLE
        jumpRemainingS = 0.0
        wasJumpRequested = false
    }

    /** 速度 → 档位：`< 0.15` 站、`< 2.2` 走、否则跑（阈值依据见 [WALK_TOP_SPEED_MPS]）。 */
    private fun activityForSpeed(speedMps: Double): AvatarActivity {
        if (!speedMps.isFinite() || speedMps < IDLE_SPEED_MPS) return AvatarActivity.IDLE
        return if (speedMps < WALK_TOP_SPEED_MPS) AvatarActivity.WALK else AvatarActivity.RUN
    }

    /** 档位 → 片段（**不看资产里有没有**；可用性由调用方判，缺了降级到待机）。 */
    private fun clipFor(activity: AvatarActivity): AvatarRig.Clip =
        when (activity) {
            AvatarActivity.JUMP -> AvatarRig.JUMP
            AvatarActivity.RUN -> AvatarRig.RUN
            AvatarActivity.WALK -> AvatarRig.WALK
            AvatarActivity.IDLE -> AvatarRig.IDLE
        }

    /**
     * 速度对播放速率的**相对倍数**（第一项）：以片段基准速度为单位，夹在 0.6–1.6。
     *
     * 跳跃与待机不跟速度（跳跃是一段固定动作；待机本来就该慢）。
     */
    private fun playbackRateOf(activity: AvatarActivity, speedMps: Double): Float {
        val clip =
            when (activity) {
                AvatarActivity.WALK -> AvatarRig.WALK
                AvatarActivity.RUN -> AvatarRig.RUN
                else -> return 1f
            }
        if (!speedMps.isFinite() || clip.baseSpeedMps <= 0.0) return 1f
        return (speedMps / clip.baseSpeedMps).toFloat().coerceIn(MIN_SPEED_RATIO, MAX_SPEED_RATIO)
    }

    private fun sanitizedDelta(seconds: Double): Double {
        if (!seconds.isFinite() || seconds <= 0.0) return 0.0
        return seconds.coerceAtMost(MAX_STEP_SECONDS)
    }

    companion object {
        /** 站立判据（米/秒）：0.15 = 摇杆死区对应的速度量级，低于它就是没动。 */
        const val IDLE_SPEED_MPS: Double = 0.15

        /** 走 / 跑分界（米/秒）：1.4 与 3.2 的中点，避免在中间速度来回换片段。 */
        const val WALK_TOP_SPEED_MPS: Double = 2.2

        /** 速度相对倍数下限：低于 0.6 的走速看起来像"慢放拖脚"。 */
        const val MIN_SPEED_RATIO: Float = 0.6f

        /** 速度相对倍数上限：高于 1.6 的跑步片段会"腿抖"。 */
        const val MAX_SPEED_RATIO: Float = 1.6f

        /** 最终速率夹取（含资产补偿倍数）：平台对极端 `setSpeed` 的行为未验证，夹住更稳。 */
        const val MIN_PLAYBACK_RATE: Float = 0.3f
        const val MAX_PLAYBACK_RATE: Float = 3.2f

        /** 单帧时长上限（秒）：切 Stage / 后台恢复后的长帧不该让跳跃"一步跳完"。 */
        const val MAX_STEP_SECONDS: Double = 0.2
    }
}
