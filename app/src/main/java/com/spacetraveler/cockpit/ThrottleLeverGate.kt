package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier

/**
 * 速度推杆的**机械卡位闸**（纯函数 + 时间可注入，JVM 可测）。
 *
 * ## 它解决什么
 *
 * 杆位四段（退档 / 后退 / 前进行程 / 越界档）本来只是一个映射，杆可以一帧从 0 推到 1。
 * 用户 2026-12-09 要求两端各有**机械卡位**：
 *
 * | 卡位 | 进入 | 退出 | 期间 |
 * | --- | --- | --- | --- |
 * | 越界档（无限加速） | 推过 `0.96` 前卡 1.0 s | 从越界档往回拉卡 0.5 s | 推杆模型整体震动 |
 * | 退档档位 | 拉过 `0.03` 前卡 1.0 s | 无（松手即离开） | 一直震动，直到离开或降到低速档 |
 * | 低速档下的退档 | **不可用**：永远过不去 | — | 一直卡住 + 震动，直到停止下拉 |
 *
 * 闸只回答"这一帧杆位实际能到哪"，不碰飞控、不碰模型、不碰震动波形。
 * 震动强度作为 [Output.shake] 交给渲染层（`CockpitThrottleShaker`），
 * 于是"什么时候该震"（这里）与"震成什么样"（渲染层）各有一处真相。
 *
 * ## 为什么还要自动回零
 *
 * 用户原话："降档到低速档位时，速度推杆自动上拉滑行到「速度0」，并且让退档档位切换为不可用状态"。
 * 所以 `tier == SUBLIGHT` 且杆还在退档档位里时，本类会**无视手的位置**把杆滑回
 * `ZERO_SPEED_POSITION`。滑到位之后手若还压着，杆会重新被拉到 `0.03` 停住并震动
 * （"不可用状态往下拉时会一直卡住"）—— 这就是低速档那一条。
 *
 * ## 时间
 *
 * 全部时长由调用方以 `deltaSeconds` 注入，内部不读墙钟；同一段输入序列可以逐帧重放。
 *
 * @param overdriveEnterSeconds 推进越界档所需的卡顿时长（秒）
 * @param overdriveExitSeconds 从越界档拉回所需的卡顿时长（秒）
 * @param downshiftEnterSeconds 拉进退档档位所需的卡顿时长（秒）
 * @param blockedSlidePerSecond 低速档下被挡住时，杆从当前位置滑向挡位边界的速度（杆位/秒）
 * @param returnToZeroPerSecond 自动上拉回速度 0 的滑行速度（杆位/秒）
 */
