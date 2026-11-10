package com.spacetraveler.universe

/**
 * 一个天文单位折合多少光年（`1 ly = 63 241.077 AU`）。
 *
 * 星体目标的 [WarpTarget.distanceLightYears] 字段必须为正数（结构目标靠它算倒计时），
 * 而星体的真实尺度是 AU，所以这里做一次换算。**不要**用这个值去算跃迁倒计时：
 * 星体不参与跃迁（见 [WarpTargetKind.isCelestialBody]）。
 * 显示侧（`navigation/FlightTelemetry` 的星体距离文本）用同一个常量折回来 ——
 * 两处各写一份 63 241.077 迟早会有一位对不上。
 */
const val LIGHT_YEARS_PER_AU = 1.0 / 63_241.077

/**
 * 把**已经在窗外画出来的**天体列表摊成可锁定的星体目标（中心天体 + 行星）。
 *
 * ## 为什么入参是 `bodies` 而不是"行星系 + 方向"
 *
 * 方向必须与**窗外画出来的那个光点**是同一条方向，否则玩家会遇到
 * "我明明指着那颗行星，锁到的却是另一颗"。
 *
 * 2026-11-08 之前本函数自己按 [SystemSkyLayout] 重算一遍方向，而超巡时窗外用的是
 * `SystemSkyFromCruise`（按船位 + 半长轴的真实位置）—— 两套方向不同源，
 * 于是太阳系开局"地球就在窗外正中、候选却是 8000 光年外的星系团"
 * （[BUG-0057](../bugs/BUG-0057-system-body-lock-frame-mismatch.md)：显示约定角距 1.6°–34°
 * 均分 vs 物理角距，差 10° 以上，8° 瞄准锥必然落空）。
 *
 * 现在改成**由调用方把这一帧要画的那一份传进来**，结构上不可能再漂：
 * 同一个 `showSkyBodies(bodies)` 的 `bodies` 同时喂给本函数。
 *
 * ## 中心天体可以是黑洞 / 中子星
 *
 * 星体目标的 [WarpTargetKind] 由 [PlanetarySystem.centerKind] 决定
 * （见 `centerKindToTargetKind`）：恒星是 `STAR`，致密天体是 `BLACK_HOLE` /
 * `NEUTRON_STAR`。三者都满足 [WarpTargetKind.isCelestialBody]，锁定与 HUD 的逻辑
 * 不需要知道具体是哪一种；只有显示文案（"黑洞"就是"黑洞"）与层级链会读它。
 *
 * ## 为什么卫星（月亮）没有出现在这里
 *
 * 生成器只产到行星一级（`PlanetarySystem.planets`），没有卫星数据。
 * 需求原文提到的"星球的卫星"要等卫星生成落地：届时在本函数里多摊一层即可，
 * 调用方（`FlightSession` 的锁定逻辑）不需要改。
 *
 * @param system 已抵达的行星系（提供 id / 名字前缀 / 半长轴）
 * @param bodies 这一帧窗外画出的天体（中心在前、行星按半长轴升序在后，
 *   见 [SystemSkyLayout.bodiesOf] 与 `SystemSkyFromCruise.bodiesOf` 的同一条约定）
 * @param observerDistanceAu 飞船到中心天体的距离（AU）。HUD 上的"观测 X AU"读它，
 *   不能用行星的半长轴顶替
 * @return 中心天体在前、行星按半长轴升序在后；`bodies` 为空时返回空表
 */
fun systemBodyTargetsOf(
    system: PlanetarySystem,
    bodies: List<SkyBody>,
    observerDistanceAu: Double,
): List<WarpTarget> {
    val center = bodies.firstOrNull() ?: return emptyList()
    val centerTarget =
        WarpTarget(
            id = centerDesignationOf(system.id),
            name = center.label,
            kind = centerKindToTargetKind(system.centerKind),
            direction = center.direction,
            // 观测距离：这是"飞船到中心天体多远"的唯一可用数值，HUD 把它标成"观测"
            // 而不是"轨道"（见 `navigation/FlightTelemetry.targetDistanceTextOf`）
            distanceLightYears = observerDistanceAu * LIGHT_YEARS_PER_AU,
            parentId = system.id,
        )
    val planets =
        system.planets.mapIndexedNotNull { index, planet ->
            // 一个行星恰好对应一个 SkyBody（两条摊开函数都保证中心天体在前、行星顺序一致）
            val body = bodies.getOrNull(index + 1) ?: return@mapIndexedNotNull null
            WarpTarget(
                id = planet.name,
                name = body.label,
                kind = WarpTargetKind.PLANET,
                direction = body.direction,
                distanceLightYears = planet.semiMajorAxisAu * LIGHT_YEARS_PER_AU,
                parentId = system.id,
                orbitalRadiusAu = planet.semiMajorAxisAu,
            )
        }
    return listOf(centerTarget) + planets
}
