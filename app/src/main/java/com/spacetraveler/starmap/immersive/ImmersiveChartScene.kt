package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.blackbodySrgb

/**
 * **渲染前场景装配**：把 [ImmersiveChartState] 翻译成"这一帧画什么"（需求第 1–7、9、10 条）。
 *
 * ## 为什么要有这一层
 *
 * 状态机只回答"相位 / 半径 / 中心 / 选中"；渲染层还要知道壳画多大、光点在哪、
 * 边界圈朝哪、菜单有哪些按钮、HUD 贴哪一面、航线怎么连。把这些判断散进渲染循环，
 * 就会出现"同一个判据在两处各写一遍、改一处漏一处"。
 *
 * 所以本类做**唯一一次**翻译，输出纯数据；渲染层只做"把数据变成网格 / 贴片"。
 * 这样场景装配可以 JVM 单测，渲染层也可以换（模拟器版 / 真机版）而不改判据。
 *
 * ## 坐标
 *
 * 全部是**立方体本地坐标**（原点在立方体中心，米）。
 * [build] 的 `viewerM` 与 `ship.positionM` 也必须先换算到这套坐标；适配层只差一个平移。
 *
 * ## 不做什么
 *
 * - 不做立方体裁剪（渲染层按 [ImmersiveChartScene.clipCubeEdgeM] 的六个面裁）；
 * - 不建网格、不碰材质、不读 SDK；
 * - 不发起跃迁：航线只是只读镜像。
 */
object ImmersiveSceneBuilder {

    /**
     * 每个宿主独享、只保留当前层。星表和预览子表均是换层时整体替换的只读列表。
     * 改变眼位、平移、缩放时不重复求黑体色，也不重新生成选中星系的螺旋臂。
     */
    class ContentCache {
        private var source: List<ImmersiveStructure>? = null
        private var excluded: String? = null
        private var parent: ImmersiveStructure? = null
        private var edge = 0.0
        private var children: List<ImmersiveStructure>? = null
        private var selected: ImmersiveStructure? = null
        private var preview: ImmersivePreview? = null
        internal var dots: List<ImmersiveSceneDot> = emptyList()
            private set
        internal var system: ImmersiveSystem? = null
            private set
        internal var sprites: List<ImmersiveSceneSprite> = emptyList()
            private set

        internal fun previewOf(
            target: ImmersiveStructure,
            items: List<ImmersiveStructure>,
            palette: ImmersiveFogPalette,
        ): ImmersivePreview {
            val cached = preview
            if (cached != null && selected == target && children === items) return cached
            children = items
            selected = target
            return ImmersivePreviewFactory.of(target, items, palette).also { preview = it }
        }

        internal fun prepare(
            structures: List<ImmersiveStructure>,
            container: ImmersiveStructure?,
            selectionId: String?,
            cubeEdgeM: Double,
            palette: ImmersiveFogPalette,
        ) {
            if (source === structures && parent == container && excluded == selectionId && edge == cubeEdgeM) return
            source = structures
            parent = container
            excluded = selectionId
            edge = cubeEdgeM
            val tier = container?.tier
            system = if (tier == ImmersiveTier.PLANETARY_SYSTEM) ImmersiveSystem.of(structures, selectionId) else null
            dots = if (tier == null) emptyList() else structures.mapNotNull { item ->
                if (item.tier != (tier.child ?: tier) || item.id == selectionId) null
                else ImmersiveSceneDot(item, item.centerM, item.radiusM, dotColorOf(item))
            }
            sprites = if (tier == ImmersiveTier.GALAXY_CLUSTER) {
                galaxyLayerSprites(dots, palette, cubeEdgeM)
            } else emptyList()
        }
    }

