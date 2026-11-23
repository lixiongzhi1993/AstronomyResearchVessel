package com.spacetraveler.tablet.ui

import androidx.annotation.StringRes
import com.spacetraveler.R

/**
 * 平板上**已安装的应用**。
 *
 * 这里是纯界面目录（只有名字），不放内容：
 * 图标图案由 [AppGlyph] 决定，打开后画什么由装配层 `tablet/TabletShell` 决定。
 *
 * 新增一个应用 = 这里加一条 + 装配层加一个分支。不要提前搭插件系统。
 *
 * ## 为什么同时有 [title] 与 [titleRes]
 *
 * [titleRes] 是**界面**用的名字（跟着玩家选的语言变，`values/` 中文、`values-en/` 英文）；
 * [title] 是**日志与调试读数**用的固定中文名（`TabletShellState.lastNavigation` 写它）。
 * 两者刻意分开：日志要能跨语言版本对照，不会因为切了英文就搜不到同一条记录。
 *
 * @param title 日志 / 调试读数里的固定中文名
 * @param titleRes 界面上的名字（图标下方与导航栏）
 */
enum class TabletAppId(val title: String, @StringRes val titleRes: Int) {

    /** 组合几何舷窗编辑器。 */
    PORTHOLE("舷窗", R.string.app_porthole),

    /** 驾驶台：六个自由度的手动操控 + 状态读数。 */
    FLIGHT("驾驶", R.string.app_flight),

    /** 导航：本系天体列表，点一行锁定（与 HUD 的锁定目标是同一份状态）。 */
    NAVIGATION("导航", R.string.app_navigation),

    /** 系统设置（齿轮）：星空画质等全局项。 */
    SETTINGS("设置", R.string.app_settings),
}

/**
 * 主屏上的应用顺序（按使用频率排：先开窗看，再开船，再定去哪，最后才是设置）。
 *
 * 设置放在**最后**：操作台布局里与真实平板的习惯一致（系统应用靠右），
 * 也避免误触把画质切到 8K 把模拟器拖死。
 */
val INSTALLED_TABLET_APPS: List<TabletAppId> =
    listOf(TabletAppId.PORTHOLE, TabletAppId.FLIGHT, TabletAppId.NAVIGATION, TabletAppId.SETTINGS)
