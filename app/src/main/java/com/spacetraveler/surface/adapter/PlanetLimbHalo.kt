package com.spacetraveler.surface.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.surface.gpu.PaletteColor
import kotlin.math.sqrt

/**
 * 行星圆面外圈的**临边大气光晕**（外部观察视角专用，ADR-0026 Phase B 的补充件）。
 *
 * ## 它补的是"圆面网格画不出来的那一圈"
 *
 * 圆面网格的边界**就是**天体剪影（`planetSurface.glsl` 在片元里求球交，命中即画地表，
 * 边缘靠网格边界收口）。临边大气（`psApplyLimbHaze`）只能画在剪影**以内**；
 * 剪影以外那一圈"大气比行星本体稍大一点"的发光，没有任何像素可以承载。
 * 外部观察视角下这一圈正是"这颗星有没有大气"的第一判据：缺了它，
 * 有大气的地球与真空水星在窗里都是"一颗硬边球"（2026-11-21 用户反馈"外部视角观感差"）。
 *
 * ## 为什么用贴图圆环 + 加法，而不是再写一份着色器
 *
 * `gpu-dual-path.mdc`：模拟器上的自定义着色器必须走 Editor → asset bundle 的构建回合，
 * 每改一次参数要重打一次包。而这一圈的形状**只有径向一维**（亮度只随到剪影的距离变化），
 * 完全可以预烘成一张 256² 的圆环位图：黑 = 不发光（`BlendingMode.ADD` 下黑色是恒等元，
 * 见 `HudMeshFactory` 的同一条依据），白 = 满强度。改观感只需改本文件的常量、不动 bundle。
 *
 * ## 与参考实现（`pre_dev_celestial_lab`）同构
 *
 * ```
 * closest = √(max(0, |p|² − (p·d)²))          ← 视线到球心的最近距离（以行星半径为 1）
 * t       = saturate((1.16 − closest) / 0.16)
 * glow    = t²(3 − 2t) × 0.55                 ← 平滑的"贴边最亮、向外衰减"
 * color  += hazeColor × glow
 * ```
 *
 * 这里把 `glow` 的径向分布烘进贴图的 RGB，把 `hazeColor × 0.55` 交给材质的基色 ——
 * 两者相乘就是同一条公式。半径比 1.16 与增益 0.55 是逐字照抄的常量，不是新调的观感。
 *
 * ## 已知取舍
 *
 * 光晕是**整圈均匀**的：它不知道太阳在哪一侧，所以夜面那一半也会亮一圈。
 * 参考实现同样不区分昼夜。要按昼夜收窄，得在片元里算（等于再要一份着色器），
 * 当前不值得；参数一档 `surface gpu halo off` 可以直接把它关掉对比。
 *
 * ## 线程与生命周期
 *
 * 全部方法只在主线程调用（要碰 ECS）。建件与贴图上传各一次，之后每帧只写 3 个变换量。
 * 显隐与圆面同一条纪律：**挪位置**，不用 `ModelComponent.isVisible`（KB 06 §4.0.4.1）。
 */