    /**
     * 装配一帧。
     *
     * @param state 当前星图状态（可以处于过渡中，内部用 `effectivePose`）
     * @param structures 当前内容层里全部可点选结构（最小展开时的内容坐标，不含平移）
     * @param viewerM 玩家眼睛位置（立方体本地坐标）
     * @param route 航线只读镜像
     * @param waypointDraft 未确认的航点草稿；`null` = 没有
     * @param ship 飞船位置；`null` = 不画飞船标志
     */
    fun build(
        state: ImmersiveChartState,
        structures: List<ImmersiveStructure>,
        viewerM: Vec3,
        route: ImmersiveRoute = ImmersiveRoute(),
        waypointDraft: ImmersiveWaypointDraft? = null,
        ship: ImmersiveShipInput? = null,
        selectionChildren: List<ImmersiveStructure> = emptyList(),
        cache: ContentCache = ContentCache(),
    ): ImmersiveChartScene {
        val pose = state.effectivePose
        val params = state.params
        val container = pose.container
        val selection = pose.selection

        val shell = if (container == null && selection == null) {
            // 只有"什么都没有展开、也没有选中"时，壳才是背景本身；
            // 选中之后壳由 selection 画（同一颗球，避免画两遍）
            ImmersiveSceneShell(
                centerM = Vec3.ZERO,
                radiusM = params.markedStructureRadiusM,
                // 壳态半径固定 = 家位，所以恒为 1；保留字段是为了让"放大后隐藏"的口径只有一处
                opacity = ImmersiveShellVisibility.opacityForZoom(
                    homeRadiusM = params.markedStructureRadiusM,
                    radiusM = params.markedStructureRadiusM,
                ),
            )
        } else {
            null
        }

        // 平移只作用于"星图内容"（点 / 雾 / 选中 / 航线），不作用于立方体外框与 HUD。
        // 所以内容层的观察者、几何、雾片朝向都先用"内容坐标"算，渲染层再把内容根平移 panM。
        val contentViewerM = viewerM - pose.panM
        // 微波背景球壳是"面"：放大（选中后捏合 / 展开过渡的目标放大）就该消失，
        // 否则它会把内部的雾与光点整块挡住（负责人 2026-12-04）。
        val ballOpacity = shellBallOpacityOf(state, pose)
        val lock = pose.lock
        val growth = lock?.growth ?: 1f
        val selectionScene = selection?.takeIf { growth > 0f }?.let { selected ->
            val center = if (lock != null && lock.animating) {
                lock.cell.center + (pose.selectionCenterM - lock.cell.center) * growth
            } else pose.selectionCenterM
            val radius = pose.selectionRadiusM * growth
            val frame = ImmersiveGeometry.billboardFacing(center, contentViewerM)
            val palette = ImmersiveFog.paletteFor(selected)
            val focus = ImmersiveFocus(viewerM, center + pose.panM, (params.boundaryRadiusM * growth).toFloat())
            ImmersiveSceneSelection(
                structure = selected,
                centerM = center,
                focus = focus,
                radiusM = radius,
                ringRadiusM = params.boundaryRadiusM * growth,
                frame = frame,
                title = selected.name,
                subtitle = selected.coordinatesLabel.ifBlank {
                    "半径 %.2f m".format(pose.selectionRadiusM)
                },
                buttons = ImmersiveMenu.buttonsFor(
                    tier = selected.tier,
                    canExpand = selected.canExpand,
                    hasWaypointDraft = waypointDraft != null,
                ),
                preview = cache.previewOf(selected, selectionChildren, palette),
                previewOpacity = 1f,
                // 微波背景选中球就是"球壳"本身：放大后按同一口径淡出 / 隐藏
                ballOpacity = ballOpacity,
                // 需求第 3–6 条：光圈里加载出来的目标带自己的体积雾（与外围层不同光谱）
                fog = if (selected.tier == ImmersiveTier.CELESTIAL_BODY) null else ImmersiveSceneFog.of(
                    tier = selected.tier,
                    palette = palette,
                    centerM = center,
                    radiusM = radius,
                    opacity = previewOpacityOf(state) * SELECTION_FOG_OPACITY,
                    seed = selected.id.hashCode().toLong(),
                    fitInside = true,
                ),
            )
        }

        // 体积雾：壳态在微波背景球内部；展开态铺满立方体；过渡中随容器半径长大 / 淡出
        val fogTier = container?.tier ?: selection?.tier ?: ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND
        val fogPalette = ImmersiveFog.paletteFor(
            container ?: selection ?: ImmersiveStructure.microwaveBackground(params),
        )
        val fogCenter = if (container == null) Vec3.ZERO else pose.containerCenterM
        val fogRadius = when {
            container == null -> params.markedStructureRadiusM
            else -> pose.containerRadiusM
        }
        val fogOpacity = if (state.transition?.kind == ImmersiveTransitionKind.EXPAND) {
            // 目标开始长大时，外围雾变稀薄直至消失（需求星图第 4、5 条）
            (1.0 - state.loadProgress).toFloat().coerceIn(0f, 1f)
        } else {
            1f
        }
        val fog = ImmersiveSceneFog.of(
            tier = fogTier,
            palette = fogPalette,
            centerM = fogCenter,
            radiusM = fogRadius,
            opacity = fogOpacity,
            seed = (container?.id ?: "shell").hashCode().toLong(),
        )

        // 网格锁定只切掉格内的星空，不能让远处与目标同 ID 的星点凭空消失。
        cache.prepare(structures, container, if (lock == null) selection?.id else null, params.cubeEdgeM, fogPalette)

        return ImmersiveChartScene(
            clipCubeEdgeM = params.cubeEdgeM,
            layerZoom = pose.layerZoom(params),
            lock = lock,
            panM = pose.panM,
            fog = fog,
            shell = shell,
            selection = selectionScene,
            dots = cache.dots,
            system = cache.system,
            layerSprites = cache.sprites,
            hud = ImmersiveGeometry.hudPose(viewerM, Vec3.ZERO, params),
            route = ImmersiveRouteLayout.layout(route),
            routeNodes3D = route.stops.mapIndexedNotNull { index, stop ->
                if (!stop.visible) return@mapIndexedNotNull null
                ImmersiveSceneRouteNode(
                    stop = stop,
                    positionM = stop.positionM,
                    state = route.stateOf(index) ?: ImmersiveRouteStopState.PENDING,
                    transitTarget = route.isTransitTarget(index),
                )
            },
            waypointDraft = waypointDraft?.let {
                ImmersiveSceneWaypoint(draft = it, positionM = it.positionM)
            },
            ship = shipMarker(state, structures, ship),
            containerScale = state.containerScale,
            selectionScale = state.selectionScale,
            interactionEnabled = !state.navigating && state.transition == null && lock?.animating != true,
            loading = state.awaitingWorld,
            loadProgress = state.loadProgress,
            dotSpread = dotSpreadOf(state),
        )
    }

