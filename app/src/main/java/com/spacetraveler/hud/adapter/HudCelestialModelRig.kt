package com.spacetraveler.hud.adapter

import com.spacetraveler.hud.HudSystemMeshPlan
import com.spacetraveler.platform.SceneMeshSlot
import com.spacetraveler.platform.bindSceneMesh
import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.HudCelestialMode
import com.spacetraveler.hud.HudCelestialPage
import com.spacetraveler.hud.HudGalaxyVisual
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudSystemDiagramLayout
import com.spacetraveler.universe.MoonDiagram
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.toVector3
import kotlin.math.cos
import kotlin.math.sin

/**
 * hud-2 上叠的**真实 3D 模型**（需求 2026-12-04 第 1 条：平面文字 + 3D 模型混合显示）。
 *
 * ## 为什么不再画在图里
 *
 * hud-2 的贴图是 640×512 的 Canvas：它只能画"示意图"，永远是一张平面图。
 * 用户要的是"星系 3D 模型 / 黄色轨道 + 小球 / 天体球 / 星团雾"缩小摆在面板上，
 * 而且**不透明**——所以这里用顶点色三角网格建真实几何，面板贴图只留文字。
 *
 * ## 坐标系
 *
 * 网格顶点以**面板宽度为单位**：x / y ∈ [−0.5, 0.5]，z 是纵深（同样按宽度折算）。
 * 实体缩放统一取面板宽 [widthM]，所以模型不会随面板宽高比变形。
 *
 * ## 每帧只写变换
 *
 * 换档位 / 换系统才重建网格；其余时候只写位置、朝向、缩放与可见性。
 * 舱内行星系在后台按布局生成，面板展开时不再同步建数万面网格（BUG-0455）。
 */