class PlanetLimbHalo(
    private var content: SpatialViewContent,
    /** 共享宇宙世界（舷窗 Portal 的那棵树）；`null` = 世界还没建，退回挂房间 content。 */
    private val universeWorld: () -> Entity?,
    /** 实体名（从实体列表里认出是哪颗天体的光晕）。 */
    private val entityName: String,
) {

    /** 只记录本件独占的资源。共享四边形和光晕贴图由舷窗世界释放。 */
    private var ownedMesh: MeshResource? = null

    /** 加法材质（白基色 × 圆环贴图；基色随大气色改写）。 */
    private var material: UnlitMaterial? = null

    /** 圆环贴图（白环 + 黑底；黑在加法下等于"没有"）。 */
    private var ownedTexture: TextureResource? = null

    /** 场景里的那一个实体。 */
    private var entity: Entity? = null

    /** 当前挂在哪个世界根下（`null` = 挂在房间 content 上）。 */
    private var hostedWorld: Entity? = null

    /** 圆面中心（Stage 坐标，米）；`null` = 还没摆过位。 */
    private var centerStageM: Vector3? = null

    /** 圆面三轴（Stage，单位）：与圆面实体同一套，保证两件严格共面同向。 */
    private var rightStage = Vector3(1f, 0f, 0f)
    private var upStage = Vector3(0f, 1f, 0f)
    private var normalStage = Vector3(0f, 0f, 1f)

    /** 圆面（= 行星剪影）的平面半径（米）；光晕外径 = 它 × [PLANET_HALO_RADIUS_RATIO]。 */
    private var flatRadiusM = 0f

    /** 是否应当可见（[setVisible] 的记录值；实际显隐是挪位置）。 */
    private var visible = false

    /** 当前基色（大气色 × 增益）；用于跳过重复写材质。 */
    private var tint = Color4(0f, 0f, 0f, 1f)

    /** 是否已经建好（网格 / 材质 / 实体三者都在）。 */
    val isBuilt: Boolean get() = entity != null

    /**
     * 建出实体（幂等：已建好时直接返回 `true`）。
     *
     * 贴图与材质都只建一次；失败时返回 `false` 并已自行清理 —— 光晕是**可有可无**的
     * 装饰件，调用方（[PlanetSurfaceShaderSurface]）不许因为它失败就放弃整颗行星。
     *
     * @return 是否可用
     */
    fun show(): Boolean = show(null)

    internal fun show(shared: SkyDiscGeometry?): Boolean {
        if (entity != null) return true
        val builtMesh = shared?.halo ?: runCatching {
            createHaloMesh(entityName).also { ownedMesh = it }
        }.onFailure {
            Log.w(TAG, "HALO: 四边形网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return false
        val builtTexture = shared?.ring ?: runCatching {
            val bitmap = buildHaloRingBitmap(PLANET_HALO_TEXTURE_PX, directional = true)
            try {
                TextureResource.create(bitmap).also { ownedTexture = it }
            } finally {
                bitmap.recycle()
            }
        }.onFailure {
            Log.w(TAG, "HALO: 圆环贴图建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: run {
            close()
            return false
        }

        val builtMaterial =
            runCatching {
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    // 基色与贴图相乘：贴图给径向分布，基色给大气色 × 增益。
                    setBaseColor(tint)
                    setBaseColorTexture(builtTexture)
                    // 加法层不能写深度（会挡住同方向的星空 / 轨道弧），但要测深度：
                    // 窗框比圆面更靠近眼睛时，光晕必须被窗框挡住（`setDepthTest(false)` 会糊到框上）。
                    setDepthWrite(false)
                    setDepthTest(true)
                    setCullingMode(MaterialCullingMode.NONE)
                    // 与 HUD 同一条依据（KB C56）：开了色调映射，"设色 → 屏幕色"不再是恒等，
                    // 大气色会被压掉一截，和圆面里那条临边大气对不上。
                    setApplyToneMapping(false)
                }
            }.onFailure {
                Log.w(TAG, "HALO: 加法材质建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        if (builtMaterial == null) {
            close()
            return false
        }
        material = builtMaterial

        val builtEntity =
            runCatching { ModelEntity(mesh = builtMesh, material = builtMaterial).apply { setName(entityName) } }
                .onFailure { Log.w(TAG, "HALO: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        if (builtEntity == null) {
            close()
            return false
        }
        entity = builtEntity
        val world = universeWorld()
        if (world != null) {
            world.addChild(builtEntity)
            hostedWorld = world
        } else {
            content.addEntity(builtEntity)
            hostedWorld = null
        }
        // 建好后先停到停放位：真正的位置由下一次 place() 给
        park()
        Log.i(TAG, "HALO: 临边光晕已建件 贴图=${PLANET_HALO_TEXTURE_PX}² 外径比=$PLANET_HALO_RADIUS_RATIO")
        return true
    }

    /**
     * 与圆面同步摆位（每帧调用；只写 3 个变换量与 1 个基色）。
     *
     * @param centerStageM 圆面中心（Stage 坐标，米）
     * @param rightStage 圆面右轴（Stage，单位）
     * @param upStage 圆面上轴（Stage，单位）
     * @param normalStage 圆面法线（Stage，单位，指向观察者）
     * @param flatRadiusM 圆面的平面半径（米）—— 光晕外径 = 它 × [PLANET_HALO_RADIUS_RATIO]
     * @param hazeColor 临边大气色（线性光，满白昼值；与圆面里 `psApplyLimbHaze` 同源）
     */
    fun place(
        centerStageM: Vector3,
        rightStage: Vector3,
        upStage: Vector3,
        normalStage: Vector3,
        flatRadiusM: Float,
        hazeColor: PaletteColor,
        strength: Float,
    ) {
        if (entity == null && !show()) return
        if (!(flatRadiusM > 0f)) return
        this.centerStageM = centerStageM
        this.rightStage = rightStage
        this.upStage = upStage
        this.normalStage = normalStage
        this.flatRadiusM = flatRadiusM
        val nextTint =
            Color4(
                (hazeColor.red * PLANET_HALO_GAIN * strength).toFloat(),
                (hazeColor.green * PLANET_HALO_GAIN * strength).toFloat(),
                (hazeColor.blue * PLANET_HALO_GAIN * strength).toFloat(),
                1f,
            )
        if (nextTint != tint) {
            tint = nextTint
            material?.let { current ->
                runCatching { current.setBaseColor(nextTint) }
                    .onFailure { Log.w(TAG, "HALO: 写基色失败 -> ${it.message}") }
            }
        }
        applyTransform()
    }

    /**
     * 显示 / 隐藏（挪位置，不切 `isVisible`）。
     *
     * @param visible `true` = 挪回摆位处；`false` = 挪到 [PLANET_HALO_PARKED_HEIGHT_M]
     */
    fun setVisible(visible: Boolean) {
        // 建件时已停放，place 每帧跟随圆面。显隐没有变化就不再重复提交同一个变换。
        if (this.visible == visible) return
        this.visible = visible
        if (!visible) park() else applyTransform()
    }

    /** 迁到**当前**的共享宇宙世界根下（幂等；世界重建后必须调）。 */
    fun ensureUniverseHosted() {
        val current = entity ?: return
        val world = universeWorld()
        if (world === hostedWorld) return
        val previous = hostedWorld
        if (previous != null) {
            runCatching { previous.removeChild(current) }
                .onFailure { Log.w(TAG, "HALO: 从旧宇宙世界摘除失败 -> ${it.message}") }
        } else {
            runCatching { content.removeEntity(current) }
                .onFailure { Log.w(TAG, "HALO: 从房间摘除失败 -> ${it.message}") }
        }
        if (world == null) {
            content.addEntity(current)
            hostedWorld = null
        } else {
            world.addChild(current)
            hostedWorld = world
        }
    }

    /**
     * 平台换了一个新的场景容器（`SpatialView` 的 content lambda 可能给新实例）。
     *
     * 与圆面同一条理由：实体只 `addEntity` 过一次，挂在**某一个** content 上，
     * 换了容器之后旧引用会让它在画面里消失。
     *
     * @param next 新的场景容器（与当前相同时直接返回）
     */
    fun rebindContent(next: SpatialViewContent) {
        if (content === next) return
        val current = entity
        if (current != null && hostedWorld == null) {
            runCatching { content.removeEntity(current) }
                .onFailure { Log.w(TAG, "HALO: 从旧容器摘除失败 -> ${it.message}") }
            runCatching { next.addEntity(current) }
                .onFailure { Log.w(TAG, "HALO: 挂到新容器失败 -> ${it.message}") }
        }
        content = next
    }

    /** 释放整件资源（幂等；先摘实体再关网格 / 材质 / 贴图，顺序不能反）。 */
    fun close() {
        entity?.let { current ->
            val world = hostedWorld
            if (world != null) {
                runCatching { world.removeChild(current) }
                    .onFailure { Log.w(TAG, "HALO: 从宇宙世界摘除实体失败 -> ${it.message}") }
            } else {
                runCatching { content.removeEntity(current) }
                    .onFailure { Log.w(TAG, "HALO: 摘除实体失败 -> ${it.message}") }
            }
        }
        entity = null
        hostedWorld = null
        ownedMesh?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "HALO: 释放网格失败 -> ${it.message}") }
        }
        ownedMesh = null
        material?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "HALO: 释放材质失败 -> ${it.message}") }
        }
        material = null
        ownedTexture?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "HALO: 释放贴图失败 -> ${it.message}") }
        }
        ownedTexture = null
        centerStageM = null
        visible = false
    }

    /** 把位姿写回实体（不可见时不动，免得把停放的件又挪回来）。 */
    private fun applyTransform() {
        if (!visible) return
        val current = entity ?: return
        val center = centerStageM ?: return
        if (!(flatRadiusM > 0f)) return
        val transform = current.components[TransformComponent::class.java] ?: return
        val outerRadiusM = flatRadiusM * PLANET_HALO_RADIUS_RATIO
        runCatching {
            // 沿法线朝眼睛挪 0.2% 视距的量级：两件严格共面时深度测试的胜者取决于
            // 浮点误差（会闪）。挪一点点既保证光晕永远压在前面，又小到看不出来
            // （0.2% 的角径变化在 14° 半角上 ≈ 0.03°，远小于一个像素）。
            val liftM = outerRadiusM * HALO_DEPTH_LIFT_RATIO
            transform.setPosition(
                Vector3(
                    center.x + normalStage.x * liftM,
                    center.y + normalStage.y * liftM,
                    center.z + normalStage.z * liftM,
                ),
            )
            transform.setScaleVector(Vector3(outerRadiusM * 2f, outerRadiusM * 2f, 1f))
            transform.setQuaternion(quatFromBasis(rightStage, upStage, normalStage))
        }.onFailure { Log.w(TAG, "HALO: 写变换失败 -> ${it.message}") }
    }

    /** 挪到视野外（与圆面同一套"停放"手法）。 */
    private fun park() {
        val current = entity ?: return
        current.components[TransformComponent::class.java]?.apply {
            val span = discSpan(false, flatRadiusM * PLANET_HALO_RADIUS_RATIO)
            setScaleVector(Vector3(span, span, 1f))
            setPosition(Vector3(0f, PLANET_HALO_PARKED_HEIGHT_M, 0f))
        }
    }

    private companion object {
        const val TAG = "SpaceTraveler"

        /** 沿法线朝眼睛抬起的比例（占外径），只为躲开共面深度竞争，见 [applyTransform]。 */
        const val HALO_DEPTH_LIFT_RATIO = 0.002f
    }
}

