package com.spacetraveler.window.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.window.editing.PortholeEditorState
import com.spacetraveler.window.model.PortholeState

/**
 * 保存与融合页：把两级状态迁移画清楚，并按当前状态给出可点的动作。
 *
 * @param state 编辑器状态
 * @param onNavigate 切页（融合成功且这扇虚拟窗已被吃掉时回概览）
 * @param onBack 返回概览
 */
@Composable
internal fun PortholeSavePage(
    state: PortholeEditorState,
    onNavigate: (PortholePage) -> Unit,
    onBack: () -> Unit,
) {
    val record = state.currentRecord
    val blocker = state.mergeBlocker
    PortholeScaffold(
        title = PortholePage.SAVE.title,
        backLabel = "舷窗",
        onBack = onBack,
        trailing = state.currentStateLabel,
    ) {
        SaveStepStrip(state = record?.state)
        Spacer(modifier = Modifier.height(8.dp))
        UndoRedoRow(
            canUndo = state.canUndo,
            canRedo = state.canRedo,
            onUndo = { state.undo() },
            onRedo = { state.redo() },
        )
        Spacer(modifier = Modifier.height(8.dp))
        SaveExplanation(record?.state)
        Spacer(modifier = Modifier.height(12.dp))

        if (state.canEditShape) {
            TabletButton(
                label = "图形确定",
                style = TabletButtonStyle.PROMINENT,
                modifier = Modifier.fillMaxWidth(),
                onClick = { state.confirm() },
            )
        } else {
            TabletButton(
                label = "取消确定",
                modifier = Modifier.fillMaxWidth(),
                onClick = { state.unconfirm() },
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabletButton(
                label = "取消保存",
                style = TabletButtonStyle.DESTRUCTIVE,
                modifier = Modifier.weight(1f),
                onClick = { state.discard() },
            )
            TabletButton(
                label = "融合保存",
                style = TabletButtonStyle.PROMINENT,
                modifier = Modifier.weight(1f),
                enabled = blocker == null,
                onClick = {
                    // 融合成功时这扇虚拟窗会被删除（并进真实窗），据此判断要不要跳回概览：
                    // 不能看返回值再看 currentRecord —— 融合后"当前对象"已被清空，
                    // 再用 mergeBlocker 判断会得到"没有选中舷窗"，永远不跳转。
                    val triggerId = state.currentRecord?.id
                    state.merge()
                    if (triggerId != null && state.records.none { it.id == triggerId }) {
                        onNavigate(PortholePage.OVERVIEW)
                    }
                },
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = blocker ?: "可以融合：将与同平面上重叠的真实舷窗合成一扇",
            fontSize = TabletMetrics.caption,
            color = if (blocker == null) TabletColors.success else TabletColors.warning,
        )

        Spacer(modifier = Modifier.height(12.dp))
        TabletFooterNote(
            text = state.notice ?: "「取消保存」只删虚拟窗，真实窗删不掉",
            color = if (state.notice != null) TabletColors.textSecondary else TabletColors.textTertiary,
        )
    }
}

/**
 * 三步状态条：编辑中 → 图形确定 → 融合保存。
 *
 * 当前这一步用强调色，已经走过的步骤用绿色 —— 玩家不用读说明也知道自己在第几步。
 *
 * @param state 当前窗的状态；null（没有选中窗）时三步都灰
 */
@Composable
private fun SaveStepStrip(state: PortholeState?) {
    val currentIndex =
        when (state) {
            PortholeState.EDITING -> 0
            PortholeState.CONFIRMED -> 1
            PortholeState.REAL -> 2
            null -> -1
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SAVE_STEP_LABELS.forEachIndexed { index, label ->
            if (index > 0) {
                Text(text = "›", fontSize = TabletMetrics.navChevron, color = TabletColors.textTertiary)
            }
            val background =
                when {
                    index < currentIndex -> TabletColors.surfaceElevated
                    index == currentIndex -> TabletColors.accent
                    else -> TabletColors.surface
                }
            val textColor =
                when {
                    index < currentIndex -> TabletColors.success
                    index == currentIndex -> TabletColors.textPrimary
                    else -> TabletColors.textTertiary
                }
            Box(
                modifier =
                    Modifier.weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(TabletMetrics.buttonCorner))
                        .background(background),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = label, fontSize = TabletMetrics.caption, color = textColor)
            }
        }
    }
}

/**
 * 当前状态的一句话解释（比状态条更细，说明"下一步能做什么"）。
 *
 * @param state 当前窗的状态
 */
@Composable
private fun SaveExplanation(state: PortholeState?) {
    val message =
        when (state) {
            PortholeState.EDITING -> "还在编辑：可以改形状、加图元。「图形确定」之后才能融合。"
            PortholeState.CONFIRMED -> "图形已确定：可「取消确定」回到编辑，或「融合保存」变成真实窗。"
            PortholeState.REAL -> "这已经是真实窗：不能再改形状，只能从「复制真实窗」复制一份。"
            null -> "还没有选中的舷窗：先去「全部舷窗」选一扇，或新建一扇。"
        }
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .clip(shape)
                .background(TabletColors.surface)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .padding(TabletMetrics.cardPadding),
    ) {
        Text(text = message, fontSize = TabletMetrics.rowValue, color = TabletColors.textSecondary)
    }
}

/** 保存页三步的文字（顺序就是状态机顺序）。 */
private val SAVE_STEP_LABELS = listOf("编辑中", "图形确定", "融合保存")

/**
 * 撤销 / 重做一行。
 *
 * 为什么放在「保存与融合」页：它是"改完想退一步"时最自然的落点，
 * 而面板只有 760 × 520 dp，每页都塞一颗会让真正的主按钮被挤出可视区。
 *
 * @param canUndo 有可撤销的步骤时「撤销」可点
 * @param canRedo 有可重做的步骤时「重做」可点
 * @param onUndo 点「撤销」
 * @param onRedo 点「重做」
 */
@Composable
private fun UndoRedoRow(
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TabletButton(
            label = "撤销",
            modifier = Modifier.weight(1f),
            enabled = canUndo,
            onClick = onUndo,
        )
        TabletButton(
            label = "重做",
            modifier = Modifier.weight(1f),
            enabled = canRedo,
            onClick = onRedo,
        )
    }
}
