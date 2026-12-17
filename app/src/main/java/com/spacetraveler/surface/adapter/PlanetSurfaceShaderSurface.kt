package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.platform.EmulatorRuntime
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.smoothstep
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.toVector3
import com.spacetraveler.surface.gpu.PaletteColor
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.surface.gpu.LandformSlot
import com.spacetraveler.surface.gpu.PlanetSurfaceRecipe
import com.spacetraveler.surface.gpu.SurfaceWarmupApproachLaw
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * `surface` 域的 **GPU 版 T2 窗面**：一块四边形 + `ShaderGraphMaterial`，行星表面逐像素现画。
 *
 * ## 它替代了什么
 *
 * CPU 版把窗面光栅成一张位图（[com.spacetraveler.surface.SurfaceViewRasterizer] 逐纹素
 * 调 `SurfaceViewPainter.colorInto`），再 `TextureResource.create` 上传。
 * 本类省掉这两步：像素在片元阶段由 `planetSurface.glsl` 现算，分辨率等于窗面真实像素数，
 * 而且与 CPU 版**共用同一份高度场参数**（见 [PlanetSurfaceRecipe] 的同源约定）。
 *
 * ## 两版共用接口（`gpu-dual-path.mdc`）
 *
 * 位置 / 尺寸 / 显隐 / 调试档的语义与 CPU 版一致，且**斜切只在组合根**：
 * [PlanetSurfaceRecipe.supportsGpuPath] 为 `false`（足迹太小 / 眼睛在球内）或材质加载失败时，
 * 调用方必须退回 CPU 光栅，并在日志里写明退了什么。
 *
 * ## 为什么包围盒写对称的 ±extent
 *
 * `MeshModel` 的包围盒参与 `inputs:space = "object"` 的原点（BUG-0118：写 `[0, +0.85]³`
 * 会让 `fragPos` 整体带偏移、画面全黑且不报错）。所以这里与星系底盘用同一套写法：
 * 几何 ±0.5、包围盒 `(-extent … +extent)`。
 *
 * ## 线程
 *
 * 全部方法只在主线程调用（要碰 ECS）。材质加载是同步的（bundle 已缓存时是毫秒级）。
 */
