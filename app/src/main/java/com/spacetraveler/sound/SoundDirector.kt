package com.spacetraveler.sound

import com.spacetraveler.autopilot.SurfacePhase
import com.spacetraveler.drive.ThrottleTier

/**
 * 组合根一帧要执行的一条音频动作。
 *
 * 只区分「播一次 / 循环播」与「停循环」两类 —— 音量、混音、空间化都由适配层决定，
 * 领域层不碰这些，因为它们在模拟器与真机上参数不同，且改一次要重装才能听。
 */
sealed interface SoundAction {

    /** 起播 [cue]：一次性音效播完即止；`cue.loop == true` 时一直循环到 [Stop]。 */
    data class Play(val cue: SoundCue) : SoundAction

    /** 停掉 [cue] 的循环播放（当前只用于起飞前半段）。 */
    data class Stop(val cue: SoundCue) : SoundAction
}

/**
 * 音频判定所需的一帧飞行状态快照（全部是**只读**读数，来自 `FlightSession` 与地表现场）。
 *
 * @property nowSeconds 单调时钟（秒），只用于冷却窗口，不参与任何声音内容
 * @property surfacePhase 地表现场相位；`IDLE` 表示当前没有起飞 / 降落流程
 * @property tier 当前速度档位（亚光速 / 行星系超巡 / 星系团跃迁 …）
 * @property forwardSpeedKmPerSecond 前进速度（km/s，未做档位换算的**档内**读数）
 * @property systemId 当前所在行星系 id；离开星系 / 跃迁途中为 `null`
 */
data class SoundFrame(
    val nowSeconds: Double,
    val surfacePhase: SurfacePhase,
    val tier: ThrottleTier,
    val forwardSpeedKmPerSecond: Double,
    val systemId: String?,
)

/**
 * **飞行音效状态机**：把「飞行状态变化」翻译成「这一帧该播 / 该停哪几条音效」。
 *
 * ## 为什么单独一层
 *
 * 全部判定都是纯函数式的边沿检测（上一帧 vs 这一帧），没有任何平台依赖：
 * 计时、档位、相位都是调用方传进来的只读数值。因此它在 JVM 单测里可以直接跑，
 * 不需要模拟器，也不需要真的出声 —— 这是 `modular-decoupling.mdc` 要求的
 * "输入来源与业务判定拆开"。
 *
 * 判定全部是**变化即触发**（边沿），不是"状态持续就播"：
 * 帧率变化、暂停恢复、重复进入同一状态都不会重复出声。
 *
 * ## 一跳只出一次声（优先级）
 *
 * 抵达目的地那一帧同时发生两件事：档位落回超巡 + 所在星系变化。
 * 这时只播 [SoundCue.WARP_ARRIVAL]，抑制同一帧的 [SoundCue.DOWNSHIFT] ——
 * 两条叠在一起听感上就是一次糊掉的噪音，而且会让"到站"这件事听不清。
 *
 * ## 阈值来源
 *
 * 见 [START_SPEED_KM_PER_SECOND] 与 [START_COOLDOWN_SECONDS] 的注释。
 */
class SoundDirector {

    private var previousPhase: SurfacePhase? = null
    private var previousTier: ThrottleTier? = null
    private var previousSystemId: String? = null
    private var previousSpeed: Double = 0.0

    /** 上一次"从 0 启动"起播的时刻（秒）；只用于 [START_COOLDOWN_SECONDS] 冷却。 */
    private var lastStartAtSeconds: Double = Double.NEGATIVE_INFINITY

    /** 上一次档位变化的时刻（秒）；降档后速度会被清零重加速，靠它压住误触发的启动音。 */
    private var lastTierChangeAtSeconds: Double = Double.NEGATIVE_INFINITY

    /**
     * 丢弃全部历史。换船、重开场景、调试传送后调用，避免把传送当成"跃迁抵达"。
     */
    fun reset() {
        previousPhase = null
        previousTier = null
        previousSystemId = null
        previousSpeed = 0.0
        lastStartAtSeconds = Double.NEGATIVE_INFINITY
        lastTierChangeAtSeconds = Double.NEGATIVE_INFINITY
    }

