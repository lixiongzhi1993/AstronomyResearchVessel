package com.spacetraveler.surface.adapter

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
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.surface.gpu.PaletteColor
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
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
 * ## 为什么是**顶点色几何**，不是贴图圆环（2026-12-06 改，BUG-0277）
 *
 * 第一版是"4 顶点四边形 + 一张 256² 圆环贴图，加法混合"。它在模拟器上**一个像素都不画**：
 * 平台对这类 `UnlitMaterial` 绑了基色贴图之后整批不画该实体 —— 与 BUG-0216（T3 太阳盘）
 * 和 `CloudPuffMesh` 那张"绑贴图 4 种组合全 0.0x"的 A/B 表同一个根因。
 * 光晕是加法层，不画 = 整圈消失，而日志只说"已建件"，所以这个缺陷藏了半个月。
 *
 * 修法照 `SunDiskMesh` 的路走：径向亮度曲线烘进**顶点色**，永久不用贴图。
 * 形状仍然只有径向一维（[limbHaloGlow]），所以顶点数只需"环数 × 扇区数"：
 * [HALO_RING_SHARES] × [HALO_SECTOR_COUNT]，两层各约一千个顶点、一次 draw call。
 *
 * ## 昼夜：两层刚性图案，按太阳投影做两个权重
 *
 * 剪影上某点的法线 `n` 与视线垂直，它接到的太阳光只取决于 `n·sun`
 * （`sun` = 指向主星的三维单位方向）。把 `sun` 投影到圆面平面得到 `(u, v)`、
 * 记为长度 `p = |(u,v)|`、方位角 `θ = atan2(v, u)`，则环上方位 `φ` 处的
 * `n·sun = p·cos(φ − θ)`。
 *
 * 顶点色一旦烘好就改不了（改顶点色要重建网格，而 `createWithMeshModel` 是百毫秒级），
 * 所以这里用**两层刚性图案的线性组合**逼近这条曲线：
 *
 * | 层 | 顶点色 | 实体旋转 | 基色权重 |
 * | --- | --- | --- | --- |
 * | 均匀层 | `limbHaloGlow(r)` | 不需要（环旋转不变） | `a = fade(−p)` |
 * | 方向层 | `limbHaloGlow(r) × fade(cos φ)` | 绕法线转到 `θ`（每帧一次四元数） | `b = fade(p) − fade(−p)` |
 *
 * 两端的解是**精确**的：满相位（`p = 0`）时 `a = fade(0) = 0.648`、`b = 0`，整圈同亮；
 * 弦相位（`p = 1`）时 `a = 0`、`b = 1`，昼侧亮、夜侧灭。中间相位只是把过渡带拉直，
 * 误差集中在两侧 45° 附近，肉眼看不出来（不追求逐像素精确 —— 那是着色器的事，
 * 见 `gpu-dual-path.mdc`：模拟器版优先网格 + 顶点色）。
 *
 * 仍然不做的：临边大气在晨昏线附近的**暖色**（`psApplyLimbHaze` 里那一套橙红）。
 * 那需要逐像素上色，而顶点色只能给"这一圈加多少光"，基色是被整层乘上去的单一色。
 *
 * 参数一档 `surface gpu halo off` 可以直接把它关掉对比。
 *
 * ## 线程与生命周期
 *
 * 全部方法只在主线程调用（要碰 ECS）。建件各一次（两层各一个网格），之后每帧只写
 * 6 个变换量 + 2 个基色。显隐与圆面同一条纪律：**挪位置**，不用 `ModelComponent.isVisible`
 * （KB 06 §4.0.4.1）。
 */
