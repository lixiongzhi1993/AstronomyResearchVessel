package com.spacetraveler.tablet.navigation

import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteDraft
import com.spacetraveler.autopilot.RouteRowState
import com.spacetraveler.autopilot.RouteRunInfo
import com.spacetraveler.readout.ReadoutTexts
import java.util.Locale

/**
 * 航线区里的一行（结构化，界面只负责画）。
 *
 * ## 为什么行要单独成型
 *
 * 同一份行被界面与 JVM 单测消费：序号、动作、经纬度、当前 / 已跳过这些状态
 * 若各写一份拼法，"点了移除却删掉了另一行"这类问题只能靠肉眼发现。
 *
 * @param index 草稿下标（0 起；移除回调必须用它，**不要用显示序号**）
 * @param number 显示序号（1 起，与「第几个航点」口语一致）
 * @param name 天体显示名（草稿里存的 `bodyLabel` 经界面语言映射；锁定与匹配仍用 bodyLabel 本身）
 * @param action 到站动作（降落 / 飞越）；措辞由 `ReadoutTexts.routeAction` 渲染
 * @param coordinateText 落点文本（降落给 `25.0°N 121.0°E` 形式，飞越给 `—`）
 * @param state 当前状态（[RouteRowState.CURRENT] / [RouteRowState.SKIPPED]）；`null` = 无特殊状态
 */
data class RouteDraftRow(
    val index: Int,
    val number: Int,
    val name: String,
    val action: RouteAction,
    val coordinateText: String,
    val state: RouteRowState?,
    val canLand: Boolean = true,
)

/**
 * 导航页「航线」区的全部**只读**内容。
 *
 * 一次打包传进界面，避免给 `NavigationAppScreen` 加十几个散参数；
 * 数据本身仍是不可变的，相等即不必重组。
 *
 * @param rows 草稿航点行（与草稿同序）
 * @param readout 顶部的一句话执行读数（见 [routeReadoutText]，已按界面语言渲染）
 * @param notice 最近一次操作的反馈（加入 / 移除 / 开始被拒…）；`null` = 没有新消息
 * @param running 是否正在执行（决定「开始 / 停止」显示哪一个）
 * @param canAddWaypoint 当前锁定目标能否加入（必须是本系天体、且没在跑）
 * @param hasWaypoints 草稿里是否已有航点（决定「开始 / 清空」是否可点）
 */
data class RoutePanelState(
    val rows: List<RouteDraftRow>,
    val readout: String,
    val notice: String?,
    val running: Boolean,
    val canAddWaypoint: Boolean,
    val hasWaypoints: Boolean,
)

/**
 * 把草稿摊成航线区的行。
 *
 * 顺序照抄草稿，不排序：界面按同一份顺序回调移除，重排会让"第 3 行移除"删掉别的航点。
 *
 * @param draft 当前草稿
 * @param info 执行状态快照（标「当前 / 已跳过」用）
 * @param texts 界面语言文案（专名映射用；默认中文 = 数据名原样）
 * @return 与草稿等长、同序的行（除专名外不含任何界面语言相关的措辞）
 */
fun routeDraftRows(
    draft: RouteDraft,
    info: RouteRunInfo,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): List<RouteDraftRow> =
    draft.waypoints.mapIndexed { index, target ->
        RouteDraftRow(
            index = index,
            number = index + 1,
            name = texts.displayName(target.bodyLabel),
            action = target.action,
            coordinateText =
                if (target.action == RouteAction.LAND) {
                    formatLatLon(target.latitudeDegrees, target.longitudeDegrees)
                } else {
                    "—"
                },
            state = info.stateOf(index),
            canLand = target.targetId == null || target.systemId != null,
        )
    }

/**
 * 航线区的顶部读数（一句话讲清"跑没跑 / 第几站 / 跳过几次"）。
 *
 * 四种形态必须能一眼分开：没有航线 / 有草稿未启动 / 运行中 / 已结束。
 * 把"有草稿"写成"未运行"是为了避免玩家以为"加了航点船就会自己飞"。
 *
 * @param draft 当前草稿（决定"没有航线"与"N 个航点"）
 * @param info 执行状态快照
 * @param texts 界面语言文案包（默认中文；日志与旧单测按中文判读）
 * @return 一行读数（已按 [texts] 渲染）
 */
fun routeReadoutText(
    draft: RouteDraft,
    info: RouteRunInfo,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): String {
    val tail =
        buildString {
            if (info.lastSkipBodyLabel != null && info.lastSkipReason != null) {
                append(" ")
                append(texts.routeLastSkip(info.lastSkipBodyLabel, info.lastSkipReason))
            }
            info.abortReason?.let {
                append(" ")
                append(texts.routeAborted(it))
            }
        }
    return when {
        info.running ->
            texts.routeRunning(info.phaseLabel, info.waypointNumber, info.waypointCount, info.skippedCount) + tail
        info.finished ->
            texts.routeFinished(info.waypointCount, info.skippedCount) + tail
        draft.isEmpty -> texts.routeEmptyDraft
        else -> texts.routeDraftIdle(draft.waypointCount)
    }
}

/**
 * 落点文本：`25.0°N 121.0°E`。
 *
 * 用 N/S、E/W 而不是负号：落点经纬度是给玩家读的，负经度在 `[0,360)` 口径下
 * 本来就不该出现（存盘时已折过），写成 `-73.9°` 会让人以为坐标系不一致。
 *
 * @param latitudeDegrees 纬度（度，北正）
 * @param longitudeDegrees 经度（度，东经为正，`[0, 360)`）
 */
private fun formatLatLon(latitudeDegrees: Double, longitudeDegrees: Double): String {
    val northSouth = if (latitudeDegrees < 0.0) "S" else "N"
    val eastWest = if (longitudeDegrees > 180.0) "W" else "E"
    val longitudeShown = if (longitudeDegrees > 180.0) 360.0 - longitudeDegrees else longitudeDegrees
    return String.format(
        Locale.US,
        "%.1f°%s %.1f°%s",
        kotlin.math.abs(latitudeDegrees),
        northSouth,
        longitudeShown,
        eastWest,
    )
}