/**
 * 光晕外径 / 行星剪影半径（1.16）。
 *
 * 逐字照抄 `pre_dev_celestial_lab` 的 `HALO_RADIUS`：1.16 对应约 0.16R ≈ 1 000 km 的
 * 可见大气厚度（地球真实量级）。调大 = 一圈太空雾，调小 = 光晕贴成一圈硬边。
 *
 * **数值的唯一权威在 `LimbHaloGeometry.RADIUS_RATIO`**：T2 圆面外圈与 T3 体心光晕
 * （`TerrainLimbHaloLayer`）必须用同一个外扩量，否则换层时那一圈会缩一下。
 */
internal const val PLANET_HALO_RADIUS_RATIO = com.spacetraveler.surface.LimbHaloGeometry.RADIUS_RATIO

/**
 * 光晕亮度增益（0.55）：与 lab 的 `glow × atmosphere.strength × 0.55` 同一个数。
 *
 * 乘在满白昼的 `hazeColor` 上。这是**加法**，0.55 已经足够让剪影外缘明显亮起来；
 * 再大的话云顶与地表会被这一圈带得削顶（加法没有上限）。
 */
internal const val PLANET_HALO_GAIN = 0.55

/** 圆环贴图边长（像素）：径向只有一维，256² 在 1776 px 窗宽下采样依然平滑。 */
internal const val PLANET_HALO_TEXTURE_PX = 256

