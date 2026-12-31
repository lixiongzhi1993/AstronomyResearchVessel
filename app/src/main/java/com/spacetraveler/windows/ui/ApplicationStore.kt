package com.spacetraveler.windows.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.spacetraveler.R
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.tablet.ui.tabletString
import com.spacetraveler.windows.WindowsProgram
import com.spacetraveler.windows.adapter.WindowsDesktop
import com.spacetraveler.windows.windowsPresets

/** Both tabs use the same tablet route. The item transaction sheet and picker still cover the whole page. */
@Composable
internal fun StoreTabs(desktop: WindowsDesktop, back: () -> Unit, itemStore: @Composable () -> Unit) {
    val browsing = desktop.browsing
    val apps = desktop.appsTab
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        TabletNavBar(
            title = tabletString(if (browsing) R.string.win_import else R.string.store_title),
            backLabel = tabletString(R.string.win_back),
            onBack = {
                if (browsing) desktop.browsing = false else {
                    desktop.appsTab = false
                    back()
                }
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(false, true).forEach { isApps ->
                TabletButton(
                    tabletString(if (isApps) R.string.win_store else R.string.win_items),
                    style = if (isApps == apps) TabletButtonStyle.PROMINENT else TabletButtonStyle.SECONDARY,
                    modifier = Modifier.weight(1f),
                ) {
                    desktop.browsing = false
                    desktop.appsTab = isApps
                }
            }
        }
        if (!apps) itemStore() else {
            ProgramStatus(desktop)
            if (browsing) ImportExplorer(desktop) { desktop.browsing = false }
            else ApplicationStore(desktop) {
                desktop.clearMessage()
                desktop.browsing = true
            }
        }
    }
}

@Composable
private fun ApplicationStore(desktop: WindowsDesktop, onImport: () -> Unit) {
    val available = desktop.task == null
    val installed = desktop.installed
    var confirm by remember(installed) { mutableStateOf<WindowsProgram?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ProgramText(tabletString(R.string.win_support), Modifier.weight(1f), lines = 3)
        TabletButton(tabletString(R.string.win_import), TabletButtonStyle.PROMINENT, enabled = available, onClick = onImport)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item { GameNativeCard(desktop) }
        item { ProgramText(tabletString(R.string.win_catalog), strong = true) }
        items(windowsPresets, key = { it.name }) { preset ->
            val present = installed.find { it.id == preset.programHash }
            ProgramCard {
                ProgramGlyph(preset.name)
                Column(Modifier.weight(1f)) {
                    ProgramText(preset.name, strong = true)
                    ProgramText(tabletString(if (preset.name == "Excalibur") R.string.win_calculator else R.string.win_editor))
                    ProgramText(preset.publisher)
                }
                if (present != null) {
                    TabletButton(tabletString(R.string.win_open), enabled = available) { desktop.open(present) }
                } else {
                    TabletButton(tabletString(R.string.win_offline), enabled = available) { desktop.install(preset, true) }
                    TabletButton(tabletString(R.string.win_download), TabletButtonStyle.PROMINENT, enabled = available) {
                        desktop.install(preset, false)
                    }
                }
            }
        }
        item { ProgramText(tabletString(R.string.win_library) + "  ·  " + installed.size, strong = true) }
        items(installed, key = { it.id }) { program ->
            ProgramCard {
                if (program == confirm) {
                    ProgramText(tabletString(R.string.win_confirm, program.title), Modifier.weight(1f),
                        color = TabletColors.warning, lines = 3)
                    TabletButton(tabletString(R.string.win_cancel)) { confirm = null }
                    TabletButton(tabletString(R.string.win_remove), TabletButtonStyle.DESTRUCTIVE, enabled = available) {
                        confirm = null
                        desktop.remove(program)
                    }
                } else {
                    ProgramGlyph(program.preset?.name)
                    Column(Modifier.weight(1f)) {
                        ProgramText(program.title, strong = true, lines = 1)
                        ProgramText(program.fileName + "  ·  " + (program.size + 1023) / 1024 + " KiB  ·  " +
                            program.id.take(10), lines = 1)
                    }
                    TabletButton(tabletString(R.string.win_remove), enabled = available) { confirm = program }
                    TabletButton(tabletString(R.string.win_open), TabletButtonStyle.PROMINENT, enabled = available) {
                        desktop.open(program)
                    }
                }
            }
        }
        if (installed.isEmpty()) item { ProgramText(tabletString(R.string.win_idle)) }
    }
}

@Composable
internal fun ProgramCard(body: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(TabletColors.surface, RoundedCornerShape(TabletMetrics.cardCorner))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = body,
    )
}
