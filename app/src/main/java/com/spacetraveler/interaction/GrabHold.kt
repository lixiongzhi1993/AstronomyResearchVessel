package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import kotlin.math.ceil

/**
 * **抓握状态机**（纯函数、零 SDK、时间由调用方注入）。
 *
 * ## 两个语义共用一条状态机
 *
 * ```
 *              即时部位：当帧
 *   IDLE ──────────────────────────────▶ GRABBED ──松开握拳──▶ IDLE
 *     │                                     ▲
 *     └─ 自锁定部位：CHARGING ──满 3 s──────┘  （松开 → IDLE，并记下 lockedPartId）
 * ```
 *
 * 两条容易漏的规则：
 *
 * 1. **自锁定松手即锁定**：`GRABBED → IDLE` 发生在松拳那一帧，同时记下
 *    [State.lockedPartId]；下一次要再走一遍 `CHARGING`（不能"松手再握立刻又搬走"）。
 * 2. **CHARGING 期间手移开 / 换部位 = 重新计时**：否则玩家可以在每件物体上各握 1 s，
 *    攒满 3 s 后随便搬一件。
 *
 * ## 为什么状态机不管"跟手 / 偏转"
 *
 * 跟手是位姿问题（手 → 物体偏移 / 关节角度），由适配层每帧算；状态机只回答
 * "现在能不能抓、抓着没有、属于哪种语义"。混在一起会让单测必须构造手部位姿，
 * 而这里的核心判据只有时间与部位。
 *
 * ## 时间
 *
 * 所有时间由调用方传入（单调递增秒）。内部不读 `System.nanoTime()`，因此可以对同一段
 * 输入序列逐帧重放（无头可复现）。
 *
 * @param modeOfPart 部位 id → 抓握语义；未知 id 返回 `null`（调用方按"不可抓"处理）
 * @param selfLockSeconds 自锁定确认时长（秒）；只用于覆盖测试，产品值见 [GrabCatalog.SELF_LOCK_SECONDS]
 */
