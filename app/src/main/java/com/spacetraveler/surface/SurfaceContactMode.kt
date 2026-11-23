package com.spacetraveler.surface

/**
 * 飞船贴近地表时的**两种模式**：飞行 / 降落。
 *
 * ## 为什么要有它（2026-11-19 产品口径）
 *
 * 用户原话：「飞行模式下，应该自动将飞船重置到 100 米高度，仅降落模式（暂时未做）
 * 可以让飞船固定到地面高度 5 米，且降落后无法移动飞船。」
 *
 * 在此之前两者共用同一个 5 m 门槛：飞行中贴到 5 m 会**锁存成"已着陆"**（见 [LandingHold]），
 * 玩家想低空掠过地面也不行，落地视图里船又贴着地形起伏走 —— 观感就是"飞船在地面穿模"。
 *
 * 现在把两件事分开：
 *
 * | 模式 | 地板高度 | 贴到地板之后 | 现状 |
 * | --- | --- | --- | --- |
 * | [FLIGHT] | [SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M]（100 m） | 重置回地板高度、前进速度归零，**不锁存** | 默认模式 |
 * | [LANDING] | [SurfaceContact.LANDING_HOVER_ALTITUDE_M]（5 m） | 重置回 5 m 并**锁存**，起飞条件见 [LandingHold.TAKEOFF_LEVER] | 2026-11-19 起由驾驶台「降落」按钮 / `landing start` 进入 |
 *
 * 两种地板量的都是**接触面**高度：有液态水海洋的天体上海面以下按 0 m 算，
 * 所以 5 m 悬停在洋面是"水面上方 5 m"（`TerrainHeightField.contactHeightM`）。
 *
 * ## 不要做的事
 *
 * - 不要在飞行模式下调 `LandingHold`：那会把船钉在地板上，"飞不起来"。
 * - 不要让两个模式共用一个高度常量：以后把飞行地板调成 150 m 时，降落必须仍是 5 m。
 *
 * @param floorAltitudeM 贴到这个离地高度就把船重置回该高度（米）
 * @param latchesOnFloor 贴到地板之后是否锁存（`true` = 降落后的"不能移动"）
 */
enum class SurfaceContactMode(
    val floorAltitudeM: Double,
    val latchesOnFloor: Boolean,
) {
    /** 飞行模式：100 m 地板，重置后继续飞，不锁存。 */
    FLIGHT(SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M, latchesOnFloor = false),

    /** 降落模式：5 m 悬停 + 锁存，锁存期间不能移动。 */
    LANDING(SurfaceContact.LANDING_HOVER_ALTITUDE_M, latchesOnFloor = true),
}