    /**
     * 星系团层里的星系二维贴片（需求星图第 4 条）。
     *
     * 尺寸按立方体边长取 1.6–3.4%：2 m 立方体上约 3–7 cm，读得出"一片星系"，
     * 又不会互相糊成一块。颜色取该星系的黑体色，再往团的雾色拉一点，保持同族。
     *
     * @param dots 当前层未选中的光点
     * @param palette 星系团的雾配色
     * @param cubeEdgeM 立方体边长（米）
     */
    private fun galaxyLayerSprites(
        dots: List<ImmersiveSceneDot>,
        palette: ImmersiveFogPalette,
        cubeEdgeM: Double,
    ): List<ImmersiveSceneSprite> = dots
        .asSequence()
        .map { it.structure }
        .filter { it.tier == ImmersiveTier.GALAXY }
        .take(LAYER_SPRITE_BUDGET)
        .map { structure ->
            val hash = structure.id.hashCode()
            val sizeFraction = 0.016f + ((hash ushr 8) and 0xFF) / 255f * 0.018f
            val spin = ((hash ushr 16) and 0xFFFF) / 65535f * TWO_PI_RAD
            ImmersiveSceneSprite(
                positionM = structure.centerM,
                sizeM = (cubeEdgeM * sizeFraction).toFloat(),
                color = dotColorOf(structure).lerp(palette.inner, 0.30f),
                spinRad = spin,
            )
        }
        .toList()

    /**
     * 外围光点的"散开"倍数（需求星图第 5 条：先期只放大光点间距离）。
     *
     * 展开过渡的外围放大阶段取 `1 + 0.8 × 外围进度`：光点向四面散开，配合雾变稀，
     * 读起来像"镜头正在钻进这一层"。其它时候恒为 1，不影响稳定构图。
     */
    private fun dotSpreadOf(state: ImmersiveChartState): Double {
        val transition = state.transition ?: return 1.0
        if (transition.kind != ImmersiveTransitionKind.EXPAND) return 1.0
        val eased = transition.outerProgress.let { it * it * (3.0 - 2.0 * it) }
        return 1.0 + 0.8 * eased
    }

