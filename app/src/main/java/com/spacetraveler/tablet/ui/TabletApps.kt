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

    /**
     * 多媒体浏览器：点开后**在玩家前方展开系统显示屏**（`WindowContainer`），
     * 不是平板里的一页界面 —— 所以它不产生 [TabletRoute]，由装配层直接调
     * `PortholeEditorHost.openMediaScreen()`（见 `tablet/TabletShell` 的 `onOpenApp`）。
     *
     * 名字带"浏览器"（2026-12-07 用户要求）：它已经不是"放片子"的多媒体播放器，
     * 而是带网页导航与流媒体播放的浏览器；标签写"多媒体"会让玩家以为是相册。
     */
    MEDIA("多媒体浏览器", R.string.app_media),

    /**
     * 商城：珍藏品与消耗品的购买 / 取出 / 使用（需求 2026-12-11）。
     *
     * 它是平板里的一页（不开系统窗口），返回直接回主屏。
     * 商品目录在 `store/StoreCatalog`，持有状态在 `store/StoreState`，本应用只负责界面。
     */
    STORE("商城", R.string.app_store),

    /**
     * 天体音乐盒：收藏天体 → 挑本机音乐 → 生成唱片 → 放上唱片机。
     *
     * 入口与其它应用一样是平板里的一页（不是系统窗口）；功能整体由
     * `MusicBoxFeature.ENABLED` 控制，关闭时装配层给的 `musicBox` 为 `null`，
     * 主屏这一格会点出"功能未启用"的提示而不是空页面。
     */
    MUSICBOX("音乐盒", R.string.app_musicbox),

    /** 离线手册与组件手势速查。 */
    HELP("帮助", R.string.app_help),
}

/**
 * 主屏上的应用顺序（按使用频率排：先开窗看，再开船，再定去哪，最后才是设置）。
 *
 * 设置放在**最后**：操作台布局里与真实平板的习惯一致（系统应用靠右），
 * 也避免误触把画质切到 8K 把模拟器拖死。
 */
val INSTALLED_TABLET_APPS: List<TabletAppId> =
    listOf(
        TabletAppId.PORTHOLE,
        TabletAppId.FLIGHT,
        TabletAppId.NAVIGATION,
        // 多媒体排在小工具之后、设置之前：它是"看片子"的休闲入口，不是驾驶链路的一部分。
        TabletAppId.MEDIA,
        // 商城与唱片并排：两者都是"买 / 做藏品"的休闲入口
        TabletAppId.STORE,
        // 音乐盒排在设置之前：它是休闲 + 收藏入口，与多媒体同一档
        TabletAppId.MUSICBOX,
        TabletAppId.HELP,
        TabletAppId.SETTINGS,
    )