class PlanetSurfaceShaderSurface(
    private var content: SpatialViewContent,
    /** 共享宇宙世界（舷窗 Portal 的那棵树）；`null` = 世界还没建。 */
    private val universeWorld: (() -> Entity?)? = null,
    /**
     * bundle 内的材质全路径。
     *
     * 默认 [MATERIAL_PATH]（真机版，与 CPU 高度场逐位同源）。
     * 调试探针可传 [MATERIAL_PATH_LITE]：模拟器上只有那一版能编译出图（KB C73），
     * 但它的高度场不与 CPU 同源，**产品路径不许用**。
     */
    private val materialPath: String = MATERIAL_PATH,
    /**
     * DEM 贴图来源（ADR-0024 §4 的 P2）：返回 `null` = 不绑，材质继续采样 `.usda` 里的占位图。
     *
     * 为什么要一个 lambda 而不是直接收 `Context`：适配层不认识"资产在哪"，
     * 组合根（`PortholeEditorHost`）才知道用哪张图；`null` 也让单测/无贴图场景零成本。
     */
    private val demTextureProvider: (() -> com.pico.spatial.core.ecs.resource.TextureResource?)? = null,
    /**
     * 真实反照率贴图来源（P2-B4 / Gap 17b）：`null` = 不绑，`AlbedoImage` 继续采占位斜坡。
     *
     * 与 [demTextureProvider] 分开的原因：两张图内容与分辨率都不同（灰度高程 vs 彩色反照率），
     * 由组合根决定"这颗天体有没有真实反照率"（目前只有地球有）。
     */
    private val albedoTextureProvider: (() -> com.pico.spatial.core.ecs.resource.TextureResource?)? = null,
    /**
     * 天体的 `AlbedoImage` 里绑的是不是它**自己的远景皮肤图集**（P1b，2026-12-11）。
     *
     * `true` 时写 `SkinAtlas_in1 = 1`，着色器把"底色来自贴图"这一支
     * 从"只有真 DEM 天体"放宽到本载体（见 `planetSurface*.glsl` 的 `skinAtlas` 形参）。
     * 刻意**不复用** `DemRealElevation_in1`：那个开关同时决定高程通道，
     * 在无真 DEM 的天体上借它会把几何改坏。
     */
    private val skinAtlasEnabled: Boolean = false,
    private val highResolution: Boolean = false,
    private val cap: com.spacetraveler.surface.AppearanceCap? = null,
    /**
     * 载体形状：窗面矩形（T2 曲壳带）或天球圆面（T1/T0 外部观察视角，ADR-0026）。
     *
     * 两者的**着色器完全相同**（同一套 `planetSurface.glsl`、同一批 42 个端口）：
     * 差异只在网格（矩形 / 三角扇形）与摆位入口（[placeAt] / [updateDisc]）。
     * 圆面之所以必需：矩形在"天体没铺满窗"时会把圆面外的像素画成假天空（`psSky`），
     * 而 `OPAQUE` 材质没有 alpha 丢弃，只能靠**网格边界**本身贴合天体剪影。
     */
    private val carrier: SurfaceCarrier = SurfaceCarrier.WINDOW_QUAD,
    /** 实体名（从实体列表里一眼认出是哪颗天体的圆面）。 */
    private val entityName: String = ENTITY_NAME,
) {

    /** 载体网格（object 空间 ±0.5，见 [createPlanetSurfaceQuadMeshModel] / [createPlanetDiscMeshModel]）。 */
    private var mesh: MeshResource? = null

    /** 行星表面材质（`Custom Function` 现画；参数由 [apply] 逐个写入）。 */
    private var material: ShaderGraphMaterial? = null

    /** 场景里的那一个实体。 */
    private var entity: Entity? = null

    /** 实体当前挂在哪个世界根下（`null` = 挂在房间 content 上）。 */
    private var hostedWorld: Entity? = null

    /** 窗面中心（Stage 坐标，米）；`null` = 还没摆位。 */
    private var centerStageM: Vector3? = null

    /** 窗面法线方向（归一化，Stage 坐标）：从窗面指向观察者。 */
    private var forwardStage = Vector3(0f, 0f, 1f)

    /** 窗面内**右轴**（单位，Stage 坐标）：四边形的 `uv.u` 沿它增长。 */
    private var rightStage = Vector3(1f, 0f, 0f)

    /** 窗面内**上轴**（单位，Stage 坐标）：四边形的 `uv.v` 沿它增长。 */
    private var upStage = Vector3(0f, 1f, 0f)

    /** 窗面半宽（米）。 */
    private var halfWidthM = 0.5f

    /** 窗面半高（米）。 */
    private var halfHeightM = 0.5f

    /** 眼睛位置（Stage 坐标，米）：着色器用它把 `fragPos` 变成视线方向。 */
    private var eyeStageM = Vector3(0f, 1.6f, 0f)

    /** 当前参数（[placeAt] 时用最新的这份写进材质）。 */
    private var recipe: PlanetSurfaceRecipe? = null

    /** 圆面**当前**中心方向（Stage，单位）：每帧由 [placeDisc] 刷新；`null` = 还没摆过。 */
    private var discDirStage: Vector3? = null

    /** 圆面**当前**眼距（米）；`0` = 还没摆过。 */
    private var discDistanceM: Double = 0.0

    /** 圆面**当前**平面半径（米）；`0` = 还没摆过。 */
    private var discFlatRadiusM: Float = 0f

    /** 圆面上一次**真的写进端口**的中心方向；门控判据，`null` = 还没写过。 */
    private var discAppliedDirStage: Vector3? = null

    /** 圆面上一次写端口时的眼距（米）；`0` = 还没写过。 */
    private var discAppliedDistanceM: Double = 0.0

    /** 圆面上一次写端口时的平面半径（米）；`0` = 还没写过（比 R 大 1/cosθ 倍）。 */
    private var discAppliedFlatRadiusM: Float = 0f

    /** 圆面上一次写端口时的太阳方向（天体坐标，单位）；用于判晨昏线是否转过来了。 */
    private var discSunDirection: Vector3? = null

    /** 当前调试档（0 = 正常画面）。 */
    private var debugMode = 0f

    /**
     * DEM 贴图是否已经绑到材质上（`DemElevationImage`，物理 uv）。
     *
     * 绑一次就够（贴图是静态资产）；`setParameter` 没有成功信号，所以这里只代表
     * "调用没抛异常"，真正的判据仍是画面（`debug 20` 能看到地球高程而不是 8 条灰带）。
     */
    private var demElevationBound = false

    /** 整幅 DEM 预览贴图是否已绑（`DemMapPreview`，debug 22 用；与上面是**两个** image 节点）。 */
    private var demMapBound = false

    /**
     * 四个邻域 DEM 采样节点是否都已绑上同一张贴图（P3 · N1）。
     *
     * 四个节点各要绑一次；只要有一个没绑，`debug 23` 与法线就会出现
     * "邻域采的是占位斜坡"的错误画面，所以这里要求四个全成功才置真。
     */
    private var demNeighborBound = false

    /**
     * 真实反照率贴图是否已绑（`AlbedoImage`，P2-B4）。
     *
     * 与 DEM 各节点彼此独立：它是**彩色**图（`albedo_4096`），换的是陆地底色来源。
     * 同 [demElevationBound]：只代表"调用没抛异常"，真判据是 `debug 28` 里看到地球的陆色。
     */
    private var albedoBound = false

    /**
     * 下一次允许重试"贴图端口绑定"的时刻（`System.nanoTime`）；`0` = 立即可试。
     *
     * 绑定失败是**稳态**错误（句柄被关掉时每帧都抛），所以必须退避：见
     * [TEXTURE_BIND_RETRY_INTERVAL_NANOS] 与 BUG-0199。
     */
    private var textureBindRetryAtNanos = 0L

    /**
     * 本次"贴图绑定失败"是否已经报过一行。
     *
     * 退避重试会持续几秒到几分钟；每次重试都报等于没节流。自愈时再报一行"已恢复"，
     * 于是日志里一个失败 episode 恰好两行（开始 / 结束），取证时不会淹掉别的证据。
     */
    private var textureBindFailureReported = false

    /**
     * "实体没有变换组件"的警告是否已经报过。
     *
     * 摆位是逐帧调用的，缺组件时旧实现每帧一行（BUG-0200 实测 65 行）。这里只报一次，
     * 实体重建（[close]）时复位，下一次重建还能再看到。
     */
    private var missingTransformWarningReported = false

    /**
     * 圆面外圈的**临边大气光晕**（只有天球圆面 + 有大气时才有；见 [PlanetLimbHalo]）。
     *
     * 它是圆面的**附属件**：位置 / 尺寸 / 显隐全部由本类转发，外面只看到一块圆面。
     * `null` = 还没建（或这类载体不需要）。建件失败也只留 `null`，不影响圆面本身。
     */
    private var limbHalo: PlanetLimbHalo? = null

    /** 光晕总开关（`surface gpu halo off` 可关；关掉时圆面照画）。 */
    private var limbHaloEnabled = true

    /** 圆面当前是否应当可见（[setVisible] 的记录值）：光晕跟着它一起显隐。 */
    private var discVisible = false

    /**
     * GPU 窗面此刻是否"应当可见"（[setVisible] 的记录值）。
     *
     * 为什么必须对外暴露（2026-11-25，窗外画面归属探针）：
     * GPU 窗面的隐藏**不是** `ModelComponent.isVisible=false`，而是把实体挪到
     * [PARKED_HEIGHT_M]（见 [setVisible] 的注释，反复切 `isVisible` 平台不再恢复绘制）。
     * 所以"读实体可见性"这条路对它永远是 `true` —— 要判断旧场景有没有清干净，
     * 只能读这个记录值。
     */
    val isDiscVisible: Boolean get() = discVisible

    /** 是否已经建好（建好之后 [show] 才会跳过重建）。 */
    val isBuilt: Boolean get() = entity != null

    /** 模型是否挂在共享宇宙世界下（`false` = 还在房间 content 上，窗外看不见）。 */
    val hostedInUniverseWorld: Boolean get() = hostedWorld != null

    /**
     * 一块 GPU 窗面的**实际 ECS 状态**（`surface gpu status` 读数用）。
     *
     * 排查"件建好了、参数也写了，窗外却什么都没有"时必须能回读实体自己的变换：
     * 建件成功 ≠ 摆在窗上 ≠ 朝向正确 ≠ 真的被画出来。这三件事在日志里长得一样。
     *
     * @return 一行读数；还没建件时返回 `null`
     */
    fun debugStateText(): String? {
        val current = entity ?: return null
        val transform = current.components[TransformComponent::class.java]
        val position = runCatching { transform?.position }.getOrNull()
        val scale = runCatching { transform?.scaleVector }.getOrNull()
        val world =
            when {
                hostedWorld != null -> "宇宙世界"
                else -> "房间"
            }
        val expected = centerStageM
        val halo = limbHalo
        val haloText =
            when {
                halo == null -> "无"
                limbHaloEnabled && discVisible -> "在画"
                !limbHaloEnabled -> "关"
                else -> "圆面不可见"
            }
        return "GPU件 位置=${position?.describe3()} 缩放=${scale?.describe3()} 挂=${world} " +
            "应在=${expected?.describe3()} 半宽=${halfWidthM} 半高=${halfHeightM} " +
            "前轴=${forwardStage.describe3()} 光晕=$haloText"
    }

    /** `Vector3` 三行读数（日志 / 调试用）。 */
    private fun Vector3.describe3(): String =
        "(%.2f, %.2f, %.2f)".format(Locale.US, x, y, z)

    /**
     * 建出窗面并挂进场景（**覆盖**之前那一块）。
     *
     * @param recipe 着色器参数（纯数据）
     * @param content 场景内容容器（由调用方给，本类只用来摘挂实体）
     * @return 是否建成；失败返回 `false`（调用方退回 CPU 光栅，不许画成空场景）
     */
    fun show(recipe: PlanetSurfaceRecipe): Boolean {
        val startedAtNanos = System.nanoTime()
        // 材质预热没就绪时**一个平台资源都不建**（2026-12-11，BUG-0349 帧预算）：
        // 这一段以前在网格建好之后才判，于是"材质永远不就绪"的真机上，每帧每扇窗都会
        // `MeshResource.createWithMeshModel` 建一次再 `close()` 扔掉 —— 实测 1732 次
        // `GPU 窗面建件失败`，32 秒里 0 次成功接管。就绪判据是纯状态位读取（零成本），
        // 放在最前面之后，未就绪期的代价从"建一次网格"降到"读一个 int"。
        if (!warmInBackground(materialPath)) {
            // 每帧都会走到这里，**必须限频**：40 s 级编译期里逐帧打日志会把日志缓冲冲掉。
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastWarmWaitLogMs >= 3_000L) {
                lastWarmWaitLogMs = nowMs
                Log.i(TAG, "SURFACE-GPU: 材质预热未就绪，本帧不建件（$materialPath）")
            }
            return false
        }
        close()
        this.recipe = recipe

        val builtMesh = runCatching {
            MeshResource.createWithMeshModel(
                when (carrier) {
                    SurfaceCarrier.WINDOW_QUAD -> createPlanetSurfaceQuadMeshModel()
                    SurfaceCarrier.SKY_DISC -> createPlanetDiscMeshModel()
                },
                when (carrier) {
                    SurfaceCarrier.WINDOW_QUAD -> planetSurfaceQuadBoundingBox()
                    SurfaceCarrier.SKY_DISC -> planetDiscBoundingBox()
                },
                entityName,
            )
        }.onFailure {
            Log.w(TAG, "SURFACE-GPU: 网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return false
        mesh = builtMesh

        // 上面那道就绪判据已经保证走到这里时材质是热的：真正 `loadFromAssetBundle` 只在此刻发生，
        // 且后续帧走 `apply` 不再重建。若仍然拿不到材质（bundle 被换 / 资源回收），
        // 退回 CPU 一次并关掉刚建的网格 —— 不允许留一块空窗。
        val builtMaterial = loadMaterial() ?: run {
            Log.w(TAG, "SURFACE-GPU: 材质不可用，窗面退回 CPU 光栅")
            close()
            return false
        }
        material = builtMaterial
        // 窗面是**不透明**的：行星占据的那一块必须挡住后面的星空，盘外由着色器画天空。
        // 不能用 ADD（那是"发光面"的语义，加法会把天空与房间叠在一起变亮），
        // 也不能用 TRANSPARENT（平台拿不到逐像素 alpha，见 KB 06 §4.0.4.2 第 8 条）。
        builtMaterial.setBlendingMode(BlendingMode.OPAQUE)
        builtMaterial.setCullingMode(MaterialCullingMode.NONE)

        val builtEntity = runCatching {
            ModelEntity(mesh = builtMesh, material = builtMaterial).apply { setName(entityName) }
        }.onFailure {
            Log.w(TAG, "SURFACE-GPU: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: run {
            close()
            return false
        }
        entity = builtEntity

        val world = if (HOST_IN_UNIVERSE_WORLD) universeWorld?.invoke() else null
        if (world != null) {
            world.addChild(builtEntity)
            hostedWorld = world
        } else {
            content.addEntity(builtEntity)
            hostedWorld = null
        }
        applyTransform()
        ensureLimbHalo()
        syncLimbHalo()
        val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
        Log.i(
            TAG,
            "SURFACE-GPU: 着色器窗面建件 ${millis} ms（半径 ${recipe.radiusM} m，" +
                "视距 ${recipe.eyeDistanceM} m，足迹 ${recipe.texelGroundM} m，" +
                "气巨=${recipe.isGasGiant}）",
        )
        return apply(recipe)
    }

    /**
     * 写一份新参数（不重建网格与实体）。
     *
     * @return 是否全部写入且读回一致
     */
    fun apply(recipe: PlanetSurfaceRecipe): Boolean {
        this.recipe = recipe
        val material = material ?: return false
        if (!applyParameters(material, recipe)) return false
        syncLimbHalo()
        return true
    }

    /**
     * 光晕总开关（`surface gpu halo on|off`）。
     *
     * 关掉时只藏光晕，圆面照画 —— 这是 A/B 取证的唯一入口（"这一圈到底是谁画的"）。
     *
     * @param enabled `true` = 有大气且圆面可见时显示
     * @return `false` = 本块圆面没有光晕件（无大气 / 非天球圆面 / 建件失败）
     */
    fun setLimbHaloEnabled(enabled: Boolean): Boolean {
        limbHaloEnabled = enabled
        limbHalo?.setVisible(enabled && discVisible)
        return limbHalo != null
    }

    /**
     * 摆位：把窗面放到窗的**真实位姿**上（位置 / 三轴 / 尺寸），并记下眼睛位置。
     *
     * ## 为什么必须用窗的三轴，而不是"只把 +Z 转到视线方向"
     *
     * 只约束法线时，绕法线的**滚转**是自由的（`quatFromTo` 取的是最小旋转，
     * 四边形的 up 由这个最小旋转顺带决定）。窗是 6.3 × 3.16 m 的横长方形，
     * 滚转 20° 就足以让矩形四边离开窗轮廓、四角伸到窗框上：
     * 玻璃面上会露出一圈星空，看起来像"天体嵌在一块斜着悬空的板里"（2026-11-17 用户截图）。
     * 用 `right/up/normal` 三轴构造四元数，四边形才与窗轮廓严格重合。
     *
     * 同一份三轴还要写进着色器参数（`quadRight/quadUp`）：参数里若用
     * `cross(forward, worldUp)` 现推，会和实体朝向差一个滚转，图像内容跟着歪。
     *
     * 眼睛位置**必须**与真实头姿一致：着色器用它算 `fragPos → 视线方向`，
     * 差 0.45 m 就会让行星中心整体偏出画面（模拟器实测，见
     * `GalaxyModelProbe.PROBE_EYE_HEIGHT_COMPENSATION_M`）。
     *
     * @param viewport 窗面位姿（Stage 米；`normalAxis` 指向房间内侧）
     * @param eyeM 眼睛位置（Stage 坐标，米）
     */
    fun placeAt(
        viewport: WindowViewport,
        eyeM: Vector3,
    ) {
        centerStageM = viewport.centerM.toVector3()
        eyeStageM = eyeM
        halfWidthM = viewport.halfWidthM.toFloat()
        halfHeightM = viewport.halfHeightM.toFloat()
        val right =
            Vector3(
                viewport.rightAxis.x.toFloat(),
                viewport.rightAxis.y.toFloat(),
                viewport.rightAxis.z.toFloat(),
            )
        val up =
            Vector3(
                viewport.upAxis.x.toFloat(),
                viewport.upAxis.y.toFloat(),
                viewport.upAxis.z.toFloat(),
            )
        val normal =
            Vector3(
                viewport.normalAxis.x.toFloat(),
                viewport.normalAxis.y.toFloat(),
                viewport.normalAxis.z.toFloat(),
            )
        if (normal.length() >= MINIMUM_DIRECTION_LENGTH) {
            rightStage = right
            upStage = up
            forwardStage = normal.normalize()
        }
        val transform = entity?.components?.get(TransformComponent::class.java)
        if (transform == null) {
            // 每帧都会走到这里（摆位是逐帧的），只在**第一次**说一句（BUG-0200 实测 65 行）。
            if (!missingTransformWarningReported) {
                missingTransformWarningReported = true
                Log.w(TAG, "SURFACE-GPU: 实体没有变换组件，摆位被跳过（窗面会停在原点；本条只报一次）")
            }
            return
        }
        centerStageM?.let { transform.setPosition(it) }
        transform.setScaleVector(Vector3(halfWidthM * 2f, halfHeightM * 2f, 1f))
        runCatching { transform.setQuaternion(quatFromBasis(rightStage, upStage, forwardStage)) }
            .onFailure { Log.w(TAG, "SURFACE-GPU: 设置朝向失败 -> ${it.message}") }
        // 摆位变了 ⇒ 视线基变了 ⇒ 必须重写参数（否则画面停在旧位置）。
        recipe?.let { applyParameters(material ?: return, it) }
    }

    /**
     * 把**天球圆面**摆到「眼 → 天体」方向上，并按渲染角径定尺寸（ADR-0026 Phase B）。
     *
     * ## 尺寸为什么是 `R / cos θ` 而不是 `R`
     *
     * 球面剪影的角半径是 `θ = asin(R/d)`。贴住剪影的**平面圆面**在距离 `d` 处必须张开
     * `d·tanθ = R/cosθ`（θ = 27.7° 时比 R 大 13%，14° 时大 3%）。直接用 R 会让圆面
     * 比球剪影小一圈 —— 与球面代理同屏（跨带淡出、或相邻天体）时能看出"天体缩了一点"。
     *
     * ## 为什么不是每帧都写 42 个端口
     *
     * 一次 [apply] 是 40+ 次跨进程写。T1 里方向与距离都是**缓慢**量（接近速度最高约 1°/s），
     * 所以按 [DISC_REAPPLY_ANGLE_DEG] 与 [DISC_REAPPLY_DISTANCE_RATIO] 两道门：
     * 方向变化不到 0.02°、距离变化不到 0.1% 就整帧跳过（只做几次乘加）。
     * 太阳方向单独按 [DISC_REAPPLY_SUN_ANGLE_DEG] 判：飞船绕行时晨昏线会缓慢移动，
     * 而它不随"方向 / 距离"两道的量化同步变化。
     *
     * ## 坐标系
     *
     * 参数一律用 **Stage 坐标**（与 T2 窗面同一条约定）：`quadCenterRel` / `quadRight` / `quadUp`
     * 与实体的 Transform 必须同一套，否则射线基与网格平面差一个滚转（表现是"图像歪着贴在圆里"）。
     *
     * @param directionUnit 眼 → 天体中心的单位方向（Stage 坐标，长度不必为 1）
     * @param radiusM 渲染球半径（米，取 `CelestialRenderPlacement.renderRadiusM`）
     * @param distanceM 眼 → 球心渲染距（米，取同一个 placement）
     * @param eyeM 眼睛位置（Stage 坐标，米）：实体挂**世界根**（Stage 原点），
     *   所以摆位要加上眼位，而着色器参数里用的是 `center - eye`（眼睛在原点）
     * @param recipe 着色器参数（逐窗量已按本次方向 / 距离算好）
     * @return 本帧是否真的写了端口；`false` = 变化小于门控阈值（沿用上一帧）
     */
    fun updateDisc(
        directionUnit: Vector3,
        radiusM: Double,
        distanceM: Double,
        eyeM: Vector3,
        recipe: PlanetSurfaceRecipe,
    ): Boolean {
        if (!placeDisc(directionUnit, radiusM, distanceM, eyeM)) return false
        val sunDirection = recipe.sunDirectionBody.toVector3()
        val previousSun = discSunDirection
        val sunChanged =
            previousSun == null ||
                dotNormalized(previousSun, sunDirection) <
                cos(DISC_REAPPLY_SUN_ANGLE_DEG * DEGREES_TO_RADIANS)
        val angleChanged =
            discAppliedDirStage == null ||
                dotNormalized(discAppliedDirStage!!, discDirStage!!) <
                cos(DISC_REAPPLY_ANGLE_DEG * DEGREES_TO_RADIANS)
        val distanceChanged =
            discAppliedDistanceM <= 0.0 ||
                abs(distanceM - discAppliedDistanceM) / distanceM > DISC_REAPPLY_DISTANCE_RATIO
        val sizeChanged =
            discAppliedFlatRadiusM <= 0f ||
                abs(discFlatRadiusM - discAppliedFlatRadiusM) / discFlatRadiusM >
                DISC_REAPPLY_DISTANCE_RATIO
        if (!(angleChanged || distanceChanged || sizeChanged || sunChanged)) {
            // A stationary disc still needs to collect asynchronously decoded textures.
            val now = System.nanoTime()
            if (needsSurfaceTextureBinding() && now >= textureBindRetryAtNanos) {
                material?.let { bindSurfaceTextures(it, now) }
            }
            return false
        }
        discAppliedDirStage = discDirStage
        discAppliedDistanceM = distanceM
        discAppliedFlatRadiusM = discFlatRadiusM
        discSunDirection = sunDirection
        this.recipe = recipe
        val material = material ?: return false
        return applyParameters(material, recipe)
    }

    /**
     * 只摆位、不写参数（[updateDisc] 的前半段，也供"先摆位再建件"使用）。
     *
     * 建件顺序在这里是**硬约束**：`show()` 内部会用上一次存下的摆放量算逐窗参数，
     * 若实体还不存在、摆放量为空，`show()` 会因为拿不到中心而归为失败。
     * 所以新建圆面前必须先调本方法把 `centerStageM` / 基向量填上。
     *
     * @return `false` = 方向 / 半径 / 距离不合法（调用方应跳过这一天体）
     */
    fun placeDisc(directionUnit: Vector3, radiusM: Double, distanceM: Double, eyeM: Vector3): Boolean {
        if (carrier != SurfaceCarrier.SKY_DISC) return false
        val length = directionUnit.length()
        if (!(length > MINIMUM_DIRECTION_LENGTH)) return false
        if (!(radiusM > 0.0) || !(distanceM > radiusM) || !distanceM.isFinite()) return false
        val dir =
            Vector3(directionUnit.x / length, directionUnit.y / length, directionUnit.z / length)
        // 剪影角 θ 与平面圆半径：`sinθ = R/d`、`tanθ = sinθ/√(1−sin²θ)`。
        val sinHalf = (radiusM / distanceM).coerceIn(0.0, MAX_DISC_SIN_HALF)
        val cosHalf = sqrt(1f - (sinHalf * sinHalf).toFloat()).toFloat()
        if (!(cosHalf > MINIMUM_DIRECTION_LENGTH)) return false
        val flatRadiusM = (radiusM / cosHalf.toDouble()).toFloat()
        // 圆面法线朝眼睛（+Z 指向观察者）；`up` 取世界上方，退化（天体在头顶 / 脚下）时换 +X。
        val normal = Vector3(-dir.x, -dir.y, -dir.z)
        val hint =
            if (abs(normal.y) > DISC_UP_HINT_LIMIT) Vector3(1f, 0f, 0f) else Vector3(0f, 1f, 0f)
        val right = Vector3.cross(hint, normal).normalize()
        if (right.length() < MINIMUM_DIRECTION_LENGTH) return false
        val up = Vector3.cross(normal, right).normalize()

        val centerRel =
            Vector3(dir.x * distanceM.toFloat(), dir.y * distanceM.toFloat(), dir.z * distanceM.toFloat())
        discDirStage = dir
        discDistanceM = distanceM
        discFlatRadiusM = flatRadiusM
        // 实体挂在**世界根**（Stage 原点），所以位置是绝对 Stage；着色器参数里用的是相对眼睛
        centerStageM = Vector3(eyeM.x + centerRel.x, eyeM.y + centerRel.y, eyeM.z + centerRel.z)
        eyeStageM = eyeM
        rightStage = right
        upStage = up
        forwardStage = normal
        halfWidthM = flatRadiusM
        halfHeightM = flatRadiusM
        // 3 次变换写（位置 / 缩放 / 朝向）比 42 个端口便宜得多，不进门控。
        entity?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(centerStageM!!)
            setScaleVector(Vector3(flatRadiusM * 2f, flatRadiusM * 2f, 1f))
            runCatching { setQuaternion(quatFromBasis(right, up, normal)) }
                .onFailure { Log.w(TAG, "SURFACE-GPU: 圆面设置朝向失败 -> ${it.message}") }
        }
        syncLimbHalo()
        return true
    }

    /**
     * 挪到"视野外"藏起来 / 挪回原位（**不用** `ModelComponent.isVisible`：反复切之后
     * 平台不再恢复绘制，见 KB 06 §4.0.4.1 的坑）。
     *
     * @param visible `true` = 挪回摆位处；`false` = 挪到 [PARKED_HEIGHT_M]
     */
    fun setVisible(visible: Boolean) {
        discVisible = visible
        val transform = entity?.components?.get(TransformComponent::class.java) ?: return
        val target = if (visible) centerStageM ?: return else Vector3(0f, PARKED_HEIGHT_M, 0f)
        // 近掠时圆面半径可达数百米，单移到地下 50 m 仍会穿过舷窗。
        transform.setScaleVector(Vector3(discSpan(visible, halfWidthM), discSpan(visible, halfHeightM), 1f))
        transform.setPosition(target)
        // 光晕跟着圆面一起显隐：它俩是同一块画面（圆面藏了还留一圈光 = 天上挂个环）
        limbHalo?.setVisible(visible && limbHaloEnabled)
    }

    /**
     * 保证光晕件存在（幂等；只有天球圆面 + 有大气时才建）。
     *
     * 光晕是**装饰件**：建不出来只留一行日志，绝不把圆面一起判失败。
     * 判据与参考实现同一条 —— 没有大气就没有这一圈（真空天体不该发光）。
     */
    private fun ensureLimbHalo() {
        if (carrier != SurfaceCarrier.SKY_DISC) return
        val currentRecipe = recipe ?: return
        if (!currentRecipe.hasAtmosphere) return
        val existing = limbHalo
        if (existing != null && existing.isBuilt) return
        val created =
            PlanetLimbHalo(
                content = content,
                universeWorld = { universeWorld?.invoke() },
                entityName = "$entityName-Halo",
            )
        limbHalo =
            if (created.show()) {
                created
            } else {
                created.close()
                Log.w(TAG, "SURFACE-GPU: 临边光晕建件失败（圆面照画，不放这一圈）")
                null
            }
    }

    /**
     * 把圆面的位姿与大气色转发给光晕（每帧调用，无光晕时是空转）。
     *
     * 用的是**同一个** `flatRadiusM` / 三轴，所以两件在剪影处严格重合
     * （半径比 1.16 是唯一的外扩量，见 [PlanetLimbHalo]）。
     */
    private fun syncLimbHalo() {
        val halo = limbHalo ?: return
        if (carrier != SurfaceCarrier.SKY_DISC) return
        val center = centerStageM ?: return
        val currentRecipe = recipe ?: return
        halo.place(
            centerStageM = center,
            rightStage = rightStage,
            upStage = upStage,
            normalStage = forwardStage,
            flatRadiusM = discFlatRadiusM,
            hazeColor = currentRecipe.hazeColor,
        )
        halo.setVisible(discVisible && limbHaloEnabled)
    }

    /**
     * 运行期改 `debugMode` 端口（0 正常 / 1 高度灰度 / 2 法线色 / 3 天空 / 4 纯品红 /
     * 5 参数体检 / 6 太阳方向 / 7 云量 / 8 命中距离 / 9 陆地细节体检 /
        * 10 上云前底色 / 11 四层云不透明度 / 12 6 km 云壳密度分解 / 13 云细节链三权重 /
     * 14 常量色管线校验 / 15 每像素视线方向 / 16 眼→球心方向 / 17 窗心方向与是否命中 /
     * 18 贴图连线求值阶段（P0，ADR-0024 §4）/ 19 节点图 uv 对拍（P1 第一步）/
     * 20 DEM 高程灰度（P2：地球海陆一眼可辨，8 条灰带 = 贴图没换上）/
     * 21 DEM 灰度乘 0.5（标定 sRGB / 线性传输：整幅比 20 暗一半才是同一份线性值）/
     * 22 整幅 DEM 预览（P2：uv 由 object 空间 position 铺满整张等距柱状图，可判海陆与南北）/
     * 23 四向邻域 DEM 对拍（P3 · N1）/ 28 真实反照率采样原样输出（P2-B4）/
     * 29 地貌偏移体检（P2-B5b：0.5 = 无地貌，亮 = 抬升，暗 = 挖低）。
     *
     * @param mode 档位（超范围按 0–29 夹住）
     * @return 是否写入成功
     */
    fun setDebugMode(mode: Float): Boolean {
        debugMode = mode.coerceIn(0f, DEBUG_MODE_MAX)
        val material = material ?: return false
        val written = runCatching { material.setParameter(PARAMETER_DEBUG, debugMode) }
            .onFailure { Log.w(TAG, "SURFACE-GPU: 写 debugMode 失败 -> ${it.message}") }
            .isSuccess
        Log.i(TAG, "SURFACE-GPU: debugMode -> $debugMode（${if (written) "已写" else "写失败"}）")
        return written
    }

    /**
     * 平台换了一个新的场景容器（`SpatialView` 的 content lambda 可能给新实例）。
     *
     * 为什么必须显式迁：本类只在 [show] 时 `addEntity` 一次，实体是挂在**某一个**
     * content 上的。旧实现把 content 当 `val`，新容器来了之后 `ensureUniverseHosted()`
     * 会把它"迁"回旧容器 —— 实体还在，画面上却什么都没有（窗口里看不到探针的那块板）。
     *
     * 挂在共享宇宙世界下（`hostedWorld != null`）时不动实体：世界根没换，容器只影响
     * 房间树，摘挂由 [ensureUniverseHosted] 处理。
     *
     * @param next 新的场景容器（与当前相同时直接返回）
     */
    fun rebindContent(next: SpatialViewContent) {
        if (content === next) return
        val entity = entity
        if (entity != null && hostedWorld == null) {
            runCatching { content.removeEntity(entity) }
                .onFailure { Log.w(TAG, "SURFACE-GPU: 从旧容器摘除失败 -> ${it.message}") }
            runCatching { next.addEntity(entity) }
                .onFailure { Log.w(TAG, "SURFACE-GPU: 挂到新容器失败 -> ${it.message}") }
        }
        content = next
        limbHalo?.rebindContent(next)
    }

    /**
     * 迁到**当前**的共享宇宙世界根下（幂等；世界重建后必须调）。
     */
    fun ensureUniverseHosted() {
        val entity = entity ?: return
        val world = universeWorld?.invoke()
        if (world === hostedWorld) return
        val previous = hostedWorld
        if (previous != null) {
            runCatching { previous.removeChild(entity) }
                .onFailure { Log.w(TAG, "SURFACE-GPU: 从旧宇宙世界摘除失败 -> ${it.message}") }
        } else {
            runCatching { content.removeEntity(entity) }
                .onFailure { Log.w(TAG, "SURFACE-GPU: 从房间摘除失败 -> ${it.message}") }
        }
        if (world == null) {
            content.addEntity(entity)
            hostedWorld = null
            return
        }
        world.addChild(entity)
        hostedWorld = world
        limbHalo?.ensureUniverseHosted()
    }

    /** 释放整件资源（幂等；先摘实体再关网格 / 材质 / 光晕）。 */
    fun close() {
        limbHalo?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "SURFACE-GPU: 释放临边光晕失败 -> ${it.message}") }
        }
        limbHalo = null
        discVisible = false
        entity?.let { current ->
            val world = hostedWorld
            if (world != null) {
                runCatching { world.removeChild(current) }
                    .onFailure { Log.w(TAG, "SURFACE-GPU: 从宇宙世界摘除实体失败 -> ${it.message}") }
            } else {
                runCatching { content.removeEntity(current) }
                    .onFailure { Log.w(TAG, "SURFACE-GPU: 摘除实体失败 -> ${it.message}") }
            }
        }
        entity = null
        hostedWorld = null
        mesh?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "SURFACE-GPU: 释放网格失败 -> ${it.message}") }
        }
        mesh = null
        material?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "SURFACE-GPU: 释放材质失败 -> ${it.message}") }
        }
        material = null
        // 材质换了 ⇒ 贴图端口全部回到"没绑"。不清的话：同一个实例换到下一颗天体时，
        // 新材质上的 image 端口会一直挂着 `.usda` 占位图（8 条灰带），因为绑定循环
        // 只看这几个布尔量，而它们还留着上一件材质的"已绑"（BUG-0199 的同族）。
        demElevationBound = false
        demMapBound = false
        demNeighborBound = false
        albedoBound = false
        textureBindRetryAtNanos = 0L
        textureBindFailureReported = false
        missingTransformWarningReported = false
    }

    /** 把尺寸与朝向写回实体（窗面顶点是单位四边形，尺寸靠缩放）。 */
    private fun applyTransform() {
        val transform = entity?.components?.get(TransformComponent::class.java) ?: return
        runCatching {
            transform.setScaleVector(Vector3(halfWidthM * 2f, halfHeightM * 2f, 1f))
            transform.setQuaternion(quatFromBasis(rightStage, upStage, forwardStage))
        }.onFailure { Log.w(TAG, "SURFACE-GPU: 设置变换失败 -> ${it.message}") }
    }

    /**
     * 按**固定顺序**写 31 个端口，并读回校验两个。
     *
     * 顺序必须与 `planetSurface.glsl` 的形参顺序一致（`.usda` 的
     * `inputs:Default_1 … _31`）；写错一位不会报错，只会画错画面。
     *
     * @return 是否全部写入且读回一致
     */
    private fun applyParameters(material: ShaderGraphMaterial, recipe: PlanetSurfaceRecipe): Boolean {
        // 视线基：全部**相对眼睛**（着色器里眼睛在原点）。
        val center = centerStageM
        if (center == null) {
            Log.w(TAG, "SURFACE-GPU: 还没摆位，参数先不写（等 placeAt）")
            return false
        }
        val centerRel = subtract(center, eyeStageM)
        // 四边形的两条半轴必须与**实体**用同一份窗面三轴：这里若用
        // `cross(forward, worldUp)` 现推，会与实体朝向差一个滚转，图像跟着歪
        // （2026-11-17 用户截图：天体像嵌在一块斜着悬空的板里）。
        val rightHalf = rightStage * halfWidthM
        val upHalf = upStage * halfHeightM

        // ─── P1 探针（节点图算 uv）：8 个常量 ───────────────────────────────
        // 两条半轴要**乘 2**：object 空间里 fragPos 的 x/y ∈ ±0.5，
        // 而 `quadCenter + x·halfRight·2 + y·halfUp·2` 才还原整幅窗宽 / 窗高。
        val demHalfRight = rightHalf * 2f
        val demHalfUp = upHalf * 2f
        val demSphereCenter = recipe.centerDirectionUnit.toVector3() * recipe.eyeDistanceM.toFloat()
        // |C|² − R² = (视距 − R)(视距 + R) = h·(2R + h)：Double 里算完再降精度。
        // 直接在 float32 里求 |C|² − R² 是 4×10¹³ 相减，会丢光有效位（与 BUG-0154 同类）。
        val demPlaneTerm =
            ((recipe.eyeDistanceM - recipe.radiusM) * (recipe.eyeDistanceM + recipe.radiusM)).toFloat()

        // ─── P3（N1）：邻域采样的 uv 偏移 ───────────────────────────────────
        // 偏移量取 **一个 DEM 纹素**（2048×1024 等距柱状图 ⇒ Δu = 1/2048、Δv = 1/1024）。
        //
        // 为什么不用"足迹 × 1.5"（GLSL `psNormalAt` 里程序化噪声用的那套）：
        // 2026-11-20 实测，近景足迹只有几米到几十米，换算成 uv 远小于一个纹素，
        // 四个邻域采样**全部落回中心纹素**（`debug 23` 满屏恒灰 188 = 线性 0.5 ⇒ 差为 0），
        // 法线会完全平掉。DEM 的地形坡度本来就只有纹素尺度（≈19.5 km）以上的信息，
        // 所以两边取同一个物理步长才是对的；更细的起伏由程序化细节项负责。
        val demUvOffsetU = 1.0 / EarthDemTexture.HEIGHT_TEXTURE_WIDTH
        val demUvOffsetV = 1.0 / EarthDemTexture.HEIGHT_TEXTURE_HEIGHT

        val palette = recipe.palette
        val words = recipe.seedWords

        fun stageAxis(axis: com.spacetraveler.math.DoubleVec3?) =
            if (axis == null) Vector3(0f, 0f, 0f) else
                (recipe.toBodyX * axis.x + recipe.toBodyY * axis.y + recipe.toBodyZ * axis.z).toVector3()
        val vectors = listOf(
            "CapCenter_in1" to stageAxis(cap?.center),
            "CapEast_in1" to stageAxis(cap?.east),
            "CapNorth_in1" to stageAxis(cap?.north),
            PARAMETER_QUAD_CENTER to centerRel,
            PARAMETER_QUAD_RIGHT to rightHalf,
            PARAMETER_QUAD_UP to upHalf,
            PARAMETER_CENTER_DIR to recipe.centerDirectionUnit.toVector3(),
            PARAMETER_TO_BODY_X to recipe.toBodyX.toVector3(),
            PARAMETER_TO_BODY_Y to recipe.toBodyY.toVector3(),
            PARAMETER_TO_BODY_Z to recipe.toBodyZ.toVector3(),
            PARAMETER_SUN_DIR to recipe.sunDirectionBody.toVector3(),
            PARAMETER_PALETTE_0 to palette[0].toVector3(),
            PARAMETER_PALETTE_1 to palette[1].toVector3(),
            PARAMETER_PALETTE_2 to palette[2].toVector3(),
            PARAMETER_PALETTE_3 to palette[3].toVector3(),
            PARAMETER_PALETTE_4 to palette[4].toVector3(),
            PARAMETER_HAZE_COLOR to recipe.hazeColor.toVector3(),
            PARAMETER_DEM_CENTER to centerRel,
            PARAMETER_DEM_HALF_RIGHT to demHalfRight,
            PARAMETER_DEM_HALF_UP to demHalfUp,
            PARAMETER_DEM_SPHERE_CENTER to demSphereCenter,
            PARAMETER_DEM_TO_BODY_X to recipe.toBodyX.toVector3(),
            PARAMETER_DEM_TO_BODY_Y to recipe.toBodyY.toVector3(),
            PARAMETER_DEM_TO_BODY_Z to recipe.toBodyZ.toVector3(),
        )
        // 着色器带限用的足迹：**屏幕像素**口径（128 纹素 → 1920 像素），并钳到精度下限。
        // 判据与推导见 `PlanetSurfaceRecipe.shadingFootprintM`。
        val shadingFootprintM = PlanetSurfaceRecipe.shadingFootprintM(recipe.texelGroundM)
        val scalars = listOf(
            "UseGlobal_in1" to if (cap == null) 1f else 0f,
            PARAMETER_RADIUS to recipe.radiusM.toFloat(),
            PARAMETER_EYE_DISTANCE to recipe.eyeDistanceM.toFloat(),
            PARAMETER_FOOTPRINT to shadingFootprintM.toFloat(),
            PARAMETER_AMPLITUDE to recipe.amplitudeM.toFloat(),
            PARAMETER_METERS_PER_UNIT to recipe.metersPerNormalizedUnit.toFloat(),
            PARAMETER_SEA_LEVEL_01 to recipe.seaLevel01.toFloat(),
            PARAMETER_SEA_LEVEL_M to recipe.seaLevelM.toFloat(),
            PARAMETER_CLOUD_COVERAGE to recipe.cloudCoverage.toFloat(),
            PARAMETER_SEED_0 to words[0],
            PARAMETER_SEED_1 to words[1],
            PARAMETER_SEED_2 to words[2],
            PARAMETER_SEED_3 to words[3],
            PARAMETER_KIND to if (recipe.isGasGiant) 1f else 0f,
            PARAMETER_BAND_FREQUENCY to recipe.bandFrequency.toFloat(),
            PARAMETER_BAND_TURBULENCE to recipe.bandTurbulence.toFloat(),
            PARAMETER_STORM_STRENGTH to recipe.stormStrength.toFloat(),
            PARAMETER_HAS_ATMOSPHERE to if (recipe.hasAtmosphere) 1f else 0f,
            PARAMETER_DEBUG to debugMode,
            PARAMETER_DEM_PLANE_TERM to demPlaneTerm,
            PARAMETER_DEM_UV_OFFSET_U to demUvOffsetU.toFloat(),
            PARAMETER_DEM_UV_OFFSET_V to demUvOffsetV.toFloat(),
            PARAMETER_DEM_REAL_ELEVATION to if (recipe.usesRealElevation) 1f else 0f,
            // V7（2026-11-28）：日盘物理半角（度）。着色器用它把圆面画到真实角径，
            // 不再用写死的 `smoothstep(0.9990, 0.9997, mu)`（那是 5.3–9.6 倍大，BUG-0168）。
            PARAMETER_SUN_HALF_ANGLE to recipe.sunHalfAngleDeg.toFloat(),
        )

        // 地貌五槽（P2-B5b）：与 `planetSurface.glsl` 形参顺序一致（albedo 之后、colorOut 之前）。
        // 全 0 = 没有地貌（着色器里 `psLfUnit` 直接返回 0）；着色器自己按同一个足迹淡出，
        // 所以"近处要 GPU 画出坑"与"远处坑已经消失"都是同一条 `psLfBandWeight` 曲线。
        val landformVectors = listOf(
            PARAMETER_LANDFORM_CRATER_LARGE to recipe.landforms.craterLarge.toVector3(),
            PARAMETER_LANDFORM_CRATER_SMALL to recipe.landforms.craterSmall.toVector3(),
            PARAMETER_LANDFORM_CANYON to recipe.landforms.canyon.toVector3(),
            PARAMETER_LANDFORM_VOLCANO to recipe.landforms.volcano.toVector3(),
            PARAMETER_LANDFORM_DUNE to recipe.landforms.dune.toVector3(),
        )

        var allWritten = true
        for ((name, value) in vectors + landformVectors + cloudDeckVectors(recipe)) {
            runCatching { material.setParameter(name, value) }.onFailure {
                allWritten = false
                Log.w(TAG, "SURFACE-GPU: setParameter($name, Vector3) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        for ((name, value) in scalars) {
            runCatching { material.setParameter(name, value) }.onFailure {
                allWritten = false
                Log.w(TAG, "SURFACE-GPU: setParameter($name, $value) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }

        // P1b（2026-12-11）皮肤图集开关：**可选**材质参数（`SkinAtlas_in1`）。
        // 为什么单独写、且失败**不记** `allWritten`：它是 P1b 新加的端口，旧 bundle
        // （P1b 之前导出）里根本没有这个参数名。若像别的参数一样置 `allWritten=false`，
        // 会让「旧 bundle + 新代码」的组合下圆面**每帧**退回球面代理 + 刷屏 ——
        // 2026-12-13 排查到的 `SURFACE-DISC: 圆面建件失败` 刷屏根因正是这一行。
        // 该参数默认 0 = 旧行为（只有真 DEM 天体采贴图），漏传时画面与 P1b 之前逐位相同，
        // 所以写不进 = 安全降级，不阻断建件。
        runCatching {
            material.setParameter(PARAMETER_SKIN_ATLAS, if (highResolution) 2f else if (skinAtlasEnabled) 1f else 0f)
        }.onFailure {
            if (skinAtlasEnabled) {
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastSkinAtlasParamMissingLogMs >= 3_000L) {
                    lastSkinAtlasParamMissingLogMs = nowMs
                    Log.w(
                        TAG,
                        "SURFACE-GPU: 皮肤图集参数不可用（$PARAMETER_SKIN_ATLAS 不在 bundle 里），" +
                            "本天体退回程序化色板 -> ${it.javaClass.simpleName}: ${it.message}",
                    )
                }
            }
        }

        // 读回：`setParameter` 名字写错时可能静默忽略、不抛异常（KB 06 §4.0.4.1 第 5 条）。
        // 必须用带 Class 的重载，无参版本会抛 `Unsupported parameter type: Object`。
        val readBackFootprint = runCatching {
            material.getParameter(PARAMETER_FOOTPRINT, Float::class.javaObjectType) as? Float
        }.getOrNull()
        val expectedFootprint = shadingFootprintM.toFloat()
        if (readBackFootprint == null || abs(readBackFootprint - expectedFootprint) > 1e-3f) {
            Log.w(TAG, "SURFACE-GPU: 参数回读不一致 足迹写入 $expectedFootprint 读出 $readBackFootprint")
            allWritten = false
        }

        // ─── P2：DEM / 反照率贴图（`<image 节点名>_file`，KB 06 §4.0.10）──────────────
        // 只在"还有端口没绑上"时尝试，失败后**退避 2 s**（BUG-0199）。
        // 为什么必须退避：贴图句柄被平台关掉时 `setParameter` 是**每帧都抛**的稳态错误，
        // 六个端口 × 6 行/秒 = 23 548 行，logcat 环形缓冲被冲掉，真正的证据全丢。
        // 退避只是止血；真正的自愈在 provider（`EarthDemTexture` / `EarthAlbedoTexture`
        // 用 `valid` 判句柄、必要时重建）。
        if (needsSurfaceTextureBinding()) {
            val nowNanos = System.nanoTime()
            if (nowNanos >= textureBindRetryAtNanos) {
                bindSurfaceTextures(material, nowNanos)
            }
        }
        return allWritten
    }

    /**
     * V1（2026-11-27）：云带与臭氧的三个端口。
     *
     * 单独成一个函数而不是塞进 `vectors`：这三项**逐天体**不同（火星 15–25 km、
     * 金星 45–70 km），而 `vectors` 里那些是逐窗量；分开写便于核对"哪一项该跟着天体变"。
     *
     * @return 端口名 → 值（顺序与 `planetSurface.glsl` 形参一致）
     */
    private fun cloudDeckVectors(recipe: PlanetSurfaceRecipe): List<Pair<String, Vector3>> {
        val deck = recipe.cloudDeck
        return listOf(
            PARAMETER_CLOUD_DECK to
                Vector3(
                    deck.baseAltitudeM.toFloat(),
                    deck.topAltitudeM.toFloat(),
                    deck.lobeHalfWidthM.toFloat(),
                ),
            PARAMETER_CLOUD_DECK_EDGE to
                Vector3(deck.edgeRampM.toFloat(), deck.towerSoftM.toFloat(), 0f),
            PARAMETER_OZONE_TAU to recipe.ozoneTau.toVector3(),
        )
    }

    /** 是否还有贴图端口没绑上（DEM 三个节点组 + 反照率，各自独立）。 */
    private fun needsSurfaceTextureBinding(): Boolean =
        !demElevationBound || !demMapBound || !demNeighborBound || !albedoBound

    /**
     * 尝试把 DEM / 反照率贴图绑到各自的 image 端口（幂等：已绑上的不再绑）。
     *
     * ## 失败处理（BUG-0199）
     *
     * - **每次尝试最多报一行**：六个端口一起失败时只报第一条原因，其余只计数；
     * - 失败后 2 s 内不再尝试（[TEXTURE_BIND_RETRY_INTERVAL_NANOS]），期间连 provider
     *   都不取，避免每帧一次字符串拼接；
     * - 句柄失效（`valid == false`）时不绑，交给 provider 下一次重建。
     *
     * @param material 窗面材质
     * @param nowNanos 本次尝试的时刻（`System.nanoTime`），用于排退避
     */
    private fun bindSurfaceTextures(material: ShaderGraphMaterial, nowNanos: Long) {
        var failureCount = 0
        var firstFailure: String? = null
        fun noteFailure(port: String, error: Throwable) {
            failureCount++
            if (firstFailure == null) {
                firstFailure = "$port ${error.javaClass.simpleName}: ${error.message}"
            }
        }

        val demTexture = demTextureProvider?.invoke()
        if (demTexture != null && !demTexture.valid) {
            // provider 交来一个已关闭的句柄：不绑，下一次它会重建一张（见类注释）
            failureCount++
            if (firstFailure == null) firstFailure = "DEM 贴图句柄已关闭（等待重建）"
        } else if (demTexture != null) {
            if (!demElevationBound) {
                runCatching { material.setParameter(PARAMETER_DEM_ELEVATION_FILE, demTexture) }
                    .onSuccess {
                        demElevationBound = true
                        Log.i(TAG, "SURFACE-GPU: DEM 贴图已绑 -> $PARAMETER_DEM_ELEVATION_FILE")
                    }
                    .onFailure { noteFailure(PARAMETER_DEM_ELEVATION_FILE, it) }
            }
            // 整幅预览通道（debug 22）用**同一张**贴图；两个 image 节点各自要绑一次。
            if (!demMapBound) {
                runCatching { material.setParameter(PARAMETER_DEM_MAP_FILE, demTexture) }
                    .onSuccess {
                        demMapBound = true
                        Log.i(TAG, "SURFACE-GPU: DEM 预览贴图已绑 -> $PARAMETER_DEM_MAP_FILE")
                    }
                    .onFailure { noteFailure(PARAMETER_DEM_MAP_FILE, it) }
            }
            // P3 · N1：四个邻域采样节点也是**独立**的 image 节点，各绑一次同一张句柄。
            // 漏绑的后果很隐蔽：邻域继续采 `.usda` 占位图（8 条灰带），画面不报错但法线全错
            // （2026-11-20 实测：debug 23 满屏接近纯白，正是"邻域拿到的是占位斜坡"的样子）。
            if (!demNeighborBound) {
                val neighborParameters =
                    listOf(
                        PARAMETER_DEM_NORTH_FILE,
                        PARAMETER_DEM_SOUTH_FILE,
                        PARAMETER_DEM_EAST_FILE,
                        PARAMETER_DEM_WEST_FILE,
                    )
                var allNeighborsBound = true
                for (name in neighborParameters) {
                    runCatching { material.setParameter(name, demTexture) }
                        .onFailure {
                            allNeighborsBound = false
                            noteFailure(name, it)
                        }
                }
                demNeighborBound = allNeighborsBound
                if (demNeighborBound) {
                    Log.i(TAG, "SURFACE-GPU: DEM 四向邻域贴图已绑 -> $neighborParameters")
                }
            }
        }
        // ─── P2-B4：真实反照率贴图（`AlbedoImage_file`）────────────────────────
        // 独立于 DEM 贴图：高程图是灰度（`height_2048`），反照率是彩色且分辨率不同
        // （`albedo_4096` 主采样 2048×1024）。绑不上时材质继续采占位斜坡，
        // 于是 `debug 28` 会看到 8 条灰带 —— 一眼能判"贴图没进来"。
        if (!albedoBound) {
            val albedoTexture = albedoTextureProvider?.invoke()
            if (albedoTexture != null && !albedoTexture.valid) {
                failureCount++
                if (firstFailure == null) firstFailure = "反照率贴图句柄已关闭（等待重建）"
            } else if (albedoTexture != null) {
                runCatching { material.setParameter(PARAMETER_ALBEDO_FILE, albedoTexture) }
                    .onSuccess {
                        albedoBound = true
                        Log.i(TAG, "SURFACE-GPU: 反照率贴图已绑 -> $PARAMETER_ALBEDO_FILE")
                    }
                    .onFailure { noteFailure(PARAMETER_ALBEDO_FILE, it) }
            }
        }

        if (failureCount > 0) {
            textureBindRetryAtNanos = nowNanos + TEXTURE_BIND_RETRY_INTERVAL_NANOS
            // 同一次失败只报一行：退避重试会持续几秒到几分钟，每次重试都报就等于没节流。
            if (!textureBindFailureReported) {
                textureBindFailureReported = true
                Log.w(
                    TAG,
                    "SURFACE-GPU: 地表贴图绑定失败 -> $firstFailure" +
                        "（共 $failureCount 个端口；继续用占位图，" +
                        "${TEXTURE_BIND_RETRY_INTERVAL_NANOS / 1_000_000_000}s 后重试，此次失败只报这一行）",
                )
            }
        } else {
            textureBindRetryAtNanos = 0L
            if (textureBindFailureReported) {
                textureBindFailureReported = false
                Log.i(TAG, "SURFACE-GPU: 地表贴图已恢复（DEM / 反照率端口全部绑上）")
            }
        }
    }

    /** 从资产包加载窗面材质；失败返回 `null` 并记日志。 */
    private fun loadMaterial(): ShaderGraphMaterial? {
        val bundle = bundle() ?: return null
        return runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, materialPath) }
            .onFailure {
                Log.w(
                    TAG,
                    "SURFACE-GPU: loadFromAssetBundle($materialPath) 失败 -> " +
                        "${it.javaClass.simpleName}: ${it.message}",
                )
            }
            .getOrNull()
    }

    /** 色板一段 → 平台 `Vector3`（rgb 顺次填进 xyz）。 */
    companion object {

        /** 与全局一致的日志标签。 */
        private const val TAG = "SpaceTraveler"

        /**
         * 「材质预热未就绪」这行日志的限频间隔（毫秒）：3 s。
         *
         * 未就绪期间**每一帧**都会尝试建件，真机上着色器图编译要 40 s 级
         * （2026-12-10 BUG-0343 的 Lite 实测 40 639 ms），逐帧打日志会把整个 logcat 缓冲冲掉，
         * 反而看不到编译完成 / 失败那两行关键证据。
         */
        @Volatile
        private var lastWarmWaitLogMs = 0L

        /**
         * 「皮肤图集参数不可用」这行降级日志的限频间隔（毫秒）：3 s。
         *
         * 与 [lastWarmWaitLogMs] 同一理由：bundle 是旧版（P1b 之前导出）时
         * `SkinAtlas_in1` 每帧都写不进，逐帧打会把 logcat 缓冲冲掉。
         */
        @Volatile
        private var lastSkinAtlasParamMissingLogMs = 0L

        /** 实体名（从实体列表里一眼认出来）。 */
        private const val ENTITY_NAME = "PlanetSurfaceShaderSurface"

        /**
         * 贴图端口绑定失败后的重试间隔（纳秒）：2 s。
         *
         * 取 2 s：贴图自愈需要 provider 重建（200 ms 级），而"每帧重试"会把
         * 6 个端口 × 6 行/秒的失败日志灌进 logcat（BUG-0199 实测 23 548 行）。
         * 2 s 足够让重建完成，又能在正常进入地表带时最多晚 2 s 出真实地形。
         */
        private const val TEXTURE_BIND_RETRY_INTERVAL_NANOS = 2_000_000_000L

        /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
        private const val BUNDLE_URL = "asset://editor-asset.bundle"

        /** bundle 内全路径（叶子名不行，KB 06 §4.0.3）。真机版：与 CPU 高度场逐位同源。 */
        const val MATERIAL_PATH = "PlanetSurfaceScene/Root/PlanetSurface/PlanetSurfaceMaterial"

        /**
         * bundle 内全路径：**模拟器可编译版**（`planetSurfaceLite.glsl`）。
         *
         * 只给调试探针用（`PlanetSurfaceGpuProbe`）。它的高度场不与 `TerrainHeightField`
         * 同源，产品路径不许用；真机版在模拟器上会冻住渲染线程（KB C73）。
         */
        const val MATERIAL_PATH_LITE = "PlanetSurfaceScene/Root/PlanetSurfaceLite/PlanetSurfaceLiteMaterial"

        /**
         * 本平台该用哪一版窗面材质图。
         *
         * 「模拟器用哪一版着色器」只有这一处判据（`gpu-dual-path.mdc`：斜切只在组合根）。
         * 调用方**两处都必须用它**：建件（[show]）与就绪判据（[isWarmReady] 的预热路径）——
         * 两处各写一份 `if (isEmulator)` 会出现"判就绪看 Lite、建件建正式版"的错配，
         * 那种错配在日志里表现为"材质永远未就绪"，与真的编译失败长得一样。
         *
         * @return 模拟器 = [MATERIAL_PATH_LITE]；真机 = [MATERIAL_PATH]
         */
        fun materialPathForPlatform(): String =
            if (EmulatorRuntime.isEmulator()) MATERIAL_PATH_LITE else MATERIAL_PATH

        /** 端口 1–13：向量（float3）。顺序与 GLSL 形参一致。 */
        private const val PARAMETER_QUAD_CENTER = "CustomFunction_Default_1"
        private const val PARAMETER_QUAD_RIGHT = "CustomFunction_Default_2"
        private const val PARAMETER_QUAD_UP = "CustomFunction_Default_3"
        private const val PARAMETER_CENTER_DIR = "CustomFunction_Default_4"
        private const val PARAMETER_TO_BODY_X = "CustomFunction_Default_5"
        private const val PARAMETER_TO_BODY_Y = "CustomFunction_Default_6"
        private const val PARAMETER_TO_BODY_Z = "CustomFunction_Default_7"
        private const val PARAMETER_SUN_DIR = "CustomFunction_Default_8"
        private const val PARAMETER_PALETTE_0 = "CustomFunction_Default_9"
        private const val PARAMETER_PALETTE_1 = "CustomFunction_Default_10"
        private const val PARAMETER_PALETTE_2 = "CustomFunction_Default_11"
        private const val PARAMETER_PALETTE_3 = "CustomFunction_Default_12"
        private const val PARAMETER_PALETTE_4 = "CustomFunction_Default_13"

        /** 端口 14–31：标量。 */
        private const val PARAMETER_RADIUS = "CustomFunction_Default_14"
        private const val PARAMETER_EYE_DISTANCE = "CustomFunction_Default_15"
        private const val PARAMETER_FOOTPRINT = "CustomFunction_Default_16"
        private const val PARAMETER_AMPLITUDE = "CustomFunction_Default_17"
        private const val PARAMETER_METERS_PER_UNIT = "CustomFunction_Default_18"
        private const val PARAMETER_SEA_LEVEL_01 = "CustomFunction_Default_19"
        private const val PARAMETER_SEA_LEVEL_M = "CustomFunction_Default_20"
        private const val PARAMETER_CLOUD_COVERAGE = "CustomFunction_Default_21"
        private const val PARAMETER_SEED_0 = "CustomFunction_Default_22"
        private const val PARAMETER_SEED_1 = "CustomFunction_Default_23"
        private const val PARAMETER_SEED_2 = "CustomFunction_Default_24"
        private const val PARAMETER_SEED_3 = "CustomFunction_Default_25"
        private const val PARAMETER_KIND = "CustomFunction_Default_26"
        private const val PARAMETER_BAND_FREQUENCY = "CustomFunction_Default_27"
        private const val PARAMETER_BAND_TURBULENCE = "CustomFunction_Default_28"
        private const val PARAMETER_STORM_STRENGTH = "CustomFunction_Default_29"
        private const val PARAMETER_HAS_ATMOSPHERE = "CustomFunction_Default_30"
        private const val PARAMETER_DEBUG = "CustomFunction_Default_31"

        /**
         * 临边大气散射色（2026-11-18）：写死地球蓝会让火星整圈临边发蓝。
         * 端口顺序 = `planetSurface.glsl` 形参顺序（debugMode 之后、colorOut 之前）。
         */
        private const val PARAMETER_HAZE_COLOR = "CustomFunction_Default_32"

        /**
         * 地貌五槽（P2-B5b）：`CustomFunction_Default_43 … _47`。
         *
         * 顺序 = `planetSurface.glsl` 的形参顺序（albedo 之后、`colorOut` 之前），
         * 内容 `(强度, 特征尺度米, 密度)`，见 `PlanetSurfaceLandformPorts`。
         * 输出端口因此顺延到 `Default_48`（`.usda` 里 `UnlitSurface.inputs:color` 的连线同改）。
         */
        private const val PARAMETER_LANDFORM_CRATER_LARGE = "CustomFunction_Default_43"

        private const val PARAMETER_LANDFORM_CRATER_SMALL = "CustomFunction_Default_44"

        private const val PARAMETER_LANDFORM_CANYON = "CustomFunction_Default_45"

        private const val PARAMETER_LANDFORM_VOLCANO = "CustomFunction_Default_46"

        private const val PARAMETER_LANDFORM_DUNE = "CustomFunction_Default_47"

        /**
         * 云带高度表（V1，2026-11-27）：`CustomFunction_Default_48`。
         *
         * 内容 `(下沿米, 上沿米, 高斯半宽米)`，来自 `CloudDeck`。此前着色器把云带写死在
         * 地球的 2–13 km，火星（15–25 km）与金星（45–70 km）的云全部被画在低空。
         * 端口顺序 = `planetSurface.glsl` 形参顺序（地貌五槽之后、臭氧柱之前）。
         */
        private const val PARAMETER_CLOUD_DECK = "CustomFunction_Default_48"

        /**
         * 云带软边尺度（V1）：`CustomFunction_Default_49`，内容 `(带边软起落米, 塔顶软边米, 0)`。
         *
         * 第三个分量留 0 是为了端口统一用 `Vector3`（平台没有 `Vector2` 之外的半宽类型，
         * 而多开一个标量端口会把后续端口再顺延一次）。
         */
        private const val PARAMETER_CLOUD_DECK_EDGE = "CustomFunction_Default_49"

        /**
         * 臭氧垂直光学厚度（V1）：`CustomFunction_Default_50`，内容 `(τR, τG, τB)`。
         *
         * 来自 `AtmosphereProfile.tauOzoneRgb`；全 0 = 没有臭氧层（画面与 V1 之前逐位相同）。
         */
        private const val PARAMETER_OZONE_TAU = "CustomFunction_Default_50"

        /**
         * 主星在该天体处的**物理半角**（度，V7）：`CustomFunction_Default_51`（标量端口）。
         *
         * 着色器用它把片元日盘的圆面画到真实角径（地球 0.2666°、火星 0.1752°），
         * 外形与地面太阳盘 / 巡航天体圆面同一条曲线（`psSunDiscIntensity`）。
         * 写错名字不会报错：`setParameter` 静默忽略，日盘会停在 `.usda` 的默认值（1 AU 档）。
         */
        private const val PARAMETER_SUN_HALF_ANGLE = "CustomFunction_Default_51"

        /**
         * 底色是否来自这颗天体**自己的远景皮肤图集**（P1b）：`SkinAtlas_in1`（标量）。
         *
         * 与 [PARAMETER_DEM_REAL_ELEVATION] 是**两个**开关：那个同时决定高程通道，
         * 这个只决定"陆地底色采不采 `AlbedoImage`"。场景已把 Default_52 连到 SkinAtlas，必须写源节点的 in1，否则
         * 表现是圆面继续走程序化色板 —— 也就是 P1b 之前的样子。
         */
        private const val PARAMETER_SKIN_ATLAS = "SkinAtlas_in1"

        /*
         * ─── P1 探针：节点图算 uv 的 8 个常量（ADR-0024 §4）─────────────────────
         *
         * 这些量**不**走 `CustomFunction` 的端口，而是写在节点图里 8 个独立常量节点上：
         * 节点图读不到 `CustomFunction` 自己的端口值，只有未接线的节点输入才是可写参数
         * （KB 06 §4.0.11，名字 = `<节点名>_<输入名>`）。
         *
         * 与端口参数同一套约束：写错名字**不报错**、只画错画面，所以 `Dem*` 与 `.usda`
         * 里的节点名必须逐字一致（`PlanetSurfaceShaderParityTest` 锁死）。
         */

        /** 窗心相对眼睛（Stage，米）：节点图里射线的原点项。 */
        private const val PARAMETER_DEM_CENTER = "DemCenter_in1"

        /* 2026-11-23：曾有一组 `QuadCenter_in1` / `RightUnit_in1` / `UpUnit_in1` /
         * `FragXScaled_in2` / `FragYScaled_in2`，用来把 world 空间位置换成窗面坐标
         * （`ND_position_vector3` 的 object / world 两种 space 在本平台都恒返回 0）。
         * 那条路也走到头了：`debug 26` 仍整窗恒 0.5、`debug 22` 是一块平涂。
         * 现在 fragPos 改由**顶点 UV0** 给出（`ND_texcoord_vector2`，见 `.usda` 的
         * `FragPosUv` 链），Kotlin 侧不再需要写任何逐片元量。见 BUG-0154 §10.7。
         */

        /** 窗面半宽向量**乘 2**（Stage，米）：object 空间 x ∈ ±0.5，×2 正好还原整幅窗宽。 */
        private const val PARAMETER_DEM_HALF_RIGHT = "DemHalfRight_in1"

        /** 窗面半高向量**乘 2**（Stage，米）。 */
        private const val PARAMETER_DEM_HALF_UP = "DemHalfUp_in1"

        /** 眼 → 球心（Stage，米，已乘视距）。 */
        private const val PARAMETER_DEM_SPHERE_CENTER = "DemSphereCenter_in1"

        /**
         * 求交二次方程里的常数项 `|C|² − R²`，**在 Kotlin 侧用 Double 算**（= `h·(2R + h)`）。
         *
         * 为什么不在节点图里算：`|C|²` 与 `R²` 都是 ~4×10¹³，float32 相减会丢掉全部有效位
         * （与 BUG-0154 同一类问题）。拆成 `h·(2R+h)` 后数量级降到 10⁹，节点图只剩一次减法。
         */
        private const val PARAMETER_DEM_PLANE_TERM = "DemPlaneTerm_in1"

        /** Stage → 天体 的第一行基（单位向量）。 */
        private const val PARAMETER_DEM_TO_BODY_X = "DemToBodyX_in1"

        /** Stage → 天体 的第二行基（单位向量）。 */
        private const val PARAMETER_DEM_TO_BODY_Y = "DemToBodyY_in1"

        /** Stage → 天体 的第三行基（单位向量）。 */
        private const val PARAMETER_DEM_TO_BODY_Z = "DemToBodyZ_in1"

        /**
         * DEM 贴图参数（P2）：`<image 节点名>_file`。
         *
         * 名字必须与 `.usda` 里 `def Shader "DemElevationImage"` 的节点名逐字一致
         * （KB 06 §4.0.10）；写错不会报错，画面继续用 `.usda` 里的占位图。
         */
        private const val PARAMETER_DEM_ELEVATION_FILE = "DemElevationImage_file"

        /**
         * 整幅 DEM 预览的贴图参数（debug 22）：`DemMapPreview_file`。
         *
         * 与 [PARAMETER_DEM_ELEVATION_FILE] 是**两个** image 节点，同一个 `TextureResource`
         * 必须分别绑两次；只绑一个时另一档会继续采样 `.usda` 里的 8 条灰带占位图。
         */
        private const val PARAMETER_DEM_MAP_FILE = "DemMapPreview_file"

        /**
         * 邻域采样的 **uv 偏移**（P3 · N1）：`DemUvOffsetU_in1` / `DemUvOffsetV_in1`。
         *
         * 取 **一个 DEM 纹素**：`Δu = 1 / 2048`、`Δv = 1 / 1024`（等距柱状图，见
         * [EarthDemTexture.HEIGHT_TEXTURE_WIDTH]）。节点图只做加减
         * （`DemUEast = DemU + Δu` 等），偏移量本身由这里写。
         *
         * 为什么不用"足迹 × 1.5"：近景足迹换算成 uv 远小于一个纹素，四向采样会全部
         * 落回中心纹素、法线完全变平（2026-11-20 实测，见 P3 变更报告）。
         * 保留成运行时参数而不是写死在 `.usda` 里，是为了 DEM 分辨率变化时只改这一处。
         */
        private const val PARAMETER_DEM_UV_OFFSET_U = "DemUvOffsetU_in1"

        /** 邻域采样的 v 方向 uv 偏移（见 [PARAMETER_DEM_UV_OFFSET_U]）。 */
        private const val PARAMETER_DEM_UV_OFFSET_V = "DemUvOffsetV_in1"

        /**
         * 四个邻域采样节点的贴图参数（P3 · N1）：`<节点名>_file`。
         *
         * 与 [PARAMETER_DEM_ELEVATION_FILE] 是**五个独立**的 image 节点，同一个
         * `TextureResource` 必须分别绑五次；这层绑定在 Kotlin 里做（`.usda` 只留占位图）。
         */
        private const val PARAMETER_DEM_NORTH_FILE = "DemNorthImage_file"

        /** 南侧邻域采样节点的贴图参数（见 [PARAMETER_DEM_NORTH_FILE]）。 */
        private const val PARAMETER_DEM_SOUTH_FILE = "DemSouthImage_file"

        /** 东侧邻域采样节点的贴图参数（见 [PARAMETER_DEM_NORTH_FILE]）。 */
        private const val PARAMETER_DEM_EAST_FILE = "DemEastImage_file"

        /** 西侧邻域采样节点的贴图参数（见 [PARAMETER_DEM_NORTH_FILE]）。 */
        private const val PARAMETER_DEM_WEST_FILE = "DemWestImage_file"

        /**
         * 真实反照率贴图参数（P2-B4）：`AlbedoImage_file`。
         *
         * 与 `PARAMETER_DEM_REAL_ELEVATION` 是一对：后者说"这颗天体走 DEM 通道"，
         * 这个给出"陆地底色从哪张图来"。只绑一张，`AlbedoImage` 在 `.usda` 里只出现一次
         * （完整版与 Lite 版各一份材质，各自绑一次）。
         */
        private const val PARAMETER_ALBEDO_FILE = "AlbedoImage_file"

        /**
         * 这条天体是否走**真实高程**（DEM）通道：`DemRealElevation_in1`（0 / 1）。
         *
         * 着色器靠它选高度 / 法线来源（DEM 米 + 26 km 细节 vs 三段程序化频带）。
         * 为什么不做成"有没有绑贴图"的推断：绑不上占位图时着色器没法知道，
         * 会把 8 条灰带当成地形（画面不报错、地形全错）。
         */
        private const val PARAMETER_DEM_REAL_ELEVATION = "DemRealElevation_in1"

    /**
     * `debugMode` 上限。必须与两份 GLSL 里最高的那一档一致
     * （当前 35 = 昼夜点乘分正负；34 = 输出传输曲线标定（窗面横向斜坡）；33 = 昼夜判据的 0/1 标志；
     * 32 = 天空射线 8 步密度（V2b）；31 = 视线在云带里的区间；30 = 云带端口本身；
     * 29 = 地貌偏移体检（P2-B5b）；
     * 28 = 真实反照率采样原样输出（P2-B4 标定）；27 = `gl_FragCoord` 通道体检（BUG-0154 取证）；
     * 26 = 逐片元 `fragPos` 本身；30 = 云带 uniform；31 = 天空射线云带区间；
     * 32 = 天空射线 8 步中点密度（R 平均 / G 峰值 / B 昼夜因子）；
     * 25 = 中心/北/东三路采样原样输出；24 = 真实高程开关；23 = 邻域采样对拍（P3 · N1）；
     * 22 = 整幅 DEM 预览；21 = 贴图灰度 ×0.5 传输标定；20 = 物理 uv 的 DEM 灰度；
     * 19 = P1 的 uv 对拍）。
     */
    private const val DEBUG_MODE_MAX = 32f

        /** 方向退化下限（米）。 */
        private const val MINIMUM_DIRECTION_LENGTH = 1e-4f

        /**
         * 圆面水平基准向量的切换门限：法线的 |y| 超过它时改用 +X 做叉积参考轴。
         *
         * 0.99 ≈ 天体在头顶 / 脚下 8° 以内。此时 `cross(+Y, normal)` 几乎退化，
         * 归一化后的 right 会在帧间抖（圆面绕视线滚转，视觉上是一圈像素在跳）。
         */
        private const val DISC_UP_HINT_LIMIT = 0.99f

        /** 圆面 `sinθ` 的上限：留余量避免 `R/cosθ` 在贴表面时除零。 */
        private const val MAX_DISC_SIN_HALF = 0.9999

        /**
         * 圆面端口重写的**方向门限**（度）。
         *
         * 0.02°：14° 天体的圆面在 2000 px 视野里半径约 500 px，0.02° 只有 0.7 px 的边缘位移 ——
         * 门限之内重写是纯浪费（一次 40+ 次跨进程写），之外必须写（否则天体位置会肉眼可见地滞后）。
         */
        private const val DISC_REAPPLY_ANGLE_DEG = 0.02f

        /** 圆面端口重写的**距离门限**（相对值）：0.1% 在 14° 处约等于 0.014° 的角径变化。 */
        private const val DISC_REAPPLY_DISTANCE_RATIO = 1e-3f

        /**
         * 太阳方向的重写门限（度）。
         *
         * 0.3°：晨昏线在圆面上移动 0.3° 约 10 px，已经能看出来；比方向门限松是因为
         * 它只影响明暗过渡（不移动几何），写得太勤收益更低。
         */
        private const val DISC_REAPPLY_SUN_ANGLE_DEG = 0.3f

        /** 度 → 弧度（门限换算用；`kotlin.math.PI` 在本类里没有别处用到）。 */
        private const val DEGREES_TO_RADIANS = (Math.PI / 180.0).toFloat()

        /** 藏起来时挪到的总高度（米）：远在地板以下，一定不在视野里。 */
        private const val PARKED_HEIGHT_M = -50f

        /** 资产包缓存：本进程只 `AssetBundle.load` 一次（每次 load 都要读盘）。 */
        private var cachedBundle: AssetBundle? = null

        /** 取资产包（懒加载 + 进程内缓存）；拿不到返回 `null`。 */
        private fun bundle(): AssetBundle? {
            cachedBundle?.let { return it }
            val loaded = runCatching { AssetBundle.load(BUNDLE_URL) }
                .onFailure {
                    Log.w(TAG, "SURFACE-GPU: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull() ?: return null
            cachedBundle = loaded
            return loaded
        }

        /**
         * 组合根用：这一次运行能不能走着色器窗面。
         *
         * 判据是"材质真的能加载"（会完整解析节点图，失败形态与运行时一致）。
         *
         * ⚠️ `isAvailable()` 只能回答"能不能建件"，**不能**回答"模拟器上画得出来"：
         * 真机版在模拟器上能建件、但一上屏就冻住渲染线程（KB C73）。
         * 模拟器上要出图，用 [MATERIAL_PATH_LITE]。
         *
         * @param path bundle 内材质全路径（默认真机版）
         */
        fun isAvailable(path: String = MATERIAL_PATH): Boolean {
            if (cachedBundle == null && bundle() == null) return false
            val bundle = bundle() ?: return false
            return runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, path) }
                .onFailure {
                    Log.w(
                        TAG,
                        "SURFACE-GPU: 着色器窗面不可用（$path）-> " +
                            "${it.javaClass.simpleName}: ${it.message}",
                    )
                }
                .getOrNull() != null
        }

        /**
         * 预热行星表面材质：完整加载一次后立刻丢掉，只为把平台的着色器编译 / 管线缓存落地。
         *
         * ## 为什么必须预热（2026-12-10 真机连挂两次 ANR）
         *
         * `ShaderGraphMaterial.loadFromAssetBundle` 在真机上**首次**调用要 5 s 以上
         * （native `MaterialResource::load` 等渲染线程编译着色器图；两次 ANR 的主线程栈都停在这一行）。
         * 而第一次调用来自帧回调：`ensureSkyDisc` → `show` → `loadMaterial`
         * ⇒ 主线程被按住 5 s，`Input dispatching timed out`，随后平台渲染看门狗把整个 XR 运行时重启。
         *
         * 所以要在**没有帧压力、也没有输入可丢**的时刻（舱内装配期）把这一次编译做掉。
         *
         * ## 为什么放在后台线程
         *
         * 它是"主线程等渲染线程"，不是"必须主线程"。放后台线程时，即使它慢，也只是那一个线程在等，
         * 帧回调与输入派发照常。预热失败不影响正确性：真正的加载仍走原来那条路（只是还可能慢）。
         *
         * @param path bundle 内材质全路径
         * @return 预热耗时（毫秒）；`-1` = 资产包都拿不到，预热无从谈起
         */
        fun prewarm(path: String = MATERIAL_PATH): Long {
            if (cachedBundle == null && bundle() == null) {
                Log.w(TAG, "SURFACE-GPU: 材质预热跳过（资产包不可用）path=$path")
                return -1L
            }
            val bundle = bundle() ?: return -1L
            Log.i(TAG, "SURFACE-GPU: 材质预热开始 path=$path 线程=${Thread.currentThread().name}")
            val startedAtNanos = System.nanoTime()
            val loaded =
                runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, path) }
                    .onFailure {
                        Log.w(
                            TAG,
                            "SURFACE-GPU: 材质预热失败（$path）-> ${it.javaClass.simpleName}: ${it.message}",
                        )
                    }
                    .getOrNull()
            val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
            Log.i(
                TAG,
                "SURFACE-GPU: 材质预热${if (loaded != null) "完成" else "未成功"} 用时=${millis}ms " +
                    "path=$path 线程=${Thread.currentThread().name}",
            )
            return millis
        }

        /**
         * 预热状态：`0` 未开始，`1` 进行中，`2` 就绪。
         *
         * 让帧回调能问"现在建圆面会不会把主线程按住 5 s"，从而在本帧直接退回球面代理，
         * 而不是赌平台这次已经编译好。
         */
        private val warmState = java.util.concurrent.atomic.AtomicInteger(0)

        /**
         * 本次预热**开始**的时刻（`System.nanoTime`）；`0` = 还没开始。
         *
         * 只用于 [warmupRemainingSeconds] 的"已经等了多久"。与 [warmState] 同生命周期：
         * 只在 `IDLE -> RUNNING` 的 CAS 成功那一处写入。
         */
        @Volatile
        private var warmStartedAtNanos = 0L

        /**
         * 本进程最近一次**成功**预热的实测耗时（毫秒）；`0` = 还没量过。
         *
         * 有了它就比平台默认值准：同一台设备上第二份材质（或换 ROM 重开）的预估直接等于实测，
         * 不再依赖写死的数。实测来源是 [prewarm] 的返回值。
         */
        @Volatile
        private var measuredWarmMillis = 0L

        /** 1 秒的纳秒数（`System.nanoTime` 换算用；写成常量避免每帧一次 1e9 字面量）。 */
        private const val NANOS_PER_SECOND = 1_000_000_000.0

        /**
         * 模拟器上的预估冷编译时长（秒）。
         *
         * 依据：2026-12-10 模拟器实测 **492 ms**（`材质预热完成 用时=492ms`），取 1 s 留一倍余量。
         * 模拟器是 ANGLE 转译，编译量级与真机不同，所以两个平台各给一个默认值。
         */
        private const val EMULATOR_EXPECTED_WARM_SECONDS = 1.0

        /**
         * 真机上的预估冷编译时长（秒）。
         *
         * 依据：2026-12-10 真机实测 **152 557 ms**（BUG-0343 §12，`debug.spacetraveler.gpuwarm=1`），
         * 取 160 s 留 5% 余量。这个数会把减速拉到 `T_MAX=80 s` 附近 —— 即"能藏住"，但不承诺藏得住：
         * 冷编译压到 93 s 以内（O3/O4）之后，同一个公式会自然把 `T` 降到 10–20 s。
         */
        private const val DEVICE_EXPECTED_WARM_SECONDS = 160.0

        /**
         * 在**后台线程**做一次预热，且只做一次（多帧调用 / 多扇窗共用同一份材质）。
         *
         * 用单线程执行器而不是 `Dispatchers.IO`：预热是"一次性、不可取消"的原生调用，
         * 与协程调度器解耦更安全（协程取消不会打断原生加载，却会让状态位永远停在"进行中"）。
         *
         * @return `true` = 已经就绪（本帧可以放心建件）；`false` = 刚起 / 进行中
         */
        fun warmInBackground(path: String = MATERIAL_PATH): Boolean {
            if (warmState.get() == WARM_READY) return true
            // 对照实验口：`setprop debug.spacetraveler.shaderpath <bundle 内路径>` 可直接指定
            // 要编译哪一份材质图（用来分辨"平台编译不了这张图"与"后台线程不能调"）。
            val probePath = DeviceShaderWarmPolicy.probePath()
            val effectivePath = probePath ?: path
            // 真机**禁止**在场景运行期加载着色器图：实测（2026-12-10，PICO Space Pro）
            // 主线程调用 = `Input dispatching timed out` ANR；后台线程调用 = 渲染线程被冻住，
            // 约 30 s 后平台看门狗把 `com.pico.spatial.runtime` 与整个应用一起重启。
            // 两种都不可接受，所以真机上先退回 CPU / 球面代理，等有"安全加载时机"的方案再打开。
            // 模拟器不受这条限制（ANGLE 编译快，历史上一直走这条路）。
            if (!DeviceShaderWarmPolicy.isAllowed()) {
                if (warmState.get() != WARM_BLOCKED) {
                    warmState.set(WARM_BLOCKED)
                    Log.w(
                        TAG,
                        "SURFACE-GPU: 真机不预热着色器图（会冻住渲染线程 -> 运行时重启），" +
                            "本帧退回 CPU/球面代理 path=$effectivePath",
                    )
                }
                return false
            }
            if (warmState.compareAndSet(WARM_IDLE, WARM_RUNNING)) {
                warmStartedAtNanos = System.nanoTime()
                Log.i(TAG, "SURFACE-GPU: 材质预热开始 path=$effectivePath")
                Thread(
                    {
                        // `prewarm` 的返回值就是这一次的真实耗时：记下来给下一次预估用
                        // （第一次只能靠平台默认值，见 [DEVICE_EXPECTED_WARM_SECONDS]）。
                        val millis = runCatching { prewarm(effectivePath) }.getOrDefault(-1L)
                        if (millis > 0L) measuredWarmMillis = millis
                        warmState.set(WARM_READY)
                    },
                    "ST-T1-MaterialWarm",
                ).apply {
                    isDaemon = true
                    start()
                }
            }
            return warmState.get() == WARM_READY
        }

        /** 材质是否已预热就绪；帧回调据此决定能不能在**本帧**建圆面。 */
        fun isWarmReady(): Boolean = warmState.get() == WARM_READY

        /**
         * 预热**还要多久**（秒），给接近段减速用。
         *
         * `0` = 不用等：未开始 / 已就绪 / 被真机策略挡掉（[WARM_BLOCKED]）。
         * 后两种都返回 0 是**有意的**：真机默认策略下产品行为就是"不预热"，减速也必须同步不生效，
         * 否则玩家会被一段毫无收益的慢速接近拖住。
         *
         * ## 口径与误差
         *
         * 平台没有进度接口（见 [SurfaceWarmupApproachLaw.remainingSeconds] 的注释），
         * 这里按"预估总时长 − 已过"外推。预估优先用本进程上一次实测（[measuredWarmMillis]），
         * 没量过才用平台默认值。误差两个方向都安全。
         *
         * @return 剩余秒数（≥ 0）
         */
        fun warmupRemainingSeconds(): Double {
            val running = warmState.get()
            if (running != WARM_RUNNING && running != WARM_READY) return 0.0
            val startedAtNanos = warmStartedAtNanos
            if (startedAtNanos <= 0L) return 0.0
            val elapsedSeconds = (System.nanoTime() - startedAtNanos) / NANOS_PER_SECOND
            val real =
                if (running == WARM_RUNNING) {
                    SurfaceWarmupApproachLaw.remainingSeconds(
                        expectedTotalSeconds = expectedWarmSeconds(),
                        elapsedSeconds = elapsedSeconds,
                    )
                } else {
                    // 已就绪 = 不用等。走到下面只剩"演习"分支（调试口）会把它抬高。
                    0.0
                }
            // 对照实验口（见 `DeviceShaderWarmPolicy.warmHoldSeconds`）：模拟器上编译只要 0.5 s，
            // 真实的减速窗口观测不到。这个口把"剩余秒数"假装成一个足够长的窗口，
            // 让"接近段减速"这条链在模拟器上也能被看到。未设置时零成本、行为不变。
            val holdSeconds = DeviceShaderWarmPolicy.warmHoldSeconds() ?: return real
            val holdRemaining = (holdSeconds - elapsedSeconds).coerceAtLeast(0.0)
            return maxOf(real, holdRemaining)
        }

        /** 一份材质的**预估**冷编译时长（秒）：本进程实测优先，其次平台默认。 */
        private fun expectedWarmSeconds(): Double {
            val measured = measuredWarmMillis
            if (measured > 0L) return measured / 1_000.0
            return if (EmulatorRuntime.isEmulator()) {
                EMULATOR_EXPECTED_WARM_SECONDS
            } else {
                DEVICE_EXPECTED_WARM_SECONDS
            }
        }

        /** 预热状态位：未开始。 */
        private const val WARM_IDLE = 0

        /** 预热状态位：进行中。 */
        private const val WARM_RUNNING = 1

        /** 预热状态位：就绪。 */
        private const val WARM_READY = 2

        /** 预热状态位：被策略禁止（真机现状），不再重复尝试、也不再刷日志。 */
        private const val WARM_BLOCKED = 3
    }