class PlanetLimbHalo(
    private var content: SpatialViewContent,
    /** 共享宇宙世界（舷窗 Portal 的那棵树）；`null` = 世界还没建，退回挂房间 content。 */
    private val universeWorld: () -> Entity?,
    /** 实体名根（两层各加一个后缀，从实体列表里认得出是哪颗天体的光晕）。 */
    private val entityName: String,
) {

    /**
     * 一层圆环：网格 + 材质 + 实体。
     *
     * 两层的关系见类头「昼夜」表：均匀层负责"满相位整圈还亮着"，方向层负责"弦相位昼夜分界"。
     * 它们的顶点色在**建件时**就烘死了，运行期只改基色与旋转 —— 这是本类不做重建的全部原因。
     */
    private inner class Layer(
        /** 实体名后缀（`-Halo` / `-HaloSun`）。 */
        val nameSuffix: String,
        /** `true` = 方向层（顶点色已经乘了 `fade(cos φ)`）；`false` = 均匀层。 */
        val directional: Boolean,
    ) {
        /** 圆环网格（object 空间半径 0.5，靠实体缩放定尺寸）。 */
        var mesh: MeshResource? = null

        /** 加法材质（白基色 × 顶点色；基色随大气色与昼夜权重改写）。 */
        var material: UnlitMaterial? = null

        /** 场景里的那一个实体。 */
        var entity: Entity? = null

        /** 当前挂在哪个世界根下（`null` = 挂在房间 content 上）。 */
        var hostedWorld: Entity? = null

        /** 已经写进材质的基色亮度（`-1` = 还没写过；用于跳过重复写材质）。 */
        var appliedLevel: Float = -1f

        /** 顶点数（建件日志用）。 */
        var vertexCount: Int = 0

        /** 是否已经建好（网格 / 材质 / 实体三者都在）。 */
        val built: Boolean get() = entity != null
    }

    /** 均匀层：满相位与"不知道太阳在哪"时的兜底图案。 */
    private val uniformLayer = Layer(nameSuffix = "", directional = false)

    /** 方向层：顶点色带昼夜分界，绕法线转到太阳投影方位。 */
    private val directionalLayer = Layer(nameSuffix = "-Sun", directional = true)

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

    /** 当前基色（大气色 × 增益，未乘昼夜权重）；用于跳过重复写材质。 */
    private var tint = Color4(0f, 0f, 0f, 1f)

    /** 太阳投影在圆面平面上的方位角（弧度，从 [rightStage] 转向 [upStage]）。 */
    private var sunAzimuthRad = 0f

    /** 是否已经知道太阳方位（`false` = 只有均匀层、按满相位画）。 */
    private var sunKnown = false

    /** 诊断日志计数（临时）。 */
    private var diagCount = 0

    /** 是否已经建好（两层至少均匀层在）。 */
    val isBuilt: Boolean get() = uniformLayer.built

    /**
     * 建出两层实体（幂等：已建好时直接返回 `true`）。
     *
     * 网格与材质都只建一次；失败时返回 `false` 并已自行清理 —— 光晕是**可有可无**的
     * 装饰件，调用方（[PlanetSurfaceShaderSurface]）不许因为它失败就放弃整颗行星。
     * 方向层建不出来时**不**判整体失败：退化成一圈均匀光（旧形态），并留一行日志。
     *
     * @return 是否可用
     */
    fun show(): Boolean {
        if (uniformLayer.built) return true
        if (!showLayer(uniformLayer)) {
            close()
            return false
        }
        if (!showLayer(directionalLayer)) {
            Log.w(TAG, "HALO: 方向层建件失败，退回整圈均匀光（夜侧不会收暗）")
        }
        // 建好后先停到停放位：真正的位置由下一次 place() 给
        park()
        return true
    }

    /**
     * 建一层（网格 + 加法材质 + 实体，挂到宇宙世界或房间 content）。
     *
     * @param layer 要建的层
     * @return 是否建好
     */
    private fun showLayer(layer: Layer): Boolean {
        if (layer.built) return true
        val startedAtNanos = System.nanoTime()
        val model = createHaloRingMeshModel(directional = layer.directional)
        val builtMesh =
            runCatching {
                MeshResource.createWithMeshModel(
                    model,
                    BoundingBox(
                        Vector3.ZERO,
                        Vector3(HALO_MESH_RADIUS, HALO_MESH_RADIUS, HALO_DEPTH_EPSILON_M),
                    ),
                    "$entityName${layer.nameSuffix}Mesh",
                )
            }.onFailure {
                Log.w(TAG, "HALO: 圆环网格建件失败（${layer.nameSuffix}）-> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull() ?: return false
        layer.mesh = builtMesh
        layer.vertexCount = model.positions.size

        val builtMaterial =
            runCatching {
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    // 加法层：黑色是恒等元（HUD 同一条依据）。建件时先给黑，
                    // 第一次 place() 才写真正的大气色 —— 免得第一帧闪一下满白。
                    setBaseColor(Color4(0f, 0f, 0f, 1f))
                    // 加法层不写深度（会挡住同方向的星空 / 轨道弧），也不做深度测试：
                    // 这一层活在**宇宙世界**（舷窗 Portal 那棵树）里，与房间不是同一个深度缓冲，
                    // 拿它去和窗框比深度只会把整圈判死（2026-12-06 实测：开着深度测试时
                    // 顶点色几何也一个像素都不画）。天空元素一律让圆面 / 星空的绘制顺序决定叠放。
                    setDepthWrite(false)
                    setDepthTest(false)
                    setCullingMode(MaterialCullingMode.NONE)
                    // 与 HUD 同一条依据（KB C56）：开了色调映射，"设色 → 屏幕色"不再是恒等，
                    // 大气色会被压掉一截，和圆面里那条临边大气对不上。
                    setApplyToneMapping(false)
                }
            }.onFailure {
                Log.w(TAG, "HALO: 加法材质建件失败（${layer.nameSuffix}）-> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        if (builtMaterial == null) {
            runCatching { builtMesh.close() }
            layer.mesh = null
            return false
        }
        layer.material = builtMaterial

        val builtEntity =
            runCatching {
                ModelEntity(mesh = builtMesh, material = builtMaterial)
                    .apply { setName("$entityName${layer.nameSuffix}") }
            }.onFailure {
                Log.w(TAG, "HALO: 实体创建失败（${layer.nameSuffix}）-> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        if (builtEntity == null) {
            runCatching { builtMaterial.close() }
            runCatching { builtMesh.close() }
            layer.material = null
            layer.mesh = null
            return false
        }
        layer.entity = builtEntity
        val modelComponent = builtEntity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]
        Log.i(
            TAG,
            "HALO-DIAG: 实体默认可见=${modelComponent?.isVisible} 网格顶点=${layer.vertexCount}",
        )
        if (modelComponent != null && !modelComponent.isVisible) modelComponent.isVisible = true
        val world = universeWorld()
        if (world != null) {
            world.addChild(builtEntity)
            layer.hostedWorld = world
        } else {
            content.addEntity(builtEntity)
            layer.hostedWorld = null
        }
        val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
        Log.i(
            TAG,
            "HALO: 圆环层已建件 名=$entityName${layer.nameSuffix} 顶点=${layer.vertexCount}" +
                " 方向层=${layer.directional} 耗时=${millis} ms",
        )
        return true
    }

    /**
     * 与圆面同步摆位（每帧调用；只写变换量与基色）。
     *
     * @param centerStageM 圆面中心（Stage 坐标，米）
     * @param rightStage 圆面右轴（Stage，单位）
     * @param upStage 圆面上轴（Stage，单位）
     * @param normalStage 圆面法线（Stage，单位，指向观察者）
     * @param flatRadiusM 圆面的平面半径（米）—— 光晕外径 = 它 × [PLANET_HALO_RADIUS_RATIO]
     * @param hazeColor 临边大气色（线性光，满白昼值；与圆面里 `psApplyLimbHaze` 同源）
     * @param sunStage 指向主星的三维单位方向（Stage 坐标）；`null` = 不知道太阳在哪，
     *   按满相位画整圈（旧形态）。给了它才会把夜侧那半圈收掉，见 [haloDayNightWeights]。
     */
    fun place(
        centerStageM: Vector3,
        rightStage: Vector3,
        upStage: Vector3,
        normalStage: Vector3,
        flatRadiusM: Float,
        hazeColor: PaletteColor,
        sunStage: Vector3? = null,
    ) {
        if (!isBuilt && !show()) return
        if (!(flatRadiusM > 0f)) return
        this.centerStageM = centerStageM
        this.rightStage = rightStage
        this.upStage = upStage
        this.normalStage = normalStage
        this.flatRadiusM = flatRadiusM
        tint =
            Color4(
                (hazeColor.red * PLANET_HALO_GAIN).toFloat(),
                (hazeColor.green * PLANET_HALO_GAIN).toFloat(),
                (hazeColor.blue * PLANET_HALO_GAIN).toFloat(),
                1f,
            )
        val weights =
            if (sunStage == null) {
                sunKnown = false
                NO_SUN_WEIGHTS
            } else {
                updateSunDirection(sunStage)
            }
        writeLayerLevel(uniformLayer, weights.uniform.toFloat())
        writeLayerLevel(directionalLayer, weights.directional.toFloat())
        applyTransform()
    }

    /**
     * 把太阳投影换成"方位角 + 投影长度"，返回两层权重。
     *
     * 投影用的是圆面自己的 `right/up` 两轴 —— 与方向层顶点色的 `cos φ` 一一对应，
     * 所以昼夜分界正好落在当前画面的晨昏线上，不需要再传朝向。
     *
     * @param sunStage 指向主星的三维单位方向（Stage）
     * @return 两层亮度权重
     */
    private fun updateSunDirection(sunStage: Vector3): HaloWeights {
        val sunU = unitDot(sunStage, rightStage)
        val sunV = unitDot(sunStage, upStage)
        if (!sunU.isFinite() || !sunV.isFinite()) {
            sunKnown = false
            return NO_SUN_WEIGHTS
        }
        val projected = hypot(sunU.toDouble(), sunV.toDouble())
        // 投影退化（太阳几乎正对/背对观察者）时方位角没有意义：保持上一次的旋转，
        // 权重会自然把方向层压到 0（见 [haloDayNightWeights]），看不出跳变。
        if (projected > HALO_SUN_AZIMUTH_EPSILON) {
            sunAzimuthRad = atan2(sunV.toDouble(), sunU.toDouble()).toFloat()
        }
        sunKnown = true
        return haloDayNightWeights(projected)
    }

    /**
     * 写一层基色（大气色 × 增益 × 昼夜权重）。
     *
     * 权重为 0 时仍然要写：否则方向层会停在上一次的基色上（夜侧挂一圈亮边，
     * 正是这次要修掉的形态）。
     *
     * @param layer 目标层
     * @param level 该层亮度（0…1）
     */
    private fun writeLayerLevel(layer: Layer, level: Float) {
        val material = layer.material ?: return
        if (!level.isFinite()) return
        val clamped = level.coerceIn(0f, 1f)
        if (abs(clamped - layer.appliedLevel) < HALO_LEVEL_EPSILON) return
        layer.appliedLevel = clamped
        val color = Color4(tint.red * clamped, tint.green * clamped, tint.blue * clamped, 1f)
        runCatching { material.setBaseColor(color) }
            .onFailure { Log.w(TAG, "HALO: 写基色失败（${layer.nameSuffix}）-> ${it.message}") }
    }

    /**
     * 显示 / 隐藏（挪位置 + 缩尺寸，不切 `isVisible`）。
     *
     * 光晕是 `1.16 × 2R` 宽的环形面（贴地时与圆面同量级：数十公里），所以藏起来
     * 必须和圆面走同一套口径（[DiscParking]）：只挪位置的话这块环面仍会横穿视锥，
     * 在贴地时留下一条笔直的亮边（BUG-0251 第 2 次复现的同类形态）。
     *
     * @param visible `true` = 挪回摆位处并恢复尺寸；`false` = 挪到停放位且缩到毫米级
     */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        if (!visible) park() else applyTransform()
    }

    /** 迁到**当前**的共享宇宙世界根下（幂等；世界重建后必须调）。 */
    fun ensureUniverseHosted() {
        val world = universeWorld()
        migrateLayer(uniformLayer, world)
        migrateLayer(directionalLayer, world)
    }

    /**
     * 把一层迁到指定的世界根下（与圆面同一套摘挂顺序）。
     *
     * @param layer 目标层
     * @param world 目标世界根（`null` = 退回房间 content）
     */
    private fun migrateLayer(layer: Layer, world: Entity?) {
        val current = layer.entity ?: return
        if (world === layer.hostedWorld) return
        val previous = layer.hostedWorld
        if (previous != null) {
            runCatching { previous.removeChild(current) }
                .onFailure { Log.w(TAG, "HALO: 从旧宇宙世界摘除失败（${layer.nameSuffix}）-> ${it.message}") }
        } else {
            runCatching { content.removeEntity(current) }
                .onFailure { Log.w(TAG, "HALO: 从房间摘除失败（${layer.nameSuffix}）-> ${it.message}") }
        }
        if (world == null) {
            content.addEntity(current)
            layer.hostedWorld = null
        } else {
            world.addChild(current)
            layer.hostedWorld = world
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
        rebindLayer(uniformLayer, next)
        rebindLayer(directionalLayer, next)
        content = next
    }

    /**
     * 把一层从旧容器摘到新容器（挂在世界根下时不动实体：世界根没换）。
     *
     * @param layer 目标层
     * @param next 新的场景容器
     */
    private fun rebindLayer(layer: Layer, next: SpatialViewContent) {
        val current = layer.entity ?: return
        if (layer.hostedWorld != null) return
        runCatching { content.removeEntity(current) }
            .onFailure { Log.w(TAG, "HALO: 从旧容器摘除失败（${layer.nameSuffix}）-> ${it.message}") }
        runCatching { next.addEntity(current) }
            .onFailure { Log.w(TAG, "HALO: 挂到新容器失败（${layer.nameSuffix}）-> ${it.message}") }
    }

    /** 释放整件资源（幂等；先摘实体再关网格 / 材质）。 */
    fun close() {
        closeLayer(uniformLayer)
        closeLayer(directionalLayer)
        centerStageM = null
        visible = false
        sunKnown = false
        sunAzimuthRad = 0f
        tint = Color4(0f, 0f, 0f, 1f)
    }

    /**
     * 释放一层（先摘实体再关网格 / 材质，顺序不能反）。
     *
     * @param layer 目标层
     */
    private fun closeLayer(layer: Layer) {
        layer.entity?.let { current ->
            val world = layer.hostedWorld
            if (world != null) {
                runCatching { world.removeChild(current) }
                    .onFailure { Log.w(TAG, "HALO: 从宇宙世界摘除实体失败（${layer.nameSuffix}）-> ${it.message}") }
            } else {
                runCatching { content.removeEntity(current) }
                    .onFailure { Log.w(TAG, "HALO: 摘除实体失败（${layer.nameSuffix}）-> ${it.message}") }
            }
        }
        layer.entity = null
        layer.hostedWorld = null
        layer.mesh?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "HALO: 释放网格失败（${layer.nameSuffix}）-> ${it.message}") }
        }
        layer.mesh = null
        layer.material?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "HALO: 释放材质失败（${layer.nameSuffix}）-> ${it.message}") }
        }
        layer.material = null
        layer.appliedLevel = -1f
        layer.vertexCount = 0
    }

    /** 把位姿写回两层实体（不可见时不动，免得把停放的件又挪回来）。 */
    private fun applyTransform() {
        if (!visible) return
        val center = centerStageM ?: return
        if (!(flatRadiusM > 0f)) return
        val outerRadiusM = flatRadiusM * PLANET_HALO_RADIUS_RATIO
        if (diagCount < 3) {
            diagCount += 1
            Log.i(
                TAG,
                "HALO-DIAG: 摆位 中心=${center.x},${center.y},${center.z} 外径=${outerRadiusM}" +
                    " 均匀层实体=${uniformLayer.entity != null} 方向层实体=${directionalLayer.entity != null}" +
                    " 基色=${tint.red},${tint.green},${tint.blue} 太阳已知=$sunKnown 方位=$sunAzimuthRad",
            )
        }
        // 沿法线朝眼睛挪 0.2% 视距的量级：两件严格共面时深度测试的胜者取决于
        // 浮点误差（会闪）。挪一点点既保证光晕永远压在前面，又小到看不出来
        // （0.2% 的角径变化在 14° 半角上 ≈ 0.03°，远小于一个像素）。
        val liftM = outerRadiusM * HALO_DEPTH_LIFT_RATIO
        val liftedCenter =
            Vector3(
                center.x + normalStage.x * liftM,
                center.y + normalStage.y * liftM,
                center.z + normalStage.z * liftM,
            )
        applyLayerTransform(uniformLayer, liftedCenter, outerRadiusM, sunAzimuthRad, rotated = false)
        applyLayerTransform(directionalLayer, liftedCenter, outerRadiusM, sunAzimuthRad, rotated = true)
    }

    /**
     * 写一层的变换（位置 / 缩放 / 朝向）。
     *
     * @param layer 目标层
     * @param centerStageM 实体中心（Stage，米）
     * @param outerRadiusM 光晕外径（米）
     * @param azimuthRad 方向层的图案要转到的方位角（弧度，绕法线）
     * @param rotated `true` = 绕法线转到 [azimuthRad]；`false` = 与圆面同向（环旋转不变，转不转一样）
     */
    private fun applyLayerTransform(
        layer: Layer,
        centerStageM: Vector3,
        outerRadiusM: Float,
        azimuthRad: Float,
        rotated: Boolean,
    ) {
        val current = layer.entity ?: return
        val transform = current.components[TransformComponent::class.java] ?: return
        val (right, up) =
            if (rotated && sunKnown) {
                val cosA = cos(azimuthRad)
                val sinA = sin(azimuthRad)
                val rotatedRight =
                    Vector3(
                        rightStage.x * cosA + upStage.x * sinA,
                        rightStage.y * cosA + upStage.y * sinA,
                        rightStage.z * cosA + upStage.z * sinA,
                    )
                val rotatedUp =
                    Vector3(
                        upStage.x * cosA - rightStage.x * sinA,
                        upStage.y * cosA - rightStage.y * sinA,
                        upStage.z * cosA - rightStage.z * sinA,
                    )
                rotatedRight to rotatedUp
            } else {
                rightStage to upStage
            }
        runCatching {
            transform.setPosition(centerStageM)
            // 网格半径是 [HALO_MESH_RADIUS]，所以缩放 = 外径 / 该半径
            val scale = outerRadiusM / HALO_MESH_RADIUS
            transform.setScaleVector(Vector3(scale, scale, 1f))
            transform.setQuaternion(quatFromBasis(right, up, normalStage))
        }.onFailure { Log.w(TAG, "HALO: 写变换失败（${layer.nameSuffix}）-> ${it.message}") }
    }

    /** 挪到视野外（与圆面同一套"停放"手法：位置挪出去 + 尺寸缩到亚像素）。 */
    private fun park() {
        val parked = DiscParking.scaleFor(false, 0f)
        parkLayer(uniformLayer, parked)
        parkLayer(directionalLayer, parked)
    }

    /**
     * 停放一层。
     *
     * @param layer 目标层
     * @param parkedScale 停放尺寸（见 [DiscParking]）
     */
    private fun parkLayer(layer: Layer, parkedScale: Float) {
        val current = layer.entity ?: return
        val transform = current.components[TransformComponent::class.java] ?: return
        runCatching {
            transform.setPosition(Vector3(0f, DiscParking.centerYFor(false, 0f), 0f))
            transform.setScaleVector(Vector3(parkedScale, parkedScale, 1f))
        }.onFailure { Log.w(TAG, "HALO: 停放失败（${layer.nameSuffix}）-> ${it.message}") }
    }

    private companion object {
        const val TAG = "SpaceTraveler"

        /** 层基色去抖：亮度差小于它就不写材质（每帧写 2 次也会排队）。 */
        const val HALO_LEVEL_EPSILON = 0.004f

        /** 沿法线朝眼睛抬起的比例（占外径），只为躲开共面深度竞争，见 [applyTransform]。 */
        const val HALO_DEPTH_LIFT_RATIO = 0.002f

        /** 太阳投影短于它时方位角没有意义（≈0.6°），保持上一次旋转。 */
        const val HALO_SUN_AZIMUTH_EPSILON = 0.01

        /** 不知道太阳在哪时的权重：整圈均匀满强度（= 2026-12-06 之前的形态）。 */
        val NO_SUN_WEIGHTS = HaloWeights(uniform = 1.0, directional = 0.0)
    }
}

