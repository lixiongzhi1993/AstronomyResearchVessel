package com.spacetraveler.autopilot

/**
 * 一条航线：按顺序飞的一串航点。
 *
 * 内存里就是一张只读列表（[waypoints]），存进路线记忆时用 [encode] 成**文本行**，
 * 读回来用 [decode]。选文本而不是二进制，是因为航线要能被人读、能手工改、
 * 也能随"路线记忆"一起按纯文本保存（见 `docs/design/autopilot.md`）。
 *
 * 格式（v1，`#` 开头的行与空行跳过）：
 * ```
 * # SpaceTraveler 航线 v1
 * LAND|地球|31.2304|121.4737
 * FLYBY|火星|0.0|0.0
 * ```
 * 第一段是 [RouteAction] 名（`LAND` / `FLYBY`），第二段是没带 `|` 的天体标签，
 * 第三、四段是纬度 / 经度（度）。新航点末尾附目标 ID、行星系 ID、星图 ID 和可选偏移，旧四段仍可读。**改格式必须同时改 [RouteTarget.encodeLine]**。
 *
 * @param waypoints 按飞行顺序排列的航点；空列表表示"没有航线"
 */
data class RoutePlan(val waypoints: List<RouteTarget> = emptyList()) {

    /** 航点数量（含不降落的航点）。 */
    val waypointCount: Int get() = waypoints.size

    /** 一条什么都没有的航线。 */
    val isEmpty: Boolean get() = waypoints.isEmpty()

    /**
     * 取第 [index] 个航点。
     *
     * @param index 从 0 开始，越界返回 `null`（调用方通常传 [RouteProgress.currentIndex]）
     */
    fun waypointAt(index: Int): RouteTarget? = waypoints.getOrNull(index)

    /** 把整条航线编成文本行（末尾带换行）；空航线得到只有注释头的一行。 */
    fun encode(): String {
        val header = "# SpaceTraveler 航线 v1"
        if (waypoints.isEmpty()) return "$header\n"
        return waypoints.joinToString(separator = "\n", prefix = "$header\n", postfix = "\n") {
            it.encodeLine()
        }
    }

    companion object {

        /**
         * 解析 [encode] 产出的文本。
         *
         * 容错口径：空行与 `#` 开头的行一律跳过；**其余任何一行不合法就整条航线失败**，
         * 并给出**从 1 开始的行号**。不做"跳过坏行继续读"——航线是玩家资产，
         * 悄悄少一个航点比直接报错更难排查。
         *
         * @param text 文本行（CRLF / LF 都接受）
         * @return [RoutePlanParse.Success] 或 [RoutePlanParse.Failure]
         */
        fun decode(text: String): RoutePlanParse {
            val waypoints = ArrayList<RouteTarget>()
            text.split('\n').forEachIndexed { zeroBasedLine, rawLine ->
                val lineNumber = zeroBasedLine + 1
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
                val parts = line.split('|').map { it.trim() }
                if (parts.size != 4 && parts.size != 8) {
                    return RoutePlanParse.Failure(
                        lineNumber,
                        "需要 4 段或 8 段（含导航 ID），实际 ${parts.size} 段",
                    )
                }
                val action = when (parts[0].uppercase()) {
                    "LAND" -> RouteAction.LAND
                    "FLYBY" -> RouteAction.FLYBY
                    else -> return RoutePlanParse.Failure(lineNumber, "未知动作「${parts[0]}」")
                }
                val latitude = parts[2].toDoubleOrNull()
                    ?: return RoutePlanParse.Failure(lineNumber, "纬度不是数字「${parts[2]}」")
                val longitude = parts[3].toDoubleOrNull()
                    ?: return RoutePlanParse.Failure(lineNumber, "经度不是数字「${parts[3]}」")
                val target = try {
                    RouteTarget(
                        bodyLabel = parts[1],
                        latitudeDegrees = latitude,
                        longitudeDegrees = normalizeLongitude(longitude),
                        action = action,
                        targetId = parts.getOrNull(4)?.ifEmpty { null },
                        systemId = parts.getOrNull(5)?.ifEmpty { null },
                        chartId = parts.getOrNull(6)?.ifEmpty { null },
                        offset = parts.getOrNull(7)?.takeIf { it.isNotEmpty() }?.let {
                            val xyz = it.split(',').map(String::toFloat)
                            require(xyz.size == 3) { "航点偏移需要三个坐标" }
                            com.spacetraveler.math.Vec3(xyz[0], xyz[1], xyz[2])
                        },
                    )
                } catch (invalid: IllegalArgumentException) {
                    return RoutePlanParse.Failure(lineNumber, invalid.message ?: "航点不合法")
                }
                waypoints += target
            }
            return RoutePlanParse.Success(RoutePlan(waypoints))
        }

        /**
         * 解析时把经度折进 `[0, 360)` 的本地实现。
         *
         * 单独写一份（而不是先造个 [RouteTarget] 再折）是为了让"解析失败的行号"
         * 仍然指向原行；数值规则与 [RouteTarget.normalizedLongitude] 相同。
         */
        private fun normalizeLongitude(degrees: Double): Double {
            val wrapped = degrees % 360.0
            return if (wrapped < 0.0) wrapped + 360.0 else wrapped
        }
    }
}

/**
 * [RoutePlan.decode] 的结果。
 *
 * 用密封类而不是抛异常 / 返回可空：失败时要带**行号**，界面才能指出"第 3 行经纬度写错了"。
 */
sealed interface RoutePlanParse {

    /** 解析成功。 */
    data class Success(val plan: RoutePlan) : RoutePlanParse

    /**
     * 解析失败。
     *
     * @param lineNumber 出错行（从 1 开始，按 `\n` 切分的序号）
     * @param message 人读的原因（中文，直接可显示）
     */
    data class Failure(val lineNumber: Int, val message: String) : RoutePlanParse
}
