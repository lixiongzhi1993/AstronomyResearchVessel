package com.spacetraveler.tutorial

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.spacetraveler.content.LaunchScene
import com.spacetraveler.platform.DeviceStatusMonitor
import com.spacetraveler.tablet.SETTINGS_TABLET_HEIGHT_DP
import com.spacetraveler.tablet.SETTINGS_TABLET_WIDTH_DP
import com.spacetraveler.tablet.TabletPanelDensity
import com.spacetraveler.tablet.ui.INSTALLED_TABLET_APPS
import com.spacetraveler.tablet.ui.TabletHomeScreen

internal const val TUTORIAL_TABLET = "TutorialTabletHome"

/** 共用正式平板主屏与设备数据。只读预览不改变正式平板的导航栈。 */
internal fun AttachmentPanelBuilder.registerTutorialTablet(scene: LaunchScene) {
    AttachmentPanel(TUTORIAL_TABLET, IntSize(SETTINGS_TABLET_WIDTH_DP, SETTINGS_TABLET_HEIGHT_DP),
        AttachmentPanelComponent.Alignment.CENTER) {
        val cue = if (scene.teaching) scene.tutorial?.panel?.cue else null
        if (cue == Cue.TABLET || cue == Cue.FINISH) {
            val context = LocalContext.current
            val monitor = remember(context) { DeviceStatusMonitor(context) }
            DisposableEffect(monitor) {
                monitor.start()
                onDispose { monitor.stop() }
            }
            TabletPanelDensity {
                TabletHomeScreen(INSTALLED_TABLET_APPS, emptyMap(), {}, monitor.status.collectAsState().value)
            }
        }
    }
}
