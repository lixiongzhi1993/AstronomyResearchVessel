package com.spacetraveler.tutorial

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.spacetraveler.cockpit.ConsoleAutopilotPage
import com.spacetraveler.cockpit.ConsoleDriveStatus
import com.spacetraveler.cockpit.ConsoleInfoPage
import com.spacetraveler.cockpit.ConsoleNavigationPage
import com.spacetraveler.cockpit.ConsolePanelActions
import com.spacetraveler.cockpit.ConsolePanelSpec
import com.spacetraveler.cockpit.ConsoleScreenPage
import com.spacetraveler.cockpit.ConsoleScreenPanel
import com.spacetraveler.cockpit.ConsoleSurfaceAction
import com.spacetraveler.cockpit.ConsoleSurfaceButton
import com.spacetraveler.content.LaunchScene

internal const val TUTORIAL_CONSOLE = "TutorialConsoleScreen"

/** 复用座舱仪表台。预览没有飞行会话，也没有指向真实起降、航线或导航的回调。 */
private object ConsolePreview : ConsolePanelActions {
    override val consolePanelPage = mutableStateOf<ConsoleScreenPage?>(ConsoleScreenPage(
        info = ConsoleInfoPage("新手教程", "—", "—", "中央仪表台",
            listOf("查看飞船状态", "定位天体", "管理航线"), ConsoleDriveStatus.MANUAL),
        navigation = ConsoleNavigationPage("—", "—", emptyList(), null, null),
        autopilot = ConsoleAutopilotPage(emptyList(), 0, false, null, false, false),
        surfaceButton = ConsoleSurfaceButton(ConsoleSurfaceAction.LAND, enabled = false, guide = false),
    ))

    override fun onConsolePanelTap(u: Float, v: Float) = Unit
}

internal fun AttachmentPanelBuilder.registerTutorialConsole(scene: LaunchScene) {
    AttachmentPanel(TUTORIAL_CONSOLE, IntSize(ConsolePanelSpec.WIDTH_DP, ConsolePanelSpec.HEIGHT_DP),
        AttachmentPanelComponent.Alignment.CENTER) {
        val cue = if (scene.teaching) scene.tutorial?.panel?.cue else null
        if (cue == Cue.CONSOLE || cue == Cue.FINISH) ConsoleScreenPanel(ConsolePreview)
    }
}
