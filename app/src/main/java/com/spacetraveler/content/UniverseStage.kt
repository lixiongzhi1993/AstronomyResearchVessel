package com.spacetraveler.content

import com.spacetraveler.platform.RoomWorldRoot
import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import com.spacetraveler.tutorial.TUTORIAL_TABLET
import com.spacetraveler.tutorial.TUTORIAL_CONSOLE

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcherOwner
import com.spacetraveler.platform.findActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.window.render.WindowMeshTransfer
import com.pico.spatial.core.ecs.resource.PrimitiveSphereTopology
import com.pico.spatial.core.ecs.resource.SphereOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.media.adapter.MediaStageTransition
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.detectSpatialPointerEvent
import com.pico.spatial.ui.platform.LocalStageImmersionManager
import com.spacetraveler.browser.adapter.BrowserEngineHost
import com.spacetraveler.cockpit.adapter.CONSOLE_SCREEN_PANEL_KEY
import com.spacetraveler.interaction.adapter.spatialHoverInput
import com.spacetraveler.interaction.adapter.spatialTapInput
import com.spacetraveler.debug.DEBUG_GALAXY_MODEL_PROBE
import com.spacetraveler.debug.DEBUG_MESH_REBUILD_PROBE
import com.spacetraveler.debug.DEBUG_PLANET_SURFACE_PROBE
import com.spacetraveler.debug.DEBUG_PORTAL_DISJOINT_MASK_PROBE
import com.spacetraveler.debug.DEBUG_PORTAL_SHAPE_PROBE
import com.spacetraveler.debug.DEBUG_PORTAL_SHARE_WORLD_PROBE
import com.spacetraveler.debug.DEBUG_PORTHOLE_RENDER_PROBE
import com.spacetraveler.debug.DEBUG_RESOURCE_POOL_PROBE
import com.spacetraveler.debug.DEBUG_SENSE_PROBES
import com.spacetraveler.debug.DEBUG_TABLET_ATTACHMENT_PROBE
import com.spacetraveler.debug.DEBUG_TERRAIN_BUDGET_PROBE
import com.spacetraveler.debug.DebugSwitches
import com.spacetraveler.debug.perf.FrameBudgetMeter
import com.spacetraveler.debug.perf.PerformanceMonitor
import com.spacetraveler.debug.perf.PerfLiveReporter
import com.spacetraveler.debug.perf.SectionMeter
import com.spacetraveler.frame.FrameScheduler
import com.spacetraveler.debug.probe.cockpit.COCKPIT_OCCLUSION_PROBE_ATTACHED
import com.spacetraveler.debug.probe.cockpit.COCKPIT_TRANSLATION_PROBE_ATTACHED
import com.spacetraveler.debug.probe.cockpit.runCockpitOcclusionProbe
import com.spacetraveler.debug.probe.cockpit.runCockpitTranslationProbe
import com.spacetraveler.debug.probe.porthole.ADD_OPACITY_PROBE_ATTACHED
import com.spacetraveler.debug.probe.porthole.CAPTURE_REFERENCE_PROBE_ATTACHED
import com.spacetraveler.debug.probe.porthole.MATERIAL_PROBE_ATTACHED
import com.spacetraveler.debug.probe.porthole.TONE_MAPPING_PROBE_ATTACHED
import com.spacetraveler.debug.probe.porthole.VISIBILITY_BEACON_ATTACHED
import com.spacetraveler.debug.probe.porthole.addPortalDisjointMaskProbe
import com.spacetraveler.debug.probe.porthole.addPortalShapeProbes
import com.spacetraveler.debug.probe.porthole.addPortalShareWorldProbe
import com.spacetraveler.debug.probe.porthole.runAdditiveOpacityProbe
import com.spacetraveler.debug.probe.porthole.runCaptureReferenceProbe
import com.spacetraveler.debug.probe.porthole.runMaterialProbe
import com.spacetraveler.debug.probe.porthole.runToneMappingProbe
import com.spacetraveler.debug.probe.porthole.runVisibilityBeaconProbe
import com.spacetraveler.debug.probe.surface.InstanceCustomDataProbe
import com.spacetraveler.debug.probe.surface.PlanetSurfaceGpuProbe
import com.spacetraveler.debug.probe.surface.SurfaceShaderProbe
import com.spacetraveler.debug.probe.surface.TerrainChunkShaderProbe
import com.spacetraveler.debug.probe.surface.VertexStageProbe
import com.spacetraveler.debug.probe.surface.VertexTextureProbe
import com.spacetraveler.debug.probe.surface.runTerrainMeshBudgetProbe
import com.spacetraveler.debug.probe.telescope.TELESCOPE_RIG_PROBE_ATTACHED
import com.spacetraveler.debug.probe.telescope.runTelescopeRigProbe
import com.spacetraveler.debug.probeControllerTracking
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.FrameSectionRecorder
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.platform.toVector3
import com.spacetraveler.tutorial.LESSON_PANEL
import com.spacetraveler.tutorial.registerLessonPanel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import com.spacetraveler.starmap.adapter.STAR_MAP_PANEL_KEY
import com.spacetraveler.surface.adapter.EarthAlbedoTexture
import com.spacetraveler.surface.adapter.EarthDemTexture
import com.spacetraveler.surface.adapter.PlanetSurfaceShaderSurface
import com.spacetraveler.tablet.PortholeEditorHost
import com.spacetraveler.tablet.SETTINGS_TABLET_KEY
import com.spacetraveler.tablet.TABLET_PROBE_KEY
import com.spacetraveler.tablet.attachTabletAttachmentProbe
import com.spacetraveler.tablet.registerTabletAttachmentProbe
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.FALLBACK_SKY_QUALITY
import com.spacetraveler.universe.STAR_MAP_HEIGHT_PX
import com.spacetraveler.universe.STAR_MAP_WIDTH_PX
import com.spacetraveler.universe.SkyEyeAnchor
import com.spacetraveler.universe.SkyPanoramaQuality
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.adapter.DEFAULT_SKY_RADIUS_M
import com.spacetraveler.universe.adapter.GalaxyDiskShader
import com.spacetraveler.universe.adapter.PARTICLE_PROBE_ATTACHED
import com.spacetraveler.universe.adapter.StarfieldSpec
import com.spacetraveler.universe.adapter.buildParticleProbe
import com.spacetraveler.universe.adapter.createStarMapTexture
import com.spacetraveler.universe.adapter.createStarPointMesh
import com.spacetraveler.universe.adapter.createStarfieldEntity
import com.spacetraveler.universe.adapter.createStarfieldMaterial
import com.spacetraveler.universe.adapter.probeMeshAnchors
import com.spacetraveler.universe.adapter.probePlaneAnchors
import com.spacetraveler.universe.adapter.probePortalMaterial
import com.spacetraveler.universe.adapter.runGalaxyModelProbe
import com.spacetraveler.universe.adapter.runMeshPoolProbe
import com.spacetraveler.universe.adapter.runResourcePoolProbe
import com.spacetraveler.universe.loadHomeGalaxyPanorama
import com.spacetraveler.window.probe.runMeshRebuildProbe
import com.spacetraveler.window.probe.runPortholeRenderProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.spacetraveler.window.render.prepareWindowMeshes
import com.spacetraveler.window.render.windowMeshReserve
import kotlinx.coroutines.withContext

/**
 * Stage 的舱内场景。当前是 **V5 实验场景 + 调试用沉浸度**，不是成品画面。
 *
 * 场景里只有这几样东西：
 * 1. **组合几何舷窗**（`window/` 模块：注册表 → 场景 → 视觉），形状/位置/贴墙状态都归注册表。
 *    场景里的舷窗只从 `PortholeEditorHost` 这一条路径来，没有第二套实现。
 * 2. **星空穹顶** —— 只在需要"把房间隐去看外面"的调试场景出现（见下）。
 *
 * 2026-10-31 起旧的矩形舷窗（`universe/Porthole.kt`、抓取拖动手势）已删除，
 * 场景不再直接创建任何舷窗实体。
 *
 * ## 为什么舱内常态**不铺**星空
 *
 * 早期版本用星空球包住整个房间，结果两个问题一起暴露（2026-10-30 负责人反馈）：
 *
 * - **观感**：星星像贴在真实房间里。产品设定是"宇宙在窗外"，舱内不应该看到宇宙。
 * - **性能**：一张半透明球壳盖满整个视野 = 满屏 overdraw；
 *   半透明混合是按像素算的，填充率开销与分辨率成正比，与星点数量无关。
 *   模拟器上肉眼可见的卡顿，主因就是这个，不是星点太多。
 *
 * 所以星空要**只出现在窗里**。这也是 Portal 方案（而不是"大球"方案）的根本理由。
 *
 * ## 沉浸度：房间隐身看星空（调试用）
 *
 * 调试时需要"把房子隐去看外面"。平台分工是（实测，见 ADR-0004 §4.4）：
 *
 * - 沉浸度的**区间**在声明期给出（`Main.kt` 里 `Immersion(default = 0, min = 0, max = 100)`）；
 * - 沉浸度的**当前值**是只读的（`LocalStageImmersionManager`，是 `IntState`），改不了；
 * - 那个沉浸度滑块条属于**平台 UI**，玩家拖它，我们跟着改场景。
 *
 * 于是本文件把两路输入合成一个透明度：
 *
 * ```
 * 穹顶不透明度 = max(平台沉浸度 / 100, DebugSwitches.skyDomeOpacity)
 * ```
 *
 * - 平台沉浸度：`Progressive` 下由系统滑块驱动，`Mixed` 下恒为 0。
 * - `DebugSwitches.skyDomeOpacity`：我们自己的滑块，作为**兜底通道**，
 *   在 `Mixed` 下也能验证"房间隐住后外面长什么样"。
 *
 * 不透明度 = 0 时**实体直接摘掉**，不渲染也不占填充率；
 * 达到 1 时切换成 `OPAQUE` 渲染（贴图暗区变成纯黑天 + 星点），**没有混合**；
 * 中间是半透明混合，这是调试才付的代价。
 */
