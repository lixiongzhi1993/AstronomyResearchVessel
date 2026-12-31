package com.spacetraveler.tablet

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.spacetraveler.R
import com.spacetraveler.browser.adapter.BrowserWindowOwner
import com.spacetraveler.design.TabletColors
import com.spacetraveler.platform.DeviceStatusMonitor
import com.spacetraveler.settings.localizedContext
import com.spacetraveler.navigation.navigationLockReadout
import com.spacetraveler.tablet.flight.FlightAppScreen
import com.spacetraveler.tablet.help.HelpAppScreen
import com.spacetraveler.tablet.navigation.NavigationAppScreen
import com.spacetraveler.musicbox.ui.MusicBoxAppScreen
import com.spacetraveler.musicbox.adapter.MusicBoxPanelAdapter
import com.spacetraveler.store.ui.StoreAppScreen
import com.spacetraveler.tablet.navigation.RoutePanelState
import com.spacetraveler.tablet.navigation.routeDraftRows
import com.spacetraveler.tablet.navigation.routeReadoutText
import com.spacetraveler.tablet.settings.SettingsAppScreen
import com.spacetraveler.tablet.ui.INSTALLED_TABLET_APPS
import com.spacetraveler.tablet.ui.LocalReadoutTexts
import com.spacetraveler.tablet.ui.readoutTextsOf
import com.spacetraveler.tablet.ui.TabletAppId
import com.spacetraveler.tablet.ui.TabletHomeScreen
import com.spacetraveler.window.pages.PortholeApp
import com.spacetraveler.window.pages.PortholeScanGate
import com.spacetraveler.windows.ui.RunningDesktop
import com.spacetraveler.windows.ui.ProgramStatus
import com.spacetraveler.windows.ui.homeShortcuts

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
    LaunchedEffect(shell.lastNavigation, route, page, editorState, host.roomScanStatus) {
        Log.i(
            TAG_TABLET_UI,
            "TABLET-UI: ${shell.lastNavigation ?: "初次组合"} | " +
                "route=$route page=${page.title} 扫描=${host.roomScanStatus.phase} " +
                "编辑状态=${if (editorState == null) "未建" else "已建"}" +
                (if (host.usingDemoRoom) " 演示房间" else ""),
        )
    }

    // 界面语言：把本地化后的 Context 灌进组合树，平板里所有 `tabletString(...)` 都读它。
    // 切换语言时这里重组一次，不需要重启进程（见 `settings/AppLanguageSettings.kt`）。
    // 只包界面，不包 DeviceStatusMonitor 的广播订阅 —— 那读的是平台数据，与文案无关。
    val localizedUiContext =
        remember(context, host.languageSettings.language) {
            context.localizedContext(host.languageSettings.language)
        }
    // 读数文案（航程 / 油门 / 跃迁状态 / 降落说明）与界面语言同一份来源：
    // 资源文案走 `localizedUiContext`，领域读数走 `ReadoutTexts`。两者必须在同一帧换掉，
    // 否则会出现"标签是英文、读数是中文"的混排。
    val readoutTexts =
        remember(host.languageSettings.language) {
            readoutTextsOf(host.languageSettings.language)
        }
    // 诊断：切换语言后打一行「解析出来的标题」。资源是否真的走了 `values-en/`，
    // 在 3D 贴图上看不清时（KB C20）这是唯一能读的证据。
    LaunchedEffect(host.languageSettings.language) {
        Log.i(
            TAG_TABLET_UI,
            "TABLET-UI: 界面语言=${host.languageSettings.language.logName} " +
                "设置页标题=${localizedUiContext.getString(R.string.settings_title)} " +
                "飞行页标题=${localizedUiContext.getString(R.string.flight_title)}",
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
        CompositionLocalProvider(
            LocalContext provides localizedUiContext,
            LocalReadoutTexts provides readoutTexts,
        ) {
            if (host.windows.showingDesktop) {
                RunningDesktop(host.windows)
            } else when (route) {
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
                            TabletAppId.MUSICBOX -> shell.openMusicBox()
                            TabletAppId.STORE -> {
                                host.windows.appsTab = false
                                shell.openStore()
                            }
                            TabletAppId.HELP -> shell.openHelp()
                            TabletAppId.SETTINGS -> shell.openSettings()
                            // 多媒体不在平板里换页：它在玩家前方展开一块系统显示屏，
                            // 平板界面保持主屏（用户回到平板还能再开一次，走 tag 复用）。
                            TabletAppId.MEDIA -> host.openMediaScreen()
                        }
                    },
                    deviceStatus = deviceStatus,
                    shortcuts = homeShortcuts(host.windows),
                    status = { ProgramStatus(host.windows) },
                )

            TabletRoute.PortholeApp ->
                if (editorState == null || (editorState.records.isEmpty() && host.roomScanStatus.offersRecovery)) {
                    // 扫描四态（缺口 #3）：扫描中只是等，失败态给「重新扫描 / 演示房间」两个出口。
                    // 状态本身是 Compose state，重试后随之重组，不需要面板自己轮询。
                    PortholeScanGate(
                        status = host.roomScanStatus,
                        onRetry = { host.retryRoomScan() },
                        onUseDemoRoom = { host.useDemoRoom() },
                        onExitToHome = { shell.goHome() },
                    )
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
                    landing = host.landingReadout,
                    // 实体摇杆模式：滚转模式下转向轮盘的左右轴变滚转（用户 2026-12-09 第 1 条）
                    stickMode = host.cockpitStickMode,
                    // 锁定全手动：按钮点下去只锁"船头朝向的候选"（会话里唯一一份候选）
                    onLockTarget = { host.lockFlightTarget() },
                    // 降落 / 起飞：判定在 `LandingSite` 与 `SurfaceApproach`，这里只把请求转给宿主
                    onRequestLanding = { host.requestLanding() },
                    onTakeoff = { host.requestTakeoff() },
                    onBack = { shell.back() },
                )

            TabletRoute.NavigationApp ->
                NavigationAppScreen(
                    bodies = host.navigationBodies,
                    lockedId = host.navigationLockedTarget?.id,
                    lockedReadout =
                        navigationLockReadout(
                            host.navigationLockedTarget,
                            host.navigationDockedTarget,
                            readoutTexts,
                        ),
                    systemLabel = host.navigationSystemLabel,
                    starMap = host.skySearch,
                    routePanel =
                        RoutePanelState(
                            rows = routeDraftRows(host.displayedRoute, host.routeRunInfo, readoutTexts),
                            readout = routeReadoutText(host.displayedRoute, host.routeRunInfo, readoutTexts),
                            notice = host.routeNotice,
                            running = host.routeRunInfo.running,
                            canAddWaypoint = host.canAddLockedRouteWaypoint(),
                            hasWaypoints = !host.displayedRoute.isEmpty,
                        ),
                    onAddRouteWaypoint = { host.addLockedRouteWaypoint() },
                    onAppendBody = { host.appendRouteWaypoint(it) },
                    onEditRouteWaypoint = { index, delta -> host.editRouteWaypoint(index, delta) },
                    onRemoveRouteWaypoint = { index -> host.removeRouteWaypoint(index) },
                    onClearRoute = { host.clearRouteDraft() },
                    onStartRoute = { host.startRouteFromDraft() },
                    onStopRoute = { host.stopRouteFromDraft() },
                    onLock = { target -> host.lockNavigationTarget(target) },
                    onClearLock = { host.clearNavigationTarget() },
                    onBack = { shell.back() },
                )

            TabletRoute.SettingsApp ->
                SettingsAppScreen(
                    calibration = host.roomCalibration,
                    birdName = host.birdNameSettings,
                    settings = host.skyQuality,
                    navSphere = host.navSphereSettings,
                    immersiveChart = host.immersiveChartSettings,
                    foveation = host.foveationSettings,
                    hudOrientation = host.hudOrientationSettings,
                    universeData = host.universeDataSettings,
                    textScale = host.textScaleSettings,
                    horizonRing = host.horizonRingSettings,
                    operationGuide = host.operationGuideSettings,
                    language = host.languageSettings,
                    grabCalibration = host.grabCalibration,
                    // 读的是 MusicBoxSettings 里的 Compose 状态：切完后本页自己就重组，
                    // 不需要额外的 uiVersion（那是给 3D / 面板轮询用的）。
                    musicBoxInstrument = host.musicBoxSystem?.instrument,
                    onSelectMusicBoxInstrument = { name -> host.musicBoxSystem?.setInstrument(name) },
                    onOpenHelp = { shell.openHelp() },
                    onBack = { shell.back() },
                )

            TabletRoute.StoreApp ->
                StoreAppScreen(
                    desktop = host.windows,
                    repository = host.storeHost.repository,
                    cardBodies = host.storeHost.cardBodies,
                    onTakeOut = { item, replacedId -> host.storeHost.takeOut(item, replacedId) },
                    onPutAway = { item -> host.storeHost.putAway(item) },
                    onUseConsumable = { item -> host.storeHost.useConsumable(item) },
                    onCollectBody = { key -> host.storeHost.collectBody(key) },
                    onBack = { shell.back() },
                )

            TabletRoute.HelpApp ->
                HelpAppScreen(
                    onBack = { shell.back() },
                    onOpenHtml = { pageId ->
                        // 与开场鸣谢共用本地网页入口。仅主动选择大屏时才启动浏览器。
                        BrowserWindowOwner.state.navigateTo(
                            "resource://android/assets/help/index.html#$pageId",
                            localizedUiContext.getString(R.string.help_title),
                        )
                        host.openMediaScreen()
                    },
                )

            TabletRoute.MusicBoxApp ->
                MusicBoxAppScreen(
                    // 面板契约在装配层现建：组合根只借 `musicBoxSystem` 句柄（import 预算见 HostBudgetRules）。
                    panel = remember(host) { host.musicBoxSystem?.let { MusicBoxPanelAdapter(context, it) } },
                    onBack = { shell.back() },
                )
            }
        }
    }
}

private const val TAG_TABLET_UI = "SpaceTraveler"