    /** 选中光圈里预览的透明度：加载阶段先半透明，加载完成后全亮。 */
    private fun previewOpacityOf(state: ImmersiveChartState): Float =
        if (state.awaitingWorld) 0.55f else 1f

    /**
     * 微波背景球壳这一帧的不透明度（负责人 2026-12-04：「星图放大后球壳应该消失隐藏」）。
     *
     * 只有"被选中的是微波背景"才走淡出：其它层级没有球壳，选中球是实体模型，
     * 放大时不该消失。展开过渡用目标放大进度，稳定相位用半径倍率（见
     * [ImmersiveShellVisibility]）。
     *
     * @param state 当前星图状态（过渡中读过渡进度）
     * @param pose 当前渲染姿态
     * @return 1 = 完全显示；≤ [ImmersiveShellVisibility.HIDDEN_EPSILON] = 不画
     */
    private fun shellBallOpacityOf(state: ImmersiveChartState, pose: ImmersivePose): Float {
        val selected = pose.selection ?: return 1f
        if (selected.tier != ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND) return 1f
        val transition = state.transition
        return if (transition?.kind == ImmersiveTransitionKind.EXPAND) {
            ImmersiveShellVisibility.opacityForExpand(transition.innerProgress)
        } else {
            ImmersiveShellVisibility.opacityForZoom(
                homeRadiusM = state.params.markedStructureRadiusM,
                radiusM = pose.selectionRadiusM,
            )
        }
    }

    /**
     * 光点颜色：有光谱用黑体色，没有光谱用该层基色并提亮一点。
     *
     * @param structure 光点代表的结构
     */
    fun dotColorOf(structure: ImmersiveStructure): ImmersiveFogColor {
        val kelvin = structure.spectrumKelvin
        val base = if (kelvin != null) {
            val (red, green, blue) = blackbodySrgb(kelvin)
            ImmersiveFogColor(red, green, blue)
        } else {
            ImmersiveFog.baselineOf(structure.tier)
        }
        // 无光谱的团保留紫色层级标识，给星核少量冷白变化。
        val whiten = if (kelvin == null && structure.tier == ImmersiveTier.GALAXY_CLUSTER) {
            0.28f + 0.36f * ((structure.id.hashCode() * 0x45d9f3b) ushr 24) / 255f
        } else DOT_BRIGHTEN
        return base.lerp(WHITE, whiten)
    }

    /**
     * 飞船标志位置（需求第 6 条）。
     *
     * 飞船落在某颗天体上时：
     * - 该天体**被选中** ⇒ 标志贴到球面经纬度（放大过程中跟着走）；
     * - 该天体**没被选中** ⇒ 标志与表示它的小球重合（球心）。
     */
    private fun shipMarker(
        state: ImmersiveChartState,
        structures: List<ImmersiveStructure>,
        ship: ImmersiveShipInput?,
    ): ImmersiveSceneShip? {
        if (ship == null) return null
        val bodyId = ship.onBodyId ?: return ImmersiveSceneShip(
            positionM = ship.positionM,
            onBody = false,
            selectedBodyId = null,
        )
        val body = structures.firstOrNull { it.id == bodyId } ?: return ImmersiveSceneShip(
            positionM = ship.positionM,
            onBody = true,
            selectedBodyId = bodyId,
        )
        val frame = frameOf(body, state)
        val selected = state.selection?.id == bodyId
        val position = if (selected) {
            ImmersiveShipOnBody.markerPosition(
                body = frame,
                latitudeRad = ship.latitudeRad,
                longitudeRad = ship.longitudeRad,
                attachFraction = 1.0,
            )
        } else {
            frame.centerM
        }
        return ImmersiveSceneShip(
            positionM = position,
            onBody = true,
            selectedBodyId = bodyId,
        )
    }

    /** 光点提亮比例：0.20 让暗色光谱也看得见，又不至于全变白。 */
    private const val DOT_BRIGHTEN = 0.20f

    /** 星系团层二维星系贴片最多画多少片（与光点同量级，再多会糊成一片）。 */
    private const val LAYER_SPRITE_BUDGET = 48

    /** 2π（弧度）：贴片滚转角用。 */
    private const val TWO_PI_RAD = 6.2831855f