/**
 * 「运行时能不能加载着色器图」的策略（`gpu-dual-path.mdc`：只在组合根做选择）。
 *
 * 实测依据（2026-12-10，真机 PICO Space Pro，见 `docs/bugs/BUG-0343`）：
 * - 主线程 `ShaderGraphMaterial.loadFromAssetBundle` 首次调用 5–6 s ⇒ `Input dispatching timed out`；
 * - 后台线程同一调用会让渲染线程停住，约 30 s 后平台看门狗把 `com.pico.spatial.runtime` 与
 *   应用进程一起重启。
 *
 * 所以真机默认关闭；可用系统属性 `debug.spacetraveler.gpuwarm=1` 临时打开做对照实验
 * （`adb shell setprop debug.spacetraveler.gpuwarm 1`）。模拟器不受限制。
 */
object DeviceShaderWarmPolicy {
    /** 是否允许在场景运行期加载着色器图材质。 */
    fun isAllowed(): Boolean {
        if (EmulatorRuntime.isEmulator()) return true
        if (probePath() != null) return true
        return readProperty("debug.spacetraveler.gpuwarm") == "1"
    }

    /**
     * 对照实验口：直接指定要编译哪一份材质图（`setprop debug.spacetraveler.shaderpath <路径>`）。
     *
     * 用途是把"平台编译不了这张图"与"后台线程不能调"两个变量分开：
     * 换成 `ProbeScene/Root/ProbePlane/ProbeMaterial`（常量色）还能通过 ⇒ 平台没问题、是这张图太重。
     *
     * @return 非空白路径时返回它；未设置返回 `null`（走产品路径）
     */
    fun probePath(): String? = readProperty("debug.spacetraveler.shaderpath").takeIf { it.isNotBlank() }

