package com.spacetraveler.cockpit.adapter

import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.spacetraveler.cockpit.ConsolePanelActions
import com.spacetraveler.cockpit.ConsolePanelSpec
import com.spacetraveler.cockpit.ConsoleScreenPanel

/**
 * 中央仪表台中间屏在平台上的面板 key：`attachments.entity(key)` 用它认领实体。
 *
 * 与设置平板（`SETTINGS_TABLET_KEY`）同一套机制，但挂在**仪表台根的子实体**下
 * （见 `CockpitConsoleScreenRig`），不是挂在玩家右前方。
 */
const val CONSOLE_SCREEN_PANEL_KEY: String = "CockpitConsoleScreenPanel"

/**
 * 在 `attachments` 作用域里登记中间屏面板。
 *
 * 每帧重组都调一次是**正确行为**（平台按 key 覆盖旧面板），不要加"只登记一次"的保护。
 * 内容 lambda 只订阅 [ConsolePanelActions.consolePanelPage]：重新登记不重跑 lambda
 * （KB 06 §7.3），所以动态数据必须走 Compose 状态。
 *
 * 尺寸是 [ConsolePanelSpec.WIDTH_DP] × [ConsolePanelSpec.HEIGHT_DP]（2 倍超采样，
 * 由承载实体缩回真实世界尺寸）。
 *
 * @param actions 面板与宿主之间的契约（页面状态 + 点击回传）
 */
fun AttachmentPanelBuilder.registerConsoleScreenPanel(actions: ConsolePanelActions) {
    AttachmentPanel(
        CONSOLE_SCREEN_PANEL_KEY,
        IntSize(ConsolePanelSpec.WIDTH_DP, ConsolePanelSpec.HEIGHT_DP),
        AttachmentPanelComponent.Alignment.CENTER,
    ) {
        ConsoleScreenPanel(actions)
    }
}
