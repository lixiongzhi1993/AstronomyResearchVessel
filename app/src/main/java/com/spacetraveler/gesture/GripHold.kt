package com.spacetraveler.gesture

import com.spacetraveler.avatar.gesture.FingerPose
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureEvidence

/**
 * 一只手的**抓握信号**（连续量 + 单帧二值，供 [GripHold] 做双阈值滞回）。
 *
 * @param valid 本帧有没有可用手部关节（`false` = 没手 / 不是 26 关节追踪）
 * @param curledCount 四指里被判 [FingerPose.CURLED] 的根数（0–4）。它是握拳的**连续量**：
 *   真机上它会在 4 → 3 → 2 之间来回穿，正是"抓着抓着掉了"的来源
 * @param fist 分类器这一帧是否判成 [HandGesture.FIST]（进入的严格条件）
 * @param blockedByOtherGesture 同一帧已经有**稳定**捏合成立 —— 抓握不许和它同时生效
 *   （"同一次手势只允许一个语义"，见手势规范 §五）。判**瞬时**分类结果不在此列：
 *   握拳抖动会闪一帧剑指，按单帧挡会直接松手。
 */
data class HandGripSignal(
    val valid: Boolean = false,
    val curledCount: Int = 0,
    val fist: Boolean = false,
    val blockedByOtherGesture: Boolean = false,
) {
    companion object {
        /** 一只手的四根手指。 */
        const val MAX_CURLED_COUNT: Int = 4

        /** 没有信号（没手 / 不是手部追踪）。 */
        val NONE = HandGripSignal()
    }
}

/**
 * 从分类器证据里读抓握信号（**纯函数**，JVM 可测）。
 *
 * 为什么要读"证据"而不是只读手势：握拳的进入与保持需要**两个不同的量**——
 * 进入用分类器的严格判据（[HandGesture.FIST]），保持用连续量
 * [HandGripSignal.curledCount]。只读离散手势就回到单阈值，抖一帧就掉。
 */
object HandGripSignalReader {

    /**
     * @param evidence 本帧分类证据（`HandGestureEvidence.NONE` 表示没有手 / 不是手部追踪）
     * @return 抓握信号
     */
    fun of(evidence: HandGestureEvidence): HandGripSignal {
        if (evidence === HandGestureEvidence.NONE) return HandGripSignal.NONE
        val curled =
            listOf(evidence.indexPose, evidence.middlePose, evidence.ringPose, evidence.littlePose)
                .count { it == FingerPose.CURLED }
        val fist = evidence.gesture == HandGesture.FIST
        // 2026-12-11 修正：这里**不再**按分类器的瞬时判决挡握拳。
        //
        // 旧写法把 `SWORD` 也算成"被别的语义占住"，与真机现象直接冲突：
        // 握拳抖动时分类器会在 FIST 与剑指之间闪一帧（2026-12-09 实测 3 s 内 8 次进入），
        // 一帧闪成剑指 → 立刻松手 → 推杆"推到一半被放开"。而剑指的指形是
        // "食指 + 中指伸直、无名指 + 小指蜷起"（2 根蜷），正好还在保持阈值内，
        // 判成过渡姿势才对；它是不是**故意**的剑指命令，要看它是否**稳定**，
        // 那由调用方（[com.spacetraveler.tablet.CabinFistKeys] 的稳定捏合）负责，
        // 不归本读取器按单帧判决决定。
        //
        // 捏合同理：调用方传的是 `PinchHold` **去抖后**的结果，不是分类器的瞬时值。
        val blocked = false
        return HandGripSignal(
            valid = true,
            curledCount = curled,
            fist = fist,
            blockedByOtherGesture = blocked,
        )
    }
}