    /**
     * 对照实验口（**模拟器验收用**）：把"预热剩余时间"假装成至少这么多秒。
     *
     * `adb shell setprop debug.spacetraveler.warmhold 60`（0 / 未设置 = 关闭，重启即复位）。
     *
     * ## 为什么需要它
     *
     * 模拟器的材质预热实测只要 **492 ms**，真实的减速窗口一闪而过，"接近段减速"这条链在
     * 模拟器上根本观测不到；真机又要走一次 152 s 的冷编译才能看。这个口把剩余秒数按
     * "已过时长"递减地抬到一个指定窗口，于是：锁星 → 预热 → 减速 → 窗口到点后恢复正常速度，
     * 整条链在模拟器上一次跑完。**只改读数，不改编译行为**（`warmInBackground` 仍按真实状态跑）。
     *
     * @return 假装的剩余窗口（秒）；未设置 / 非法 / ≤0 时返回 `null`
     */
    fun warmHoldSeconds(): Double? =
        readProperty("debug.spacetraveler.warmhold")
            .toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 0.0 }

    /** 读 Android 系统属性（反射，避免依赖 @hide 的 `SystemProperties` 编译期符号）。 */
    private fun readProperty(key: String): String =
        runCatching {
            Class.forName("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
                .invoke(null, key, "") as? String ?: ""
        }.getOrDefault("")
}
}