/** 四边形网格包围盒的半边长（object 空间）：单位四边形 ±0.5，实际尺寸靠缩放。 */
private const val PLANET_HALO_QUAD_BOUNDING_EXTENT = 0.5f

internal fun createHaloMesh(name: String): MeshResource =
    MeshResource.createWithMeshModel(
        createHaloQuadMeshModel(),
        BoundingBox(Vector3.ZERO, Vector3(PLANET_HALO_QUAD_BOUNDING_EXTENT, PLANET_HALO_QUAD_BOUNDING_EXTENT, 0.01f)),
        name,
    )

/** 停放高度（米，Stage 坐标 Y）：与圆面的停放高度同为 −50 m。 */
private const val PLANET_HALO_PARKED_HEIGHT_M = -50f

/**
 * 剪影内侧的羽化宽度（占行星半径）：把贴图的"0 → 满强度"阶跃摊在剪影内侧 1%。
 *
 * 阶跃正好落在行星边界上时，抗锯齿会在那一圈留下 1 px 的硬边；
 * 往内侧摊 1% 就看不出来了（内侧本来就被行星自己的临边大气照亮）。
 */
private const val PLANET_HALO_INNER_FEATHER = 0.01f

/**
 * 单位四边形（object 空间 ±0.5、`z = 0`、uv0 铺满 0–1、+Z 朝外）。
 *
 * 与圆面网格同一条包围盒纪律（BUG-0164 / BUG-0118）：几何对称在原点、
 * 包围盒中心必须是 [Vector3.ZERO]，否则 `inputs:space = "object"` 的原点会整体偏移。
 */