    /** 选中光圈里目标雾的透明度：比外围雾淡一点，避免糊住圈内的点与贴片。 */
    private const val SELECTION_FOG_OPACITY = 0.85f

    private val WHITE = ImmersiveFogColor(1f, 1f, 1f)
}

/**
 * 飞船输入（立方体本地坐标）。
 *
 * @param positionM 飞船位置（米）
 * @param onBodyId 飞船所在天体的 id；`null` = 不在天体上
 * @param latitudeRad 飞船在天体上的纬度（弧度）
 * @param longitudeRad 飞船在天体上的经度（弧度）
 */
data class ImmersiveShipInput(
    val positionM: Vec3,
    val onBodyId: String? = null,
    val latitudeRad: Double = 0.0,
    val longitudeRad: Double = 0.0,
)

/**
 * 一帧的渲染场景（纯数据）。
 *
 * @param clipCubeEdgeM 立方体边长（米）：渲染层按这个做六个面的裁剪
 * @param fog 当前层体积雾（形态 + 配色 + 中心 / 半径 / 透明度）
 * @param shell 微波背景壳；`null` = 不画（已展开到内部）
 * @param selection 选中结构 + 黄色边界圈 + 菜单 + 光圈内预览；`null` = 没选中
 * @param dots 当前内容层的光点（不含被选中的那个）
 * @param hud 立方体外 HUD 位姿；`null` = 玩家不在任何面的触发区
 * @param hudPointer 手柄指向在 HUD 上的落点；`null` = 没有指向 / 指向不在面板上
 * @param route 航线编辑页的弓形平面图
 * @param routeNodes3D 航线在立方体里的三维站点（旧星图的导航表示）
 * @param waypointDraft 未确认的航点草稿（黄色小球）
 * @param ship 飞船标志
 * @param containerScale 当前内容层相对"边界 − 1 cm"的缩放倍数
 * @param selectionScale 选中结构相对"边界 − 1 cm"的缩放倍数
 * @param interactionEnabled 玩家能不能操作（导航中 / 过渡中为 false）
 * @param loading 是否正停在"等目标世界加载"的阶段（HUD 可以画一个加载指示）
 * @param loadProgress 目标放大进度（0 = 还在加载，1 = 已撑满）
 * @param dotSpread 外围光点的散开倍数（展开过渡用；稳定态恒为 1）
 */
data class ImmersiveChartScene(
    val clipCubeEdgeM: Double,
    val fog: ImmersiveSceneFog,
    val shell: ImmersiveSceneShell?,
    val selection: ImmersiveSceneSelection?,
    val dots: List<ImmersiveSceneDot>,
    val hud: ImmersiveHudPose?,
    val hudPointer: ImmersiveHudHit? = null,
    val route: ImmersiveRouteDiagram,
    val routeNodes3D: List<ImmersiveSceneRouteNode>,
    val waypointDraft: ImmersiveSceneWaypoint?,
    val ship: ImmersiveSceneShip?,
    val containerScale: Double,
    val selectionScale: Double,
    val interactionEnabled: Boolean,
    val loading: Boolean = false,
    val loadProgress: Double = 1.0,
    val dotSpread: Double = 1.0,
    /**
     * 星图内容的整体平移（立方体本地坐标，米）。
     *
     * 渲染层把它写在**内容根**上：光点 / 雾 / 选中结构 / 航线 / 航点一起移动，
     * 立方体外框与 HUD 不动（HUD 属于立方体，不属于内容）。
     */
    val panM: Vec3 = Vec3.ZERO,
    /** 星系团层里的二维星系贴片（需求星图第 4 条）；其它层为空。 */
    val layerSprites: List<ImmersiveSceneSprite> = emptyList(),
    /** 星点和星系贴片在内容根下的实际缩放，最小展开时为 1。 */
    val layerZoom: Float = 1f,
    val lock: ImmersiveCellLock? = null,
    val system: ImmersiveSystem? = null,
)

/**
 * 微波背景壳。
 *
 * @param centerM 球心（立方体本地坐标，米）
 * @param radiusM 半径（米）
 * @param opacity 不透明度（0–1）：放大后淡出 / 隐藏用（见 [ImmersiveShellVisibility]）；
 *   壳态半径固定 = 家位，所以这里通常是 1
 */
