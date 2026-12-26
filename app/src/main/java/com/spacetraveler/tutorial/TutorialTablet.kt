package com.spacetraveler.tutorial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import com.spacetraveler.design.TabletMetrics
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
        if (cue == Cue.INTERFACE) {
            val context = LocalContext.current
            val monitor = remember(context) { DeviceStatusMonitor(context) }
            DisposableEffect(monitor) {
                monitor.start()
                onDispose { monitor.stop() }
            }
            TabletPanelDensity {
                Box(Modifier.fillMaxSize()) {
                    TabletHomeScreen(INSTALLED_TABLET_APPS, emptyMap(), {}, monitor.status.collectAsState().value)
                    // 复用正式网格的间距与列数，用第一格演示先注视、再掐捏、松开。
                    Canvas(Modifier.fillMaxSize()) {
                        val t = (scene.tutorial?.interfaceFrame ?: 0) % 96 * .05f
                        val margin = TabletMetrics.pagePadding.toPx()
                        val cols = TabletMetrics.homeGridColumns
                        val cell = (size.width - margin * 2 - (cols - 1) * TabletMetrics.iconCellGap.toPx()) / cols
                        val target = Offset(margin + cell / 2, 20f + TabletMetrics.statusBarHeight.toPx() +
                            TabletMetrics.iconSize.toPx() / 2)
                        val spot = target + (center - target) * (1f - (t / .72f).coerceAtMost(1f))
                        val pressed = t in .98f..3.98f
                        val color = if (pressed) Color(0xFF70ECB4) else Color(0xFFFFD16F)
                        drawCircle(color, if (pressed) 32f else 44f, spot, style = Stroke(5f))
                        drawCircle(color, 8f, spot)
                    }
                }
            }
        }
    }
}
