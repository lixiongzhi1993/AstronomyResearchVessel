package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.surface.ChunkMesh
import com.spacetraveler.surface.GroundSkyPalette
import com.spacetraveler.surface.HorizonMapFrame
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.surface.SurfaceDrawDistance
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.SunDirectionChange
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.TerrainChunkMeshBuilder
import com.spacetraveler.surface.TerrainChunkMeshBuilder.VertexColorRole
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainChunkSlotTask
import com.spacetraveler.surface.TerrainLodPolicy
import com.spacetraveler.surface.TerrainStreamRequest
import com.spacetraveler.surface.TerrainStreamState
import com.spacetraveler.surface.TerrainStreamTick
import com.spacetraveler.surface.TerrainStreamer
import com.spacetraveler.surface.gpu.PaletteColor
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
) {

    /** ENU → Stage 的根变换实体。只存 Transform，不存网格（§6.3）。 */
    private val terrainRoot: Entity = Entity().apply { setName("TerrainRoot") }

    /** `terrainRoot` 当前挂在哪个宇宙世界根下（`null` = 还没挂）。世界重建后变，检测到就重挂。 */
    private var attachedWorld: Entity? = null

    /** 槽位资源池；实体挂 [terrainRoot] 下，`place` / `show` 由本类在上传后调。 */
    private val pool =
        TerrainMeshPool(content, slotCapacity, parent = terrainRoot, shaderMaterialPath = shaderMaterialPath)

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
    private val streamer = TerrainStreamer(slotCapacity = slotCapacity)

    /** 当前天体尺度（含种子 / 半径 / 是否有大气）。 */
    private var body: BodyScale? = null

    /** 当前天体高度场（顶点高度的唯一来源）。 */
    private var field: TerrainHeightField? = null

    /** 指向主星的方向（天体坐标，单位向量）：片元路径写 uniform，顶点色路径烘进顶点色。 */
    private var sunDirection: DoubleVec3 = DoubleVec3(1.0, 0.0, 0.0)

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
     * 应用新的太阳方向（外部光照场），**不重建**槽位、不碰 [body] / [field] / 渐进装配状态。
     *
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

    /** 当前天体外观（色板 / 海平面）。片元路径用它构造 [TerrainChunkShaderParams]；顶点色路径不读。 */
    private var appearance: PlanetAppearance? = null

    /**
     * 上一帧传给着色器 / 顶点色的**雾饱和距离**（米，本带真实覆盖半径，见 [BAND_OUTER_RING_HALF_SPAN]）。
     *
     * 只用于 `describe()` 回读：它是"地面在哪儿溶进天空"的唯一判据，
     * 算错过一次（整跨当半径），所以必须能一条日志读到，而不是靠看图猜。
     */
    private var lastViewDistanceM: Double = 0.0

    /** 后台算完、还没被主线程认领的生成结果（键 → 网格；`null` = 生成失败）。 */
    private val completedBuilds = ConcurrentLinkedQueue<Pair<TerrainChunkKey, ChunkMesh?>>()

    /** 已生成完、等上传的顶点（键 = 进入 `pendingUpload` 的块）。 */
    private val builtMeshes = HashMap<TerrainChunkKey, ChunkMesh>()

    /** 是否已装好天体上下文并建满槽位（建满前 [TerrainStreamer] 不驱动，见 [pumpPreparing]）。 */
    val isReady: Boolean get() = pool.isFull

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

    /** 占位网格（后台生成，[pumpPreparing] 认领后建槽）。`@Volatile`：写线程是 [buildScope]，读线程是主线程。 */
    @Volatile
    private var placeholderChunk: ChunkMesh? = null

    /** 占位网格是否已提交后台生成（避免 [attach] 每帧重复提交）。 */
    private var placeholderSubmitted: Boolean = false

    /**
     * 换天体（或首次装配）：重建高度场上下文与槽位池。
     *
     * 槽位要**重建**（不是复用）：占位网格的顶点布局依赖半径，而半径换了顶点就得换。
     * `pool.close()` 只摘 [terrainRoot] 下的槽位实体，[terrainRoot] 本身保留。
     *
     * @return `true` = 建满槽位；`false` = 建件失败（旧槽位已释放，下次可重试）
     */
    /**
     * 换天体（或首次装配）：重建高度场上下文，**开始**渐进建槽（建满由 [update] 逐帧泵）。
     *
     * 槽位要**重建**（不是复用）：占位网格的顶点布局依赖半径，而半径换了顶点就得换。
     * `pool.close()` 只摘 [terrainRoot] 下的槽位实体，[terrainRoot] 本身保留。
     *
     * 为什么这里**不再同步建满**：旧实现里 `preparePool()` 一次 `createWithMeshModel` 36 份，
     * 每份约 0.5 s，主线程帧回调里同步做完 ≈ 十几秒 → 越过 5 s 输入派发超时 ANR
     * （BUG-0049 第 19 次）。现在只登记上下文 + 把占位网格丢后台生成，贵的建件在
     * [pumpPreparing] 里每帧一份（时间闸门，见 [TerrainMeshPool.pumpPrepare]）。
     *
     * @return `true` = 已开始装配；`false` = 上下文缺失（调用方已判过，这里是防御）
     */
    fun attach(body: BodyScale, field: TerrainHeightField, sunDirection: DoubleVec3): Boolean {
        this.body = body
        this.field = field
        this.sunDirection = sunDirection
        // 外观配方：T3 地形块只可能是岩质地表（气巨没有实心地表，不进本 rig）。
        // 与 `TerrainChunkMeshBuilder.colorOf` 同一个映射入口，保证片元路径与顶点色路径同貌。
        this.appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
        pool.close()
        streamer.reset()
        builtMeshes.clear()
        completedBuilds.clear()
        preparing = true
        placeholderChunk = null
        placeholderSubmitted = false
        submitPlaceholderBuild(body, field, sunDirection)
        return true
    }

    /**
     * 推进一帧：更新 [terrainRoot] 摆位、驱动流式调度、执行上传 / 归还 / 提交生成。
     *
     * @param frame 锚点系（[SurfaceFrame.anchorDirection] 径向向外，`bodyRadiusM` 必须与
     *   [attach] 的 `body.radiusM` 一致；不一致时块偏移会整体缩放）
     * @param skyToStage 天球 → Stage 的旋转（`session.state.value.skyRotation`）
     * @param viewpointWorldM 窗外世界的视点（米，Stage 坐标）：**窗心**，不是眼睛。
     *   Portal 只渲染窗平面之外的内容，按眼睛摆会把整片地形摆进房间（`PortholeSpace.nearestWindowCenterM`）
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
        placeTerrainRoot(frame, skyToStage, viewpointWorldM, eyeAboveGroundM)

        // 观察者位置（天体坐标，米）：锚点（脚下地形面）沿径向再加眼离地高度。
        // 片元雾与顶点色雾都用它，不传则 `TerrainChunkMeshBuilder` 不烘距离雾，
        // 地形块边缘会硬切到天空色（§5.5）。
        // 用 `frame.anchorPositionM` 而不是 `半径 + 眼高`：锚点已经含了地形高度，
        // 少了它，盆地里会把观察者算到平均球面上（2026-11-17 同一根因）。
        val observerPositionM = frame.anchorPositionM + frame.anchorDirection * eyeAboveGroundM

        // 地平线图：放在装配判断**之前**，这样首帧就能开始（常量图只产一次，
        // 真图按位移阈值决定要不要重烘）。绑定与取样基重写都在这里收口。
        pumpHorizonShadow(observerPositionM, currentBody)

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
        val pinned =
            if (isTerrainEnabled) {
                TerrainLodPolicy.millimeterPinnedChunks(plan, currentBody.radiusM, frame.anchorDirection, eyeAboveGroundM)
            } else {
                emptySet()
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
                ),
            )
        drainCompletedBuilds()

        // 理论地面视距（米）：与 T2 窗面同一份，只用于**判据**（能不能画到地平线）。
        val drawDistanceM = SurfaceDrawDistance.groundDrawDistanceM(currentBody.radiusM, eyeAboveGroundM)
        // 雾的饱和参照 = **本带真实画到多远**（最外环的覆盖半径），不是理论视距。
        //
        // 为什么必须换成真实覆盖：贴地时理论视距 11–28 km，几何只画到 1.95 km（5 m 高，4 环）。
        // 拿理论视距算雾 ⇒ 边缘处雾权重接近 0，地形边界直接硬切到天空色（"世界尽头"一刀）。
        // 换成真实覆盖之后，边缘那一条自然过渡到大气色，而屏幕面积最大的近处几乎不变 ——
        // 贴地时 1 km 外的地面只占地平线上极窄的一条角带（5 m 眼高：0.29° → 0.15°）。
        //
        // 注意 `BAND_OUTER_RING_HALF_SPAN` 是**半径**（1.5 块），不是 3×3 的整跨（3 块）：
        // 旧值按整跨算过一份，雾饱和点因此是真实覆盖的 2 倍，边缘永远停在半雾（2026-11-18 修）。
        val bandEdgeM = plan.lastOrNull()?.let { it.chunkEdgeM * BAND_OUTER_RING_HALF_SPAN } ?: 0.0
        val viewDistanceM = if (bandEdgeM > 0.0) minOf(drawDistanceM, bandEdgeM) else drawDistanceM
        lastViewDistanceM = viewDistanceM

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
                writeShaderParamsIfEnabled(task, chunk, observerPositionM, viewDistanceM)
                pool.show(task.slotIndex)
                streamer.onUploadFinished(task.key)
            } else {
                streamer.onUploadFailed(task.key)
            }
        }
        for (key in tick.evictions) {
            pool.hide(key)
            builtMeshes.remove(key)
        }
        submitBuilds(tick, observerPositionM, viewDistanceM)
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
            )
        pool.setShaderParams(task.slotIndex, params)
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
        streamer.reset()
        builtMeshes.clear()
        completedBuilds.clear()
        lastViewDistanceM = 0.0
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

    /** 释放全部资源与实体（幂等）。场景拆掉 / 换天体时调。 */
    fun dispose() {
        pool.close()
        attachedWorld
            ?.let { old -> runCatching { old.removeChild(terrainRoot) } }
            ?.onFailure { Log.w(TAG, "T3-RIG: 摘除 terrainRoot 失败 -> ${it.message}") }
        attachedWorld = null
        streamer.reset()
        builtMeshes.clear()
        completedBuilds.clear()
        body = null
        field = null
    }

    /** 一行读数（`T3-RIG` 日志用）。 */
    fun describe(): String =
        "槽位=${pool.readySlotCount} 占用=${pool.occupiedSlotCount} 海面=${pool.seaSurfaceSlotCount} " +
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
     * `position = 窗心 + 指向球心方向(Stage) × 眼离**脚下地形**的高度`：
     * 减掉的就是"窗心到地面"这一段，所以锚点落在**地面**上，
     * 与 [SurfaceFrame.anchorPositionM]（`半径 + anchorAltitudeM`，调用方传地形高度）是同一点。
     */
    private fun placeTerrainRoot(
        frame: SurfaceFrame,
        skyToStage: FlightQuat,
        viewpointWorldM: Vec3,
        eyeAboveGroundM: Double,
    ) {
        val transform = terrainRoot.components[TransformComponent::class.java] ?: run {
            // 探针（BUG-0123 §13）：`Entity()` 建出来的空实体未必带 TransformComponent。
            // 这一行若无条件打出来，说明整片地形留在 Stage 原点 —— 症状就是"24 块在画、
            // 窗内什么都没有"（Portal 只画窗平面之外，原点那一堆被裁掉或盖在房间里）。
            Log.w(TAG, "T3-RIG: terrainRoot 没有 TransformComponent，整片地形会留在原点（窗内不会有地形）")
            return
        }
        // position = **窗心** + 指向球心方向(Stage) × 眼离脚下高度（§6.3 原文）。
        // 用窗心而不是眼睛：船外的世界是 Portal，只渲染窗平面之外的内容，
        // 按眼睛摆（眼睛还在房间侧、离窗平面几米）会让整片地形落在窗外世界之外而不可见。
        // 指向球心 = −anchorDirection（anchorDirection 径向向外）。
        val towardCenterStage = skyToStage.rotate((-frame.anchorDirection).toVec3())
        val anchorOffsetStage = towardCenterStage * eyeAboveGroundM.toFloat()
        transform.setPosition((viewpointWorldM + anchorOffsetStage).toVector3())
        // rotation = **体固定系 → Stage**（`skyRotation`）：块顶点是体坐标偏移
        // （`TerrainChunkMeshBuilder`），块偏移也走 `toBodyOffset`（同样体固定系）。
        // 这里**不能**再乘一次 ENU 基：那等于对同一批顶点做两次旋转，地面会翻到头顶
        // （2026-11-17 「一堵黑墙填满窗」的根因，见 `SurfaceFrame.toBodyOffset`）。
        transform.setQuaternion(skyToStage.toSdkQuat())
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
    private fun submitBuilds(tick: TerrainStreamTick, observerPositionM: DoubleVec3, viewDistanceM: Double) {
        val currentBody = body ?: return
        val currentField = field ?: return
        val sun = sunDirection
        for (task in tick.builds) {
            buildScope.launch {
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
                        )
                    }.getOrNull()
                completedBuilds.add(task.key to chunk)
            }
        }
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
            Log.i(TAG, "T3-RIG: 已装好天体 ${body?.describe()} ${pool.describe()}")
            // 逐天体大气剖面（`P2-B6`）的模拟器读数：换天体就能在 logcat 里核对
            // 标高 / 光学厚度 / 云壳是不是这颗天体自己的值，而不是一份地球常量。
            body?.let { attached -> Log.i(TAG, "T3-RIG: 大气剖面 ${AtmosphereProfile.of(attached).describe()}") }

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
    }
}
