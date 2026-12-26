package com.spacetraveler.navsphere.adapter

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.navsphere.NavSphereRenderState
import com.spacetraveler.navsphere.NavSphereLayerVisibility
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.navsphere.navSphereLayerVisibility
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.platform.toVector3

/**
 * 导航球在**每扇舷窗的 Portal 世界**里的那一份（"窗外侧"）。
 *
 * ## 为什么需要第二份
 *
 * 房间侧的导航球画在 Stage 场景里（[NavSphereRig]）。半径超过房间之后，球面大部分在墙外；
 * 而舷窗的窗面是一个 Portal：**窗内渲染的是另一个世界**，Stage 里那部分被它挡住。
 * 于是把半径拉到 5 m 后，玩家只能看见"墙内那一小块"，转到舷窗前什么也没有
 * （负责人 2026-11-04 实测反馈）。
 *
 * 所以同一个球在每个 Portal 世界里也画一份。Portal 世界与 Stage **共用同一套世界坐标**
 * （天球根只是"跟着眼睛"平移），于是透过舷窗看到的方向、距离、粗细都与房间侧完全一致。
 *
 * ## 箭头为什么是两份实体
 *
 * 箭头方位一变就要换顶点，而 [NavSphereRig] 换的是"两端共用的那份 `MeshResource`"。
 * 如果只有一份，改写它的那一帧两端都在画一份正在被重写的网格（BUG-0047 的闪烁来源）。
 * 所以房间侧双缓冲，本类也照做：两份实体共用房间侧的两份网格，同一时刻只有一份可见，
 * 且**哪一份可见由房间侧决定**（[activeArrowBuffer]），两端永远同帧一致。
 *
 * ## 为什么共用房间侧的网格与材质
 *
 * 准星 / 逃逸圈的顶点在单位球上，与"画在哪个世界"无关；逃逸圈的轴一变，
 * [NavSphereRig] 会 `replaceWithMeshModel` 原地换掉那份网格 —— 两端指向同一个
 * `MeshResource`，窗外那份自动跟着更新，不需要第二套重建逻辑。
 *
 * 材质同理：圈的颜色（锥外暗 / 锥内亮）由 [NavSphereRig] 写一次，两端一起变。
 * 因此本类**不拥有**任何 GPU 资源，[close] 只丢引用。
 *
 * ## 坐标换算
 *
 * 每个宇宙世界的根实体放在**窗心**（Stage 坐标），所以子实体的局部位置 =
 * `球心 − 窗心`。窗心会随窗移动，所以这里每帧从世界根读一次位置 ——
 * 在 [attach] 时算一个常量的话，窗一挪球就飞了。
 *
 * ## 线程与生命周期
 *
 * 只在帧循环里调用（与 [NavSphereRig] 同一条线程）。实体是世界的子实体，
 * 世界被摘掉时它们一起消失；本类只负责"不再更新它们"。
 */
