package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * 推杆底座后方三个速度按钮的**命令状态**（纯函数 + 时间可注入，JVM 可测）。
 *
 * ## 三个按钮各自的落点
 *
 * | 按钮 | 杆位 | 语义 | 不可用时 |
 * | --- | --- | --- | --- |
 * | `速度Min` | `0.03`（退档档位边界） | 后退方向的最大速度 | 跃迁档没有后退速度 ⇒ 置灰 |
 * | `速度0` | `0.5`（零速点） | 低速档 = 0；超巡 = 在 0 附近抖动 | 跃迁档不存在 0 速 ⇒ 置灰 |
 * | `速度Max` | `0.96`（越界档下沿） | 本档最高速，不含越界档 | 一直可用 |
 *
 * ## 为什么「速度0」在超巡要抖
 *
 * 超巡的最低速是 `0.001c`（`ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND`），物理上不存在 0。
 * 用户 2026-12-09 明确要"在 0 附近抖动（正最低巡航速度 / 负最低巡航速度）"：
 * 杆位在 `0.5` 上下各让一点，于是目标速度在 `+v_min` 与 `-v_min` 之间来回切，
 * 飞船的平均位移停在 0 附近。
 *
 * 抖幅只有 [ZERO_JITTER_AMPLITUDE]（杆位的 0.15%，140 mm 行程上约 0.2 mm）：
 * **看得见读数在变，看不见杆在抖**。抖频 [ZERO_JITTER_HZ] = 2 Hz，
 * 一次完整来回 0.5 s，与"驻留悬停"的观感同量级。
 *
 * ## 为什么按钮是"滑过去"而不是"瞬移"
 *
 * 用户原话"点击后速度推杆滑动到对应的位置"。所以本类给出的是**目标杆位**，
 * 由 [nextDesired] 按 [slidePerSecond] 逐帧逼近；到达后 `speedMin/speedMax` 自动结束
 * （`速度0` 在低速档也结束；在超巡则一直保持抖动）。
 */
class CockpitSpeedCommand(
    private val slidePerSecond: Float = SLIDE_PER_SECOND,
    private val zeroJitterAmplitude: Float = ZERO_JITTER_AMPLITUDE,
    private val zeroJitterHz: Float = ZERO_JITTER_HZ,
) {

    /** 三个速度按钮。 */
    enum class Button {
        /** 后退方向最大速度（退档档位边界）。 */
        MIN,

        /** 零速（超巡为 0 附近抖动）。 */
        ZERO,

        /** 本档最高速（越界档下沿）。 */
        MAX,
    }

    /** 当前正在执行的按钮命令；`null` = 没有命令。 */
    var active: Button? = null
        private set

    /**
     * 按钮在当前档位是否可用。
     *
     * 跃迁档没有后退速度、也不存在 0 速，所以 `MIN` / `ZERO` 置灰；
     * `MAX` 在每一档都有意义（本档最高速）。
     *
     * @param button 按钮
     * @param tier 当前档位
     */
    fun enabled(button: Button, tier: ThrottleTier): Boolean =
        when (button) {
            Button.MAX -> true
            Button.MIN, Button.ZERO -> !tier.isJump
        }

    /**
     * 按下按钮。
     *
     * @return `true` = 命令已接受；`false` = 该档位下按钮不可用（调用方画置灰态）
     */
    fun activate(button: Button, tier: ThrottleTier): Boolean {
        if (!enabled(button, tier)) return false
        active = button
        return true
    }

    /** 取消当前命令（玩家抓住推杆 / 点了另一个按钮 / 切档到不可用档）。 */
    fun cancel() {
        active = null
    }

    /**
     * 本帧的**目标杆位**。
     *
     * @param current 当前实际杆位（滑行的起点）
     * @param tier 当前档位
     * @param nowSeconds 单调时钟（秒），只用于超巡抖动相位
     * @param deltaSeconds 帧间隔（秒）
     * @return 目标杆位；`null` = 本帧没有命令
     */
    fun nextDesired(current: Float, tier: ThrottleTier, nowSeconds: Double, deltaSeconds: Float): Float? {
        val button = active ?: return null
        if (!enabled(button, tier)) {
            // 档位在命令执行途中变成跃迁档：置灰 = 撤销，不让杆自己去一个不存在的语义
            active = null
            return null
        }
        val dt = if (deltaSeconds.isFinite() && deltaSeconds > 0f) deltaSeconds else 0f
        return when (button) {
            Button.MIN -> {
                val (value, reached) = approach(current, ThrottleLever.DOWNSHIFT_ZONE_END, dt)
                if (reached) active = null
                value
            }
            Button.MAX -> {
                val (value, reached) = approach(current, ThrottleLever.TRAVEL_ZONE_END, dt)
                if (reached) active = null
                value
            }
            Button.ZERO ->
                when (tier) {
                    ThrottleTier.SUBLIGHT -> {
                        val (value, reached) = approach(current, ThrottleLever.ZERO_SPEED_POSITION, dt)
                        if (reached) active = null
                        value
                    }
                    ThrottleTier.SUPERCRUISE -> {
                        val (centered, reached) = approach(current, ThrottleLever.ZERO_SPEED_POSITION, dt)
                        if (!reached && abs(centered - ThrottleLever.ZERO_SPEED_POSITION) > JITTER_ARM_EPSILON) {
                            centered
                        } else {
                            // 已到位：围着零速点抖（+v_min / −v_min 交替），命令保持激活
                            val phase = 2.0 * PI * zeroJitterHz * nowSeconds
                            (ThrottleLever.ZERO_SPEED_POSITION + zeroJitterAmplitude * sin(phase).toFloat())
                                .coerceIn(0f, 1f)
                        }
                    }
                    else -> {
                        active = null
                        null
                    }
                }
        }
    }

    /**
     * 朝 [target] 滑一帧。
     *
     * @return 本帧应写入的杆位，以及是否已经到点
     */
    private fun approach(current: Float, target: Float, dt: Float): Pair<Float, Boolean> {
        val distance = target - current
        val maxDelta = slidePerSecond * dt
        if (abs(distance) <= maxDelta || maxDelta <= 0f) return target to true
        return (current + if (distance > 0f) maxDelta else -maxDelta) to false
    }

    companion object {

        /**
         * 按钮驱动杆位的滑行速度（杆位/秒）。
         *
         * 0.9 = 半根杆（0.5 → 0）约 0.56 s、整根 1.0 约 1.1 s：
         * 看得见"杆在滑"，又不至于等得不耐烦。
         */
        const val SLIDE_PER_SECOND: Float = 0.9f

        /** 超巡零速抖动的杆位幅度：0.0015 × 140 mm ≈ 0.2 mm（模型上不可见，读数上可见）。 */
        const val ZERO_JITTER_AMPLITUDE: Float = 0.0015f

        /** 超巡零速抖动的频率（Hz）：2 Hz = 0.5 s 一个完整来回。 */
        const val ZERO_JITTER_HZ: Float = 2.0f

        /** 认为"已经滑到零速点、可以开始抖"的容差（杆位）。 */
        const val JITTER_ARM_EPSILON: Float = 0.002f
    }
}
