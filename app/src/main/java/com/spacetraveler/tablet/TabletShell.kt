package com.spacetraveler.tablet

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.spacetraveler.design.TabletColors
import com.spacetraveler.platform.DeviceStatusMonitor
import com.spacetraveler.navigation.navigationLockReadout
import com.spacetraveler.tablet.flight.FlightAppScreen
import com.spacetraveler.tablet.navigation.NavigationAppScreen
import com.spacetraveler.tablet.settings.SettingsAppScreen
import com.spacetraveler.tablet.ui.INSTALLED_TABLET_APPS
import com.spacetraveler.tablet.ui.TabletAppId
import com.spacetraveler.tablet.ui.TabletHomeScreen
import com.spacetraveler.window.pages.PortholeApp
import com.spacetraveler.window.pages.PortholeAppLoading

/**
 * 平板的**界面装配层**：主屏 ⇄ 舷窗应用。
 *
 * ## 为什么单独一层
 *
 * - `tablet/ui` 是**通用件**（图标、分组卡片、导航栏、主屏），不认识任何具体应用；
 * - `window/pages` 是**舷窗应用自己的页面**，不认识"平板装了几个应用"；
 * - 这一层同时认识两边，负责"点哪个图标打开哪段界面"。加第二个应用时只改这里。
 *
 * 依赖方向因此是单向的：`tablet` → `tablet/ui`、`tablet` → `window/pages`。
 *
 * ## 状态从哪来
 *
 * 导航状态（`host.shell`）与编辑器状态（`host.state`）都挂在宿主对象上，
 * 不在 `remember` 里 —— 面板被平台重建时导航位置不能丢（见 [TabletShellState] 的注释）。
 *
 * @param host 舷窗编辑系统组合根（持有导航状态与编辑器状态）
 */
@Composable
fun TabletShell(host: PortholeEditorHost) {
    val shell = host.shell
    val editorState = host.state
    val route = shell.route
    val page = shell.portholePage

    // 设备状态（电量 / WiFi）由平台适配层订阅：面板只负责画。
    // 放在这里而不是主屏里：切到应用页时主屏离开组合，订阅不该跟着断，
    // 否则每次回主屏都要重新等一次广播（电量是粘性广播还行，WiFi 回调要重新注册）。
    val context = LocalContext.current
    val deviceStatusMonitor = remember(context) { DeviceStatusMonitor(context) }
    val deviceStatus by deviceStatusMonitor.status.collectAsState()
    DisposableEffect(deviceStatusMonitor) {
        deviceStatusMonitor.start()
        onDispose { deviceStatusMonitor.stop() }
    }

    // 导航是面板上最容易被误判的一环（点了到底有没有反应？）。
    // 每次导航变化打一条日志，配合 `adb logcat -s SpaceTraveler` 就能判读点击是否生效。
    LaunchedEffect(shell.lastNavigation, route, page, editorState) {
        Log.i(
            TAG_TABLET_UI,
            "TABLET-UI: ${shell.lastNavigation ?: "初次组合"} | " +
                "route=$route page=${page.title} 编辑状态=${if (editorState == null) "扫描中" else "就绪"}",
        )
    }

    Box(
        // 指针探针挂在**面板最外层的根**上：它收得到事件而内层控件收不到，说明问题在我们自己的
        // 布局 / 命中区；它连按下都收不到，说明事件根本没进 Compose（平台层，见 KB C13）。
        modifier =
            Modifier.fillMaxSize()
                .background(TabletColors.appBackground)
                .pointerProbe("面板根"),
    ) {
        when (route) {
            TabletRoute.Home ->
                TabletHomeScreen(
                    apps = INSTALLED_TABLET_APPS,
                    appBadges =
                        if (editorState != null && editorState.records.isNotEmpty()) {
                            mapOf(TabletAppId.PORTHOLE to editorState.records.size.toString())
                        } else {
                            emptyMap()
                        },
                    onOpenApp = { app ->
                        when (app) {
                            TabletAppId.PORTHOLE -> shell.openPorthole()
                            TabletAppId.FLIGHT -> shell.openFlight()
                            TabletAppId.NAVIGATION -> shell.openNavigation()
                            TabletAppId.SETTINGS -> shell.openSettings()
                        }
                    },
                    deviceStatus = deviceStatus,
                )

            TabletRoute.PortholeApp ->
                if (editorState == null) {
                    PortholeAppLoading(onExitToHome = { shell.goHome() })
                } else {
                    PortholeApp(
                        state = editorState,
                        page = page,
                        onNavigate = { shell.showPortholePage(it) },
                        onBack = { shell.back() },
                        onExitToHome = { shell.goHome() },
                    )
                }

            TabletRoute.FlightApp ->
                FlightAppScreen(
                    control = host.flight,
                    telemetry = host.telemetry,
                    // 锁定全手动：按钮点下去只锁"船头朝向的候选"（会话里唯一一份候选）
                    onLockTarget = { host.lockFlightTarget() },
                    onBack = { shell.back() },
                )

            TabletRoute.NavigationApp ->
                NavigationAppScreen(
                    bodies = host.navigationBodies,
                    lockedId = host.navigationLockedTarget?.id,
                    lockedReadout = navigationLockReadout(host.navigationLockedTarget),
                    systemLabel = host.navigationSystemLabel,
                    onLock = { target -> host.lockNavigationTarget(target) },
                    onClearLock = { host.clearNavigationTarget() },
                    onBack = { shell.back() },
                )

            TabletRoute.SettingsApp ->
                SettingsAppScreen(
                    settings = host.skyQuality,
                    navSphere = host.navSphereSettings,
                    foveation = host.foveationSettings,
                    onBack = { shell.back() },
                )
        }
    }
}

private const val TAG_TABLET_UI = "SpaceTraveler"
