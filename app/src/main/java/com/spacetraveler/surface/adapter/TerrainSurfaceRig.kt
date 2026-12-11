package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.debug.DebugSwitches
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.surface.ChunkMesh
import com.spacetraveler.surface.ChunkEdgeChords
import com.spacetraveler.surface.TerrainSeamStitch
import com.spacetraveler.surface.AtmosphereLayerFade
import com.spacetraveler.surface.GroundSkyPalette
import com.spacetraveler.surface.HorizonMapFrame
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.surface.ShipLamp
import com.spacetraveler.surface.SurfaceDrawDistance
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.SunDirectionChange
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.TerrainChunkMeshBuilder
import com.spacetraveler.surface.TerrainChunkMeshBuilder.VertexColorRole
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainRenderCompression
import com.spacetraveler.surface.TerrainChunkSlotTask
import com.spacetraveler.surface.TerrainLodPolicy
import com.spacetraveler.surface.TerrainPath
import com.spacetraveler.surface.TerrainSlotLifetime
import com.spacetraveler.surface.TerrainSlotPlaceholder
import com.spacetraveler.surface.TerrainTakeoverGate
import com.spacetraveler.surface.TerrainStreamRequest
import com.spacetraveler.surface.TerrainStreamState
import com.spacetraveler.surface.TerrainStreamTick
import com.spacetraveler.surface.TerrainStreamer
import com.spacetraveler.surface.tiled.TerrainTilePlan
import com.spacetraveler.surface.tiled.TileBudget
import com.spacetraveler.surface.tiled.TileResidency
import com.spacetraveler.surface.tiled.TiledPlannerSettings
import com.spacetraveler.surface.tiled.TiledTerrainPlanner
import com.spacetraveler.surface.gpu.PaletteColor
import com.spacetraveler.surface.gpu.DetailTextureFrame
import com.spacetraveler.surface.gpu.TerrainChunkDetailFrame
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.surface.gpu.TerrainChunkShaderParams
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * T3 真几何地形的**产品接线**（`t3-terrain-implementation-plan.md` §6.3 切片 D 的适配层）。
 *
 * ## 它把三样东西接在一起
 *
 * | 职责 | 谁 | 说明 |
 * | --- | --- | --- |
 * | ENU → Stage 的 `terrainRoot` Transform | 本类 | 一个只存 Transform 的实体，挂宇宙世界根下 |
 * | 槽位资源 | [TerrainMeshPool] | 实体挂 `terrainRoot` 下，上传后由本类摆位 + 显隐 |
 * | 流式调度 | [TerrainStreamer] | 本类每帧喂请求、执行 builds / uploads / evictions |
 *
 * 本类**不 import 平台 SDK 以外的领域逻辑**：锚点系在 [SurfaceFrame]（纯 Kotlin），
 * 调度在 [TerrainStreamer]（纯 Kotlin），只有"写 Entity Transform / 建网格资源"才碰 SDK。
 *
 * ## `terrainRoot` 的摆位（§6.3，与 T1 球面代理同构）
 *
 * ```
 * terrainRoot.position = 窗心 + 指向球心方向(Stage) × 眼离脚下高度
 * terrainRoot.rotation = 体固定系 → Stage（就是 skyRotation 本身，**不再乘 ENU 基**）
 * 块子实体 position   = 块中心相对锚点的体固定系偏移（SurfaceFrame.toBodyOffset）
 * ```
 *
 * 三行必须用**同一个系**：网格顶点是体固定系，块偏移也必须体固定系，旋转只能一次
 * （体 → Stage）。2026-11-17 曾把偏移与旋转都按 ENU 装，等价于绕 Y 转 180°，
 * 地面翻到头顶、法线也翻过来，表现为"一堵黑墙填满舷窗"。
 *
 * **视点是窗心不是眼睛**：窗外的世界走 Portal，只渲染窗平面之外的内容（见
 * [com.spacetraveler.porthole.PortholeSpace.nearestWindowCenterM] 的注释）。
 * 按眼睛摆会把整片地形摆进房间侧，画面上什么都没有 —— 2026-11-17 的"贴地整窗空白"即此。
 *
 * [SurfaceFrame.anchorDirection] 是**径向向外**（从球心指向脚下）。组合根直接传
 * `SurfaceBandGeometry.centerDirection`：它虽然叫"center"，实测是**球心 → 眼**的外法线
 * （`外法线·centerDirection = +1.000`，2026-11-17 探针），**不要取反** ——
 * 取反会让整片地形建在对跖点上、并按对跖点的高度下沉，症状同样是"整窗什么都没有"。
 * `SurfaceContact.sample` 用同一条约定（方向 = 船位 − 球心）。
 *
 * ## 线程约定
 *
 * `update` 只在**组合根的主线程**调用；`build` 是 625 顶点 × 多层噪声的 CPU 活，
 * 由 [buildScope]（`Dispatchers.Default`）后台算完，结果进 [completedBuilds] 队列，
 * 主线程下一次 `update` 时 `drain` 回 [TerrainStreamer.onBuildFinished]。
 * 时间**不是**同步机制：生成完成靠队列回执，不靠 `delay`（`modular-decoupling.mdc` §三）。
 *
 * @param content 房间侧容器（探针路径的挂载点；本类实际挂 [universeWorld]，content 只作兜底）
 * @param universeWorld 宇宙世界根实体提供者（`TerrainMeshPool` 的实体挂 `terrainRoot` 子节点下，
 *   `terrainRoot` 每次现挂到它返回的根下；世界可能被重建，所以**每次现取**而不是持有）
 * @param buildScope 后台生成作用域（组合根传 `Dispatchers.Default`）
 * @param slotCapacity 槽位数，必须与 [TerrainStreamer.slotCapacity] 相同
 */