/**
 * 光晕外径 / 行星剪影半径（1.16）。
 *
 * 逐字照抄 `pre_dev_celestial_lab` 的 `HALO_RADIUS`：1.16 对应约 0.16R ≈ 1 000 km 的
 * 可见大气厚度（地球真实量级）。调大 = 一圈太空雾，调小 = 光晕贴成一圈硬边。
 */
internal const val PLANET_HALO_RADIUS_RATIO = 1.16f

/**
 * 光晕亮度增益（0.55）：与 lab 的 `glow × atmosphere.strength × 0.55` 同一个数。
 *
 * 乘在满白昼的 `hazeColor` 上。这是**加法**，0.55 已经足够让剪影外缘明显亮起来；
 * 再大的话云顶与地表会被这一圈带得削顶（加法没有上限）。
 */
internal const val PLANET_HALO_GAIN = 0.55

/** 圆环网格在 object 空间的半径（米级不重要，尺寸全靠实体缩放：外径 / 它）。 */
private const val HALO_MESH_RADIUS = 0.5f

/** 网格包围盒的 z 厚度（object 空间）：纯平面，给一点余量免得判定退化。 */
private const val HALO_DEPTH_EPSILON_M = 0.01f

/**
 * 圆环的扇区数（32）。
 *
 * 昼夜过渡带只占环上一段弧（`fade` 从 0 到 1 跨约 30°），32 格 ≈ 11°/格 ⇒ 过渡带内有
 * 2–3 格插值。再多只是加顶点：这一圈贴边最亮处也只有几个像素宽。
 */
