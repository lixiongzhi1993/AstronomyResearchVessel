package com.spacetraveler.surface.cdlod.adapter

import android.content.Context
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.celestial.noise.TcHashU32
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.surface.AtmosphereLayerFade
import com.spacetraveler.surface.GroundSkyPalette
import com.spacetraveler.surface.ProceduralTerrainRelief
import com.spacetraveler.surface.ShipLamp
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.adapter.EarthDemTexture
import com.spacetraveler.surface.adapter.TerrainLimbHaloLayer
import com.spacetraveler.surface.cdlod.CdlodInstanceDesc
import com.spacetraveler.surface.cdlod.CdlodView
import com.spacetraveler.surface.gpu.landformPortsOf
import com.spacetraveler.surface.gpu.PaletteColor
import com.spacetraveler.surface.cdlod.CdlodInstanceStreamer
import com.spacetraveler.surface.cdlod.CdlodNodeSelector
import com.spacetraveler.surface.cdlod.CdlodSharedGrid
import com.spacetraveler.trace.FlightTrace
import com.spacetraveler.trace.TraceCounters

/** 同材质绑定下的动态端口：体固相机与锚点高度（米）、显示比例、体固太阳方向和体固 → 场景旋转。 */
private data class CdlodUniforms(
    val cameraM: Vec3,
    val heightM: Float,
    val scale: Float,
    val sun: Vec3,
    val rotation: FlightQuat,
)

/**
 * v3 单一树 CDLOD 的**渲染接线**（R1-E）：把「共享 9×9 网格 + 顶点 morph 材质 +
 * 每帧一组的 `MeshInstancesResource`」接到舱内窗外的宇宙世界里（`seamless-landing-v3-continuous-cdlod.md` §6 R1）。
 *
 * ## 它取代了什么
 *
 * [com.spacetraveler.surface.adapter.TerrainSurfaceRig] 的「多阶段框架」（T0 圆面 / G 壳 / P 近层 +
 * 每块一个 CPU 网格 + CPU 接缝缝合）在这里被**一棵树**取代：
 *
 * | 职责 | v2 多阶段 | v3 单一树（本类） |
 * | --- | --- | --- |
 * | 几何来源 | 每块 `createWithMeshModel` + 顶点色 | **一张**共享网格，`MeshInstancesResource` 逐实例 |
 * | 连续性 | CPU 弦缝合（`TerrainSeamStitch`） | 顶点着色器 morph（C1，位对位） |
 * | 高度 | CPU 采样烘进顶点 | 顶点着色器方向纯函数（C2） |
 * | 换级 | 块槽位进出的 pop | 奇顶点连续弯曲，无换人（C3） |
 *
 * 本类**只碰平台 SDK 与纯数据**：节点选择在 [CdlodInstanceStreamer]（纯 Kotlin），
 * 球面投影 / morph 数学在 GLSL（`cdlodVertex.glsl`）与 [CdlodVertexProject]（JVM 参考）里，
 * 这里只做「写 Entity Transform / 建资源 / 写 uniform / 增删实例」四件 SDK 活。
 *
 * ## `cdlodRoot` 的摆位（与 `TerrainSurfaceRig.terrainRoot` 同构，§3.6）
 *
 * ```
 * cdlodRoot.position = 摆位视点 + 指向球心方向(Stage) × 眼离脚下高度 × renderScale
 * cdlodRoot.rotation = 体固定系 → Stage（skyRotation）
 * 实例 position      = 0（所有节点共用同一个浮动原点，节点中心只用于微法线）
 * 顶点 offset        = skyRotation · ((finalPos − 锚点) × renderScale − 原网格位置)
 * ```
 *
 * 网格保持米制，最终地形与临边光晕在各自输出端同比缩放。
 * 选级与碰撞都按真实米计算，缩放仅防止高空地形排到天空层后面。
 *
 * ## 线程约定
 *
 * `update` 只在**组合根主线程**调用。节点选择与实例增删仅在相机移动或驻留失效时同步。
 *
 * @param universeWorld 宇宙世界根实体提供者（每次现取；世界可能被整场重建）
 */