class HudCelestialModelRig private constructor(
    private val solid: ModelEntity,
    private var solidMesh: MeshResource,
    private val solidMaterial: UnlitMaterial,
    private val fog: ModelEntity,
    private val fogMesh: MeshResource,
    private val fogMaterial: UnlitMaterial,
    private val hologram: Boolean,
) {

    /** 当前网格对应的内容签名：只有它变了才重建。 */
    private var builtSignature: String = ""

    /** 仅舱内行星系采用后台双缓冲。独立托盘仍走其原有模型路径。 */
    private val systemPlan = HudSystemMeshPlan()

    /** 未绑定的网格由槽位回收，当前绑定的网格随本实体关闭。 */
    private val systemSlot = SceneMeshSlot<HudCelestialPage>("HudSystem")

    /** 每帧随 HUD 内容刷新，收起时也能完成提交。就绪前沿用同一套平面命中布局。 */
    internal fun preparePage(page: HudCelestialPage): HudCelestialPage {
        if (hologram) return page
        if (page.mode != HudCelestialMode.SYSTEM) {
            if (systemPlan.clear()) systemSlot.reset()
            return page
        }
        systemPlan.request(page)?.let(systemSlot::offer)
        if (systemSlot.busy) {
            systemSlot.pump(solidMesh, ::bakeSystem, systemPlan::accepts) { sample, next ->
                bindSceneMesh(listOf(solid), solidMesh, next)
                solidMesh = next
                systemPlan.published(sample)
                // 旧雾或指示环属于上一个布局，显示时按当前选中和锁定重画。
                builtSignature = ""
                selected = null
                locked = null
                fogAvailable = false
                runCatching { fog.components[ModelComponent::class.java]?.isVisible = false }
            }
        }
        return if (systemPlan.ready(page)) page else page.copy(use3dModel = false)
    }

    /** 仅在成功换绑 HUD-2 文字层后调用。 */
    internal fun textureBound(page: HudCelestialPage?) = systemPlan.textureBound(page)

    /** 后台只读不可变的构图快照。只能写备用网格，不能读写实体或当前网格。 */
    private fun bakeSystem(sample: HudCelestialPage, back: MeshResource?): MeshResource {
        val start = System.nanoTime()
        val soup = MeshSoup()
        buildSystem(sample, soup)
        val model = soup.toMeshModel()
        val bounds = BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f))
        val filled = System.nanoTime()
        val next = if (back == null) {
            MeshResource.createWithMeshModel(model, bounds, "HudSystemBack")
        } else {
            check(back.replaceWithMeshModel(model, bounds))
            back
        }
        Log.i(
            TAG_HUD_CELESTIAL,
            "HUD-2 SYSTEM 后台 三角形=${soup.triangleCount} 构图Us=${(filled - start) / 1000} " +
                "网格Us=${(System.nanoTime() - filled) / 1000} 复用=${back != null}",
        )
        return next
    }
    private var selected: Int? = null
    private var locked: Int? = null

    /** 上一次的"实体是否可见"，避免每帧重复写 ECS。 */
    private var visible: Boolean = false

    /** 当前网格是否有雾几何（只有星团档位有）；没有时雾实体保持隐藏。 */
    private var fogAvailable: Boolean = false

    /**
     * 每帧摆位。
     *
     * @param page hud-2 当前页（`null` / 无内容 = 隐藏）
     * @param pose 面板姿态（位置 + 朝向）
     * @param widthM 面板宽度（米）
     * @param contentOffsetM 内容在面板内沿 right 方向的偏移（开合动画收窄时跟随）
     * @param reveal 面板露出比例（0 = 完全收起）
     * @param hidden 整块隐藏（`hud hide`）
     */
    fun frame(
        page: HudCelestialPage?,
        pose: HudPanelPose,
        widthM: Float,
        contentOffsetM: Float,
        reveal: Float,
        hidden: Boolean,
    ) {
        val show = !hidden && page != null && reveal > REVEAL_MIN
        if (!show) {
            hide()
            return
        }
        val pageNow = page ?: run {
            hide()
            return
        }
        if (!hologram && !systemPlan.mayShow(pageNow)) {
            hide()
            return
        }
        val prepared = !hologram && pageNow.mode == HudCelestialMode.SYSTEM
        // 后台模型已有完整布局快照，不逐帧拼接每颗天体的浮点数字符串。
        val signature = if (prepared) "" else signatureOf(pageNow)
        val layoutChanged = !prepared && signature != builtSignature
        if (layoutChanged) {
            rebuild(pageNow, widthM)
            builtSignature = signature
        }
        // SYSTEM 没有星团雾，复用第二块网格单独承载两个指示环。
        if (pageNow.mode == HudCelestialMode.SYSTEM &&
            (layoutChanged || selected != pageNow.selectedIndex || locked != pageNow.lockedIndex)
        ) {
            val rings = MeshSoup()
            buildSystem(pageNow, rings, markersOnly = true)
            replace(fogMesh, rings)
            fogAvailable = rings.triangleCount > 0
            selected = pageNow.selectedIndex
            locked = pageNow.lockedIndex
        }
        val right = pose.rightAxis().toVector3()
        val up = pose.upAxis.toVector3()
        val normal = pose.toEye.normalized().toVector3()
        // 略微浮在面板前面：与贴图共面会 z-fighting（字和模型互相闪烁）
        val position =
            pose.centerM.toVector3() + right * contentOffsetM + normal * MODEL_OFFSET_M
        applyTransform(solid, position, right, up, normal, widthM)
        applyTransform(fog, position, right, up, normal, widthM)
        setVisible(true)
    }

    /** 释放网格 / 材质（舞台拆掉时调用；**幂等**）。 */
    fun close() {
        systemPlan.clear()
        systemSlot.reset()
        runCatching { solidMesh.close() }
        runCatching { fogMesh.close() }
        runCatching { solidMaterial.close() }
        runCatching { fogMaterial.close() }
        builtSignature = ""
    }

    private fun hide() {
        if (!visible) return
        setVisible(false)
    }

    private fun setVisible(show: Boolean) {
        runCatching { solid.components[ModelComponent::class.java]?.isVisible = show }
        runCatching { fog.components[ModelComponent::class.java]?.isVisible = show && fogAvailable }
        visible = show
    }

    private fun applyTransform(
        entity: ModelEntity,
        position: Vector3,
        right: Vector3,
        up: Vector3,
        normal: Vector3,
        widthM: Float,
    ) {
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(position)
            setQuaternion(quatFromBasis(right, up, normal))
            setScaleVector(Vector3(widthM, widthM, widthM))
        }
    }

    /** 只比较影响实体网格的内容，选中与锁定由指示环独立处理。 */
    private fun signatureOf(page: HudCelestialPage): String = buildString {
        append(page.mode).append('|')
        if (page.mode == HudCelestialMode.SYSTEM) {
            page.bodies.forEach { body ->
                append(body.isCenter).append(',').append(body.orbitFraction).append(',').append(body.bodyFraction).append(',')
                append(body.azimuthDegrees).append(',').append(body.tintArgb).append(',').append(body.moon).append(';')
            }
        } else {
            append(page.name).append('|').append(page.visual.galaxy).append('|').append(page.visual.seed)
            append('|').append(page.visual.bodyTintArgb).append('|').append(page.visual.banded)
        }
    }

    /** 按页面重建两块网格（实体网格、雾网格）。 */
    private fun rebuild(page: HudCelestialPage, widthM: Float) {
        val startedAt = System.nanoTime()
        val solidSoup = MeshSoup()
        val fogSoup = MeshSoup()
        when (page.mode) {
            HudCelestialMode.GALAXY -> buildGalaxy(page, solidSoup)
            HudCelestialMode.SYSTEM -> buildSystem(page, solidSoup)
            HudCelestialMode.BODY -> buildBody(page, solidSoup)
            HudCelestialMode.CLUSTER -> buildCluster(solidSoup, fogSoup)
        }
        replace(solidMesh, solidSoup)
        replace(fogMesh, fogSoup)
        fogAvailable = fogSoup.triangleCount > 0
        runCatching { fog.components[ModelComponent::class.java]?.isVisible = visible && fogAvailable }
        val costMs = (System.nanoTime() - startedAt) / 1_000_000.0
        Log.i(
            TAG_HUD_CELESTIAL,
            "HUD-2 3D 模型重建：${page.mode} 实心=${solidSoup.triangleCount} 三角形 " +
                "雾=${fogSoup.triangleCount} 三角形 宽=${"%.1f".format(widthM * 100f)}cm " +
                "耗时=${"%.0f".format(costMs)}ms",
        )
    }

    private fun replace(mesh: MeshResource, soup: MeshSoup) {
        // 空网格不能上传（平台回 INVALID_CONTENT: Need Positions）；没有雾的档位直接跳过
        if (soup.triangleCount == 0) return
        val model = soup.toMeshModel()
        // `BoundingBox(中心, 半尺寸)`：几何以面板宽为单位、围绕原点，盒心必须是 ZERO。
        // 2026-12-04 修：旧写法把 (-1,-1,-1) 当中心 → 实际 AABB 偏到 [-2,0]³，模型被剔掉。
        val box = BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f))
        runCatching { mesh.replaceWithMeshModel(model, box) }
            .onFailure { Log.w(TAG_HUD_CELESTIAL, "HUD-2 3D 网格替换失败：${it.message}") }
    }

    // ------------------------------------------------------------ 各档位几何

    /** 星系：对数螺旋点云 + 核心球；点云在 z 上有厚度，看起来是立体盘。 */
    private fun buildGalaxy(page: HudCelestialPage, soup: MeshSoup) {
        val seed = page.visual.seed
        val tilt = when (page.visual.galaxy) {
            HudGalaxyVisual.ELLIPTICAL -> 0.55f
            HudGalaxyVisual.IRREGULAR -> 0.35f
            else -> 0.28f
        }
        val radius = 0.30f
        val armCount = if (page.visual.galaxy == HudGalaxyVisual.BARRED_SPIRAL) 4 else 2
        val tint = galaxyTint(page.visual.galaxy)
        // 核心
        soup.sphere(
            center = Vector3(0f, 0f, 0f),
            radius = 0.042f,
            tint = Color4(1f, 0.93f, 0.74f, 1f),
            bands = 0f,
            seed = seed,
        )
        val random = TeaRandom(seed xor 0x5EEDL)
        val points = 260
        for (index in 0 until points) {
            val arm = index % armCount
            val t = (index + 1).toFloat() / points
            val phase = arm * (Math.PI.toFloat() * 2f / armCount) + t * 4.6f
            val r = radius * (0.10f + 0.90f * t)
            val jitter = (random.nextFloat() - 0.5f) * 0.055f * (0.4f + t)
            val x = cos(phase) * (r + jitter)
            val y = sin(phase) * (r + jitter) * tilt
            val z = (random.nextFloat() - 0.5f) * 0.035f * (0.3f + t)
            val brightness = 0.55f + 0.45f * (1f - t)
            soup.diamond(
                center = Vector3(x, y, z),
                halfWidth = 0.0045f + 0.0025f * (1f - t),
                color = withAlpha(tint, 1f).scaled(brightness),
            )
        }
        // 不均匀的暗尘带：少量更暗的点，给盘面层次
        for (index in 0 until 90) {
            val t = random.nextFloat()
            val phase = random.nextFloat() * Math.PI.toFloat() * 2f
            val r = radius * (0.18f + 0.82f * t)
            soup.diamond(
                center = Vector3(
                    cos(phase) * r,
                    sin(phase) * r * tilt,
                    (random.nextFloat() - 0.5f) * 0.02f,
                ),
                halfWidth = 0.003f,
                color = Color4(0.32f, 0.26f, 0.42f, 1f),
            )
        }
    }

    /** 行星系：黄色轨道圈 + 天体小球 + 选中 / 锁定环。 */
    private fun buildSystem(page: HudCelestialPage, soup: MeshSoup, markersOnly: Boolean = false) {
        val starTint = Color4(1f, 0.92f, 0.62f, 1f)
        if (!markersOnly) soup.sphere(
            center = Vector3(0f, 0f, 0f),
            radius = 0.024f,
            tint = starTint,
            bands = 0f,
            seed = 0L,
        )
        val yellow = Color4(1f, 0.82f, 0.22f, 1f)
        page.bodies.forEachIndexed { index, body ->
            val origin = HudSystemDiagramLayout.originOf(body)
            val point = HudSystemDiagramLayout.pointOf(body)
            val size = minOf(1f, HudSystemDiagramLayout.bodyRadiusOf(body) / BODY_RADIUS_UNITS) *
                if (body.moon == null) 1f else MoonDiagram.RADIUS_RATIO
            if (!markersOnly && !body.isCenter) soup.ring(
                center = Vector3(
                    origin.u - HudSystemDiagramLayout.CENTER_U,
                    (HudSystemDiagramLayout.CENTER_V - origin.v) / HudSystemDiagramLayout.V_PER_U,
                    -0.004f,
                ),
                radius = HudSystemDiagramLayout.radiusOf(body),
                thickness = if (body.moon == null) 0.0018f else 0.0018f * MoonDiagram.WIDTH_RATIO,
                color = if (body.moon == null) yellow.scaled(0.85f) else argbToColor4(MoonDiagram.ORBIT_ARGB),
            )
            val x = point.u - HudSystemDiagramLayout.CENTER_U
            val y = (HudSystemDiagramLayout.CENTER_V - point.v) / HudSystemDiagramLayout.V_PER_U
            val tint = argbToColor4(body.tintArgb)
            if (!markersOnly && !body.isCenter) soup.sphere(
                center = Vector3(x, y, 0.006f),
                radius = BODY_RADIUS_UNITS * size,
                tint = tint,
                bands = 0f,
                seed = body.name.hashCode().toLong(),
            )
            if (!markersOnly) return@forEachIndexed
            val ringColor = when (index) {
                page.lockedIndex -> Color4(0.35f, 1f, 0.55f, 1f)
                page.selectedIndex -> Color4(1f, 0.82f, 0.28f, 1f)
                else -> null
            } ?: return@forEachIndexed
            soup.ring(
                center = Vector3(x, y, 0.012f),
                radius = if (body.isCenter) 0.032f else BODY_RADIUS_UNITS * 1.9f * size,
                thickness = 0.0016f,
                color = ringColor,
            )
        }
    }

    /** 天体：带条带的球（不透明），球心略前移让明暗边读得出体积。 */
    private fun buildBody(page: HudCelestialPage, soup: MeshSoup) {
        val tint = page.visual.bodyTintArgb?.let { argbToColor4(it) }
            ?: Color4(0.56f, 0.72f, 0.87f, 1f)
        soup.sphere(
            center = Vector3(0f, 0f, 0f),
            radius = 0.29f,
            tint = tint,
            bands = if (page.visual.banded) 0.35f else 0f,
            seed = page.name.hashCode().toLong(),
            hologram = hologram,
        )
    }

    /** 星系团：光谱基色的体积雾 + 雾内光点（与星图星系团尺度同一套调色）。 */
    private fun buildCluster(soup: MeshSoup, fogSoup: MeshSoup) {
        val inner = argbToColor4(ImmersiveClusterPalette.INNER_ARGB)
        val outer = argbToColor4(ImmersiveClusterPalette.OUTER_ARGB)
        val random = TeaRandom(0x5EEDC1A5L)
        // 雾：大四边形，低 alpha，位置在椭球体内
        for (index in 0 until CLUSTER_FOG_QUADS) {
            val direction = random.onSphere()
            val radial = 0.35f + 0.65f * random.nextFloat()
            val center = Vector3(
                direction.x * 0.30f * radial,
                direction.y * 0.24f * radial,
                direction.z * 0.10f * radial,
            )
            val size = 0.11f + 0.10f * random.nextFloat()
            val color = withAlpha(outer.lerp(inner, 0.25f + 0.55f * (1f - radial)), 0.16f)
            fogSoup.quadBillboard(center, size, color)
        }
        // 光点：240 颗，颜色在光谱基色与白色之间
        for (index in 0 until CLUSTER_POINTS) {
            val direction = random.onSphere()
            val radial = 0.25f + 0.75f * random.nextFloat()
            val center = Vector3(
                direction.x * 0.28f * radial,
                direction.y * 0.22f * radial,
                direction.z * 0.09f * radial,
            )
            val color = inner.lerp(Color4(1f, 1f, 1f, 1f), random.nextFloat() * 0.65f)
            soup.diamond(center, 0.0035f + random.nextFloat() * 0.0035f, color)
        }
    }

    // ------------------------------------------------------------ 调色 / 小工具

    /** 星系点云的色族：螺旋偏冷白蓝、椭圆偏暖、不规则偏紫。 */
    private fun galaxyTint(visual: HudGalaxyVisual): Color4 = when (visual) {
        HudGalaxyVisual.ELLIPTICAL -> Color4(1f, 0.86f, 0.66f, 1f)
        HudGalaxyVisual.IRREGULAR -> Color4(0.78f, 0.62f, 1f, 1f)
        else -> Color4(0.72f, 0.84f, 1f, 1f)
    }

    companion object {

        /** 模型浮在面板贴图前面的距离（米）：3 mm，肉眼几乎重合但不 z-fighting。 */
        const val MODEL_OFFSET_M: Float = 0.003f

        /** 面板露出低于这个比例就不画模型（收起过程中的残影比空白更难看）。 */
        const val REVEAL_MIN: Float = 0.35f

        /** 行星系天体小球的半径（面板宽度单位）。 */
        const val BODY_RADIUS_UNITS: Float = 0.0085f

        /** 星团雾四边形数量。 */
        const val CLUSTER_FOG_QUADS: Int = 26

        /** 星团光点数量。 */
        const val CLUSTER_POINTS: Int = 240

        /**
         * 建一套 3D 模型实体并挂进场景。
         *
         * @param content 场景内容容器
         * @return 句柄；建不出来（网格 / 材质失败）时返回 `null`，hud-2 退回贴图模式
         */
        fun create(content: SpatialViewContent, parent: com.pico.spatial.core.ecs.Entity? = null): HudCelestialModelRig? = runCatching {
            val solidMaterial = UnlitMaterial.create(
                if (parent == null) com.pico.spatial.core.ecs.resource.BlendingMode.OPAQUE
                else com.pico.spatial.core.ecs.resource.BlendingMode.TRANSPARENT,
            )
                .apply {
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(parent == null)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val fogMaterial = UnlitMaterial.create(com.pico.spatial.core.ecs.resource.BlendingMode.TRANSPARENT)
                .apply {
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val box = BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f))
            val solidMesh = MeshResource.createWithMeshModel(emptyMesh(), box, "HudCelestialSolid")
            val fogMesh = MeshResource.createWithMeshModel(emptyMesh(), box, "HudCelestialFog")
            val solid = ModelEntity(mesh = solidMesh, material = solidMaterial).apply {
                setName("HudCelestialSolid")
            }
            val fog = ModelEntity(mesh = fogMesh, material = fogMaterial).apply {
                setName("HudCelestialFog")
            }
            if (parent == null) {
                content.addRoomEntity(solid)
                content.addRoomEntity(fog)
            } else {
                solidMaterial.setOpacity(0.74f)
                solidMaterial.setBaseColor(Color4(0.95f, 0.97f, 1f, 1f))
                parent.addChild(solid)
                parent.addChild(fog)
            }
            runCatching { solid.components[ModelComponent::class.java]?.isVisible = false }
            runCatching { fog.components[ModelComponent::class.java]?.isVisible = false }
            HudCelestialModelRig(solid, solidMesh, solidMaterial, fog, fogMesh, fogMaterial, parent != null)
        }
            .onFailure { Log.w(TAG_HUD_CELESTIAL, "HUD-2 3D 模型实体创建失败：${it.message}") }
            .getOrNull()

        /** 占位网格：两个退化三角形，保证 `MeshResource` 能建出来。 */
        private fun emptyMesh(): com.pico.spatial.core.ecs.resource.MeshModel =
            com.pico.spatial.core.ecs.resource.MeshModel(
                positions = listOf(Vector3.ZERO, Vector3.ZERO, Vector3.ZERO),
                triangleIndices = listOf(0, 1, 2),
                normals = listOf(Vector3.FORWARD, Vector3.FORWARD, Vector3.FORWARD),
                colors = listOf(Color4.WHITE, Color4.WHITE, Color4.WHITE),
                uv0 = listOf(Vector2(0f, 0f), Vector2(0f, 0f), Vector2(0f, 0f)),
            )
    }
}