/**
 * 这块着色器面的**载体形状**（ADR-0026）。
 *
 * 着色器本身对载体无感：它只吃「object 空间片元位置 + 一组 Stage 射线基」，
 * 所以矩形与圆面能共用同一份材质、同一套端口 —— 差别只在网格与摆位入口。
 */
enum class SurfaceCarrier {
    /** 窗面矩形（T2 曲壳带）：尺寸等于窗，位置等于窗面，射线基等于窗的三轴。 */
    WINDOW_QUAD,

    /** 天球圆面（T1/T0 外部观察视角）：半径等于天体剪影，法线永远指向眼睛。 */
    SKY_DISC,
}

/**
 * 两个向量的夹角余弦（都先归一化；任一侧退化时返回 `1` = "没变"）。
 *
 * 退化时返回 1 而不是 0：门控的语义是"要不要重写"，退化输入应当**不**触发重写，
 * 否则参数抖动会变成每帧 40+ 次跨进程写。
 */
private fun dotNormalized(a: Vector3, b: Vector3): Float {
    val lengthA = sqrt(a.x * a.x + a.y * a.y + a.z * a.z)
    val lengthB = sqrt(b.x * b.x + b.y * b.y + b.z * b.z)
    if (lengthA < MIN_NORMALIZED_LENGTH || lengthB < MIN_NORMALIZED_LENGTH) return 1f
    return (a.x * b.x + a.y * b.y + a.z * b.z) / (lengthA * lengthB)
}

