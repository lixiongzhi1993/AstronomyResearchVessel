package com.spacetraveler.tablet.help

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.tablet.ui.tabletString

/**
 * 「操作说明」页：只写**现在真的能做的操作**。
 *
 * ## 为什么单独一页，而不是设置页里的几段说明
 *
 * 设置页每一组都有"改完立刻生效"的控件，说明文字只能当脚注（9 sp、灰）。
 * 操作说明是**要读完的**内容：一行一条、按载体分组，才能"想找什么就看哪一段"。
 *
 * ## 内容纪律（容易写错的地方）
 *
 * 1. **只写已实现的入口**。手柄摇杆 / ABXY / 震动尚未接入（`P3-C6`），
 *    写进来说明等于承诺一个不存在的能力；
 * 2. **不写调试指令**（`tablet` / `route` / `starmap` 这些是开发通道，
 *    玩家没有命令行），也不写模拟器专属操作；
 * 3. 读数含义与 HUD 实际内容对齐（`hud/HudDeckContent.kt` 的四个槽位；
 *    `P3-C5` 之后 `AUX` 里是「跳过 / 结束」而不是占位）。
 *
 * @param onBack 返回上一级（设置页）
 */
@Composable
fun HelpAppScreen(onBack: () -> Unit) {
    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(TabletColors.appBackground)
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        TabletNavBar(title = tabletString(R.string.help_title), onBack = onBack, trailing = "v1")
        Spacer(modifier = Modifier.height(6.dp))
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        ) {
            HelpSection(title = tabletString(R.string.help_section_tablet)) {
                HelpLine(
                    name = tabletString(R.string.help_tablet_icons_name),
                    detail = tabletString(R.string.help_tablet_icons_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_tablet_click_name),
                    detail = tabletString(R.string.help_tablet_click_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_tablet_back_name),
                    detail = tabletString(R.string.help_tablet_back_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_tablet_scroll_name),
                    detail = tabletString(R.string.help_tablet_scroll_detail),
                )
            }

            HelpSection(title = tabletString(R.string.help_section_flight)) {
                HelpLine(
                    name = tabletString(R.string.help_flight_move_name),
                    detail = tabletString(R.string.help_flight_move_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_flight_roll_name),
                    detail = tabletString(R.string.help_flight_roll_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_flight_tier_name),
                    detail = tabletString(R.string.help_flight_tier_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_flight_throttle_name),
                    detail = tabletString(R.string.help_flight_throttle_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_flight_stop_name),
                    detail = tabletString(R.string.help_flight_stop_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_flight_lock_name),
                    detail = tabletString(R.string.help_flight_lock_detail),
                )
            }

            HelpSection(title = tabletString(R.string.help_section_navigation)) {
                HelpLine(
                    name = tabletString(R.string.help_nav_locked_name),
                    detail = tabletString(R.string.help_nav_locked_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_nav_search_name),
                    detail = tabletString(R.string.help_nav_search_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_nav_route_name),
                    detail = tabletString(R.string.help_nav_route_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_nav_bodies_name),
                    detail = tabletString(R.string.help_nav_bodies_detail),
                )
            }

            HelpSection(title = tabletString(R.string.help_section_porthole)) {
                HelpLine(
                    name = tabletString(R.string.help_porthole_overview_name),
                    detail = tabletString(R.string.help_porthole_overview_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_porthole_shape_name),
                    detail = tabletString(R.string.help_porthole_shape_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_porthole_save_name),
                    detail = tabletString(R.string.help_porthole_save_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_porthole_list_name),
                    detail = tabletString(R.string.help_porthole_list_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_porthole_copy_name),
                    detail = tabletString(R.string.help_porthole_copy_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_porthole_scanfail_name),
                    detail = tabletString(R.string.help_porthole_scanfail_detail),
                )
            }

            HelpSection(title = tabletString(R.string.help_section_cabin)) {
                HelpLine(
                    name = tabletString(R.string.help_cabin_navsphere_name),
                    detail = tabletString(R.string.help_cabin_navsphere_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_cabin_anchor_name),
                    detail = tabletString(R.string.help_cabin_anchor_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_cabin_horizon_name),
                    detail = tabletString(R.string.help_cabin_horizon_detail),
                )
            }

            HelpSection(title = tabletString(R.string.help_section_hud)) {
                HelpLine(
                    name = tabletString(R.string.help_hud_nav_name),
                    detail = tabletString(R.string.help_hud_nav_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_hud_flight_name),
                    detail = tabletString(R.string.help_hud_flight_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_hud_celestial_name),
                    detail = tabletString(R.string.help_hud_celestial_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_hud_aux_name),
                    detail = tabletString(R.string.help_hud_aux_detail),
                )
                HelpLine(
                    name = tabletString(R.string.help_hud_collapse_name),
                    detail = tabletString(R.string.help_hud_collapse_detail),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = tabletString(R.string.help_footer),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
    }
}

/**
 * 一段说明：小标题 + 若干行。
 *
 * @param title 段标题（例如「驾驶台」）
 * @param content 行内容
 */
@Composable
private fun HelpSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = title, fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        content()
        Spacer(modifier = Modifier.height(10.dp))
    }
}

/**
 * 一条说明：左边是操作名，右边是一句话。
 *
 * 操作名用正文字号、说明用说明字号：扫读时先看左列知道自己要找的那条在不在。
 *
 * @param name 操作名（例：「平移 / 转向」）
 * @param detail 一句话说明（可以换行，行高由内容撑开）
 */
@Composable
private fun HelpLine(name: String, detail: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(text = name, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        Spacer(modifier = Modifier.height(1.dp))
        Text(text = detail, fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
    }
}
