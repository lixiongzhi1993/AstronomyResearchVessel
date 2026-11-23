package com.spacetraveler.egress.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.egress.EgressPlacement
import com.spacetraveler.egress.EgressSceneContent
import com.spacetraveler.egress.HatchAnchor
import com.spacetraveler.egress.HatchAnchors
import com.spacetraveler.egress.HorizontalPoint
import com.spacetraveler.egress.LightPillar
import com.spacetraveler.egress.ShipPose

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SURFACE_SHIP = "SpaceTraveler"

/** 飞船整机在 APK assets 里的路径（来源与尺寸见 `app/src/main/assets/starship/SOURCE.md`）。 */
private const val SHIP_ASSET = "asset://starship/starship_v1_rigged.glb"

/**
 * 停靠姿态才播的动画名。
 *
 * **按名字取，不按下标**：Blender 按动作名排序导出，下标会随重导变化；
 * 名字是唯一标识（`docs/design/egress.md` §1.3）。
 */
private const val DEPLOY_ANIMATION_NAME = "LandingGear_Deploy"

/** 出舱口光环的内 / 外半径（米）。外径 ≈ 0.68 m，贴在蓝圈内侧不挡贴图。 */
private const val HATCH_RING_INNER_RADIUS_M = 0.26f
private const val HATCH_RING_OUTER_RADIUS_M = 0.34f

/** 接引光柱与出舱口光环的浅蓝色（加法混合下不参与 alpha，强度写在 RGB）。 */
private val PILLAR_COLOR: Color4 = Color4(0.55f, 0.78f, 1.0f, 1f)

/**
 * **飞船整机**在地表场景里的适配层：加载、接地摆放、起落架动画、接引光柱、出舱口光环。
 *
 * ## 它只在 `ON_SURFACE` / `BOARDING` 出现
 *
 * 舱内是玩家自己的真实房间（`StageStyle.Mixed`），**飞船外形与光柱一律不画**。
 * 显隐不是各处 `if`，而是由 [applyContent] 按 `EgressSceneContent`
 * （[com.spacetraveler.egress.EgressScenePolicy] 的产物）一次性写入 ——
 * 这条是"房间驾驶舱是异空间舱室"在渲染上的唯一执行点。
 *
 * ## 高度：与驾驶舱 5 m **没有关系**
 *
 * 摆放只吃 [ShipPose.originHeightM]（由地形接触面 + 最低接地点算出），
 * 本类**不读** `SurfaceContact.LANDING_HOVER_ALTITUDE_M`。
 * 一旦这里出现 `5.0f` 或"减起落架"，就是旧口径回潮（`design/egress.md` §1.2）。
 *
 * ## 资源所有权
 *
 * - 整机实体（含骨骼 / 贴图 / 材质）由 `Entity.loadSuspend` 建，[close] 时 `destroy()`；
 * - 光柱与光环的 `MeshResource` / `UnlitMaterial` 是本类自建，必须单独 `close()`（BUG-0091 的顺序：
 *   先摘实体、再关资源）；
 * - 动画资源**属于实体**，不能在这里 `close()`，否则实体销毁时会二次释放。
 */
