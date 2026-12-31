package com.spacetraveler.windows.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.companion.adapter.AstronomyWindow
import com.spacetraveler.hud.HudWindowList
import com.spacetraveler.hud.HudInventoryPage
import com.spacetraveler.hud.HudPanelContent
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.platform.RoomWorldRoot
import com.spacetraveler.settings.AppLanguage
import com.spacetraveler.windows.ProgramException
import com.spacetraveler.windows.ProgramIssue
import com.spacetraveler.windows.VisibilitySnapshot

/**
 * Keep the live FlightSession and scene graph in memory while the stage bypasses simulation.
 * Disable roots (including offscreen cameras and sky), not individual materials or texture quality.
 * RoomWorldRoot is a coordinate transform shared with the tablet, so gate its children separately.
 */
internal class CabinStandby {
    private val snapshot = VisibilitySnapshot<Entity>({ it.enabled }, { item, show -> item.enabled = show }, { it.valid })
    private var content: SpatialViewContent? = null
    private var keep: () -> Set<Entity> = { emptySet() }
    private var nextCheck = 0L
    private var minimized = emptyList<Pair<String, String>>()

    fun pause(
        scene: SpatialViewContent?,
        navigator: SpatialNavigator?,
        retained: () -> Set<Entity>,
    ) {
        content = scene ?: throw ProgramException(ProgramIssue.UNAVAILABLE)
        keep = retained
        try {
            suppressLateArrivals()
            minimized = listOf(
                MediaPanelSpec.WINDOW_ID to MediaPanelSpec.WINDOW_TAG,
                AstronomyWindow.ID to AstronomyWindow.TAG,
            ).filter { (id, tag) -> runCatching { navigator?.minimizeWindowContainer(id, tag) == true }.getOrDefault(false) }
            Log.i(TAG, "WINDOWS: standby hidden=${snapshot.hiddenCount} minimized=${minimized.size}")
        } catch (error: Exception) {
            resume(navigator)
            throw error
        }
    }

    fun suppressLateArrivals() {
        val scene = content ?: return
        val now = System.nanoTime()
        if (now < nextCheck) return
        nextCheck = now + 250_000_000L
        val room = RoomWorldRoot.of(scene)?.entity
        val retained = keep()
        for (item in scene.entities) if (item != room && item !in retained) snapshot.suppress(item)
        if (room != null && room.valid) {
            for (item in room.getChildren()) if (item !in retained) snapshot.suppress(item)
        }
    }

    fun resume(navigator: SpatialNavigator?) {
        if (content == null) return
        val count = snapshot.hiddenCount
        snapshot.restore { Log.w(TAG, "WINDOWS: entity restore failed", it) }
        minimized.forEach { (id, tag) -> runCatching { navigator?.restoreWindowContainer(id, tag) } }
        minimized = emptyList()
        keep = { emptySet() }
        content = null
        nextCheck = 0L
        Log.i(TAG, "WINDOWS: resumed roots=$count")
    }

    private companion object { const val TAG = "SpaceTraveler" }
}

internal fun windowsExitPage(language: AppLanguage, minimized: HudWindowList = HudWindowList()): HudPanelContent {
    val english = language == AppLanguage.EN
    return HudPanelContent(HudPanelSlot.HUD_4, HudInventoryPage(
        title = if (english) "hud-4 · Windows apps" else "hud-4 · Windows 应用",
        contextLabel = "Windows", entries = emptyList(), minimized = minimized,
        exitWindowsLabel = if (english) "Exit Windows apps" else "退出windows应用",
    ))
}
