package com.spacetraveler.cockpit

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 座舱**即时抓握**的输入投影（纯函数，JVM 可测）。
 *
 * ## 为什么不能按世界轴投影（BUG-0328）
 *
 * 杆位 / 杆倾是"手相对部件的位移"。部件自己会被转动 —— 建立时仪表台带 `−90°`，
 * 自锁定抓握还会**跟手腕转**（用户 2026-12-08：1° 步进）。旧实现直接取世界分量
 * （`hand.z - anchor.z` / `hand.x - anchor.x`），等价于把位移投影到世界轴上：
 *
 * ```
 * 真实前推量 = Δ · 部件局部 +Z
 * 旧实现读出 = Δ · 世界 +Z = 真实前推量 × cos(yaw) ± 另一轴分量 × sin(yaw)
 * ```
 *
 * 2026-12-09 真机推杆被拧到 `yaw = −145°`：`cos(−145°) = −0.819` ⇒ **方向翻转**，
 * 玩家往前推、杆位往后走；同一帧摇杆 `yaw = 0°` 所以正常。这正是"推杆反向、摇杆没事"
 * 这对不对称现象的成因 —— 与手部追踪、模型朝向都无关，只与"部件转过没有"有关。
 *
 * ## 坐标约定
 *
 * 部件根姿态 [rootRotation] 是**局部 → 世界**（与 `GrabFixture.rootQuat` 同一口径）。
 * 局部轴沿用 Stage 约定：`+X` 右、`+Y` 上、`+Z` **朝玩家**（所以 `−Z` 是"往前推"）。
 *
 * | 输入 | 局部分量 | 语义 |
 * | --- | --- | --- |
 * | 摇杆 | `+X` / `+Z` | 手向右（局部 +X）= 右偏航；手拉向自己（局部 +Z）= 抬头 |
 * | 推杆 | `−Z` | 手往前推（局部 −Z）= 加速 |
 */
object GrabLeverAxis {

    /**
     * 摇杆：手相对锚点的位移 → 俯仰 / 偏航输入。
     *
     * @param anchorM 摇杆抓握点（Stage 米）
     * @param handM 手点（Stage 米）
     * @param rootRotation 装配根**当前**姿态（局部 → 世界；非单位会先归一）
     * @param travelM 满舵行程（米）；必须为正，否则返回 [0, 0]
     * @return `pitch`（+ = 抬头）/ `yaw`（+ = 右转），各自 `-1..1`
     */
    fun stickAxes(
        anchorM: Vec3,
        handM: Vec3,
        rootRotation: FlightQuat,
        travelM: Float,
    ): StickAxes {
        if (!travelM.isFinite() || travelM <= 0f) return StickAxes(pitch = 0f, yaw = 0f)
        val local = toLocal(handM - anchorM, rootRotation)
        return StickAxes(
            pitch = (local.z / travelM).coerceIn(-1f, 1f),
            yaw = (local.x / travelM).coerceIn(-1f, 1f),
        )
    }

    /**
     * 推杆：手相对**抓住那一刻**的位移 → 新杆位。
     *
     * @param startLever 抓住那一刻的杆位 `0..1`
     * @param startHandM 抓住那一刻的手点（Stage 米）
     * @param handM 本帧手点（Stage 米）
     * @param rootRotation 装配根**当前**姿态（局部 → 世界）
     * @param travelM 满行程（米）；必须为正，否则返回 `startLever`
     * @return 新杆位 `0..1`（前推 = 增加）
     */
    fun throttleLever(
        startLever: Float,
        startHandM: Vec3,
        handM: Vec3,
        rootRotation: FlightQuat,
        travelM: Float,
    ): Float {
        val start = startLever.coerceIn(0f, 1f)
        if (!travelM.isFinite() || travelM <= 0f) return start
        val local = toLocal(handM - startHandM, rootRotation)
        // 前推 = 局部 −Z ⇒ 杆位增量 = −Δz / 行程
        return (start - local.z / travelM).coerceIn(0f, 1f)
    }

    /**
     * 世界位移 → 部件局部位移。
     *
     * @param worldDeltaM 世界系位移（米）
     * @param rootRotation 局部 → 世界（单位四元数；非单位会先归一，避免轴被拉长）
     * @return 局部系位移（米）
     */
    fun toLocal(worldDeltaM: Vec3, rootRotation: FlightQuat): Vec3 =
        rootRotation.normalized().conjugate().rotate(worldDeltaM)

    /**
     * 摇杆的两轴输出。
     *
     * @param pitch 俯仰输入 `-1..1`（+ = 抬头 / 拉向自己）
     * @param yaw 偏航输入 `-1..1`（+ = 右转）
     */
    data class StickAxes(val pitch: Float, val yaw: Float)
}