class NavSpherePortalLayer(
    /** 准星网格（单位球，房间侧那份）。 */
    private val reticleMesh: MeshResource,
    /** 准星材质（加法黄，房间侧那份）。 */
    private val reticleMaterial: UnlitMaterial,
    /** 逃逸圈网格（单位球、世界轴朝向，房间侧那份）。 */
    private var ringMesh: MeshResource,
    /** 逃逸圈材质（颜色随"船头是否在锥内"变，房间侧那份）。 */
    private val ringMaterial: UnlitMaterial,
    /** 目标指向箭头网格（单位球、船体坐标，房间侧那份；**双缓冲**，见 [activeArrowBuffer]）。 */
    private val arrowsMeshes: List<MeshResource>,
    /** 目标光点网格（单位球、天球坐标，房间侧那份）。 */
    private var dotsMesh: MeshResource,
    /** 可见范围预览圆网格（单位球、船体坐标，房间侧那份）。 */
    private var previewMesh: MeshResource,
    /** 目标标记共用的白色基色加法材质（亮度全部来自顶点色）。 */
    private val targetMaterial: UnlitMaterial,
    /**
     * 读取"此刻房间侧显示的是哪一份箭头缓冲"。
     *
     * 房间侧换页（烘好新几何、改 `arrowBuffer`）之后，窗外侧必须**同帧**跟着换：
     * 否则透过舷窗会看到一帧旧箭头（或两份都不见），正是 BUG-0047 的闪烁来源之一。
     * 传取值函数而不是传值：这个下标每帧都可能变。
     */
    private val activeArrowBuffer: () -> Int,
) {

    /**
     * 一个宇宙世界里的实体（准星 / 逃逸圈 / 目标箭头 ×2 / 目标光点 / 预览圆）。
     *
     * @property arrows 箭头**双缓冲**的两份实体；同一时刻只有一份可见（与房间侧同一份）
     * @property appliedVisibility 上一次写进去的整套可见性；`null` = 还没写过
     */
    private class Mirror(
        val world: Entity,
        val reticle: Entity,
        val ring: Entity,
        val arrows: List<Entity>,
        val dots: Entity,
        val preview: Entity,
    ) {

        /**
         * 上一次写进去的整套可见性。
         *
         * 存整个数据类而不是六个布尔：六个字段各自比较会写成六段几乎相同的代码，
         * 漏掉一个就是"某一层永远不隐藏"（这类漏项没有编译错误，只能靠人眼发现）。
         */
        var appliedVisibility: NavSphereLayerVisibility? = null

        /** 上一次写进去的箭头缓冲下标；`-1` = 还没写过。换缓冲必须重写可见性。 */
        var appliedArrowBuffer: Int = -1
    }

    /** 世界根实体 → 该世界里的两个实体。用 `Entity` 当键：它就是这个世界的身份。 */
    private val mirrors = LinkedHashMap<Entity, Mirror>()
    internal var restrict: (NavSphereLayerVisibility) -> NavSphereLayerVisibility = { it }

    internal fun entitiesFor(mesh: MeshResource): List<Entity> {
        val arrow = arrowsMeshes.indexOfFirst { it === mesh }
        return mirrors.values.map { mirror ->
            when {
                ringMesh === mesh -> mirror.ring
                dotsMesh === mesh -> mirror.dots
                previewMesh === mesh -> mirror.preview
                else -> mirror.arrows[arrow]
            }
        }
    }

    internal fun published(previous: MeshResource, next: MeshResource) {
        if (ringMesh === previous) ringMesh = next
        if (dotsMesh === previous) dotsMesh = next
        if (previewMesh === previous) previewMesh = next
        // 箭头网格数组由房间侧和窗外层共享，在同一次提交中更新。
    }

    /** 建立失败只报一次（每扇窗都会试一次，逐条报会把日志刷满）。 */
    private var failureLogged = false

    /** 已经挂上的世界数（`nav status` 读数用）。 */
    fun worldCount(): Int = mirrors.size

    /**
     * 一扇窗的镜像读数（`nav status` 用）。
     *
     * 为什么要有：模拟器截图**不含空间层**（KB C20），"窗外侧有没有真的写进去"
     * 只能靠 ECS 读数判断。带**局部位置**而不只是"已挂上"：局部位置 = 球心 − 窗心，
     * 它跟着 `nav anchor pos` 变，才能证明写变换这条链真的在跑。
     */
    fun debugReadout(): String {
        val mirror = mirrors.values.firstOrNull() ?: return "无窗"
        val rootPosition = mirror.world.components[TransformComponent::class.java]?.position
        val transform = mirror.reticle.components[TransformComponent::class.java]
        val local = transform?.position
        val scale = transform?.scaleVector
        fun format(value: Vector3?): String =
            value?.let { "(%.2f, %.2f, %.2f)".format(it.x, it.y, it.z) } ?: "读不到"
        return "窗=${mirrors.size} 根=${format(rootPosition)} 局=${format(local)} " +
            "缩放=${scale?.x?.let { "%.2f".format(it) } ?: "读不到"} " +
            "准星=${mirror.appliedVisibility?.reticle} 圈=${mirror.appliedVisibility?.escapeRing} " +
            "箭头=${mirror.appliedVisibility?.targetArrows}(缓冲=${mirror.appliedArrowBuffer}) " +
            "光点=${mirror.appliedVisibility?.targetDots}"
    }

    /**
     * 往一个宇宙世界里挂上导航球的各层（幂等）。
     *
     * 每扇窗 6 个实体：准星、逃逸圈、箭头 ×2（双缓冲）、光点、预览圆。
     *
     * @param world 宇宙世界根实体（已挂进 content）
     * @return 成功（或已经挂过）返回 `true`；实体建不出来返回 `false`
     */
    fun attach(world: Entity): Boolean {
        if (mirrors.containsKey(world)) return true
        return runCatching {
                val reticle =
                    ModelEntity(mesh = reticleMesh, material = reticleMaterial).apply {
                        setName("NavSphereReticleInWindow")
                    }
                val ring =
                    ModelEntity(mesh = ringMesh, material = ringMaterial).apply {
                        setName("NavSphereEscapeRingInWindow")
                    }
                val arrows =
                    arrowsMeshes.mapIndexed { index, mesh ->
                        ModelEntity(mesh = mesh, material = targetMaterial).apply {
                            setName("NavSphereTargetArrowsInWindow#$index")
                        }
                    }
                val dots =
                    ModelEntity(mesh = dotsMesh, material = targetMaterial).apply {
                        setName("NavSphereTargetDotsInWindow")
                    }
                val preview =
                    ModelEntity(mesh = previewMesh, material = targetMaterial).apply {
                        setName("NavSphereTargetVisiblePreviewInWindow")
                    }
                // 先按"不显示"挂上：第一帧 [render] 会按真实状态点亮，
                // 否则开窗瞬间会在世界的默认位置闪一下
                val entities = listOf(reticle, ring, dots, preview) + arrows
                entities.forEach { entity ->
                    entity.components[ModelComponent::class.java]?.isVisible = false
                    world.addChild(entity)
                }
                mirrors[world] =
                    Mirror(
                        world = world,
                        reticle = reticle,
                        ring = ring,
                        arrows = arrows,
                        dots = dots,
                        preview = preview,
                    )
                Log.i(
                    TAG_NAV_SPHERE_PORTAL,
                    "NAV: 窗外侧导航球已挂上一扇窗（累计 ${mirrors.size} 扇 × ${entities.size} 层）",
                )
                true
            }
            .onFailure { error ->
                if (!failureLogged) {
                    failureLogged = true
                    Log.w(
                        TAG_NAV_SPHERE_PORTAL,
                        "NAV: 窗外侧导航球建立失败（窗外看不到球面线条）-> " +
                            "${error.javaClass.simpleName}: ${error.message}",
                    )
                }
            }
            .getOrDefault(false)
    }

    /**
     * 写一帧的态（所有已挂的世界一起写）。
     *
     * 参数为 `null` 时把两条线都隐藏，但**不摘实体**：摘挂会让平台重走一遍资源绑定，
     * 而这个开关会随 `hud hide` 反复拨。
     *
     * @param state 本帧的导航球渲染态；`null` = 不画
     */
    fun render(state: NavSphereRenderState?) {
        if (mirrors.isEmpty()) return
        val radiusM = NavSphereSpec.clampRadius(state?.radiusM ?: NavSphereSpec.DEFAULT_RADIUS_M)
        val scale = Vector3(radiusM, radiusM, radiusM)
        // 准星 = 飞船自身位姿 ⇒ `Δ`；逃逸圈轴在天球坐标 ⇒ 圈的朝向 = `R`（ADR-0015 §4.3）。
        // 两个四元数**必须分开**：窗外那条圈乘了天球旋转，球面上这条漏乘就是 BUG-0034。
        val modelQuat = state?.modelAttitude?.toSdkQuat() ?: Quat.identity()
        val skyQuat = state?.skyRotation?.toSdkQuat() ?: Quat.identity()
        // 目标光点层的旋转与逃逸圈**可以不同**：贴地带的 `skyRotation` 是 `R_ground`（窗外星空
        // 跟地平线走），而光点必须与准星同基（`Δ` 蕴含 `R_flight`）。默认两者相等，
        // 见 `NavSphereRenderState.targetSkyRotation`（2026-12-14 需求 1）。
        val targetQuat = state?.targetSkyRotation?.toSdkQuat() ?: skyQuat
        val visible = restrict(navSphereLayerVisibility(state))
        val centerM = state?.centerM

        mirrors.values.forEach { mirror ->
            val worldPosition =
                mirror.world.components[TransformComponent::class.java]?.position
            if (worldPosition != null && centerM != null) {
                // 局部位置 = 球心 − 世界根位置（世界根就在窗心上，窗挪了这里自动跟上）
                val local =
                    (centerM - Vec3(worldPosition.x, worldPosition.y, worldPosition.z)).toVector3()
                runCatching {
                    // 各层共用同一份局部位置与缩放，只有朝向分两类：
                    // `Δ` = 船体绑定的（准星 / 箭头 ×2 / 预览圆），`R` = 天球绑定的（逃逸圈 / 光点）
                    (listOf(mirror.reticle, mirror.preview) + mirror.arrows).forEach { entity ->
                        entity.components[TransformComponent::class.java]?.let { transform ->
                            transform.setPosition(local)
                            transform.setQuaternion(modelQuat)
                            transform.setScaleVector(scale)
                        }
                    }
                    // 逃逸圈：`skyQuat`
                    mirror.ring.components[TransformComponent::class.java]?.let { transform ->
                        transform.setPosition(local)
                        transform.setQuaternion(skyQuat)
                        transform.setScaleVector(scale)
                    }
                    // 光点层：`targetQuat`（默认与 `skyQuat` 相同，贴地带两者不同）
                    mirror.dots.components[TransformComponent::class.java]?.let { transform ->
                        transform.setPosition(local)
                        transform.setQuaternion(targetQuat)
                        transform.setScaleVector(scale)
                    }
                }.onFailure { error ->
                    Log.w(
                        TAG_NAV_SPHERE_PORTAL,
                        "NAV: 窗外侧导航球写变换失败 -> ${error.javaClass.simpleName}: ${error.message}",
                    )
                }
            }
            applyVisibility(mirror, visible)
        }
    }

    /** 世界被摘掉时调用（实体随世界一起消失，这里只丢引用）。 */
    fun detach(world: Entity) {
        mirrors.remove(world)
    }

    /** 丢掉全部引用（不释放共用网格 / 材质；它们属于 [NavSphereRig]）。 */
    fun close() {
        mirrors.clear()
    }

    /**
     * 写各层的可见性。
     *
     * 逐帧写 `isVisible` 会让平台反复走一遍渲染资源绑定，所以只在值变化时写。
     *
     * 箭头是**双缓冲**：可见性还取决于"此刻哪份缓冲是房间侧在显示的那份"
     * （见 [Mirror.appliedArrowBuffer]）—— 缓冲一换就必须重写，否则窗外会停在旧箭头。
     *
     * @param mirror 一扇窗的镜像
     * @param visible 本帧整套可见性（数据类整体比较，见 [Mirror.appliedVisibility]）
     */
    private fun applyVisibility(mirror: Mirror, visible: NavSphereLayerVisibility) {
        val arrowBuffer = activeArrowBuffer()
        if (mirror.appliedVisibility == visible && mirror.appliedArrowBuffer == arrowBuffer) return
        mirror.appliedVisibility = visible
        mirror.appliedArrowBuffer = arrowBuffer
        val targets =
            listOf(
                mirror.reticle to visible.reticle,
                mirror.ring to visible.escapeRing,
                mirror.dots to visible.targetDots,
                mirror.preview to visible.targetVisiblePreview,
            )
        targets.forEach { (entity, isVisible) ->
            runCatching { entity.components[ModelComponent::class.java]?.isVisible = isVisible }
        }
        // 箭头：只有"当前缓冲"那份可见；两份都写，切换同帧完成
        mirror.arrows.forEachIndexed { index, entity ->
            val isVisible = visible.targetArrows && index == arrowBuffer
            runCatching { entity.components[ModelComponent::class.java]?.isVisible = isVisible }
        }
    }
}

/** 日志标签：与其余模块共用，方便一次筛出整条链路。 */
private const val TAG_NAV_SPHERE_PORTAL = "SpaceTraveler"