/**
 * 顶点色三角网格的累加器。
 *
 * 每加一个图元就把顶点 / 索引写进数组；[toMeshModel] 一次转成平台类型。
 */
private class MeshSoup {

    private val positions = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val colors = ArrayList<Color4>()
    private val uvs = ArrayList<Vector2>()
    private val indices = ArrayList<Int>()

    /** 三角形数（日志用）。 */
    val triangleCount: Int get() = indices.size / 3

    /** 两种材质都关闭了剔除，无须重复提交相反绕序。 */
    fun triangle(a: Int, b: Int, c: Int) {
        indices += a
        indices += b
        indices += c
    }

    /** 一个小菱形（两个三角形），正对面板方向。 */
    fun diamond(center: Vector3, halfWidth: Float, color: Color4) {
        val base = positions.size
        positions += Vector3(center.x - halfWidth, center.y, center.z)
        positions += Vector3(center.x, center.y + halfWidth, center.z)
        positions += Vector3(center.x + halfWidth, center.y, center.z)
        positions += Vector3(center.x, center.y - halfWidth, center.z)
        repeat(4) {
            normals += Vector3.FORWARD
            colors += color
            uvs += Vector2(0.5f, 0.5f)
        }
        triangle(base, base + 1, base + 2)
        triangle(base, base + 2, base + 3)
    }