data class ImmersiveSceneShell(
    val centerM: Vec3,
    val radiusM: Double,
    val opacity: Float = 1f,
)

/**
 * 被选中的结构 + 边界圈 + 菜单 + 光圈内预览。
 *
 * @param structure 被选中的结构（天体层用它决定画哪种模型）
 * @param centerM 结构中心（米）
 * @param radiusM 结构显示半径（米；默认"边界 − 1 cm"）
 * @param ringRadiusM 黄色边界圈半径（米；默认 21 cm）
 * @param frame 圈 / 文字 / 菜单共用的正对玩家朝向
 * @param title 描述标题（结构名）
 * @param subtitle 描述副行（坐标或半径）
 * @param buttons 菜单按钮（含可用性）
 * @param preview 光圈内加载出来的真实结构预览（星系 / 行星系 / 天体 / 星系团雾）
 * @param previewOpacity 预览透明度（加载阶段半透明）
 * @param ballOpacity 选中球的实体不透明度（0–1）：微波背景球壳放大后淡出 / 隐藏用；
 *   其它层级恒为 1（放大不该让天体 / 星系消失）
 */
data class ImmersiveSceneSelection(
    val structure: ImmersiveStructure,
    val centerM: Vec3,
    val radiusM: Double,
    val ringRadiusM: Double,
    val frame: ImmersiveBillboardFrame,
    val title: String,
    val subtitle: String,
    val buttons: List<ImmersiveActionButton>,
    val preview: ImmersivePreview,
    val previewOpacity: Float = 1f,
    val ballOpacity: Float = 1f,
    /**
     * 光圈里的目标自身体积雾（需求星图第 3–6 条）；`null` = 这一层不需要额外雾。
     *
     * 与 [ImmersiveChartScene.fog] 的区别：那个是**外围层**（父尺度）的雾，
     * 这个是刚加载出来的目标自己的雾（光谱不同、形态也不同）。
     */
    val fog: ImmersiveSceneFog? = null,
    val focus: ImmersiveFocus? = null,
) {
    val rimCenterM: Vec3 get() = centerM + frame.normal * (focus?.rimAdvance ?: 0f)
}

/**
 * 一片直接摆在星图内容里的**二维贴片**（星系团层的星系贴图）。
 *
 * 坐标是内容坐标（不含平移）：渲染层把它挂在内容根下，随星图一起平移。
 *
 * @param positionM 中心（立方体本地内容坐标，米）
 * @param sizeM 贴片半边长（米）
 * @param color 顶点色（sRGB）
 * @param spinRad 绕视线方向的滚转角（弧度）
 */
data class ImmersiveSceneSprite(
    val positionM: Vec3,
    val sizeM: Float,
    val color: ImmersiveFogColor,
    val spinRad: Float,
)

/**
 * 一个光点。
 *
 * @param structure 原始结构
 * @param positionM 位置（米）
 * @param radiusM 半径（米）
 * @param color 颜色（sRGB 显示编码）
 */
data class ImmersiveSceneDot(
    val structure: ImmersiveStructure,
    val positionM: Vec3,
    val radiusM: Double,
    val color: ImmersiveFogColor,
)

/**
 * 航线在立方体里的三维站点。
 *
 * @param stop 站点
 * @param positionM 位置（米）
 * @param state 显示状态（灰 / 飞船 / 绿圈 / 绿点）
 * @param transitTarget 是否是跃迁目标（红色）
 */
data class ImmersiveSceneRouteNode(
    val stop: ImmersiveRouteStop,
    val positionM: Vec3,
    val state: ImmersiveRouteStopState,
    val transitTarget: Boolean,
)

/**
 * 未确认的航点草稿（黄色小球）。
 *
 * @param draft 草稿数据
 * @param positionM 位置（米）
 */
data class ImmersiveSceneWaypoint(
    val draft: ImmersiveWaypointDraft,
    val positionM: Vec3,
)

/**
 * 飞船标志。
 *
 * @param positionM 位置（米）
 * @param onBody 是否落在某颗天体上
 * @param selectedBodyId 所在天体 id；`null` = 不在天体上
 */
data class ImmersiveSceneShip(
    val positionM: Vec3,
    val onBody: Boolean,
    val selectedBodyId: String?,
)
