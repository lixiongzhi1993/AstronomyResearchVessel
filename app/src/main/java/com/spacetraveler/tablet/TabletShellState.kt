package com.spacetraveler.tablet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.tablet.ui.TabletAppId
import com.spacetraveler.window.pages.PortholePage

/** 平板当前的层级：主屏，或某个应用内。 */
sealed interface TabletRoute {

    /** 主屏（应用图标网格）。 */
    data object Home : TabletRoute

    /** 已打开舷窗应用。 */
    data object PortholeApp : TabletRoute

    /** 已打开**系统设置**（齿轮图标）。 */
    data object SettingsApp : TabletRoute

    /** 已打开**驾驶台**（飞船操控）。 */
    data object FlightApp : TabletRoute

    /** 已打开**导航**（本系天体列表，点一行锁定）。 */
    data object NavigationApp : TabletRoute

    /**
     * 已打开**音乐盒**（天体收藏 / 唱片编辑）。
     *
     * 与多媒体浏览器不同：音乐盒是平板里的一页界面（不是系统窗口），
     * 所以它有独立 route，返回直接回主屏。
     */
    data object MusicBoxApp : TabletRoute

    /**
     * 已打开**商城**（珍藏品 / 消耗品）。
     *
     * 与天体唱片一样是平板里的一页；返回直接回主屏。
     */
    data object StoreApp : TabletRoute

    /**
     * 已打开**操作说明**（从设置页进入，不是主屏图标）。
     *
     * 它单独一层而不是设置页里的滚动段：说明要"按载体找"，需要整页读；
     * 返回时退回设置页（见 [TabletShellState.back]）。
     */
    data object HelpApp : TabletRoute
}

/**
 * 平板外壳的**导航状态**：谁是唯一写者？
 *
 * 这里就是唯一写者。渲染侧只读 `route` / `portholePage` 并据此选页面。
 *
 * ## 为什么放在宿主对象里，而不是 Compose 的 `remember`
 *
 * `AttachmentPanel` 的登记方式决定了平台可能重建面板内容（知识库 §7.3：按 key 覆盖旧面板）。
 * 导航状态若放在 `remember` 里，面板一重建就跳回主屏 —— 玩家正在编辑的页面会莫名消失。
 * 放在宿主里，生命周期与场景一致。
 *
 * ## 为什么不在这里打日志
 *
 * 这个类要能被 JVM 单测直接驱动（`android.util.Log` 在单测里是空桩，一调就抛）。
 * 所以只记录 [lastNavigation] 文字，由 UI 层统一写日志。
 */
class TabletShellState(private val onExitPorthole: () -> Unit = {}) {

    /** 当前层级。 */
    private var activeRoute: TabletRoute by mutableStateOf(TabletRoute.Home)
    var route: TabletRoute
        get() = activeRoute
        private set(value) {
            if (activeRoute == TabletRoute.PortholeApp && value != activeRoute) onExitPorthole()
            activeRoute = value
        }

    /** 舷窗应用内的页面；[route] 不是 [TabletRoute.PortholeApp] 时无意义。 */
    var portholePage: PortholePage by mutableStateOf(PortholePage.OVERVIEW)
        private set

    /**
     * 最近一次导航动作的一句话说明（给日志与单测用，不显示在界面上）。
     *
     * 例：`打开应用 舷窗`、`舷窗页 -> 边框样式`、`返回 主屏`。
     */
    var lastNavigation: String? by mutableStateOf(null)
        private set

    /** 打开舷窗应用（从主屏图标进入），并回到它的概览页。 */
    fun openPorthole() {
        route = TabletRoute.PortholeApp
        portholePage = PortholePage.OVERVIEW
        lastNavigation = "打开应用 ${TabletAppId.PORTHOLE.title}"
    }

    /** 打开系统设置（齿轮图标）。 */
    fun openSettings() {
        route = TabletRoute.SettingsApp
        lastNavigation = "打开应用 ${TabletAppId.SETTINGS.title}"
    }

    /** 打开驾驶台。 */
    fun openFlight() {
        route = TabletRoute.FlightApp
        lastNavigation = "打开应用 ${TabletAppId.FLIGHT.title}"
    }

    /** 打开导航（本系天体列表）。 */
    fun openNavigation() {
        route = TabletRoute.NavigationApp
        lastNavigation = "打开应用 ${TabletAppId.NAVIGATION.title}"
    }

    /** 打开音乐盒（天体收藏 / 唱片编辑）。 */
    fun openMusicBox() {
        route = TabletRoute.MusicBoxApp
        lastNavigation = "打开应用 ${TabletAppId.MUSICBOX.title}"
    }

    /** 打开商城（珍藏品 / 消耗品）。 */
    fun openStore() {
        route = TabletRoute.StoreApp
        lastNavigation = "打开应用 ${TabletAppId.STORE.title}"
    }

    /**
     * 打开「操作说明」。
     *
     * 入口只在设置页里（主屏没有它的图标），所以这里不校验来源 ——
     * 调试通道 `tablet help` 也要能直达，否则模拟器上验不了这一页。
     */
    fun openHelp() {
        route = TabletRoute.HelpApp
        lastNavigation = "打开 操作说明"
    }

    /** 回到主屏（应用内任意位置直接退到主屏）。 */
    fun goHome() {
        if (route == TabletRoute.Home) {
            lastNavigation = "返回 主屏（已在主屏）"
            return
        }
        route = TabletRoute.Home
        lastNavigation = "返回 主屏"
    }

    /** 切到舷窗应用的某一页（只在应用内有效，防止主屏上误触发切页）。 */
    fun showPortholePage(page: PortholePage) {
        if (route != TabletRoute.PortholeApp) {
            lastNavigation = "忽略：未打开舷窗应用时不能切页（${page.title}）"
            return
        }
        if (portholePage == page) return
        portholePage = page
        lastNavigation = "舷窗页 -> ${page.title}"
    }

    /**
     * 返回上一级：应用子页 → 概览 → 主屏；操作说明 → 设置页。
     *
     * 设置 / 驾驶台 / 导航只有一个页面，所以它们**直接**退到主屏。
     *
     * @return 真的退了一级时 true；已在主屏返回 false（调用方据此决定要不要做别的，
     *   例如交给平台关闭窗口）
     */
    fun back(): Boolean =
        when {
            route == TabletRoute.Home -> {
                lastNavigation = "返回 主屏（已在主屏，不再退）"
                false
            }
            route == TabletRoute.PortholeApp && portholePage != PortholePage.OVERVIEW -> {
                val from = portholePage
                portholePage = PortholePage.OVERVIEW
                lastNavigation = "返回 概览（从 ${from.title}）"
                true
            }
            route == TabletRoute.HelpApp -> {
                // 操作说明是从设置页进去的，返回也应回到设置页 —— 退到主屏会让玩家
                // 以为"看说明时设置被丢了"（设置本身在共享偏好里，并不会丢）。
                route = TabletRoute.SettingsApp
                lastNavigation = "返回 设置（从 操作说明）"
                true
            }
            else -> {
                route = TabletRoute.Home
                lastNavigation = "返回 主屏"
                true
            }
        }
}
