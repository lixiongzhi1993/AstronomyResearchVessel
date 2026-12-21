package com.spacetraveler.starmap.immersive.adapter

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.flight.PadDeflection
import com.spacetraveler.frame.FrameDataGate
import com.spacetraveler.platform.setSurfaceInteractive
import com.spacetraveler.starmap.immersive.ImmersiveHudAction
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.pointer.PointerCursorStyle
import com.spacetraveler.starmap.immersive.ImmersiveBillboardFrame
import com.spacetraveler.starmap.immersive.ImmersiveMenuLayout
import com.spacetraveler.starmap.immersive.ImmersiveChartParams
import com.spacetraveler.starmap.immersive.ImmersiveChartScene
import com.spacetraveler.starmap.immersive.ImmersiveCell
import com.spacetraveler.starmap.immersive.ImmersiveGeometry
import com.spacetraveler.starmap.immersive.ImmersiveDisk
import com.spacetraveler.starmap.immersive.ImmersiveSurface
import com.spacetraveler.starmap.immersive.ImmersiveField
import com.spacetraveler.starmap.immersive.ImmersiveFieldView
import com.spacetraveler.starmap.immersive.ImmersiveFogColor
import com.spacetraveler.starmap.immersive.ImmersiveHud
import com.spacetraveler.starmap.immersive.ImmersiveHudLayout
import com.spacetraveler.starmap.immersive.ImmersiveHudPose
import com.spacetraveler.starmap.immersive.ImmersiveHudTab
import com.spacetraveler.starmap.immersive.ImmersivePreview
import com.spacetraveler.starmap.immersive.ImmersivePreviewKind
import com.spacetraveler.starmap.immersive.ImmersiveSceneFog
import com.spacetraveler.starmap.immersive.ImmersiveSceneSelection
import com.spacetraveler.starmap.immersive.ImmersiveShellVisibility
import com.spacetraveler.starmap.immersive.ImmersiveTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * 沉浸式立方体星图的**实体层**（组合根：把一帧 `ImmersiveChartScene` 变成场景里的实体）。
 *
 * ## 结构
 *
 * ```
 * rigRoot（锚点在立方体中心，局部坐标 = 立方体本地坐标）
 * ├── cubeBars      8 个顶点的 5 cm 直角线段（换参数时重建，需求星图第 12 条）
 * ├── shell         微波背景球壳（单位球 + 缩放，贴图异步）
 * ├── dots          当前层光点（换层时重建，每个点一个正对玩家的四边形）
 * ├── fog           体积雾（按形态建一次**单位**雾团，之后只写位置 / 缩放 / 透明度）
 * ├── preview       选中光圈里的星光
 * ├── systemLayer   行星系小球与轨道（预览和展开共用）
 * ├── previewSprites 星系团预览的星系贴片（同一套单位变换）
 * ├── route         航线站点与连线（站点变化时重建）
 * ├── ring          天文结构展开边界（**单位环**，每帧只写变换）
 * ├── selectionBall 选中结构本体（单位球 + 缩放；微波背景 / 天体用它）
 * ├── menu          边界圈旁的菜单（**单位片** + 光栅化贴图）
 * └── hud           立方体外的 HUD（**单位片** + 光栅化贴图）
 * ```
 *
 * ## 两条硬约束
 *
 * 1. **逐帧只写变换**。`MeshResource.createWithMeshModel` 实测 0.5–1 s / 次、
 *    `TextureResource.create` 0.8–0.9 s / 次（KB C50）：圈、菜单、HUD 全部建成单位图元。
 * 2. **包围盒必须稳定**。`replaceWithMeshModel` 的包围盒逐帧微动会慢 4–7 倍
 *    （BUG-0065 §16），所以重建一律用 [ImmersiveChartMesh.sceneBoundingBox]。
 *
 * ## 不做什么
 *
 * - 不判断"该不该画"：可见性、半径、颜色全部来自 [ImmersiveChartScene]；
 * - 不读星表、不碰会话状态（那是 `ImmersiveStarMapHost` 的事）；
 * - 不做射线拾取（模拟器没有手柄位姿，交互走调试指令，见宿主类注释）。
 */