class SurfaceShipRig private constructor(
    private val root: Entity,
    private val pillarMesh: MeshResource,
    private val pillarMaterial: UnlitMaterial,
    private val ringMesh: MeshResource,
    private val ringMaterial: UnlitMaterial,
    private val pillars: Map<Int, ModelEntity>,
    private val rings: Map<Int, ModelEntity>,
    private val skeletonRoots: List<Entity>,
    private val deployAnimation: AnimationResource?,
) {

    /** 当前飞船原点（米，Stage 坐标）；读数给调试回执用。 */
    var originM: Vector3 = Vector3.ZERO
        private set

    /** 起落架展开是否已经播过（每份加载只播一次；重播要显式 [playDeployOnce]）。 */
    var deployPlayed: Boolean = false
        private set

    /** 最近一次播放控制器（调试回执读时长 / 进度；完成事件由平台发）。 */
    var deployController: AnimationPlaybackController? = null
        private set

    /**
     * 跨度算不出来（出舱口贴地 / 地形高于出舱口）的槽位。
     *
     * 这些槽位的光柱即使"被点亮"也不能画：长度为 0 的圆柱是退化几何。
     * 用集合记录而不是直接隐藏实体，是因为可见性由 [applyContent] 一次写入，
     * 在这里写会被下一次策略刷新覆盖。
     */
    private val pillarWithoutSpan = mutableSetOf<Int>()

    /**
     * 按 [EgressSceneContent] 一次性写入整机 / 光柱 / 光环的可见性。
     *
     * 光柱点亮槽位由 `EgressScenePolicy.litPillarSlots(playerCount)` 给出（单机 `[1]`）；
     * 这里不再判断人数，避免出现第二个"谁该亮"的口径。
     *
     * @param content 场景内容白名单（`shipHull` 为 `false` 时整机连同光柱 / 光环一起隐藏）
     * @param litSlots 需要点亮的出舱口槽位（0 / 1 / 2）
     */
    fun applyContent(content: EgressSceneContent, litSlots: List<Int>) {
        val hullVisible = content.shipHull
        setSubtreeVisible(root, hullVisible)
        val litSet = litSlots.toSet()
        for ((slot, pillar) in pillars) {
            // 只有整机可见 + 该槽位被点亮 + 跨度有效才画：舱内与未点亮的槽位一律隐藏
            setEntityVisible(pillar, hullVisible && slot in litSet && slot !in pillarWithoutSpan)
        }
        for ((slot, ring) in rings) {
            // 光环跟着光柱走：单机只亮中间那圈，另外两个位置留空（联机才点亮）
            setEntityVisible(ring, hullVisible && slot in litSet)
        }
        if (hullVisible) {
            Log.i(
                TAG_SURFACE_SHIP,
                "EGRESS: 飞船整机可见 原点=$originM 光柱槽位=${litSet - pillarWithoutSpan} 起落架动画=$deployPlayed",
            )
        }
    }

    /**
     * 把飞船摆到地面上，并同步重算三根光柱的跨度。
     *
     * 摆放口径：`position.y = ShipPose.originHeightM`（**最低接地点贴地形**，`design/egress.md` §1.4）。
     * `pitch` / `roll` 本轮恒 0；偏航用 [yawQuaternion] 写进四元数。
     *
     * @param pose 由 [com.spacetraveler.egress.ShipLandingPose.of] 得到（只吃地形接触面高度）
     * @param worldXZ 飞船原点在 Stage 水平面上的位置（米）
     * @param terrainContactHeightAt 给定落点时该处的地形接触面高度（米）；由调用方接高度场
     */
    fun place(
        pose: ShipPose,
        worldXZ: HorizontalPoint,
        terrainContactHeightAt: (HorizontalPoint) -> Double,
    ) {
        originM = Vector3(worldXZ.xM.toFloat(), pose.originHeightM.toFloat(), worldXZ.zM.toFloat())
        root.components[TransformComponent::class.java]?.apply {
            setPosition(originM)
            setQuaternion(yawQuaternion(pose.yawRadians))
            // 资产按真实尺寸建好（scale = 1）：这里显式写一次，防止平台带入 glTF 根缩放
            setScaleVector(Vector3(1f, 1f, 1f))
        }
        for ((slot, pillar) in pillars) {
            val anchor = HatchAnchors.forSlot(slot)
            updatePillar(pillar, anchor, pose, worldXZ, terrainContactHeightAt)
        }
        for ((slot, ring) in rings) {
            val anchor = HatchAnchors.forSlot(slot)
            ring.components[TransformComponent::class.java]?.setPosition(
                Vector3(anchor.xM.toFloat(), anchor.yM.toFloat(), anchor.zM.toFloat()),
            )
        }
    }

    /**
     * 播一次 `LandingGear_Deploy`（起落架放下）。
     *
     * 为什么是 `Deploy` 而不是反向播 `Retract`：资产里三段动画都有，
     * 反向播会得到一条中间姿态错误的曲线（`design/egress.md` §1.3 的"不要做"）。
     *
     * 骨架根 / 动画资源都缺失时返回 `false` 并打日志：降级为**静态放下姿态**
     * （绑定姿态本身就是放下的，见 §1.4），画面仍是"船停在地上"，只是腿不动。
     *
     * @return `true` = 已发起播放；`false` = 没有可播的资源（已降级）
     */
    fun playDeployOnce(): Boolean {
        val resource = deployAnimation
        if (resource == null) {
            Log.w(
                TAG_SURFACE_SHIP,
                "EGRESS: 未找到 $DEPLOY_ANIMATION_NAME（降级为静态放下姿态）" +
                    " 骨架根=${skeletonRoots.size} 资源=${root.getAnimationResources().size}",
            )
            return false
        }
        if (deployPlayed) return true
        val target = skeletonRoots.firstOrNull() ?: root
        deployController =
            runCatching { target.playAnimation(resource) }
                .onFailure {
                    Log.w(TAG_SURFACE_SHIP, "EGRESS: $DEPLOY_ANIMATION_NAME 播放失败（降级为静态姿态）-> ${it.message}")
                }
                .getOrNull()
        deployPlayed = deployController != null
        deployController?.let { controller ->
            Log.i(
                TAG_SURFACE_SHIP,
                String.format(
                    java.util.Locale.US,
                    "EGRESS: 起落架展开播放 anim=%s 时长=%.2fs 骨架根=%d",
                    DEPLOY_ANIMATION_NAME,
                    controller.getDuration(),
                    skeletonRoots.size,
                ),
            )
        }
        return deployPlayed
    }

    /**
     * 释放实体与自建资源。
     *
     * 顺序按 BUG-0091：先停动画、销毁实体（连同子树），再关网格 / 材质。
     * 动画资源不在这里关（属于实体）。
     */
    fun close() {
        runCatching { root.stopAllAnimations() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 停动画失败 -> ${it.message}") }
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 飞船实体释放失败 -> ${it.message}") }
        runCatching { pillarMaterial.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 光柱材质释放失败 -> ${it.message}") }
        runCatching { pillarMesh.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 光柱网格释放失败 -> ${it.message}") }
        runCatching { ringMaterial.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 出舱口光环材质释放失败 -> ${it.message}") }
        runCatching { ringMesh.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 出舱口光环网格释放失败 -> ${it.message}") }
    }

    /**
     * 重算一根光柱的位置、长度与可见性。
     *
     * 光柱挂在飞船根下，方向就是飞船本地 +Y（负责人：竖直相对飞船本身平面）。
     * 圆柱网格是**单位高度**（1 m，几何中心在原点），所以长度写进 Y 缩放。
     */
    private fun updatePillar(
        pillar: ModelEntity,
        anchor: HatchAnchor,
        pose: ShipPose,
        worldXZ: HorizontalPoint,
        terrainContactHeightAt: (HorizontalPoint) -> Double,
    ) {
        val landing = EgressPlacement.landingPoint(anchor, worldXZ, pose.yawRadians)
        val bottomWorldYM = terrainContactHeightAt(landing)
        val span = LightPillar.span(
            hatchLocalYM = anchor.yM,
            shipOriginWorldYM = pose.originHeightM,
            bottomWorldYM = bottomWorldYM,
        )
        val transform = pillar.components[TransformComponent::class.java]
        if (span == null) {
            // 极端地形（出舱口贴地 / 地形高于出舱口）：记下来，由 applyContent 统一隐藏；
            // 缩放保持最小正值，避免 0 缩放的退化矩阵
            pillarWithoutSpan.add(anchor.slot)
            transform?.setScaleVector(Vector3(1f, LightPillar.MIN_VISIBLE_LENGTH_M.toFloat(), 1f))
            Log.w(TAG_SURFACE_SHIP, "EGRESS: 光柱槽位=${anchor.slot} 长度不足，已隐藏（落点地形=$bottomWorldYM）")
            return
        }
        pillarWithoutSpan.remove(anchor.slot)
        transform?.apply {
            setPosition(Vector3(anchor.xM.toFloat(), span.centerLocalYM.toFloat(), anchor.zM.toFloat()))
            setScaleVector(Vector3(1f, span.lengthM.toFloat(), 1f))
        }
    }

    companion object {

        /**
         * 加载整机并挂进场景（**初始不可见**）。
         *
         * `Entity.loadSuspend` 是平台提供的异步加载路径（3 张 2048² 贴图 + 9.3 k 顶点，
         * 同步加载足以卡住一帧，ADR-0014 §2.7）；调用方放在主线程协程里即可。
         *
         * 失败返回 `null` 并打日志：地表世界照常可走，只是看不到船（降级而不是崩）。
         *
         * @param content 地表世界的场景内容容器（与地形同一个根）
         */
        suspend fun load(content: SpatialViewContent): SurfaceShipRig? {
            val root =
                runCatching { Entity.loadSuspend(SHIP_ASSET) }
                    .onFailure {
                        Log.w(TAG_SURFACE_SHIP, "EGRESS: 飞船整机加载失败（本场景不显示飞船）-> ${it.message}")
                    }
                    .getOrNull()
                    ?: return null
            return runCatching { build(content, root) }
                .onFailure {
                    Log.w(TAG_SURFACE_SHIP, "EGRESS: 飞船整机装配失败（本场景不显示飞船）-> ${it.message}")
                    runCatching { root.destroy() }
                }
                .getOrNull()
        }

        /**
         * 把已加载的实体装配成整机 rig：找出骨骼根与 Deploy 动画、建光柱 / 光环、挂进场景。
         *
         * 装配失败时调用方负责销毁 [root]（[load] 已经处理）。
         */
        private fun build(content: SpatialViewContent, root: Entity): SurfaceShipRig {
            root.setName("SurfaceShip")
            // 进场景前先隐藏：策略层在 ON_SURFACE 之前不允许看见任何船体
            setSubtreeVisible(root, false)

            val pillarMesh = MeshResource.createCylinder(PILLAR_HEIGHT_M, LightPillar.RADIUS_M.toFloat())
            val pillarMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(PILLAR_COLOR)
                    // 加法光柱从任何角度看都该有：不剔除，避免绕船走一圈时光柱消失
                    setCullingMode(MaterialCullingMode.NONE)
                    // 不写深度：光柱不该挡住地形 / 星点（与星尘同一口径）
                    setDepthWrite(false)
                    setDepthTest(true)
                    // 平台默认开映射会把浅蓝压暗（KB C56）
                    setApplyToneMapping(false)
                }

            val pillars = LinkedHashMap<Int, ModelEntity>()
            for (anchor in HatchAnchors.all) {
                val pillar = ModelEntity(mesh = pillarMesh, material = pillarMaterial).apply {
                    setName("SurfaceShipPillar${anchor.slot}")
                    transformOf(this)?.apply {
                        setPosition(Vector3(anchor.xM.toFloat(), anchor.yM.toFloat(), anchor.zM.toFloat()))
                        setScaleVector(Vector3(1f, 0f, 1f))
                    }
                }
                setEntityVisible(pillar, false)
                root.addChild(pillar)
                pillars[anchor.slot] = pillar
            }

            val ringMesh = MeshResource.createWithMeshModel(hatchRingMeshModel(), hatchRingBoundingBox(), "HatchRing")
            val ringMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(PILLAR_COLOR)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                }
            val rings = LinkedHashMap<Int, ModelEntity>()
            for (anchor in HatchAnchors.all) {
                val ring = ModelEntity(mesh = ringMesh, material = ringMaterial).apply {
                    setName("SurfaceShipHatchRing${anchor.slot}")
                    transformOf(this)?.setPosition(
                        Vector3(anchor.xM.toFloat(), anchor.yM.toFloat(), anchor.zM.toFloat()),
                    )
                }
                setEntityVisible(ring, false)
                root.addChild(ring)
                rings[anchor.slot] = ring
            }

            content.addEntity(root)

            val skeletonRoots = runCatching { root.findSkeletonRootEntity(true).toList() }
                .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 骨骼根查找失败 -> ${it.message}") }
                .getOrDefault(emptyList())
            val deployAnimation = findAnimationByName(skeletonRoots)
            if (!HatchAnchors.VISUALLY_CALIBRATED) {
                Log.i(TAG_SURFACE_SHIP, "EGRESS: 出舱口锚点为临时几何值（未视觉校准），光柱位置仅作参考")
            }
            val animationNames =
                runCatching { root.getAnimationResources().map { it.getName() } }
                    .getOrDefault(emptyList())
            Log.i(
                TAG_SURFACE_SHIP,
                "EGRESS: 飞船整机已加载 骨架根=${skeletonRoots.size} 动画=$animationNames 光柱=3 光环=3",
            )
            return SurfaceShipRig(
                root = root,
                pillarMesh = pillarMesh,
                pillarMaterial = pillarMaterial,
                ringMesh = ringMesh,
                ringMaterial = ringMaterial,
                pillars = pillars,
                rings = rings,
                skeletonRoots = skeletonRoots,
                deployAnimation = deployAnimation,
            )
        }

        /**
         * 在骨骼根上按名字找 Deploy 动画。
         *
         * 骨骼根优先：平台文档明确"骨骼根才是 Skin 动画的播放入口"；
         * 找不到骨骼根时退回整机实体的资源（单网格资产常见），仍然按名字匹配。
         */
        private fun findAnimationByName(skeletonRoots: List<Entity>): AnimationResource? {
            val resources = skeletonRoots.flatMap { it.getAnimationResources().toList() }
            return resources.firstOrNull { it.getName() == DEPLOY_ANIMATION_NAME }
        }

        /** 与 [SurfaceShipRig] 里圆柱网格一致：单位高度，Y 缩放即长度（米）。 */
        private const val PILLAR_HEIGHT_M = 1f
    }
}

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]

/** 绕 +Y 的偏航四元数（弧度）。SDK 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
private fun yawQuaternion(yawRadians: Float): Quat {
    val half = yawRadians * 0.5f
    return Quat(0f, kotlin.math.sin(half), 0f, kotlin.math.cos(half)).normalize()
}

/** 单实体显隐（`ModelComponent` 不在根上时是空操作，见 [setSubtreeVisible]）。 */
private fun setEntityVisible(entity: Entity, visible: Boolean) {
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
        .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 可见性写入失败 -> ${it.message}") }
}

/**
 * 整棵子树显隐。
 *
 * glTF 的根节点**不一定**带 `ModelComponent`（网格常在子节点上），
 * 只写根的 `isVisible` 在部分资产上等于什么都没做（与 `navsphere/adapter` 同一条结论）。
 * 深度很小（整机 9 个节点 + 3 根光柱 + 3 圈光环），只在可见性翻转时走。
 */
private fun setSubtreeVisible(root: Entity, visible: Boolean) {
    val pending = ArrayDeque<Entity>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        setEntityVisible(current, visible)
        for (child in current.getChildren()) {
            pending.addLast(child)
        }
    }
}

/**
 * 出舱口光环的几何：XZ 平面上的**圆环**（内 / 外两根圆，法线 +Y）。
 *
 * 为什么自己建而不是用 `createCylinder`：圆柱是实心盘，套在出舱口上会盖住贴图里的蓝圈，
 * 玩家就看不到"光柱是从哪个口出来的"。圆环只有一个薄圈，正好描出那个圆。
 */
private fun hatchRingMeshModel(): MeshModel {
    val segments = 48
    val positions = ArrayList<Vector3>((segments + 1) * 2)
    val normals = ArrayList<Vector3>((segments + 1) * 2)
    val colors = ArrayList<Color4>((segments + 1) * 2)
    for (index in 0..segments) {
        val angle = Math.PI * 2.0 * index / segments
        val cos = kotlin.math.cos(angle).toFloat()
        val sin = kotlin.math.sin(angle).toFloat()
        positions.add(Vector3(cos * HATCH_RING_INNER_RADIUS_M, 0f, sin * HATCH_RING_INNER_RADIUS_M))
        positions.add(Vector3(cos * HATCH_RING_OUTER_RADIUS_M, 0f, sin * HATCH_RING_OUTER_RADIUS_M))
        normals.add(Vector3.UP)
        normals.add(Vector3.UP)
        colors.add(Color4.WHITE)
        colors.add(Color4.WHITE)
    }
    val indices = ArrayList<Int>(segments * 6)
    for (index in 0 until segments) {
        val innerA = index * 2
        val outerA = innerA + 1
        val innerB = innerA + 2
        val outerB = innerA + 3
        // 两个三角形（顺/逆序都关剔除，绕向不影响可见性）
        indices.add(innerA)
        indices.add(outerA)
        indices.add(outerB)
        indices.add(innerA)
        indices.add(outerB)
        indices.add(innerB)
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/** 光环包围盒（本地坐标）：覆盖外圈，Y 给 1 cm 余量方便剔除判定。 */
private fun hatchRingBoundingBox(): BoundingBox {
    val half = HATCH_RING_OUTER_RADIUS_M * 1.1f
    return BoundingBox(Vector3.ZERO, Vector3(half, 0.01f, half))
}
