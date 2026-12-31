package com.spacetraveler.windows.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.tablet.ui.AppGlyph
import com.spacetraveler.tablet.ui.HomeTile
import com.spacetraveler.tablet.ui.tabletString
import com.spacetraveler.windows.ProgramIssue
import com.spacetraveler.windows.GameNativeAccess
import com.spacetraveler.windows.WindowsProgram
import com.spacetraveler.windows.adapter.ProgramTask
import com.spacetraveler.windows.adapter.WindowsDesktop

/** Launcher and store share one icon and identical launch/status semantics. */
@Composable
internal fun ProgramGlyph(name: String?) {
    val calculator = name == "Excalibur"
    val editor = name == "Metapad"
    val color = when {
        calculator -> Color(0xff147f80)
        editor -> Color(0xff286bcc)
        else -> Color(0xff7051bd)
    }
    Canvas(
        Modifier.size(TabletMetrics.iconSize).clip(RoundedCornerShape(TabletMetrics.iconCorner))
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = .52f)))),
    ) {
        val unit = size.width / 42f
        fun point(x: Int, y: Int) = Offset(x * unit, y * unit)
        fun bar(x: Int, y: Int, width: Int, height: Int = 2, tint: Color = Color.White) =
            drawRect(tint, point(x, y), Size(unit * width, unit * height))
        when {
            calculator -> {
                bar(11, 9, 20, 6)
                repeat(3) { y ->
                    repeat(3) { x -> bar(11 + x * 8, 19 + y * 5, 4, 3,
                        if (x == 2 && y == 2) TabletColors.stateConfirmed else Color.White) }
                }
            }
            editor -> {
                bar(11, 8, 20, 26)
                repeat(4) { bar(14, 13 + it * 5, if (it == 3) 8 else 14, 2, color) }
            }
            else -> {
                drawRect(Color.White, point(9, 11), Size(24 * unit, 20 * unit), style = Stroke(1.8f * unit))
                bar(9, 11, 24, 5)
                drawLine(Color.White, point(14, 20), point(18, 23), 2 * unit)
                drawLine(Color.White, point(18, 23), point(14, 26), 2 * unit)
                bar(21, 25, 6)
            }
        }
    }
}

@Composable
internal fun ProgramText(
    text: String,
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    color: Color = if (strong) TabletColors.textPrimary else TabletColors.textSecondary,
    lines: Int = 2,
) {
    Text(
        text = text, modifier = modifier, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis,
        fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
        fontSize = if (strong) TabletMetrics.rowTitle else TabletMetrics.rowValue,
    )
}

internal fun ProgramIssue.messageRes() = when (this) {
    ProgramIssue.ACCESS -> R.string.win_access_error
    ProgramIssue.SIZE -> R.string.win_size_error
    ProgramIssue.MALFORMED -> R.string.win_format_error
    ProgramIssue.ARCHITECTURE -> R.string.win_arch_error
    ProgramIssue.DAMAGED -> R.string.win_hash_error
    ProgramIssue.DOWNLOAD -> R.string.win_download_error
    ProgramIssue.STORAGE -> R.string.win_storage_error
    ProgramIssue.UNAVAILABLE -> R.string.win_unavailable
    ProgramIssue.INCOMPATIBLE -> R.string.win_incompatible
    ProgramIssue.WINDOW -> R.string.win_window_error
    ProgramIssue.TIMEOUT -> R.string.win_timeout
    ProgramIssue.BUSY -> R.string.win_busy
    ProgramIssue.INSTALL_SOURCE -> R.string.gn_allow_source
}