    /** 正对面板的大四边形（星团雾团）。 */
    fun quadBillboard(center: Vector3, size: Float, color: Color4) {
        val half = size * 0.5f
        val base = positions.size
        positions += Vector3(center.x - half, center.y + half, center.z)
        positions += Vector3(center.x + half, center.y + half, center.z)
        positions += Vector3(center.x + half, center.y - half, center.z)
        positions += Vector3(center.x - half, center.y - half, center.z)
        repeat(4) {
            normals += Vector3.FORWARD
            colors += color
            uvs += Vector2(0.5f, 0.5f)
        }
        triangle(base, base + 1, base + 2)
        triangle(base, base + 2, base + 3)
    }

    /** 平面细环（轨道圈）：XY 平面内、法线 +Z。 */
    fun ring(center: Vector3, radius: Float, thickness: Float, color: Color4) {
        // 56 段：半径 ~0.3 单位 = 面板上约 10 cm，段距 < 1 cm，肉眼已看不出折线。
        val segments = 56
        val inner = (radius - thickness * 0.5f).coerceAtLeast(0.0005f)
        val outer = radius + thickness * 0.5f
        for (index in 0 until segments) {
            val a = index.toFloat() / segments * Math.PI.toFloat() * 2f
            val b = (index + 1).toFloat() / segments * Math.PI.toFloat() * 2f
            val base = positions.size
            positions += Vector3(center.x + cos(a) * inner, center.y + sin(a) * inner, center.z)
            positions += Vector3(center.x + cos(a) * outer, center.y + sin(a) * outer, center.z)
            positions += Vector3(center.x + cos(b) * inner, center.y + sin(b) * inner, center.z)
            positions += Vector3(center.x + cos(b) * outer, center.y + sin(b) * outer, center.z)
            repeat(4) {
                normals += Vector3.FORWARD
                colors += color
                uvs += Vector2(0.5f, 0.5f)
            }
            triangle(base, base + 1, base + 2)
            triangle(base + 1, base + 3, base + 2)
        }
    }