internal const val HALO_SECTOR_COUNT = 32

/**
 * 圆环各圈的半径（以**行星剪影半径**为单位；1.0 = 剪影、1.16 = 外径）。
 *
 * 为什么中间要这么多圈：亮度曲线（[limbHaloGlow]）在 1.0–1.16 之间从 1 降到 0，
 * 只给 2 圈的话大天体（半径几百像素）会看到一条条同心亮带。11 圈相当于每圈
 * ~0.015R，在 600 px 的盘上约 9 px，配合 smoothstep 的曲率看不出带状。
 *
 * 0.99 / 0.995 两圈是剪影**内侧**那 1% 的羽化（[PLANET_HALO_INNER_FEATHER]）：
 * 缺了它，"0 → 满强度"的阶跃正好落在抗锯齿边缘上，会留一圈 1 px 硬边。
 */
internal val HALO_RING_SHARES =
    floatArrayOf(0.99f, 0.995f, 1.0f, 1.01f, 1.03f, 1.055f, 1.08f, 1.105f, 1.13f, 1.15f, 1.16f)

/**
 * 剪影内侧的羽化宽度（占行星半径）：把贴图的"0 → 满强度"阶跃摊在剪影内侧 1%。
 *
 * 阶跃正好落在行星边界上时，抗锯齿会在那一圈留下 1 px 的硬边；
 * 往内侧摊 1% 就看不出来了（内侧本来就被行星自己的临边大气照亮）。
 */