/**
 * 抓握键（握拳）的**稳定器**：双阈值滞回 + 短时丢帧容忍。
 *
 * ## 为什么必须和 [PinchHold] 同一套口径（2026-12-11 用户决定）
 *
 * 捏合通道早就改成双阈值（因为"铃铛拿起来就掉"），但握拳一直是**单阈值 + 0.25 s 松手保持**：
 * 进入侧没有余量。真机 `CABIN-GESTURE` 读数里 3 s 出现 8 次握拳进入，正是
 * "四指里任意一根一帧判成 NEUTRAL，整个手势就掉成手枪指向"。
 * 只兜住退出、不兜住进入，等价于把抖动从"松手"改成"根本没抓住"。
 *
 * ## 阈值（都来自分类器已实测的边界，不另造数字）
 *
 * | 判据 | 值 | 依据 |
 * | --- | --- | --- |
 * | 进入需蜷起 | ≥ [ENTER_MIN_CURLED] 且分类器判 FIST | [com.spacetraveler.avatar.gesture.HandGestureClassifier] 的 FIST 宽档就是"至少三指蜷起" |
 * | 保持需蜷起 | ≥ [HOLD_MIN_CURLED] | 比进入松一根手指：半蜷的过渡姿势里玩家仍然想抓着 |
 * | 丢帧容忍（未持有） | [PICK_LOSS_GRACE_SECONDS] | 与 [PinchHold.PICK_LOSS_GRACE_SECONDS] 同一量级 |
 * | 丢帧容忍（已持有） | [HOLD_LOSS_GRACE_SECONDS] | 沿用原 `RELEASE_HOLD_SECONDS = 0.25 s` 的实测值 |
 *
 * ## 与捏合的关系
 *
 * 同帧出现**稳定**捏合时**立刻**松掉抓握（`blockedByOtherGesture`）：两种语义不许叠加，
 * 否则玩家捏一下面板就顺手把推杆扔掉。剑指的**瞬时**判决不算（见 [HandGripSignalReader.of]）。
 * 否则玩家捏一下面板就顺手把推杆扔掉。
 */
object GripHold {

    /** 进入握拳至少需要蜷起的指数（与分类器 FIST 宽档一致）。 */
    const val ENTER_MIN_CURLED: Int = 3

    /** 保持握拳至少需要蜷起的指数（比进入松一根）。 */
    const val HOLD_MIN_CURLED: Int = 2

    /** 未持有时的丢帧容忍（秒）：晚一点抓住比抓错轻。 */
    const val PICK_LOSS_GRACE_SECONDS: Double = 0.15

    /** 已持有时的丢帧容忍（秒）：沿用真机实测的 0.25 s。 */
    const val HOLD_LOSS_GRACE_SECONDS: Double = 0.25

    // 过渡手形只短时续持。真握拳每帧续期，静止和快速拖动都不限时。
    const val PARTIAL_GRACE_SECONDS: Double = 0.60

    /**
     * 推进一帧。
     *
     * @param previous 上一帧状态（第一帧传默认值）
     * @param signal 本帧抓握信号
     * @param nowSeconds 单调时钟（秒）；非有限值按"本帧不推进"处理
     * @param lossGraceSeconds 本次推进允许的丢帧时长（秒）
     * @return 新状态与两个边沿
     */
    fun next(
        previous: HoldState,
        signal: HandGripSignal,
        nowSeconds: Double,
        lossGraceSeconds: Double = if (previous.held) HOLD_LOSS_GRACE_SECONDS else PICK_LOSS_GRACE_SECONDS,
    ): HoldStep {
        if (!nowSeconds.isFinite() || !lossGraceSeconds.isFinite() || lossGraceSeconds < 0.0) {
            return HoldStep(previous)
        }
        // ① 没有手部数据：已持有的按 grace 撑住，超时才结束
        if (!signal.valid) {
            if (!previous.held) return HoldStep(previous)
            val lastValid = previous.lastValidSeconds
            val withinGrace = lastValid.isFinite() && nowSeconds - lastValid <= lossGraceSeconds
            return if (withinGrace) {
                HoldStep(previous)
            } else {
                HoldStep(HoldState(held = false, lastValidSeconds = lastValid), ended = true)
            }
        }
        val strong = signal.fist && signal.curledCount >= ENTER_MIN_CURLED
        val alive = previous.copy(
            lastValidSeconds = nowSeconds,
            lastFistSeconds = if (strong) nowSeconds else previous.lastFistSeconds,
        )
        // ② 同帧被捏合 / 剑指占住：立刻松手（两种语义不许叠加）
        if (signal.blockedByOtherGesture) {
            return if (previous.held) {
                HoldStep(alive.copy(held = false, startedAtSeconds = Double.NaN), ended = true)
            } else {
                HoldStep(alive)
            }
        }
        val curled = signal.curledCount.coerceIn(0, HandGripSignal.MAX_CURLED_COUNT)
        return if (previous.held) {
            val recentFist = nowSeconds - alive.lastFistSeconds <= PARTIAL_GRACE_SECONDS
            if (curled >= HOLD_MIN_CURLED && recentFist) {
                HoldStep(alive)
            } else {
                HoldStep(alive.copy(held = false, startedAtSeconds = Double.NaN), ended = true)
            }
        } else {
            if (strong) {
                HoldStep(alive.copy(held = true, startedAtSeconds = nowSeconds), started = true)
            } else {
                HoldStep(alive)
            }
        }
    }

    /** 一行读数（调试通道 / 日志用）：`held=1.42s` / `—`。 */
    fun describe(state: HoldState, nowSeconds: Double): String = PinchHold.describe(state, nowSeconds)
}
