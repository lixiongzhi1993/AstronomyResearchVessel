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

@Composable
internal fun PortholeSavePage(
    state: PortholeEditorState,
    onNavigate: (PortholePage) -> Unit,
    onBack: () -> Unit,
) {
    PortholeOverviewPage(state, onNavigate, onBack)
}

@Composable
internal fun UndoRedoRow(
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