@Composable
internal fun ProgramStatus(desktop: WindowsDesktop) {
    val busy = desktop.task
    val issue = desktop.problem
    val installed = desktop.justInstalled
    val text = when {
        busy != null -> tabletString(when (busy) {
            ProgramTask.INDEX -> R.string.win_scanning
            ProgramTask.DOWNLOAD -> R.string.win_downloading
            ProgramTask.INSTALL -> R.string.win_installing
            ProgramTask.REMOVE -> R.string.win_removing
            ProgramTask.OPEN -> R.string.win_opening
        })
        issue != null -> tabletString(issue.messageRes())
        installed != null -> tabletString(R.string.win_installed, installed.title)
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().background(TabletColors.surface, RoundedCornerShape(9.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProgramText(text, Modifier.weight(1f), color = if (issue != null) TabletColors.warning else TabletColors.stateEditing)
        if (busy == null) {
            if (issue == ProgramIssue.INSTALL_SOURCE && desktop.includesGameNative) {
                TabletButton(tabletString(R.string.app_settings)) { desktop.allowSource() }
            }
            if (installed != null && issue == null) {
                TabletButton(tabletString(R.string.win_open), TabletButtonStyle.PROMINENT) { desktop.open(installed) }
            }
            TabletButton(tabletString(R.string.win_done)) { desktop.clearMessage() }
        }
    }
}

/** 系统图标由验证过的后端提供，无需在平板下载，不加入可卸载的程序列表。 */
@Composable
internal fun homeShortcuts(desktop: WindowsDesktop): List<HomeTile> {
    val apps = desktop.installed
    val access = desktop.gameNativeAccess
    val enabled = desktop.task == null && !desktop.active
    return remember(desktop, apps, access, enabled) {
        homeShortcuts(apps, access, enabled, desktop::open, desktop::openSystemGameNative, desktop.includesGameNative)
    }
}

internal fun homeShortcuts(
    apps: List<WindowsProgram>,
    access: GameNativeAccess,
    enabled: Boolean,
    launch: (WindowsProgram) -> Unit,
    gameNative: (Boolean) -> Unit,
    bundled: Boolean = false,
): List<HomeTile> = buildList {
    if (bundled || access.available) {
        add(HomeTile("system/GameNative", "GameNative", AppGlyph.GameNative, enabled = enabled) {
            gameNative(access.spatial)
        })
    }
    apps.forEach { app ->
        add(HomeTile("win/${app.installation}", app.title, AppGlyph.Program(app.preset?.name), enabled = enabled) {
            launch(app)
        })
    }
}

/** 暂停舱内活动时只提供仍能操作的应用和退出功能。 */
@Composable
private fun WindowsShelf(desktop: WindowsDesktop) {
    val apps = desktop.installed
    val running = desktop.running
    val columns = TabletMetrics.homeGridColumns
    val perPage = columns * 2
    val lastPage = (apps.size - 1).coerceAtLeast(0) / perPage
    var page by remember(apps) { mutableStateOf(0) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            ProgramText(tabletString(R.string.win_apps) + "  ·  " + apps.size, Modifier.weight(1f), strong = true)
            if (lastPage > 0) {
                TabletButton(tabletString(R.string.win_prev), enabled = page > 0) { page-- }
                ProgramText("${page + 1} / ${lastPage + 1}")
                TabletButton(tabletString(R.string.win_next), enabled = page < lastPage) { page++ }
            }
        }
        apps.drop(page * perPage).take(perPage).chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TabletMetrics.iconCellGap)) {
                row.forEach { app ->
                    val active = running.any { it.program.id == app.id }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .background(if (active) TabletColors.stateEditing.copy(.16f) else Color.Transparent)
                            .clickable(enabled = desktop.task == null) { desktop.open(app) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ProgramGlyph(app.preset?.name)
                        ProgramText((if (active) "● " else "") + app.title,
                            color = if (active) TabletColors.stateEditing else TabletColors.textPrimary, lines = 1)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        ProgramStatus(desktop)
    }
}

/** The shell's existing route stays intact underneath this temporary running-apps view. */
@Composable
internal fun RunningDesktop(desktop: WindowsDesktop) {
    Column(
        Modifier.fillMaxSize().background(TabletColors.spaceInside).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (desktop.gameNativeActive) {
            ProgramText(tabletString(if (desktop.spatialActive) R.string.gn_psp else R.string.gn_title), strong = true)
            ProgramText(tabletString(if (desktop.spatialActive) R.string.gn_psp_away else R.string.gn_away), lines = 3)
            TabletButton(tabletString(R.string.gn_return)) { desktop.exitAll() }
            return@Column
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ProgramText(tabletString(R.string.win_active) + "  ·  " + desktop.running.size,
                    strong = true, color = TabletColors.stateEditing)
                ProgramText(tabletString(R.string.win_paused))
            }
            TabletButton(tabletString(R.string.win_exit), TabletButtonStyle.DESTRUCTIVE) { desktop.exitAll() }
        }
        WindowsShelf(desktop)
        Spacer(Modifier.weight(1f))
        ProgramText(tabletString(R.string.win_privacy))
    }
}