@Composable
internal fun UniverseStage(opening: LaunchScene? = null) {
    val context = LocalContext.current

    // 沉浸度：读得到的 IntState。读 .intValue 会订阅，值一变就重组
    val immersionManager = LocalStageImmersionManager.current
    val immersionState = immersionManager.currentImmersionLevel
    val immersionLevel = immersionState.intValue

    val manualOpacity = DebugSwitches.skyDomeOpacity

    val scene = remember { StageSceneHolder() }
    scene.targetOpacity = maxOf(immersionLevel / 100f, manualOpacity)
    // DEM 高程贴图只服务调试探针（ADR-0024 P2）；产品路径的舷窗自己注入同一份。
    scene.demTextureProvider = { EarthDemTexture.texture(context) }
    // 真实反照率（P2-B4）同理：探针也要能看到"贴图换上之后"的画面，否则测不出回归。
    scene.albedoTextureProvider = { EarthAlbedoTexture.texture(context) }

    LaunchedEffect(immersionLevel, manualOpacity) {
        Log.i(
            TAG,
            "immersion=$immersionLevel " +
                "(range ${immersionManager.immersionMinLevel}..${immersionManager.immersionMaxLevel}), " +
                "manualOpacity=$manualOpacity, target=${scene.targetOpacity}",
        )
        // 不指望 `SpatialView` 的 4 个回调当"每帧回调"：
        // 实测它们**不会**在场景静止时触发，所以穹顶的增删只能从组合侧驱动。
        scene.sync()
    }

    // 空间感知能力探针（平面 / 网格 / 手柄 / Portal 材质）**只在 DEBUG_SENSE_PROBES 打开时跑**。
    // 它们不参与任何产品逻辑，却会启动追踪管理器并轮询最长 15 s，产品构建里必须为 false。
    //
    // 打开后的用途与实测结论：
    // - 平面：模拟器**有平面数据**（`count=57`，含 `VERTICAL/WALL`）；早先记的 `count=0`
    //   是读取太早造成的 —— 系统按需加载场景，见 docs/architecture/PICO-emulator-capability.md §6.2。
    // - 网格：对比"平面给了什么"与"网格给了什么"（网格是舷窗真正的墙面来源）。
    // - 手柄：`ControllerTrackingProvider` 是否真的吐数据（决定能否画"指向光线"）。
    if (DEBUG_SENSE_PROBES) {
        LaunchedEffect(Unit) { probePlaneAnchors() }
        LaunchedEffect(Unit) { probeMeshAnchors() }
        LaunchedEffect(Unit) { probeControllerTracking() }
    }

    // 宿主在 LaunchActivity 创建运行时，这里接着预热视频探测扩展（模拟器冷启实测约 30 s）。
    // 等到用户点开「多媒体浏览器」再装，第一个页面必然在扩展就绪前加载完 —— 内容脚本
    // 只对"加载时的文档"注入，那个页面就永远探测不到视频（2026-12-07 实测）。
    // 让扩展安装与舱内装配并行。
    LaunchedEffect(Unit) { BrowserEngineHost.prewarm(context) }

    // 预热行星表面着色器材质：真机**首次** `loadFromAssetBundle` 要 5 s 以上（native 等渲染线程
    // 编译着色器图）。它原本的首次调用发生在帧回调里（`ensureSkyDisc` → `show` → `loadMaterial`），
    // 一接近天体就把主线程按住 5 s ⇒ `Input dispatching timed out`，平台渲染看门狗随后重启整个
    // XR 运行时（2026-12-10 真机连挂两次 ANR，主线程栈逐帧相同）。放后台线程预热，
    // 预热失败时本进程继续用球面，避免帧线程再次触发冷编译。
    LaunchedEffect(Unit) {
        // 只**起**后台预热（内部单线程、只做一次），不当场阻塞组合侧协程。
        PlanetSurfaceShaderSurface.warmInBackground()
    }

    // 房间数据要在协程里拿（`sense` 要轮询等待环境系统加载场景）；
    // 场景内容器只能在 `initial` 里挂出，两边靠 [PortholeEditorHost] 的幂等 `sync()` 合流。
    //
    // 2026-10-31 起，场景里**只有组合几何舷窗**（注册表 → PortholeScene → PortholeVisual）。
    // 旧的矩形舷窗与它的"抓起来拖动"手势已随 `universe/Porthole.kt` 一起删除：
    // 舷窗的形状、位置、贴墙状态都归注册表管，不再有第二套实现。
    val editor = remember(context) {
        PortholeEditorHost(context).also { it.mediaReturn.restoring = mediaSky.occupied }
    }

    // PICO Stage 附带发送 Android 返回事件。仅吃掉飞船驾驶中刚收到 Y/B 的那一次，
    // 其它来源按原顺序交给已有回调和系统，离开本 Stage 立即解绑。
    val backOwner = (context.findActivity() as? OnBackPressedDispatcherOwner)
        ?: com.spacetraveler.platform.LaunchActivity.panelHost()
    DisposableEffect(editor, backOwner) {
        val dispatcher = backOwner?.onBackPressedDispatcher
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (editor.controllerBackPending) return
                isEnabled = false
                try {
                    dispatcher?.onBackPressed()
                } finally {
                    isEnabled = true
                }
            }
        }
        dispatcher?.addCallback(callback)
        val activity = backOwner as? com.spacetraveler.platform.LaunchActivity
        val menu: (Long) -> Unit = editor.windows::menuPressed
        activity?.gameMenuObserver = menu
        onDispose {
            if (activity?.gameMenuObserver === menu) activity.gameMenuObserver = null
            callback.remove()
        }
    }

    // 调试通道的「收起默认窗口面板」需要容器的导航句柄（`panel hide/show`）。
    // 这里注入一次：Compose 的 CompositionLocal 只在组合侧拿得到，宿主对象拿不到。
    // 取不到时（理论上不该发生：Stage 也是平台容器）只是这条调试指令不可用，不影响场景。
    val windowNavigator =
        runCatching { com.pico.spatial.ui.platform.containers.LocalSpatialNavigator.current }
            .onFailure { Log.w(TAG, "NAV: 取不到容器导航句柄，无法打开外部面板 -> ${it.message}") }
            .getOrNull()
    LaunchedEffect(editor, windowNavigator) {
        windowNavigator?.let { editor.attachWindowNavigator(it) }
    }

    // 出舱回调：宿主只负责"把交接单 publish 进闩 + 通知这里"，
    // 真正的 `closeStage() → openStage(Mixed)` 由进程级 [EgressStageTransition] 执行 ——
    // 因为 closeStage() 会销毁本组合树，任何组合作用域都活不到后半句（见该文件的注释）。
    DisposableEffect(editor, windowNavigator) {
        editor.onEgressRequested = { onSettled ->
            val navigator = windowNavigator
            if (navigator == null) {
                Log.w(TAG, "EGRESS: 导航句柄缺失，无法切 Stage")
                onSettled(false)
                false
            } else {
                // 把平台的真实结果回给门：失败约 0.75 s 就能重试（BUG-0236 的修法）
                EgressStageTransition.requestSurface(
                    navigator = navigator,
                    reason = "出舱",
                    onSettled = onSettled,
                )
            }
        }
        onDispose { editor.onEgressRequested = null }
    }

    // 首帧画面资源：真实星表 + 深空星表 + 一张银河带贴图。
    //
    // ## 为什么必须 remember
    //
    // `SpatialView` 的 content lambda **每次重组都会重跑**（实测启动阶段跑了 2 次），
    // 而它里面要解码 4096×2048 的银河带并注册成 GPU 贴图（约 33 MB，带 mipmap 约 43 MB）。
    // 以前没把结果记下来，于是每重跑一次就多占一份池子且旧的那份没人关 ——
    // 这是本项目最容易忽略的一处泄漏（KB C30：池子在另一个进程里，GC 管不到）。
    val loading = opening == null || opening.loading
    var assets by remember(editor) { mutableStateOf<StageAssets?>(null) }
    if (loading) {
        if (opening != null) LaunchedEffect(editor) { opening.preload(context, editor) }
        // BUG-0399。直达与开场共用同一条创建链，重组不重复申请大图。
        LaunchedEffect(editor) {
            com.spacetraveler.surface.adapter.SkinLibrary.watchPressure()
            // 开场遮罩等待清理完成。媒体回舱和其他重组不再扫描。
            withContext(Dispatchers.IO) {
                com.spacetraveler.surface.adapter.SkinLibrary.open(context, editor.initialFlightSave?.address?.systemId)
            }
            val requested = editor.skyQuality.quality
            var pending: StageAssets? = null
            var cold: WindowMeshTransfer<MeshResource>? = null
            try {
                pending = mediaSky.take { it.quality == requested && it.skyTexture.valid }
                if (pending == null) {
                    if (com.spacetraveler.debug.DEBUG_PREALLOCATE_WINDOW_MESHES &&
                        com.spacetraveler.platform.RenderReserve.enabled
                    ) {
                        val reserve = windowMeshReserve()
                        cold = reserve
                        launch(Dispatchers.IO) { prepareWindowMeshes(reserve) }
                    }
                    withContext(Dispatchers.IO) { pending = prepareStageAssets(context, requested) }
                } else {
                    Log.i(TAG, "MEDIA-RETURN: 复用银河带 ${requested.title} identity=${System.identityHashCode(pending?.skyTexture)}")
                }
                // 跨团会解绑所有舷窗。先让舞台持有母星系全景，再交给任一材质（BUG-0084）。
                // 首次持有失败仍可显示有效的首帧，进媒体前可重试。
                pending?.panorama?.retain()
                // 先释放大位图，再串行预取地球两图。不要在同一帧同步上传。
                EarthDemTexture.pollTexture(context)
                EarthAlbedoTexture.pollTexture(context)
                val transferred = pending?.windowMeshes ?: cold
                editor.mediaReturn.meshes = transferred
                assets = pending
                pending = null
                if (transferred != null) {
                    // 已取用的网格已从表中移除。墙面变化、权限不足时不长期保留未认领的窗。
                    // 冷启望远镜随扫描和装配晚于首扇窗，实测会超过 15 秒。回舱仍沿用原时限。
                    kotlinx.coroutines.delay(if (cold != null) 45_000L else 15_000L)
                    transferred.clear()
                }
            } finally {
                cold?.stopPreparing()
                pending?.let { releaseReturnAssets(it) }
            }
        }
    }

    // 舞台拆掉时把手里的 GPU 资源还回池子。
    //
    // 为什么必须显式做：这些资源不在应用堆里，而在 `com.pico.spatial.runtime` 的
    // **独立内存池**里（KB C30），应用堆 GC 完全不碰它们。只丢引用就等于泄漏：
    // 池子被吃满后，下一次 `TextureResource.create` 会以 NO_MEMORY 崩掉，
    // 而且重启应用也不一定立刻好（服务端回收有滞后，实测过 30 s 才涨回来）。
    DisposableEffect(editor) {
        // 保留平板终端的跨容器调用，退出舱内时注销。
        editor.registerTabletTerminal()
        // 记录允许移交的确切实例。若拆场前再次换档则取消移交。
        var pinned: TextureResource? = null
        val prepare: () -> Unit = {
            val current = assets
            if (current != null && current.quality == editor.skyQuality.quality) {
                val texture = current.skyTexture
                if (texture.valid && current.panorama.retain()) pinned = texture
            }
        }
        MediaStageTransition.beforeCabinClose = prepare
        onDispose {
            if (MediaStageTransition.beforeCabinClose === prepare) MediaStageTransition.beforeCabinClose = null
            // `scene.starTexture` 是"当前那张"（换档时穹顶侧会跟着换成新的）。
            // 只有在它还是 null（content lambda 没跑过）时才用首帧那张兜底 ——
            // 这样不会把换档时**已经关掉的旧图**再关一次。
            com.spacetraveler.porthole.CruiseResourcePlan.clear()
            opening?.release()
            val current = assets
            val texture = scene.starTexture ?: current?.skyTexture
            if (current != null && texture != null && texture === pinned && texture === current.skyTexture && texture.valid) {
                // 仅转交持久化资源和静态数据。新宿主重新报告画质、计算窗形并挂载实体。
                val meshes = editor.mediaReturn.transferMeshes()
                mediaSky.park(StageAssets(current.panorama, current.catalog, current.deepSky, current.quality, meshes))
                Log.i(TAG, "MEDIA-RETURN: 暂存银河带 identity=${System.identityHashCode(texture)}")
            } else {
                closeSkyTexture(texture)
            }
            current?.releaseUnusedMeshes()
            scene.release()
            editor.dispose()
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LifecycleStartEffect(editor) {
        PerformanceMonitor.enter(context, "cabin")
        onStopOrDispose { PerformanceMonitor.leave("cabin") }
    }
    DisposableEffect(editor, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) editor.windows.stagePaused()
            if (event == Lifecycle.Event.ON_RESUME) editor.windows.stageResumed()
            if (event == Lifecycle.Event.ON_START && !editor.windows.active) opening?.music?.setForeground(true)
            if (event == Lifecycle.Event.ON_STOP) opening?.music?.setForeground(false)
            if (event == Lifecycle.Event.ON_PAUSE) opening?.pauseTutorial(editor)
            if (event == Lifecycle.Event.ON_RESUME && !editor.windows.active) opening?.resumeTutorial()
            if (event == Lifecycle.Event.ON_PAUSE) {
                editor.lessons.pause()
                if (!editor.windows.active) editor.saveOnPause()
            }
            if (event == Lifecycle.Event.ON_RESUME && !editor.windows.active) editor.lessons.resume()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val view = androidx.compose.ui.platform.LocalView.current
    if (loading) DisposableEffect(view, editor) {
        val observer = view.viewTreeObserver
        val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused && !editor.windows.active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                editor.roomCalibration.request("focus")
            }
        }
        observer.addOnWindowFocusChangeListener(listener)
        onDispose { if (observer.isAlive) observer.removeOnWindowFocusChangeListener(listener) }
    }
    val inWindows = editor.windows.showingDesktop
    LaunchedEffect(inWindows) {
        opening?.music?.setForeground(!inWindows && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    if (loading && !inWindows) LaunchedEffect(editor, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { editor.roomCalibration.run() }
    }
    if (loading && !inWindows) LaunchedEffect(editor, lifecycle, editor.roomScanRetryToken) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            editor.watchRoom(context)
        }
    }

    // 星空画质切换（4K ⇄ 8K）。
    //
    // 用 `editor.flight` 当"场景已建好"的信号：首帧贴图由 IO 协程交给
    // `SpatialView` 的 content lambda，那时本效果可能还没跑。等 flight 就绪再判断，就不会重复解码一次
    // 上百 MB 的位图（8K 重复解码两次足以把模拟器拖死）。
    LaunchedEffect(editor.skyQuality.quality, editor.flight) {
        val stageAssets = assets ?: return@LaunchedEffect
        val quality = editor.skyQuality.quality
        if (editor.flight == null) return@LaunchedEffect
        if (editor.skyQuality.appliedQuality == quality) return@LaunchedEffect

        Log.i(TAG, "SKY-QUALITY: 开始切换 -> ${quality.title}（${quality.assetPath}）")
        // 解码与 **GPU 注册**都放 IO：4096×2048 约 33 MB，8192×4096 约 134 MB。
        // 2026-11-27 实测 BUG-0213：4K 的 `TextureResource.create` 留在主线程会卡 1.2–6.6 s；
        // KB C50 已实测「create 可以在后台线程调用，主线程只绑材质」。所以两步一起搬。
        // 解码失败/GPU 拒绝注册时降级到 2K，而不是直接退回程序化星空。
        val loaded =
            loadSkyTextureWithFallback(quality) { attempted ->
                // IO 注册完成、恢复主线程前若取消，已创建的资源仍须明确归还。
                var pending: TextureResource? = null
                try {
                    withContext(Dispatchers.IO) {
                        pending = loadHomeGalaxyPanorama(context, attempted.assetPath)
                            ?.let { bitmap -> createSkyTexture(bitmap, attempted.assetPath) }
                    }
                    pending.also { pending = null }
                } finally {
                    closeSkyTexture(pending)
                }
            }
        if (loaded == null) {
            editor.skyQuality.markFailed("${quality.title} 与兜底档都加载失败")
            return@LaunchedEffect
        }
        // 换底图藏在一次闪光后面（`SkyBackdropTransition`：抬盖 0.12 s → 换 → 揭盖 0.18 s）。
        //
        // 为什么需要藏：`replaceSkyTexture` 只是把材质的基色贴图指向新图，但**新图首次绑定**
        // 时 GPU 要上传 33–134 MB（8K 档），那一帧可能直接掉；而且"换天空"本身是玩家可见的
        // 内容突变，藏在过曝后面比露出来好（与 `design/sky-backdrop-and-approach.md` §1.3 同一机制）。
        //
        // 解码已经完成，"资产就绪"恒为 true，所以"等资产"那一态不会真等。
        val appliedQuality = loaded.quality
        fun applySkyQuality() {
            // 请求可能已经过期（两次切换落在 0.3 s 窗口内）：过期就丢弃，绝不把旧图换回去
            // 要比较原请求。4K 注册失败时，有效的 2K 回退也属于这次 4K 请求。
            if (!loaded.isCurrent(editor.skyQuality.quality)) {
                Log.i(
                    TAG,
                    "SKY-QUALITY: 丢弃过期切换 ${loaded.requested.title}（当前 ${editor.skyQuality.quality.title}）",
                )
                closeSkyTexture(loaded.texture)
                return
            }
            // 拒绝绑定时仍保留原图，下次重组也不能发布失败的档位（BUG-0084）。
            if (!stageAssets.panorama.replace(loaded.texture, scene::bindDomeTexture, editor::replaceSkyTexture)) {
                editor.skyQuality.markFailed("${appliedQuality.title} 绑定失败，继续使用 ${stageAssets.quality.title}")
                return
            }
            scene.starTexture = stageAssets.skyTexture
            stageAssets.quality = appliedQuality
            editor.skyQuality.markApplied(appliedQuality)
            if (loaded.degraded) {
                // 降级要在界面上说出来：玩家选了 4K 却看到 2K，不给理由就是"设置坏了"
                editor.skyQuality.markFailed("${quality.title} 加载失败，已降级到 ${appliedQuality.title}")
            }
            Log.i(
                TAG,
                "SKY-QUALITY: 已切换 -> ${appliedQuality.title}" +
                    if (loaded.degraded) "（降级自 ${quality.title}）" else "",
            )
        }
        // 上一次切换还没走完（连点设置）：不排队，直接换 —— 设置立刻生效比"再闪一次"重要。
        // `onAbandoned` 负责"这次切换没跑成"时把已解码的贴图关掉（舞台被拆 / 超时）
        if (!editor.requestSkySwap(onAbandoned = { closeSkyTexture(loaded.texture) }) { applySkyQuality() }) {
            applySkyQuality()
        }
    }

    // 帧循环：**只在这里**推进飞行，别处不要再起定时器。
    //
    // `withFrameNanos` 跟着 vsync 走，dt 由平台给，所以 30 / 72 / 90 Hz 的手感一致
    // （动力学用一阶响应按真实时间积分，不是按帧数）。
    //
    // ## 为什么 key 是 `Unit` 而不是 `editor.flight`
    //
    // 调试指令（`DebugCommandInbox`）只在 `advanceFlight()` 里被取走执行。曾经这个循环在
    // `editor.flight == null` 时直接 return，于是**刚进场景、还没起飞**时所有调试指令永远排队：
    // `pending` 只增不减，`shot.py --hide-panels` 静默失效（BUG-0094 / KB C60）。
    // 现在循环常驻，只是"没有飞行会话就不推进飞行"，指令照常执行。
    LaunchedEffect(Unit) {
        // 进场景先清空调度器：上一个场景的压力 / 时间戳不该被继承
        // （否则"新场景第一帧就想开重活"会被旧场景的透支余量挡住，或反过来被旧压力压住）
        FrameScheduler.reset()
        var previousFrameNanos = 0L
        var wasWindows = false
        var lastPacingLogNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val intervalNanos = if (previousFrameNanos == 0L) 0L else frameNanos - previousFrameNanos
                val windows = editor.windows.active
                // A minimized stage may skip callbacks. Never integrate that gap as flight time.
                val deltaSeconds = if (wasWindows != windows) 0f else intervalNanos.toFloat() / 1_000_000_000f
                wasWindows = windows
                previousFrameNanos = frameNanos
                com.spacetraveler.platform.ResourceSubmissions.frame(intervalNanos)
                com.spacetraveler.frame.SceneCommitBudget.cabin.begin(com.spacetraveler.platform.ResourceSubmissions.busy())
                val bodyStartNanos = System.nanoTime()
                // 清掉上一帧的切片累计：本帧结束时要把"最贵的几段"写进慢帧日志
                FrameSectionRecorder.reset()
                // 无论有没有飞行会话都要跑：否则摆位 / 收起面板这类取证指令永远不执行
                // 开场遮罩下的 mount 会创建 HUD、星图与飞行会话。把首次建窗、轨道和
                // 天体刷新留给下一次 vsync，避免把装配与第一帧飞行塞进同一输入分发窗口。
                val hadFlight = editor.flight != null
                // 天图上传和房间扫描仍在进行时，材质一旦预热完成就提前排队。
                // 首次恢复存档可能就在行星旁，等到世界第一次更新才排队已来不及。
                if (!windows && !hadFlight && com.spacetraveler.porthole.SKY_DISC_PLANETS_ENABLED) editor.stageDiscs.advance()
                if (!windows) opening?.tick(editor, deltaSeconds)
                if (!windows && (opening == null || opening.finished)) {
                    editor.drainDebugCommands()
                    editor.lessons.tick(deltaSeconds)
                }
                // 房间扫描自愈：**必须在这里**（而不是 `advanceFlight` 里）。
                // 无墙时 `flight == null`，`advanceFlight` 整段不跑，而"无墙 → 没有飞行会话"
                // 正是要自愈的那个状态（BUG-0313：HUD / 手部 / 平板抓握全部停摆）。
                if (!windows && (opening == null || opening.loading)) editor.tickRoomScanSelfHeal()
                if (windows) {
                    editor.advanceFlight(deltaSeconds)
                } else if (hadFlight && editor.flight != null && !editor.roomCalibration.busy) {
                    editor.advanceFlight(deltaSeconds)
                    // 穹顶跟眼：与舷窗同一条规则（球心在眼睛上），否则走到 6 m 外会看到球的背面
                    scene.followEye(editor.currentEyePositionM())
                }
                val bodyNanos = System.nanoTime() - bodyStartNanos
                // 帧统计常驻累积（`res` 指令的读数来源）：两次数组赋值，不影响帧预算
                FrameBudgetMeter.record(intervalNanos, bodyNanos)
                PerformanceMonitor.record("cabin", frameNanos, bodyNanos)
                // 自适应调度：用同一份实测喂压力判定（O(1)，每帧一次）。
                // 必须排在 `SectionMeter.recordFrame()` 之后、下一帧之前：本帧的切片已经记完，
                // 而下一帧的闸门要用本帧判出来的压力。
                // ⚠ 传的是**帧间隔** `intervalNanos`，不是 `frameNanos`：后者是绝对时刻
                //   （开机以来的纳秒数），当成间隔会让压力恒定判 CRITICAL、所有抽帧永久生效
                //   （2026-12-07 实测踩到：`间隔=4314360ms` = 72 分钟开机时长）。
                FrameScheduler.beginFrame(intervalNanos, bodyNanos, frameNanos / 1_000_000_000.0)
                // 逐组件统计（`perf on` 时才真的记）：必须在本帧 reset 之前、且在本帧结束之后
                SectionMeter.recordFrame()
                // 自报节拍：`perf on` 后每 5 s 往 logcat 写一段紧凑读数（真机戴头显时唯一通道）
                PerfLiveReporter.tick(frameNanos)
                lastPacingLogNanos = logSlowFrameIfNeeded(deltaSeconds, bodyNanos, lastPacingLogNanos)
            }
        }
    }

    // 手柄追踪探针已并入上面的 DEBUG_SENSE_PROBES 开关（见该处注释）。

    // 指针事件诊断（只打前几条）。
    // 实测结论：模拟器的鼠标在 Spatial 模式下只产生 **2D 触摸**事件
    //   kind=Unknown, z=0.0, target=null
    // 也就是说应用**拿不到** 3D 命中点，无法做"精确指向光线"。
    // 保留这条日志，用于确认输入路径是否变化（换真机 / 换输入方式时会变）。
    SpatialView(
        Modifier.fillMaxSize()
            // 平台空间输入（标准链路，见 docs/design/interaction-standard.md）：
            // 悬停给高亮，点击给动作。两者必须是两个 `pointerInput` 块（KB 06 §4.2）。
            // 下面那条指针事件诊断是第三个块（只读、不消费），互不影响。
            .spatialHoverInput(
                context,
                { x, y, z -> if (editor.roomCalibration.busy) null else editor.spatialInputHub.spacePointOf(x, y, z) },
            ) { point, _, _ -> editor.spatialInputHub.hoverAt(point) }
            .spatialTapInput(
                context,
                { x, y, z -> if (editor.roomCalibration.busy) null else editor.spatialInputHub.spacePointOf(x, y, z) },
            ) { click -> editor.spatialInputHub.tapAt(click) }
            .pointerInput(Unit) {
                detectSpatialPointerEvent(context) { events ->
                    events.forEach { info ->
                        if (DebugSwitches.pointerEventLogCount < POINTER_LOG_LIMIT) {
                            DebugSwitches.pointerEventLogCount++
                            Log.i(
                                TAG,
                                "pointer ${info.kind} at (${info.x}, ${info.y}, ${info.z}) " +
                                    "target=${info.targetedEntity}",
                            )
                        }
                    }
                    false // 不吞事件：系统 UI 与按钮要常工
                }
            },
        update@{ content, attachments ->
            if (editor.windows.active) return@update
            val stageAssets = assets ?: return@update
            // 平台空间输入的**换算锚点**：视图局部像素（SpatialTapValue.position）要经它
            // 换成米才能与本项目实体的摆位比较。平台可能给新容器，所以每次重组都同步一次
            // （`attachContent` 幂等，同实例直接返回）。
            editor.spatialInputHub.attachContent(content)
            // 这里的资源全部来自 `stageAssets`（`remember` 过，每个 editor 只建一次）：
            // 这个 lambda 每次重组都会重跑，在这里解码 / 注册资源就是每跑一次多占一份池子。
            val skyTexture = stageAssets.skyTexture
            val catalog = stageAssets.catalog
            val deepSky = stageAssets.deepSky

            // 星空贴图与星表交给编辑系统：真实舷窗的窗外宇宙用同一份资源
            // （星点由几何 mesh 画，贴图只负责银河带，所以两者要一起给）
            editor.supplyAssets(skyTexture, catalog, deepSky)
            opening?.supplySky(skyTexture)
            // 首帧用的就是当前档位：记下来，切换逻辑据此判断"要不要重新加载"。
            //
            // **只报一次**：这个 lambda 每次重组都会重跑，无条件 `markApplied` 会
            // ① 把换档后"已生效档位"改回 `stageAssets` 里那次的值；
            // ② 清掉 `markFailed` 刚写下的降级说明（`markApplied` 会把 failureMessage 置空）。
            // 两者都只在换档之后才显形，属于 BUG-0084 的同一类"重组不幂等"问题。
            if (!stageAssets.appliedQualityReported) {
                stageAssets.appliedQualityReported = true
                editor.skyQuality.markApplied(stageAssets.quality)
            }

            // R1 探针的创建放在下面的 `initial` 里：`content` 这个 lambda 每重组都会重跑，
            // 在这里 addEntity 会让探针面板越攒越多（实测出现过重复面板叠在一起）。
            // 同一张贴图喂给穹顶，不重复占显存
            scene.starTexture = skyTexture
            scene.catalog = catalog
            // `initial` 会晚于上面那个 LaunchedEffect 执行，所以这里再同步一次
            RoomWorldRoot.install(content)
            scene.attach(content)
            scene.sync()
            // 色调映射 A/B 探针（见 `MaterialProbe.runToneMappingProbe`）：用当前眼位摆，保证在视野里。
            if (TONE_MAPPING_PROBE_ATTACHED) {
                scene.placeToneMappingProbeOnce(content, editor.currentEyePositionM().toVector3())
            }
        },
        {
            // 这个参数的数是 attachments 作用域：平台在这里替我们管理 ComposeView 与生命周期。
            // R2 探针（tablet/TabletAttachmentProbe.kt）关掉时这里什么都不登记
            if (DEBUG_TABLET_ATTACHMENT_PROBE) {
                registerTabletAttachmentProbe()
            }
            // 设置平板要**每次重组都登记**（平台按 key 覆盖旧面板，不登记会一起销毁）
            editor.registerPanel(this)
            registerLessonPanel(editor.lessons)
            if (opening != null && !opening.finished) registerLaunchPanel(opening)
        },
        // 这个参数是 initial（suspend）：只执行一次
        { content, attachments ->
            RoomWorldRoot.install(content)
            scene.attach(content)
            scene.sync()
            // 起一次 PortalMaterial 可达性自检（反射路径，见 universe/PortalMaterialProbe.kt）。
            // 每次 SDK 升级后看日志：没有 "PORTAL-PROBE: OK" 就说明反射被堵上，需要重新评估。
            // 放在 `initial` 而不是 `content` lambda：后者每重组都会重跑，会反复反射 + 漏材质。
            probePortalMaterial()
            // R1 探针：验证 Portal 能否挂在非凸多面的 mesh 上（见 universe/PortalShapeProbe.kt）。
            // 必须放在 `initial` 里建：`initial` 只跑一次，`content` 每重组都会重跑。
            val probePanels: List<ModelEntity> =
                if (DEBUG_PORTAL_SHAPE_PROBE) content.addPortalShapeProbes() else emptyList()
            // ADR-0017 探针 A/B：一个世界多 Portal、多岛窗面（见 universe/PortalWorldShareProbe.kt）
            if (DEBUG_PORTAL_SHARE_WORLD_PROBE) {
                content.addPortalShareWorldProbe()
            }
            if (DEBUG_PORTAL_DISJOINT_MASK_PROBE) {
                content.addPortalDisjointMaskProbe()
            }
            // P0 / P2 探针（`PASSTHROUGH` 真透出、窗内世界能否搬进主场景）已随结论入库一并删除：
            // 判据与数字见 `docs/knowledge-base/pico-emulator/06-api-surface.md` §7.2.1 / §7.2.2。
            // 需要复测时按那两节的探针表重新取证，不要把探针文件留在树里（会一直计索引账）。
            // R2 探针：面板实体挂到实际渲染的主模型下才会画出来（见 tablet/TabletAttachmentProbe.kt）
            if (DEBUG_TABLET_ATTACHMENT_PROBE) {
                attachTabletAttachmentProbe(content, attachments.entity(TABLET_PROBE_KEY), probePanels)
            }
            // R3 探针：编辑期反复重建 MeshResource 的开销与释放（见 window/probe/MeshRebuildProbe.kt）
            if (DEBUG_MESH_REBUILD_PROBE) {
                content.runMeshRebuildProbe()
            }
            // R4 探针：渲染层（边框带 / 窗面 / 轻量 / 控制层 + 原地换形状）（见 window/probe/PortholeRenderProbe.kt）
            if (DEBUG_PORTHOLE_RENDER_PROBE) {
                content.runPortholeRenderProbe()
            }
            // R5 探针：空间渲染资源池的 close() 是否归还（见 universe/ResourcePoolProbe.kt）
            if (DEBUG_RESOURCE_POOL_PROBE) {
                content.runResourcePoolProbe()
                content.runMeshPoolProbe()
            }
            // 加法混合 × setOpacity 探针（见 `MaterialProbe.runAdditiveOpacityProbe`）。
            // 必须建在 `initial` 的 content 上：`content` lambda 里加的实体实测不出现在画面里
            // （2026-11-14，见 `placeAdditiveOpacityProbeOnce` 的注释）。
            if (ADD_OPACITY_PROBE_ATTACHED) {
                scene.placeAdditiveOpacityProbeOnce(content, editor.currentEyePositionM().toVector3())
            }
            // 捕获参照板（见 `MaterialProbe.runCaptureReferenceProbe`）：只用来判定
            // 「空间层到底进不进截图」，不是产品内容，复验完把开关改回 false。
            if (CAPTURE_REFERENCE_PROBE_ATTACHED) {
                runCaptureReferenceProbe(content, editor.currentEyePositionM().toVector3())
            }
            // P0 探针：SceneCaptureComponent 能否指定视角 / 视场（望远镜施工图 §5.3 的前置判定）。
            // 2026-12-02 取证通过（见 docs/changes/2026-12-02-telescope-scene-capture-p0.md 与
            // KB 06-api-surface.md §7.7），探针文件已删；复测按该报告 §2.2 的片段重建。
            // P1 探针：外凸球冠（曲面，非平面）窗面能不能挂 PortalComponent（施工图 §7 S3 的前置判定）。
            // 2026-12-02 取证通过（见 docs/changes/2026-12-02-telescope-spherical-cap-portal-p1.md 与
            // KB 06-api-surface.md §7.2 的表行），探针文件已删；复测按该报告 §2.2 的片段重建。
            // S3 门控：整机 GLB 的 glTF 节点层级能不能按名取到、写变换能不能出画
            // （施工图 §2.3 的"运行时写关节"路线能不能成立）。
            if (TELESCOPE_RIG_PROBE_ATTACHED) {
                runTelescopeRigProbe(content, editor.currentEyePositionM().toVector3())
            }
            // S1 门控：普通 glTF 节点写**平移**能不能出画（推杆滑架方案的唯一未知项）。
            // 判据与退路见 design/flight-controls-model-motion.md §9。
            if (COCKPIT_TRANSLATION_PROBE_ATTACHED) {
                runCockpitTranslationProbe(content, editor.currentEyePositionM().toVector3())
            }
            // 房间遮挡探针：alpha 0 + depthWrite 的遮挡板能不能"只写深度不出颜色"。
            // 成立 ⇒ 房间网格可以直接当逐像素遮挡体；不成立 ⇒ 退回 CPU 可见性判定。
            if (COCKPIT_OCCLUSION_PROBE_ATTACHED) {
                runCockpitOcclusionProbe(content, editor.currentEyePositionM().toVector3())
            }
            // S0 探针 A/B：地形网格的资源预算（create / replace / 8 环连建）
            // 见 debug/probe/surface/TerrainMeshBudgetProbe.kt 与 design/landing-and-terrain.md §13 V1–V2
            if (DEBUG_TERRAIN_BUDGET_PROBE) {
                content.runTerrainMeshBudgetProbe()
            }
            // P2 探针：星系 3D 模型（底盘 + 6 k 星点单 mesh）建件与对准（见 universe/adapter/GalaxyModelProbe.kt）
            if (DEBUG_GALAXY_MODEL_PROBE) {
                content.runGalaxyModelProbe(
                    eyeWorldM = editor.currentEyePositionM().toVector3(),
                    // 2026-11-16 诊断第三轮：四边形挂"已验证出图的"地形探针材质，
                    // 验"运行时自建四边形 + ShaderGraphMaterial"这条通道本身。
                    useShaderDisk = true,
                )
            }
            // 舷窗编辑系统：把场景容器与面板实体交给组合根（面板可能还没登记，后面补）
            val bind = {
                editor.bindContent(content, attachments.entity(SETTINGS_TABLET_KEY))
                editor.lessons.bind(content, attachments.entity(LESSON_PANEL), opening?.startTutorial)
                // 星图控制面板必须挂到**能渲染的实体**（背板）下才画得出来，所以它的实体单独交给
                // 星图组合根。只登记内容不挂实体时，面板在空间里是透明的（`TabletAttachmentProbe` 实测）
                editor.bindStarMapPanel(attachments.entity(STAR_MAP_PANEL_KEY))
                // 中间屏面板：挂在仪表台根的子实体下（平台面板必须在能渲染的实体之下才画得出来）。
                // 仪表台三件套是异步装配的，这里只把实体交给宿主，装配时再挂。
                editor.bindConsoleScreenPanel(attachments.entity(CONSOLE_SCREEN_PANEL_KEY))
            }
            if (opening == null) bind() else {
                opening.attach(context, content, attachments.entity(INTRO_PANEL),
                    attachments.entity(TUTORIAL_TABLET), attachments.entity(TUTORIAL_CONSOLE),
                    editor, windowNavigator, bind)
            }
        },
    )
}