class ImmersiveStarMapRig(
    appContext: Context,
    private val content: SpatialViewContent,
    anchorM: Vector3,
    private val scope: CoroutineScope,
) {

    /** 锚点（Stage 米）：立方体中心。 */
    private var anchorM: Vector3 = anchorM

    /** 根实体：所有图元挂在它下面，局部坐标 = 立方体本地坐标（不含内容平移）。 */
    private val rigRoot: Entity = Entity()

    /**
     * 星图**内容根**（光点 / 雾 / 选中 / 航线）。
     *
     * 每帧只写它的位置 = [ImmersiveChartScene.panM]，于是"平移星图"是真的整块内容
     * 一起平移；立方体外框与 HUD 挂在 [rigRoot] 上，不会跟着跑（HUD 属于立方体）。
     */
    private val contentRoot: Entity = Entity()

    /** 贴图集合（精灵 / 菜单 / HUD / 微波背景）。 */
    private val textures = ImmersiveChartTextures(appContext.applicationContext, scope)

    private var cubeBars: ModelEntity? = null
    private var shell: ModelEntity? = null
    private val backdrop = ImmersiveBackdrop(rigRoot, content)
    private val field = ImmersiveField()
    private val selectedField = ImmersiveField()
    private val cores = ImmersiveCloudLayer("ImmersiveCores", contentRoot, ::opaqueMaterial, ::logBuild)
    private val previewCores = ImmersiveCloudLayer("ImmersivePreviewCores", contentRoot, ::opaqueMaterial, ::logBuild)
    private var interior: ModelEntity? = null
    private val systemLayer = ImmersiveCloudLayer("ImmersiveOrbits", contentRoot, ::opaqueMaterial, ::logBuild)
    private val dots = ImmersiveCloudLayer("ImmersiveDots", contentRoot, ::createDotMaterial, ::logBuild)
    private val fog = ImmersiveCloudLayer("ImmersiveFog", contentRoot, ::createFogMaterial, ::logBuild)
    private val selectionFog = ImmersiveCloudLayer("ImmersiveSelectionFog", contentRoot, ::createFogMaterial, ::logBuild)
    private val layerSprites = ImmersiveCloudLayer("ImmersiveLayerSprites", contentRoot, ::createGalaxySpriteMaterial, ::logBuild)
    private var preview: ModelEntity? = null
    private var previewSprites: ModelEntity? = null
    private var route: ModelEntity? = null
    private var ring: ModelEntity? = null
    private var pinchSpark: ModelEntity? = null
    private var sparkMaterial: UnlitMaterial? = null
    private var selectionBall: ModelEntity? = null
    private var placeholderBall: ModelEntity? = null

    /**
     * 微波背景球壳的**选中形态**（带 Planck 贴图的那一颗球）。
     *
     * 与 [selectionBall] 分成两个实体是有意的：`setBaseColorTexture` 只能绑、不能解绑，
     * 同一个材质先画过微波背景、再拿去画天体球时贴图会**留下来**（橙红色的 CMB 花纹盖住
     * 本该是"实心天体"的球）。两个实体各用一份材质互不污染。
     */
    private var cmbBall: ModelEntity? = null
    private var menu: ModelEntity? = null
    private var hud: ModelEntity? = null

    /**
     * HUD 的**半透明黑灰背板**（2026-12-04 用户需求：HUD 背景由透明改为半透明黑灰）。
     *
     * 独立实体而不是画进 [hud] 的贴图：贴图走加法混合，深色像素只会把背景"提亮"；
     * 而材质级 `setOpacity` 的覆盖度是生效的。所以"半透明黑灰"只能靠一块几何片。
     * 它没有贴图、只有基色，因此不参与 [builtHudSignature] 的贴图重光栅化。
     */
    private var hudBackdrop: ModelEntity? = null

    /** HUD 指向光标（环形小片）与悬停高光（命中区域后面垫一层琥珀色）。 */
    private var hudCursor: ModelEntity? = null
    private var hudHover: ModelEntity? = null
    private var hudThumb: ModelEntity? = null
    private var panKnob: ModelEntity? = null
    var panDeflection = PadDeflection.CENTER
    var hudVisible = false
        private set
    var hudCurrent = false
        private set

    internal var searchPage = ChartSearchPage()
        set(value) {
            if (field != value) searchRevision++
            field = value
        }
    private var searchRevision = 0L
    private var inputStrip: Entity? = null
    private var stripShown = false

    fun bindInputStrip(panel: Entity?) {
        if (inputStrip === panel) return
        inputStrip?.removeFromParent()
        inputStrip = panel
        if (panel != null) hudBackdrop?.addChild(panel)
        positionStrip()
    }

    /** 与贴片使用同一份 UV。面板实测每像素 0.4 mm，背板自身使用米制单位。 */
    private fun positionStrip() {
        inputStrip?.components[TransformComponent::class.java]?.apply {
            val r = ImmersiveHudLayout.inputRect
            val width = r.width * ImmersiveHud.PANEL_WIDTH_M
            val scale = (width / (ImmersiveHudLayout.INPUT_WIDTH_PX * 0.0004)).toFloat()
            setScaleVector(Vector3(scale, scale, scale))
            setPosition(if (stripShown) Vector3(
                ((r.centerU - 0.5) * ImmersiveHud.PANEL_WIDTH_M).toFloat(),
                ((r.centerV - 0.5) * ImmersiveHud.PANEL_HEIGHT_M).toFloat(),
                HUD_BACKDROP_GAP_M + 0.003f,
            ) else Vector3(0f, -100f, 0f))
        }
    }

    private fun hudVisibility(show: Boolean, current: Boolean = false) {
        if (show != hudVisible) {
            hud?.setSurfaceInteractive(show, "ImmersiveHud", thicknessHalfM = 0.002f)
        }
        hudVisible = show
        hudCurrent = show && current
        val showStrip = show && hudTab == ImmersiveHudTab.SEARCH
        if (showStrip != stripShown) {
            stripShown = showStrip
            positionStrip()
        }
        hud?.showOrHide(show)
        hudBackdrop?.showOrHide(show)
        if (!hudCurrent || hudTab != ImmersiveHudTab.SETTINGS) {
            panKnob?.showOrHide(false)
            hudThumb?.showOrHide(false)
        }
    }

    private var hudCursorMaterial: UnlitMaterial? = null

    /**
     * 调试开关：只隐藏 HUD 面板本体，光标 / 悬停高光照常画（BUG-0262 §5.1 的 A/B 判据）。
     *
     * 每帧都会被 [updateHud] 读一次，所以必须存成字段而不是一次性调用。
     */
    private var hudPanelHidden: Boolean = false

    /**
     * 调试开关：HUD 面板**每帧翻转**可见性（`chart hud blink on`）。
     *
     * 为什么要它：模拟器截图管道在**批次之间**会换机位（KB C93 / BUG-0262 §6），
     * 跨批次 A/B 会混进整幅差异（实测 80%）。闪烁把两种状态压进同一次连拍，
     * 相邻帧机位相同，差异就只剩面板本身。
     */
    private var hudPanelBlink: Boolean = false

    /** 闪烁档的帧奇偶（每帧翻转，初值 true = 从"可见"开始）。 */
    private var blinkFrameParity: Boolean = true

    /**
     * 闪烁档的自动到期时刻（`System.nanoTime()` 纳秒；0 = 没开）。
     *
     * 为什么要到期：这条开关是"取证工具"，但它的表现是**玩家眼里 HUD 一直在闪**。
     * 2026-12-05 就发生过一次 —— 取证连拍完之后忘了关，用户看到星图 HUD 闪烁来报缺陷。
     * 取证需要的窗口只有几秒（一次连拍 8 帧 ≈ 2–3 s），所以给它一个硬上限：
     * 到点自动关掉并在日志里写明"到期自动关闭"，避免把取证工具留成产品缺陷。
     */
    private var blinkExpireAtNanos: Long = 0L

    /** 光标材质当前挂着的贴图：精灵被重建后要重新绑（平台对象可能已关闭）。 */
    private var boundCursorTexture: com.pico.spatial.core.ecs.resource.TextureResource? = null

    /** 可替换网格的持有者：`replaceWithMeshModel` 是 `MeshResource` 的方法。 */
    private var barsMesh: MeshResource? = null
    private var previewMesh: MeshResource? = null
    private var previewSpritesMesh: MeshResource? = null
    private var routeMesh: MeshResource? = null

    private var previewMaterial: UnlitMaterial? = null
    private var previewSpriteMaterial: UnlitMaterial? = null
    private var routeMaterial: UnlitMaterial? = null
    private var shellMaterial: UnlitMaterial? = null
    private var selectionMaterial: UnlitMaterial? = null
    private var cmbBallMaterial: UnlitMaterial? = null
    private var menuMaterial: UnlitMaterial? = null
    private var hudMaterial: UnlitMaterial? = null

    /** 上一次建的立方体棱长（米）：参数变了才重建。 */
    private var builtCubeEdgeM: Double = 0.0

    private var builtPreview: ImmersivePreview? = null
    private var previewEye: Vec3? = null
    private var builtRouteSignature: String? = null

    /** 菜单 / HUD 的内容签名：只有内容变了才重新光栅化（一次 0.8 s）。 */
    private var builtMenuSignature: String? = null

    /** 旧图更新期间仍截获面板内捏合，但不执行与屏上文字不一致的新动作。 */
    var menuVisible = false
        private set
    var menuCurrent = false
        private set
    private var builtHudSignature: String? = null

    /**
     * 菜单 / HUD 当前挂着的贴图。
     *
     * 每次内容变化都会 `TextureResource.create` 一张新图（0.8–0.9 s），旧的必须回收，
     * 但**不能在换绑的同一拍直接 close**：平台把真正写入排在线程池协程里，
     * 撞上已关闭的图会抛 `closed TextureResource` 并杀掉进程（BUG-0237 同族）。
     * 所以先换绑，再 `TextureBinding.retire` 延迟关闭。
     */
    private var menuTexture: com.pico.spatial.core.ecs.resource.TextureResource? = null
    private var hudTexture: com.pico.spatial.core.ecs.resource.TextureResource? = null

    /**
     * 菜单 / HUD 贴图的 **GPU 注册**线程（单线程、daemon）。
     *
     * ## 为什么只搬注册、不搬光栅化
     *
     * `TextureResource.create(Bitmap)` 单次 **800–919 ms**，而且**与像素数无关**（KB C50）——
     * 这是主线程停顿的全部来源。光栅化（512×288 / 768×512 的 drawText + drawRoundRect）
     * 只有几毫秒，但它要读 `ImmersiveChartScene` 这个**活的**场景对象，
     * 搬到后台就是数据竞争（航线列表可能正在被主线程改）。
     *
     * 所以分工是：主线程光栅化（几毫秒、读对象安全）→ 后台注册（0.8 s、只碰位图）→
     * 主线程换绑（指针交换）。换绑之后旧图才 `TextureBinding.retire`。
     */
    private val chartTextureRegisterExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "immersive-chart-register").apply { isDaemon = true }
        }

    /** 后台注册完成后把结果交回主线程的出口（材质换绑只能在主线程做）。 */
    private val chartTextureRegisterHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * 菜单贴图的「结果还算不算数」判据。
     *
     * 单飞 + 最新优先：一张在产时不再提交新的（避免输入 / 翻页时排一长队 0.8 s 的注册），
     * 结果回来时键已不是想要的（玩家又换了选中 / 翻了页）就丢弃 —— 绝不让旧字覆盖新字。
     */
    private val surface = ImmersiveMapTexture(chartTextureRegisterExecutor, "星图天体", opaqueMaterial())
    private val diskMap = ImmersiveMapTexture(chartTextureRegisterExecutor, "星系旋臂", additiveMaterial(Color4.WHITE))
    private val diskLayer = ImmersiveCloudLayer("ImmersiveDisk", contentRoot, { diskMap.material }, ::logBuild)
    private var surfaceKey: String? = null
    private var texturedBody = false
    private val menuTextureGate = FrameDataGate()

    /** HUD 贴图的判据（与菜单分开：两块面板各自变化，互不阻塞）。 */
    private val hudTextureGate = FrameDataGate()

    /** 当前 HUD 页（调试指令可切）。 */
    var hudTab: ImmersiveHudTab = ImmersiveHudTab.SETTINGS
        private set

    /** 当前缩放缓块的归一化位置（0 = 最下，1 = 最上；仅用于画滑块）。 */
    var zoomThumb: Double = ZOOM_THUMB_CENTER
        private set

    /** 滑块位置（只影响画出来的手柄，不触发重画；返回是否变化）。 */
    fun setZoomThumb(position: Double): Boolean {
        val clamped = position.coerceIn(0.0, 1.0)
        if (kotlin.math.abs(clamped - zoomThumb) < 1e-3) return false
        zoomThumb = clamped
        return true
    }

    /** 航线页选中的航点 id（调试指令可写；删除按钮的可用性读它）。 */
    var selectedStopId: String? = null
        private set

    /**
     * 下一次刷 HUD 时把贴图落盘（`chart hud dump`）。
     *
     * 写完自动清掉；强制重画一次，避免"内容没变所以没重建贴图"导致导不出。
     */
    var hudDumpRequested: Boolean = false

    /** 整块星图的显隐（hud-4 收起时整棵子树隐藏）。 */
    private var visible: Boolean = true

    /** 是否已经 `dispose()`（晚到的贴图回调要检查）。 */
    private var released: Boolean = false

    /** 建一次实体的累计次数（调试回执用）。 */
    private var meshBuildCount: Int = 0

    /** 最后一次建件耗时（毫秒，调试回执用）。 */
    private var lastBuildCostMs: Double = 0.0

    private var nextPart = 0

    /** 回舱时每次只建一组。未完成的子树始终隐藏，取消仍由 dispose 统一回收。 */
    internal fun buildNextPart(): Boolean {
        check(!released)
        when (nextPart++) {
            0 -> {
                rigRoot.enabled = false
                rigRoot.setName("ImmersiveStarMap")
                rigRoot.components[TransformComponent::class.java]?.setPosition(anchorM)
                contentRoot.setName("ImmersiveStarMapContent")
                rigRoot.addChild(contentRoot)
                content.addRoomEntity(rigRoot)
                textures.createSprites()
            }
            1 -> buildBars(ImmersiveChartParams.DEFAULT_CUBE_EDGE_M)
            2 -> backdrop.build()
            3 -> buildShell()
            4 -> buildSelectionBall()
            5 -> buildInterior()
            6 -> buildCmbBall()
            7 -> buildPreview()
            8 -> buildPreviewSprites()
            9 -> buildRing()
            10 -> buildMenu()
            11 -> buildHud()
            12 -> buildHudBackdrop()
            13 -> buildHudCursor()
            14 -> buildHudHover()
            15 -> buildHudThumb()
            16 -> buildPanKnob()
            else -> {
                finishAssembly()
                return true
            }
        }
        return false
    }

    private fun finishAssembly() {
        // Spatial 6.2.8 组内按背景到前景排列。反向时背板也会把发光文字压暗。
        val order = DrawOrderGroup.create()
        listOf(hudBackdrop, hudHover, hud, hudThumb, panKnob, hudCursor).forEachIndexed { index, entity ->
            entity?.components?.set(DrawOrderGroupComponent(order, index + 1))
        }
        hudVisibility(false)
        textures.startCmbLoad { texture ->
            if (released) {
                // 星图已经拆掉：这张图不会再交给任何材质，直接退役（延迟关闭）
                TextureBinding.retire(texture, "沉浸星图-CMB 晚到")
                return@startCmbLoad
            }
            // 走统一入口：贴图若在"创建"和"真正写入"之间被关掉，平台会抛
            // `closed TextureResource` 并**杀掉进程**（BUG-0237 同一族，2026-12-03 复现）。
            val material = shellMaterial
            if (material != null) {
                TextureBinding.bindBaseColor(material, texture, site = "沉浸星图-微波背景壳")
            }
            // 选中形态那一颗球有自己的材质：同一张贴图绑两份，谁也不影响谁
            cmbBallMaterial?.let { ballMaterial ->
                TextureBinding.bindBaseColor(ballMaterial, texture, site = "沉浸星图-微波背景选中球")
            }
            Log.i(TAG, "IMMERSIVE: 微波背景壳已换用 Planck 贴图")
        }
        applyVisible()
    }

    /** 显示 / 隐藏整块星图（hud-4 的「星图」开关）。 */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        if (!visible) {
            backdrop.hide()
            hudVisibility(false)
        }
        applyVisible()
        Log.i(TAG, "IMMERSIVE: ${if (visible) "放出" else "收起"}整块星图")
    }

    /** 搬到新的锚点（地板高度变化 / 玩家搬动星图桌）。 */
    fun moveTo(position: Vector3) {
        anchorM = position
        rigRoot.components[TransformComponent::class.java]?.setPosition(position)
    }

    fun orient(rotation: com.spacetraveler.math.FlightQuat) {
        rigRoot.components[TransformComponent::class.java]?.setQuaternion(Quat(rotation.x, rotation.y, rotation.z, rotation.w))
    }

    /** 切 HUD 页（调试指令 / 未来点击）。 */
    fun setHudTab(tab: ImmersiveHudTab) {
        if (hudTab == tab) return
        hudTab = tab
        hudCurrent = false
        builtHudSignature = null
    }

    /**
     * 调试用：**只隐藏 HUD 面板本体**，保留指向光标与悬停高光（BUG-0262 §5.1）。
     *
     * 与 `chart hud off` 的区别：那条把整条 `scene.hud` 置空，光标 / 悬停片一起消失。
     * 要判「面板背景到底透不透」，A/B 两侧必须只差面板本身，所以这里只拨面板实体的
     * 可见性，命中求交（`scene.hud`）与光标都不动 —— 面板隐藏时 `chart click` 仍可命中。
     *
     * @param hidden `true` = 面板不画
     */
    fun setHudPanelHidden(hidden: Boolean) {
        if (hudPanelHidden == hidden) return
        hudPanelHidden = hidden
        if (hidden) hudVisibility(false)
        Log.i(TAG, "IMMERSIVE: HUD 面板${if (hidden) "隐藏（光标保留）" else "恢复显示"}")
    }

    /**
     * 调试用：HUD 面板逐帧闪烁（BUG-0262 的取证口）。
     *
     * 模拟器的截图管道在批次之间会换机位，跨批次 A/B 得不出"只差面板"的结论。
     * 打开后每帧翻转面板可见性，连拍里就有相邻的"有 / 无"两帧，机位完全相同。
     *
     * @param enabled `true` = 每帧翻转
     */
    fun setHudPanelBlink(enabled: Boolean) {
        if (hudPanelBlink == enabled) return
        hudPanelBlink = enabled
        blinkFrameParity = true
        blinkExpireAtNanos = if (enabled) System.nanoTime() + BLINK_MAX_SECONDS * 1_000_000_000L else 0L
        Log.i(TAG, "IMMERSIVE: HUD 面板闪烁${if (enabled) "开启（逐帧翻转，最长 ${BLINK_MAX_SECONDS} s 后自动关）" else "关闭"}")
    }

    /**
     * 闪烁档到期自检（每帧一次）：超过 [BLINK_MAX_SECONDS] 就自己关掉。
     *
     * 不这样做，一次忘记关的取证会把"面板在闪"留成玩家眼里的产品缺陷（2026-12-05 实测）。
     */
    private fun expireBlinkIfDue() {
        val deadline = blinkExpireAtNanos
        if (!hudPanelBlink || deadline == 0L) return
        if (System.nanoTime() < deadline) return
        blinkExpireAtNanos = 0L
        setHudPanelBlink(false)
        Log.i(TAG, "IMMERSIVE: HUD 面板闪烁到期自动关闭（取证窗口 ${BLINK_MAX_SECONDS} s）")
    }

    /** 选中 / 取消选中航线页的某个航点。 */
    fun setSelectedStopId(id: String?) {
        if (selectedStopId == id) return
        selectedStopId = id
        builtHudSignature = null
    }

    /**
     * 每帧更新：只写变换，按签名变化才重建网格 / 贴图。
     *
     * @param scene 这一帧要画什么（立方体本地坐标）
     * @param viewerLocalM 玩家眼睛位置（立方体本地坐标）
     */
    fun frame(
        scene: ImmersiveChartScene,
        viewerLocalM: Vec3,
        menuHit: ImmersiveMenuLayout.Hit?,
        liveEye: Vec3 = viewerLocalM,
    ) {
        if (released) return
        if (!visible) return
        expireBlinkIfDue()
        applyCubeEdge(scene.clipCubeEdgeM)
        backdrop.update(liveEye, scene.clipCubeEdgeM)
        // 内容根承载平移：一次写入，光点 / 雾 / 选中 / 航线全部跟着走（需求第 9 条）
        contentRoot.components[TransformComponent::class.java]?.setPosition(scene.panM.toVector3())
        // 生成网格时要用"内容坐标"下的眼位；平移已经在内容根上，不能重复减
        val contentViewerM = viewerLocalM - scene.panM
        updateField(scene, viewerLocalM)
        updateSystem(scene, viewerLocalM)
        updateRoute(scene, contentViewerM)
        updateShell(scene)
        updateSpark(scene, contentViewerM)
        updateSelection(scene, contentViewerM)
        updateInterior(scene, viewerLocalM)
        updateMenu(scene)
        updateHud(scene, viewerLocalM)
        // 选中菜单与外侧 HUD 共用一个光标。交点已在立方体坐标系，不再叠加 pan。
        if (menuVisible && menuHit != null && scene.selection != null) {
            hudHover?.showOrHide(false)
            showCursor(menuHit.pointM, viewerLocalM, scene.selection.frame)
        }
    }

    /** 调试回执的一行状态。 */
    fun statusLine(): String =
        "实体=${meshBuildCount}件 最近建件=%.0f ms 立方体棱=%.2f m 球壳实体=%s 选中球实体=%s 微波背景球实体=%s 光点实体=%s 贴片实体=%s 面板实体=%s 背板实体=%s 闪烁=%s".format(
            lastBuildCostMs,
            builtCubeEdgeM,
            entityVisibilityText(shell),
            entityVisibilityText(if (texturedBody) selectionBall else placeholderBall),
            entityVisibilityText(cmbBall),
            entityVisibilityText(dots.entity),
            entityVisibilityText(layerSprites.entity),
            entityVisibilityText(hud),
            entityVisibilityText(hudBackdrop),
            if (hudPanelBlink) "开" else "关",
        ) + " 星场网格上传=" + (dots.uploads + fog.uploads + selectionFog.uploads + layerSprites.uploads) +
            " 轨道实体=" + entityVisibilityText(systemLayer.entity) + " 轨道上传=" + systemLayer.uploads +
            " 星系盘=" + entityVisibilityText(diskLayer.entity) + " 天体贴图=" + texturedBody +
            " 暗幕=" + backdrop.opacity + " 内壁=" + entityVisibilityText(interior) +
            " 星核上传=" + (cores.uploads + previewCores.uploads)

    /** 实体可见性一行（`null` = 还没建；`false` = 被隐藏）。 */
    private fun entityVisibilityText(entity: ModelEntity?): String = when {
        entity == null -> "未建"
        else -> runCatching {
            if (entity.components[ModelComponent::class.java]?.isVisible == true) "可见" else "隐藏"
        }.getOrDefault("未知")
    }

    /**
     * `chart probe`：实体层诊断（HUD / 光标 / 悬停高光的位置、缩放、可见性与贴图）。
     *
     * 领域层读数（`chart status` 的 `指向=…`）说明"算出了落点"，但不说明"画出来了"；
     * 模拟器截图受 C20 / C43 影响时，这张表的坐标与可见性能用来判断是
     * "实体没建 / 被隐藏 / 摆错位置" 中的哪一种。
     */
    fun probeLine(): String {
        fun describe(entity: ModelEntity?): String {
            if (entity == null) return "无"
            val transform = entity.components[TransformComponent::class.java]
            val visible = entity.components[ModelComponent::class.java]?.isVisible
            val position = transform?.position
            val scale = transform?.scaleVector
            return "pos=(%.3f, %.3f, %.3f) 尺寸=(%.3f, %.3f) 可见=%s".format(
                Locale.US,
                position?.x ?: 0f, position?.y ?: 0f, position?.z ?: 0f,
                scale?.x ?: 0f, scale?.y ?: 0f,
                visible,
            )
        }
        val rootPosition = rigRoot.components[TransformComponent::class.java]?.position
        return "根=(%.3f, %.3f, %.3f) 整块可见=%s | HUD %s | 光标 %s（贴图=%s）| 高光 %s".format(
            Locale.US,
            rootPosition?.x ?: 0f, rootPosition?.y ?: 0f, rootPosition?.z ?: 0f,
            visible,
            describe(hud),
            describe(hudCursor),
            textures.cursorTexture != null,
            describe(hudHover),
        )
    }

    /** 释放：先摘实体，再关贴图（顺序反了会让已销毁的实体还引用着旧纹理）。 */
    fun dispose() {
        if (released) return
        released = true
        // 在途的菜单 / HUD 注册：先作废代际（结果回来会被判过期并退役），再停线程与回投通道
        bindInputStrip(null)
        menuTextureGate.invalidate()
        hudTextureGate.invalidate()
        chartTextureRegisterHandler.removeCallbacksAndMessages(null)
        backdrop.dispose()
        surface.dispose()
        diskMap.dispose()
        chartTextureRegisterExecutor.shutdown()
        runCatching { content.removeRoomEntity(rigRoot) }
            .onFailure { Log.w(TAG, "IMMERSIVE: 星图根实体移除失败 -> ${it.message}") }
        // 菜单 / HUD 的图是逐次光栅化出来的，不能丢给 GC（平台对象要显式关）；
        // 走退役队列，避免与仍在排队的 `setBaseColorTexture` 写入相撞。
        TextureBinding.retire(menuTexture, "沉浸星图-菜单收尾")
        TextureBinding.retire(hudTexture, "沉浸星图-HUD收尾")
        menuTexture = null
        hudTexture = null
        runCatching { route?.destroy() }
        runCatching { routeMesh?.close() }
        runCatching { routeMaterial?.close() }
        textures.dispose()
        meshBuildCount = 0
    }

    // ------------------------------------------------------------ 各层

    /** 12 条棱：边长变化时重建（参数在设置页里可以改）。 */
    private fun applyCubeEdge(edgeM: Double) {
        if (kotlin.math.abs(edgeM - builtCubeEdgeM) < 1e-4) return
        buildBars(edgeM)
    }

    private fun buildBars(edgeM: Double) {
        val startedAt = System.nanoTime()
        // 需求星图第 12 条：6 条连续棱线不再显示，改为 8 个顶点各伸出一段 5 cm 线段
        val model = ImmersiveChartMesh.cornerBrackets(edgeM, CUBE_EDGE_COLOR) ?: return
        val box = ImmersiveChartMesh.sceneBoundingBox(edgeM)
        runCatching {
            val existing = cubeBars
            if (existing == null) {
                val mesh = MeshResource.createWithMeshModel(model, box, "ImmersiveCubeBars")
                val entity = ModelEntity(mesh = mesh, material = additiveMaterial(CUBE_EDGE_COLOR))
                entity.setName("ImmersiveCubeBars")
                rigRoot.addChild(entity)
                cubeBars = entity
                barsMesh = mesh
            } else {
                barsMesh?.replaceWithMeshModel(model, box)
            }
        }.onFailure { Log.w(TAG, "IMMERSIVE: 立方体棱建件失败 -> ${it.message}") }
        builtCubeEdgeM = edgeM
        logBuild("立方体棱", startedAt)
    }

    /** 微波背景壳：单位球 + 缩放。展开后 `shell == null` 就隐藏。 */
    private fun buildShell() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitSphere(),
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f)),
            "ImmersiveShell",
        )
        val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            // 玩家永远在壳外面：只画朝外的一面，否则近侧半球会把光点压暗一半
            setCullingMode(MaterialCullingMode.BACK)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        textures.cmbTexture?.let { texture ->
            TextureBinding.bindBaseColor(material, texture, site = "沉浸星图-壳建件")
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveShell") }
        shell = entity
        shellMaterial = material
        contentRoot.addChild(entity)
        logBuild("微波背景壳", startedAt)
    }

    /** 从外部只见远半球内壁，遮挡舱外画面。内壁与真实的三维预览共同写深度。 */
    private fun buildInterior() {
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitSphere(interior = true),
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f)), "ImmersiveInterior",
        )
        val material = opaqueMaterial().apply { setCullingMode(MaterialCullingMode.FRONT) }
        interior = ModelEntity(mesh = mesh, material = material).also {
            it.setName("ImmersiveInterior")
            contentRoot.addChild(it)
            it.showOrHide(false)
        }
    }

    private fun updateInterior(scene: ImmersiveChartScene, eye: Vec3) {
        val selection = scene.selection
        val radius = selection?.radiusM?.toFloat() ?: 0f
        if (selection == null || radius < 0.001f || selection.preview.body != null ||
            selection.preview.kind == ImmersivePreviewKind.SPHERE
        ) {
            interior?.showOrHide(false)
            previewCores.hide()
            return
        }
        val center = selection.centerM
        val view = ImmersiveFieldView(eye, scene.panM + center, radius, (scene.clipCubeEdgeM * 0.5).toFloat())
        interior?.components[TransformComponent::class.java]?.apply {
            setPosition(center.toVector3())
            setScaleVector(Vector3(radius, radius, radius))
        }
        interior?.showOrHide(true)
        if (selection.preview.system != null) return previewCores.hide()
        val points = selection.preview.points
        previewCores.update(points, view, center, fixedRadius = 1f) {
            ImmersiveStarCores(view, points.size).preview(points)
        }
    }

    /** 表面尚在烘焙时先用不透明基色，天体和微波背景分别持有材质。 */
    private fun buildSelectionBall() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitSphere(body = true),
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f)),
            "ImmersiveSelectionBall",
        )
        // SDK 6.2.8 替换最后一个引用会关闭材质。两个实体常驻同一网格，各自保留材质。
        fun ball(name: String, material: UnlitMaterial) = ModelEntity(mesh = mesh, material = material).also {
            it.setName(name)
            it.showOrHide(false)
            contentRoot.addChild(it)
        }
        selectionBall = ball("ImmersiveSelectionBall", surface.material)
        val placeholder = opaqueMaterial()
        selectionMaterial = placeholder
        placeholderBall = ball("ImmersiveBodyPlaceholder", placeholder)
        logBuild("选中球", startedAt)
    }

    /**
     * 微波背景球壳的选中形态：单位球 + Planck 贴图（跟随选中半径缩放，放大后淡出）。
     *
     * 与选中球同网格参数（单位球 + 实体缩放），只是多了一张贴图材质。
     */
    private fun buildCmbBall() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitSphere(),
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f)),
            "ImmersiveCmbBall",
        )
        val material = opaqueMaterial().apply { setCullingMode(MaterialCullingMode.BACK) }
        textures.cmbTexture?.let { texture ->
            TextureBinding.bindBaseColor(material, texture, site = "沉浸星图-微波背景选中球建件")
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveCmbBall") }
        cmbBall = entity
        cmbBallMaterial = material
        contentRoot.addChild(entity)
        // 建件即隐藏：等第一帧的 updateSelection 决定谁可见（同上，避免一帧闪）
        entity.showOrHide(false)
        logBuild("微波背景选中球", startedAt)
    }

    /**
     * 选中光圈里的预览几何：单位半径的点云（换选中时重建，之后只写变换）。
     *
     * 建成**单位半径**而不是按当前半径建：展开动画里半径每帧都在变，逐帧重建网格
     * 会直接把帧率打到个位数（KB C50）。
     */
    private fun buildPreview() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitQuad(),
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f)),
            "ImmersiveSelectionPreview",
        )
        val material = additiveMaterial(Color4.WHITE)
        (textures.starGlareTexture ?: textures.dotTexture)?.let {
            TextureBinding.bindBaseColor(material, it, site = "沉浸星图-预览星光")
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveSelectionPreview") }
        preview = entity
        previewMesh = mesh
        previewMaterial = material
        contentRoot.addChild(entity)
        logBuild("预览光点", startedAt)
    }

    /** 星系团预览里的星系贴片（单位半径，换选中时重建）。 */
    private fun buildPreviewSprites() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitQuad(),
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f)),
            "ImmersivePreviewSprites",
        )
        val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        textures.galaxyTexture?.let {
            TextureBinding.bindBaseColor(material, it, site = "沉浸星图-星系贴片")
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersivePreviewSprites") }
        previewSprites = entity
        previewSpritesMesh = mesh
        previewSpriteMaterial = material
        contentRoot.addChild(entity)
        logBuild("预览星系贴片", startedAt)
    }

    /** 边界圈：单位环（外半径 1）。 */
    private fun buildRing() {
        val startedAt = System.nanoTime()
        val model = ImmersiveChartMesh.unitRing(RING_COLOR) ?: return
        val mesh = MeshResource.createWithMeshModel(
            model,
            BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 0.02f)),
            "ImmersiveBoundaryRing",
        )
        val entity = ModelEntity(mesh = mesh, material = additiveMaterial(RING_COLOR))
        entity.setName("ImmersiveBoundaryRing")
        ring = entity
        contentRoot.addChild(entity)
        logBuild("边界圈", startedAt)
    }

    /** 菜单：单位片 + 光栅化贴图（内容变化时换贴图）。 */
    private fun buildMenu() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitQuad(),
            BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)),
            "ImmersiveMenu",
        )
        val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveMenu") }
        menu = entity
        menuMaterial = material
        contentRoot.addChild(entity)
        logBuild("菜单片", startedAt)
    }

    /** 立方体外 HUD：单位片 + 光栅化贴图（两页）。 */
    private fun buildHud() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitQuad(),
            BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)),
            "ImmersiveHud",
        )
        // 背景全透明（2026-12-04 修订，第三次改通路）：三条候选通路里先试**加法混合**（BUG-0262）。
        // 依据：`chart hud dump` 导出的 PNG 黑底 alpha=0，而 TRANSPARENT 通道把 alpha=0 画成不透明黑、
        // MASKED 通道的贴图 alpha 在运行时等价于全 1（KB C94），两条都拿不到"透"。加法混合不读 alpha：
        // 黑底加 0 等于不加光，等价于"什么都不画"，只是亮色笔画会被背景亮度抬高。
        val material = UnlitMaterial.create(HUD_BLENDING_MODE).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveHud") }
        hud = entity
        hudMaterial = material
        rigRoot.addChild(entity)
        logBuild("HUD 片", startedAt)
    }

    /**
     * HUD 的**半透明黑灰背板**（2026-12-04 用户需求；2026-12-05 修覆盖度通路）。
     *
     * 材质参数为什么是这一组：
     * - **颜色走顶点色**（RGB = 黑灰）、**覆盖度走材质级 `setOpacity`**。2026-12-05 用户截图实测：
     *   顶点 alpha 写 0.62 时整片被画成**不透明灰板**（面板区域亮度恒 ≈86、背景结构被抹平），
     *   即"半透明灰背景被当成了前景"（BUG-0268）。这与 BUG-0262 的结论同一族：
     *   这条 `UnlitMaterial(TRANSPARENT)` 通路上，**只有材质级 opacity 决定覆盖度**，
     *   贴图 alpha 与顶点 alpha 都不参与；
     * - 颜色仍不能写材质基色：实测（BUG-0263）无贴图的 `UnlitMaterial` 忽略 `setBaseColor`，
     *   整片会按白画；顶点色 RGB 是这条通路上唯一生效的颜色入口；
     * - `TRANSPARENT` 覆盖整片：只有它能"压暗"背景（`ADD` 只能加亮）；
     * - `setDepthWrite(false)`：背板是薄片，写深度会把"本该透出来的星图"遮成黑块；
     * - `setApplyToneMapping(false)`：与面板一致，否则平台默认映射会把设色压暗（KB C56）。
     *
     * 位置在面板法线**后方** [HUD_BACKDROP_GAP_M]，由 [updateHud] 每帧写。
     */
    private fun buildHudBackdrop() {
        val startedAt = System.nanoTime()
        val model = ImmersiveChartMesh.hudBackdrop(
            widthM = ImmersiveHud.PANEL_WIDTH_M,
            heightM = ImmersiveHud.PANEL_HEIGHT_M,
            cornerRadiusM = HUD_BACKDROP_CORNER_RADIUS_M,
            color = HUD_BACKDROP_VERTEX_COLOR,
        )
        if (model == null) {
            Log.w(TAG, "IMMERSIVE: HUD 背板网格建不出来（圆角矩形参数非法）")
            return
        }
        val halfWidth = (ImmersiveHud.PANEL_WIDTH_M * 0.5).toFloat()
        val halfHeight = (ImmersiveHud.PANEL_HEIGHT_M * 0.5).toFloat()
        val mesh = MeshResource.createWithMeshModel(
            model,
            BoundingBox(
                Vector3(-halfWidth, -halfHeight, -0.001f),
                Vector3(halfWidth, halfHeight, 0.001f),
            ),
            "ImmersiveHudBackdrop",
        )
        val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            // 颜色在顶点色里（见本函数注释；贴地影子同一写法）。
            // **覆盖度必须走材质级 opacity**：顶点 alpha 在这条通路上不参与混合，
            // 写 0.62 会被画成不透明灰板（2026-12-05 实测，BUG-0277）。
            setBaseColor(Color4.WHITE)
            setOpacity(HUD_BACKDROP_OPACITY)
            // roundedRect 为每个三角形提交了两种绕序。关闭剔除会对同一像素混合两次。
            setCullingMode(MaterialCullingMode.BACK)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveHudBackdrop") }
        hudBackdrop = entity
        rigRoot.addChild(entity)
        logBuild("HUD 背板", startedAt)
    }

    /**
     * HUD 光标：一个正对面板的小片，贴环形光标贴图（加法混合，不遮挡底下的字）。
     *
     * 为什么不做成"把光标画进 HUD 贴图"：一次 `TextureResource.create` 要 0.8–0.9 s（KB C50），
     * 而光标每帧都在动 —— 必须是一个独立实体、只写变换。
     */
    private fun buildHudCursor() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitQuad(),
            BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)),
            "ImmersiveHudCursor",
        )
        val material = UnlitMaterial.create(BlendingMode.ADD).apply {
            // 基色固定白：琥珀色已经烘进贴图（挂贴图后基色不参与输出，染琥珀会变成
            // "琥珀 × 琥珀"的暗橙；写白无论生效与否都不改变贴图颜色）
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        textures.cursorTexture?.let {
            TextureBinding.bindBaseColor(material, it, site = "沉浸星图-HUD光标")
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveHudCursor") }
        hudCursor = entity
        hudCursorMaterial = material
        rigRoot.addChild(entity)
        logBuild("HUD 光标片", startedAt)
    }

    /**
     * HUD 悬停高光：命中标签页 / 按钮时，在它后面垫一层很淡的琥珀色。
     *
     * 内容不变、只换位置与尺寸，所以不需要重光栅化（也不会触发 0.8 s 的贴图创建）。
     */
    /** 滑块手柄：与 HUD 悬停高光同一套加法材质，拖动时只写变换。 */
    private fun buildHudThumb() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitQuad(),
            BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)),
            "ImmersiveHudZoomThumb",
        )
        val material = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(Color4(1f, 0.86f, 0.42f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveHudZoomThumb") }
        hudThumb = entity
        rigRoot.addChild(entity)
        logBuild("HUD 滑块手柄", startedAt)
    }

    /** 轮盘手柄固定网格，半径取盘面 18%，与平板飞行轮盘一致。 */
    private fun buildPanKnob() {
        val model = ImmersiveChartMesh.hudBackdrop(1.0, 1.0, 0.5, Color4(1f, 0.58f, 0.075f, 1f)) ?: return
        val mesh = MeshResource.createWithMeshModel(
            model, BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)), "ImmersivePanKnob",
        )
        val material = additiveMaterial(Color4.WHITE).apply { setCullingMode(MaterialCullingMode.BACK) }
        panKnob = ModelEntity(mesh = mesh, material = material).also {
            it.setName("ImmersivePanKnob")
            rigRoot.addChild(it)
        }
    }

    private fun applyPanKnob(pose: ImmersiveHudPose) {
        val pad = ImmersiveHudLayout.panPadRect()
        val radius = (pad.width * ImmersiveHud.PANEL_WIDTH_M * 0.5).toFloat()
        val size = 0.36f * radius
        val travel = radius - size * 0.5f
        val center = pose.centerM +
            pose.right * ((pad.centerU - 0.5) * ImmersiveHud.PANEL_WIDTH_M + panDeflection.x * travel).toFloat() +
            pose.up * ((pad.centerV - 0.5) * ImmersiveHud.PANEL_HEIGHT_M + panDeflection.y * travel).toFloat() +
            pose.normal * HOVER_LIFT_M
        panKnob?.components[TransformComponent::class.java]?.apply {
            setPosition(center.toVector3())
            setQuaternion(quatOf(pose.right, pose.up, pose.normal))
            setScaleVector(Vector3(size, size, 1f))
        }
        panKnob?.showOrHide(true)
    }

    private fun buildHudHover() {
        val startedAt = System.nanoTime()
        val mesh = MeshResource.createWithMeshModel(
            ImmersiveChartMesh.unitQuad(Color4(0.08f, 0.042f, 0.008f, 1f)),
            BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)),
            "ImmersiveHudHover",
        )
        val material = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.BACK)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveHudHover") }
        hudHover = entity
        rigRoot.addChild(entity)
        logBuild("HUD 悬停片", startedAt)
    }

    /** 内容根承担平移，批次承担缩放。雾、微光和星表共用同一裁剪盒与眼位。 */
    private fun updateField(scene: ImmersiveChartScene, eye: Vec3) {
        val half = (scene.clipCubeEdgeM * 0.5).toFloat()
        val layer = ImmersiveFieldView(
            eye, scene.panM, scene.layerZoom, half,
            cut = scene.lock?.cell?.relativeTo(Vec3.ZERO, scene.layerZoom),
            focus = scene.selection?.focus,
        )
        field.prepare(scene.fog)
        // 只在有星表目标的层补微光，避免空层、坍缩回壳后残留。
        val stars = if (scene.dots.isEmpty()) emptyList() else field.stars
        val targets = if (scene.system == null) scene.dots else emptyList()
        cores.update(targets, layer, additional = stars, fixedRadius = half * 1.2f, coarseClip = true) {
            ImmersiveStarCores(layer, targets.size + stars.size).field(targets, stars)
        }
        dots.update(scene.dots, layer, additional = stars) {
            ImmersiveChartMesh.dotCloud(scene.dots, stars, layer)
        }
        layerSprites.update(scene.layerSprites, layer) {
            ImmersiveChartMesh.sceneSprites(scene.layerSprites, layer)
        }
        updateFog(fog, field, scene.fog, layer, scene.lock?.cell)
        val selected = scene.selection?.fog
        if (selected == null) {
            selectionFog.hide()
        } else {
            selectedField.prepare(selected)
            updateFog(selectionFog, selectedField, selected, layer)
        }
        val selectedDisk = if (selected == null) null else selectedField.disk
        val disk = selectedDisk ?: field.disk
        // 行星系预览前景不能叠加父星系盘的银心，外围星场继续显示。
        if (disk == null || scene.selection?.preview?.system != null) {
            diskLayer.hide()
            diskMap.clear()
        } else {
            val volume = if (selectedDisk != null) requireNotNull(selected) else scene.fog
            val key = disk.seed.toString()
            if (!volume.visible || volume.radiusM < 0.001 ||
                !diskMap.request(key, ImmersiveDisk.SIDE, ImmersiveDisk.SIDE, disk::pixels)
            ) return diskLayer.hide()
            val view = ImmersiveFieldView(eye, scene.panM + volume.centerM, volume.radiusM.toFloat(), half)
            diskLayer.update(listOf(disk.seed), view, volume.centerM, volume.opacity, fixedRadius = 1.415f) {
                ImmersiveChartMesh.disk(disk, view)
            }
        }
    }

    private fun updateFog(
        layer: ImmersiveCloudLayer,
        samples: ImmersiveField,
        volume: ImmersiveSceneFog,
        chart: ImmersiveFieldView,
        cut: ImmersiveCell? = null,
    ) {
        if (!volume.visible || volume.radiusM <= 0.0) return layer.hide()
        val view = ImmersiveFieldView(
            chart.eye, chart.offset + volume.centerM, volume.radiusM.toFloat(), chart.half, volume.fitInside,
            cut = cut?.relativeTo(volume.centerM, volume.radiusM.toFloat()),
            focus = if (volume.fitInside) null else chart.focus,
        )
        layer.update(samples.clouds, view, volume.centerM, volume.opacity) {
            ImmersiveChartMesh.fogVolume(samples.clouds, view)
        }
    }

    private fun updateSystem(scene: ImmersiveChartScene, eye: Vec3) {
        val preview = scene.selection?.takeIf { it.preview.system != null }
        val system = preview?.preview?.system ?: scene.system ?: return systemLayer.hide()
        val center = preview?.centerM ?: Vec3.ZERO
        val scale = preview?.radiusM?.toFloat() ?: scene.layerZoom
        if (scale < 0.001f) return systemLayer.hide()
        val view = ImmersiveFieldView(eye, scene.panM + center, scale, (scene.clipCubeEdgeM * 0.5).toFloat(),
            focus = if (preview == null) scene.selection?.focus else null)
        systemLayer.update(system.balls, view, center, additional = system.orbits, fixedRadius = system.extent) {
            ImmersiveSystemMesh(view).build(system)
        }
    }

    private fun opaqueMaterial() = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(Color4.WHITE)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(true)
        setDepthTest(true)
        setApplyToneMapping(false)
    }

    /** 航线层：站点 / 状态变化才重建。 */
    private fun updateRoute(scene: ImmersiveChartScene, viewerLocalM: Vec3) {
        if (scene.routeNodes3D.isEmpty() && scene.ship == null && scene.waypointDraft == null && route == null) return
        val signature = buildString {
            append(scene.panM).append(scene.waypointDraft).append(scene.clipCubeEdgeM)
            fun quantized(p: Vec3, scale: Int) {
                append('|').append((p.x * scale).toInt()).append(',').append((p.y * scale).toInt())
                    .append(',').append((p.z * scale).toInt())
            }
            scene.ship?.let { quantized(it.positionM, 1000) }
            quantized(viewerLocalM, 30)
            for (node in scene.routeNodes3D) {
                append('|').append(node.positionM).append(node.stop.id).append(node.state).append(node.transitTarget)
            }
        }
        if (signature != builtRouteSignature) {
            val model = ImmersiveChartMesh.routeCloud(scene, viewerLocalM)
            if (model == null) {
                route?.showOrHide(false)
            } else {
                val box = ImmersiveChartMesh.sceneBoundingBox(scene.clipCubeEdgeM)
                val existing = route
                if (existing == null) {
                    val material = additiveMaterial(Color4.WHITE).apply { setDepthTest(false) }
                    val mesh = MeshResource.createWithMeshModel(model, box, "ImmersiveRoute")
                    val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ImmersiveRoute") }
                    routeMaterial = material
                    route = entity
                    routeMesh = mesh
                    contentRoot.addChild(entity)
                } else {
                    routeMesh?.replaceWithMeshModel(model, box)
                }
            }
            route?.showOrHide(model != null)
            builtRouteSignature = signature
        }

    }

    /** 微波背景壳：壳态才显示；选中 CMB 时由选中球接手；放大后按 [ImmersiveShellVisibility] 淡出。 */
    private fun updateShell(scene: ImmersiveChartScene) {
        val shellScene = scene.shell ?: run {
            this.shell?.showOrHide(false)
            return
        }
        val transform = shell?.components[TransformComponent::class.java] ?: return
        transform.setPosition(shellScene.centerM.toVector3())
        transform.setScaleVector(Vector3(shellScene.radiusM.toFloat(), shellScene.radiusM.toFloat(), shellScene.radiusM.toFloat()))
        transform.setQuaternion(Quat.identity())
        // 放大后球壳必须消失：不透明度写在材质上，低到阈值以下直接整块不画
        shellMaterial?.let { material -> runCatching { material.setOpacity(shellScene.opacity) } }
        shell?.showOrHide(ImmersiveShellVisibility.visible(shellScene.opacity))
    }

    /** 选中球 + 边界圈 + 光圈内预览：位置 / 朝向 / 缩放全部每帧写。 */
    /** 单独一块常驻小面片，只在格内星空被截断后显现。放大阶段退给目标预览。 */
    private fun updateSpark(scene: ImmersiveChartScene, viewer: Vec3) {
        val lock = scene.lock
        if (lock == null || lock.spark <= 0f) {
            pinchSpark?.showOrHide(false)
            return
        }
        val entity = pinchSpark ?: run {
            val mesh = MeshResource.createWithMeshModel(
                ImmersiveChartMesh.unitQuad(),
                BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)), "ImmersivePinchSpark",
            )
            val material = createDotMaterial()
            sparkMaterial = material
            ModelEntity(mesh = mesh, material = material).also {
                it.setName("ImmersivePinchSpark")
                contentRoot.addChild(it)
                pinchSpark = it
            }
        }
        val center = lock.cell.center
        val frame = ImmersiveGeometry.billboardFacing(center, viewer)
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(center.toVector3())
            setScaleVector(Vector3(0.034f, 0.034f, 0.034f))
            setQuaternion(quatOf(frame.right, frame.up, frame.normal))
        }
        sparkMaterial?.setOpacity(lock.spark)
        entity.showOrHide(true)
    }

    private fun updateSelection(scene: ImmersiveChartScene, viewerM: Vec3) {
        val selection = scene.selection
        val ball = selectionBall
        val cmb = cmbBall
        val ringEntity = ring
        if (selection?.preview?.body == null) {
            surface.clear()
            texturedBody = false
            surfaceKey = null
        }
        if (selection == null) {
            ball?.showOrHide(false)
            placeholderBall?.showOrHide(false)
            cmb?.showOrHide(false)
            ringEntity?.showOrHide(false)
            preview?.showOrHide(false)
            previewSprites?.showOrHide(false)
            return
        }
        val isCmb = selection.structure.tier == ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND
        val body = selection.preview.body
        if (body != null) {
            val key = selection.structure.id
            texturedBody = surface.request(key, ImmersiveSurface.WIDTH, ImmersiveSurface.HEIGHT) {
                ImmersiveSurface.pixels(body, textures.globalPixels(body.planetSeed))
            }
            if (!texturedBody && surfaceKey != key) selectionMaterial?.setBaseColor(body.color.toColor4())
            surfaceKey = key
        }
        val active = when {
            isCmb && ImmersiveShellVisibility.visible(selection.ballOpacity) -> cmb
            body == null -> null
            texturedBody -> ball
            else -> placeholderBall
        }
        active?.components[TransformComponent::class.java]?.apply {
            setPosition(selection.centerM.toVector3())
            val r = selection.radiusM.toFloat()
            setScaleVector(Vector3(r, r, r))
        }
        ball?.showOrHide(active === ball)
        placeholderBall?.showOrHide(active === placeholderBall)
        cmb?.showOrHide(active === cmb)
        updatePreview(selection, viewerM)

        // 边界圈：单位环 + 朝向 + 半径
        ringEntity?.components[TransformComponent::class.java]?.apply {
            setPosition(selection.rimCenterM.toVector3())
            setQuaternion(quatOf(selection.frame.right, selection.frame.up, selection.frame.normal))
            val radius = selection.ringRadiusM.toFloat()
            setScaleVector(Vector3(radius, radius, radius))
        }
        ringEntity?.showOrHide(true)
    }

    /**
     * 光圈内的预览星光与星系贴片。
     *
     * 网格建成**单位半径**，实体缩放 = 光圈半径；于是展开动画里每帧只写变换，
     * 不重建网格。只有"换了选中结构"或"子结构加载完成（点数变了）"才重建一次。
     */
    private fun updatePreview(selection: ImmersiveSceneSelection, viewerM: Vec3) {
        val previewScene = selection.preview
        val toast = preview ?: return
        val sprites = previewSprites
        val showGeometry = previewScene.kind != ImmersivePreviewKind.SPHERE &&
            previewScene.kind != ImmersivePreviewKind.CELESTIAL_BODY && previewScene.system == null
        if (!showGeometry) {
            toast.showOrHide(false)
            sprites?.showOrHide(false)
            return
        }
        val unitViewer = (viewerM - selection.centerM) / selection.radiusM.toFloat().coerceAtLeast(0.001f)
        val lastEye = previewEye
        if (previewScene !== builtPreview || lastEye == null ||
            lastEye.normalized().distanceTo(unitViewer.normalized()) > 0.07f ||
            (unitViewer.length() < 2f && lastEye.distanceTo(unitViewer) > 0.12f)
        ) {
            val startedAt = System.nanoTime()
            previewEye = unitViewer
            val cloud = ImmersiveChartMesh.previewCloud(
                preview = previewScene,
                centerM = Vec3.ZERO,
                radiusM = 1.0,
                viewerM = unitViewer,
                opacity = 1f,
            )
            val box = BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f))
            if (cloud == null) {
                toast.showOrHide(false)
            } else {
                previewMesh?.replaceWithMeshModel(cloud, box)
                toast.showOrHide(true)
            }
            val spriteModel = ImmersiveChartMesh.previewSprites(
                preview = previewScene,
                centerM = Vec3.ZERO,
                radiusM = 1.0,
                viewerM = unitViewer,
                opacity = 1f,
            )
            if (spriteModel == null) {
                sprites?.showOrHide(false)
            } else {
                previewSpritesMesh?.replaceWithMeshModel(spriteModel, box)
                sprites?.showOrHide(true)
            }
            builtPreview = previewScene
            logBuild("选中预览 ${previewScene.kind}", startedAt)
        }
        toast.components[TransformComponent::class.java]?.apply {
            setPosition(selection.centerM.toVector3())
            val radius = selection.radiusM.toFloat()
            setScaleVector(Vector3(radius, radius, radius))
        }
        sprites?.components[TransformComponent::class.java]?.apply {
            setPosition(selection.centerM.toVector3())
            val radius = selection.radiusM.toFloat()
            setScaleVector(Vector3(radius, radius, radius))
        }
        val opacity = selection.previewOpacity.coerceIn(0f, 1f)
        runCatching { previewMaterial?.setOpacity(opacity) }
        runCatching { previewSpriteMaterial?.setOpacity(opacity) }
        toast.showOrHide(previewScene.points.isNotEmpty())
        sprites?.showOrHide(previewScene.sprites.isNotEmpty())
    }

    /** 菜单贴片：边界圈右侧，正对玩家；内容变了才重新光栅化。 */
    private fun updateMenu(scene: ImmersiveChartScene) {
        val selection: ImmersiveSceneSelection = scene.selection?.takeUnless { scene.lock?.animating == true } ?: run {
            menuVisible = false
            menuCurrent = false
            menu?.showOrHide(false)
            return
        }
        val signature = "${selection.title}|${selection.subtitle}|" +
            selection.buttons.joinToString("|") { "${it.action}:${it.enabled}" }
        // A → B → A 时，即使 A 仍挂在实体上，也需要让迟到的 B 失效。
        menuTextureGate.want(signature)
        if (signature != builtMenuSignature) {
            // 单飞：一张在产就不再提交（结果回来时发现键变了会丢弃，下一帧用最新的再产一次）。
            // 这一行也是"打字 / 连点不会排起一队 0.8 s 注册"的闸门。
            if (!menuTextureGate.isInFlight) submitMenuTexture(selection, signature)
        }
        val frame = selection.frame
        val center = ImmersiveMenuLayout.centerOf(selection)
        menu?.components[TransformComponent::class.java]?.apply {
            setPosition(center.toVector3())
            setQuaternion(quatOf(frame.right, frame.up, frame.normal))
            setScaleVector(Vector3(ImmersiveMenuLayout.WIDTH_M, ImmersiveMenuLayout.HEIGHT_M, 1f))
        }
        // 一张都还没绑过时先不显示：空材质会画成一整块浅色，比"晚 0.9 s 出现"差得多。
        // 已经绑过旧图（上一个选中）就照常显示 —— 与 HUD 面板同一条约定：宁可旧，不要空。
        menuVisible = menuTexture != null
        menuCurrent = menuVisible && signature == builtMenuSignature
        menu?.showOrHide(menuVisible)
    }

    /**
     * 菜单贴图：主线程光栅化（几毫秒）→ 后台 `TextureResource.create`（约 0.8 s）→ 主线程换绑。
     *
     * 旧图在这期间**继续显示**，因此换选中时画面不会闪空；换绑成功后才退役旧图。
     * 代际 / 键的判据在 [menuTextureGate]：玩家再换选中时，晚到的那张会被判过期并退役，
     * 绝不会把上一项的按钮画在新选中底下。
     */
    private fun submitMenuTexture(selection: ImmersiveSceneSelection, signature: String) {
        val ticket = menuTextureGate.begin(signature) ?: return
        val startedAt = System.nanoTime()
        val bitmap = textures.renderMenu(selection)
        if (bitmap == null) {
            menuTextureGate.abandon(ticket)
            return
        }
        logBuild("菜单贴图光栅", startedAt)
        chartTextureRegisterExecutor.execute {
            val texture = createChartTexture(bitmap, "菜单")
            chartTextureRegisterHandler.post {
                if (released) {
                    TextureBinding.retire(texture, "沉浸星图-菜单收尾")
                    menuTextureGate.abandon(ticket)
                    return@post
                }
                if (texture == null) {
                    // 注册失败：放掉单飞名额，下一帧重试（不要 `finish`：那会把失败当"过期"）
                    menuTextureGate.abandon(ticket)
                    return@post
                }
                if (!menuTextureGate.finish(ticket, signature)) {
                    // 过期（玩家已换选中 / 收起了菜单）：不绑，直接退役。下一帧会以最新内容再产一次
                    TextureBinding.retire(texture, "沉浸星图-菜单过期")
                    return@post
                }
                val material = menuMaterial
                if (material != null) {
                    TextureBinding.bindBaseColor(material, texture, site = "沉浸星图-菜单贴图")
                }
                // 换下来的旧图退役（延迟关闭）：平台可能还有写入在排队，直接 close 会崩
                TextureBinding.retire(menuTexture, "沉浸星图-菜单旧图")
                menuTexture = texture
                builtMenuSignature = signature
            }
        }
    }

    /**
     * 把位图注册成 GPU 贴图（**必须在 [chartTextureRegisterExecutor] 的线程里调**）。
     *
     * @param bitmap 光栅化好的位图（本函数负责回收，无论成败）
     * @param label 日志用（"菜单" / "HUD"）
     * @return 贴图；注册失败时 `null`
     */
    private fun createChartTexture(
        bitmap: android.graphics.Bitmap,
        label: String,
    ): com.pico.spatial.core.ecs.resource.TextureResource? =
        try {
            val startedAt = System.nanoTime()
            val texture = com.pico.spatial.core.ecs.resource.TextureResource.create(bitmap)
            // 一行一条：菜单 / HUD 内容不频繁变，这条日志就是"注册确实不在主线程"的取证点
            Log.i(
                TAG,
                "IMMERSIVE: ${label}贴图已注册 线程=${Thread.currentThread().name} " +
                    "耗时=${(System.nanoTime() - startedAt) / 1_000_000} ms",
            )
            texture
        } catch (error: Throwable) {
            Log.w(TAG, "IMMERSIVE: ${label}贴图创建失败 -> ${error.message}")
            null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }

    /** 立方体外 HUD：玩家靠近某面时才出现；页 / 航线 / 搜索状态变化才重新光栅化。 */
    private fun updateHud(scene: ImmersiveChartScene, viewerLocalM: Vec3) {
        val pose = scene.hud ?: run {
            hudVisibility(false)
            hudCursor?.showOrHide(false)
            hudHover?.showOrHide(false)
            return
        }
        // 只有当前页可见的内容改变才重画。平移或搜索后台返回不能打断设置页拖动。
        val signature = when (hudTab) {
            ImmersiveHudTab.SETTINGS -> hudTab.name
            ImmersiveHudTab.ROUTE -> "$hudTab|$selectedStopId|${scene.loading}|${routeSignatureOf(scene)}"
            ImmersiveHudTab.SEARCH -> hudTab.name + searchRevision
        }
        // 调试导出要求"这一帧立刻重画一次"，所以它也算一次内容变化
        hudTextureGate.want(signature)
        val dumpRequested = hudDumpRequested
        if (dumpRequested) {
            // 调试后门：导出要"当下这一份"位图，且调用方在等文件 —— 同步做完。
            // 0.8 s 的停顿只发生在调试指令上，产品路径不会走到这里。
            hudDumpRequested = false
            val startedAt = System.nanoTime()
            val bitmap = textures.renderHud(
                scene = scene,
                tab = hudTab, search = searchPage,
                selectedStopId = selectedStopId,
            )
            textures.dumpBitmap(bitmap, "hud")
            runCatching {
                val texture = com.pico.spatial.core.ecs.resource.TextureResource.create(bitmap)
                bitmap.recycle()
                val material = hudMaterial
                if (material != null) {
                    TextureBinding.bindBaseColor(material, texture, site = "沉浸星图-HUD贴图")
                }
                TextureBinding.retire(hudTexture, "沉浸星图-HUD旧图")
                hudTexture = texture
                builtHudSignature = signature
            }.onFailure { Log.w(TAG, "IMMERSIVE: HUD 贴图创建失败 -> ${it.message}") }
            logBuild("HUD 贴图（调试导出）", startedAt)
        } else if (signature != builtHudSignature) {
            // 单飞 + 最新优先：翻页 / 搜索里连点时只保一张在产，结果过期就丢
            if (!hudTextureGate.isInFlight) submitHudTexture(scene, signature)
        }
        hud?.components[TransformComponent::class.java]?.apply {
            setPosition(pose.centerM.toVector3())
            setQuaternion(quatOf(pose.right, pose.up, pose.normal))
            setScaleVector(Vector3(ImmersiveHud.PANEL_WIDTH_M.toFloat(), ImmersiveHud.PANEL_HEIGHT_M.toFloat(), 1f))
        }
        // 背板在面板**后方**（沿 −法线），网格本身已是米制尺寸，所以缩放写 1。
        // 后退一点点是必须的：同面共位会与面板争深度，边缘会闪。
        hudBackdrop?.components[TransformComponent::class.java]?.apply {
            setPosition((pose.centerM - pose.normal * HUD_BACKDROP_GAP_M).toVector3())
            setQuaternion(quatOf(pose.right, pose.up, pose.normal))
            setScaleVector(Vector3(1f, 1f, 1f))
        }
        // 调试判据（BUG-0262 §5.1）：只藏面板本体，光标与悬停高光照常画 —— 否则
        // "背景透没透"的 A/B 差异里混着琥珀色高光，分不清是面板还是光标。
        // 闪烁档（`chart hud blink on`）：每帧翻转可见性，让同一次连拍里同时含"有面板 / 没面板"
        // 两种帧 —— 模拟器的截图管道在**批次之间**会换机位（KB C93），跨批次 A/B 会混进整幅差异。
        val blinkVisible = !hudPanelBlink || blinkFrameParity
        blinkFrameParity = !blinkFrameParity
        // 背板与面板同生共死：闪烁 / 调试隐藏时一起走，A/B 才是"只差这块面板"。
        // 还没绑过任何一张 HUD 图时也不显示面板：空材质会画成一整块浅色，
        // 比"晚 0.9 s 出现"差得多（已有旧图时照常显示 —— 翻页期间宁可旧，不要空）。
        val panelVisible = !hudPanelHidden && blinkVisible && hudTexture != null
        val current = hudTexture != null && signature == builtHudSignature
        hudVisibility(panelVisible, current)
        if (hudCurrent && hudTab == ImmersiveHudTab.SETTINGS) {
            applyZoomThumb(pose)
            applyPanKnob(pose)
        }
        if (current) {
            applyHudPointer(scene, pose, viewerLocalM)
        } else {
            hudCursor?.showOrHide(false)
            hudHover?.showOrHide(false)
        }
    }

    /**
     * HUD 贴图：主线程光栅化（几毫秒）→ 后台 `TextureResource.create`（约 0.8 s）→ 主线程换绑。
     *
     * 与菜单同一条链路，但判据独立（翻页不会把菜单一起打回重画）。
     * 旧图在新图绑上之前继续显示 —— 翻页时面板不会闪空，只是内容晚约 0.9 s 更新。
     */
    private fun submitHudTexture(scene: ImmersiveChartScene, signature: String) {
        val ticket = hudTextureGate.begin(signature) ?: return
        val startedAt = System.nanoTime()
        val bitmap = textures.renderHud(
            scene = scene,
            tab = hudTab, search = searchPage,
            selectedStopId = selectedStopId,
        )
        logBuild("HUD 贴图光栅", startedAt)
        chartTextureRegisterExecutor.execute {
            val texture = createChartTexture(bitmap, "HUD")
            chartTextureRegisterHandler.post {
                if (released) {
                    TextureBinding.retire(texture, "沉浸星图-HUD收尾")
                    hudTextureGate.abandon(ticket)
                    return@post
                }
                if (texture == null) {
                    hudTextureGate.abandon(ticket)
                    return@post
                }
                if (!hudTextureGate.finish(ticket, signature)) {
                    TextureBinding.retire(texture, "沉浸星图-HUD过期")
                    return@post
                }
                val material = hudMaterial
                if (material != null) {
                    TextureBinding.bindBaseColor(material, texture, site = "沉浸星图-HUD贴图")
                }
                TextureBinding.retire(hudTexture, "沉浸星图-HUD旧图")
                hudTexture = texture
                builtHudSignature = signature
            }
        }
    }

    /** 缩放滑块的手柄：单独一片，拖动时只写变换（重新光栅化一次要 0.8 s）。 */
    private fun applyZoomThumb(pose: ImmersiveHudPose) {
        val thumb = hudThumb
        val track = ImmersiveHudLayout.zoomTrackRect()
        val u = track.centerU
        val v = track.minV + track.height * zoomThumb.coerceIn(0.0, 1.0)
        val center = pose.centerM +
            pose.right * ((u - 0.5) * ImmersiveHud.PANEL_WIDTH_M).toFloat() +
            pose.up * ((v - 0.5) * ImmersiveHud.PANEL_HEIGHT_M).toFloat() +
            pose.normal * HOVER_LIFT_M
        thumb?.showOrHide(true)
        thumb?.components[TransformComponent::class.java]?.apply {
            setPosition(center.toVector3())
            setQuaternion(quatOf(pose.right, pose.up, pose.normal))
            setScaleVector(
                Vector3(
                    (track.width * ImmersiveHud.PANEL_WIDTH_M * 1.35).toFloat(),
                    (ImmersiveHud.PANEL_HEIGHT_M * 0.028).toFloat(),
                    1f,
                ),
            )
        }
    }

    /**
     * 手柄指向的可视化：光标落在 [ImmersiveHudHit.pointM]，命中的标签页 / 按钮垫一层高光。
     *
     * 光标尺寸按 [PointerCursorStyle] 的 0.7° 角直径、以**眼到落点**的距离反算 ——
     * 与四屏 HUD、仪表台中间屏同一套感知大小；不再用固定 1.2 cm（那在下蹲 / 后退时
     * 会一会儿大一会儿小）。
     *
     * @param scene 本帧场景（`hudPointer` 由宿主算好，实体层只按落点摆片）
     * @param pose 本帧 HUD 位姿
     * @param viewerLocalM 本帧眼位（立方体本地坐标，米）
     */
    private fun applyHudPointer(
        scene: ImmersiveChartScene,
        pose: ImmersiveHudPose,
        viewerLocalM: Vec3,
    ) {
        val hit = scene.hudPointer
        val cursor = hudCursor
        val hover = hudHover
        if (hit == null) {
            cursor?.showOrHide(false)
            hover?.showOrHide(false)
            return
        }
        showCursor(hit.pointM, viewerLocalM, ImmersiveBillboardFrame(pose.normal, pose.right, pose.up))
        val rect = hit.target?.takeUnless {
            (it as? ImmersiveHudLayout.Target.Button)?.action == ImmersiveHudAction.PAN_PAD
        }?.let {
            ImmersiveHudLayout.regionOf(
                it,
                ImmersiveHudLayout.Context(
                    firstStop = ImmersiveHudLayout.routeStart(scene.route.nodes, selectedStopId),
                    stopCount = scene.route.nodes.size,
                    resultCount = searchPage.hits.size,
                ),
            )
        }
        if (rect == null || hover == null) {
            hover?.showOrHide(false)
            return
        }
        val center = pose.centerM +
            pose.right * ((rect.centerU - 0.5) * ImmersiveHud.PANEL_WIDTH_M).toFloat() +
            pose.up * ((rect.centerV - 0.5) * ImmersiveHud.PANEL_HEIGHT_M).toFloat() +
            pose.normal * HOVER_LIFT_M
        hover.showOrHide(true)
        hover.components[TransformComponent::class.java]?.apply {
            setPosition(center.toVector3())
            setQuaternion(quatOf(pose.right, pose.up, pose.normal))
            setScaleVector(
                Vector3(
                    (rect.width * ImmersiveHud.PANEL_WIDTH_M * HOVER_INFLATE).toFloat(),
                    (rect.height * ImmersiveHud.PANEL_HEIGHT_M * HOVER_INFLATE).toFloat(),
                    1f,
                ),
            )
        }
    }

    private fun showCursor(pointM: Vec3, viewerM: Vec3, frame: ImmersiveBillboardFrame) {
        ensureCursorTextureBound()
        val sideM = PointerCursorStyle.quadSideMeters(pointM.distanceTo(viewerM))
        hudCursor?.showOrHide(true)
        hudCursor?.components[TransformComponent::class.java]?.apply {
            setPosition((pointM + frame.normal * CURSOR_LIFT_M).toVector3())
            setQuaternion(quatOf(frame.right, frame.up, frame.normal))
            setScaleVector(Vector3(sideM, sideM, 1f))
        }
    }

    /**
     * 光标贴图若被 `ensureSprites()` 重建过，重新绑一次。
     *
     * 平台纹理池可能把早先的小贴图关掉（KB C30 / BUG-0237 同族），材质不能一直挂着旧图。
     */
    private fun ensureCursorTextureBound() {
        val texture = textures.cursorTexture ?: return
        if (texture === boundCursorTexture) return
        val material = hudCursorMaterial ?: return
        TextureBinding.bindBaseColor(material, texture, site = "沉浸星图-HUD光标")
        TextureBinding.retire(boundCursorTexture, "沉浸星图-HUD光标旧图")
        boundCursorTexture = texture
    }

    /** 航线页的签名：站点 / 状态 / 跃迁中，任一变化都要重画虚线。 */
    private fun routeSignatureOf(scene: ImmersiveChartScene): String = buildString {
        for (node in scene.route.nodes) {
            append(node.stop.id).append(node.state).append(node.transitTarget)
        }
        append(scene.route.shipPointM.xM).append(scene.route.startSegmentInTransit)
    }

    // ------------------------------------------------------------ 工具

    private fun applyVisible() {
        // 不遍历重开所有子模型，避免重新放出时短暂显示旧遮罩或旧选中球。
        rigRoot.enabled = visible
    }

    private fun logBuild(what: String, startedAtNanos: Long) {
        meshBuildCount += 1
        lastBuildCostMs = (System.nanoTime() - startedAtNanos) / 1_000_000.0
        Log.i(TAG, "IMMERSIVE: 建件[$what] %.0f ms".format(lastBuildCostMs))
    }

    /** 加法混合材质（棱 / 圈）：往画面上加光，不遮挡背后的点。 */
    private fun additiveMaterial(color: Color4): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(color)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }

    /** 加法叠光，星核不会被相邻微光的黑底压暗。 */
    private fun createDotMaterial(): UnlitMaterial {
        textures.ensureSprites()
        val material = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        textures.dotTexture?.let { TextureBinding.bindBaseColor(material, it, site = "沉浸星图-光点精灵") }
        return material
    }

    /** 星云只贡献辐射亮度，避免灰色前景吸收星核。 */
    private fun createFogMaterial(): UnlitMaterial {
        textures.ensureSprites()
        val material = additiveMaterial(Color4.WHITE)
        textures.fogTexture?.let { TextureBinding.bindBaseColor(material, it, site = "沉浸星图-雾精灵") }
        return material
    }

    /**
     * 星系贴片材质：贴星系精灵，顶点色给每个星系自身的黑体色。
     *
     * 与预览贴片同参数（双面、不写深度），因为星图里贴片是"叠在雾上"的薄片，
     * 写深度会把后面的星系挡掉，读起来就不像一片星系群。
     */
    private fun createGalaxySpriteMaterial(): UnlitMaterial {
        textures.ensureSprites()
        val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
        textures.galaxyTexture?.let {
            TextureBinding.bindBaseColor(material, it, site = "沉浸星图-星系层贴片")
        }
        return material
    }

    /**
     * 由三个正交轴求四元数（局部 → 世界）。
     *
     * 不用 `quatFromTo`：它只固定一条轴，绕该轴的滚转是任意的 —— 菜单与 HUD
     * 的"右"会随玩家位置漂移，字会歪。这里直接由旋转矩阵求四元数。
     */
    private fun quatOf(right: Vec3, up: Vec3, normal: Vec3): Quat {
        val m00 = right.x
        val m01 = up.x
        val m02 = normal.x
        val m10 = right.y
        val m11 = up.y
        val m12 = normal.y
        val m20 = right.z
        val m21 = up.z
        val m22 = normal.z
        val trace = m00 + m11 + m22
        return if (trace > 0f) {
            val s = sqrt(trace + 1f) * 2f
            Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
        } else if (m00 > m11 && m00 > m22) {
            val s = sqrt(1f + m00 - m11 - m22) * 2f
            Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
        } else if (m11 > m22) {
            val s = sqrt(1f + m11 - m00 - m22) * 2f
            Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
        } else {
            val s = sqrt(1f + m22 - m00 - m11) * 2f
            Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
        }
    }

    private companion object {

        /** 日志前缀。 */
        const val TAG = "IMMERSIVE-CHART"

        /** 立方体棱颜色：冷青白，读成"全息边界"而不抢光点的颜色。 */
        val CUBE_EDGE_COLOR: Color4 = Color4(0.35f, 0.72f, 0.95f, 0.55f)

        /** 边界圈颜色：细黄（需求第 2 条）。 */
        val RING_COLOR: Color4 = Color4(1f, 0.82f, 0.35f, 0.78f)

        /** 指向光标沿面板法线抬起的距离（米）：避免与面板共面闪烁。 */
        const val CURSOR_LIFT_M: Float = 0.003f

        /**
         * HUD 贴图的 alpha 测试阈值：低于它的像素**直接丢弃**。
         *
         * **2026-12-04 实测（BUG-0262 §5.1）：这条阈值对 HUD 贴图不起作用。**
         * 0.35 与 0.99 的画面遮挡面积一致（50.43% vs 50.18%），只有抬到 **1.01**（丢弃全部）
         * 才让面板整块消失（A/B 差异 0.00%）。说明 alpha test 本身生效，但**运行时贴图 alpha
         * 等价于全 1**；`chart hud dump` 导出的 PNG 里 alpha=0 占 81.92% 只证明 `Bitmap`
         * 有 alpha，不证明 GPU 采样拿得到它。所以改这个值不会让背景透出来。
         *
         * 保留此常量：`HUD_BLENDING_MODE` 若切回 `MASKED` 仍要用它，也是这条负结论的存档点。
         */
        const val HUD_ALPHA_TEST_THRESHOLD: Float = 0.35f

        /**
         * HUD 面板的混合模式（BUG-0262 第三条通路）。
         *
         * 为什么是 `ADD`：`TRANSPARENT` 把 alpha=0 画成不透明黑、`MASKED` 的贴图 alpha 在运行时
         * 等价于全 1（KB C94），两条都拿不到"透"。加法混合**不读 alpha**：贴图的纯黑底
         * 加 0 光等于没画，只剩亮色笔画，背景于是真的透出来。代价是笔画会被背后亮度抬高、
         * 深色底纹彻底消失 —— 画面判据见 `docs/bugs/BUG-0262` 的 A/B 表。
         */
        val HUD_BLENDING_MODE: BlendingMode = BlendingMode.ADD

        /** 悬停高光沿法线抬起的距离（米）：比面板高一点、比光标低一点。 */
        const val HOVER_LIFT_M: Float = 0.0015f

        /**
         * HUD 背板沿面板**反法线**后退的距离（米）。
         *
         * 1.5 mm：与悬停高光同一量级。必须 > 0 —— 与面板共面会争深度缓冲，面板文字
         * 边缘会随视角闪；再大（> 5 mm）斜看时会看出一块板"浮"在文字后面。
         */
        const val HUD_BACKDROP_GAP_M: Float = 0.0015f

        /** 单次混合，亮背景保留两成。暗色用线性 RGB，覆盖度由材质控制。 */
        const val HUD_BACKDROP_RED: Float = 0.002f
        const val HUD_BACKDROP_GREEN: Float = 0.004f
        const val HUD_BACKDROP_BLUE: Float = 0.006f
        const val HUD_BACKDROP_OPACITY: Float = 0.80f

        /**
         * 闪烁档的自动到期时间（秒）。
         *
         * 8 s：一次连拍 8 帧在模拟器上约 2–3 s，正常取证留 3 倍余量；
         * 又不至于长到让"忘了关"变成玩家看到的持续闪烁（2026-12-05 实际发生过）。
         */
        const val BLINK_MAX_SECONDS: Long = 8L

        /**
         * 背板的顶点色 = 黑灰 RGB + **alpha 恒 1**（建网格时逐顶点写入）。
         *
         * alpha 写 1 是有意的：覆盖度只由材质级 `setOpacity` 决定，顶点 alpha 无效；
         * 写 1 可以让"如果将来某条通路开始读顶点 alpha"时仍保持同一观感（1 × opacity）。
         */
        val HUD_BACKDROP_VERTEX_COLOR: Color4 =
            Color4(HUD_BACKDROP_RED, HUD_BACKDROP_GREEN, HUD_BACKDROP_BLUE, 1f)

        /**
         * HUD 背板的圆角半径（米）。
         *
         * 与贴图边框同一比例：`HUD_CORNER_PX (18) / HUD_WIDTH_PX (768) × 0.28 m ≈ 6.6 mm`。
         * 直接写米（不走单位片 × 缩放）是因为背板不缩放，写死更好核对。
         */
        const val HUD_BACKDROP_CORNER_RADIUS_M: Double = 0.0066

        /** 悬停高光相对命中区域的放大（1.08 = 四周各留 4% 余量，看起来像描了一圈）。 */
        const val HOVER_INFLATE: Double = 1.08

        /** 缩放缓块的居中位置（0..1）：松开后回中，但当前缩放不回退。 */
        const val ZOOM_THUMB_CENTER: Double = 0.5

    }
}

/** 显示 / 隐藏一棵子树（平台把可见性放在 `ModelComponent.isVisible`）。 */
internal fun Entity.showOrHide(visible: Boolean) {
    runCatching {
        // 帧内只切换叶子，整棵树只在放出 / 收起时遍历。
        if (this is ModelEntity) {
            components[ModelComponent::class.java]?.let { if (it.isVisible != visible) it.isVisible = visible }
            return
        }
        val pending = ArrayDeque<Entity>()
        pending.addLast(this)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            current.components[ModelComponent::class.java]?.isVisible = visible
            current.getChildren().forEach { pending.addLast(it) }
        }
    }
}