/** 归一化除零下限（与 `MINIMUM_DIRECTION_LENGTH` 同一量级，单独命名是因为用途不同）。 */
private const val MIN_NORMALIZED_LENGTH = 1e-6f

/**
 * 诊断开关（BUG-0154 §10.7）：窗面实体是否挂进**共享宇宙世界**（舷窗 Portal 那棵树）。
 *
 * 存在的理由：同一轮实测里 `debug 26` 在宇宙世界下整窗恒 `(0.5, 0.5)` ⇒ `fragPos` 恒 (0,0)，
 * 而 2026-11-20 的 `debug 18`（同一份 Lite 材质、UV 由 object 空间 position 现造）能出
 * 逐像素棋盘。两者只要有一个变量不同就解释得通，"挂在哪棵树"正是最大嫌疑
 * （portal 世界根带大偏移，object 空间变换在 float32 里会整段塌成 0）。
 *
 * `false` = 只挂房间 content（诊断用）；改成 `true` 即回到产品形态。
 * 这不是长期开关：结论落进 BUG-0154 后应当删掉。
 */
private const val HOST_IN_UNIVERSE_WORLD = true

/**
 * 单位四边形（object 空间 ±0.5，+Z 朝外、uv 与 CPU 版同一顺序）。
 *
 * 与 CPU 版窗面四边形（`createSurfaceViewQuadMeshModel`）**几何完全一致**，
 * 只是包围盒换成对称的（见 [planetSurfaceQuadBoundingBox] 的注释）。
 *
 * ## 顶点色是白色（不是窗面坐标）
 *
 * `planetSurface.glsl` 要的 `fragPos`（每像素在窗面里的 ±0.5 坐标）由节点图里的
 * `ND_position_vector3 space="object"` 提供，**不需要顶点色**。
 * 2026-11-23 曾把它改成"顶点色编码窗面坐标"，那是基于一批**材质缓存没清**的读数
 * （BUG-0135：`MaterialCache` 键不含 GLSL / 节点图内容）；清缓存重打包后
 * `debug 26` 在 object 空间下就是正常的满窗斜坡（BUG-0154 §10.8），故这里恢复白色。
 * 不要再用顶点色做逐片元通道：`getGeometryColor()` 在本材质上恒返回 (0.5, 0.5, 1)。
 */
