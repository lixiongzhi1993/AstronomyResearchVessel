package com.spacetraveler.window.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.window.editing.PORTHOLE_MOVE_STEP_M
import com.spacetraveler.window.editing.PortholeEditorState
import com.spacetraveler.window.editing.attachmentLabel
import com.spacetraveler.window.editing.formatCentimeters
import com.spacetraveler.window.editing.label
import com.spacetraveler.window.editing.shapeSummary
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState

/**
 * 全部舷窗页：点一行选中它，然后用下方动作条**移动 / 换墙 / 删除**（真实窗也能删）。
 *
 * ## 为什么动作条放在列表页而不是 3D 抓取
 *
 * 设计稿原本写"握持窗拖到别的墙"（`cockpit-systems.md` §2.5），但模拟器**命中不了 3D 实体**
 * （KB V12），那条路只能真机验。平板是玩家已经在用的编辑面，把同一组动作做成按钮
 * 至少能在产品路径上成立并可读数验证；3D 抓取留到真机一轮再补，届时调的是**同一组**
 * `PortholeEditSession` 方法，不会出现两套规则。
 *
 * @param state 编辑器状态
 * @param onNavigate 切页（选中虚拟窗后可回概览继续改形状）
 * @param onBack 返回概览
 */
@Composable
internal fun PortholeListPage(
    state: PortholeEditorState,
    onNavigate: (PortholePage) -> Unit,
    onBack: () -> Unit,
) {
    PortholeScaffold(
        title = PortholePage.LIST.title,
        backLabel = "舷窗",
        onBack = onBack,
        trailing = "${state.records.size} 扇",
    ) {
        if (state.records.isEmpty()) {
            EmptyStateCard(
                title = "还没有舷窗",
                hint = "去「形状与尺寸」新建一扇",
            )
        } else {
            // 不再套一层 verticalScroll：外层 PortholeScaffold 的内容区已经可滚，
            // 嵌套两层滚动在 Compose 里会拿到无穷高度约束并直接抛异常。
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.records.sortedBy { it.id }.forEach { record ->
                    RecordRow(
                        record = record,
                        isCurrent = record.id == state.editingId,
                        isSelected = record.id == state.selectedWindowId,
                        wallLabel = state.wallLabelOf(record),
                        onClick = {
                            state.selectWindowForActions(record.id)
                            // 虚拟窗顺手成为编辑对象；真实窗不调 `focusRecord`
                            // （它会给出"只能复制"的提示，而现在真实窗可以移动 / 删除）
                            if (record.state != PortholeState.REAL) state.focusRecord(record.id)
                        },
                    )
                }
            }

            // 动作条只对"被选中的那一扇"生效：没有选中时不显示，避免玩家误以为按钮作用于全部
            val selected = state.selectedRecord
            if (selected != null) {
                Spacer(modifier = Modifier.height(10.dp))
                WallActionCard(state = state, record = selected, onNavigate = onNavigate)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        TabletFooterNote(
            text = state.notice ?: "点一扇窗选中它；用下方按钮移动 / 换墙 / 删除（真实窗也能删）",
            color = if (state.notice != null) TabletColors.textSecondary else TabletColors.textTertiary,
        )
    }
}

/**
 * 选中窗的动作条：四向移动、换墙、删除，虚拟窗另有"继续编辑形状"。
 *
 * @param state 编辑器状态
 * @param record 被选中的窗
 * @param onNavigate 切页（仅"继续编辑形状"用）
 */
@Composable
private fun WallActionCard(
    state: PortholeEditorState,
    record: PortholeRecord,
    onNavigate: (PortholePage) -> Unit,
) {
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(shape)
                .background(TabletColors.surface)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .padding(TabletMetrics.cardPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "#${record.id} · ${record.state.label()} · ${state.wallLabelOf(record)}",
            fontSize = TabletMetrics.rowTitle,
            fontWeight = FontWeight(600),
            color = TabletColors.textPrimary,
        )
        Text(
            text = "沿墙移动一步 ${formatCentimeters(PORTHOLE_MOVE_STEP_M)}；换墙按房间方位顺序轮换",
            fontSize = TabletMetrics.caption,
            color = TabletColors.textSecondary,
        )
        if (state.planeLeader != null && record.host != state.planeLeader?.host) {
            TabletButton(label = "加入编辑平面", modifier = Modifier.fillMaxWidth(), onClick = state::joinPlane)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TabletButton(
                label = "← 左",
                modifier = Modifier.weight(1f),
                onClick = { state.moveSelected(-PORTHOLE_MOVE_STEP_M, 0f) },
            )
            TabletButton(
                label = "右 →",
                modifier = Modifier.weight(1f),
                onClick = { state.moveSelected(PORTHOLE_MOVE_STEP_M, 0f) },
            )
            TabletButton(
                label = "↑ 上",
                modifier = Modifier.weight(1f),
                onClick = { state.moveSelected(0f, PORTHOLE_MOVE_STEP_M) },
            )
            TabletButton(
                label = "↓ 下",
                modifier = Modifier.weight(1f),
                onClick = { state.moveSelected(0f, -PORTHOLE_MOVE_STEP_M) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TabletButton(
                label = "换墙 →",
                enabled = record.id != state.planeLeader?.id,
                modifier = Modifier.weight(1f),
                onClick = { state.cycleSelectedWall() },
            )
            TabletButton(
                label = "删除这扇",
                style = TabletButtonStyle.DESTRUCTIVE,
                modifier = Modifier.weight(1f),
                onClick = { state.deleteSelected() },
            )
        }
        if (record.state != PortholeState.REAL) {
            TabletButton(
                label = "继续编辑形状",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    state.focusRecord(record.id)
                    onNavigate(PortholePage.OVERVIEW)
                },
            )
        }
    }
}

/**
 * 一行舷窗记录：编号、形状摘要、状态、所在墙面。
 *
 * @param record 这一行的舷窗
 * @param isCurrent 是否是当前编辑中的那扇（高亮）
 * @param isSelected 是否是动作条的当前目标（边框换成强调色）
 * @param wallLabel 所在墙面 / "悬浮"的方位名
 * @param onClick 点这一行（选中并显示动作条）
 */
@Composable
private fun RecordRow(
    record: PortholeRecord,
    isCurrent: Boolean,
    isSelected: Boolean,
    wallLabel: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(48.dp)
                .clip(shape)
                .background(if (isCurrent) TabletColors.surfaceElevated else TabletColors.surface)
                .border(
                    width = 1.dp,
                    color = if (isSelected) TabletColors.accent else TabletColors.cardStroke,
                    shape = shape,
                )
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PortholeSilhouettePreview(
            outline = com.spacetraveler.window.session.regionOutline(record),
            bandWidthM = record.style.thickness.bandWidthM,
            frameColor = record.style.color.uiColor(),
            modifier = Modifier.size(44.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier =
                Modifier.size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(record.state.uiColor()),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = "#${record.id}",
            fontSize = TabletMetrics.rowTitle,
            fontWeight = FontWeight(600),
            color = TabletColors.textPrimary,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = "${record.shapeSummary()} · $wallLabel · ${record.attachmentLabel()}",
            fontSize = TabletMetrics.caption,
            color = TabletColors.textSecondary,
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = record.state.label(),
            fontSize = TabletMetrics.caption,
            color = record.state.uiColor(),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = "›", fontSize = TabletMetrics.navChevron, color = TabletColors.textTertiary)
    }
}