/** 慢帧判定阈值（毫秒）。30 Hz 的一帧是 33 ms，超过 50 ms 人眼就能看到顿一下。 */
private const val SLOW_FRAME_THRESHOLD_MS = 50f

/** 慢帧日志的最小间隔（纳秒）。每帧都打会把 logcat 自己变成卡顿源，1 Hz 足够定位。 */
private const val SLOW_FRAME_LOG_INTERVAL_NANOS = 1_000_000_000L

/**
 * 慢帧日志里最多列出几段切片耗时（够看出主干，又不至于一行几百字）。
 *
 * 2026-12-05 由 5 提到 8：父段（`ST/telescopeView`）与它的子段（`ST/teleSample` 等）
 * 会同时进榜，只留 5 个名额时子段常被挤掉，看不到细分。
 *
 * 2026-12-12 由 8 提到 12：地形流式装配拆成了 12 个子切片（`ST/terrain*`），
 * 父段 `ST/systemCruise` + `ST/cruiseSurfaceBand` 固定占 2 个名额，
 * 只留 8 个名额时最贵的那几段子切片会被挤掉，正好看不到要定位的那一段。
 */
private const val SLOW_FRAME_SECTION_COUNT = 12

/**
 * 慢帧探针：只在"帧间隔"或"我们自己这一帧的逻辑耗时"超过 [SLOW_FRAME_THRESHOLD_MS] 时打一行。
 *
 * 为什么要分开两个数：`withFrameNanos` 给的是平台 vsync 时刻，
 * 帧间隔大而帧体小 = 我们在**等引擎 / 渲染**（渲染线程或 Portal 太重）；
 * 帧体大 = 我们的逻辑（建实体、烘网格、写 ECS）占住了主线程。
 * 两者的修法完全不同，不分开就只能猜。
 *
 * @param deltaSeconds 本帧与上一帧的间隔（秒），来自 `withFrameNanos` 的时间戳
 * @param bodyNanos 本帧我们在回调里实际执行的纳秒数
 * @param lastLogNanos 上一次慢帧日志的 `System.nanoTime()`；用于限流
 * @return 更新后的 [lastLogNanos]
 */