fun createPlanetSurfaceQuadMeshModel(): MeshModel {
    val half = 0.5f
    val corners = mutableListOf(
        Vector3(-half, -half, 0f),
        Vector3(half, -half, 0f),
        Vector3(half, half, 0f),
        Vector3(-half, half, 0f),
    )
    return MeshModel(
        positions = corners,
        triangleIndices = mutableListOf(0, 1, 2, 0, 2, 3),
        normals = MutableList(4) { Vector3(0f, 0f, 1f) },
        // 顶点色白色：材质只读 object 空间 position，不读顶点色（见函数注释）。
        colors = MutableList(4) { Color4.WHITE },
        uv0 = mutableListOf(
            Vector2(0f, 0f),
            Vector2(1f, 0f),
            Vector2(1f, 1f),
            Vector2(0f, 1f),
        ),
    )
}

/**
 * 单位四边形的包围盒（**关于实体原点对称** ±[PLANET_QUAD_BOUNDING_EXTENT]）。
 *
 * 必须对称：包围盒参与 `inputs:space = "object"` 的原点，写偏了会让 `fragPos`
 * 整体带偏移（BUG-0118 的根因，且**不报任何错**）。
 *
 * `BoundingBox(中心, 半尺寸)` 的第一个参数是**中心**，不是 min 角点：旧写法把
 * `(-extent,-extent,-extent)` 当中心传进来，盒实际落在 `(-2e..0)³`，与"对称"正相反
 * （见 KB C77 / BUG-0164）。所以这里必须写 `Vector3.ZERO`。
 */