class ThrottleLeverGate(
    private val overdriveEnterSeconds: Float = OVERDRIVE_ENTER_SECONDS,
    private val overdriveExitSeconds: Float = OVERDRIVE_EXIT_SECONDS,
    private val downshiftEnterSeconds: Float = DOWNSHIFT_ENTER_SECONDS,
    private val blockedSlidePerSecond: Float = BLOCKED_SLIDE_PER_SECOND,
    private val returnToZeroPerSecond: Float = RETURN_TO_ZERO_PER_SECOND,
) {

    /** 本帧杆身处在哪种机械状态（日志 / `cockpit status` / 贴图用）。 */
    enum class Phase {

        /** 没有卡位，杆跟着指令走。 */
        FREE,

        /** 正在攒"推进越界档"的卡顿时长。 */
        OVERDRIVE_ENTER,

        /** 正在攒"退出越界档"的卡顿时长。 */
        OVERDRIVE_EXIT,

        /** 正在攒"拉进退档档位"的卡顿时长。 */
        DOWNSHIFT_ENTER,

        /** 已在退档档位里（跃迁 / 巡航），持续震动。 */
        DOWNSHIFT_HELD,

        /** 低速档：退档档位不可用，杆被挡在边界上。 */
        DOWNSHIFT_BLOCKED,

        /** 降档到低速档后，杆自动上拉回速度 0。 */
        RETURN_TO_ZERO,
    }

    /**
     * 一帧的输出。
     *
     * @param position 本帧**实际**杆位 `0..1`（权威值，调用方写回 `FlightControl`）
     * @param shake 推杆模型震动强度 `0..1`（`0` = 不震；渲染层按它乘振幅）
     * @param phase 机械状态
     */
    data class Output(
        val position: Float,
        val shake: Float,
        val phase: Phase,
    )

    /** 当前实际杆位（`0..1`）。初值 = 零速位（与 `FlightInputState` 一致）。 */
    var position: Float = ThrottleLever.ZERO_SPEED_POSITION
        private set

    /** 当前机械状态。 */
    var phase: Phase = Phase.FREE
        private set

    /** 当前卡位已经攒了多久（秒）；`0` = 没在攒。 */
    private var dwellSeconds: Float = 0f

    /** 是否正在执行"自动上拉回速度 0"。 */
    private var returningToZero: Boolean = false

    /**
     * 推进一帧。
     *
     * @param desired 本帧**指令**杆位（手 / 按钮给出的目标）；`null` = 本帧没有指令（保持不动）
     * @param tier 当前档位（决定退档档位可不可用）
     * @param deltaSeconds 帧间隔（秒）；非有限或 `<= 0` 时原样返回当前杆位
     */
    fun step(desired: Float?, tier: ThrottleTier, deltaSeconds: Float): Output {
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0f) return output()
        val dt = deltaSeconds.coerceAtMost(MAX_STEP_SECONDS)

        // 降档到低速档：杆还在退档档位里 ⇒ 无视手的位置，自动上拉回速度 0。
        // 先于一切指令判定：这一刻"手想把杆按在下面"不能让杆留在下面。
        if (tier == ThrottleTier.SUBLIGHT && position < ThrottleLever.DOWNSHIFT_ZONE_END) {
            returningToZero = true
        }
        if (returningToZero) {
            phase = Phase.RETURN_TO_ZERO
            position = moveToward(position, ThrottleLever.ZERO_SPEED_POSITION, returnToZeroPerSecond * dt)
            if (position >= ThrottleLever.ZERO_SPEED_POSITION - POSITION_EPSILON) {
                position = ThrottleLever.ZERO_SPEED_POSITION
                returningToZero = false
                phase = Phase.FREE
                dwellSeconds = 0f
            }
            return Output(position = position, shake = 0f, phase = phase)
        }

        val target = desired?.coerceIn(0f, 1f)
        if (target == null) {
            // 没有指令 = 杆停住；顺手清掉还没攒满的卡位（松手就重新计时）。
            phase = Phase.FREE
            dwellSeconds = 0f
            return output()
        }

        // ---- 低速档：退档档位不可用（用户：一直卡住 + 震动，直到停止下拉）----
        if (tier == ThrottleTier.SUBLIGHT && target < ThrottleLever.DOWNSHIFT_ZONE_END) {
            phase = Phase.DOWNSHIFT_BLOCKED
            dwellSeconds = 0f
            position =
                if (position > ThrottleLever.DOWNSHIFT_ZONE_END) {
                    // 从速度 0 被往下拉：滑到挡位边界停住，不是瞬移
                    moveToward(position, ThrottleLever.DOWNSHIFT_ZONE_END, blockedSlidePerSecond * dt)
                } else {
                    ThrottleLever.DOWNSHIFT_ZONE_END
                }
            return Output(position = position, shake = 1f, phase = phase)
        }

        // ---- 推进越界档：卡 1.0 s ----
        if (position <= ThrottleLever.TRAVEL_ZONE_END && target > ThrottleLever.TRAVEL_ZONE_END) {
            if (phase != Phase.OVERDRIVE_ENTER) {
                phase = Phase.OVERDRIVE_ENTER
                dwellSeconds = 0f
            }
            dwellSeconds += dt
            if (dwellSeconds < overdriveEnterSeconds) {
                position = ThrottleLever.TRAVEL_ZONE_END
                return Output(position = position, shake = 1f, phase = phase)
            }
            phase = Phase.FREE
            dwellSeconds = 0f
            position = target
            return output()
        }

        // ---- 退出越界档：卡 0.5 s ----
        if (position > ThrottleLever.TRAVEL_ZONE_END && target <= ThrottleLever.TRAVEL_ZONE_END) {
            if (phase != Phase.OVERDRIVE_EXIT) {
                phase = Phase.OVERDRIVE_EXIT
                dwellSeconds = 0f
            }
            dwellSeconds += dt
            if (dwellSeconds < overdriveExitSeconds) {
                // 停在"刚好还算越界档"的位置：速度仍是 v_max，只是杆拉不动
                position = ThrottleLever.TRAVEL_ZONE_END + OVERDRIVE_HOLD_EPSILON
                return Output(position = position, shake = 1f, phase = phase)
            }
            phase = Phase.FREE
            dwellSeconds = 0f
            position = target
            return output()
        }

        // ---- 拉进退档档位：卡 1.0 s ----
        if (position >= ThrottleLever.DOWNSHIFT_ZONE_END && target < ThrottleLever.DOWNSHIFT_ZONE_END) {
            if (phase != Phase.DOWNSHIFT_ENTER) {
                phase = Phase.DOWNSHIFT_ENTER
                dwellSeconds = 0f
            }
            dwellSeconds += dt
            if (dwellSeconds < downshiftEnterSeconds) {
                position = ThrottleLever.DOWNSHIFT_ZONE_END
                return Output(position = position, shake = 1f, phase = phase)
            }
            phase = Phase.FREE
            dwellSeconds = 0f
            position = target
            return output()
        }

        // ---- 已在退档档位（跃迁 / 巡航）：一直震动，杆跟手 ----
        if (position < ThrottleLever.DOWNSHIFT_ZONE_END) {
            phase = Phase.DOWNSHIFT_HELD
            dwellSeconds = 0f
            position = target
            return Output(position = position, shake = 1f, phase = phase)
        }

        phase = Phase.FREE
        dwellSeconds = 0f
        position = target
        return output()
    }

    /**
     * 直接把杆位摆到某个值（场景重建 / 调试 / 换档后的复位用）。
     *
     * 不走卡位：这是"宣布事实"，不是"请求移动"（与 `TierController.force` 同一条语义）。
     *
     * @param position 目标杆位 `0..1`（越界被夹紧）
     */
    fun snapTo(position: Float) {
        this.position = if (position.isFinite()) position.coerceIn(0f, 1f) else ThrottleLever.ZERO_SPEED_POSITION
        phase = Phase.FREE
        dwellSeconds = 0f
        returningToZero = false
    }

    /** 清掉卡位计时与自动回零（释放装配 / 切 Stage 用）。 */
    fun reset() = snapTo(ThrottleLever.ZERO_SPEED_POSITION)

    private fun output(): Output = Output(position = position, shake = 0f, phase = phase)

    /**
     * 朝 [target] 移动最多 [maxDelta]（杆位单位）。
     *
     * @return 移动后的值；差值不超过 [maxDelta] 时直接到 [target]
     */
    private fun moveToward(current: Float, target: Float, maxDelta: Float): Float {
        if (maxDelta >= kotlin.math.abs(target - current)) return target
        return current + if (target > current) maxDelta else -maxDelta
    }

    companion object {

        /** 推进越界档的卡顿时长（秒）：用户 2026-12-09 原话"卡住约1秒"。 */
        const val OVERDRIVE_ENTER_SECONDS: Float = 1.0f

        /** 从越界档拉回的卡顿时长（秒）：用户原话"卡住0.5秒"。 */
        const val OVERDRIVE_EXIT_SECONDS: Float = 0.5f

        /** 拉进退档档位的卡顿时长（秒）：用户原话"1秒卡顿"。 */
        const val DOWNSHIFT_ENTER_SECONDS: Float = 1.0f

        /**
         * 低速档被挡住时杆滑向挡位边界的速度（杆位/秒）。
         *
         * 1.2 = 从速度 0 滑到 0.03 约 0.39 s：看得见"被拉下去、然后顶住"，
         * 又不是瞬移。取 0 会变成一帧跳 66 mm（140 mm 行程的 0.47）。
         */
        const val BLOCKED_SLIDE_PER_SECOND: Float = 1.2f

        /** 自动上拉回速度 0 的滑行速度（杆位/秒）：0.47 行程约 0.4 s。 */
        const val RETURN_TO_ZERO_PER_SECOND: Float = 1.2f

        /** 停在"刚好还算越界档"的位置（杆位）：1e-4 × 140 mm = 0.014 mm，视觉上叠在边界上。 */
        const val OVERDRIVE_HOLD_EPSILON: Float = 0.0001f

        /** 杆位比较容差：0.001 × 140 mm = 0.14 mm。 */
        const val POSITION_EPSILON: Float = 0.001f

        /** 单步最大 dt（秒）：与 `FlightDynamics.MAX_STEP_SECONDS` 同值的叶子包拷贝。 */
        const val MAX_STEP_SECONDS: Float = 0.1f
    }
}