class GrabHold(
    private val modeOfPart: (String) -> GrabMode? = { GrabCatalog.find(it)?.mode },
    private val selfLockSeconds: Double = GrabCatalog.SELF_LOCK_SECONDS,
) {

    /** 抓握阶段。 */
    enum class Phase {

        /** 没有在抓、也没有在攒时长（物体可能处于"已锁定"状态，见 [State.lockedPartId]）。 */
        IDLE,

        /** 正在按着自锁定部位攒时长。 */
        CHARGING,

        /** 已抓住（即时部位 = 正在操作功能；自锁定部位 = 整件跟手）。 */
        GRABBED,
    }

    /**
     * 一帧的对外状态。
     *
     * @param phase 阶段
     * @param partId 当前抓住 / 正在攒时长的部位（`null` = 没有目标）
     * @param mode 当前部位的抓握语义（`null` = 没有目标）
     * @param progress 自锁定进度 `0..1`（`GRABBED` 时恒 1；即时部位恒 1）
     * @param lockedPartId 最近一次自锁定抓握松手后锁定的部位（诊断用；`null` = 还没锁定过）
     */
    data class State(
        val phase: Phase = Phase.IDLE,
        val partId: String? = null,
        val mode: GrabMode? = null,
        val progress: Float = 0f,
        val lockedPartId: String? = null,
    )

    private var phase: Phase = Phase.IDLE
    private var partId: String? = null
    private var mode: GrabMode? = null
    private var chargeStartedAtSeconds: Double = 0.0
    private var progress: Float = 0f
    private var lockedPartId: String? = null

    /** 倒计时沿用计时手的实际位置（内容空间，米），不受各部位命中校准的平移影响。 */
    data class Charge(val handM: Vec3?, val secondsLeft: Int)

    private var chargeHandM: Vec3? = null

    /** 与解锁读同一份进度。只在蓄力时给出剩余整秒，松开、强制抓取也不会残留读数。 */
    val charge: Charge?
        get() {
            if (phase != Phase.CHARGING) return null
            return Charge(chargeHandM, ceil((1.0 - progress) * selfLockSeconds).toInt().coerceAtLeast(1))
        }

    /** 当前状态（不推进）。 */
    fun state(): State =
        State(phase = phase, partId = partId, mode = mode, progress = progress, lockedPartId = lockedPartId)

    /**
     * 推进一帧。
     *
     * ## `ownerPartId`：跨模块的"单手一件"闸（2026-12-12，BUG-0329 复现第 2 次）
     *
     * 六个抓握模块共用同一个握拳键，各自判几何 ⇒ 抓着 B 经过 A 时两个模块都会**起抓**，
     * 玩家看到两件一起跟手（BUG-0329）。判据只能有一个出口，所以由组合根在帧首问
     * "上一帧谁在持有"（[com.spacetraveler.tablet.GrabArbitrationHost.holderPartId]），
     * 再把它传给每个模块：**已经有人拿着东西时，别人只许保持、不许起抓**。
     *
     * 三条边界：
     * - 只在 [Phase.IDLE] 拦"起抓"，[Phase.CHARGING] / [Phase.GRABBED] 只认自己的 partId；
     * - `CHARGING` 期间发现持有者变成了别人 → 立刻归零（两个模块同帧起抓时的裁决）；
     * - `ownerPartId == null`（空手）时行为与改前完全一致（单测可原样锁住旧口径）。
     *
     * @param hitPartId 本帧手与之重叠的可抓握部位 id；`null` = 没有重叠
     * @param gripHeld 是否保持握拳
     * @param nowSeconds 单调时钟（秒）；只要单调即可，不要求从 0 开始
     * @param ownerPartId 本帧**别的模块**正在持有 / 蓄力的部位（`null` = 空手）。
     *   与本模块的 `partId` 不同且非 `null` 时不许起抓
     * @param handM 本帧掌心或捏合点（内容空间，米），只供提示定位，不参与判定
     * @return 本帧状态
     */
    fun update(
        hitPartId: String?,
        gripHeld: Boolean,
        nowSeconds: Double,
        ownerPartId: String? = null,
        handM: Vec3? = null,
    ): State {
        if (!nowSeconds.isFinite()) return state()
        chargeHandM = handM
        // 别人已经在拿着东西：本模块这一帧只允许"继续"，不允许"开始"
        val blockedByOwner = ownerPartId != null && ownerPartId != partId
        if (phase == Phase.CHARGING && blockedByOwner) {
            // 同帧两个模块都起了抓：先到者（组合根记下的持有者）赢，这里让位
            resetToIdle()
            return state()
        }
        val effectiveHit = if (phase == Phase.IDLE && blockedByOwner) null else hitPartId
        when (phase) {
            Phase.GRABBED -> if (!gripHeld) finishRelease()
            Phase.CHARGING -> {
                val switchOrLost = !gripHeld || hitPartId == null || hitPartId != partId
                if (switchOrLost) {
                    resetToIdle()
                    // 换到另一个部位时立刻按新部位重新判定：即时部位当帧抓住，
                    // 自锁定部位从头计时（旧时长的清零就是这条规则的执行方式）
                    if (gripHeld && hitPartId != null) begin(hitPartId, nowSeconds)
                } else {
                    val elapsed = nowSeconds - chargeStartedAtSeconds
                    progress = (elapsed / selfLockSeconds.coerceAtLeast(MIN_HOLD_SECONDS)).toFloat().coerceIn(0f, 1f)
                    if (progress >= 1f) {
                        phase = Phase.GRABBED
                        progress = 1f
                    }
                }
            }
            Phase.IDLE -> if (gripHeld && effectiveHit != null) begin(effectiveHit, nowSeconds)
        }
        return state()
    }

    /**
     * 强制进入"已抓起"（**调试后门**）。
     *
     * 模拟器不派发握持 / 手部握拳的真实事件时，3 s 长按无法在模拟器上完成；
     * 产品路径**不要**调它，正常路径必须先走 `CHARGING` 满时长。
     * 松手 / 放下语义与自然抓起完全一致。
     *
     * @param partId 要抓起的部位 id（未知 id 直接忽略，保持原状态）
     */
    fun forceGrab(partId: String) {
        val partMode = modeOfPart(partId) ?: return
        phase = Phase.GRABBED
        this.partId = partId
        mode = partMode
        progress = 1f
    }

    /**
     * 强制松手（切 Stage / 释放装配 / 调试指令）。
     *
     * 物体留在原地并重新锁定（自锁定语义），与自然松手同一条路径。
     */
    fun release() = finishRelease()

    /** 按部位语义开始：即时当帧抓住，自锁定从头计时。 */
    private fun begin(hitPartId: String, nowSeconds: Double) {
        val partMode = modeOfPart(hitPartId) ?: return
        partId = hitPartId
        mode = partMode
        when (partMode) {
            GrabMode.INSTANT -> {
                phase = Phase.GRABBED
                progress = 1f
            }
            GrabMode.SELF_LOCKING -> {
                phase = Phase.CHARGING
                chargeStartedAtSeconds = nowSeconds
                progress = 0f
            }
        }
    }

    /** 松手：自锁定部位记入 [lockedPartId]，其余只回到空闲。 */
    private fun finishRelease() {
        if (phase == Phase.GRABBED && mode == GrabMode.SELF_LOCKING) {
            lockedPartId = partId
        }
        resetToIdle()
    }

    /** 回到空闲（**不清** [lockedPartId]：它是"哪件已被锁定"的记忆）。 */
    private fun resetToIdle() {
        phase = Phase.IDLE
        partId = null
        mode = null
        progress = 0f
    }

    private companion object {

        /** 长按时长的下限（秒）：防止配置写 0 时除零；产品值是 3 s。 */
        const val MIN_HOLD_SECONDS: Double = 1e-3
    }
}
