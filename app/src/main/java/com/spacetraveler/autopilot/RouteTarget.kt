package com.spacetraveler.autopilot

/**
 * 航点的动作。只有两种（2026-11-20 拍板）：
 * 每个航段终点都是「到 5 m 地表停靠」，不存在"只到某个高度"的航段。
 */
enum class RouteAction {

    /** 停在**地表停靠**（离接触面 5 m、锁死输入）。落到最后一个航点即航线结束。 */
    LAND,

    /** 只是经过该目标（飞到它附近后直接去下一点），**不降落**。 */
    FLYBY,
}

/**
 * 航线上的一个航点：去哪颗天体、落在它的哪个经纬度、到那要不要降落。
 *
 * 坐标系口径与 [`SurfaceGeography`] 一致（天体固定系）：
 * - [latitudeDegrees] 北正，`[-90, +90]`；
 * - [longitudeDegrees] 东经为正，`[0, 360)`；
 * - 经纬度只对 [RouteAction.LAND] 有意义（不降落时忽略，但照旧保存，便于改主意）。
 *
 * 本类只描述"要去哪"，不含任何 SDK 类型：把位姿换算成它的是适配层的事。
 *
 * @param bodyLabel 天体标签（本项目里识别天体的一把钥匙，与 `PortholeSpace` 的 bodyLabel 同一口径）
 * @param latitudeDegrees 落点纬度（度，北正）
 * @param longitudeDegrees 落点经度（度，东经为正，`[0, 360)`）
 * @param action 到该航点是否降落
 */
data class RouteTarget(
    val bodyLabel: String,
    val latitudeDegrees: Double = 0.0,
    val longitudeDegrees: Double = 0.0,
    val action: RouteAction = RouteAction.LAND,
) {
    init {
        require(bodyLabel.isNotBlank()) { "航点的天体标签不能为空" }
        require(latitudeDegrees.isFinite() && latitudeDegrees in -90.0..90.0) {
            "纬度必须在 [-90, 90] 度，实际是 $latitudeDegrees"
        }
        require(longitudeDegrees.isFinite() && longitudeDegrees in 0.0..360.0) {
            "经度必须在 [0, 360) 度，实际是 $longitudeDegrees"
        }
    }

    /**
     * 把任意经度折进 `[0, 360)`。
     *
     * 存在的理由：外部输入（玩家手填、旧存档）常写成 `-73.9` 这种西经负值，
     * 直接丢给构造函数会抛异常；折一次比让整条航线解析失败更合适。
     *
     * @param degrees 任意有限经度（度，东经为正）
     * @return `[0, 360)` 的等价值
     */
    fun normalizedLongitude(degrees: Double = longitudeDegrees): Double {
        val wrapped = degrees % 360.0
        return if (wrapped < 0.0) wrapped + 360.0 else wrapped
    }

    /**
     * 转成"导航意图"用的点（去掉动作）。
     *
     * 导航只关心去哪、不关心到了做不做降落，所以把动作截掉之后，
     * [ShipNavigationControl] 的消费者不需要认识航线与航点动作。
     *
     * @return 等价坐标的 [ShipWaypoint]
     */
    fun toShipWaypoint(): ShipWaypoint =
        ShipWaypoint(
            bodyLabel = bodyLabel,
            latitudeDegrees = latitudeDegrees,
            longitudeDegrees = normalizedLongitude(),
        )

    /** 航线文本里的一行（不含换行）。与 [RoutePlan.decode] 的解析规则成对，改这里必须同时改那边。 */
    fun encodeLine(): String {
        val actionToken = if (action == RouteAction.LAND) "LAND" else "FLYBY"
        return "$actionToken|$bodyLabel|$latitudeDegrees|${normalizedLongitude()}"
    }
}