private fun logSlowFrameIfNeeded(
    deltaSeconds: Float,
    bodyNanos: Long,
    lastLogNanos: Long,
): Long {
    val intervalMs = deltaSeconds * 1000f
    val bodyMs = bodyNanos / 1_000_000f
    // 首帧 deltaSeconds = 0（没有上一帧可比），只看帧体
    if (intervalMs < SLOW_FRAME_THRESHOLD_MS && bodyMs < SLOW_FRAME_THRESHOLD_MS) return lastLogNanos
    val now = System.nanoTime()
    if (now - lastLogNanos < SLOW_FRAME_LOG_INTERVAL_NANOS) return lastLogNanos
    // 明细必须先取到局部变量再加括号拼：原来的写法是 `if (...) "A" else "B" + 明细`，
    // Kotlin 里 `+` 只绑在 else 分支上 ⇒ 走「在等引擎 / 渲染」那一支时明细被整个丢掉，
    // 而低帧率场景（模拟器 1 Hz、超巡 140 ms 帧体）恰好全走那一支（2026-11-10 定位卡顿时发现）。
    // 慢帧才取切片明细：正常帧打出来只会淹没日志
    val sectionDetail =
        FrameSectionRecorder.drainTopSections(SLOW_FRAME_SECTION_COUNT).let {
            if (it.isEmpty()) "" else " 明细：$it"
        }
    Log.i(
        TAG,
        "FRAME: 间隔=${"%.0f".format(intervalMs)} ms 帧体=${"%.0f".format(bodyMs)} ms" +
            (if (bodyMs < intervalMs * 0.5f) "（在等引擎 / 渲染）" else "（本帧逻辑偏重）") +
            sectionDetail,
    )
    return now
}

