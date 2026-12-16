package com.spacetraveler.tablet.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.autopilot.RouteRowState
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletGroup
import com.spacetraveler.design.TabletHairline
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.navigation.NavigationBodyRow
import com.spacetraveler.navigation.navigationBodyRows
import com.spacetraveler.design.logPanelSize
import com.spacetraveler.starmap.StarMapNavSectionState
import com.spacetraveler.tablet.ui.LocalReadoutTexts
import com.spacetraveler.tablet.ui.tabletString
import com.spacetraveler.universe.WarpTarget

/**
 * 平板「导航」应用页（设计稿 `docs/design/navigation-hud.md` §8 的 N3）。
 *
 * ## 这一页解决什么
 *
 * HUD 只能告诉你"已经锁了谁 + 往哪转"；**选谁**需要一个能逐行读、逐行点的列表。
 * 所以这一页做三件事：
 * 1. 列出**本系**可锁定的天体（主星 + 行星）；
 * 2. 点一行 = 锁定它；已锁定的行显示"已锁定"，并可一键解除；
 * 3. 「航线」区把锁定目标编成一条航线（加入 / 移除 / 开始 / 停止），
 *    航线草稿会落盘、重启后仍在（缺口 #4）。
 *
 * ## 航线为什么是"锁定之后再加入"
 *
 * 航点就是玩家看到的那个天体名（`FlightSession.systemBodyList()` 的 `name`），
 * 锁定与航线走同一个身份，不会出现"界面里是 A、航线里存成 B"（BUG-0178 的教训）。
 * 落点先用默认经纬度（0°/0°），逐点精调留给后续航点编辑。
 *
 * ## 为什么只传 `bodies`，不传已经排好的行
 *
 * 行的成型（名字 / 层级 / 距离文本 / 是否锁定）由一个纯函数做（[navigationBodyRows]），
 * 它能在 JVM 单测里逐条锁住。界面若自己拼字符串，单测就只能验"界面没崩"。
 *
 * ## 为什么写"点一行锁定"而不是"点一行就转过去"
 *
 * 船的姿态是玩家的输入（只由轮盘 / 调试指令改）。界面若顺手把船转过去，
 * 就绕过了输入模态，玩家会以为"我没动杆它自己飞了"。转向引导交给
 * 舷窗边缘的箭头（N2b）与 HUD 的角距读数。
 *
 * @param bodies 本系可锁定的星体（主星在前、行星按半长轴升序）；空 = 不在行星系内
 * @param lockedId 当前锁定目标的 id；`null` = 没有锁定
 * @param lockedReadout 顶部"当前锁定"的一句话读数
 * @param systemLabel 所在行星系的标签（`G 型黄星` 或 id）；`null` = 不在行星系内
 * @param starMap 星图搜索区的只读快照（输入 / 命中 / 书签 / 历史）
 * @param onStarMapQueryChange 系统键盘更新查询
 * @param onStarMapLock 星图点一行：按 id 定位并锁定
 * @param onStarMapToggleWaypoint 添加或移除航点
 * @param onStarMapClearHistory 清空最近访问
 * @param onLock 点某一行：锁定该目标
 * @param onClearLock 解除当前锁定
 * @param onBack 返回主屏
 */
/**
 * 导航页的诊断标签（logcat 过滤 `NAV-UI`）。
 *
 * 只用于取证：读数与星图行的语言是否跟着界面语言换掉，截图看不出来（KB C20）。
 */
private const val TAG_NAVIGATION_UI = "SpaceTraveler"

