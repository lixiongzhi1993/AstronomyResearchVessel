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
    /** 旧版四列航点在启动时按本系名称解析。结构航点只填目标 ID。 */
    val targetId: String? = null,
    val systemId: String? = null,
    val chartId: String? = null,
    /** 自由点相对宿主的位置，按星图原始尺度存储。 */
    val offset: com.spacetraveler.math.Vec3? = null,
) {
    init {
        require(listOfNotNull(bodyLabel, targetId, systemId, chartId).all { field ->
            field.isNotBlank() && field.none { it == '|' || it == '\n' || it == '\r' }
        }) { "航点字段为空或包含分隔符" }
        require(offset == null || listOf(offset.x, offset.y, offset.z).all { it.isFinite() })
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
     * 唯一的例外是**到达距离**：`FLYBY` 必须停在天体外面（看星环 / 不触碰）
     * 而不是产品的接近壳，所以把 [FLYBY_STANDOFF_MULTIPLE] 一起交出去。
     * 它是"去哪"的一部分（去多远），不是动作。
     *
     * @return 等价坐标的 [ShipWaypoint]
     */
    fun toShipWaypoint(): ShipWaypoint =
        ShipWaypoint(
            bodyLabel = bodyLabel,
            latitudeDegrees = latitudeDegrees,
            longitudeDegrees = normalizedLongitude(),
            standoffMultiple =
                if (action == RouteAction.FLYBY) FLYBY_STANDOFF_MULTIPLE else 0.0,
        )

    /**
     * 航线文本里的一行（不含换行）。与 [RoutePlan.decode] 的解析规则成对，改这里必须同时改那边。
     */
    fun encodeLine(): String {
        val actionToken = if (action == RouteAction.LAND) "LAND" else "FLYBY"
        val line = "$actionToken|$bodyLabel|$latitudeDegrees|${normalizedLongitude()}"
        if (targetId == null && systemId == null && chartId == null && offset == null) return line
        val xyz = offset?.let { "${it.x},${it.y},${it.z}" }.orEmpty()
        return "$line|${targetId.orEmpty()}|${systemId.orEmpty()}|${chartId.orEmpty()}|$xyz"
    }

    companion object {

        /**
         * `FLYBY` 的观测距离（天体半径倍数）。
         *
         * **8 R**：土星光环外缘 = `2.27 R`（见 `PlanetRings` 的 `saturnBands`），
         * 8 R 让整圈光环落在 8–16° 的视场里（4K 舷窗约 26 px/°），既看得清环缝，
         * 又不会因为太近而让母星占满窗口。木星（无环）在这个距离上也仍能看到
         * 云带与四颗伽利略卫星的位置关系。
         *
         * 为什么不做成航线可配：航线文本格式是 `动作|天体|纬度|经度` 四段，加第五段
         * 会让既有航线全部解析失败（`RoutePlan.decode` 是严格四段）。先固定一个
         * 对"看环"最合适的值；要按天体区分时再升格式并写修改报告。
         */
        const val FLYBY_STANDOFF_MULTIPLE: Double = 8.0
    }
}
