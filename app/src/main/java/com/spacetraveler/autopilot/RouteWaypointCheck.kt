package com.spacetraveler.autopilot

/**
 * 把关「航线里的每个航点，在当前位置都还能按名字 / id 找到」。
 *
 * ## 为什么需要它
 *
 * `route start` 过去只查**写死的母星系星表**（`SolarSystem.SYSTEM`），而真正消费导航意图的
 * `requestWaypointApproach` 查的是**当前行星系的活星体表**（`FlightSession.systemBodyList()`）。
 * 在母星系里两份表恰好一致，缺陷一直没暴露；跃迁到别的行星系之后两份表完全不同：
 *
 * - 航线一条都起不来，回执还把「行星系「Sol」里没有…」当成真话印出来；
 * - 而当时的真实处境是"人已经在另一个行星系里"（模拟器 2026-11-23 实测，BUG-0178）。
 *
 * ## 判据
 *
 * 只有一条纯判定：航点标签能否按**名字或 id**命中给定集合。它不判断"能不能飞过去"，
 * 那是 [`ShipNavigationControl.requestWaypointApproach`] 的职责。
 *
 * 拆成纯函数是为了能脱离 Stage 单测（见 `RouteWaypointCheckTest`）。
 */
object RouteWaypointCheck {

    /**
     * 找第一个在当前星体表里找不到的航点。
     *
     * @param waypoints 航线上的航点（按执行顺序）
     * @param knownLabels 当前行星系星体表的**名字与 id 合集**（调用方把两者并进同一个集合，
     *   因为 `requestWaypointApproach` 也按名字或 id 命中）
     * @return 第一个找不到的航点；全部命中或航线为空时返回 `null`
     */
    fun firstUnknown(
        waypoints: List<RouteTarget>,
        knownLabels: Collection<String>,
    ): RouteTarget? {
        if (waypoints.isEmpty()) return null
        val known = knownLabels.toSet()
        return waypoints.firstOrNull { waypoint -> waypoint.bodyLabel !in known }
    }
}
