package com.spacetraveler.flight

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.BodyAddress

/**
 * **飞行存档**：重启后把飞船放回原处所需的最小状态（缺口 #9）。
 *
 * ## 存什么、为什么是这些
 *
 * | 字段 | 为什么要存 | 不存会怎样 |
 * | --- | --- | --- |
 * | [address] | "在哪个团 / 星系 / 行星系" | 重启回太阳系开局，玩家刚才飞到的地方全丢 |
 * | [positionLy] | 全局位置（光年，Double） | 无法反推返航方向；也无法核对"回来的还是不是原处" |
 * | [systemPositionAu] | 系内船位（AU，Double） | 同一个行星系里停在哪个方向、多远全丢 |
 * | [heading] | 船头方向（Stage） | 位置对了但画面朝向变了，看起来像"另一条船" |
 * | [upDirection] | 船体 +Y 在世界里的方向（滚转参考） | 船头对了但"歪着头"：`surface where` 的翻滚、
 *   `target angle` 的船体系方位 / 俯仰、HUD 目标标记全和重启前不同（2026-11-22 实测差 56.56°） |
 * | [frameForward] | 系内局部 +Z 在天球上的方向 | 同一船位下星空会整体绕视轴转一圈，天体与轨道线对不上 |
 * | [lockedTargetId] | 当时锁定的目标 | 锁定是驾驶会话的状态，重建会话时无处可读 |
 * | [docked] | 这个船位是一个**已停靠落点** | 回舱 / 重启后模式回到 `FLIGHT`，100 m 地板把船从 5 m 顶上去，
 *   读数变成"要重新降落一次"（`P4-D6d-2` / 审查 S4） |
 *
 * ## 为什么位置要存两份（ly 与 AU）
 *
 * 两者服务于不同层级，且**不能互相替代**：
 * - `positionLy` 是星图尺度的全局位置（跃迁 / 返航 / 星图标记）；
 * - `systemPositionAu` 是行星系内的船位（0.05–100 AU 量级，接近 / 降落 / 轨道线）。
 *
 * 只用 ly 存系内位置会被"1 AU = 1.6×10⁻⁵ ly"的比例吞掉有效位；
 * 只用 AU 存不了星系之间的位置。两份都存，读回时按 `address.systemId` 决定用哪一份。
 *
 * @param address 飞船所在层级（与运行时 `WarpLocation` 同一组 id，经 `WarpAddress` 互转）
 * @param positionLy 全局位置（光年，原点 = 银河系中心）
 * @param systemPositionAu 系内船位（AU，系内局部坐标，原点 = 中心天体）
 * @param heading 船头方向（Stage 天球，单位向量；零向量表示"没记录"）
 * @param upDirection 船体 +Y 在世界里的方向（Stage 天球，单位向量）。
 *   v1 存档没有这一项，解码时给零向量，恢复侧会退回"按世界竖直摆平"的旧行为。
 * @param frameForward 系内局部 +Z 在天球上的方向（`SystemSkyFromCruise` 的基，决定星空绕视轴的朝向）
 * @param lockedTargetId 当时锁定的目标 id；`null` = 未锁定
 * @param docked 该船位是否是**已停靠**（降落模式 5 m + 锁存）的状态。
 *   恢复侧据此把 `surfaceMode` / 接近阶段直接恢复到 `LANDING / DOCKED`，不必再降一次。
 *   v1 / v2 存档没有这一项，解码时给 `false` —— 那正是旧版本的实际语义（旧版本从不记停靠）。
 */
data class FlightSave(
    val address: BodyAddress,
    val positionLy: UniversalPosition,
    val systemPositionAu: DoubleVec3,
    val heading: Vec3,
    val upDirection: Vec3,
    val frameForward: Vec3,
    val lockedTargetId: String?,
    val docked: Boolean = false,
    /** 旧存档缺少这两项时，按星图落点或默认入口恢复。 */
    val galacticObserver: com.spacetraveler.galaxy.GalacticObserver? = null,
    val galaxyBoundaryKpc: Double? = null,
) {

    /** 一行摘要（日志用）。 */
    fun describe(): String =
        "地址=${address.describe()} 全局=${positionLy.describe()} " +
            "系内=(${"%.6f".format(java.util.Locale.US, systemPositionAu.x)}, " +
            "${"%.6f".format(java.util.Locale.US, systemPositionAu.y)}, " +
            "${"%.6f".format(java.util.Locale.US, systemPositionAu.z)})AU " +
            "船头=(${"%.3f".format(java.util.Locale.US, heading.x)}, " +
            "${"%.3f".format(java.util.Locale.US, heading.y)}, " +
            "${"%.3f".format(java.util.Locale.US, heading.z)}) " +
            "上=(${"%.3f".format(java.util.Locale.US, upDirection.x)}, " +
            "${"%.3f".format(java.util.Locale.US, upDirection.y)}, " +
            "${"%.3f".format(java.util.Locale.US, upDirection.z)}) " +
            "停靠=${if (docked) "是" else "否"} " +
            "锁定=${lockedTargetId ?: "-"}"
}