    /**
     * UV 球（顶点色 + 可选条带）。
     *
     * @param bands 0 = 纯色；> 0 = 沿纬度交替明暗的幅度
     */
    fun sphere(
        center: Vector3,
        radius: Float,
        tint: Color4,
        bands: Float,
        seed: Long,
        hologram: Boolean = false,
    ) {
        // 20×12：板上的天体球直径只有 ~1 cm（BODY_RADIUS_UNITS=0.019 × 32 cm），
        // 28×16 是浪费（SYSTEM 重建曾到 738 ms）。20×12 在 32 cm 面板上仍看不出棱。
        val segments = if (hologram) 48 else 20
        val rings = if (hologram) 36 else 12
        val base = positions.size
        for (ring in 0..rings) {
            val v = ring.toFloat() / rings
            val latitude = Math.PI * v - Math.PI / 2.0
            val cosLat = cos(latitude).toFloat()
            val sinLat = sin(latitude).toFloat()
            for (segment in 0..segments) {
                val longitude = 2.0 * Math.PI * segment / segments
                val normal = Vector3(
                    (cosLat * cos(longitude)).toFloat(),
                    sinLat,
                    (cosLat * sin(longitude)).toFloat(),
                )
                positions += Vector3(
                    center.x + normal.x * radius,
                    center.y + normal.y * radius,
                    center.z + normal.z * radius,
                )
                normals += normal
                val stripe = if (bands > 0f) {
                    val wave = sin(latitude * 9.0 + (seed % 7L).toDouble()).toFloat()
                    1f - bands * 0.5f + bands * 0.5f * wave
                } else {
                    1f
                }
                colors += if (hologram) {
                    // 托盘模型只在换目标时建网格。把光照、表面纹理和扫描线烘进顶点颜色。
                    val light = (normal.y * 0.62f - normal.x * 0.67f + normal.z * 0.4f).coerceAtLeast(0f)
                    val detail = sin(normal.x * 11f + sin(normal.z * 7f + (seed % 19).toFloat()) * 2f + sinLat * 8f)
                    val albedo = if (bands > 0f) stripe else 0.84f + 0.16f * detail
                    val scan = if (ring % 4 == 0) 0.21f else 0.035f
                    tint.scaled((0.10f + light * 0.89f) * albedo).lerp(Color4(0.12f, 0.87f, 1f, 1f), scan)
                } else tint.scaled(0.72f + 0.28f * (0.5f + 0.5f * sinLat) * stripe)
                uvs += Vector2(segment.toFloat() / segments, 1f - v)
            }
        }
        val stride = segments + 1
        for (ring in 0 until rings) {
            for (segment in 0 until segments) {
                val a = base + ring * stride + segment
                val b = a + 1
                val c = a + stride
                val d = c + 1
                triangle(a, c, b)
                triangle(b, c, d)
            }
        }
    }