private const val PLANET_HALO_INNER_FEATHER = 0.01f

/**
 * 两层光晕的亮度权重（0…1）。
 *
 * @param uniform 均匀层的权重（`fade(−p)`：夜侧该有多亮，满相位下就是整圈的亮度）
 * @param directional 方向层的权重（`fade(p) − fade(−p)`：昼侧比夜侧多出来的那一份）
 */
internal data class HaloWeights(
    /** 均匀层亮度（与方位无关）。 */
    val uniform: Double,
    /** 方向层亮度（顶点色已经按方位衰减过）。 */
    val directional: Double,
)

/**
 * 由太阳投影长度 `p = |(u,v)|` 给出两层权重，**纯函数**，JVM 可直接测。
 *
 * 两端的解是精确的（见 [PlanetLimbHalo] 类头）：
 *
 * | 相位 | `p` | uniform | directional | 环上结果 |
 * | --- | --- | --- | --- | --- |
 * | 满相（太阳在观察者背后） | 0 | `fade(0)` ≈ 0.648 | 0 | 整圈同亮 |
 * | 弦相 | 1 | 0 | 1 | 昼侧 `fade(1)=1`、夜侧 `fade(−1)=0` |
 * | 中间 | 0.5 | `fade(−0.5)` | `fade(0.5)−fade(−0.5)` | 两侧端点仍正确，过渡带被拉直 |
 *
 * @param projectedSunLength 太阳方向在圆面平面上的投影长度（−1…1 之外按夹住处理；非有限值按 0）
 * @return 两层亮度权重
 */