class TerrainSurfaceRig(
    private val content: SpatialViewContent,
    private val universeWorld: () -> Entity?,
    private val buildScope: CoroutineScope,
    private val slotCapacity: Int = TerrainStreamer.DEFAULT_SLOT_CAPACITY,
    /**
     * 片元着色器材质的 bundle 内全路径；`null` = 顶点色路径（默认）。
     *
     * 非 `null` 时切到切片 F1 的片元着色器（`terrainChunk.glsl`）：上传后写
     * [TerrainChunkShaderParams]（含锚点相对偏移）到该槽位，光照 / 雾 / 色板逐像素现算。
     */
    private val shaderMaterialPath: String? = null,
    /**
     * 地形自阴影的数据源（组合根唯一开关，默认 [DisabledHorizonShadowSource]）。
     *
     * 只在 `shaderMaterialPath != null`（片元路径）时有意义：自阴影是片元的活，
     * 顶点色路径没有贴图通道。取证实现在 [ConstantHorizonShadowSource]。
     */
    private val horizonSource: HorizonShadowSource = DisabledHorizonShadowSource,
    /**
     * 地形载体路径（`design/tiled-terrain-path.md` §9）。
     *
     * 只在构造时决定一次：两条路径的槽位数量不同（环带 36 / 瓦片流 64），
     * 换路径要重建槽位池，代价是"整片地形重建一遍"。所以运行时改这个开关必须重新落地。
     */
    private val terrainPath: TerrainPath = TerrainPath.RING_BAND,
) {

    /** ENU → Stage 的根变换实体。只存 Transform，不存网格（§6.3）。 */
    private val terrainRoot: Entity = Entity().apply { setName("TerrainRoot") }

    /** `terrainRoot` 当前挂在哪个宇宙世界根下（`null` = 还没挂）。世界重建后变，检测到就重挂。 */
    private var attachedWorld: Entity? = null

    /** 槽位资源池；实体挂 [terrainRoot] 下，`place` / `show` 由本类在上传后调。 */
    private val pool =
        TerrainMeshPool(content, slotCapacity, parent = terrainRoot, shaderMaterialPath = shaderMaterialPath)

    /**
     * **全球壳**（S 层，BUG-0359）：整颗天体的低模立方球，常驻在 [terrainRoot] 下。
     *
     * 它回答"代理被收掉之后，整颗球由谁画"：近层（瓦片流）只画窗外方向的一小块，
     * 壳负责剩下的全部 —— 包括近层缺块、换级、起飞退层这些时刻。
     * 一颗天体一份，会话内不销毁；离开贴地带只隐藏（[reset] / [setOwnershipActive]）。
     */
    private val shell = TerrainShellLayer(terrainRoot)

    /**
     * **体心临边光晕**（A 层，BUG-0360）：行星剪影外面那一圈大气，常驻在 [terrainRoot] 下。
     *
     * 它补的是"曲壳带入口 → 100 km"这一段（旧实现这里**一点大气都没有**）：
     * 眼心天穹在这段高度上已经是错的（会把整片太空染蓝），只有"以天体为心的一圈光"
     * 成立。强度曲线见 [com.spacetraveler.surface.AtmosphereLayerFade]。
     *
     * 与壳的区别：壳是**不透明**的几何（近层缺块时兜底），光晕是**加法**装饰
     * （不写深度，但测深度 —— 被自己的地形挡住的那半边不画）。
     */
    private val limbHalo = TerrainLimbHaloLayer(terrainRoot)

    /**
     * 顶点色里装什么：片元路径装**未受光的原色**（片元自己算光照与雾），
     * 顶点色路径装烘好的最终色（那个材质不做光照）。两条路径互斥，所以由构造开关一次决定。
     */
    private val vertexColorRole: TerrainChunkMeshBuilder.VertexColorRole =
        if (shaderMaterialPath != null) {
            TerrainChunkMeshBuilder.VertexColorRole.PURE_ALBEDO
        } else {
            TerrainChunkMeshBuilder.VertexColorRole.LIT_SURFACE
        }

    /** 流式调度状态机（纯逻辑）。 */
    private val streamer =
        TerrainStreamer(
            slotCapacity = slotCapacity,
            // 两条路径的稳态更换速率不同：环带整环刷新（8 块/秒足够），
            // 瓦片流逐块生长且与地速成正比（50 m/s 约 24 块/秒），
            // 准入低于它就会"永久欠账"，见 `TileBudget.DEFAULT_NEW_TILES_PER_SECOND`。
            maxNewChunksPerSecond =
                if (terrainPath == TerrainPath.TILED) {
                    TileBudget.DEFAULT_NEW_TILES_PER_SECOND
                } else {
                    TerrainStreamer.DEFAULT_MAX_NEW_CHUNKS_PER_SECOND
                },
        )

    /**
     * 瓦片流规划器（`SURF-12`）。只在 [terrainPath] 为 [TerrainPath.TILED] 时使用。
     *
     * 叶子数上限 = 槽位数：计划里**每一块都必须有槽**，否则最外环会被 `take(slotCapacity)` 截掉，
     * 表现为"脚下到中景都在、远处一条硬边"（环带历史上就是这么踩的）。
     */
    private val tiledPlanner = TiledTerrainPlanner(TiledPlannerSettings(maxLeafCount = slotCapacity))

    /** 最近一帧的瓦片流计划（日志与雾距标定用；环带路径恒为 `null`）。 */
    private var lastTiledPlan: TerrainTilePlan? = null

    /**
     * 本帧的**边界缝合表**：细块的哪条边要落在哪条粗弦上（[TerrainSeamStitch.plan] 的结果）。
     *
     * 只在瓦片流路径上非空；叶子集变化时才重算（见 [seamStitchSignature]）。
     * 键是块地址，值是四条边的弦高数组；建块时按 [ChunkEdgeChords.heightAt] 查表。
     */
    private var seamStitch: Map<TerrainChunkKey, ChunkEdgeChords> = emptyMap()

    /**
     * [seamStitch] 对应的叶子集指纹（+ 天体种子与半径）。
     *
     * 为什么用指纹而不是"每帧重算"：`plan` 是 O(叶数 × 邻块数) 的扫描，
     * 覆盖 63 块时每帧都跑一遍没有收益 —— 弦只随**叶子集合/级别**变化，
     * 而这两者已由规划器的滞回稳定住了（BUG-0350）。
     */
    private var seamStitchSignature: Long = 0L

    /**
     * 上一帧的脚下方向（天体坐标，单位向量）：用来算**地速**。
     *
     * 为什么不用飞船遥测的速度：载体只需要知道"地形每秒要被换掉多少块"，
     * 那是**相对地面**的切向速度（垂直起降时它接近 0，哪怕爬升很快也不需要换块）。
     * 用脚下点的角位移 × 半径 / dt 得到的就是这个量，与飞船的绝对速度、姿态都无关。
     */
    private var previousAnchorDirection: DoubleVec3? = null

    /**
     * 平滑后的地速（米/秒）。只升不降的**快升慢降**包络：`max(本帧, 上帧 × 0.9)`。
     *
     * 上升立即生效（不然起飞那一刻会先欠一批块），下降约 10 帧（0.3 s）消退，
     * 免得一帧卡顿把速度读数打到 0、计划又突然变细、下一帧再变粗 —— 那就是自己造的一次 LOD 抖动。
     */
    private var smoothedGroundSpeedMps: Double = 0.0

    /**
     * 上一帧瓦片流的叶子集合：喂回规划器做**分裂/合并滞回**。
     *
     * 规划器本身是无状态的纯函数，滞回所需的"这块上一帧是不是已经拆开了"必须由调用方保存。
     * 只有 64 个键，每帧重建一次的成本可以忽略。
     */
    private var previousTiledLeaves: Set<TerrainChunkKey> = emptySet()

    /**
     * 上一帧的**种子级别**（喂回 [TiledTerrainPlanner.baseLevelWithHysteresis]）。
     *
     * `NO_PREVIOUS_BASE_LEVEL` = 还没有历史。清场（换天体 / 退出贴地带）时必须一起复位：
     * 新天体的半径与地平线完全变了，旧级别没有意义。
     */
    private var previousTiledBaseLevel: Int = TiledTerrainPlanner.NO_PREVIOUS_BASE_LEVEL

    /** `T3-TILED` 日志的帧计数：每 [TILED_LOG_EVERY_FRAMES] 帧打一行，不做逐帧日志。 */
    private var tiledLogFrames: Long = 0L

    /** 当前天体尺度（含种子 / 半径 / 是否有大气）。 */
    private var body: BodyScale? = null

    /** 当前天体高度场（顶点高度的唯一来源）。 */
    private var field: TerrainHeightField? = null

    /** 指向主星的方向（天体坐标，单位向量）：片元路径写 uniform，顶点色路径烘进顶点色。 */
    private var sunDirection: DoubleVec3 = DoubleVec3(1.0, 0.0, 0.0)

    /**
     * 临边大气色（线性光，满白昼值）：A 层光晕的基色。
     *
     * 与 T2 圆面的 `hazeColor` **同一份来源**（`GroundSkyPalette.daySkyOf(climate)`，
     * 见 `PlanetSurfaceRecipe`）—— 换层时那一圈的颜色才不会跳。
     * 在 [attach] 里按天体气候档写一次，之后只读（每帧重算等于每帧建对象）。
     */
    private var limbHaze: PaletteColor = PaletteColor(0.0, 0.0, 0.0)

    /**
     * 光照是否被烘进了顶点色（= 没有片元材质，走 `UnlitMaterial` 降级路径）。
     *
     * ## 为什么要暴露这条（BUG-0169）
     *
     * 太阳方向是**外部光照场**，物理上它不该改变地形几何：几何（顶点位置 / 法线 / 顶点色里的
     * 反照率）都是天体自身的属性，只有"这一帧谁在照它"属于外部输入。
     * 片元路径把太阳放在 uniform 里（[setSunDirection] 就地重写，零重建）；
     * 顶点色路径把 `Lambert × 距离雾` 烘死在顶点色里，改太阳必须重烘顶点数据 ——
     * 那条路径只在 bundle 加载失败时使用，所以允许退回到"重建一次"。
     *
     * 组合根按这一项二选一，**不要**在别处再判断一遍（`modular-decoupling.mdc`：开关只在组合根）。
     */
    val bakesLightIntoVertexColor: Boolean
        get() = vertexColorRole == TerrainChunkMeshBuilder.VertexColorRole.LIT_SURFACE

    /**
     * **全球壳是否已经画上**（= 组合根可以安全地收掉球面代理 / T2 窗面的唯一条件）。
     *
     * 为什么交接门必须挂在它身上（BUG-0359）：代理一淡出，整颗球就没有任何一层在画；
     * 而近层只覆盖窗外方向的一小块。壳是"整颗球"的那一层，所以
     * "壳没就绪 ⇒ 代理不许淡出"。近层的块数只决定**叠加质量**，不再决定交接。
     */
    val isShellReady: Boolean
        get() = shell.isReady

    /** 全球壳这一层的一行读数（`SURFACE-LAYERS` 取证用：未建 / 可见 / 隐藏）。 */
    fun shellReadout(): String = shell.describe()

    /**
     * 把当前的近景视差深度倍率（`DebugSwitches.terrainReliefDepthScale`）重写到全部片元槽位。
     *
     * 与 [applySunDirection] 同一分工：倍率只进一个 uniform，几何 / 顶点色 / 法线都不变，
     * 所以**不重建、不重新上传**。`surface relief <倍率>` 走这里 —— 这是"同一机位扫深度"
     * 的唯一通道（跨构建 A/B 会连机位一起换掉，读数不可比，见 BUG-0220）。
     *
     * 顶点色路径（[bakesLightIntoVertexColor]）没有片元着色器，返回 0：
     * 那条路径本来就没有视差（降级路径），不需要也不该假装生效。
     *
     * @return 实际写入的槽位数
     */
    fun applyReliefDepthScale(): Int =
        if (bakesLightIntoVertexColor) 0 else pool.setReliefDepthScale(DebugSwitches.terrainReliefDepthScale)

    /**
     * 把照片细节贴图（T4）的混合权重重写到全部片元槽位。
     *
     * 与 [applyReliefDepthScale] 同一条分工：权重只进一个 uniform，贴图与 UV 不变，
     * 所以同一机位上 `surface texture 0` 与 `surface texture 1` 的差就是**贴图这一层**。
     * 权重 0 时片元里的 `texWeight > 0.002` 不成立 ⇒ 与 T4 之前的画面逐位相同。
     *
     * @return 实际写入的槽位数（顶点色路径恒 0：那条路径没有贴图通道）
     */
    fun applyDetailTextureMix(): Int =
        if (bakesLightIntoVertexColor) 0 else pool.setDetailTextureMix(DebugSwitches.terrainDetailTextureMix)

    /**
     * 把照片细节贴图**宏观层**的强度重写到全部片元槽位（T5，2026-11-29）。
     *
     * 宏观层与细节层是同一张图的两次取样，但解决两个问题：细节层管"近处像不像土"，
     * 宏观层管"30 m 外有没有网格"。分开一个入口，才能在**同一机位**上说清是哪一层起了作用。
     *
     * @return 实际写入的槽位数（顶点色路径恒 0：那条路径没有贴图通道）
     */
    fun applyDetailMacroStrength(): Int =
        if (bakesLightIntoVertexColor) 0 else pool.setDetailMacroStrength(DebugSwitches.terrainMacroStrength)

    /**
     * 设置载具照明灯的增益（0 = 关灯），并立刻重写已占用槽位的灯心 / 增益。
     *
     * ## 谁是"灯"
     *
     * 舱内宿主（`PortholeEditorHost`）里观察者就在船里，所以灯心就是观察者位置：
     * 不需要另求"船的地面投影点"，也就不需要第二套坐标。地表 Stage（`SurfaceWorldRig`）
     * **不开这盏灯** —— 那时灯本应跟着停着的船，而玩家身边的一圈亮由 `AvatarLamp` 负责，
     * 两者叠在一起会把夜面照成白昼（同一处说明见 `ShipLamp` 类注释的分工表）。
     *
     * @param gain 期望增益（会被 `ShipLamp.clampGain` 夹到 0…1.5）
     * @return 本次实际写入的槽位数（0 = 还没有片元槽位，下一次 [update] 会补写）
     */
    fun setShipLampGain(gain: Float): Int {
        shipLampGain = ShipLamp.clampGain(gain)
        // 置空 = 下一帧必写（即使船没动）：改增益不能等位移
        appliedShipLampOrigin = null
        val observer = lastObserverPositionM ?: return 0
        return pumpShipLamp(observer)
    }

    /**
     * 把调试开关里的载具灯增益应用到当前 rig（`surface lamp <增益>` 用）。
     *
     * @return 实际写入的槽位数；顶点色路径恒 0（那条路径的光照烘在顶点色里，没有灯端口）
     */
    fun applyShipLamp(): Int =
        if (bakesLightIntoVertexColor) 0 else setShipLampGain(DebugSwitches.shipLampGain)

    /** 载具照明灯的一行读数（`surface lamp` 回执 / `SURFACE-LAYERS` 取证用）。 */
    fun shipLampReadout(): String {
        val origin = appliedShipLampOrigin
        return if (shipLampGain <= 0f) {
            "关（增益=0）"
        } else if (origin == null) {
            "开（增益=${"%.2f".format(shipLampGain)}，还没写过槽位）"
        } else {
            "开（增益=${"%.2f".format(shipLampGain)} 衰减=${ShipLamp.FALLOFF_M.toInt()}m " +
                "槽位=${shipLampAnchors.size}）"
        }
    }

    /**
     * 应用新的太阳方向（外部光照场），**不重建**槽位、不碰 [body] / [field] / 渐进装配状态。     *
     * 与 [attach] 的分工（第一性原理）：
     * - [attach] 只在**天体身份**变化时调（半径 / 高度场 / 种子）—— 那会改顶点布局；
     * - 本函数只改"这一帧谁在照它"—— 片元路径**只重写 uniform**，已上传的块立刻按新太阳着色；
     *   顶点色路径（[bakesLightIntoVertexColor]）没有 uniform 可写，只记下新方向，
     *   由调用方重烘（那条路径是 bundle 加载失败时的降级，允许重建一次）。
     *
     * 角度变化小于 [SUN_DIRECTION_SAME_DOT] 时视为没变。产品里太阳对同一颗天体恒定，
     * 这一条只服务 `sun phase` 取证指令与将来的自转 / 公转时间轴。
     *
     * @param direction 新的指向主星方向（天体坐标；长度不要求为 1）
     * @return `true` = 方向确实变了（片元路径已就地生效）；`false` = 方向没变或输入退化
     */
    fun applySunDirection(direction: DoubleVec3): Boolean {
        if (direction.length() < 1e-9) return false
        val normalized = direction.normalized()
        if (SunDirectionChange.isSame(sunDirection, normalized)) return false
        sunDirection = normalized
        // 壳的光照是**烘在顶点色**里的（与顶点色路径同一条口径）：方向一变就得重烘，
        // 否则壳与近层会半边明半边暗（调试 `sun phase` 才走这条，产品里太阳对同一颗天体恒定）。
        if (shell.isReady) {
            shell.release()
            Log.i(TAG, "T3-SHELL: 太阳方向变化，壳待重建（顶点色烘光照）")
        }
        if (!bakesLightIntoVertexColor) {
            // 返回值只用于回执：装配期还没有槽位时是 0，方向照样已经记下（新块上传时写进去）。
            pool.setSunDirection(normalized)
        }
        return true
    }

    /**
     * 当前地平线图的世界位置（`null` = 还没有可用的图 / 用的是与位置无关的常量图）。
     *
     * 每块地形写参数时用它折算取样基；图换了就必须把**所有已占用的槽位**重写一遍，
     * 否则老块还在用旧中心查新图（阴影像素会整体平移，正是最难看出来的一种错）。
     */
    private var horizonFrame: HorizonMapFrame? = null

    /** 已绑定的地平线图中心（米，天体坐标系），只用于日志去重与"这次要不要重绑"的判断。 */
    private var horizonBoundCenterBodyM: DoubleVec3? = null

    /**
     * 细节贴图（T4）的**固定**取样框架：落地时按落点方向建一次，之后不随玩家移动更新。
     *
     * 为什么不跟着地平线图的 east/north 走：那两条轴随玩家位置转动，而偏置是
     * `dot(块锚点, 东向) / TILE_M`，锚点在 6.4e6 量级 ⇒ 轴转 0.0006 rad 就是 4 km 的点积变化，
     * 整片贴图会重新掷一次（见 [DetailTextureFrame] 的类注释）。
     *
     * 名字里带 `Texture` 不是啰嗦：[writeShaderParamsIfEnabled] 里有一个局部
     * `val detailFrame = TerrainChunkDetailFrame.of(...)`（噪声格号），字段若也叫 `detailFrame`
     * 会在那个函数里被局部变量遮蔽，编译期直接报"找不到 `biasFor`"（2026-11-29 踩过）。
     */
    private var detailTextureFrame: DetailTextureFrame? = null

    /** 细节贴图加载结果（**后台线程写**，主线程读）。`null` = 还没加载完 / 加载失败。 */
    @Volatile
    private var detailTextureBundle: GroundDetailTextures.Bundle? = null

    /** 是否已经发起过细节贴图加载（只发一次）。 */
    private var detailTextureLoadStarted = false

    /** 是否已经把细节贴图绑进池子（只绑一次）。 */
    private var detailTexturesBound = false

    /** 当前天体外观（色板 / 海平面）。片元路径用它构造 [TerrainChunkShaderParams]；顶点色路径不读。 */
    private var appearance: PlanetAppearance? = null

    /**
     * 上一帧传给着色器 / 顶点色的**雾饱和距离**（米，本带真实覆盖半径，见 [BAND_OUTER_RING_HALF_SPAN]）。
     *
     * 只用于 `describe()` 回读：它是"地面在哪儿溶进天空"的唯一判据，
     * 算错过一次（整跨当半径），所以必须能一条日志读到，而不是靠看图猜。
     */
    private var lastViewDistanceM: Double = 0.0

    /** 本帧**真实**覆盖（米）：`渲染覆盖 × 压缩系数`。只进诊断，画面一律用渲染空间。 */
    private var lastRealViewDistanceM: Double = 0.0

    /** 本帧远带压缩系数 `k ≥ 1`；`1` = 不压缩（覆盖 ≤ 100 km）。 */
    private var lastCompression: Double = 1.0

    /** 上一次写进 `terrainRoot` 的等比缩放（`1/k`）：相对变化小于 1e-3 就跳过 ECS 写。 */
    private var lastAppliedRootScale: Float = 1f

    // ─── 载具照明灯（2026-12-11）──────────────────────────────────────────────
    /** 当前增益（0 = 关灯）。只有舱内宿主会打开它；地表 Stage 的 rig 保持 0。 */
    private var shipLampGain: Float = 0f

    /** 片元槽位 → 该槽位网格的块锚点（天体坐标，米）：算"灯心 − 块锚点"用。 */
    private val shipLampAnchors = HashMap<Int, DoubleVec3>()

    /** 上一次真正写进材质的灯心（天体坐标，米）：`null` = 还没写过，下次必写。 */
    private var appliedShipLampOrigin: DoubleVec3? = null

    /** 上一次真正写进材质的增益（`NaN` = 还没写过）。 */
    private var appliedShipLampGain: Float = Float.NaN

    /** 上一帧的观察者位置（天体坐标，米）：[setShipLampGain] 要在更新之外就地重写时用。 */
    private var lastObserverPositionM: DoubleVec3? = null

    /**
     * 本帧地形**真实画到多远**（米）= 传给着色器的雾饱和距离（[lastViewDistanceM]）。
     *
     * ## 为什么组合根要读它（BUG-0217）
     *
     * 地表天空层（穹顶 / 云 / 太阳盘）是"读深度、不写深度"的透明层，只有**比地形远**
     * 才会被地形挡住。地形画到多远这个数只有本类知道（由 LOD 环带算出来），
     * 所以天空层半径必须从这里反算，不能在组合根另写一个常数（眼高变了覆盖就变）。
     *
     * `0` = 这一帧还没算（还没 attach / 首帧）⇒ 调用方按"地形很小"处理。
     *
     * ## 2026-12-11 晚：这是**渲染空间**的米，不是真实米
     *
     * 远带压缩（[TerrainRenderCompression]）把整片地形按 `1/k` 缩小，所以这里报的是
     * `真实覆盖 / k`，恒 ≤ [SurfaceDrawDistance.GROUND_DRAW_CEILING_M]。天穹半径按它反算
     * ⇒ 天穹也恒 ≤ 150 km，与压缩前的深度预算**完全一致**。真实覆盖见 [realViewDistanceM]。
     */
    val viewDistanceM: Double get() = lastViewDistanceM

    /**
     * 本帧地形**真实**画到多远（米）= 渲染覆盖 × 压缩系数。
     *
     * 只进日志与诊断：画面、雾、天穹一律用渲染空间的 [viewDistanceM]。
     * 两个数在 1.4 km 以下相等（不压缩），越高差得越多（地球 200 km 时差 16 倍）。
     */
    val realViewDistanceM: Double get() = lastRealViewDistanceM

    /**
     * 本帧远带压缩系数 `k ≥ 1`（1 = 不压缩）。
     *
     * 单一写者是 [update]；读它的只有诊断（`T3-TILED` / `tiledReadout`）。
     */
    val renderCompression: Double get() = lastCompression

    /** 后台算完、还没被主线程认领的生成结果（键 → 网格；`null` = 生成失败）。 */
    private val completedBuilds = ConcurrentLinkedQueue<Pair<TerrainChunkKey, ChunkMesh?>>()

    /** 已生成完、等上传的顶点（键 = 进入 `pendingUpload` 的块）。 */
    private val builtMeshes = HashMap<TerrainChunkKey, ChunkMesh>()

    /** 是否已装好天体上下文并建满槽位（建满前 [TerrainStreamer] 不驱动，见 [pumpPreparing]）。 */
    val isReady: Boolean get() = pool.isFull

    /**
     * 上一帧流式调度的**已上屏块数**（`TerrainStreamTick.residentChunkCount`）。
     *
     * 只作 [apertureContentReady] 的输入；`0` = 这一帧还没 tick / 没有天体。
     */
    private var lastResidentChunkCount: Int = 0

    /** 上一帧流式调度的**计划块数**（`TerrainStreamTick.wantedChunkCount`）；`0` = 没有天体。 */
    private var lastWantedChunkCount: Int = 0

    /**
     * 门洞里**已经能看**没有（R10 紫色光幕的判据）。
     *
     * ## 为什么不是 [isReady]
     *
     * [isReady] 是 `pool.isFull`——"槽位建满、流式器可以驱动"，那是装配阶段的读数。
     * 2026-12-02 上机实测：舱内门装配后 `isReady` 一直是 `false`（`占用=22/64`、地形早就
     * 在画），紫幕因此一直盖到 `8.0 s` 超时才淡出 —— 门后明明已经有世界，玩家却盯着
     * 一块紫板 8 秒（BUG-0239）。
     *
     * 这里改用接管门同一条门槛（[TerrainTakeoverGate]：计划块数里至少 9 块已上屏，
     * 计划不足以画 9 块时按计划数放宽）。它是项目里既有的"窗外不许是空的"判据，
     * 不另立第二套阈值。
     */
    val apertureContentReady: Boolean
        get() = TerrainTakeoverGate.canTakeOver(lastResidentChunkCount, lastWantedChunkCount)

    /**
     * 当前**真正可见**的地形槽位数（读 ECS `ModelComponent.isVisible`，不是流式器记账）。
     *
     * ## 为什么要单列这一项（BUG-0127）
     *
     * 带外每帧都会调 [reset]（幂等），但"调过 reset"与"实体已经不可见"是两件事：
     * `占用 / 在画 / 裙边` 全是记账，撤所有权时它们能被清成 0，而 ECS 里的槽位
     * 仍可能是 `isVisible = true`。用户报"起飞后带着地表一起飞"时，旧读数全显示干净，
     * 正是缺这一项。判据只有它：带外读它必须为 0。
     */
    val visibleSlotCount: Int get() = pool.visibleSlotCount

    /**
     * 画面归属是否还在这套地形上（组合根在离开贴地带时置 `false`）。
     *
     * ## 为什么要有这个门（BUG-0127 的结构修复）
     *
     * 旧实现只靠"调用方在每条退出路径上调 [reset]"来保证不残留。退出路径已经出现过
     * 五条（半角 / 视距 / 无天体 / 跃迁档 / SYSTEM-DETACH），而 `advanceSystemCruise`
     * 还有若干提前 `return` 到不了半角判据。声明式归属让"漏调 reset"退化成
     * "这一帧不多画一块"，而不是"地形永久留在舱室里"。
     *
     * 置 `false` 时**立刻**把全部槽位关可见（不等下一帧）；之后的 [update] 只记流式状态，
     * 不上传、不 `show`。置回 `true` 由 [advanceTerrainBand] 在真正要画的那一帧做。
     */
    private var ownershipActive: Boolean = true

    /**
     * 是否允许把已上传的块**上屏**（`ModelComponent.isVisible = true`）。
     *
     * ## 它治的是"接管点由流送速度决定"（BUG-0160 根因 F-b 的剩余部分）
     *
     * 实测：视距门在 543.5 m 打开，但"内环 9 块"要再等 **12 s** 才凑齐
     * （`在画` 0→9，期间地平距从 69.5 km 缩到 55.0 km，每次换块都要重烘），
     * 于是接管落在 **230 m**。这 12 s 与"门什么时候开"无关，只与"块什么时候传上来"有关。
     *
     * 拆法：带内把 `publishingVisible = false`，**上传照做、可见性关闭**；视距门一开
     * 就把这一位翻成 `true`，[TerrainMeshPool.showAllOccupied] 一帧内把已装好的块全部显出来。
     * 实测预装配带内（2 180 m 起）已经有足够时间把内环传完。
     *
     * ## 与 [ownershipActive] 的分工（不许合并成一位）
     *
     * | 位 | `false` 的含义 | 副作用 |
     * | --- | --- | --- |
     * | [ownershipActive] | "这套地形不负责这一帧的画面" | 一并隐藏全部槽位、**清空**流式记账与已建网格 |
     * | 本字段 | "这块地形现在不该被看见" | 只影响 `show()`，**记账与网格全部保留** |
     *
     * 合并会让"预装配"每次都被清空（`setOwnershipActive(false)` 会 `builtMeshes.clear()`），
     * 预上传就白做了 —— 这正是 2026-11-30 第一轮只用 `pumpAssemblyOnly()` 的原因。
     */
    private var publishingVisible: Boolean = true

    /**
     * 是否允许已上传的块上屏；`true` 时把**已经占用但隐藏**的槽位一次性显出来。
     *
     * 幂等。上游的调用点只有两处：视距门打开那一刻置 `true`，离开贴地带时置 `false`
     * （由 [setOwnershipActive] 与 [reset] 覆盖，不需要重复调用）。
     *
     * @param visible `true` = 允许上屏（并在本帧翻牌）；`false` = 只传不显
     * @return 本次翻牌真正显示出来的槽位数（`0` = 没有需要翻的）
     */
    fun setPublishingVisible(visible: Boolean): Int {
        if (publishingVisible == visible) return 0
        publishingVisible = visible
        if (!visible) {
            // 每进一次预装配带重新采一次"单块生成用时"（取证口径，不是产品行为）
            logSlowBuildsRemaining = 12
            // **只关可见性，不清记账**：预装配攒下的块要能原样显回来，
            // 流式器也必须仍然认为它们在画（见 TerrainMeshPool.hideAllOccupied 的注释）。
            val hidden = pool.hideAllOccupied()
            if (hidden > 0) Log.i(TAG, "T3-RIG: 上屏收起（预装配转隐藏）收起 $hidden 块")
            return hidden
        }
        val shown = pool.showAllOccupied()
        if (shown > 0) Log.i(TAG, "T3-RIG: 上屏翻牌（预装配转可见）显示 $shown 块")
        return shown
    }

    /**
     * 声明"窗外画面是否归这套地形"。
     *
     * 幂等；`false` 时顺带隐藏全部槽位并打一行日志（只在真的藏掉了东西时打，
     * 长时间跃迁不会每帧刷屏）。`true` 不会立刻画任何东西 —— 下一帧 [update] 按
     * 流式计划重新上传 / 上屏（与旧的"进带重新流式"完全一致）。
     *
     * @param active `true` = 地形可以画；`false` = 交还画面，槽位必须全部不可见
     */
    fun setOwnershipActive(active: Boolean) {
        if (ownershipActive == active) return
        ownershipActive = active
        if (!active) {
            val hidden = pool.hideAll()
            // 壳也一起交还：它挂在 terrainRoot 下，留着就是"整颗天体跟着船飞"
            shell.setVisible(false)
            // A 层光晕同理：加法亮环留在窗里比球体更显眼（它会跟着舱室一起飞）
            limbHalo.setVisible(false)
            streamer.reset()
            builtMeshes.clear()
            completedBuilds.clear()
            if (hidden > 0) {
                Log.i(TAG, "T3-RIG: 交还画面归属（隐藏 $hidden 块地形，后续帧不再上屏）")
            }
        }
    }

    /**
     * 是否正在渐进装配（[attach] 置位，[pumpPreparing] 建满后复位）。
     *
     * 装配期 [update] 只建槽、不驱动流式调度 —— 否则 [TerrainStreamer] 会按 36 个槽位
     * 排上传，而池子只建好了几个，`upload` 找不到槽位只能失败重试（BUG-0049 第 19 次）。
     */
    private var preparing: Boolean = false

    /** 仍要记录"建块用时"的条数（只记前若干块，取证够用且不刷屏）。 */
    private var logSlowBuildsRemaining: Int = 12

    /** 占位网格（后台生成，[pumpPreparing] 认领后建槽）。`@Volatile`：写线程是 [buildScope]，读线程是主线程。 */
    @Volatile
    private var placeholderChunk: ChunkMesh? = null

    /** 占位网格是否已提交后台生成（避免 [attach] 每帧重复提交）。 */
    private var placeholderSubmitted: Boolean = false

    /**
     * 换天体（或首次装配）：重建高度场上下文，**开始**渐进建槽（建满由 [update] 逐帧泵）。
     *
     * ## 槽位不因换天体而重建（设计 §6.5，BUG-0351）
     *
     * 旧注释写"槽位要重建：占位网格的顶点布局依赖半径"——**这条理由不成立**：
     * `TerrainChunkMeshBuilder` 的顶点数是常量 `(24+1)² + 4×24 = 721`，半径只改
     * `replaceWithMeshModel` 的**位置载荷**，不改资源尺寸。所以槽位与天体无关：
     *
     * - **已建满** ⇒ 调 [reset]（藏旧块 + 清占用记账），槽位 / 每槽材质原样复用；
     * - **没建满**（上次装配被打断 / 失败）⇒ 才 `pool.close()` 重建。
     *
     * 判据本身在 [TerrainSlotLifetime.reuseOnBodyChange]（纯函数，JVM 有测试）。
     * `pool.close()` 只摘 [terrainRoot] 下的槽位实体，[terrainRoot] 本身保留。
     *
     * 为什么这里**不再同步建满**：旧实现里 `preparePool()` 一次 `createWithMeshModel` 36 份，
     * 每份约 0.5 s，主线程帧回调里同步做完 ≈ 十几秒 → 越过 5 s 输入派发超时 ANR
     * （BUG-0049 第 19 次）。现在只登记上下文 + 把占位网格丢后台生成，贵的建件在
     * [pumpPreparing] 里每帧一份（时间闸门，见 [TerrainMeshPool.pumpPrepare]）。
     *
     * @return `true` = 已开始装配 / 已复用；`false` = 上下文缺失（调用方已判过，这里是防御）
     */
    fun attach(
        body: BodyScale,
        field: TerrainHeightField,
        sunDirection: DoubleVec3,
        appearanceOverride: PlanetAppearance? = null,
    ): Boolean {
        this.body = body
        this.field = field
        this.sunDirection = sunDirection
        // 临边大气色：与圆面 `hazeColor` 同一个入口、同一个值（气候档白昼天空色）。
        this.limbHaze =
            GroundSkyPalette.daySkyOf(body.climate).let {
                PaletteColor(it.red.toDouble(), it.green.toDouble(), it.blue.toDouble())
            }
        // 外观配方：与 `TerrainChunkMeshBuilder.colorOf` 同一个映射入口，保证片元路径与
        // 顶点色路径同貌。默认按岩质取；
        // 气巨 / 冰巨站在流体层顶上时由组合根传光谱海色板（`GasGiantSeaFloor.appearanceOf`），
        // 不能在这里再判一次类别 —— 否则"谁决定颜色"就有两个写者。
        this.appearance =
            appearanceOverride ?: PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
        // ## 槽位跨天体复用（设计 §6.5「整个会话不销毁，只换内容」，BUG-0351）
        //
        // 槽位里的三样东西都不依赖天体：`MeshResource` / `ModelEntity` / 每槽
        // `ShaderGraphMaterial`。顶点数恒为 721（24×24 quads + 裙边），半径只改
        // `replaceWithMeshModel` 的位置载荷。所以换天体时关闭槽位等于把
        // 36/64 份 `createWithMeshModel`（模拟器 64 槽合计 1982 ms）与每槽一份材质
        // 再付一遍 —— 这正是"换一颗行星降落又卡一次"的来源。
        //
        // `reset()` 会把旧天体的块整体藏掉并清占用记账（`key = null`），流式器随后按
        // 新天体重新排队；槽位本身原样留着，下一帧起直接 `replace` 换内容。
        val reuseSlots =
            TerrainSlotLifetime.reuseOnBodyChange(
                builtSlotCount = pool.readySlotCount,
                slotCapacity = pool.slotCapacity,
            )
        if (reuseSlots) {
            reset()
            preparing = false
            // 这条日志是 BUG-0351 的回归判据：换天体后必须出现"复用"，且**不得**再出现
            // `T3-POOL: 槽位建满` / `T3-POOL: 已释放`（除非载体路径变了或上一次没建满）。
            Log.i(
                TAG,
                "T3-RIG: 复用槽位 ${pool.readySlotCount}/${pool.slotCapacity}（换天体不重建，设计 §6.5 / BUG-0351）",
            )
        } else {
            pool.close()
            streamer.reset()
            builtMeshes.clear()
            completedBuilds.clear()
            preparing = true
            placeholderChunk = null
            placeholderSubmitted = false
        }
        logSlowBuildsRemaining = 12
        // 换天体 / 重新落地：取样框架按新落点重建（[update] 首帧用锚点方向建）。
        // 贴图本身是进程级资源，不重建（两张 512² 约 1 MB，重载一次 ≈ 1.8 s，KB C50）。
        detailTextureFrame = null
        // 槽位复用时不生成占位块：占位块只为"新槽位第一帧有东西可画"，
        // 而复用路径的槽位里本来就装着上一颗天体的块（已隐藏），
        // 再造一份 3 s/块的占位网格纯属白烧 CPU。
        if (!reuseSlots) submitPlaceholderBuild(body, field, sunDirection)
        return true
    }

    /**
     * 推进一帧：更新 [terrainRoot] 摆位、驱动流式调度、执行上传 / 归还 / 提交生成。
     *
     * @param frame 锚点系（[SurfaceFrame.anchorDirection] 径向向外，`bodyRadiusM` 必须与
     *   [attach] 的 `body.radiusM` 一致；不一致时块偏移会整体缩放）
     * @param skyToStage 天球 → Stage 的旋转（`session.state.value.skyRotation`）
     * @param viewpointWorldM 窗外世界的摆位视点（米，Stage 坐标）：**水平取窗心、竖直取船体接触面**。
     *   水平用窗心：Portal 只渲染窗平面之外的内容，按眼睛摆会把整片地形摆进房间
     *   （`PortholeSpace.nearestWindowCenterM`）；竖直必须用接触面：`eyeAboveGroundM` 是"船离地"，
     *   量在窗心高度上会把地形整体抬高（2026-12-02 模拟器实测 1.86 m）
     * @param eyeAboveGroundM 眼离**脚下地形**的高度（米），不是离平均球面 ——
     *   盆地 / 山谷处平均球面高度是负的，用错这个量 LOD 会按错误尺度选块、
     *   锚点也会整体偏移（2026-11-17「贴地整窗空白」的另一半根因）
     * @param viewDirectionBody 注视方向（天体坐标）；[DoubleVec3.ZERO] = 无偏好
     * @param deltaSeconds 距上一帧的秒数（令牌桶用）
     * @param isTerrainEnabled 这一帧是否允许用真几何（组合根 `canUseTerrainBand` 的结论）
     * @return 本帧调度结论（生成 / 上传 / 归还各自多少，日志用）
     */
    fun update(
        frame: SurfaceFrame,
        skyToStage: FlightQuat,
        viewpointWorldM: Vec3,
        eyeAboveGroundM: Double,
        viewDirectionBody: DoubleVec3,
        deltaSeconds: Double,
        isTerrainEnabled: Boolean,
    ): TerrainStreamTick {
        val currentBody = body ?: return emptyTick(isTerrainEnabled)
        // 画面归属已交还（离开贴地带 / 跃迁 / 飞出星系）：本帧只回 IDLE，不摆位、不上传、不 show。
        // 判据只看归属，不看调用方是不是漏了 reset —— 这正是 BUG-0127 的结构闸门。
        if (!ownershipActive) return emptyTick(isTerrainEnabled)
        ensureTerrainRootAttached()
        // 远带压缩（2026-12-11 晚）：整片地形以**眼睛为中心**等比缩小 `k` 倍，
        // 让渲染距离恒 ≤ 100 km，把深度比拉回贴地那一档（见 `TerrainRenderCompression`）。
        // 三处必须用同一个 `k`：根变换、雾距离、着色器参数 —— 少一处就会"几何缩了、雾没缩"。
        val compression = TerrainRenderCompression.factorFor(currentBody.radiusM, eyeAboveGroundM)
        lastCompression = compression
        placeTerrainRoot(
            frame = frame,
            skyToStage = skyToStage,
            viewpointWorldM = viewpointWorldM,
            // 锚点偏移也是"米"，必须同比例缩：否则地形会浮在眼睛上方 `h(1 − 1/k)` 米
            eyeAboveGroundM = eyeAboveGroundM / compression,
            uniformScale = (1.0 / compression).toFloat(),
        )

        // ---- 全球壳（S 层，BUG-0359）：先摆位，再泵装配 ----
        //
        // 顺序有意：壳必须在"代理淡出"之前就画上（组合根按 [isShellReady] 判交接），
        // 而它建件要付一次 `createWithMeshModel`（约 0.5 s）—— 放在 [preparing] 之前，
        // 让它与建槽并行地尽早完成，落地航段就只剩流式上传。
        // 位置写在体固定系米里：`terrainRoot` 已经承担了锚点、旋转与 `1/k` 压缩。
        val shellField = field
        if (shellField != null && shell.ensure(shellField, currentBody, sunDirection)) {
            shell.place(frame.anchorDirection, currentBody.radiusM)
            shell.setVisible(true)
        }

        // ---- 体心临边光晕（A 层，BUG-0360）：与眼心天穹互补地交接 ----
        //
        // 强度只由离地高度定（`AtmosphereLayerFade`，60 km → 120 km 交叉淡入淡出）：
        // 贴地时它是 0（这一圈会被自己的地形挡住，画了只是地平线上一道假亮线），
        // 太空侧是满强度 —— 于是"曲壳带入口 → 100 km"这一段终于有大气，
        // 而 100 km 上下不再是硬切。
        val limbStrength =
            if (currentBody.hasAtmosphere) AtmosphereLayerFade.limbStrength01(eyeAboveGroundM) else 0f
        if (limbStrength > 0f) {
            limbHalo.place(
                anchorDirection = frame.anchorDirection,
                bodyRadiusM = currentBody.radiusM,
                eyeAboveGroundM = eyeAboveGroundM,
                hazeColor = limbHaze,
                strength01 = limbStrength,
            )
        } else {
            limbHalo.setVisible(false)
        }

        // 细节贴图（T4）：框架按**首帧落点**建一次；贴图后台加载完这一帧就绑定。
        // 放在摆位之后、流式之前：绑定只需成功一次，晚一帧不影响任何判定。
        if (detailTextureFrame == null) detailTextureFrame = DetailTextureFrame.of(frame.anchorDirection)
        pumpDetailTextures()

        // 观察者位置（天体坐标，米）：锚点（脚下地形面）沿径向再加眼离地高度。
        // 片元雾与顶点色雾都用它，不传则 `TerrainChunkMeshBuilder` 不烘距离雾，
        // 地形块边缘会硬切到天空色（§5.5）。
        // 用 `frame.anchorPositionM` 而不是 `半径 + 眼高`：锚点已经含了地形高度，
        // 少了它，盆地里会把观察者算到平均球面上（2026-11-17 同一根因）。
        val observerPositionM = frame.anchorPositionM + frame.anchorDirection * eyeAboveGroundM

        // 地平线图：放在装配判断**之前**，这样首帧就能开始（常量图只产一次，
        // 真图按位移阈值决定要不要重烘）。绑定与取样基重写都在这里收口。
        pumpHorizonShadow(observerPositionM, currentBody)

        // 载具照明灯：灯心随船逐帧变，必须每帧（按位移阈值节流）重写，
        // 不能只在建块时写 —— 否则船一动，地面就留下一个钉住的光斑。
        lastObserverPositionM = observerPositionM
        pumpShipLamp(observerPositionM)

        // 渐进装配：建满槽位前只泵建槽，不驱动流式调度 —— 否则 streamer 按 36 槽排上传，
        // 而池子只建了几个，`upload` 找不到槽位只能失败重试（BUG-0049 第 19 次）。
        if (preparing) {
            pumpPreparing()
            if (preparing) return emptyTick(isTerrainEnabled)
        }

        // 毫米档常驻集每帧重算（36 次 sqrt，探针里已验成本可接受）
        val plan =
            TerrainLodPolicy.plan(
                bodySeed = currentBody.seed,
                bodyRadiusM = currentBody.radiusM,
                subPointDirection = frame.anchorDirection,
                eyeAltitudeM = eyeAboveGroundM,
            )
        // ---- 载体路径二选一（组合根唯一开关，渲染循环里不再判断）----
        //
        // 瓦片流：立方球四叉树 + 屏幕空间误差。计划由 `TiledTerrainPlanner` 每帧算一次，
        // 整份喂给 streamer（`externalPlan`），槽位账本仍由 `TerrainStreamer` 持有。
        // 环带：保持原样（`TerrainLodPolicy` 的 4 环 × 3×3）。
        val groundSpeedMps = updateGroundSpeed(frame.anchorDirection, currentBody.radiusM, deltaSeconds)
        val tiledPlan: TerrainTilePlan? =
            if (terrainPath == TerrainPath.TILED) {
                tiledPlanner.plan(
                    bodySeed = currentBody.seed,
                    bodyRadiusM = currentBody.radiusM,
                    subPointDirection = frame.anchorDirection,
                    eyeAltitudeM = eyeAboveGroundM,
                    viewDirection = viewDirectionBody,
                    // 地速决定"每秒要换掉多少块"：规划器据此抬高叶子边长下限，
                    // 把需求压回每帧一块的上传预算内（见 `TiledPlannerSettings.leafCrossSeconds`）
                    speedMps = groundSpeedMps,
                    // 上一帧的叶子：滞回的死区靠它，避免相机停在阈值上逐帧拆/合
                    previousLeaves = previousTiledLeaves,
                    // 上一帧的种子级别：持续下降时它让"种子换地址"只在越过 19% 余量后发生一次，
                    // 而不是每擦一次边界就把整份计划作废（BUG-0350 的 tile 形态）
                    previousBaseLevel = previousTiledBaseLevel,
                )
            } else {
                null
            }
        lastTiledPlan = tiledPlan
        updateSeamStitch(tiledPlan, field)
        if (tiledPlan != null) previousTiledLeaves = tiledPlan.ranked.mapTo(HashSet()) { it.key }
        if (tiledPlan != null) previousTiledBaseLevel = tiledPlan.baseLevel
        if (tiledPlan != null) {
            tiledLogFrames++
            if (tiledLogFrames % TILED_LOG_EVERY_FRAMES == 0L) {
                Log.i(
                    TAG,
                    "T3-TILED: ${tiledPlan.describe()} 地速=${"%.1f".format(groundSpeedMps)}m/s " +
                        "| ${streamer.statusText()}",
                )
            }
        }
        val pinned =
            when {
                !isTerrainEnabled -> emptySet()
                tiledPlan != null ->
                    // 父级兜底（Cesium 的 `forbidHoles`）：计划里还没上屏的叶子，
                    // 如果它的某个**祖先已经在画**，那个祖先这一帧不许淘汰 ——
                    // 这样"新叶子还在生成"的那几帧，屏幕上画的是粗一级的父块，而不是天空。
                    // 只保护最近的一个祖先，理由见 `TileResidency.protectedAncestors`。
                    TileResidency.protectedAncestors(
                        leaves = tiledPlan.ranked.map { it.key },
                        occupiedKeys = streamer.residentKeys(),
                        isResident = streamer::isResident,
                    )
                else ->
                    TerrainLodPolicy.millimeterPinnedChunks(plan, currentBody.radiusM, frame.anchorDirection, eyeAboveGroundM)
            }
        val tick =
            streamer.update(
                TerrainStreamRequest(
                    bodySeed = currentBody.seed,
                    bodyRadiusM = currentBody.radiusM,
                    subPointDirection = frame.anchorDirection,
                    eyeAltitudeM = eyeAboveGroundM,
                    viewDirection = viewDirectionBody,
                    deltaSeconds = deltaSeconds,
                    isTerrainEnabled = isTerrainEnabled,
                    pinnedChunks = pinned,
                    externalPlan = tiledPlan?.ranked,
                ),
            )
        drainCompletedBuilds()
        // 记下这一帧的"已上屏 / 计划"块数：门洞紫幕（R10）读它们判"洞里能不能看"（BUG-0239）。
        lastResidentChunkCount = tick.residentChunkCount
        lastWantedChunkCount = tick.wantedChunkCount

        // 理论地面视距（米）：**真实空间**，不夹上限 —— 它的用途是判"计划画到没画到地平线"。
        // 渲染空间的那个数（夹到 100 km）由压缩系数换算得到，见下面 `renderViewDistanceM`。
        val drawDistanceM = SurfaceDrawDistance.horizonReachM(currentBody.radiusM, eyeAboveGroundM)
        // 雾的饱和参照 = **本带真实画到多远**（最外环的覆盖半径），不是理论视距。
        //
        // 为什么必须换成真实覆盖：贴地时理论视距 11–28 km，几何只画到 1.95 km（5 m 高，4 环）。
        // 拿理论视距算雾 ⇒ 边缘处雾权重接近 0，地形边界直接硬切到天空色（"世界尽头"一刀）。
        // 换成真实覆盖之后，边缘那一条自然过渡到大气色，而屏幕面积最大的近处几乎不变 ——
        // 贴地时 1 km 外的地面只占地平线上极窄的一条角带（5 m 眼高：0.29° → 0.15°）。
        //
        // 注意 `BAND_OUTER_RING_HALF_SPAN` 是**半径**（1.5 块），不是 3×3 的整跨（3 块）：
        // 旧值按整跨算过一份，雾饱和点因此是真实覆盖的 2 倍，边缘永远停在半雾（2026-11-18 修）。
        //
        // 瓦片流直接用计划自带的 `coverageM`（已夹到地平距）：它的覆盖不是"最外环"，而是
        // "视锥内画到多远"，与雾的语义一一对应，不需要再乘环带常数。
        val bandEdgeM = plan.lastOrNull()?.let { it.chunkEdgeM * BAND_OUTER_RING_HALF_SPAN } ?: 0.0
        val realViewDistanceM =
            when {
                tiledPlan != null && tiledPlan.coverageM > 0.0 -> minOf(drawDistanceM, tiledPlan.coverageM)
                bandEdgeM > 0.0 -> minOf(drawDistanceM, bandEdgeM)
                else -> drawDistanceM
            }
        // 渲染空间 = 真实 / k。雾、着色器、天穹半径一律用这个数：
        // 否则 15 km 高度上"雾饱和在 524 km"而几何只有 100 km，整片地面都是同一档雾色。
        val renderViewDistanceM = realViewDistanceM / compression
        lastRealViewDistanceM = realViewDistanceM
        lastViewDistanceM = renderViewDistanceM

        for (task in tick.uploads) {
            val chunk = builtMeshes.remove(task.key)
            if (chunk == null) {
                streamer.onUploadFailed(task.key)
                continue
            }
            if (pool.upload(task.slotIndex, task.key, chunk)) {
                // 摆位用**这块网格自己的锚点**：海面块的锚点在半径上（水面），
                // 不是 `半径 + 块中心海床高` —— 两者在地球深海差 4.5 km（BUG-0153）。
                val bodyOffset = frame.toBodyOffset(chunk.anchorPositionM)
                pool.place(task.slotIndex, bodyOffset)
                writeShaderParamsIfEnabled(
                    task = task,
                    chunk = chunk,
                    observerPositionM = observerPositionM,
                    // 着色器在**局部真实米**里算雾与曲率（顶点数据没被缩，只有模型矩阵缩），
                    // 所以这里必须传真实覆盖 —— 传渲染米会让雾提前 `k` 倍饱和。
                    viewDistanceM = realViewDistanceM,
                )
                // 预装配期（视距门还没开）只传不显：槽位留着网格、`isVisible` 保持 false。
                // 门一开由 `setPublishingVisible(true)` 一帧内把已装的块全部显出来。
                if (publishingVisible) pool.show(task.slotIndex)
                streamer.onUploadFinished(task.key)
            } else {
                streamer.onUploadFailed(task.key)
            }
        }
        for (key in tick.evictions) {
            pool.hide(key)
            builtMeshes.remove(key)
        }
        // 顶点色雾烘在**真实**米上（块的顶点也是真实米，只是根变换缩了）——
        // 所以这里传真实覆盖，片元雾才传渲染米。两个数分开传是有意的，不是笔误。
        submitBuilds(tick, observerPositionM, realViewDistanceM, seamStitch)
        return tick
    }

    /**
     * 推进地平线图数据源：有新图就绑贴图，并把**所有已占用槽位**的取样基重写一遍。
     *
     * ## 为什么重写要遍历已占用槽位
     *
     * 取样基里的加性偏移 `biasU/biasV` 含「图中心 − 块锚点」。图中心一变，
     * 每一块（哪怕还在原地、还能画）的偏移都变了。只改新上传的块，老块会继续用旧中心查新图 ——
     * 阴影像素整体按「位移 / 全跨」平铺偏移，画面上表现为"走了一段路，山影慢慢从山上滑下来"。
     * 这种错不会报错、也不会闪，只能靠这条遍历避免。
     *
     * ## 成本
     *
     * 每次重烘最多 36 槽 × 4 个参数（`HorizonUvBasis` 的 4 个标量/向量再乘一次写入），
     * 只在跨过 512 m 阈值时发生一次。**不是每帧**。
     *
     * @param observerPositionM 观察者位置（天体坐标系，米）
     * @param currentBody 当前天体尺度
     */
    private fun pumpHorizonShadow(observerPositionM: DoubleVec3, currentBody: BodyScale) {
        val currentField = field ?: return
        // 顶点色路径没有任何贴图通道：直接不推进，免得白烘一张图。
        if (shaderMaterialPath == null) return
        val update = horizonSource.ensure(observerPositionM, currentBody, currentField) ?: return
        val bound = pool.bindHorizonTextures(update.textures)
        horizonFrame = update.frame
        val frame = update.frame
        if (frame == null) {
            // 与位置无关的图（取证用）：材质保留 `.usda` 默认基。
            Log.i(TAG, "T3-RIG: 地平线图已绑 贴图写入=$bound 次（无位置框架，取样基用默认值）")
            return
        }
        var rewritten = 0
        for (slotIndex in 0 until pool.readySlotCount) {
            val key = pool.keyOfSlot(slotIndex) ?: continue
            // 海面块的锚点在水面（半径），不在海床上 —— 取样基必须按同一个锚点算
            val center =
                blockCenterBodyM(key, seaSurface = pool.isSeaSurfaceSlot(slotIndex))
            if (pool.setHorizonUv(slotIndex, frame.uvBasisFor(center))) rewritten++
        }
        horizonBoundCenterBodyM = frame.centerBodyM
        Log.i(
            TAG,
            "T3-RIG: 地平线图已绑 贴图写入=$bound 次 取样基重写=$rewritten 槽 序号=${frame.bakedAtSerial}",
        )
    }

    /**
     * 细节贴图（T4）的一次性加载与绑定。
     *
     * 平台贴图加载必须在后台（`TextureResource.load` 实测 800–919 ms/张，KB C50），
     * 所以这里只做"发起 / 认领"两件事，每帧调一次：
     *
     * 1. 没发过 → 在 [buildScope] 里加载，结果进 [detailTextureBundle]；
     * 2. 加载好了、还没绑 → 写进池子里材质（一次就够，材质是共享的）。
     *
     * 失败不报错也不重试：没有细节层就是 T3 原来的程序化地表（`detailTexMix` 收不到贴图时
     * 片元里的权重分支不会生效），画面仍是"豹纹但能看"，但日志里必须留证据。
     */
    private fun pumpDetailTextures() {
        // 顶点色路径没有贴图通道：不加载，省 1 MB 与 1.8 s。
        if (shaderMaterialPath == null) return
        if (!detailTextureLoadStarted) {
            detailTextureLoadStarted = true
            buildScope.launch { detailTextureBundle = GroundDetailTextures.load() }
            return
        }
        val bundle = detailTextureBundle ?: return
        if (detailTexturesBound) return
        detailTexturesBound = true
        val bound = pool.bindDetailTextures(bundle.albedo, bundle.normal)
        Log.i(
            TAG,
            "T4-RIG: 细节贴图已绑 写入=$bound 次 边长=${GroundDetailTextures.TILE_M} m " +
                "均值=${GroundDetailTextures.MEAN_LUMINANCE} 权重=${DebugSwitches.terrainDetailTextureMix}",
        )
    }

    /**
     * 载具照明灯：把灯心（相对**各槽位自己的块锚点**）与增益重写到所有片元槽位。
     *
     * ## 为什么不能跟着 `setShaderParams` 走
     *
     * 那块逻辑只在**建块 / 摆位**时执行，而槽位是长期复用的：悬停时一块地可以几秒不重建。
     * 灯心若只在建块时写，船一动灯就留在地面上一个**钉住的光斑**。所以本函数每帧调，
     * 但按位移阈值 [SHIP_LAMP_REFRESH_STEP_M] 节流（`setParameter` 每次都要同步到原生侧，
     * 与项目其它 rig 同一条"只在实质变化时写"的纪律）。
     *
     * @param observerPositionM 观察者位置（天体坐标，米）。舱内它就在船里 ⇒ 灯心 = 观察者
     */
    private fun pumpShipLamp(observerPositionM: DoubleVec3): Int {
        val gain = shipLampGain
        val last = appliedShipLampOrigin
        if (last != null) {
            val movedM = (observerPositionM - last).length()
            if (movedM < SHIP_LAMP_REFRESH_STEP_M && gain == appliedShipLampGain) return 0
        }
        // 灯心 = 观察者 − 该槽位的块锚点；与 `eyeOffsetFromAnchorBody` 同一算法、同一精度约定
        val offsets = HashMap<Int, DoubleVec3>(shipLampAnchors.size.coerceAtLeast(1))
        for ((slotIndex, anchorBodyM) in shipLampAnchors) {
            offsets[slotIndex] = observerPositionM - anchorBodyM
        }
        val written = pool.setShipLamp(offsets, gain.toDouble())
        appliedShipLampOrigin = observerPositionM
        appliedShipLampGain = gain
        return written
    }

    /**
     * 片元路径下写一块地形的着色器参数（顶点色路径跳过）。
     *
     * 参数里含「锚点相对偏移」（块中心方向 / 高度 / 眼睛偏移），每块不同，
     * 所以每块上传 + 摆位后都要写一次。`shaderMaterialPath == null` 时直接返回。
     *
     * @param task 上传任务（含块地址与槽位号）
     * @param chunk 刚上传的这块网格：海面块的锚点与水深基线都在它身上
     * @param observerPositionM 观察者位置（天体坐标，米），算「眼睛 − 块锚点」偏移用
     * @param viewDistanceM 本带**画到多远**（米）：距离雾在它的 `0.6×` 处饱和。
     *   注意这不是理论地面视距（`SurfaceDrawDistance.groundDrawDistanceM`），而是
     *   "最外环真实覆盖"与理论视距的较小者 —— 否则贴地时地形边缘会硬切成天空。
     */
    private fun writeShaderParamsIfEnabled(
        task: TerrainChunkSlotTask,
        chunk: ChunkMesh,
        observerPositionM: DoubleVec3,
        viewDistanceM: Double,
    ) {
        if (shaderMaterialPath == null) return
        val currentBody = body ?: return
        val currentField = field ?: return
        val currentAppearance = appearance ?: return
        val anchorDirection = task.key.centerDirection()
        // 两块"高度"必须分开（BUG-0153）：
        //  - `anchorBodyM` 是**渲染锚点**：海面块在水面（半径），用它算眼睛偏移与细节格号；
        //  - `anchorHeightM` 是**高度基线**：海面块传块中心的真实海床高，片元据此得水深。
        //    压平后几何的径向分量恒为 0，若还传 0，`heightM` 会等于 0 ⇒ 走陆地分支，
        //    水面变成"没有细节的平色陆地"。
        val anchorBodyM = chunk.anchorPositionM
        val anchorHeightM = chunk.seabedHeightAtCenterM
        // 细节格坐标基准：必须用**与 `ChunkMesh` 同一个块锚点位置**（`TerrainChunkMeshBuilder`
        // 的 `anchorPosition`），否则片元还原出的绝对格坐标整块偏移，纹理相对地面滑移。
        val detailFrame = TerrainChunkDetailFrame.of(anchorBodyM)
        if (!detailFrame.isExact) {
            Log.w(
                TAG,
                "T3-RIG: 细节格号超出 float32 精确整数范围（半径 ${currentBody.radiusKm} km），" +
                    "${task.key.path()} 的细节可能有细缝",
            )
        }
        val params =
            TerrainChunkShaderParams(
                sunDirectionBody = sunDirection,
                anchorDirectionBody = anchorDirection,
                anchorHeightM = anchorHeightM,
                eyeOffsetFromAnchorBody = observerPositionM - anchorBodyM,
                palette = currentAppearance.palette.map { PaletteColor(it.r, it.g, it.b) },
                seaLevel01 = currentAppearance.seaLevel,
                amplitudeM = currentField.amplitudeM,
                viewDistanceM = viewDistanceM,
                hasAtmosphere = currentBody.hasAtmosphere,
                invTwoRadiusM = 1.0 / (2.0 * currentBody.radiusM),
                detailFrame = detailFrame,
                detailSeed = (currentBody.seed and DETAIL_SEED_MASK).toDouble(),
                // 雾的饱和色必须与穹顶、CPU 路径同源：天体的气候档决定白昼天空色
                // （火星 ARID = 暖尘，类地 TEMPERATE = 青蓝）
                daySky =
                    GroundSkyPalette.daySkyOf(currentBody.climate).let {
                        PaletteColor(it.red.toDouble(), it.green.toDouble(), it.blue.toDouble())
                    },
                // 地平线图取样基：图中心相对本块锚点的偏移。`horizonFrame` 为 `null` 时
                // 传 `null`，材质保留 `.usda` 默认基（取样结果与位置无关的场景：常量图 / 无图）。
                hasLiquidWater = currentBody.climate.hasLiquidWater,
                horizonUv = horizonFrame?.uvBasisFor(anchorBodyM),
                // 真实反照率途径：顶点色里装的是**未受光的原色**（见 [vertexColorRole]），
                // 片元拿它当底色。没有真实反照率的途径必须写 0，否则会把程序化色板色
                // 再当"真实贴图"用一遍（画面上与原来一致，但语义错了，排查时会误导）。
                usesVertexAlbedo = vertexColorRole == VertexColorRole.PURE_ALBEDO && currentField.usesRealAlbedo,
                // 载具照明灯（2026-12-11）：灯心 = 观察者 − 本块锚点（与 `eyeOffsetFromAnchorBody`
                // 同一算法）。建块时写一次，之后由 [pumpShipLamp] 按位移节流重写。
                // 关灯时写零向量：片元里 `gain <= 0` 会早退，但保持"参数是零"更好排查。
                lampOffsetFromAnchorBody =
                    if (shipLampGain > 0f) observerPositionM - anchorBodyM else DoubleVec3.ZERO,
                lampGain = shipLampGain.toDouble(),
            )
        pool.setShaderParams(task.slotIndex, params)
        // 记下这个槽位的块锚点：灯心是"观察者 − 各槽位自己的锚点"，每块不同
        shipLampAnchors[task.slotIndex] = anchorBodyM
        // 细节贴图（T4）的取样基：与 `detailTextureFrame`（不随玩家移动）配套，
        // 由池子把 **两条轴 + 两个偏置** 一起写进材质（轴不能写死在 `.usda`，
        // 见 `TerrainMeshPool.setDetailUv` 的说明）。
        detailTextureFrame?.let { frame ->
            val (biasU, biasV) = frame.biasFor(anchorBodyM, GroundDetailTextures.TILE_M)
            val invTile = 1.0 / GroundDetailTextures.TILE_M
            pool.setDetailUv(
                task.slotIndex,
                (frame.eastBody * invTile).toVector3(),
                (frame.northBody * invTile).toVector3(),
                biasU,
                biasV,
            )
            // 宏观层（T5）：轴由节点图从细节轴 × 1/3.7 得到，这里只写偏置。
            // 偏置必须按**宏观边长**单独算，否则块边界上宏观层会差出非整数格（直线接缝）。
            val (macroBiasU, macroBiasV) = frame.biasFor(anchorBodyM, GroundDetailTextures.MACRO_TILE_M)
            pool.setDetailMacroUv(task.slotIndex, macroBiasU, macroBiasV)
        }
    }

    /**
     * 离开 T3 / 进跃迁档 / 场景拆掉前：撤掉画面上的全部地形块，并清空全部记账。
     *
     * **必须调 [TerrainMeshPool.hideAll]**：槽位实体挂在 `terrainRoot` 下，而 `terrainRoot`
     * 停在窗外（窗心）。只清流式记账的话，36 块地面会继续可见、跟着舱室一起飞
     * （BUG-0127：跃迁时"周围伴随地表地形一起飞"）。
     *
     * **不清 [body] / [field] / 槽位资源**：下一次回到同一颗天体时直接复用已经建好的 36 份
     * 网格，只重新流式上传。清了就要 `pool.close()` + 重建 36 份
     * `createWithMeshModel`（约 0.5 s/份，见 BUG-0049 第 19 次），是"离开再回来"的严重卡顿。
     * 组合根同理不清 `terrainSurfaceRigBodyLabel`，否则这条复用路径永远走不到。
     *
     * @return 本次真正隐藏的槽位数（`0` = 本来就没有可见地形块）
     */
    fun reset(): Int {
        val hidden = pool.hideAll()
        // 壳一起藏：留在画面上就是"地形跟着船飞"（BUG-0127 的同一形态，只是换了实体）。
        // **不释放**：同一颗天体再进场时零成本再显（建件 0.5 s 不该付两次）。
        shell.setVisible(false)
        // A 层光晕同一条纪律：加法装饰一旦留在窗里，就是"太空里那道亮环跟着舱室飞"。
        limbHalo.setVisible(false)
        streamer.reset()
        builtMeshes.clear()
        completedBuilds.clear()
        lastViewDistanceM = 0.0
        lastTiledPlan = null
        seamStitch = emptyMap()
        seamStitchSignature = 0L
        // 滞回与地速的历史也必须清：换天体 / 重进贴地带后，上一段飞行的叶子集合与速度
        // 对新场景完全无效，留着会让第一帧就按"高速"选择粗块、并把旧键当成本帧的已展开节点。
        previousTiledLeaves = emptySet()
        previousTiledBaseLevel = TiledTerrainPlanner.NO_PREVIOUS_BASE_LEVEL
        previousAnchorDirection = null
        smoothedGroundSpeedMps = 0.0
        return hidden
    }

    /**
     * 地平线图一行读数（`horizon` 调试指令用）。
     *
     * 只回答"现在绑着什么"，**不主张画面**：绑定张数非 0 不代表片元真的采到了
     * （贴图槽名错了 setParameter 照样返回成功，KB 06 §4.0.10），
     * B1 的判据仍然只有截图。
     */
    fun horizonReadout(): String {
        val frame = horizonFrame
        val frameText =
            when {
                frame == null -> "常量图（无位置框架）"
                horizonBoundCenterBodyM == null -> "序号=${frame.bakedAtSerial}（取样基还没写）"
                else -> "序号=${frame.bakedAtSerial}（取样基已写）"
            }
        return "T3：绑定贴图=${pool.boundHorizonTextureCount} 槽位=${pool.readySlotCount} 图=$frameText"
    }

    /**
     * 瓦片流一行读数（`terrain status` 调试指令用）；环带路径返回 `null`。
     *
     * 两个部分都要打：计划（叶数 / 覆盖 / 误差 / 失衡）说明"几何应该是什么"，
     * 驻留（在画 / 建 / 传 / 槽）说明"现在已经画出来多少"。只看一个会误判 ——
     * 计划涨到 64 而槽位停在 3，说明卡在建块（不是计划错）。
     */
    fun tiledReadout(): String? =
        lastTiledPlan?.let {
            val stitchedBlocks = seamStitch.size
            val stitchedEdges = seamStitch.values.sumOf { chords -> chords.edgeCount() }
            val seam =
                if (DebugSwitches.terrainSeamStitch) {
                    "缝合=${stitchedBlocks}块/${stitchedEdges}边"
                } else {
                    "缝合=off（取证：复现跨级落差）"
                }
            "T3-TILED：${it.describe()} | $seam | ${streamer.statusText()}"
        }

    /**
     * 本 rig 的槽位容量（几何同屏叶子上限）。
     *
     * 只给 `T3-FRAME` 读数用：槽位是可调常量（64 → 96 的 P3 门控），
     * 日志里必须能读到**这一次构建真的用了几个槽**，否则 A/B 两次构建的读数分不清。
     */
    fun slotCapacityValue(): Int = slotCapacity

    /**
     * 边界缝合覆盖的紧凑读数（`T3-FRAME` 日志用）：`缝合=12块/27边` 或 `缝合=off`。
     *
     * 为什么进日志而不是只做调试指令：`terrain status` 只由舱内宿主处理（T3 白名单拒掉），
     * 贴地期间没有任何指令能读到它；而"画面里到底有没有缝合"正是贴地取证的第一判据。
     */
    fun seamReadout(): String {
        if (!DebugSwitches.terrainSeamStitch) return "缝合=off"
        val edges = seamStitch.values.sumOf { chords -> chords.edgeCount() }
        return "缝合=${seamStitch.size}块/${edges}边"
    }

    /** 释放全部资源与实体（幂等）。场景拆掉 / 换天体时调。 */
    fun dispose() {
        pool.close()
        // 壳的资源随 rig 一起关：换载体路径 / 拆场都走这里，漏关就是每换一次泄漏一份网格
        shell.release()
        // A 层光晕同生共死：一张贴图 + 一个材质 + 一张四边形，漏关就每次拆场泄漏一份
        limbHalo.release()
        attachedWorld
            ?.let { old -> runCatching { old.removeChild(terrainRoot) } }
            ?.onFailure { Log.w(TAG, "T3-RIG: 摘除 terrainRoot 失败 -> ${it.message}") }
        attachedWorld = null
        streamer.reset()
        builtMeshes.clear()
        completedBuilds.clear()
        body = null
        field = null
        // 预热状态一起复位：dispose 之后同一个实例不会再被使用（组合根置空后新建），
        // 但留着 `preparing = true` 会让下一个拥有者误以为"还在装配中"
        preparing = false
        placeholderChunk = null
        placeholderSubmitted = false
    }

    /**
     * 当前 [terrainRoot] 挂在哪个宇宙世界根下（**只读**，取证用）；`null` = 还没挂。
     *
     * 与 `PortholeSpace.sharedUniverseWorldRoot()` 比对同一个实体，才能分清
     * "门借用的世界"和"地形所在的世界"是不是同一份（施工图 §4.1 步骤 4）。
     */
    fun attachedWorldEntity(): Entity? = attachedWorld

    /** 一行读数（`T3-RIG` 日志用）。 */
    fun describe(): String =
        "路径=$terrainPath ${shell.describe()} ${limbHalo.describe()} 槽位=${pool.readySlotCount} 占用=${pool.occupiedSlotCount} 海面=${pool.seaSurfaceSlotCount} " +
            // 可见槽位（ECS 真实 isVisible）：带外必须为 0，否则就是"地形跟着船飞"（BUG-0127）
            "可见=${pool.visibleSlotCount} " +
            // 裙边槽位数：产品路径必须每一块都带裙边。只读 `ChunkMesh` 的字段证明不了接线，
            // 这里取的是**真正上传进槽位的那份网格**的计数（`TerrainMeshPool.upload` 写入）。
            "裙边=${pool.skirtSlotCount}/${pool.occupiedSlotCount} " +
            // 雾饱和点 = 本帧传给着色器的视距（米）：地形边缘在它处与天空同色。
            // 必须打出来，否则"地面在哪儿断掉"只能靠猜（旧值算错过一倍，见 BAND_OUTER_RING_HALF_SPAN）。
            "雾饱和=${"%.0f".format(lastViewDistanceM)}m " +
            "${streamer.statusText()} 上传=${pool.uploadCount}次 失败=${pool.uploadFailureCount} " +
            "根变换=${
                terrainRoot.components[TransformComponent::class.java]
                    ?.let { "有(${"%.2f".format(it.position.x)},${"%.2f".format(it.position.y)},${"%.2f".format(it.position.z)})" }
                    ?: "无"
            }"

    /**
     * 确保 [terrainRoot] 挂在当前宇宙世界根下。
     *
     * 世界可能被整场重建（`universeWorlds.clear()`），重建后旧根已死、`terrainRoot`
     * 若还挂在旧根上就永远不可见。所以**每次 `update` 现取**世界根，变了就摘旧挂新。
     * `terrainRoot` 本身不重建：它只存一个 Transform，槽位实体才是成本大头。
     */
    private fun ensureTerrainRootAttached() {
        val world = universeWorld() ?: return
        if (attachedWorld === world) return
        attachedWorld
            ?.let { old -> runCatching { old.removeChild(terrainRoot) } }
        runCatching { world.addChild(terrainRoot) }
            .onFailure { Log.w(TAG, "T3-RIG: 挂 terrainRoot 到世界根失败 -> ${it.message}") }
        attachedWorld = world
    }

    /**
     * 更新 [terrainRoot] 的 position 与 rotation（§6.3 的两行公式）。
     *
     * `position = 摆位视点 + 指向球心方向(Stage) × 眼离**脚下地形**的高度`：
     * 减掉的就是"视点到地面"这一段，所以锚点落在**地面**上，
     * 与 [SurfaceFrame.anchorPositionM]（`半径 + anchorAltitudeM`，调用方传地形高度）是同一点。
     *
     * **视点的竖直分量必须取船体接触面**（Stage 原点 y = 0），不是窗心的高度：
     * [eyeAboveGroundM] 的口径是"船离地"，把它量在一扇比船体高 1.86 m 的窗心上，
     * 画出来的地面就比飞行口径近 1.86 m（2026-12-02 模拟器：`离地=5.00m` 却画出 3.14 m）。
     * 水平分量仍取窗心（见调用处的理由）：只决定哪一块居中，不影响高度口径。
     */
    private fun placeTerrainRoot(
        frame: SurfaceFrame,
        skyToStage: FlightQuat,
        viewpointWorldM: Vec3,
        eyeAboveGroundM: Double,
        uniformScale: Float = 1f,
    ) {
        val transform = terrainRoot.components[TransformComponent::class.java] ?: run {
            // 探针（BUG-0123 §13）：`Entity()` 建出来的空实体未必带 TransformComponent。
            // 这一行若无条件打出来，说明整片地形留在 Stage 原点 —— 症状就是"24 块在画、
            // 窗内什么都没有"（Portal 只画窗平面之外，原点那一堆被裁掉或盖在房间里）。
            Log.w(TAG, "T3-RIG: terrainRoot 没有 TransformComponent，整片地形会留在原点（窗内不会有地形）")
            return
        }
        // position = **摆位视点** + 指向球心方向(Stage) × 眼离脚下高度（§6.3 原文）。
        // 水平用窗心而不是眼睛：船外的世界是 Portal，只渲染窗平面之外的内容，
        // 按眼睛摆（眼睛还在房间侧、离窗平面几米）会让整片地形落在窗外世界之外而不可见。
        // 竖直用船体接触面（调用方已把它写进 viewpointWorldM.y），见本函数 KDoc。
        // 指向球心 = −anchorDirection（anchorDirection 径向向外）。
        val towardCenterStage = skyToStage.rotate((-frame.anchorDirection).toVec3())
        val anchorOffsetStage = towardCenterStage * eyeAboveGroundM.toFloat()
        transform.setPosition((viewpointWorldM + anchorOffsetStage).toVector3())
        // 远带压缩的等比缩放（`1/k`）。三件事一起保证"屏幕不变"：
        // 位置按 `1/k` 缩（上面那一行）、块偏移按 `1/k` 缩（这里）、雾与着色器按 `1/k` 换算。
        // 稳态不写 ECS：压缩系数只在换档时变，`1e-3` 的相对阈值足够滤掉浮点抖动。
        if (kotlin.math.abs((lastAppliedRootScale - uniformScale).toDouble()) > 1e-3) {
            lastAppliedRootScale = uniformScale
            transform.setScaleVector(
                Vector3(uniformScale, uniformScale, uniformScale),
            )
        }
        // rotation = **体固定系 → Stage**（`skyRotation`）：块顶点是体坐标偏移
        // （`TerrainChunkMeshBuilder`），块偏移也走 `toBodyOffset`（同样体固定系）。
        // 这里**不能**再乘一次 ENU 基：那等于对同一批顶点做两次旋转，地面会翻到头顶
        // （2026-11-17 「一堵黑墙填满窗」的根因，见 `SurfaceFrame.toBodyOffset`）。
        transform.setQuaternion(skyToStage.toSdkQuat())
    }

    /**
     * 更新并返回**平滑后的地速**（米/秒）：脚下点沿地面的切向速度。
     *
     * ## 为什么用角位移而不是"飞船速度"
     *
     * 地形块只关心"脚下这片地面相对镜头移动了多少"：垂直爬升（哪怕 100 m/s）
     * 不需要换块，切向滑行 1 m 就要换。角位移 × 半径 / dt 正好是这个量，
     * 与飞船的绝对速度、姿态、是否有轨道辅助都无关。
     *
     * ## 快升慢降
     *
     * `max(本帧, 上帧 × 0.9)`：上升当帧生效（起飞那一刻不该先欠一批块）；
     * 下降约 10 帧（30 fps 下 0.33 s）消退，避免一帧卡顿把读数打到 0，
     * 计划突然变细、下一帧又变粗 —— 那是自己制造的一次 LOD 抖动。
     *
     * @param anchorDirection 本帧脚下方向（天体坐标，单位向量）
     * @param radiusM 天体半径（米）
     * @param deltaSeconds 本帧时长（秒）；非有限或 ≤ 0 时不更新（返回上一帧的读数）
     * @return 平滑后的地速（米/秒，≥ 0）
     */
    private fun updateGroundSpeed(
        anchorDirection: DoubleVec3,
        radiusM: Double,
        deltaSeconds: Double,
    ): Double {
        val previous = previousAnchorDirection
        previousAnchorDirection = anchorDirection
        if (previous == null || !deltaSeconds.isFinite() || deltaSeconds <= 1e-4 || radiusM <= 0.0) {
            return smoothedGroundSpeedMps
        }
        // 两个单位向量的夹角 = 脚下点在地面上走过的弧长 / 半径
        val cosine = DoubleVec3.dot(previous, anchorDirection).coerceIn(-1.0, 1.0)
        val arcMeters = kotlin.math.acos(cosine) * radiusM
        val instantMps = arcMeters / deltaSeconds
        smoothedGroundSpeedMps =
            kotlin.math.max(instantMps, smoothedGroundSpeedMps * GROUND_SPEED_DECAY_PER_FRAME)
        return smoothedGroundSpeedMps
    }

    /** 认领后台算完的生成结果，转交给 [TerrainStreamer.onBuildFinished]。 */
    private fun drainCompletedBuilds() {
        while (true) {
            val (key, chunk) = completedBuilds.poll() ?: return
            if (chunk == null) {
                streamer.onBuildFailed(key)
                continue
            }
            if (streamer.onBuildFinished(key)) {
                builtMeshes[key] = chunk
            }
        }
    }

    /**
     * 把本帧排出来的生成任务提交到后台 [buildScope]。
     *
     * @param observerPositionM 观察者位置（天体坐标，米）：`build` 据此烘距离雾。
     *   非空且 [viewDistanceM] > 0 时才烘；雾在 `0.6 × 视距` 处饱和（§5.5）
     * @param viewDistanceM 本带**画到多远**（米）：与片元路径同一个量（`0.6×` 处饱和）
     */
    private fun submitBuilds(
        tick: TerrainStreamTick,
        observerPositionM: DoubleVec3,
        viewDistanceM: Double,
        stitch: Map<TerrainChunkKey, ChunkEdgeChords>,
    ) {
        val currentBody = body ?: return
        val currentField = field ?: return
        val sun = sunDirection
        // 边界带是**全局调试开关**，但只在 rig 这一处读：建块侧只认参数
        val edgeBand = DebugSwitches.terrainEdgeBand
        for (task in tick.builds) {
            buildScope.launch {
                val startedNs = System.nanoTime()
                val chunk =
                    runCatching {
                        TerrainChunkMeshBuilder.build(
                            key = task.key,
                            field = currentField,
                            body = currentBody,
                            sunDirection = sun,
                            observerPositionM = observerPositionM,
                            viewDistanceM = viewDistanceM,
                            vertexColorRole = vertexColorRole,
                            // 裙边**一直在产品路径上开着**：同一帧里相邻两面属于不同环（不同 LOD），
                            // 采样点不同 ⇒ 边界必然不重合，缝隙是"按 LOD 分环"这个设计的必然产物，
                            // 不是偶发误差。关掉它每次改环半径都会在画面里露出天光细线。
                            // 代价：每块多 4×24 = 96 个顶点（625 → 721，+15%），见 `SKIRT_DEPTH_FRACTION`。
                            skirt = true,
                            // 海面压平只在片元路径上开（BUG-0153）：顶点色路径的雾与光照
                            // 是烘进顶点色的，几何挪了而颜色没挪，等于把海床的颜色贴到水面上。
                            flattenSubmergedToSeaLevel = shaderMaterialPath != null,
                            // 边界缝合：本块哪条边紧贴更粗的邻居，就把那条边的顶点
                            // 吸附到邻居的 24 段弦上（`TerrainSeamStitch` 的类注释讲清了为什么）
                            edgeChords = stitch[task.key],
                            debugEdgeBand = edgeBand,
                        )
                    }.getOrNull()
                val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000.0
                // 建块耗时取证（2026-11-30 第二轮）：实测预装配带里 5 s 只装出 6 块，
                // 而"在飞=3 / 待传=0"说明限流不是瓶颈 —— 必须知道单块生成到底花多久，
                // 才能判断该加带宽还是该降分辨率。只记前 12 块（足够看清量级，不刷屏）。
                if (logSlowBuildsRemaining > 0) {
                    logSlowBuildsRemaining--
                    Log.i(
                        TAG,
                        "T3-BUILD ${task.key.path()} 用时=${"%.1f".format(elapsedMs)}ms " +
                            "顶点=${chunk?.vertexCount ?: -1}",
                    )
                }
                completedBuilds.add(task.key to chunk)
            }
        }
    }

    /**
     * 按本帧**要被画出来**的块重算边界缝合表（集合不变时直接返回，见 [seamStitchSignature]）。
     *
     * 基准集 = 计划叶子 ∪ 当前在屏块（`streamer.residentKeys()`）：
     * 后者是**父级兜底**画的粗块（`TileResidency.protectedAncestors`），
     * 新叶子还没上屏的那几帧，屏幕上与它相接的正是这些祖先 —— 只拿计划叶子当邻居，
     * 那些帧的接缝就漏了。
     *
     * 为什么放在 update() 里而不是建块时各算一遍：同一份粗弦会被它周围**所有**细块用到，
     * 每块各算一次等于把同一批 `heightM` 采样做 N 遍（`TerrainSeamStitch.plan` 的缓存
     * 只在一次调用内有效）。
     *
     * @param tiledPlan 本帧计划；`null`（环带路径 / 地形未启用）= 清空缝合表
     * @param currentField 高度场；`null` 时直接清空（下一帧有场再算）
     */
    private fun updateSeamStitch(tiledPlan: TerrainTilePlan?, currentField: TerrainHeightField?) {
        if (tiledPlan == null || currentField == null || !DebugSwitches.terrainSeamStitch) {
            seamStitch = emptyMap()
            seamStitchSignature = 0L
            return
        }
        val residents = streamer.residentKeys()
        val basis = LinkedHashSet<TerrainChunkKey>(tiledPlan.ranked.size + residents.size)
        for (entry in tiledPlan.ranked) basis += entry.key
        basis += residents
        val seed = body?.seed ?: 0L
        val radius = body?.radiusM ?: 0.0
        // 集合指纹用「逐项混合后求和」：与迭代顺序无关，集合相同 ⇒ 指纹相同
        var accumulator = 0L
        for (key in basis) {
            accumulator += key.hashCode().toLong() * 0x9E3779B1L
        }
        var signature = seed * 31L + radius.toBits()
        signature = signature * 31L + tiledPlan.baseLevel
        signature = signature * 31L + basis.size
        signature = signature * 31L + accumulator
        if (signature == seamStitchSignature) return
        seamStitchSignature = signature
        seamStitch =
            TerrainSeamStitch.plan(
                leaves = basis,
                field = currentField,
                quads = TerrainChunkMeshBuilder.GRID_QUADS,
            )
    }

    /**
     * 丢掉所有已上屏的地形块并按当前计划重建（`terrain edges on|off` 用）。
     *
     * 边界带是**烘进顶点缓冲**的几何，开关变了必须重传，不能只改一个 uniform。
     * 这里不碰 root 变换与天体 label：下一帧仍是同一颗天体，`ensureTerrainRig` 不会重建 rig，
     * 只是流水线重新排一遍块（约数秒长满）。
     *
     * @return 本次释放的槽位数
     */
    fun rebuildAllChunks(): Int {
        val hidden = pool.hideAll()
        streamer.reset()
        builtMeshes.clear()
        completedBuilds.clear()
        seamStitch = emptyMap()
        seamStitchSignature = 0L
        lastTiledPlan = null
        return hidden
    }

    /**
     * 块中心在天体坐标系里的位置（米，含高度场偏移，与 [TerrainChunkMeshBuilder] 的锚点一致）。
     *
     * @param seaSurface `true` 时按**海面**算（`方向 × 半径`）：海面块的几何压在水面上，
     *   海床高只用于水深（BUG-0153）
     */
    private fun blockCenterBodyM(key: TerrainChunkKey, seaSurface: Boolean = false): DoubleVec3 {
        val currentBody = body ?: return DoubleVec3.ZERO
        val direction = key.centerDirection()
        if (seaSurface) return direction * currentBody.radiusM
        val currentField = field ?: return direction * currentBody.radiusM
        return direction * (currentBody.radiusM + currentField.heightM(direction))
    }

    /**
     * 后台生成占位网格（[attach] 调一次；[pumpPreparing] 每帧认领）。
     *
     * `TerrainChunkMeshBuilder.build` 是 625 顶点 × 多层噪声的 CPU 活，放进 [buildScope]
     * 与真实地形块的生成同一条后台通道，主线程不碰（`modular-decoupling.mdc` §三）。
     */
    private fun submitPlaceholderBuild(body: BodyScale, field: TerrainHeightField, sun: DoubleVec3) {
        if (placeholderSubmitted) return
        placeholderSubmitted = true
        buildScope.launch {
            val placeholderKey =
                TerrainLodPolicy
                    .plan(
                        bodySeed = body.seed,
                        bodyRadiusM = body.radiusM,
                        subPointDirection = PLACEHOLDER_SUB_POINT,
                        eyeAltitudeM = PLACEHOLDER_ALTITUDE_M,
                        ringCount = 1,
                    ).first().chunks.first()
            placeholderChunk =
                runCatching {
                    TerrainChunkMeshBuilder.build(
                        key = placeholderKey,
                        field = field,
                        body = body,
                        sunDirection = sun,
                        vertexColorRole = vertexColorRole,
                        // 与真实块同一套顶点预算（装配期按它算槽位内存），也必须同形：
                        // 占位块开裙边、真实块不开 ⇒ 装配结束后第一帧顶点数突变，预算核对失效。
                        skirt = true,
                    )
                }
                    .onFailure { Log.w(TAG, "T3-RIG: 占位网格生成失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                    .getOrNull()
        }
    }

    /**
     * 门外预装配：只泵槽位建件，**不摆位、不流式、不上屏**。
     *
     * ## 状态
     *
     * 2026-11-30 第二轮起，产品路径改成走 [setPublishingVisible] + 正常 [update]
     * （预装配带里就建块、上传，只是不上屏）。本方法保留给"只想先把槽位建满"的
     * 取证场景（`terrain preload` 调试口），**不再由 `advanceTerrainBand` 调用**。
     *
     * ## 为什么保留而不是删掉
     *
     * 建槽（`pumpPreparing`，2.2 s / 64 槽）与建块上传是两件事。想单看"槽位建满要多快"
     * 时不需要付流式调度的代价，本方法就是那条最小路径。
     *
     * @return `true` = 仍在装配；`false` = 已装好 / 无事可做
     */
    fun pumpAssemblyOnly(): Boolean {
        if (!preparing) return false
        pumpPreparing()
        return preparing
    }

    /**
     * 巡航 / 跃迁期的**槽位预热**（设计 §6.5「槽位在进 T3 之前一次建好」，BUG-0351 的续篇）。
     *
     * ## 与 [attach] 的唯一差别：还没有天体
     *
     * 槽位不依赖天体（顶点数恒 721，半径只改 `replace` 的位置载荷）。所以这里先拿
     * [TerrainSlotPlaceholder] 的**零起伏同形块**把槽位建出来，之后 [attach] 看到
     * `pool.isFull` 会走 [TerrainSlotLifetime.reuseOnBodyChange] 的复用分支，只 `replace` 内容。
     *
     * 这一步真正的收益不是"省 2 s 建槽"，而是把**平台侧首次成本**挪走：
     * 冷进程第一次 `MeshResource.createWithMeshModel` 与第一次 `ShaderGraphMaterial.load`
     * 是秒级单帧（BUG-0349 §3.3 实测 4.5–5.1 s；模拟器 `T3-POOL` 最坏单槽 838 ms），
     * 旧路径上它落在落地航段里，观感是"贴地前卡死一下"。
     *
     * ## 闸门
     *
     * - 已经 [attach] 过（`body != null`）⇒ 什么都不做：那一刻由装配路径负责，别抢；
     * - 已建满 ⇒ 直接返回 `true`（幂等，可以每帧调）；
     * - 建槽本身走 [TerrainMeshPool.pumpPrepare] 的时间闸门，单帧最多一个预算，不阻塞帧。
     *
     * @return `true` = 槽位已建满（此后 [attach] 只会复用，不再付建件成本）
     */
    fun prewarmSlots(): Boolean {
        if (body != null) return pool.isFull
        if (pool.isFull) return true
        if (!preparing) {
            preparing = true
            // 占位网格由本类自己提交，不再走 `submitPlaceholderBuild`（那条要天体 / 高度场）
            placeholderSubmitted = true
            placeholderChunk = TerrainSlotPlaceholder.chunk(vertexColorRole)
            Log.i(
                TAG,
                "T3-PREWARM: 开始预热槽位 ${pool.slotCapacity} 个（尚未 attach 天体，占位=零起伏同形块）",
            )
        }
        ensureTerrainRootAttached()
        pumpPreparing()
        return pool.isFull
    }

    /**
     * 是否仍在渐进装配（[pumpAssemblyOnly] 返回 `false` 的那一天）。
     *
     * 只给日志用：`T3-PRELOAD` 行靠它回答"门外到底装完了没有"。
     */
    val isAssembling: Boolean get() = preparing

    /**
     * 泵渐进装配（[update] 每帧调，[preparing] 为真时）。
     *
     * 占位网格就绪前什么都不做；就绪后 `beginPrepare` 建共享材质 + 登记 provider（幂等），
     * 再 `pumpPrepare` 按时间预算建 1 个槽。建满后复位 [preparing]，下一帧起驱动流式调度。
     */
    private fun pumpPreparing() {
        if (!preparing) return
        val placeholder = placeholderChunk ?: return
        if (!pool.beginPrepare { chunkMeshModel(placeholder) }) {
            preparing = false
            Log.w(TAG, "T3-RIG: 装配失败（共享材质创建失败），放弃本帧，下一次 attach 重试")
            return
        }
        pool.pumpPrepare()
        if (pool.isFull) {
            preparing = false
            val attached = body
            if (attached != null) {
                Log.i(TAG, "T3-RIG: 已装好天体 ${attached.describe()} ${pool.describe()}")
                // 逐天体大气剖面（`P2-B6`）的模拟器读数：换天体就能在 logcat 里核对
                // 标高 / 光学厚度 / 云壳是不是这颗天体自己的值，而不是一份地球常量。
                Log.i(TAG, "T3-RIG: 大气剖面 ${AtmosphereProfile.of(attached).describe()}")
            } else {
                // 预热路径（[prewarmSlots]）：槽位建满但还没有天体，寄存器里的是占位块
                Log.i(TAG, "T3-PREWARM: 槽位预热完成（尚未 attach 天体） ${pool.describe()}")
            }
        }
    }

    /** [body] 还没 attach 时的空读数（不驱动，只回 IDLE）。 */
    private fun emptyTick(isTerrainEnabled: Boolean): TerrainStreamTick =
        TerrainStreamTick(
            state = TerrainStreamState.IDLE,
            builds = emptyList(),
            uploads = emptyList(),
            evictions = emptyList(),
            wantedChunkCount = 0,
            droppedByCapacity = 0,
            residentChunkCount = 0,
            inFlightCount = 0,
        )

    private companion object {
        /** 日志标签（与全项目一致）。 */
        const val TAG = "SpaceTraveler"

        /**
         * 载具照明灯灯心的重写阈值（米）。
         *
         * 3 m：灯心的照度是 1/(1+(d/600)²)，灯心偏 3 m 时近场照度差 < 1%（600 m 处的
         * 光圈边缘差约 1%，屏幕上看不出）。再小就会在悬停时逐帧重写 64 个槽位 × 2 个端口
         * （每次 `setParameter` 都要同步到原生侧），而画面完全不变。
         */
        const val SHIP_LAMP_REFRESH_STEP_M = 3.0

        /**
         * 最外环的**覆盖半径** = 外环块边长 × 本系数（无量纲）。
         *
         * 取值 **1.5**：本环是 3×3 块、以脚下为中心，从中心沿任一轴往外只跨
         * **1.5 块**（中心块半块 + 一个邻块），远侧那半个邻块之外就没有几何了。
         *
         * ## 2026-11-18 由 3.0 改为 1.5（原来差了一倍）
         *
         * 旧值 3.0 把"3 块**整跨**"当成了"半径"，于是雾的饱和距离读成 975 m（3 × 325 m 块），
         * 而几何真正只到 487 m（1.5 × 325 m）。雾是 `0.55V` 起、`1.0V` 饱和 ⇒
         * 启动点 `0.55 × 975 = 536 m` 已超过几何远端 487 m ⇒ **边缘处 haze = 0**，
         * 地面以零雾浓度硬切到天空 —— 用户看到的"世界尽头一刀 / 一堵发亮的墙"就是这条。
         *
         * 现在 4 环（块边长 1298.7 m）⇒ 饱和点 **1948 m**，与几何远端一致（`T3-DIAG` 的
         * `雾饱和=1948m` 即此项）：边缘处 haze = 1，地面自然溶进天空色，接缝消失。
         */
        const val BAND_OUTER_RING_HALF_SPAN = 1.5

        /** 占位网格用的脚下方向：+Y 面中心，远离立方球 12 个角点（与探针同一取舍）。 */
        val PLACEHOLDER_SUB_POINT = DoubleVec3(0.0, 1.0, 0.0)

        /** 占位网格用的悬停高度（米）：只要顶点数一致，高度值不影响占位网格形状。 */
        const val PLACEHOLDER_ALTITUDE_M = 9.0

        /**
         * 细节噪声种子的位掩码（低 24 位）。
         *
         * 种子以 float 端口传入着色器，float32 尾数只有 24 位 ⇒ 大于 2^24 的值会被舍入，
         * 两个不同的天体可能拿到同一个种子。取低 24 位是"保证精确"的最便宜做法，
         * 对视觉随机性没有可见损失（种子只决定噪声起伏的相位）。
         */
        const val DETAIL_SEED_MASK = 0xFFFFFFL

        /**
         * `T3-TILED` 日志间隔（帧）：每 30 帧打一行。
         *
         * 为什么不逐帧：一行日志 ≈ 200 字节，30 fps 下逐帧写 6 KB/s，会把 logcat 淹掉，
         * 真正要看的"块数在涨还是不动了"反而被挤掉。30 帧 = 1 s（30 fps）到 2.5 s（模拟器）。
         */
        const val TILED_LOG_EVERY_FRAMES = 30L

        /**
         * 地速包络的每帧衰减系数（无量纲）。
         *
         * 0.9 ⇒ 半衰期约 6.6 帧（30 fps 下 0.22 s）：速度读数在下滑时缓慢回落，
         * 但不会"记住"十秒前的速度。这个值只影响 LOD 下限的平滑，不参与任何判据。
         */
        const val GROUND_SPEED_DECAY_PER_FRAME = 0.9
    }
}
