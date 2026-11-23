package com.spacetraveler.starmap.adapter

import android.util.Log
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder

/**
 * 星图控制面板在平台上的 key：`attachments.entity(key)` 用它认领实体。
 *
 * 注意"面板内容"与"实体"是两样东西：内容由 [registerStarMapPanel] 登记，
 * 实体要再由 `StarMapSandboxHost.bindPanel` 挂到一块能渲染的背板下才画得出来。
 */
const val STAR_MAP_PANEL_KEY = "StarMapControlPanel"

/** 面板逻辑宽（dp）。380 dp 按平台 dp→米 换算约 0.30 m：手臂长度内一眼读全。 */
const val STAR_MAP_PANEL_WIDTH_DP = 380

/** 面板逻辑高（dp）。 */
const val STAR_MAP_PANEL_HEIGHT_DP = 280

/**
 * 在 `attachments` 作用域里登记桌侧星图控制面板。
 *
 * 每次重组都登记一次是**正确行为**：平台按 key 覆盖旧面板；加"只登记一次"的保护
 * 反而会让面板在 1 s 后被销毁且不再重建（`SettingsTablet` 类注释里有实测）。
 *
 * ## 语言为什么走 host 的状态，而不是 `CompositionLocal`
 *
 * 这块面板**不在平板 Compose 树里**（平台单独组合），拿不到 `TabletShell` 注入的
 * `LocalContext` / `LocalReadoutTexts`。2026-11-24 实测：切语言后重新登记面板
 * **不会**让已经组合好的内容重新执行登记的 lambda（日志里没有第二次组合记录），
 * 所以"重新注入一个新的 `CompositionLocal`"这条路过不去。
 *
 * 改成：组合根（`PortholeEditorHost.registerPanel`）每次重组把
 * `StarMapSandboxHost.panelTexts` 写成当前语言；面板在自己的组合里**读这个 state**。
 * 状态一变，活着的组合就会重组 —— 与登记 lambda 是否被替换无关。
 *
 * @param host 星图组合根（状态与动作都在它那儿，语言也在它那儿）
 */
fun AttachmentPanelBuilder.registerStarMapPanel(host: StarMapSandboxHost) {
    AttachmentPanel(
        STAR_MAP_PANEL_KEY,
        IntSize(STAR_MAP_PANEL_WIDTH_DP, STAR_MAP_PANEL_HEIGHT_DP),
        AttachmentPanelComponent.Alignment.CENTER,
    ) {
        // 只在语言真的变了时打一行：这是"语言传进面板了"的唯一可 grep 证据
        LaunchedEffect(host.panelTexts) {
            Log.i(TAG_STAR_MAP_PANEL, "STARMAP: 控制面板文案 -> ${host.panelTexts.language}")
        }
        StarMapTabletPanel(host)
    }
}

private const val TAG_STAR_MAP_PANEL = "SpaceTraveler"
