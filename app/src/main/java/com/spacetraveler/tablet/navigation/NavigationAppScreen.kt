package com.spacetraveler.tablet.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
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
import com.spacetraveler.tablet.ui.logPanelSize
import com.spacetraveler.universe.WarpTarget

/**
 * 平板「导航」应用页（设计稿 `docs/design/navigation-hud.md` §8 的 N3）。
 *
 * ## 这一页解决什么
 *
 * HUD 只能告诉你"已经锁了谁 + 往哪转"；**选谁**需要一个能逐行读、逐行点的列表。
 * 所以这一页只做两件事：
 * 1. 列出**本系**可锁定的天体（主星 + 行星）；
 * 2. 点一行 = 锁定它；已锁定的行显示"已锁定"，并可一键解除。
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
 * @param onLock 点某一行：锁定该目标
 * @param onClearLock 解除当前锁定
 * @param onBack 返回主屏
 */
@Composable
fun NavigationAppScreen(
    bodies: List<WarpTarget>,
    lockedId: String?,
    lockedReadout: String,
    systemLabel: String?,
    onLock: (WarpTarget) -> Unit,
    onClearLock: () -> Unit,
    onBack: () -> Unit,
) {
    // 行只在输入变化时重建：bodies 是每帧读的普通列表，逐帧 map 会产生大量短命对象
    val rows = remember(bodies, lockedId) { navigationBodyRows(bodies, lockedId) }
    Column(
        modifier =
            Modifier.fillMaxSize()
                .logPanelSize("导航")
                .background(TabletColors.appBackground)
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        TabletNavBar(
            title = "导航",
            onBack = onBack,
            trailing = systemLabel ?: "深空",
        )
        Spacer(modifier = Modifier.height(6.dp))

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        ) {
            // ---- 当前锁定 ----
            SectionTitle("当前锁定")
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
                            label = "解除锁定",
                            style = TabletButtonStyle.SECONDARY,
                            onClick = onClearLock,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // ---- 本系天体 ----
            SectionTitle(if (rows.isEmpty()) "本系天体" else "本系天体 · ${rows.size}")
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
                        BodyRow(row = row, onClick = onClick)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            TabletFooterNote("点一行即锁定。锁定后船头仍需自己转过去 —— 舷窗边缘的箭头会指方向。")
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
private fun BodyRow(row: NavigationBodyRow, onClick: (() -> Unit)?) {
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
                    text = row.kindLabel,
                    fontSize = TabletMetrics.caption,
                    color = TabletColors.textTertiary,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = row.detailText,
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
            )
        }
        when {
            row.locked ->
                Text(text = "已锁定", fontSize = TabletMetrics.rowValue, color = TabletColors.success)
            onClick != null ->
                Text(text = "锁定 ›", fontSize = TabletMetrics.rowValue, color = TabletColors.accent)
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
                text = "不在行星系内",
                fontSize = TabletMetrics.rowTitle,
                color = TabletColors.textPrimary,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "跃迁到目标恒星系后，这里会列出主星与各行星，可直接点选锁定。",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
            )
        }
    }
}
