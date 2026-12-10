package com.spacetraveler.cockpit

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs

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
     * 摇杆：手相对**抓住那一刻**的位移 → 俯仰 / 偏航输入。
     *
     * ## 零点是手，不是杆轴
     *
     * 手在握把上不可能正好落在杆的轴线上（抓握点是指根连线，位于握把侧面，
     * 正常握持偏 1–3 cm）。用杆轴当零点等价于"抓住不动就给出 0.16–0.48 的杆位"：
     * 转向模式下是持续抬头 / 偏航，**横移模式下是持续平移**（杆位 = 速度上限）。
     * 所以这里与推杆同一条口径 —— 抓住那一刻的手位就是零点（审查 R4）。
     *
     * 顺带的好处：抓握标定（`handAdjust`）加的是常量平移，相对映射下会被
     * `handM - zeroM` 抵消，不会变成常驻杆位。
     *
     * @param zeroM **抓住那一刻**的手点（Stage 米）
     * @param handM 本帧手点（Stage 米）
     * @param rootRotation 装配根**当前**姿态（局部 → 世界；非单位会先归一）
     * @param travelM 满舵行程（米）；必须为正，否则返回 `(0, 0)`
     * @return `pitch`（+ = 抬头）/ `yaw`（+ = 右转），各自 `-1..1`
     */
    fun stickAxes(
        zeroM: Vec3,
        handM: Vec3,
        rootRotation: FlightQuat,
        travelM: Float,
    ): StickAxes {
        if (!travelM.isFinite() || travelM <= 0f) return StickAxes(pitch = 0f, yaw = 0f)
        val local = toLocal(handM - zeroM, rootRotation)
        return StickAxes(
            pitch = withStickDeadZone(local.z / travelM),
            yaw = withStickDeadZone(local.x / travelM),
        )
    }

    /**
     * 摇杆死区（归一化行程）：满行程 0.062 m 的 3% ≈ 1.9 mm。
     *
     * 为什么需要：手部追踪有毫米级抖动，零位改成"抓住那一刻"之后，剩下的抖动
     * 会让船"微微在动"。死区外按 `(m - dz) / (1 - dz)` **重标定**到满量程，
     * 所以推到底仍然是 ±1，不会损失行程。
     *
     * 推杆**不用**这个死区：它有自己的卡位（`ThrottleLever` 四段分区），
     * 再加一层归一化死区会把卡位边界挪掉。
     */
    const val STICK_DEAD_ZONE: Float = 0.03f

    /** 归一化输入过死区 + 重标定；死区内返回 0。 */
    private fun withStickDeadZone(fraction: Float): Float {
        val magnitude = fraction.coerceIn(-1f, 1f)
        val size = abs(magnitude)
        if (size <= STICK_DEAD_ZONE) return 0f
        val scaled = (size - STICK_DEAD_ZONE) / (1f - STICK_DEAD_ZONE)
        return if (magnitude < 0f) -scaled else scaled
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