/**
 * 场景里需要按需增删 + 改材质的那颗星空穹顶。
 *
 * 两个入口（`initial` / `update`）加上组合侧的 `LaunchedEffect` 都会调 `sync()`，
 * 所以它必须**幂等**：目标没变就直接返回。执行时机先后不定，用 `content == null`
 * 判断"场景还没就绪"，晚到的那个补上即可。
 */
private class StageSceneHolder {
    var starTexture: TextureResource? = null

    /**
     * DEM 高程贴图来源，只给调试探针用（ADR-0024 P2）；`null` = 探针不绑图、用 `.usda` 里
     * 的灰带占位图。由组合侧赋值（需要 `Context` 读 assets，本类拿不到）。
     */
    var demTextureProvider: (() -> com.pico.spatial.core.ecs.resource.TextureResource?)? = null

    /** 真实反照率来源（P2-B4），同样只服务调试探针；`null` = 探针不绑、用占位图。 */
    var albedoTextureProvider: (() -> com.pico.spatial.core.ecs.resource.TextureResource?)? = null
    var catalog: StarCatalog? = null
    var targetOpacity: Float = 0f

    private var content: SpatialViewContent? = null
    private var dome: ModelEntity? = null
    private var domeMaterial: UnlitMaterial? = null

    /** 穹顶搭配的几何星点，与穹顶同生共死，否则隐形房间后会看到"有银河没星星"。 */
    private var starPoints: ModelEntity? = null

    /**
     * 穹顶球面网格：**建一次，反复用**。
     *
     * 为什么必须缓存：沉浸度滑块拖到 0 会把穹顶整个摘掉，拖回来又建一次。
     * `MeshResource.createSphere` 是 0.5 s 级的原生创建（KB §7.4），且**不在应用堆里**，
     * GC 不会回收 —— 原来每次 0↔1 都新建一份、谁也不关，等于每拖一次泄漏一份网格。
     * 半径与拓扑在同一个场景里恒定，所以这一份可以一直复用。
     */
    private var domeMesh: MeshResource? = null

    /** 星点云网格（每星一个四边形）：与 [domeMesh] 同理，建一次复用。 */
    private var starPointsMesh: MeshResource? = null

    /**
     * [starPointsMesh] 是按哪份星表建的。
     *
     * 星表换了（画质 / 星表切换）就说明网格里的星点位置已经不对，必须重建；
     * 用**引用相等**判断，星表是 `remember` 出来的单例，不会因为重组换个副本。
     */
    private var starPointsMeshCatalog: StarCatalog? = null

    /** 星点材质：与 [starPointsMesh] 同生命周期，0↔1 不重建。 */
    private var starPointsMaterial: UnlitMaterial? = null

    /** 粒子探针实体（一次性调研用）。见 [buildParticleProbe]。 */
    private var particleProbe: Entity? = null
    private var appliedOpacity: Float = -1f

    /** 材质探针是否已挂过：`attach()` 每次重组都会跑，重复挂会在同位置叠实体。 */
    private var materialProbePlaced: Boolean = false

    /** 可见性信标是否已挂过（同上：重复挂会叠出多块纯色板，污染"看到哪个颜色"的判断）。 */
    private var visibilityBeaconPlaced: Boolean = false

    /** 色调映射 A/B 探针是否已挂过（同上，重复挂会 z-fighting 污染比色）。 */
    private var toneMappingProbePlaced: Boolean = false

    /**
     * 一次性挂上色调映射 A/B 探针（见 [runToneMappingProbe]）。
     *
     * 为什么由组合侧传眼位进来：探针必须摆在**眼睛正前方**才不会落到视野外，
     * 而 `attach()` 跑在 HMD 有数据之前（眼位还是兜底值），`followEye()` 又只在飞行循环里跑
     * （编辑态下 `editor.flight == null`，根本不会调用）。
     *
     * @param content 场景容器
     * @param eyeWorldM 当前眼位（米，Stage 坐标）
     */
    fun placeToneMappingProbeOnce(content: SpatialViewContent, eyeWorldM: Vector3) {
        if (toneMappingProbePlaced) return
        toneMappingProbePlaced = true
        runToneMappingProbe(content, eyeWorldM)
    }