@Composable
fun NavigationAppScreen(
    bodies: List<WarpTarget>,
    lockedId: String?,
    lockedReadout: String,
    systemLabel: String?,
    starMap: StarMapNavSectionState,
    routePanel: RoutePanelState,
    onAddRouteWaypoint: () -> Unit,
    onAppendBody: (WarpTarget) -> Unit,
    onEditRouteWaypoint: (Int, Int) -> Unit,
    onRemoveRouteWaypoint: (Int) -> Unit,
    onClearRoute: () -> Unit,
    onStartRoute: () -> Unit,
    onStopRoute: () -> Unit,
    onStarMapQueryChange: (String) -> Unit,
    onStarMapLock: (String) -> Unit,
    onStarMapToggleWaypoint: (String) -> Unit,
    onStarMapClearHistory: () -> Unit,
    onLock: (WarpTarget) -> Unit,
    onClearLock: () -> Unit,
    onBack: () -> Unit,
) {
    // 行只在输入 / 界面语言变化时重建：bodies 是每帧读的普通列表，逐帧 map 会产生大量短命对象。
    // 语言必须进 key：专名的英文映射在 `ReadoutTexts.displayName` 里，切语言不重建就会留下中文名。
    val navTexts = LocalReadoutTexts.current
    val rows = remember(bodies, lockedId, navTexts.language) {
        navigationBodyRows(bodies, lockedId, navTexts)
    }

    // 诊断：航线读数与星图首行到底解析成了哪种语言。平板是 3D 贴图（KB C20/C63），
    // 切语言后截图看不出字，这条日志是「英文界面里还有没有中文」的唯一可 grep 证据。
    // 只在语言 / 航线读数 / 首行变化时打，不逐帧刷。
    val firstStarMapDetail = starMap.hits.firstOrNull()?.detailText(navTexts)
    val firstBodyRow = rows.firstOrNull()
    val firstBodyText =
        firstBodyRow?.let { "${navTexts.kindLabel(it.kind)} ${it.name} ${navTexts.targetDistance(it.distance)}" }
    LaunchedEffect(navTexts.language, routePanel.readout, firstStarMapDetail, firstBodyText, lockedReadout) {
        Log.i(
            TAG_NAVIGATION_UI,
            "NAV-UI: 读数语言=${navTexts.language} 锁定=$lockedReadout 本系首行=${firstBodyText ?: "-"} " +
                "航线=${routePanel.readout} 星图首行=${firstStarMapDetail ?: "-"}",
        )
    }
    Column(
        modifier =
            Modifier.fillMaxSize()
                .logPanelSize("导航")
                .background(TabletColors.appBackground)
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        TabletNavBar(
            title = tabletString(R.string.nav_title),
            onBack = onBack,
            trailing = systemLabel ?: tabletString(R.string.nav_deep_space),
        )
        Spacer(modifier = Modifier.height(6.dp))

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        ) {
            // ---- 当前锁定 ----
            SectionTitle(tabletString(R.string.nav_section_locked))
            Spacer(modifier = Modifier.height(4.dp))
            TabletGroup {
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .height(TabletMetrics.rowTallHeight)
                            .padding(horizontal = TabletMetrics.cardPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = lockedReadout,
                        fontSize = TabletMetrics.rowTitle,
                        color =
                            if (lockedId == null) TabletColors.textSecondary else TabletColors.textPrimary,
                    )
                    if (lockedId != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        TabletButton(
                            label = tabletString(R.string.nav_unlock),
                            style = TabletButtonStyle.SECONDARY,
                            onClick = onClearLock,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // ---- 星图搜索（缺口 #20）----
            // 放在「当前锁定」之后、「航线」之前：找目标 → 锁定 → 编入航线是同一个流向。
            StarMapNavSection(
                panel = starMap,
                onQueryChange = onStarMapQueryChange,
                onLock = onStarMapLock,
                onToggleWaypoint = onStarMapToggleWaypoint,
                onAppend = onAppendBody.takeUnless { routePanel.running },
                onClearHistory = onStarMapClearHistory,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // ---- 航线（缺口 #4）----
            RouteSection(
                panel = routePanel,
                onAddWaypoint = onAddRouteWaypoint,
                onRemoveWaypoint = onRemoveRouteWaypoint,
                onEdit = onEditRouteWaypoint,
                onClearRoute = onClearRoute,
                onStartRoute = onStartRoute,
                onStopRoute = onStopRoute,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // ---- 本系天体 ----
            SectionTitle(
                if (rows.isEmpty()) {
                    tabletString(R.string.nav_bodies)
                } else {
                    tabletString(R.string.nav_bodies_count, rows.size)
                },
            )
            Spacer(modifier = Modifier.height(4.dp))
            if (rows.isEmpty()) {
                EmptyState()
            } else {
                TabletGroup {
                    rows.forEachIndexed { index, row ->
                        if (index > 0) TabletHairline()
                        // 已锁定的行不给点击：`setTarget` 也会拒绝同一个目标，
                        // 绿色文字就是唯一状态（让可点的行才画「锁定 ›」）
                        val target = if (row.locked) null else findTargetById(row.id, bodies)
                        val onClick: (() -> Unit)? =
                            if (target == null) null else ({ onLock(target) })
                        BodyRow(row, onClick, if (routePanel.running || target == null) null else ({ onAppendBody(target) }))
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            TabletFooterNote(tabletString(R.string.nav_bodies_footer))
        }
    }
}

/**
 * 按 id 找到可锁定的目标（找不到返回 `null`）。
 *
 * 用 id 而不是下标：行与 bodies 同序，但"按下时的那一帧"如果刚好换了系统，
 * 下标会指向另一颗天体；id 找不到就什么都不做，这是安全的失败方式。
 *
 * @param id 目标 id（行的 [NavigationBodyRow.id]）
 * @param bodies 当前星体表
 */
private fun findTargetById(id: String, bodies: List<WarpTarget>): WarpTarget? =
    bodies.firstOrNull { it.id == id }

/**
 * 「航线」区：草稿读数 + 加入 / 开始 / 停止 / 清空 + 逐航点列表。
 *
 * ## 为什么"加入"用的是当前锁定目标
 *
 * 上一区刚做完"点一行 = 锁定"，玩家的手已经落在那一行上；再让他去另一个列表选一次
 * 等于把同一件事做两遍。锁定目标也保证"加入的那颗"就是界面高亮的那颗。
 *
 * ## 运行中为什么不允许改草稿
 *
 * 执行器读的是启动那一刻的航线快照；边飞边改会让"界面上第 2 站"与"正在飞的第 2 站"
 * 变成两件事。运行中禁用加入 / 移除 / 清空（按钮变暗），只留「停止」。
 *
 * @param panel 航线区的只读内容（行 / 读数 / 反馈 / 可用性）
 * @param onAddWaypoint 把当前锁定目标加成一个航点
 * @param onRemoveWaypoint 移除草稿里的一行（参数是草稿下标）
 * @param onClearRoute 清空草稿（连同存档）
 * @param onStartRoute 启动草稿里的航线
 * @param onStopRoute 停止正在跑的航线
 */
@Composable
private fun RouteSection(
    panel: RoutePanelState,
    onAddWaypoint: () -> Unit,
    onRemoveWaypoint: (Int) -> Unit,
    onEdit: (Int, Int) -> Unit,
    onClearRoute: () -> Unit,
    onStartRoute: () -> Unit,
    onStopRoute: () -> Unit,
) {
    SectionTitle(
        if (panel.rows.isEmpty()) {
            tabletString(R.string.nav_route)
        } else {
            tabletString(R.string.nav_route_count, panel.rows.size)
        },
    )
    Spacer(modifier = Modifier.height(4.dp))
    TabletGroup {
        Column(
            modifier = Modifier.fillMaxWidth().padding(TabletMetrics.cardPadding),
        ) {
            Text(
                text = panel.readout,
                fontSize = TabletMetrics.caption,
                color = if (panel.running) TabletColors.accent else TabletColors.textSecondary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TabletButton(
                    label = tabletString(R.string.nav_add_locked),
                    style = TabletButtonStyle.SECONDARY,
                    enabled = panel.canAddWaypoint && !panel.running,
                    onClick = onAddWaypoint,
                )
                if (panel.running) {
                    TabletButton(
                        label = tabletString(R.string.nav_stop_route),
                        style = TabletButtonStyle.DESTRUCTIVE,
                        onClick = onStopRoute,
                    )
                } else {
                    TabletButton(
                        label = tabletString(R.string.nav_start_route),
                        style = TabletButtonStyle.PROMINENT,
                        enabled = panel.hasWaypoints || panel.canAddWaypoint,
                        onClick = onStartRoute,
                    )
                }
                TabletButton(
                    label = tabletString(R.string.nav_clear),
                    style = TabletButtonStyle.SECONDARY,
                    enabled = panel.hasWaypoints,
                    onClick = onClearRoute,
                )
            }
            panel.notice?.let { notice ->
                Spacer(modifier = Modifier.height(6.dp))
                // 反馈用强调色：按钮点下去到底有没有生效，平板没有 toast 只能靠这一行
                Text(text = notice, fontSize = TabletMetrics.caption, color = TabletColors.warning)
            }
        }
        panel.rows.forEachIndexed { rowIndex, row ->
            if (rowIndex == 0) TabletHairline()
            RouteWaypointRow(
                row = row,
                running = panel.running,
                onRemove = { onRemoveWaypoint(row.index) },
                onEdit = { delta -> onEdit(row.index, delta) },
                last = rowIndex == panel.rows.lastIndex,
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    TabletFooterNote(tabletString(R.string.nav_route_footer))
}

/**
 * 草稿里的一行：序号 + 天体 + 动作 + 落点 + 状态 + 「移除」。
 *
 * @param row 已格式化的行（序号从 1 开始）
 * @param running 航线是否正在跑（运行中不允许移除）
 * @param onRemove 移除这一行（按下时用的是行里带的草稿下标）
 */
@Composable
private fun RouteWaypointRow(row: RouteDraftRow, running: Boolean, onRemove: () -> Unit, onEdit: (Int) -> Unit, last: Boolean) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowTallHeight)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            modifier = Modifier.width(22.dp),
            text = row.number.toString(),
            fontSize = TabletMetrics.caption,
            color = TabletColors.textTertiary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.name,
                    fontSize = TabletMetrics.rowTitle,
                    color = if (row.state == RouteRowState.CURRENT) TabletColors.accent else TabletColors.textPrimary,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = LocalReadoutTexts.current.routeAction(row.action),
                    fontSize = TabletMetrics.caption,
                    color = TabletColors.textTertiary,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = row.coordinateText,
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
            )
        }
        row.state?.let { state ->
            Text(
                text = LocalReadoutTexts.current.routeRowState(state),
                fontSize = TabletMetrics.caption,
                color = if (state == RouteRowState.SKIPPED) TabletColors.warning else TabletColors.accent,
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        if (!running) {
            if (row.canLand) TabletButton(
                label = LocalReadoutTexts.current.routeAction(if (row.action == com.spacetraveler.autopilot.RouteAction.LAND)
                    com.spacetraveler.autopilot.RouteAction.FLYBY else com.spacetraveler.autopilot.RouteAction.LAND),
                style = TabletButtonStyle.SECONDARY, onClick = { onEdit(0) },
            )
            TabletButton(label = "↑", style = TabletButtonStyle.SECONDARY, enabled = row.index > 0, onClick = { onEdit(-1) })
            TabletButton(label = "↓", style = TabletButtonStyle.SECONDARY, enabled = !last, onClick = { onEdit(1) })
        }
        TabletButton(
            label = tabletString(R.string.nav_remove),
            style = TabletButtonStyle.SECONDARY,
            enabled = !running || row.state != RouteRowState.CURRENT,
            onClick = onRemove,
        )
    }
}

/** 分区小标题（比正文小一档、比说明亮一档）。 */
@Composable
private fun SectionTitle(text: String) {
    Text(text = text, fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
}

/**
 * 一行的写法：左名字 + 层级 / 距离，右状态或可点提示。
 *
 * @param row 已格式化的行
 * @param onClick 点击动作；`null` = 不可点（已锁定）
 */
@Composable
private fun BodyRow(row: NavigationBodyRow, onClick: (() -> Unit)?, onAppend: (() -> Unit)?) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowTallHeight)
                .let { base -> if (onClick == null) base else base.clickable(onClick = onClick) }
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.name,
                    fontSize = TabletMetrics.rowTitle,
                    fontWeight = FontWeight(if (row.locked) 600 else 400),
                    color = if (row.locked) TabletColors.success else TabletColors.textPrimary,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = LocalReadoutTexts.current.kindLabel(row.kind),
                    fontSize = TabletMetrics.caption,
                    color = TabletColors.textTertiary,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = LocalReadoutTexts.current.targetDistance(row.distance),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
            )
        }
        if (onAppend != null) TabletButton(label = tabletString(R.string.nav_append_stop),
            style = TabletButtonStyle.SECONDARY, onClick = onAppend)
        when {
            row.locked ->
                Text(text = tabletString(R.string.nav_locked), fontSize = TabletMetrics.rowValue, color = TabletColors.success)
            onClick != null ->
                Text(text = tabletString(R.string.nav_lock_action), fontSize = TabletMetrics.rowValue, color = TabletColors.accent)
            else -> Unit
        }
    }
}

/** 不在行星系时的说明：必须给出"下一步做什么"。 */
@Composable
private fun EmptyState() {
    TabletGroup {
        Column(modifier = Modifier.fillMaxWidth().padding(TabletMetrics.cardPadding)) {
            Text(
                text = tabletString(R.string.nav_not_in_system),
                fontSize = TabletMetrics.rowTitle,
                color = TabletColors.textPrimary,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = tabletString(R.string.nav_not_in_system_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
            )
        }
    }
}




