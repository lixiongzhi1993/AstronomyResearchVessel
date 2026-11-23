package com.spacetraveler.surface

import com.spacetraveler.drive.ThrottleLever

/**
 * **着陆锁存**：降落模式下贴到 5 m 悬停之后，船要**真的停住**，直到玩家明确要求起飞。
 *
 * ## 适用范围（2026-11-19 收窄，2026-11-20 更正注释）
 *
 * 只有 [SurfaceContactMode.LANDING] 用这条规则。**降落模式已实现**：驾驶台「降落」按钮与
 * `landing start` 都走 `PortholeEditorHost.requestLanding()`，锁存由 `applyProximity` 每帧调
 * [nextLatched] 维护（此前这里写"尚未实现"，是过期注释，会误导后来者以为锁存没接线）。
 *
 * ## 为什么需要（2026-11-18 实测）
 *
 * 修好穿透之后，`SurfaceContact` 会把船摆回离地 5 m 并把前进速度归零 —— 但那是
 * **每帧一次的动作**：`FlightDynamics.step` 下一帧又按杆位加速，于是：
 *
 * ```
 * +4.0 s  SURFACE-GATE: 触地悬停 天体=地球 最小离地=-6138560.95m 悬停=5.0m（表面刷回，前进速度归零）
 * +4.2 s  SURFACE-GATE: 已离开表面间隙，恢复推进
 * ```
 *
 * 0.2 s 就"恢复推进"了：刷回是**径向**的，而前进方向通常是切向的，于是刷回把船顶出间隙、
 * 下一帧就不算接触，船带着满杆推力沿地表滑走。"降落看风景"停不住。
 *
 * ## 判据（纯函数，无状态）
 *
 * | 本帧 | 锁存结果 |
 * | --- | --- |
 * | 没接触地表 | `false`（接触一断就解锁，不残留） |
 * | 接触 + 背对天体 + 杆位 ≥ [TAKEOFF_LEVER] | `false`（这就是**起飞**） |
 * | 接触 + 其它任何情况 | `true`（保持停住） |
 *
 * 起飞要求"背对天体"是复用既有的逃逸锥：[SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG] 的
 * 60° 全角锥已经在画黄色虚线圈，玩家看得见那个出口。要求杆位超过零速点是为了把
 * "手抖蹭到一点推力"与"我要走"分开。
 */
object LandingHold {

    /**
     * 起飞需要的杆位（滑块行程比例，`0..1`）。
     *
     * 零速点是 `ThrottleLever.ZERO_SPEED_POSITION = 0.50`，取 0.60 = 前进行程的前 20%：
     * 既不会被 0.5 附近的抖动误触发，也不需要推到底才能起飞（推到底会顺手升档）。
     */
    const val TAKEOFF_LEVER = 0.60f

    /**
     * 下一帧的锁存值。
     *
     * @param latched 上一帧是否处于着陆锁存
     * @param touchedDown 本帧是否接触地表（[SurfaceContact.reachedFloor] 的结果）
     * @param escapeConeAligned 船头是否在逃逸锥内（背对天体）
     * @param leverPosition 推力杆位置 `0..1`
     * @return 本帧是否继续保持"已着陆"
     */
    fun nextLatched(
        latched: Boolean,
        touchedDown: Boolean,
        escapeConeAligned: Boolean,
        leverPosition: Float,
    ): Boolean {
        if (!touchedDown) return false
        if (escapeConeAligned && leverPosition >= TAKEOFF_LEVER) return false
        return true
    }
}
