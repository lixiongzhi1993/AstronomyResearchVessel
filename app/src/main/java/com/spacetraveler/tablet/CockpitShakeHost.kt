package com.spacetraveler.tablet

import com.spacetraveler.autopilot.SurfacePhase
import com.spacetraveler.drive.TierTransition
import com.spacetraveler.flight.CockpitShake
import com.spacetraveler.flight.ShakeModel
import com.spacetraveler.flight.isStartStopCrossing

/**
 * 座舱抖动的**事件判定**：这一帧发生了哪几件"该抖"的事（需求 2026-12-10 第 1–4 条）。
 *
 * ## 为什么单独一层
 *
 * 判定全是"上一帧 vs 这一帧"的边沿比较，不依赖任何平台、不改变飞行状态。
 * 抽出来之后组合根只剩"把事件下发到 [com.spacetraveler.flight.CockpitShake]"，
 * 而判定本身可以在 JVM 单测里逐帧喂（模拟器帧循环只有约 1 Hz，看不出波形）。
 *
 * ## 状态归属（单一写者）
 *
 * 上一帧相位 / 速度、"是否已为这次升档抖过"、两条 pending（抵达 / 贴脸结束）
 * 全部住在这里；组合根不再持有这些字段。pending 由外部**事件入口**置位
 * （[requestWarpExit] / [requestArrivalTouchdown]），在下一帧 [update] 里被消费。
 *
 * ## 抖动与音效的同一条边沿
 *
 * 表里的相位边沿与 `sound/SoundDirector` 的判定**逐条对应**：同一条相位变化在同一帧
 * 既产出音频动作、也产出这里的 [ShakeEvent]。
 */
class CockpitShakeHost {

    /** 上一帧的地表相位；`null` = 还没推过帧。 */
    private var previousPhase: SurfacePhase? = null

    /** 上一帧的前进速度（km/s）。 */
    private var previousSpeedKmPerSecond: Double = 0.0

    /** 上一次已经为它产出过 `TierShift` 的迁移；防止同一迁移每帧重复触发。 */
    private var lastTransition: TierTransition? = null

    /** 本帧有"退出跃迁抵达"待消费（由 `handleWarpExit` 置位）。 */
    private var pendingWarpExit: Boolean = false

    /** 本帧"贴脸表演刚结束"待消费（由 `advanceArrivalApproach` 置位）。 */
    private var pendingArrivalTouchdown: Boolean = false

    /**
     * 登记"退出跃迁抵达"：下一帧 [update] 产出 [ShakeEvent.WarpExit]。
     *
     * 由组合根在 `handleWarpExit` 里调用（那一帧还不能判定，档位与相位是同帧后写的）。
     */
    fun requestWarpExit() {
        pendingWarpExit = true
    }

    /**
     * 登记"贴脸表演结束"：下一帧 [update] 产出 [ShakeEvent.ArrivalTouchdown]。
     *
     * 由 `advanceArrivalApproach` 在进度到 1 时调用（需求 2026-12-10 第 4 条）。
     */
    fun requestArrivalTouchdown() {
        pendingArrivalTouchdown = true
    }

    /**
     * 推进一步，返回这一帧要下发的抖动事件（按执行顺序，通常 0–2 条）。
     *
     * @param deltaSeconds 本帧秒数；`<= 0` 不判定（只把迁移对象记为已见）
     * @param phase 本帧地表相位
     * @param speedKmPerSecond 本帧前进速度（km/s）
     * @param transition 会话最近一次档位迁移；`null` = 还没换过档
     * @return 有序事件列表；空列表表示这一帧不用抖
     */
    fun update(
        deltaSeconds: Float,
        phase: SurfacePhase,
        speedKmPerSecond: Double,
        transition: TierTransition?,
    ): List<ShakeEvent> {
        if (!(deltaSeconds > 0f)) {
            // 暂停帧也要记住迁移对象，否则恢复那一帧会把它当成"新换挡"再抖一次
            lastTransition = transition
            return emptyList()
        }
        val events = ArrayList<ShakeEvent>(2)
        val before = previousPhase
        // 地表流程的边沿优先：这些相位里的速度变化是流程的**结果**，
        // 不能再叠一次"引擎启停"（音频侧同样只在 IDLE 判启停）。
        val landingDocked =
            before != null &&
                before != SurfacePhase.DOCKED &&
                before != SurfacePhase.TAKEOFF &&
                phase == SurfacePhase.DOCKED
        val takeoffStarted = before == SurfacePhase.DOCKED && phase == SurfacePhase.TAKEOFF
        val takeoffEnded = before == SurfacePhase.TAKEOFF && phase != SurfacePhase.TAKEOFF
        when {
            landingDocked -> events += ShakeEvent.Landing
            takeoffStarted -> events += ShakeEvent.TakeoffLoopStart
            takeoffEnded -> {
                events += ShakeEvent.TakeoffLoopRelease
                // 被打断（回 DOCKED）不算起飞完成；音频侧同样不播 `takeoffEnd`
                if (phase != SurfacePhase.DOCKED) events += ShakeEvent.TakeoffFinish
            }
            // 贴脸结束排第一：它的窗口严格对齐抵达音效剩下的 3.0 s，
            // 不能被同帧的"档位落回超巡"顶掉（抵达那几帧档位刚变）
            pendingArrivalTouchdown -> events += ShakeEvent.ArrivalTouchdown
            // 退出跃迁同理：抵达会强制落回超巡，那一跳是**结果**不是原因
            pendingWarpExit -> events += ShakeEvent.WarpExit
            phase == SurfacePhase.IDLE && isStartStopCrossing(previousSpeedKmPerSecond, speedKmPerSecond) ->
                events += ShakeEvent.EngineStartStop
            transition != null && transition != lastTransition -> events += ShakeEvent.TierShift(transition)
        }
        pendingArrivalTouchdown = false
        pendingWarpExit = false
        previousSpeedKmPerSecond = speedKmPerSecond
        previousPhase = phase
        lastTransition = transition
        return events
    }