fun createHaloQuadMeshModel(): MeshModel =
    MeshModel(
        positions = listOf(
            Vector3(-0.5f, -0.5f, 0f),
            Vector3(0.5f, -0.5f, 0f),
            Vector3(0.5f, 0.5f, 0f),
            Vector3(-0.5f, 0.5f, 0f),
        ),
        triangleIndices = listOf(0, 1, 2, 0, 2, 3),
        normals = List(4) { Vector3(0f, 0f, 1f) },
        colors = List(4) { Color4(1f, 1f, 1f, 1f) },
        uv0 = listOf(Vector2(0f, 0f), Vector2(1f, 0f), Vector2(1f, 1f), Vector2(0f, 1f)),
    )

/**
 * 光晕的径向亮度（0–1），**纯函数**，JVM 可直接测。
 *
 * @param radiusInDiscRadii 到行星中心距离 / 行星半径（剪影边缘 = 1.0）
 * @return 0 = 不发光；1 = 满强度（贴边处）
 */
fun limbHaloGlow(radiusInDiscRadii: Double): Double {
    if (!radiusInDiscRadii.isFinite()) return 0.0
    if (radiusInDiscRadii >= PLANET_HALO_RADIUS_RATIO) return 0.0
    if (radiusInDiscRadii <= 0.0) return 0.0
    // 剪影内的羽化：r ∈ [1−feather, 1] 由 0 升到满强度；r < 1−feather 一律 0。
    val feather = PLANET_HALO_INNER_FEATHER.toDouble()
    if (radiusInDiscRadii < 1.0 - feather) return 0.0
    val innerRamp = ((radiusInDiscRadii - (1.0 - feather)) / feather).coerceIn(0.0, 1.0)
    if (radiusInDiscRadii < 1.0) return innerRamp
    val t = ((PLANET_HALO_RADIUS_RATIO - radiusInDiscRadii) / (PLANET_HALO_RADIUS_RATIO - 1.0))
        .coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

/**
 * 把 [limbHaloGlow] 烘成一张方图（白环 + 黑底，alpha 恒 255）。
 *
 * ## 为什么 alpha 恒 255
 *
 * `TextureResource.create` 对"几乎全透明"的位图会报 `INVALID_CONTENT`（HUD 面板踩过）。
 * 加法混合只看 RGB（黑 = 加 0），所以这里用**黑底 + 不透明 alpha** 表达"不发光"，
 * 完全不依赖 alpha 通道。
 *
 * @param sizePx 边长（像素；取偶数，中心落在四个像素交界，环不会偏向一侧）
 * @return 新位图（调用方负责 `recycle()`）
 */
fun buildHaloRingBitmap(sizePx: Int, directional: Boolean = false): Bitmap {
    val size = sizePx.coerceAtLeast(8)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        // 像素中心归一化到 [-1, 1]（半张图 = 1 个"外径"，见 [PLANET_HALO_RADIUS_RATIO]）
        val v = ((y + 0.5f) / size) * 2f - 1f
        for (x in 0 until size) {
            val u = ((x + 0.5f) / size) * 2f - 1f
            val radiusInDiscRadii = sqrt((u * u + v * v).toDouble()) * PLANET_HALO_RADIUS_RATIO
            // 圆面的 +X 对准恒星投影。窄化外沿，背光侧保留微弱的多次散射。
            val glow = limbHaloGlow(radiusInDiscRadii)
            val mask = if (directional) {
                glow * glow * (0.12 + 0.88 * (0.5 + 0.5 * u * PLANET_HALO_RADIUS_RATIO).coerceIn(0.0, 1.0))
            } else glow
            val level = (mask * 255.0).toInt().coerceIn(0, 255)
            pixels[y * size + x] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
