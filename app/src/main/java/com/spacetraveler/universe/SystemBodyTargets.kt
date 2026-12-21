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
 * ## 卫星摊在行星之后
 *
 * 卫星（[Moon]）与行星一样是**可锁定目标**，`kind = MOON`。它们的 [SkyBody]
 * 由 `SystemSkyFromCruise.bodiesOf` 追加在行星之后，这里按 `bodyId` 认领
 * （不再靠位置：两级天体用位置对齐时错一格就会"指着月亮锁到木星"）。
 *
 * 没有卫星的运行期快照（例如 [SystemSkyLayout.bodiesOf] 的到站第一眼）里
 * 找不到对应天体，那一颗就不出现在目标表里 —— 超巡一开始表就会补齐。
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
            // 优先按 `bodyId` 认领（生产者自己写的那一份），位置只作兜底：
            // `SystemSkyLayout` 的到站快照不带 bodyId 的老约定仍要能用。
            val body =
                bodies.firstOrNull { it.bodyId == planet.name }
                    ?: bodies.getOrNull(index + 1)
                    ?: return@mapIndexedNotNull null
            WarpTarget(
                id = planet.name,
                name = body.label,
                kind = targetKindOf(planet.kind),
                direction = body.direction,
                distanceLightYears = planet.semiMajorAxisAu * LIGHT_YEARS_PER_AU,
                parentId = system.id,
                orbitalRadiusAu = planet.semiMajorAxisAu,
            )
        }
    // 卫星：`distanceLightYears` 用它的**轨道半径**折光年（与行星同一口径：
    // 这不是"到飞船的距离"，HUD 会写成"绕母行星"）。真正的逃逸 / 轨道语义在
    // `orbitalRadiusAu` 里，`distanceLightYears` 只是一个必须为正的占位量。
    val moons =
        system.moons.mapNotNull { moon ->
            val body = bodies.firstOrNull { it.bodyId == moon.name } ?: return@mapNotNull null
            WarpTarget(
                id = moon.name,
                name = body.label,
                kind = WarpTargetKind.MOON,
                direction = body.direction,
                distanceLightYears = moon.orbitRadiusAu * LIGHT_YEARS_PER_AU,
                parentId = system.id,
                orbitalRadiusAu = moon.orbitRadiusAu,
            )
        }
    // 伴生致密天体（中子星 / 白矮星）：与卫星一样靠 `bodyId` 认领（不靠位置，避免与行星错位）。
    // kind 由伴生天体的类型映射（NEUTRON_STAR / WHITE_DWARF）；`orbitalRadiusAu` 记绕中心天体的
    // 半长轴，HUD 据此显示"轨道 0.50 AU"而不是"距离"。
    val companions =
        system.companions.mapNotNull { companion ->
            val body = bodies.firstOrNull { it.bodyId == companion.name } ?: return@mapNotNull null
            WarpTarget(
                id = companion.name,
                name = body.label,
                kind = centerKindToTargetKind(companion.kind),
                direction = body.direction,
                distanceLightYears = companion.semiMajorAxisAu * LIGHT_YEARS_PER_AU,
                parentId = system.id,
                orbitalRadiusAu = companion.semiMajorAxisAu,
            )
        }
    return listOf(centerTarget) + planets + moons + companions
}

/**
 * 生成侧行星类型 → 锁定目标的类型（`WarpTargetKind`）。
 *
 * 只有"矮行星"需要单独映射：其余四类都是行星，HUD / 导航页 / 锁定逻辑按 `PLANET` 处理。
 * 矮行星映射成 [WarpTargetKind.DWARF_PLANET] 而不是 `PLANET`，是因为 HUD 会直接写
 * `kind.label` —— 把谷神星显示成"行星"是玩家能当场核对出来的错误。
 *
 * 两者在**行为上完全一致**（可锁定、不可跃迁、不改变所在层级），
 * 所以要判"是不是小星体"请用 `WarpTargetKind.isPlanetLike`，别写 `== PLANET`。
 *
 * @param kind 生成侧类型
 * @return 锁定目标类型
 */
internal fun targetKindOf(kind: PlanetKind): WarpTargetKind =
    if (kind == PlanetKind.DWARF_PLANET) WarpTargetKind.DWARF_PLANET else WarpTargetKind.PLANET