internal fun haloDayNightWeights(projectedSunLength: Double): HaloWeights {
    if (!projectedSunLength.isFinite()) return HaloWeights(uniform = limbHaloSunFade(0.0), directional = 0.0)
    val projected = projectedSunLength.coerceIn(0.0, 1.0)
    val nightSide = limbHaloSunFade(-projected)
    val daySide = limbHaloSunFade(projected)
    return HaloWeights(uniform = nightSide, directional = (daySide - nightSide).coerceAtLeast(0.0))
}

/**
 * 圆环的径向亮度（0–1），**纯函数**，JVM 可直接测。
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
 * 临边光晕在**某个方位**上的昼夜权重（0 = 夜侧不发光，1 = 昼侧满强度）。
 *
 * ## 为什么这是物理量而不是观感调参
 *
 * 剪影上的那个点法线 `n` 与视线垂直，所以它接到的太阳光只取决于 `n·sun`
 * （`sun` = 指向主星的**三维**单位方向，含朝观察者 / 背观察者的那一份）。
 * 把 `sun` 投影到圆面平面上得到 `(u, v)`，于是 `n·sun = cosφ·u + sinφ·v`。
 * 这一条自然给出三种相位：
 *
 * | 相位 | `|(u,v)|` | 环上分布 |
 * | --- | --- | --- |
 * | 满相（太阳在观察者背后） | ≈0 | 整圈 `n·sun≈0` → 均匀半亮 |
 * | 上下弦 | 1 | 昼侧亮、夜侧灭 |
 * | 新月 | ≈0 | 同上（光晕本来就看不见） |
 *
 * 所以**不要**改成"只按相位角整体乘一个系数"：那样满相位会整圈变暗、
 * 弦相位仍会在夜面挂一圈亮边，正是改前被记为"已知取舍"的那个形态。
 *
 * @param sunPlaneDot 剪影点的 `n·sun`（−1…1）；非有限值按满相位的 0 处理
 * @return 0…1 的权重（昼夜边之间用 smoothstep，避免在晨昏线上出现一条硬分界）
 */