    /**
     * 推进一步，返回这一帧要执行的音频动作（按执行顺序，通常 0–2 条）。
     *
     * @param frame 本帧的只读飞行状态
     * @return 有序动作列表；空列表表示这一帧什么也不用做（绝大多数帧都是空的）
     */
    fun update(frame: SoundFrame): List<SoundAction> {
        val actions = ArrayList<SoundAction>(3)
        val phaseNow = frame.surfacePhase
        val phaseBefore = previousPhase
        val tierBefore = previousTier

        // 到站判据：所在星系 id 换了（从 null 进入也算，但首帧不算）。
        val arrivedNewSystem =
            previousSystemId != null &&
                frame.systemId != null &&
                previousSystemId != frame.systemId

        // ---- 1. 起飞：进入 TAKEOFF 起循环，离开时收循环并补"起飞完成" ----
        if (phaseBefore == SurfacePhase.DOCKED && phaseNow == SurfacePhase.TAKEOFF) {
            actions += SoundAction.Play(SoundCue.TAKEOFF_LOOP)
        }
        if (phaseBefore == SurfacePhase.TAKEOFF && phaseNow != SurfacePhase.TAKEOFF) {
            actions += SoundAction.Stop(SoundCue.TAKEOFF_LOOP)
            // 只有"真的飞起来"（回到 IDLE / HOVER）才算起飞完成；被打断（回 DOCKED）不响。
            if (phaseNow != SurfacePhase.DOCKED) {
                actions += SoundAction.Play(SoundCue.TAKEOFF_END)
            }
        }

        // ---- 2. 降落：停靠到位那一帧 ----
        // 起飞被打断（TAKEOFF → DOCKED）不算降落：那不是"落下去"，只是退回停靠位。
        if (phaseBefore != null && phaseBefore != SurfacePhase.DOCKED &&
            phaseBefore != SurfacePhase.TAKEOFF && phaseNow == SurfacePhase.DOCKED
        ) {
            actions += SoundAction.Play(SoundCue.LANDING)
        }

        // ---- 8. 跃迁抵达急停：星系 id 变化 ----
        if (arrivedNewSystem) {
            actions += SoundAction.Play(SoundCue.WARP_ARRIVAL)
        }

        // ---- 4/5/6. 档位变化 ----
        if (tierBefore != null && tierBefore != frame.tier) {
            lastTierChangeAtSeconds = frame.nowSeconds
            // ordinal 越大 = 档位越快（SUBLIGHT=0 → SUPERCRUISE=1 → JUMP_STELLAR=2 …）
            val upshift = frame.tier.ordinal > tierBefore.ordinal
            when {
                // 升进任意跃迁档：跃迁升挡（JUMP_* 在 ThrottleTier 里 ordinal 更大）
                upshift && frame.tier.isJump -> actions += SoundAction.Play(SoundCue.WARP_UPSHIFT)
                // 亚光速 → 行星系超巡：巡航（需求第 4 条，开发人员 2026-12-09 钉的口径）
                upshift && frame.tier == ThrottleTier.SUPERCRUISE ->
                    actions += SoundAction.Play(SoundCue.CRUISE)
                // 回落：降档。到站那一帧已由 WARP_ARRIVAL 独占，不再叠降档声。
                !upshift && !arrivedNewSystem -> actions += SoundAction.Play(SoundCue.DOWNSHIFT)
            }
        }

        // ---- 3. 从 0 启动（不含起飞 / 降落）----
        val crossedZero =
            previousPhase != null &&
                previousSpeed <= ZERO_SPEED_KM_PER_SECOND &&
                frame.forwardSpeedKmPerSecond > START_SPEED_KM_PER_SECOND
        val engagedFlight =
            phaseNow == SurfacePhase.IDLE && !frame.tier.isJump
        val cooledDown =
            frame.nowSeconds - lastStartAtSeconds >= START_COOLDOWN_SECONDS &&
                frame.nowSeconds - lastTierChangeAtSeconds >= START_COOLDOWN_SECONDS
        if (crossedZero && engagedFlight && cooledDown) {
            actions += SoundAction.Play(SoundCue.SHIP_START)
            lastStartAtSeconds = frame.nowSeconds
        }

        previousPhase = phaseNow
        previousTier = frame.tier
        previousSystemId = frame.systemId
        previousSpeed = frame.forwardSpeedKmPerSecond
        return actions
    }

    companion object {

        /**
         * "静止"判据：速度低于 0.05 km/s（= 50 m/s）视为 0。
         *
         * 依据：`FlightDynamics` 的 `setSpeed(0.0)` 会让读数严格为 0，但玩家松开推杆时
         * 仍有极小的残余量；50 m/s 在亚光速档（上限 200 km/s）里占 0.025%，
         * 视觉上就是不动，不会把"慢速滑行"误判成启动。
         */
        const val ZERO_SPEED_KM_PER_SECOND = 0.05

        /**
         * "起来了"判据：速度高于 0.5 km/s。与 [ZERO_SPEED_KM_PER_SECOND] 之间留出
         * 10 倍的回差区间，避免推杆在 0 附近抖动时反复触发。
         */
        const val START_SPEED_KM_PER_SECOND = 0.5

        /**
         * 启动音冷却窗口（秒）。降档会把速度清零（`resetForwardSpeedOnDownshift`），
         * 之后一推杆就是从 0 起速 —— 若不压住，每次降档都会多响一次启动音。
         * 2.0 s 足够覆盖"档位切换 → 重新起速"的过渡（档内加速实测 < 1 s 就过阈）。
         */
        const val START_COOLDOWN_SECONDS = 2.0
    }
}