class CdlodSurfaceRig(
    private val universeWorld: () -> Entity?,
    private val context: Context,
) {
    /** 场景根（只存 Transform 的实体，挂宇宙世界根下）。 */
    private val cdlodRoot: Entity = Entity().apply { setName("CdlodRoot") }

    /** `cdlodRoot` 当前挂在哪个宇宙世界根下；世界重建后变，检测到就重挂。 */
    private var attachedWorld: Entity? = null

    /** 共享 9×9 网格资源（进程内缓存，不随天体变）。 */
    private var meshResource: MeshResource? = null

    /** CDLOD 顶点 morph 材质（进程内缓存，按输入变化写参数）。 */
    private var material: ShaderGraphMaterial? = null

    /** 舱内和出舱共享预热材质，切回时必须重放参数。标识不持有场景或 Context。 */
    private val bindingToken = Any()

    /** 已写入的动态参数；空表示首次绑定、另一场景接管或上次提交失败。 */
    private var appliedUniforms: CdlodUniforms? = null

    /** 累计有动态参数变化并成功提交的帧数，供停靠性能对账。 */
    private var uniformUpdates = 0L

    /** 根实体上一次成功写入的位置（场景根局部，米）与体固 → 场景旋转。 */
    private var rootPositionM: Vec3? = null
    private var rootRotation: FlightQuat? = null

    /** 仅调试指令隔离地形绘制，不改变选级、碰撞或交接归属。 */
    private var drawEnabled = true

    /** 逐帧实例集合（`ModelComponent.meshInstances` 绑的就是它）。 */
    private var instancesResource: MeshInstancesResource? = null

    /** 场景里那一个带实例集合的实体。 */
    private var entity: ModelEntity? = null

    /** 当前天体（CDLOD 只有岩质天体进这条路径）。 */
    private var body: BodyScale? = null

    /** 已完整写入材质的碰撞场；同一颗星也可能在调试时切换 DEM、程序化或混合。 */
    private var boundField: TerrainHeightField? = null

    /** 实例共享局部原点，位移由顶点以同一锚点展开；同一地址的自定义数据也不会逐帧变。 */
    private val gridTransform = Transform(Vector3.ZERO, EulerAngles(0f, 0f, 0f), Vector3(1f, 1f, 1f))

    /** 当前天体的实例描述流（按 seed + 半径建，换天体重建）。 */
    private var streamer: CdlodInstanceStreamer? = null

    /** 当前天体的 24 位折叠种子（喂顶点着色器 `bodySeed`，决定大陆轮廓）。 */
    private var bodySeed24: Int = 0

    /** 上一帧的实例 id 集（增量增删用的差集）。 */
    private var previousInstanceIds: MutableSet<String> = hashSetOf()

    /** 画面所有权：`true` = 本 rig 上屏；`false` = 隐藏（带外 / 换天体）。 */
    private var ownershipActive = false

    /** 体心临边光晕（A 层，v2 §4.5 / BUG-0360 的机制）：与眼心天穹按 60→120 km 互补淡入。 */
    private val limbHalo = TerrainLimbHaloLayer(cdlodRoot)

    /** 临边大气色（气候档白昼天空色；与 T2 圆面 `hazeColor` 同一条来源）。 */
    private var limbHaze: PaletteColor = PaletteColor(0.0, 0.0, 0.0)

    /**
     * 换天体 / 换半径时重建单一树流，并清空实例集合（实例 id 只含 face/level/x/y，
     * 跨天体会碰撞，必须先 `removeAll`）。
     *
     * @return `true` = 资源已就绪（材质加载成功），可以继续 `update`；`false` = 本帧无树可画
     */
    fun attach(body: BodyScale, field: TerrainHeightField): Boolean {
        val changed =
            this.body?.seed != body.seed || this.body?.radiusM != body.radiusM
        if (changed) {
            // 清空失败仍保留旧账，下帧重试；不能把旧天体的实例当作新天体已齐套。
            streamer?.invalidateResidency()
            runCatching { instancesResource?.removeAll() }
                .onFailure {
                    Log.w(TAG, "$LOG_PREFIX: 换天体清空实例失败 -> ${it.message}")
                    return false
                }
            if (instanceCount() != 0) return false
            previousInstanceIds.clear()
            boundField = null
            this.body = body
            bodySeed24 = TcHashU32.foldBodySeed24(body.seed)
            // 地平线剔除余量按天体半径动态算：同样 3σ 峰值（~11.9 km）在地球张角 3.50°、
            // 火星 4.79°、月球 6.68°，写死 3.0° 会在小半径天体上把远山整块剔除。
            streamer = CdlodInstanceStreamer(
                body.seed,
                body.radiusM,
                horizonMarginRad = CdlodNodeSelector.horizonMarginFor(body.radiusM),
            )
            // 临边大气色：换天体时按新气候档重设（与 TerrainSurfaceRig.attach 同一条来源，
            // `GroundSkyPalette.daySkyOf(climate)` 是 T2 圆面 `hazeColor` 的唯一入口）。
            limbHaze =
                GroundSkyPalette.daySkyOf(body).let {
                    PaletteColor(it.red.toDouble(), it.green.toDouble(), it.blue.toDouble())
                }
            Log.i(
                TAG,
                "$LOG_PREFIX: attach 天体 seed=${body.seed} 半径=${"%.0f".format(body.radiusM)}m",
            )
        }
        if (!ensureResources() || !ensureEntity()) return false
        if (field === boundField && activeBinding === bindingToken) return true
        return bindField(body, field)
    }

    /** 任一静态参数写入失败都撤销共享材质凭据；调用方保留目标高度场供下帧重试。 */
    private fun bindField(body: BodyScale, field: TerrainHeightField): Boolean {
        val shader = material ?: return false
        activeBinding = null
        appliedUniforms = null
        val ports = landformPortsOf(field.relief.landformRecipes)
        if (!ports.exact) return false
        val demShare = field.relief.realElevationShare.toFloat()
        return runCatching {
            if (demShare > 0f) {
                // 不得用图里的占位纹理充当地球。缺失时让已有的球面代理保留所有权。
                val texture = EarthDemTexture.texture(context) ?: return false
                shader.setParameter("DemElevationImage_file", texture)
            }
            shader.setParameter("CustomFunction_Default_27",
                Vector3(field.baseAmplitudeM.toFloat(), field.amplitudeM.toFloat(), demShare))
            // 地貌按完整 64 位种子定位，不能用噪声段的 24 位折叠种子代替。
            val seed = field.bodySeed
            shader.setParameter("CustomFunction_Default_30", Vector3(
                (seed ushr 48).toFloat(), ((seed ushr 32) and 0xffff).toFloat(),
                ((seed ushr 16) and 0xffff).toFloat(),
            ))
            shader.setParameter("CustomFunction_Default_31", (seed and 0xffff).toFloat())
            listOf(ports.craterLarge, ports.craterSmall, ports.canyon, ports.volcano, ports.dune)
                .forEachIndexed { index, slot ->
                    shader.setParameter("CustomFunction_Default_${32 + index}", Vector3(slot.x, slot.y, slot.z))
                }
            shader.setParameter(PARAM_RADIUS_M, body.radiusM.toFloat())
            shader.setParameter(PARAM_BODY_SEED, bodySeed24.toFloat())
            shader.setParameter(PARAM_HAS_WATER, if (field.hasLiquidWater) 1f else 0f)
            shader.setParameter(PARAM_HAS_ATMOSPHERE, if (body.hasAtmosphere) 1f else 0f)
            shader.setParameter(PARAM_LAMP_GAIN, ShipLamp.DEFAULT_GAIN)
            boundField = field
            activeBinding = bindingToken
            true
        }.getOrElse {
            Log.w(TAG, "$LOG_PREFIX: 高度场绑定失败 ${field.reliefId} -> ${it.message}")
            false
        }
    }

    /**
     * 推进一帧：摆 `cdlodRoot`、选节点、增删实例、写 uniform、显隐。
     *
     * @param frame 天体固定系的公共浮动原点（单位方向、半径和接触面高，米）
     * @param skyToStage 体固定系 → Stage 的旋转（`flight.skyRotation`）
     * @param viewpointWorldM 摆位视点（Stage，米）：水平取窗心、竖直取船体接触面
     * @param eyeAboveGroundM 眼离脚下接触面的高度（米）
     * @param sunDirectionBody 主星方向（天体固定系，单位向量；R2-D 光照 uniform）
     * @param viewForwardStage 视野前向（Stage 空间，单位向量；VR 头显看的方向，不是舷窗法线）。
     *   反变换到体固系后，细级锥内按距离细分，锥外留粗叶子。舷窗外的地面仍提交。
     * @param docked 仅座舱停靠输入闸生效时为真；出舱后视点能移动，不能沿用船的锁。
     * @return `true` = 本帧树已上屏；`false` = 资源缺失，本帧没画
     */
    fun update(
        frame: SurfaceFrame,
        skyToStage: FlightQuat,
        viewpointWorldM: Vec3,
        eyeAboveGroundM: Double,
        sunDirectionBody: DoubleVec3,
        viewForwardStage: Vec3 = Vec3.FORWARD,
        docked: Boolean = false,
    ): Boolean {
        val streamer = streamer ?: return false
        val material = material ?: return false
        val field = boundField ?: return false
        // 出舱侧只在建场时 attach 一次；共享材质被舱内改过后也要恢复。
        if (activeBinding !== bindingToken && !bindField(body ?: return false, field)) return false

        if (!ensureRootAttached()) return false
        val view = CdlodView(frame, eyeAboveGroundM)
        val cameraBodyM = view.cameraBodyM
        val scale = view.renderScale.toFloat()
        if (!placeRoot(frame, skyToStage, viewpointWorldM, eyeAboveGroundM, scale)) return false

        // 视野前向（体固系）= 头显 Stage 前向经「体固 → Stage」的逆旋转。
        // 细级锥跟着头显走，不跟着舷窗法线；锥外节点仍提交，只是不再细分。
        val viewForwardBody = skyToStage.conjugate().rotate(viewForwardStage).toDoubleVec3()
        if (!streamer.syncInstances(cameraBodyM, viewForwardBody, docked, ::applyInstances)) return false

        // 选级用 Double，材质按实际写入的 Float 比较；转船、太阳移动不触发选级。
        val next = CdlodUniforms(cameraBodyM.toVec3(), frame.anchorAltitudeM.toFloat(), scale,
            sunDirectionBody.toVec3(), skyToStage)
        val previous = appliedUniforms
        if (next != previous) {
            appliedUniforms = null
            runCatching {
                if (previous?.cameraM != next.cameraM) {
                    material.setParameter(PARAM_CAMERA_BODY, cameraBodyM.toVector3())
                }
                if (previous == null || previous.heightM != next.heightM || previous.scale != scale) {
                    material.setParameter("CustomFunction_Default_28", Vector3(
                        ProceduralTerrainRelief.RELIEF_PEAK_SIGMAS_M.toFloat(), next.heightM, scale,
                    ))
                }
                if (previous?.sun != next.sun) material.setParameter(PARAM_SUN_DIR, sunDirectionBody.toVector3())
                if (previous?.rotation != skyToStage) {
                    val stageToSky = skyToStage.conjugate()
                    material.setParameter(PARAM_STAGE_TO_SKY_X, stageToSky.x)
                    material.setParameter(PARAM_STAGE_TO_SKY_Y, stageToSky.y)
                    material.setParameter(PARAM_STAGE_TO_SKY_Z, stageToSky.z)
                    material.setParameter(PARAM_STAGE_TO_SKY_W, stageToSky.w)
                }
            }.onFailure {
                Log.w(TAG, "$LOG_PREFIX: 本帧地形参数写入失败 -> ${it.message}")
                return false
            }
            appliedUniforms = next
            uniformUpdates++
        }

        // 体心临边光晕（A 层，v2 §4.5 / BUG-0360）：与眼心天穹按 60→120 km 互补。
        // 强度只由离地高度定；贴地是 0（那一圈会被自己的地形挡住），太空侧满强度。
        // 无大气天体（月球 / 真空）不画 —— 与 `TerrainSurfaceRig` 同一条口径。
        val limbStrength =
            if (ownershipActive && body?.hasAtmosphere == true) AtmosphereLayerFade.limbStrength01(eyeAboveGroundM) else 0f
        if (limbStrength > 0f) {
            limbHalo.place(
                anchorDirection = frame.anchorDirection,
                // 光晕的球心和剪影必须与最终几何同比缩放，不能再依赖共享网格的父级缩放。
                bodyRadiusM = frame.bodyRadiusM * scale,
                eyeAboveGroundM = eyeAboveGroundM * scale,
                hazeColor = limbHaze,
                strength01 = limbStrength * (body?.scattering?.strength ?: 1f),
            )
        } else {
            limbHalo.setVisible(false)
        }

        return true
    }

    /** 画面所有权开关（与 `dropSurfaceOwnership` 的显隐成对）。 */
    fun setOwnershipActive(active: Boolean) {
        if (ownershipActive == active) return
        ownershipActive = active
        if (!active) limbHalo.setVisible(false)
        entity?.components?.get(ModelComponent::class.java)?.isVisible = active && drawEnabled
    }

    /** `terrain draw` 只控制当前场景的地形模型，便于和只停 CPU 的 `perf module terrain` 区分。 */
    fun setDebugDrawEnabled(enabled: Boolean) {
        drawEnabled = enabled
        entity?.components?.get(ModelComponent::class.java)?.isVisible = ownershipActive && enabled
    }

    /** 当前是否上屏（ECS 真实 `ModelComponent.isVisible`）。 */
    fun isVisible(): Boolean =
        entity?.components?.get(ModelComponent::class.java)?.isVisible == true

    /** 实例数（当前四叉树选了多少节点）。 */
    fun instanceCount(): Int = instancesResource?.count ?: 0

    /** 一行读数（`CDLOD-RIG` 日志用）。 */
    fun describe(): String =
        "实例=${instanceCount()} 天体=${body?.seed ?: "-"}" +
            " 半径=${body?.let { "%.0f".format(it.radiusM) } ?: "-"}m" +
            " 气候=${body?.climate?.title ?: "-"}" +
            " 高度场=${boundField?.reliefId ?: "-"}" +
            " 可见=${isVisible()} 选级=${streamer?.selectionCount} 复用=${streamer?.reuseCount} 参数帧=$uniformUpdates" +
            " 根变换=${
                cdlodRoot.components[TransformComponent::class.java]
                    ?.let { "有(${"%.2f".format(it.position.x)},${"%.2f".format(it.position.y)},${"%.2f".format(it.position.z)})" }
                    ?: "无"
            }"

    /** 交还一切：摘实体、清实例、置空资源引用（资源所有权在创建方，不 `close` 网格/材质）。 */
    fun dispose() {
        setOwnershipActive(false)
        runCatching { instancesResource?.removeAll() }
            .onFailure { Log.w(TAG, "$LOG_PREFIX: dispose 清空实例失败 -> ${it.message}") }
        previousInstanceIds.clear()
        limbHalo.release()
        if (activeBinding === bindingToken) activeBinding = null
        appliedUniforms = null
        drawEnabled = true
        streamer = null
        boundField = null
        body = null
    }

    // ── 资源 / 实体 ──────────────────────────────────────────────────────────

    /** 确保共享网格 + 材质 + 实例集合都已建好（任一步失败只记日志，不把场景搞黑）。 */
    private fun ensureResources(): Boolean {
        if (meshResource == null) {
            // 优先用预加载（[prewarm]）留下的进程级缓存；没有才现场建件兜底。
            meshResource = cachedMesh ?: buildSharedGridResource()
        }
        if (material == null) {
            material = cachedMaterial ?: loadCdlodMaterial()
        }
        if (instancesResource == null) {
            instancesResource =
                runCatching {
                    // 用「只预留 customData 槽、不传实例」的重载：空实例列表走 builder path
                    // 的重载（`create(name, customDataCount, list)`）在空列表下会触发 SDK 的
                    // builder 复用守卫（"Invalid builder ... not reused after calling build()"），
                    // 本 rig 是「先建空集合、逐帧 add」的用法，只能用这个两参重载。
                    MeshInstancesResource.create(
                        "cdlodTerrain",
                        CdlodInstanceDesc.CUSTOM_DATA_COUNT,
                    )
                }.onFailure {
                    Log.w(TAG, "$LOG_PREFIX: MeshInstancesResource.create 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }.getOrNull()
        }
        return meshResource != null && material != null && instancesResource != null
    }

    /** 确保实体建好并绑定实例集合。 */
    private fun ensureEntity(): Boolean {
        if (entity != null) return true
        val mesh = meshResource ?: return false
        val mat = material ?: return false
        val instances = instancesResource ?: return false
        val builtEntity =
            runCatching {
                ModelEntity(mesh = mesh, material = mat).apply {
                    setName("CdlodTerrain")
                    val modelComponent = checkNotNull(components[ModelComponent::class.java]) {
                        "ModelComponent 不在组件表（meshInstances 未绑定）"
                    }
                    modelComponent.meshInstances = instances
                    modelComponent.isVisible = ownershipActive && drawEnabled
                }
            }.onFailure {
                Log.w(TAG, "$LOG_PREFIX: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        if (builtEntity == null) return false
        runCatching { cdlodRoot.addChild(builtEntity) }
            .onFailure {
                Log.w(TAG, "$LOG_PREFIX: 实体挂进 cdlodRoot 失败 -> ${it.message}")
                return false
            }
        entity = builtEntity
        Log.i(TAG, "$LOG_PREFIX: 实体已建（共享网格 + 实例集合已绑定，材质 $MATERIAL_PATH）")
        return true
    }

    /** 确保 `cdlodRoot` 挂在当前宇宙世界根下（世界重建后重挂）。 */
    private fun ensureRootAttached(): Boolean {
        val world = universeWorld() ?: return false
        if (attachedWorld === world) return true
        attachedWorld
            ?.let { old -> runCatching { old.removeChild(cdlodRoot) } }
        runCatching { world.addChild(cdlodRoot) }
            .onFailure {
                Log.w(TAG, "$LOG_PREFIX: 挂 cdlodRoot 到世界根失败 -> ${it.message}")
                return false
            }
        attachedWorld = world
        rootPositionM = null
        rootRotation = null
        return true
    }

    /** 只压缩根到视点的距离；共享网格必须保留 0.125 m 格距，供顶点反推整数格号。 */
    private fun placeRoot(
        frame: SurfaceFrame,
        skyToStage: FlightQuat,
        viewpointWorldM: Vec3,
        eyeAboveGroundM: Double,
        scale: Float,
    ): Boolean {
        val towardCenterStage = skyToStage.rotate((-frame.anchorDirection).toVec3())
        val positionM = viewpointWorldM + towardCenterStage * (eyeAboveGroundM.toFloat() * scale)
        if (rootPositionM == positionM && rootRotation == skyToStage) return true
        val transform = cdlodRoot.components[TransformComponent::class.java] ?: run {
            Log.w(TAG, "$LOG_PREFIX: cdlodRoot 没有 TransformComponent，整片地形会留在原点")
            return false
        }
        // 2000 km 高度若连平面一起缩放，格距约 0.77 mm，小于 12 km 处的 Float32 间隔。
        // 此时平台从世界位置还原的相邻格号可能重合，球面上会缺一整排三角形。
        if (rootPositionM != positionM) {
            transform.setPosition(positionM.toVector3())
            rootPositionM = positionM
        }
        if (rootRotation != skyToStage) {
            transform.setQuaternion(skyToStage.toSdkQuat())
            rootRotation = skyToStage
        }
        return true
    }

    /** 仅对地址差集写 ECS。失败的操作不记成成功，下一帧重试；未齐套不移交画面。 */
    private fun applyInstances(descs: List<CdlodInstanceDesc>): Boolean {
        val resource = instancesResource ?: return false
        val newIds = HashSet<String>(descs.size * 2)
        for (desc in descs) {
            val id = desc.key.path()
            newIds += id
            if (id in previousInstanceIds) continue
            val added = runCatching {
                resource.add(MeshInstancesResource.Instance(id, gridTransform, desc.customData()))
            }.onFailure { Log.w(TAG, "$LOG_PREFIX: add($id) 失败 -> ${it.message}") }.getOrDefault(false)
            if (added) previousInstanceIds += id
        }
        previousInstanceIds.removeAll { oldId ->
            oldId !in newIds &&
                runCatching { resource.remove(oldId) }
                    .onFailure { Log.w(TAG, "$LOG_PREFIX: remove($oldId) 失败 -> ${it.message}") }
                    .getOrDefault(false)
        }
        return newIds.isNotEmpty() && previousInstanceIds == newIds && resource.count == newIds.size
    }

    companion object {
        private const val TAG = "SpaceTraveler"
        private const val LOG_PREFIX = "CDLOD-RIG"

        /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
        private const val BUNDLE_URL = "asset://editor-asset.bundle"

        /** CDLOD 顶点 morph 材质全路径（bundle 内全路径，KB 06 §4.0.3）。 */
        private const val MATERIAL_PATH = "Scenes/CdlodVertexScene/Root/CdlodVertex/CdlodVertexMaterial"

        /** `cameraBody` 材质参数（`CustomFunction` 的 `inputs:Default_8`）。 */
        private const val PARAM_CAMERA_BODY = "CustomFunction_Default_8"

        /** `radiusM` 材质参数（`CustomFunction` 的 `inputs:Default_9`）。 */
        private const val PARAM_RADIUS_M = "CustomFunction_Default_9"

        /** `sunDir` 材质参数（`CustomFunction` 的 `inputs:Default_10`；R2-D 光照）。 */
        private const val PARAM_SUN_DIR = "CustomFunction_Default_10"

        /** `bodySeed` 材质参数（`CustomFunction` 的 `inputs:Default_11`；24 位折叠天体种子）。 */
        private const val PARAM_BODY_SEED = "CustomFunction_Default_11"

        /**
         * `hasWater` 材质参数（`CustomFunction` 的 `inputs:Default_12`；有无液态水海洋 0/1）。
         *
         * 由 [SurfaceClimate.hasLiquidWater] 判定：温带=1（海陆分层色板），干旱/无大气=0
         * （干盆分层色板）。这是"无海洋行星不该出现海洋蓝"的状态正确性（2026-12-13）。
         */
        private const val PARAM_HAS_WATER = "CustomFunction_Default_12"

        /** `hasAtmosphere` 材质参数（`CustomFunction` 的 `inputs:Default_13`；有无大气 0/1）。 */
        private const val PARAM_HAS_ATMOSPHERE = "CustomFunction_Default_13"

        /** `lampGain` 材质参数（`CustomFunction` 的 `inputs:Default_14`；载具照明灯增益 0..1）。 */
        private const val PARAM_LAMP_GAIN = "CustomFunction_Default_14"

        /**
         * `stageToSky` 四元数材质参数（`CustomFunction` 的 `inputs:Default_17..20`；
         * Stage→天体固定系）。片元把 `ND_normal_vector3 space="world"` 读到的 Stage 空间
         * 坡面法线转回天体固定系，再与天体固定系的 sunDir / cameraBody 做点积。
         * 值 = [skyToStage] 的共轭（`FlightQuat.conjugate`，单位四元数逆 = 共轭）。
         */
        private const val PARAM_STAGE_TO_SKY_X = "CustomFunction_Default_17"
        private const val PARAM_STAGE_TO_SKY_Y = "CustomFunction_Default_18"
        private const val PARAM_STAGE_TO_SKY_Z = "CustomFunction_Default_19"
        private const val PARAM_STAGE_TO_SKY_W = "CustomFunction_Default_20"

        /**
         * 共享网格的静态包围盒半边长（米）。顶点着色器把 ±0.5 m 平面位移到整颗天体，
         * 静态盒必须覆盖 ±2R；取 50 000 km，任何岩质天体（半径 ≤ ~16 000 km）都有 3 倍余量。
         */
        private const val BOUNDS_HALF_EXTENT_M = 50_000_000f

        /** 进程级缓存：材质 bundle（`asset://editor-asset.bundle` 只解析一次，跨 rig 共享）。 */
        private var cachedBundle: AssetBundle? = null

        /** 进程级缓存：CDLOD 顶点 morph 材质（跨 rig 共享；着色器冷编只付一次）。 */
        private var cachedMaterial: ShaderGraphMaterial? = null

        /** 仅主线程读写：最后一次完整绑定材质的场景标识，不能用实例数代替。 */
        private var activeBinding: Any? = null

        /** 进程级缓存：共享 9×9 网格资源（跨 rig 共享；`createWithMeshModel` 只付一次）。 */
        private var cachedMesh: MeshResource? = null

        /** prewarm 是否已试过一次（幂等门：只预热一次，失败由 [ensureResources] 在 attach 时兜底重试）。 */
        private var prewarmAttempted = false

        /**
         * 预热 CDLOD 地形资源（R3 预加载）：提前付「bundle 解析 + 着色器冷编 + 共享网格建件」
         * 三样成本，避免进 2° 主线程卡顿（v3 §6 R3 验收「跃迁到站 → 进 2° 前图/材质就绪」）。
         *
         * 幂等：第二次调用只走缓存判空，不重复加载。任一步失败只记日志 ——
         * [ensureResources] 会在真正 `attach` 时兜底重试，不因预加载失败而把场景搞黑。
         * 结果写进程级缓存，[ensureResources] 优先复用（同一份材质/网格）。
         */
        fun prewarm() {
            // 幂等：只真正预热一次。失败（`cachedMaterial` / `cachedMesh` 仍为 null）也不在
            // 这里每帧重试 —— 那是 [ensureResources] 在 attach 时的兜底职责；这里只保证
            // "进系统后尽早付一次冷编成本"，不抢主线程、不重复解析 bundle。
            if (prewarmAttempted) return
            prewarmAttempted = true
            val startedAtNanos = System.nanoTime()
            if (cachedMaterial == null) {
                cachedMaterial = loadCdlodMaterial()
            }
            if (cachedMesh == null) {
                cachedMesh = buildSharedGridResource()
            }
            val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
            // 计数进 FlightTrace（`log status` 的「CDLOD预热=N」）：prewarm 是否真的在
            // 进 2° 前被触发，用这条计数验证，不必再翻被高频日志刷掉的 logcat。
            FlightTrace.mark(TraceCounters.CDLOD_PREWARM)
            Log.i(
                TAG,
                "PRELOAD: 任务=CDLOD地形资源 状态=完成 用时=${millis}ms" +
                    " 材质=${cachedMaterial != null} 网格=${cachedMesh != null}",
            )
        }

        /**
         * 加载 CDLOD 材质（进程级缓存共享）；失败返回 `null`（只记日志，不抛）。
         *
         * 把 `bundle 解析` 与 `ShaderGraphMaterial` 冷编都放进 [cachedBundle] /
         * [cachedMaterial]：`AssetBundle.load` 在同一进程内重复解析 1.3 MB 包是有成本的，
         * 材质冷编（实测 ~352 ms）更不该在贴地带每换一颗岩质天体都重付一遍。
         */
        private fun loadCdlodMaterial(): ShaderGraphMaterial? {
            val bundle =
                cachedBundle ?: runCatching { AssetBundle.load(BUNDLE_URL) }
                    .onFailure {
                        Log.w(TAG, "$LOG_PREFIX: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                    }
                    .getOrNull()
            cachedBundle = bundle
            return bundle?.let {
                runCatching { ShaderGraphMaterial.loadFromAssetBundle(it, MATERIAL_PATH) }
                    .onFailure { e ->
                        Log.w(TAG, "$LOG_PREFIX: loadFromAssetBundle($MATERIAL_PATH) 失败 -> ${e.javaClass.simpleName}: ${e.message}")
                    }
                    .getOrNull()
            }?.apply {
                setBlendingMode(BlendingMode.OPAQUE)
                setCullingMode(MaterialCullingMode.NONE)
                // 材质是跨 rig 进程级缓存：钉成 global，否则 Stage 切换（egress/board）
                // 时平台随实体/世界回收它，回舱后复用 closed 材质（BUG-0112 同机制）。
                runCatching { toGlobal() }
                    .onFailure {
                        Log.w(TAG, "$LOG_PREFIX: 材质转全局资源失败 -> ${it.javaClass.simpleName}: ${it.message}")
                    }
            }
        }

        /**
         * 建共享网格资源（进程级缓存共享）；失败返回 `null`（只记日志，不抛）。
         *
         * 静态包围盒必须覆盖顶点着色器的 ±2R 位移范围（见 [BOUNDS_HALF_EXTENT_M]），
         * 否则视锥剔除会把"网格在中心、顶点在远处"的实例整块裁掉（v3 §3.6 known risk）。
         */
        private fun buildSharedGridResource(): MeshResource? =
            runCatching {
                MeshResource.createWithMeshModel(
                    buildSharedGridModel(),
                    BoundingBox(
                        Vector3.ZERO,
                        Vector3(BOUNDS_HALF_EXTENT_M, BOUNDS_HALF_EXTENT_M, BOUNDS_HALF_EXTENT_M),
                    ),
                    "CdlodSharedGrid",
                ).also { created ->
                    // 共享网格是跨 rig 进程级缓存：钉成 global，否则 Stage 切换（egress/board）
                    // 时平台随实体/世界回收它，回舱后复用 closed 网格（BUG-0112 同机制）。
                    runCatching { created.toGlobal() }
                        .onFailure {
                            Log.w(TAG, "$LOG_PREFIX: 共享网格转全局资源失败 -> ${it.javaClass.simpleName}: ${it.message}")
                        }
                }
            }.onFailure {
                Log.w(TAG, "$LOG_PREFIX: 共享网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()

        /** 由 [CdlodSharedGrid] 的 `FloatArray` 建 `MeshModel`（法线/颜色占位，片元 unlit 不读）。 */
        private fun buildSharedGridModel(): MeshModel {
            val positions = ArrayList<Vector3>(CdlodSharedGrid.VERTEX_COUNT)
            val normals = ArrayList<Vector3>(CdlodSharedGrid.VERTEX_COUNT)
            val colors = ArrayList<Color4>(CdlodSharedGrid.VERTEX_COUNT)
            val rawPositions = CdlodSharedGrid.positions()
            for (k in 0 until CdlodSharedGrid.VERTEX_COUNT) {
                positions += Vector3(rawPositions[k * 3], rawPositions[k * 3 + 1], rawPositions[k * 3 + 2])
                normals += Vector3(0f, 1f, 0f)
                colors += Color4(1f, 1f, 1f, 1f)
            }
            val rawIndices = CdlodSharedGrid.indices()
            val indices = ArrayList<Int>(rawIndices.size)
            for (idx in rawIndices) indices += idx
            return MeshModel(
                positions = positions,
                triangleIndices = indices,
                normals = normals,
                colors = colors,
            )
        }
    }
}