fun planetSurfaceQuadBoundingBox(): BoundingBox =
    BoundingBox(
        Vector3.ZERO,
        Vector3(PLANET_QUAD_BOUNDING_EXTENT, PLANET_QUAD_BOUNDING_EXTENT, PLANET_QUAD_BOUNDING_EXTENT),
    )

/** 包围盒半尺寸：几何 ±0.5 再留 5%（只影响视锥剔除）。 */
private const val PLANET_QUAD_BOUNDING_EXTENT = 0.525f

/**
 * 单位**圆面**（三角扇形）：object 空间半径 0.5、`z = 0`、+Z 朝外（ADR-0026 Phase B）。
 *
 * ## 为什么必须是圆而不是矩形
 *
 * 材质是 `OPAQUE`，平台拿不到逐像素 alpha（KB 06 §4.0.4.2），所以"圆面之外的像素"
 * 不能靠丢弃、只能靠**网格边界**。矩形在"天体没铺满整块载体"时会把圆外的像素
 * 画成 `psSky`（一条假大气 / 假天空），把背后的星空糊掉 —— 这正是 T2 四边形
 * 不能用来画 T1 的外部视角的原因。
 *
 * ## 为什么 64 段
 *
 * 圆面边缘的直线段弦高误差 = `r·(1 − cos(π/64)) ≈ 0.12% r`。14° 半径 500 px 时
 * 约 0.6 px，小于一个像素；而 128 段要多一倍顶点（平台按顶点线性收钱，KB 06 §7.4.1）。
 *
 * ## 与着色器的兼容性
 *
 * 着色器用 `fragPos`（object 空间位置）构造射线：`normalize(center + x·2R·right + y·2R·up)`。
 * 这段只要求"片元在 `z = 0` 平面上"，与载体是矩形还是圆无关 —— 圆面内的每条射线
 * 都落在物理球面上（除边缘亚像素环），云、地形、临海大气全部照常工作。
 *
 * @param segments 圆周分段数（至少 8；小于 8 时按 8 处理）
 */
fun createPlanetDiscMeshModel(segments: Int = PLANET_DISC_SEGMENTS): MeshModel {
    val count = segments.coerceAtLeast(MINIMUM_DISC_SEGMENTS)
    val radius = 0.5f
    val positions = mutableListOf(Vector3(0f, 0f, 0f))
    val uv0 = mutableListOf(Vector2(0.5f, 0.5f))
    for (index in 0 until count) {
        // 从 +Y 起按顺时针展开：与 +Z 法线构成右手系（三角扇形顶点顺序不影响 culling = NONE，
        // 但保持右手序可以让"顺手打开背面剔除"时不会整块消失）。
        val angle = 2.0 * Math.PI * index / count
        val x = (radius * kotlin.math.cos(angle)).toFloat()
        val y = (radius * kotlin.math.sin(angle)).toFloat()
        positions += Vector3(x, y, 0f)
        uv0 += Vector2(x + 0.5f, y + 0.5f)
    }
    val indices = mutableListOf<Int>()
    for (index in 0 until count) {
        val current = index + 1
        val next = if (index + 1 == count) 1 else index + 2
        indices += 0
        indices += current
        indices += next
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = MutableList(positions.size) { Vector3(0f, 0f, 1f) },
        // 顶点色白色：与四边形同理，材质只读 object 空间 position。
        colors = MutableList(positions.size) { Color4.WHITE },
        uv0 = uv0,
    )
}

/**
 * 圆面网格的包围盒：**关于原点对称** ±[PLANET_QUAD_BOUNDING_EXTENT]。
 *
 * 与四边形同一条约束（中心必须是 `Vector3.ZERO`）：包围盒参与 `inputs:space = "object"`
 * 的原点，写偏了 `fragPos` 会整体带偏移且**不报任何错**（BUG-0118 / KB C77）。
 * 圆面在 `z` 方向是零厚度，但盒子仍取立方 —— 只影响视锥剔除，不影响画面对齐。
 */
fun planetDiscBoundingBox(): BoundingBox =
    BoundingBox(
        Vector3.ZERO,
        Vector3(PLANET_QUAD_BOUNDING_EXTENT, PLANET_QUAD_BOUNDING_EXTENT, PLANET_QUAD_BOUNDING_EXTENT),
    )

/** 圆面圆周分段数的默认值（弦高误差 ≈ 0.12% 半径，见 [createPlanetDiscMeshModel]）。 */
private const val PLANET_DISC_SEGMENTS = 64

/** 圆周分段数的下限：再少就是一个可见的多边形。 */
private const val MINIMUM_DISC_SEGMENTS = 8

/**
 * 逐分量相减。`Vector3` 是否绑定 `minus` 不确定，这里自己算。
 */
private fun subtract(a: Vector3, b: Vector3): Vector3 =
    Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

/** 色板一段 → 平台 `Vector3`（rgb 顺次填进 xyz）。 */
private fun PaletteColor.toVector3(): Vector3 =
    Vector3(red.toFloat(), green.toFloat(), blue.toFloat())

/**
 * 地貌槽 → 平台 `Vector3`（xyz = 强度 / 特征尺度米 / 密度）。
 *
 * 与 GLSL 形参逐分量对应；空槽写成 `(0, 0, 0)`，着色器靠 `strength01 <= 0` 立刻返回。
 */
private fun LandformSlot.toVector3(): Vector3 = Vector3(x, y, z)