fun limbHaloSunFade(sunPlaneDot: Double): Double {
    if (!sunPlaneDot.isFinite()) return 0.0
    val t = ((sunPlaneDot - LIMB_HALO_NIGHT_EDGE_DOT) /
        (LIMB_HALO_DAY_EDGE_DOT - LIMB_HALO_NIGHT_EDGE_DOT)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

/**
 * 夜侧收暗的下沿：这一圈临边点的 `n·sun` 低于它就算"在夜面"，光晕归零。
 *
 * `n` 是剪影上的点（单位球上的法线，与视线垂直），`sun` 是指向主星的单位方向。
 * `n·sun = cos(当地太阳天顶角)`，0 = 晨昏线、−1 = 反日点。
 *
 * −0.30 ≈ 天顶角 107°：真实大气在太阳落到地平线下约 18° 之后才完全无散射，
 * 但光晕环最亮的一圈本来就贴边，取 −0.30 已经能盖住"夜面挂一圈亮边"这个错。
 */
internal const val LIMB_HALO_NIGHT_EDGE_DOT = -0.30

/**
 * 昼侧满强度的下沿：`n·sun ≥ 0.20` 就不再收暗。
 *
 * 0.20 ≈ 天顶角 78°，留出 12° 的过渡带（[LIMB_HALO_NIGHT_EDGE_DOT] 到它）。
 * 两条边合成的效果：满相位（太阳在观察者背后）时整圈 `n·sun ≈ 0`，落在过渡带中点，
 * 亮度 0.65 —— 那一圈"大气比本体大一点"的信号仍然在，只是不再像白天那样刺眼。
 */
internal const val LIMB_HALO_DAY_EDGE_DOT = 0.20

/**
 * 造一层圆环网格（顶点色 = 径向亮度 × 可选昼夜衰减），**JVM 可直接测**。
 *
 * ## 坐标系
 *
 * object 空间、`z = 0` 平面、半径 [HALO_MESH_RADIUS]、`+X` 是方位角 0° 的方向。
 * 实体由调用方按 `quatFromBasis(right, up, normal)` 摆位，所以这里烘的是"环上某个方位"，
 * 不是世界姿态 —— 与 `SunDiskMesh` 同一条约定。
 *
 * ## 顶点色承载什么
 *
 * | 层 | 顶点色 |
 * | --- | --- |
 * | 均匀层（`directional = false`） | `limbHaloGlow(r)` |
 * | 方向层（`directional = true`） | `limbHaloGlow(r) × limbHaloSunFade(cos φ)` |
 *
 * 大气色（`hazeColor`）与昼夜权重都乘在**材质基色**上，所以换色 / 换权重不需要重建网格
 * —— 这一点是 BUG-0277 修复的关键：重建 `MeshResource` 是百毫秒级，不能每帧做。
 *
 * @param directional `true` = 顶点色再乘 `fade(cos φ)`（方向层）；`false` = 只烘径向曲线
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型
 */
internal fun createHaloRingMeshModel(directional: Boolean): MeshModel {
    val ringCount = HALO_RING_SHARES.size
    val vertexCount = ringCount * HALO_SECTOR_COUNT
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    val indices = ArrayList<Int>(HALO_SECTOR_COUNT * (ringCount - 1) * 6)
    val twoPi = (Math.PI * 2.0).toFloat()
    HALO_RING_SHARES.forEach { share ->
        // object 空间半径：share 以剪影半径为单位，除以 1.16 才落到"外径 = HALO_MESH_RADIUS"
        val radius = HALO_MESH_RADIUS * (share / PLANET_HALO_RADIUS_RATIO)
        val glow = limbHaloGlow(share.toDouble()).toFloat()
        for (sector in 0 until HALO_SECTOR_COUNT) {
            val angle = sector.toFloat() / HALO_SECTOR_COUNT * twoPi
            val cosAngle = cos(angle)
            val sinAngle = sin(angle)
            positions += Vector3(radius * cosAngle, radius * sinAngle, 0f)
            normals += Vector3(0f, 0f, 1f)
            val level = if (directional) glow * limbHaloSunFade(cosAngle.toDouble()).toFloat() else glow
            colors += Color4(level, level, level, 1f)
        }
    }
    // 环与环之间连成四边形（绕向与天体圆面一致：+X → +Y 为逆时针）
    for (ringIndex in 0 until ringCount - 1) {
        val inner = ringIndex * HALO_SECTOR_COUNT
        val outer = (ringIndex + 1) * HALO_SECTOR_COUNT
        for (sector in 0 until HALO_SECTOR_COUNT) {
            val innerCurrent = inner + sector
            val innerNext = inner + (sector + 1) % HALO_SECTOR_COUNT
            val outerCurrent = outer + sector
            val outerNext = outer + (sector + 1) % HALO_SECTOR_COUNT
            indices += innerCurrent
            indices += outerCurrent
            indices += outerNext
            indices += innerCurrent
            indices += outerNext
            indices += innerNext
        }
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/**
 * 两个向量的点乘（各自先按长度归一；任一侧退化返回 0）。
 *
 * 平台的 `Vector3` 没有 `dot`，而这里两侧本来就应当是单位向量 —— 退化时返回 0
 * （"太阳在圆面内的分量是 0"）比返回 1 安全：返回 1 会让光晕整圈全亮。
 */
private fun unitDot(a: Vector3, b: Vector3): Float {
    val lengthA = sqrt(a.x * a.x + a.y * a.y + a.z * a.z)
    val lengthB = sqrt(b.x * b.x + b.y * b.y + b.z * b.z)
    if (lengthA < 1e-6f || lengthB < 1e-6f) return 0f
    return (a.x * b.x + a.y * b.y + a.z * b.z) / (lengthA * lengthB)
}

