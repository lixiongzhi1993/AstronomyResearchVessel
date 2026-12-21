package com.spacetraveler.trace

/**
 * 飞行追踪日志里**会被计数**的事件键。
 *
 * ## 为什么用集中常量而不是就地写字符串
 *
 * 计数键会同时出现在三处：探针调用点、`log status` 的汇总、单测的断言。
 * 三处各写一份字符串时，只要拼错一个字符，`log status` 就会显示 0 ——
 * 看起来像"这件事没发生"，而不是"计数键写错了"，排查方向会被带偏。
 *
 * ## 命名口径
 *
 * `域.事件`：第一段与 [TraceChannel] 对得上，第二段是具体事件。
 * 新增键时**同时**在 [ORDER] 里给它一个人读标签，否则 [FlightTrace.summaryLine] 不显示。
 */
object TraceCounters {

    /** 跃迁相位变化（对齐 / 充能 / 跃迁 / 窗口 / 抵达）。 */
    const val WARP_PHASE = "warp.phase"

    /** 官方航点降档（团 → 星系 → 行星系）。 */
    const val WARP_WAYPOINT = "warp.waypoint"

    /** 跃迁速度换挡（`TierTransition.changed`）。 */
    const val TIER_SHIFT = "tier.shift"

    /** 窗外剖面切换（母星系 / 程序化 / 虚空 / 疾驰）。 */
    const val SKY_PROFILE_SWITCH = "sky.profile.switch"

    /** 跃迁窗口里的换天提交（`WARP-SKY`）。 */
    const val SKY_WARP_COMMIT = "sky.warp.commit"

    /** 虚空档挂上的团成员星系层（一次一层，不是逐颗计数）。 */
    const val SKY_VOID_GALAXIES = "sky.void.galaxies"

    /** 星系逼近模型登台（贴脸 / 过站）。 */
    const val GALAXY_APPROACH = "galaxy.approach"

    /** 程序化天图烘焙完成（一颗星系一张）。 */
    const val GALAXY_SKY_READY = "galaxy.sky.ready"

    /** 航线执行器事件（每一条 [com.spacetraveler.autopilot.RouteEvent]）。 */
    const val ROUTE_EVENT = "route.event"

    /** 导航球目标光点 / 准星坐标采样（1 Hz）。 */
    const val NAV_SAMPLE = "nav.sample"

    /** 导航球光点偏离准心超过光点外半径（0.30°）。 */
    const val NAV_DRIFT = "nav.drift"

    /** 降落请求（含被拒）。 */
    const val LAND_REQUEST = "land.request"

    /** 停靠到位。 */
    const val LAND_DOCKED = "land.docked"

    /** 全流程阶段事件条数（`FLOW` 通道）。 */
    const val FLOW_STAGE = "flow.stage"

    /** 闸门拒绝 / 未就绪条数（`GATE pass=false`）。 */
    const val GATE_REFUSED = "gate.refused"

    /** 模型 / 贴图 / 地形分块就绪条数（`MODEL` 通道）。 */
    const val MODEL_READY = "model.ready"

    /** CDLOD 地形资源预热完成条数（R3 预加载，`CdlodSurfaceRig.prewarm`）。 */
    const val CDLOD_PREWARM = "cdlod.prewarm"

    /** 画面登台 / 撤台条数（`RENDER` 通道）。 */
    const val RENDER_SHOWN = "render.shown"

    /**
     * 汇总行的输出顺序与人读标签。
     *
     * 顺序按"一次跃迁里发生的先后"排：相位 → 航点 → 换挡 → 天空 → 星系 → 航线 → 导航 → 降落。
     * 只输出**非零**项，所以一趟纯系内降落不会出现一堆 `天空球切换=0`。
     */
    val ORDER: List<Pair<String, String>> =
        listOf(
            WARP_PHASE to "跃迁相位",
            WARP_WAYPOINT to "航点降档",
            TIER_SHIFT to "换挡",
            SKY_PROFILE_SWITCH to "天空球切换",
            SKY_WARP_COMMIT to "换天提交",
            SKY_VOID_GALAXIES to "虚空星系层",
            GALAXY_APPROACH to "星系逼近",
            GALAXY_SKY_READY to "天图烘好",
            ROUTE_EVENT to "航线事件",
            NAV_SAMPLE to "导航采样",
            NAV_DRIFT to "光点偏离",
            LAND_REQUEST to "降落请求",
            LAND_DOCKED to "停靠",
            FLOW_STAGE to "流程段",
            GATE_REFUSED to "闸门拒绝",
            MODEL_READY to "资源就绪",
            CDLOD_PREWARM to "CDLOD预热",
            RENDER_SHOWN to "画面登台",
        )
}