    /** 转成平台网格（顶点色 + 法线 + UV）。 */
    fun toMeshModel(): com.pico.spatial.core.ecs.resource.MeshModel =
        com.pico.spatial.core.ecs.resource.MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
            uv0 = uvs,
        )
}

/** 简单的确定性随机（不依赖 `java.util.Random`，同种子同结果）。 */
private class TeaRandom(seed: Long) {
    private var state: Long = seed * 6364136223846793005L + 1442695040888963407L

    fun nextFloat(): Float {
        state = state * 6364136223846793005L + 1442695040888963407L
        return ((state ushr 40).toInt() and 0xFFFFFF) / 16777216f
    }

    /** 单位球内均匀方向。 */
    fun onSphere(): Vector3 {
        val z = nextFloat() * 2f - 1f
        val angle = nextFloat() * Math.PI.toFloat() * 2f
        val radial = kotlin.math.sqrt((1f - z * z).coerceAtLeast(0f))
        return Vector3(radial * kotlin.math.cos(angle), z, radial * sin(angle))
    }
}

/** ARGB → 线性无关的 Color4（直接取 sRGB 分量；面板是自发光模型，不做色彩空间转换）。 */
private fun argbToColor4(argb: Int): Color4 = Color4(
    ((argb shr 16) and 0xFF) / 255f,
    ((argb shr 8) and 0xFF) / 255f,
    (argb and 0xFF) / 255f,
    1f,
)

