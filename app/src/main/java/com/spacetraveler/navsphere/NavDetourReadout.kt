package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import java.util.Locale

/**
 * 虚拟目标（绕行"先飞这里"，需求 2）的**读数与日志**：出现 / 消失一行、
 * `nav status` 末尾那段、以及 P12 探针一行。
 *
 * ## 为什么收成一个类
 *
 * 这三样东西都在回答同一个问题："这一帧球上那个虚线圆环指向哪、离真目标多远"。
 * 拆在组合根里会各读各的字段（组合根的 `lastNavDetourWaypoint` / `lastNavDetourLabel`），
 * 于是"日志说出现了、状态行却说没有"这类自证偏差迟早发生。
 * 这里把它们收在一处：**谁写 [note]，谁就同时拥有日志与两条读数**。
 *
 * ## 状态
 *
 * [last] 是**上一帧真的交给渲染**的那一份：状态行与探针都读它，不在别处另算一次 ——
 * 读数与画面必须同源。
 *
 * @param logLine 日志回调（组合根传 `Log.i`；默认丢弃，便于 JVM 单测不碰 Android）
 * @param traceLine 飞行追踪回调（`FlightTrace.line(NAV)`；默认丢弃）
 */
class NavDetourReadout(
    private val logLine: (String) -> Unit = {},
    private val traceLine: (String) -> Unit = {},
) {

    /** 上一次打日志时的标签：只为"只打变化"这一条判据存在（每帧一行会刷满日志）。 */
    private var lastLabel: String? = null

    /** 上一帧交给渲染的虚拟目标；`null` = 这一帧没有（没在绕行）。 */
    private var last: NavDetourWaypoint? = null

    /**
     * 状态行要连的那个真目标：由组合根每帧更新（与光点同一份表）。
     *
     * 为什么是**属性**而不是 `statusText(markers)` 的入参：状态行可能在另一帧被读
     * （调试指令到达时），那时手边没有目标表；它必须读"上一次真的画出来的那一个"。
     */
    var lastMarkers: List<NavTargetMarker> = emptyList()

    /**
     * 记下本帧的虚拟目标并返回它；标签变化时打一行日志。
     *
     * 只在**标签变化**时打：绕行可能持续几十秒，每帧一行会把日志刷满（BUG-0183）；
     * 而"这一刻开始绕行 / 绕行结束"正是排查"自动驾驶为什么没直接瞄目标"要看的两行。
     *
     * @param waypoint 本帧的虚拟目标；`null` = 结束绕行
     * @return 原样返回 [waypoint]，便于调用方一行接上
     */
    fun note(waypoint: NavDetourWaypoint?): NavDetourWaypoint? {
        val label = waypoint?.label
        if (label != lastLabel) {
            lastLabel = label
            if (label != null) {
                logLine("NAV: 虚拟目标出现（$label）—— 船头先飞它，球上画虚线圆环 + 连到真目标的虚线")
            } else {
                logLine("NAV: 虚拟目标消失 —— 绕行结束，船头重新直瞄真目标")
            }
            traceLine(if (label != null) "虚拟目标 出现=$label" else "虚拟目标 消失")
        }
        last = waypoint
        return waypoint
    }

    /**
     * `nav status` 末尾那段"虚拟目标=…"（没有绕行时为空串）。
     *
     * @return 以空格开头的一段（可直接拼在状态行尾部），或 `""`
     */
    fun statusText(): String {
        val waypoint = last ?: return ""
        val link = navDetourLinkDegrees(waypoint, lastMarkers)
        return " 虚拟目标=${waypoint.label}" + " 离真目标=${link?.let { "%.1f°".format(it) } ?: "—"}"
    }

    /**
     * P12 探针一行：虚拟目标的极角 / 方位，以及它离真目标多远。
     *
     * 有了这三个数，才能事后判断"球上那个圈是不是真的指在自动驾驶要飞的方向上"。
     *
     * @param headingSky 这一帧的船姿 `A`（船体 → 天球）
     * @param markers 这一帧的目标表（连线终点从里挑）
     * @return 一行文本；没有绕行时返回 `null`
     */
    fun probeLine(headingSky: FlightQuat, markers: List<NavTargetMarker>): String? {
        val waypoint = last ?: return null
        val link = navDetourLinkDegrees(waypoint, markers)
        val bodyDirection = navTargetBodyDirection(headingSky, waypoint.directionSky)
        return String.format(
            Locale.US,
            "虚拟目标 %s 极角=%.2f° 方位=%+.1f°（0=上 +90=右） 离真目标=%.2f°",
            waypoint.label,
            navTargetOffAngleDegrees(bodyDirection),
            navTargetAzimuthDegrees(bodyDirection),
            link ?: Float.NaN,
        )
    }

    /** 虚拟目标 → 真目标光点的角距（度）；没有可连的目标时 `null`。 */
    private fun navDetourLinkDegrees(
        waypoint: NavDetourWaypoint,
        markers: List<NavTargetMarker>,
    ): Float? =
        navLinkTargetOf(markers)?.let { marker ->
            navTargetSeparationDegrees(waypoint.directionSky, marker.directionSky)
        }
}

/**
 * 从两处绕行方向里挑出本帧该给导航球的那一个（优先级：出航绕行 > 背面落点门）。
 *
 * **方向只能有一个来源**：两处方向都由自动驾驶本帧算好，这里只做取舍、不另算 ——
 * 否则会出现"球上指一个方向、船按另一个方向转"的第二份真相。
 *
 * @param departureDirectionSky 跃迁出航被挡时的绕行方向（天球基）；`null` = 没有
 * @param waypointDirectionSky 背面落点门的方向（天球基）；`null` = 没有
 * @return 虚拟目标；两者都为空时 `null`
 */
fun navDetourWaypointOf(
    departureDirectionSky: Vec3?,
    waypointDirectionSky: Vec3?,
): NavDetourWaypoint? {
    val departure = departureDirectionSky
    if (departure != null) return NavDetourWaypoint(directionSky = departure, label = "出航绕行")
    val waypoint = waypointDirectionSky
    if (waypoint != null) return NavDetourWaypoint(directionSky = waypoint, label = "背面落点门")
    return null
}
