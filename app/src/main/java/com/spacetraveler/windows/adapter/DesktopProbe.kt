package com.spacetraveler.windows.adapter

import android.content.Context
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.platform.DiagnosticsGate
import com.spacetraveler.windows.windowsPresets
import java.io.File

/** Lab actions use the regular store and system window APIs. No arbitrary file, URL, or guest code input. */
internal fun desktopProbe(
    context: Context,
    desktop: WindowsDesktop,
    nav: SpatialNavigator?,
    argument: String?,
    shop: () -> Unit,
): String {
    if (!DiagnosticsGate.isEnabled(context)) return "unavailable"
    val words = argument.orEmpty().lowercase().split(" ")
    val action = words.first()
    val key = words.getOrNull(1)
    val preset = windowsPresets.find { it.name.lowercase() == key }
    val id = preset?.programHash ?: if (key == "counter") COUNTER_ID else null
    val program = desktop.installed.find { it.id == id }
    val window = desktop.running.find { it.program.id == id }
    when (action) {
        "shop", "browse" -> {
            desktop.clearMessage()
            desktop.appsTab = true
            desktop.browsing = action == "browse"
            shop()
        }
        "offline", "download" -> desktop.install(preset ?: return "unknown preset", action == "offline")
        "import" -> {
            val roots = deviceImportRoots(context)
            val inbox = roots.inbox ?: return "no inbox"
            desktop.importFile(roots.index, File(inbox, "counter.exe"))
        }
        "open" -> desktop.open(program ?: return "not installed")
        "remove" -> desktop.remove(program ?: return "not installed")
        "exit" -> desktop.exitAll()
        "close" -> nav?.closeWindowContainer(DesktopWindows.ID, window?.token ?: return "not running")
        "minimize" -> desktop.minimize(window?.token ?: return "not running")
        "restore" -> desktop.restoreMinimized(window?.token ?: return "not running")
        // T-TEST Simulation of a delivered MENU down uses the same tracking and timing checks.
        "menu" -> desktop.menuPressed(android.os.SystemClock.uptimeMillis())
        "pad" -> return "WIN " + desktop.padStatus()
        "status" -> Unit
        else -> return "store windows status|shop|browse|download|offline|import|open|close|minimize|restore|remove|exit"
    }
    return "WIN task=${desktop.task} error=${desktop.problem} active=${desktop.active} " +
        "installed=${desktop.installed.joinToString { it.id.take(8) }} " +
        "running=${desktop.running.joinToString { it.program.id.take(8) }} minimized=${desktop.minimizedCount}"
}

private const val COUNTER_ID = "dce6e863f58deee0dff74f41151fa107aca71ef8520461426d4540128cf0eec4"