    /**
     * 把 [update] 产出的**事件**映射成抖动配方，下发到 [shake] 并逐条打日志。
     *
     * 判定与配方都在这里，组合根只剩一句调用：抖动与音效走同一条边沿
     * （需求 2026-12-10 第 1–4 条），任何一方新增窗口都不改组合根。
     *
     * 模拟器 Stage 帧循环在头姿静止时只有约 1 Hz（KB C31），2 s 的抖动只落到两帧上，
     * 肉眼与截图都看不出波形 —— 所以每条事件都必须打一行日志，日志是唯一判据。
     *
     * @param events 本帧事件（[update] 的返回值）
     * @param shake 抖动波形状态机（唯一写者仍是它自己，这里只调它的公开入口）
     * @param log 日志出口（组合根传 `Log.i` 的包装，便于 JVM 单测断言行文）
     */
    fun applyEvents(events: List<ShakeEvent>, shake: CockpitShake, log: (String) -> Unit) {
        for (event in events) {
            when (event) {
                ShakeEvent.Landing -> trigger(shake, ShakeModel.Presets.LANDING, "降落到位", log)
                ShakeEvent.TakeoffLoopStart -> {
                    val sustain = ShakeModel.Presets.TAKEOFF_LOOP
                    shake.sustain(sustain)
                    log(
                        "SHAKE: 开始保持 起飞前半段 幅频=${sustain.code} " +
                            "幅度=${sustain.peakAmplitudeDegrees}° 频率=${sustain.frequencyHz}Hz " +
                            "起振=${sustain.attackSeconds}s 收振=${sustain.releaseSeconds}s",
                    )
                }
                ShakeEvent.TakeoffLoopRelease -> {
                    // 保持型已经自然衰减完（被别的配方顶掉）就不再打日志，避免假证据
                    if (shake.isSustaining) {
                        shake.releaseSustain()
                        log("SHAKE: 松开保持 起飞前半段结束")
                    }
                }
                ShakeEvent.TakeoffFinish -> trigger(shake, ShakeModel.Presets.TAKEOFF_END, "起飞完成", log)
                ShakeEvent.ArrivalTouchdown ->
                    trigger(shake, ShakeModel.Presets.ARRIVAL_TOUCHDOWN, "贴脸表演结束", log)
                ShakeEvent.WarpExit -> trigger(shake, ShakeModel.Presets.WARP_EXIT, "退出跃迁抵达", log)
                ShakeEvent.EngineStartStop -> trigger(shake, ShakeModel.Presets.START_STOP, "引擎启停", log)
                is ShakeEvent.TierShift -> {
                    val transition = event.transition
                    trigger(
                        shake,
                        ShakeModel.Presets.TIER_SHIFT,
                        "档位切换 ${transition.from.titleZh}→${transition.to.titleZh}",
                        log,
                    )
                }
            }
        }
    }

    /**
     * 触发一段定长抖动并打一行日志。
     *
     * @param shake 抖动波形状态机
     * @param profile 抖动配置
     * @param reason 触发原因（日志可读性）
     * @param log 日志出口
     */
    private fun trigger(
        shake: CockpitShake,
        profile: ShakeModel.Profile,
        reason: String,
        log: (String) -> Unit,
    ) {
        shake.trigger(profile)
        log(
            "SHAKE: 触发 $reason 幅频=${profile.code} " +
                "幅度=${profile.peakAmplitudeDegrees}° 频率=${profile.frequencyHz}Hz " +
                "时长=${profile.durationSeconds}s",
        )
    }
}

/** 一帧里"该抖什么"的事件（由 [CockpitShakeHost] 产出、组合根下发到抖动状态机）。 */
sealed interface ShakeEvent {

    /** 降落到位：`AA` 6.024 s（= `landing` 素材时长）。 */
    data object Landing : ShakeEvent

    /** 起飞前半段开始：`AA` 保持型（随 `takeoffLoop` 起、随相位离开停）。 */
    data object TakeoffLoopStart : ShakeEvent

    /** 起飞前半段结束：松开保持型，按收振段衰减。 */
    data object TakeoffLoopRelease : ShakeEvent

    /** 起飞完成：`CB` 1.70 s（`takeoffEnd` 起点到 RMS 峰值）。 */
    data object TakeoffFinish : ShakeEvent

    /** 贴脸表演结束：`BC` 3.0 s（抵达音效剩余窗口）。 */
    data object ArrivalTouchdown : ShakeEvent

    /** 退出跃迁抵达：`AC`（白光那一瞬的减速震颤）。 */
    data object WarpExit : ShakeEvent

    /** 引擎启停：`CA` 2.0 s（与 `shipStart` 音效同一条边沿）。 */
    data object EngineStartStop : ShakeEvent

    /**
     * 升 / 降档：`BD` 1.0 s。
     *
     * @property transition 这次迁移（日志要写"从哪档到哪档"）
     */
    data class TierShift(val transition: TierTransition) : ShakeEvent
}