/** 颜色按亮度缩放（保持 alpha）。 */
private fun Color4.scaled(factor: Float): Color4 =
    Color4(red * factor, green * factor, blue * factor, alpha)

/** 只换 alpha，其他分量不动。 */
private fun withAlpha(color: Color4, alpha: Float): Color4 =
    Color4(color.red, color.green, color.blue, alpha)

/** 颜色线性插值。 */
private fun Color4.lerp(other: Color4, t: Float): Color4 {
    val clamped = t.coerceIn(0f, 1f)
    return Color4(
        red + (other.red - red) * clamped,
        green + (other.green - green) * clamped,
        blue + (other.blue - blue) * clamped,
        alpha + (other.alpha - alpha) * clamped,
    )
}

/**
 * 星团模型用的基色（与沉浸星图星系团体积雾同源）。
 *
 * 星图侧 `ImmersiveFog.baselineOf(GALAXY_CLUSTER)` 是 sRGB(0.62, 0.26, 0.82)；
 * hud-2 这里拿不到该星团的色温（层级链只有名字），所以用**同一族紫**做兜底：
 * 雾心提亮到 (0.82, 0.62, 0.98)，雾缘压暗到 (0.42, 0.18, 0.58)，读起来是同一团雾。
 */
private object ImmersiveClusterPalette {
    /** 雾心色（ARGB）。 */
    const val INNER_ARGB: Int = 0xFFD19EFA.toInt()

    /** 雾缘色（ARGB）。 */
    const val OUTER_ARGB: Int = 0xFF6B2E94.toInt()
}

/** 日志标签。 */
private const val TAG_HUD_CELESTIAL = "SpaceTraveler"
