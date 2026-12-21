package com.spacetraveler.navsphere

import com.spacetraveler.math.Vec3

/**
 * 本帧两处**绕行方向**的持有者（虚拟目标的数据源，需求 2）。
 *
 * ## 为什么要有这个类
 *
 * 两个方向分别由自动驾驶的两段代码写（`advanceWarpDepartureClearance` /
 * `advanceWaypointApproach`），而读者是第三处（`updateNavSphere` 组装渲染状态）。
 * 组合根原先用两个 `private var` 传这一对值 —— 它们只是"同一帧的两个绕行来源"，
 * 作为两个字段属于拆得过碎；也不该塞进 [NavDetourReadout]（那边是**读数与日志**，
 * 不是数据源）。
 *
 * ## 口径
 *
 * - **方向只有一个来源**：两处方向都由自动驾驶本帧算好，这里只存不另算；
 * - 优先级在 [waypoint] 里判：出航绕行（跃迁射线被挡）> 背面落点门；
 * - `null` = 这一路这一帧没有绕行。**写完要清**（失活 / 让位的那条分支必须写 `null`），
 *   否则虚拟目标会停在一个已经不需要飞的方向上。
 */
class NavDetourSources {

    /** 跃迁出航被挡时的绕行方向（物理天球基）；`null` = 这一路没有。 */
    var departureDirectionSky: Vec3? = null

    /** 背面落点门的方向（物理天球基）；`null` = 这一路没有。 */
    var waypointDirectionSky: Vec3? = null

    /** 两路都清空（换段 / 绕行结束 / 重建会话时用）。 */
    fun clear() {
        departureDirectionSky = null
        waypointDirectionSky = null
    }

    /** 本帧该交给导航球的那一个虚拟目标（优先级见类注释）；两路都空时 `null`。 */
    fun waypoint(): NavDetourWaypoint? =
        navDetourWaypointOf(
            departureDirectionSky = departureDirectionSky,
            waypointDirectionSky = waypointDirectionSky,
        )
}
