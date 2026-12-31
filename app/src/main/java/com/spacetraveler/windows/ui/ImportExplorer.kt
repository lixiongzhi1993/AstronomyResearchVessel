package com.spacetraveler.windows.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.spacetraveler.R
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.tablet.ui.tabletString
import com.spacetraveler.windows.ExeEntry
import com.spacetraveler.windows.adapter.ImportRoots
import com.spacetraveler.windows.adapter.WindowsDesktop
import com.spacetraveler.windows.adapter.deviceImportRoots
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Custom, single-folder index. No chooser intents, arbitrary URI handlers or recursive storage scan. */
@Composable
internal fun ImportExplorer(desktop: WindowsDesktop, done: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var refresh by remember { mutableStateOf(0) }
    var stack by remember { mutableStateOf(emptyList<File>()) }
    var selected by remember { mutableStateOf<File?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var roots by remember(refresh) { mutableStateOf<ImportRoots?>(null) }
    val current = stack.lastOrNull()
    var entries by remember(refresh, current) { mutableStateOf<List<ExeEntry>?>(null) }
    var denied by remember(refresh, current) { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh) {
        roots = withContext(Dispatchers.IO) { runCatching { deviceImportRoots(context) }.getOrNull() }
        if (roots == null) denied = true
    }
    val source = roots
    LaunchedEffect(current, source) {
        if (source == null) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            runCatching {
                if (current == null) source.index.roots.map { ExeEntry(it, true) }
                else source.index.children(current)
            }
        }
        entries = result.getOrNull()
        denied = result.isFailure
    }
    val installed = desktop.justInstalled
    LaunchedEffect(installed) { if (installed != null) done() }
    val available = desktop.task == null
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (current != null) {
            TabletButton(tabletString(R.string.win_up), enabled = available) {
                selected = null
                stack = stack.dropLast(1)
            }
        }
        ProgramText(current?.path ?: tabletString(R.string.win_shared), Modifier.weight(1f), strong = true)
        TabletButton(tabletString(R.string.win_refresh), enabled = available) {
            selected = null
            refresh++
        }
    }
    if (current == null && source != null && !source.sharedAccess) {
        ProgramCard {
            ProgramText(tabletString(if (unavailable) R.string.win_grant_error else R.string.win_allow_info),
                Modifier.weight(1f), lines = 3)
            TabletButton(tabletString(R.string.win_allow)) {
                // Explicit settings action only. Neither installation nor browsing the inbox needs this grant.
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                unavailable = runCatching { context.startActivity(intent) }.isFailure
            }
        }
    }
    val file = selected
    val list = entries
    when {
        file != null && source != null -> ProgramCard {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ProgramText(file.path, strong = true, lines = 4)
                ProgramText(tabletString(R.string.win_trust), lines = 3)
            }
            TabletButton(tabletString(R.string.win_cancel), enabled = available) { selected = null }
            TabletButton(tabletString(R.string.win_install), TabletButtonStyle.PROMINENT, enabled = available) {
                desktop.importFile(source.index, file)
            }
        }
        denied -> ProgramText(tabletString(R.string.win_access_error), color = TabletColors.warning)
        list == null -> ProgramText(tabletString(R.string.win_scanning))
        list.isEmpty() -> ProgramText(tabletString(R.string.win_empty))
        else -> key(current) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                items(list, key = { it.file.path }) { entry ->
                    val isRoot = current == null
                    val item = entry.file
                    val label = if (!isRoot) item.name else tabletString(when {
                        item == source?.inbox -> R.string.win_inbox
                        item.name == "Download" -> R.string.win_downloads
                        item.name == "Windows" -> R.string.win_own
                        else -> R.string.win_shared
                    })
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(TabletColors.surface)
                            .clickable(enabled = available) {
                                desktop.clearMessage()
                                if (entry.folder) stack = stack + item else selected = item
                            }.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ProgramText(if (entry.folder) tabletString(R.string.win_folder) else "EXE",
                            color = if (entry.folder) TabletColors.stateConfirmed else TabletColors.stateEditing)
                        Column(Modifier.weight(1f)) {
                            ProgramText(label, strong = true, lines = 3)
                            if (isRoot) ProgramText(item.path)
                        }
                        ProgramText("›", strong = true)
                    }
                }
            }
        }
    }
}