    /** 加法混合 × `setOpacity` 探针是否已挂过（同上，重复挂会 z-fighting 污染比色）。 */
    private var additiveOpacityProbePlaced: Boolean = false

    /**
     * 一次性挂上加法混合 × `setOpacity` 探针（见 [runAdditiveOpacityProbe]）。
     *
     * **必须由 `initial` 调用，不能放进 `content` lambda**：2026-11-14 实测，在 `content`
     * lambda 里 `addEntity` 的探针完全不出现在画面里（连黑色背景板都找不到），
     * 而同一次运行里由 `initial` 建的 HUD / 穹顶都正常 —— 说明那个 lambda 拿到的
     * content 不是最终渲染用的那一个（与 BUG-0089 同一类"平台可能给新 content"）。
     *
     * @param content 场景容器（`initial` 参数）
     * @param eyeWorldM 当前眼位（米，Stage 坐标）
     */
    fun placeAdditiveOpacityProbeOnce(content: SpatialViewContent, eyeWorldM: Vector3) {
        if (additiveOpacityProbePlaced) return
        additiveOpacityProbePlaced = true
        runAdditiveOpacityProbe(content, eyeWorldM)
    }

    /** 穹顶当前的球心（量化后，Stage 坐标）；`null` = 还没跟过眼（新建时在原点）。 */
    private var appliedEyeAnchorM: Vec3? = null

    /**
     * 场景内容就绪（`SpatialView` 的 content lambda 每次重组都会调，必须幂等）。
     *
     * ## 为什么换了 content 要作废缓存
     *
     * 实体是挂在**某一个** `SpatialViewContent` 上的。如果平台给了一个新的 content
     * （而不是复用同一个），旧实体留在旧 content 里，新场景里什么都没有 —— 但
     * `appliedOpacity` 仍等于目标值、`dome` 也不为 null，`sync()` 会直接早退，
     * **穹顶永远不建**，直到不透明度变化才恢复。
     *
     * 所以换 content 时：把实体从旧容器上摘掉、作废 `appliedOpacity`（网格与材质是**独立于
     * content** 的原生资源，继续复用，不 close）。`appliedEyeAnchorM` 保留 —— 球心是世界坐标，
     * 与容器无关，新穹顶建好时 [createDome] 会照它摆位。
     */
    fun attach(content: SpatialViewContent) {
        // 换实例：先从**旧** content 上摘掉实体（平台若还留着旧容器，不摘就会两边各画一份），
        // 再作废 `appliedOpacity`，逼下一次 `sync()` 在新容器里重建。
        if (this.content !== content) {
            this.content?.let { previous -> detachEntities(previous) }
            appliedOpacity = -1f
        }
        this.content = content
        // 一次性探针：验证 SDK 6.2 的 ParticleComponent 在 6.2.1 模拟器上能否绘制。
        // 结论见 KB `06-api-surface.md` §4.0（2026-11-14：能挂载、能绘制）。
        // **默认关闭**，因为它是红色的调试点云，不应出现在产品画面里。
        // 复验时把 PARTICLE_PROBE_ATTACHED 改成 true 重装即可。
        if (PARTICLE_PROBE_ATTACHED) particleProbe = buildParticleProbe(content)
        // 材质探针：验证 renderMaterialToTexture 与 ShaderGraphMaterial 的可用通道。
        // **只挂一次**：`attach` 每次重组都会跑，重复挂会在同一位置叠出多份实体（z-fighting 会污染
        // 任何"同帧 A/B 比色"的读数）。
        if (MATERIAL_PROBE_ATTACHED && !materialProbePlaced) {
            materialProbePlaced = true
            runMaterialProbe(content)
        }
        // 可见性信标：三块 1.5 m 纯色四边形 + 三个候选高度，用来一次判死"3D 到底画不画"。
        // 与上面同理只挂一次；结论见 `docs/handover/handoff-2026-11-14.md` §18。
        if (VISIBILITY_BEACON_ATTACHED && !visibilityBeaconPlaced) {
            visibilityBeaconPlaced = true
            runVisibilityBeaconProbe(content)
        }
        // GPU 地表探针：验证 Custom Function 注入的 GLSL 在模拟器上能否编译、参数能否逐帧喂、
        // 以及不同步数上限的帧代价。结论回写 `docs/knowledge-base/pico-emulator/06-api-surface.md` §4.0.4。
        // **每次 attach 都调**：容器会被重建，探针内部自己判断要不要重挂实体。
        if (SurfaceShaderProbe.ATTACHED) {
            SurfaceShaderProbe.attach(content)
        }
        // 地形块网格表面着色器探针（切片 F1）：验证 ND_normal_vector3 顶点法线通道能否
        // 编译进 Custom Function。只做单端口自检，见 `TerrainChunkShaderProbe` 注释。
        if (TerrainChunkShaderProbe.ATTACHED) {
            TerrainChunkShaderProbe.attach(content)
        }
        // 顶点着色器阶段探针（ADR-0022 §2「序 3」）：验证 Custom Function 能否在
        // **顶点**阶段求值、结果能否经 Geometry Modifier 写进顶点色再由 Geom Color 读回。
        // 判据见 `VertexStageProbe` 注释（Gouraud 渐变 / 细密格子 / 纯白 三态）。
        if (VertexStageProbe.ATTACHED) {
            VertexStageProbe.attach(content)
        }
        // 顶点阶段**贴图采样**探针（ADR-0022 §2.2「路径 C」的前置）：判顶点着色器能否
        // `texture()` 采样。左立方体走片元（对照）、右走顶点（实验），一次截图三态归因，
        // 判据见 `VertexTextureProbe` 注释。
        if (VertexTextureProbe.ATTACHED) {
            VertexTextureProbe.attach(content)
        }
        // R0 探针 V1+V2（seamless-landing-v3 §7）：顶点着色器读 instancecustomdata +
        // modelPositionOffset 逐实例位移。3 个同 transform 实例、customData[0]=0/0.2/0.4，
        // 判据见 `InstanceCustomDataProbe` 注释（排开三态归因）。
        if (InstanceCustomDataProbe.ATTACHED) {
            InstanceCustomDataProbe.attach(content)
        }
        // GPU 行星表面探针（正式着色器 31 端口）：每次 attach 都调，内部自己判要不要建件 / 重挂。
        // 与上面的探针不同，它用的是**产品路径同一个材质**，所以它的结论能直接用于 T2 验收。
        if (DEBUG_PLANET_SURFACE_PROBE) {
            PlanetSurfaceGpuProbe.attach(content, demTextureProvider, albedoTextureProvider)
        }
    }

    /**
     * 舞台拆掉时摘掉穹顶与星点实体，并**释放**网格与材质。
     *
     * 贴图**不在这里关**：所有权在组合侧（[closeSkyTexture]），关闭顺序由它统一决定。
     * 但网格与材质是本类自己建的，必须由本类关掉（它们不在应用堆里，GC 不会碰）。
     * 幂等：重复调用时字段都是 `null`，只剩几次判空。
     */
    fun release() {
        val content = this.content ?: return
        detachEntities(content)
        if (DEBUG_PLANET_SURFACE_PROBE) PlanetSurfaceGpuProbe.stop()
        if (TerrainChunkShaderProbe.ATTACHED) TerrainChunkShaderProbe.stop()
        if (VertexStageProbe.ATTACHED) VertexStageProbe.stop()
        if (VertexTextureProbe.ATTACHED) VertexTextureProbe.stop()
        if (InstanceCustomDataProbe.ATTACHED) InstanceCustomDataProbe.stop()
        closeQuietly(domeMesh, "穹顶球面网格")
        closeQuietly(starPointsMesh, "星点云网格")
        domeMesh = null
        starPointsMesh = null
        starPointsMeshCatalog = null
        closeQuietly(starPointsMaterial, "星点材质")
        starPointsMaterial = null
        closeQuietly(domeMaterial, "穹顶材质")
        domeMaterial = null
        starTexture = null
        appliedOpacity = -1f
        appliedEyeAnchorM = null
        this.content = null
    }

    /**
     * 把穹顶与星点实体从场景里摘掉，但**保留网格与材质**等下次直接复用。
     *
     * 摘实体 ≠ 释放资源：这里只让它们不再被绘制，真正的 `close()` 在 [release]。
     */
    private fun detachEntities(content: SpatialViewContent) {
        dome?.let(content::removeRoomEntity)
        dome = null
        starPoints?.let(content::removeRoomEntity)
        starPoints = null
    }

    /**
     * 换星空贴图（4K ⇄ 8K 热切换）。
     *
     * 穹顶还没建（沉浸度 = 0）时由场景在提交成功后记录，等 [sync] 建穹顶时直接用新图；
     * 已建好就只换材质贴图，不重建实体。
     *
     * @param newTexture 新的银河带贴图
     */
    fun bindDomeTexture(newTexture: TextureResource): Boolean {
        val material = domeMaterial ?: return true
        return TextureBinding.bindBaseColor(material, newTexture, site = "舱内穹顶-换档")
    }

    /**
     * 让穹顶（与它的星点层）跟着**眼睛**走。与舷窗的 `PortholeSpace.followEye` 同一规则。
     *
     * ## 为什么穹顶也要跟眼
     *
     * 穹顶半径只有 [DEFAULT_SKY_RADIUS_M]（6 m），且同样用 `FRONT` 剔除只画背面。
     * 球心留在 Stage 原点、玩家走到 6 m 之外就会看到"球的另一面"，方向还会左右镜像 ——
     * 与舷窗 10 m 球是同一个几何问题（`docs/design/sky-backdrop-and-approach.md` §2.2）。
     *
     * 穹顶没建（沉浸度 = 0）时什么都不做：下一帧 [sync] 会用当前眼位建。
     *
     * @param eyeWorldM 眼睛位置（米，Stage 坐标）；量化到
     *   `SkyEyeAnchor.SNAP_METERS` 后才写，避免逐帧抖动
     */
    fun followEye(eyeWorldM: Vec3) {
        val anchor = SkyEyeAnchor.snap(eyeWorldM)
        if (!SkyEyeAnchor.needsMove(appliedEyeAnchorM, anchor)) return
        appliedEyeAnchorM = anchor
        val position = anchor.toVector3()
        listOfNotNull(dome, starPoints).forEach { entity ->
            runCatching {
                    entity.components[TransformComponent::class.java]?.setPosition(position)
                }
                .onFailure { Log.w(TAG, "sky dome 跟眼失败 -> ${it.message}") }
        }
    }

