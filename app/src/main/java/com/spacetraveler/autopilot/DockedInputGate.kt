package com.spacetraveler.autopilot

import com.spacetraveler.flight.FlightInput
import com.spacetraveler.drive.TierController

/**
 * 地表停靠（`DOCKED`）时的**输入闸**：纯函数，可 JVM 测。
 *
 * 语义来自 2026-11-20 的拍板（§2.4）：舵面、档位、跃迁一并锁死，
 * 只有「起飞」能解；**只锁船体，不锁玩家头部 / 观察视角**。
 *
 * 为什么单独一个类：把"锁没锁"写成纯函数，才能在单测里直接断言
 * "停靠时任何杆位都读成零"，而不是靠在模拟器里推杆看船动不动。
 */
object DockedInputGate {

    /**
     * 按停靠状态过滤一帧的飞船输入。
     *
     * 未停靠时**原样返回**（同一个实例，不改一个字节）；停靠时把所有转动 / 平移清零，
     * 并把前进速度钉在当前值上——只清 `longitudinal` 是不够的：
     * 档位 / 推力滑块另有一条"绝对目标速度"的通道，不清它船仍会加速。
     *
     * @param input 玩家这一帧算出来的输入（`FlightInputState` 的产物）
     * @param docked 是否处于地表停靠锁定
     * @param heldForwardSpeedKmPerSecond 停靠那一刻的前进速度（km/s，带符号）。
     *   停靠时把它原样写回 [FlightInput.targetForwardSpeedKmPerSecond]，
     *   保证"锁住"= 速度不变，而不是"刹停"（飞船只该停在 5 m，不该被推走）。
     * @return 过滤后的输入；未停靠时就是 [input] 本身
     */
    fun apply(
        input: FlightInput,
        docked: Boolean,
        heldForwardSpeedKmPerSecond: Float = 0f,
    ): FlightInput {
        if (!docked) return input
        return input.copy(
            yaw = 0f,
            pitch = 0f,
            roll = 0f,
            strafeRight = 0f,
            strafeUp = 0f,
            longitudinal = 0f,
            throttle = 0f,
            targetForwardSpeedKmPerSecond = heldForwardSpeedKmPerSecond,
            forwardAccelerationFraction = 0f,
            brakeFraction = 0f,
            holdsForwardSpeed = true,
        )
    }

    /**
     * 停靠时是否允许改姿态（转舵 / 俯仰 / 翻滚）。
     *
     * @param docked 是否处于地表停靠锁定
     * @return 停靠时为 `false`
     */
    fun allowsAttitudeChange(docked: Boolean): Boolean = !docked

    /**
     * 停靠时是否允许升 / 降档（含越界档）。
     *
     * 档位不在这条输入闸的过滤范围内（它由 `TierController` 直接改状态），
     * 所以必须**单独问一句**，否则锁了杆位、档位还是能升上去。
     *
     * @param docked 是否处于地表停靠锁定
     * @return 停靠时为 `false`
     */
    fun allowsTierChange(docked: Boolean): Boolean = !docked

    /**
     * 停靠时是否允许发起跃迁 / 起跳。
     *
     * @param docked 是否处于地表停靠锁定
     * @return 停靠时为 `false`
     */
    fun allowsWarpJump(docked: Boolean): Boolean = !docked

    /**
     * 是否允许再次点「降落」。
     *
     * @param docked 是否处于地表停靠锁定
     * @return 停靠时为 `false`（按钮这时换成「起飞」）
     */
    fun allowsLandingRequest(docked: Boolean): Boolean = !docked

    /**
     * 是否允许点「起飞」。**这是解锁停靠的唯一入口**。
     *
     * 另一个入口（背对天体 + 杆位 ≥ 0.60，见 `LandingHold.TAKEOFF_LEVER`）走的是
     * 同一件事的另一条路径，不属于这个闸的判断范围。
     *
     * @param docked 是否处于地表停靠锁定
     * @return 只有停靠时为 `true`
     */
    fun allowsTakeoffRequest(docked: Boolean): Boolean = docked

    /**
     * 是否允许**中止接近**（降落中途取消）。
     *
     * 停靠时禁止：中止的语义是"切回飞行模式（地板 100 m）并清掉落点"，
     * 而停靠阶段仍是 `DOCKED`。两者同时成立就是"阶段说停在地面、模式说在飞"
     * 的自相矛盾状态（审查 `module-gap-audit-2026-11-22` #15）。
     * 离开停靠的唯一途径是起飞（[allowsTakeoffRequest]），不是中止。
     *
     * @param docked 是否处于地表停靠锁定
     * @return 停靠时为 `false`
     */
    fun allowsLandingCancel(docked: Boolean): Boolean = !docked
}
