package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * **无腿部追踪时的步速估计**：把头显的水平位移折成"人在走多快"（纯 Kotlin，可 JVM 单测）。
 *
 * ## 为什么需要它
 *
 * 有 3 点追踪（头 + 双手）时的常见做法（VRChat 的 Auto Footstep）是：
 * 玩家在房间里真的迈步，头显水平位置随之移动，程序据此驱动下半身动画。
 * 本项目出舱后是"世界不动、人真的在走"（`HoloportPhase.IDLE`），
 * 形象的**位置**已经跟着头显走（`HoloportDriver` 里 `avatarGround = headGround`），
 * 但 `avatarSpeedMps` 恒为 0 ⇒ `AvatarMotion` 一直判成站立，脚不迈步（人平移过去，像滑冰）。
 *
 * 这个类只做一件事：给出一个**足以驱动动画**的平滑速度，而不是精确的物理速度。
 *
 * ## 三个必须处理的噪声源
 *
 * | 噪声 | 现象 | 处理 |
 * | --- | --- | --- |
 * | 站立时的头部晃动 | 1–2 cm、约 1 Hz，瞬时速度能到 0.1 m/s | 一阶低通（[SMOOTHING_TAU_SECONDS]）+ 死区 [DEADBAND_MPS] |
 * | 单帧抖动 / 掉帧 | 一帧 2 mm 也能算出 0.15 m/s | 与上一条同一套低通；`dt` 上限见 [MAX_STEP_SECONDS] |
 * | 瞬移（世界平移 / 调试摆位） | 一帧几米 ⇒ 速度上百米/秒，动画会疯狂加速 | 超过 [MAX_PLAUSIBLE_SPEED_MPS] 视为**重新锚定**：清滤波器，本帧速度按 0 出 |
 *
 * ## 为什么不直接用"位移 / 时间"
 *
 * 站立时头部有自然的微动，逐帧算速度会在 0 与 0.1 m/s 之间抖，表现为"站着也偶尔迈半步"。
 * 低通 + 死区两步是刻意的：死区决定"多慢算站着"，低通决定"停下时脚多快收住"。
 *
 * ## 线程
 *
 * 可变状态，单写者：组合根每帧调一次 [advance]（与 `HoloportDriver` 同一个调用点）。
 */
class HeadMotionSampler {

    /** 上一次采样的水平位置；`null` = 还没采过（首帧只记位置，速度按 0 出）。 */
    private var lastPoint: HorizontalPoint? = null

    /** 低通之后的速度（米/秒）：唯一对外输出的量。 */
    private var smoothedMps: Double = 0.0

    /**
     * 推进一帧。
     *
     * @param headGround 头显的水平位置（米，世界水平坐标；与 `HoloportInput.headGround` 同一口径）
     * @param deltaSeconds 本帧时长（秒）；非正 / 非有限时**不推进**（按 0 处理）
     * @return 本帧步速（米/秒，≥ 0）；低于死区时恒为 0
     */
    fun advance(headGround: HorizontalPoint, deltaSeconds: Double): Double {
        val previous = lastPoint
        lastPoint = headGround
        if (previous == null) {
            smoothedMps = 0.0
            return 0.0
        }
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0.0) return output()
        val dt = deltaSeconds.coerceAtMost(MAX_STEP_SECONDS)
        val raw = distance(previous, headGround) / dt
        if (!raw.isFinite()) {
            // 坐标里混进 NaN：清滤波器，宁可这一帧算站着，也不要把 NaN 传进动画
            smoothedMps = 0.0
            return 0.0
        }
        if (raw > MAX_PLAUSIBLE_SPEED_MPS) {
            // 瞬移（世界平移 / 调试摆位 / 切 Stage）：不是"走得很快"，重新锚定
            smoothedMps = 0.0
            return 0.0
        }
        val alpha = 1.0 - exp(-dt / SMOOTHING_TAU_SECONDS)
        smoothedMps += (raw - smoothedMps) * alpha
        return output()
    }

    /**
     * 把内部状态清零（形象被**摆位**到别处时调，例如出舱落地 / 调试平移）。
     *
     * 不清的话下一帧会把这次摆位当成一次大步位移。
     */
    fun reset() {
        lastPoint = null
        smoothedMps = 0.0
    }

    /** 死区之后的输出（米/秒）。 */
    private fun output(): Double {
        if (!smoothedMps.isFinite() || smoothedMps < DEADBAND_MPS) return 0.0
        return smoothedMps.coerceAtMost(MAX_PLAUSIBLE_SPEED_MPS)
    }

    /** 两点水平距离（米）。只取水平分量：上下楼 / 蹲起不该算成"在走"。 */
    private fun distance(a: HorizontalPoint, b: HorizontalPoint): Double {
        val dx = b.xM - a.xM
        val dz = b.zM - a.zM
        return sqrt(dx * dx + dz * dz)
    }

    companion object {
        /**
         * 低通时间常数（秒）。
         *
         * 0.12 s：约 3 帧（72 Hz）追到 63%。再小滤不掉晃动，再大则"停下后脚还在迈"，
         * 与 `AvatarMotion` 的换片段交叉淡入（0.15 s）大致同一节拍。
         */
        const val SMOOTHING_TAU_SECONDS: Double = 0.12

        /**
         * 站立判据（米/秒）。
         *
         * 0.12：静止时头部自然晃动经上述低通之后一般落在 0.05 m/s 以下；
         * 真人慢走约 0.8–1.4 m/s，隔着十倍以上的余量，不会把走路误判成站着。
         * 它必须略低于 `AvatarMotion.IDLE_SPEED_MPS`（0.15），否则"走起来了但动画还是站立"。
         */
        const val DEADBAND_MPS: Double = 0.12

        /**
         * 单帧时长上限（秒）：与 `HoloportDriver.MAX_STEP_SECONDS` 同一口径，
         * 挡住切 Stage / 后台恢复后的长帧把一小段位移算成"很慢"（或反之）。
         */
        const val MAX_STEP_SECONDS: Double = 0.2

        /**
         * 可信步速上限（米/秒）。
         *
         * 6.0：人类短跑约 8–10 m/s，但本项目玩家在房间里走，超过 6 只可能是瞬移
         * （世界平移一帧可达数米）。超了就当重新锚定，不拿它驱动动画。
         */
        const val MAX_PLAUSIBLE_SPEED_MPS: Double = 6.0
    }
}