    fun sync() {
        val content = content ?: return
        val texture = starTexture ?: return
        val target = targetOpacity.coerceIn(0f, 1f)
        if (target == appliedOpacity) return

        // 0 = 完全不显示：摘掉实体，连渲染都不发生。
        // **网格与材质留着**（见 `domeMesh` 的注释）：拖回 100 时只重新挂实体，不再新建原生资源。
        if (target <= 0f) {
            detachEntities(content)
            appliedOpacity = 0f
            Log.i(TAG, "sky dome OFF")
            return
        }

        // 实体不在就（重新）建：材质与网格走缓存，实体只做 `addEntity`
        if (dome == null) createDome(content, texture)
        val material = domeMaterial ?: return
        material.setOpacity(if (target >= FULLY_OPAQUE) 1f else target)
        // 满不透明时切成 `OPAQUE`：贴图暗区渲染成纯黑天 + 星点，且零混合开销
        material.setBlendingMode(
            if (target >= FULLY_OPAQUE) BlendingMode.OPAQUE else BlendingMode.TRANSPARENT
        )

        appliedOpacity = target
        Log.i(TAG, "sky dome opacity=$target")
    }

    /**
     * 建（或重新挂上）穹顶实体。
     *
     * 球面网格、星点网格、星点材质都走缓存，只有实体是新建的 —— 0↔1 反复拖动时
     * 不再每次都做 0.5 s 级的原生网格创建，也不会泄漏（见 `domeMesh` 的注释）。
     *
     * @param texture 当前银河带贴图；材质复用时也要重设，因为中间可能换过档
     */
    private fun createDome(content: SpatialViewContent, texture: TextureResource): UnlitMaterial {
        // 材质也复用：`UnlitMaterial.create` 同样是原生资源，0↔1 一次是白扔一份
        val material =
            domeMaterial ?: createStarfieldMaterial(texture, BlendingMode.TRANSPARENT).also {
                domeMaterial = it
            }
        // 复用材质时贴图可能是旧的（穹顶关着时换过画质）：每次都对齐一次
        TextureBinding.bindBaseColor(material, texture, site = "舱内穹顶-复用材质")

        val sphereMesh =
            domeMesh ?: MeshResource.createSphere(
                SphereOption(DEFAULT_SKY_RADIUS_M).setTopology(PrimitiveSphereTopology.LATLON),
            ).also { domeMesh = it }
        val entity =
            createStarfieldEntity(
                texture = texture,
                spec = StarfieldSpec(radiusM = DEFAULT_SKY_RADIUS_M),
                material = material,
                mesh = sphereMesh,
            )
        content.addRoomEntity(entity)
        dome = entity

        // 星点：几何四边形，半径略小于银河带球（避免共面闪烁）
        catalog?.let { stars ->
            runCatching {
                // 星表换了（不再是同一份星表）就得重建网格，否则画的是旧星位
                if (starPointsMesh == null || starPointsMeshCatalog !== stars) {
                    closeQuietly(starPointsMesh, "旧星点云网格")
                    starPointsMesh =
                        createStarPointMesh(stars, DEFAULT_SKY_RADIUS_M * DOME_STAR_POINT_RATIO)
                    starPointsMeshCatalog = stars
                }
                val pointsMesh = starPointsMesh
                if (pointsMesh == null) return@runCatching
                val pointsMaterial =
                    starPointsMaterial ?: UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                        setBaseColor(Color4.WHITE)
                        setCullingMode(MaterialCullingMode.NONE)
                        setDepthWrite(false)
                        setDepthTest(true)
                        setApplyToneMapping(false)
                        setOpacity(1f)
                    }.also { starPointsMaterial = it }
                val pointEntity =
                    ModelEntity(mesh = pointsMesh, material = pointsMaterial)
                        .apply { setName("DomeStarPoints") }
                content.addRoomEntity(pointEntity)
                starPoints = pointEntity
            }
                .onFailure { Log.w(TAG, "sky dome 星点 mesh 创建失败 -> ${it.message}") }
        }

        // 建穹顶之前可能已经跟过眼（沉浸度从 0 拉起来时）：把球心补上，
        // 否则第一帧穹顶会出现在 Stage 原点、球心与眼睛差好几米
        appliedEyeAnchorM?.let { anchor ->
            val position = anchor.toVector3()
            listOfNotNull(dome, starPoints).forEach { entity ->
                runCatching { entity.components[TransformComponent::class.java]?.setPosition(position) }
            }
        }

        return material
    }
}

/** 到这个透明度就不再混合 —— 肉眼分不出差别，但省掉满屏混合开销。 */
private const val FULLY_OPAQUE = 0.99f

/**
 * 把位图注册成 GPU 贴图；失败返回 `null`（调用方降级），无论成败都会回收位图。
 *
 * ## 为什么单独一个函数
 *
 * 实测坑：大尺寸全景位图注册 GPU 资源会报
 * `INVALID_CONTENT: Client register texture resource failed`
 * （同尺寸的程序化贴图却能注册成功）。首帧与 4K/8K 切换两条路径都要走这段
 * "失败就降级 + 打全参数"的逻辑，复制两份必然有一份漏改。
 *
 * @param bitmap 已解码的位图（函数返回后一定被回收，不要再使用）
 * @param assetPath 仅用于日志（判断是哪一档出的问题）
 * @return 注册成功的贴图；失败为 null
 */
/**
 * 首帧画面需要的全部资源：星表 + 深空星表 + 一张银河带贴图。
 *
 * 为什么打成一个包：这三样必须**同时**可用（星点、深空天体、银河带是同一套坐标系的
 * 三层），分开建很容易出现"换了贴图但星表还是旧的"这类错位。
 *
 * @param panorama 舞台持有的银河带贴图（GPU 资源，池子在 `com.pico.spatial.runtime` 里）
 * @param catalog 真实星表；`null` = 加载失败，星点层退回程序化
 * @param deepSky 深空星表；`null` = 少了星系/星云/星团这一层，其余照常
 * @param quality 这张贴图对应的画质档（切档逻辑据此判断"要不要重新加载"）
 */
private class StageAssets(
    val panorama: HomePanorama<TextureResource>,
    val catalog: StarCatalog?,
    val deepSky: DeepSkyCatalog?,
    /**
     * 这张贴图**实际**生效的档位（降级时与玩家选择的档位不同）。
     *
     * 换档成功后同样要替换：`content` lambda 每次重组都会读它去 `markApplied`，
     * 留成首帧的值会把"已生效档位"改回旧的。
     */
    var quality: SkyPanoramaQuality,
    val windowMeshes: WindowMeshTransfer<MeshResource>? = null,
) {
    val skyTexture: TextureResource get() = panorama.current

    fun releaseUnusedMeshes() {
        windowMeshes?.clear()
    }

    /**
     * 首帧的"已生效档位"是否已经报过一次。
     *
     * 存在的理由：`content` lambda 每次重组都会重跑，而 `markApplied` 既会覆盖
     * `appliedQuality` 又会清空降级说明。只报第一次，后续由换档链路自己维护。
     * 谁写：`UniverseStage` 的 content lambda（唯一一处）；谁读：同一处。
     */
    var appliedQualityReported: Boolean = false
}

// 显存至多多保留当前档的一张图。低内存、切换画质或恢复失败时退回原加载路径。
private val mediaSky = MediaReturnSlot(::releaseReturnAssets)

private fun releaseReturnAssets(assets: StageAssets) {
    assets.releaseUnusedMeshes()
    closeSkyTexture(assets.skyTexture)
}

internal fun releaseMediaReturnSky() = mediaSky.clear()

/**
 * 一次贴图加载的结果。
 *
 * 为什么要把"实际档位"带出来：4K 失败会降级到 2K，此时**请求的档位**（玩家选的）
 * 与**生效的档位**不是同一个。设置页要能同时显示两者，否则玩家只看到一句
 * "注册失败"却不知道画面现在到底是多少分辨率。
 *
 * @param texture 已注册的 GPU 贴图（所有权交给调用方，用完要 `close()`）
 * @param requested 发起加载时的选择，用于判断异步回执是否仍有效
 * @param quality 真正加载成功的档位
 */
internal class SkyTextureLoad<T : Any>(
    val texture: T,
    val requested: SkyPanoramaQuality,
    val quality: SkyPanoramaQuality,
) {
    val degraded: Boolean get() = quality != requested

    fun isCurrent(selected: SkyPanoramaQuality): Boolean = requested == selected
}

/**
 * 要尝试的档位顺序：**请求的档位 → 2K 兜底**。
 *
 * 请求本身就是 2K 时只试一次（否则会对着同一个文件重试两遍）。
 * 抽成纯函数：冷启动与热切换两条路径都要用它，复制两份必然有一份漏改。
 *
 * @param requested 玩家/默认逻辑选中的档位
 * @return 依次尝试的档位
 */
private fun skyQualityAttempts(requested: SkyPanoramaQuality): List<SkyPanoramaQuality> =
    if (requested == FALLBACK_SKY_QUALITY) listOf(requested) else listOf(requested, FALLBACK_SKY_QUALITY)

/**
 * GPU 注册超过这个毫秒数就记一行警告（[loadSkyTextureWithFallback]）。
 *
 * 500 ms 是"肉眼能看出停顿"的下限，也是本站 `preset` 计时判据（800 ms）留出一档余量的位置：
 * 低于它属于正常路径噪声，不必进日志；高于它才需要和 BUG-0213 的实测值对齐。
 */
private const val SLOW_SKY_TEXTURE_CREATE_MS = 500L

/**
 * 按 [skyQualityAttempts] 依次尝试加载，第一档成功即停。
 *
 * `inline` 是故意的：调用点决定**解码与 GPU 注册**在哪个线程做。
 * 冷启动与热切换都把两步包进 `Dispatchers.IO`（KB C50：`TextureResource.create` 可以在后台线程调用，
 * 主线程只 `setBaseColorTexture` + `close(旧图)`）。2026-11-27 实测：4K 的 `create`
 * 留在主线程会把整帧卡住 1.2–6.6 s（BUG-0213）。
 *
 * @param requested 优先尝试的档位
 * @param load 把一档做成已注册的贴图；返回 null = 这一档失败（函数会继续试下一档）。
 *             `createSkyTexture` 负责回收位图，所以这里不要把位图的回收写在别处
 * @return 成功时为 [SkyTextureLoad]；全部失败返回 null（调用方退回程序化星空）
 */
private inline fun loadSkyTextureWithFallback(
    requested: SkyPanoramaQuality,
    load: (SkyPanoramaQuality) -> TextureResource?,
): SkyTextureLoad<TextureResource>? {
    for (quality in skyQualityAttempts(requested)) {
        if (quality != requested) {
            Log.w(TAG, "MILKYWAY: ${requested.title} 不可用，降级到 ${quality.title}")
        }
        val texture = load(quality) ?: continue
        return SkyTextureLoad(texture, requested = requested, quality = quality)
    }
    return null
}


/**
 * 准备首帧资源。**每个 editor 只调用一次**（调用点由 `LaunchedEffect(editor)` 驱动）。
 *
 * ## 为什么强调"只调一次"
 *
 * `SpatialView` 的 content lambda 每次重组都会重跑。以前这里面的解码与
 * `TextureResource.create` 就写在 lambda 里，实测启动阶段跑了 2 次 →
 * 多注册一张 33 MB 的贴图且旧的那张没人关。池子在系统服务里（KB C30），
 * GC 不会回收，于是每重跑一次就少一份余量。
 *
 * ## 降级策略
 *
 * 银河带读不到 → 程序化星空（`createStarMapTexture`），保证不会黑屏；
 * 星表读不到 → 只有银河带没有几何星点；深空星表读不到 → 少了那一层。
 *
 * @param context 读 assets 用
 */
private fun prepareStageAssets(context: Context, requested: SkyPanoramaQuality): StageAssets {
    // 数据来自 assets 里的真实星表（HYG v4.1，约 9200 颗 6.5 等内的星，
    // 见 docs/astronomy/）；读不到时降级为程序化星空，不会黑屏。
    val start = System.nanoTime()
    val catalog = StarCatalog.load(context)
    val starsReady = System.nanoTime()
    com.spacetraveler.universe.adapter.prepareCentralGlarePixels()
    val glareReady = System.nanoTime()
    if (catalog == null) {
        Log.w(TAG, "STAR-CATALOG: 星表加载失败，星空降级为程序化生成")
    }
    // 深空天体（星系 / 星云 / 星团 / 星系团）：飞行的"目标"。
    // 读不到只是少了这一层，星空与飞行照常。
    val deepSky = DeepSkyCatalog.load(context)
    Log.i(TAG, "SKY-ASSETS: 星表=${(starsReady - start) / 1_000_000}ms " +
        "光晕像素=${(glareReady - starsReady) / 1_000_000}ms 深空表=${(System.nanoTime() - glareReady) / 1_000_000}ms")

    // 银河带优先用真实观测全景（ESO / Brunier，CC BY 4.0，
    // 见 docs/architecture/ADR-0007-realistic-starfield.md 与
    // tools/eso/SOURCE.md）。它在构建期已重投影到赤道等距柱状投影，
    // 与星表恒星同一套坐标，所以不会错位。
    //
    // 按玩家上次选的档位准备首帧。
    // 切换在组合侧的 `LaunchedEffect` 里做，这里只负责首帧别黑屏。
    //
    // 4K / 8K 解码或注册失败时自动降到 2K（`loadSkyTextureWithFallback`）：
    // 以前失败就直接退成程序化星空，观感落差过大，而且只有 logcat 里一行是看不出来的。
    //
    // 注意：程序化贴图里**必须**同时烘入星点。试过只画银河带（星点全交给几何 mesh），
    // 结果 `TextureResource.create` 报 `INVALID_CONTENT: Client register texture resource failed`——
    // 片内几乎全透明的位图注册不上，进程直接崩溃。
    // 在 IO 协程内逐档尝试，完整结果一次性交给场景。
    val loaded =
        loadSkyTextureWithFallback(requested) { quality ->
            loadHomeGalaxyPanorama(context, quality.assetPath)
                ?.let { bitmap -> createSkyTexture(bitmap, quality.assetPath) }
        }
    val skyTexture =
        loaded?.texture
            ?: run {
                Log.w(TAG, "MILKYWAY: ${requested.title} 与兜底档都不可用，回退到程序化星空")
                createFallbackSkyTexture(catalog)
            }
    return StageAssets(
        panorama = HomePanorama(skyTexture, ::holdSkyTexture, ::closeSkyTexture),
        catalog = catalog,
        deepSky = deepSky,
        quality = loaded?.quality ?: requested,
    )
}

/**
 * 程序化星空兜底贴图：**逐档降分辨率**，直到注册成功。
 *
 * ## 为什么不能只有一档
 *
 * `TextureResource.create` 在空间渲染池余量不足时抛
 * `ResourceLoadingException{NO_MEMORY}`（KB C30）。默认的 1024 × 512 + mipmap 约 2.7 MB，
 * 实测在池子只剩 1.68 MB 时直接抛异常 —— 而它是 `prepareStageAssets` 的最后一道兜底，
 * **抛出来就是启动崩溃**（2026-11-02 模拟器实测：
 * `prepareStageAssets` → `createStarMapTexture` → NO_MEMORY → 主线程 FATAL）。
 *
 * 512 × 256 只有约 0.7 MB，在同样余量下能注册成功。代价只是银河带糊一点 ——
 * 比"进不去应用"好得多。
 *
 * ## 两档都失败时仍然抛出
 *
 * 没有贴图就建不出星空材质，再退回只会得到黑屏 + 更难查的日志。所以保留异常，
 * 但会在日志里说清"该冷启动模拟器"（`tools/emulator/restart-clean.ps1`）。
 *
 * @param catalog 星表；`null` 时用纯程序化星空
 * @return 注册成功的贴图（调用方负责 `close()`）
 */
private fun createFallbackSkyTexture(catalog: StarCatalog?): TextureResource {
    var lastError: Throwable? = null
    for ((widthPx, heightPx) in FALLBACK_SKY_TEXTURE_SIZES) {
        val created =
            runCatching {
                    createStarMapTexture(
                        catalog = catalog,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        includeStars = true,
                    )
                }
                .onSuccess { Log.i(TAG, "MILKYWAY: 程序化星空兜底已注册 ${widthPx}x$heightPx") }
                .onFailure { error ->
                    lastError = error
                    Log.w(
                        TAG,
                        "MILKYWAY: 程序化星空 ${widthPx}x$heightPx 注册失败 -> ${error.message}",
                    )
                }
                .getOrNull()
        if (created != null) return created
    }
    Log.e(
        TAG,
        "MILKYWAY: 所有兜底尺寸都注册失败 —— 空间渲染池已耗尽（KB C30）。" +
            "请用 tools/emulator/restart-clean.ps1 无快照冷启动模拟器后重试",
    )
    throw lastError ?: IllegalStateException("程序化星空贴图全部注册失败")
}

/**
 * 兜底贴图的尺寸尝试顺序（宽 × 高）。
 *
 * 第一档是项目默认（`STAR_MAP_WIDTH_PX` × `STAR_MAP_HEIGHT_PX`），第二档是它的四分之一
 * （约 0.7 MB 显存）—— 池子只剩 1–2 MB 时这是唯一还能注册上的量级。
 */
private val FALLBACK_SKY_TEXTURE_SIZES: List<Pair<Int, Int>> =
    listOf(STAR_MAP_WIDTH_PX to STAR_MAP_HEIGHT_PX, 512 to 256)

/**
 * 释放一张不再用的银河带贴图。
 *
 * 为什么单独一个函数：`close()` 在平台已经回收过这张图（例如舞台先一步拆掉）时会抛，
 * 而释放路径上抛异常会把后面的清理一起打断。
 *
 * @param texture 要释放的贴图；`null` 直接返回
 */
private fun closeSkyTexture(texture: TextureResource?) {
    if (texture == null) return
    // 带上身份哈希：这张图的引用还可能被别人持有（BUG-0084 两次复现都是"关掉之后又被绑回去"），
    // 出问题时日志里必须能把"谁被关了"和事后那条"换贴图被拒"对上。
    val identity = System.identityHashCode(texture)
    // **必须延迟关闭**（BUG-0237）：`onDispose` 关图时，平台可能还有一条
    // `setBaseColorTexture` 的写入协程排队未执行；那条协程在 Job 取消后恢复，
    // 撞到已关闭的贴图会抛到未捕获处理器，直接打死进程（2026-12-02 出舱实测）。
    // `retire` 把 `close()` 推迟 200 ms，让排队的写入先落地。
    TextureBinding.retire(texture, site = "舱内银河带")
    Log.i(TAG, "MILKYWAY: 已排入退役队列 identity=$identity（延迟关闭，避免与排队中的贴图写入相撞）")
}

/**
 * 关掉一个不再用的网格资源，失败只记日志。
 *
 * 与 `closeSkyTexture` 同理：`close()` 在资源已被平台回收时（舞台先一步拆掉）会抛，
 * 释放路径上抛异常会把后面的清理一起打断，所以包一层。
 *
 * @param mesh 要释放的网格；`null` 直接返回（未建过 / 已经关过）
 * @param label 日志里的中文名，用来分清是哪一份网格
 */
private fun closeQuietly(mesh: MeshResource?, label: String) {
    if (mesh == null) return
    runCatching { mesh.close() }
        .onFailure { Log.w(TAG, "释放$label 失败 -> ${it.message}") }
}

/**
 * 关掉一个不再用的材质资源，失败只记日志。
 *
 * 材质同样是原生资源（不在应用堆里，GC 不会回收），0↔1 反复建而不关就是泄漏。
 *
 * @param material 要释放的材质；`null` 直接返回
 * @param label 日志里的中文名
 */
private fun closeQuietly(material: UnlitMaterial?, label: String) {
    if (material == null) return
    runCatching { material.close() }
        .onFailure { Log.w(TAG, "释放$label 失败 -> ${it.message}") }
}

/** 整个航程共享这一张，即使窗面暂时全部改用程序化天图，也要等换档或拆场才释放。 */
private fun holdSkyTexture(texture: TextureResource): Boolean {
    val id = System.identityHashCode(texture)
    return runCatching {
        texture.toGlobal()
        check(texture.valid)
    }.onSuccess {
        Log.i(TAG, "SKY-HOME: 保留全景 identity=$id")
    }.onFailure {
        Log.w(TAG, "SKY-HOME: 无法保留全景 identity=$id", it)
    }.isSuccess
}

private fun createSkyTexture(bitmap: Bitmap, assetPath: String): TextureResource? =
    try {
        val startedMs = SystemClock.elapsedRealtime()
        com.spacetraveler.platform.ResourceSubmissions.register("Panorama") { TextureResource.create(bitmap) }.also {
            Log.i(TAG, "MILKYWAY: 贴图已注册 $assetPath ${bitmap.width}x${bitmap.height} 线程=${Thread.currentThread().name}")
            // 注册耗时按线程记账（BUG-0213）：热切换与冷启动均走 IO；判据是"慢的那次在哪个线程"。
            val costMs = SystemClock.elapsedRealtime() - startedMs
            if (costMs >= SLOW_SKY_TEXTURE_CREATE_MS) {
                Log.w(
                    TAG,
                    "SKY-QUALITY: 贴图注册偏慢 ${costMs}ms 档=$assetPath 线程=${Thread.currentThread().name}",
                )
            }
        }
    } catch (t: Throwable) {
        Log.w(
            TAG,
            "MILKYWAY: 贴图注册失败 $assetPath -> ${t.message} " +
                "size=${bitmap.width}x${bitmap.height} config=${bitmap.config} " +
                "hasAlpha=${bitmap.hasAlpha()} bytes=${bitmap.allocationByteCount}",
        )
        null
    } finally {
        if (!bitmap.isRecycled) bitmap.recycle()
    }

/** 穹顶星点球半径相对银河带球半径的比例
 * （0.995 时相差 3 cm，避免 z-fighting）。 */
private const val DOME_STAR_POINT_RATIO = 0.995f

private const val TAG = "SpaceTraveler"

/** 指针事件日志上限（前 N 条）。 */
private const val POINTER_LOG_LIMIT = 6

