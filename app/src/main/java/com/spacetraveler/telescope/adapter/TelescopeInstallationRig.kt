package com.spacetraveler.telescope.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.telescope.TelescopeApertureGeometry
import com.spacetraveler.telescope.TelescopeInstallPlacement
import com.spacetraveler.telescope.TelescopeInstallation
import com.spacetraveler.telescope.TelescopeMountScale
import com.spacetraveler.telescope.TelescopeStandPort
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.FrameMaterialPalette
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.PortholeSurface
import com.spacetraveler.window.render.RealPortholeUniverse
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.buildSphericalCapBezel
import com.spacetraveler.window.shape.buildSphericalCapPorthole
import com.spacetraveler.window.shape.SPHERICAL_CAP_DEFAULT_RING_COUNT
import com.spacetraveler.window.shape.SPHERICAL_CAP_DEFAULT_SEGMENT_COUNT
import com.spacetraveler.window.shape.sphericalCapTessellation
import java.util.Locale

/**
 * 一套**已装好的望远镜**：整机 + 球冠舷窗 + 窗框 + 窗内的宇宙世界。
 *
 * ## 它解决的问题
 *
 * 望远镜不是"一个模型"，而是四样互相咬合的几何：整机（缩放 `s`）、俯仰轴高、
 * 球冠舷窗（`R` / `r` / `sag`）、窗内 Portal 世界。任何一样单独摆都会出现
 * "望远镜缩了、窗没缩"的错误，所以装配只走 [install] 一条路，全部由
 * [TelescopeInstallation] 一次解出来（施工图 §5.2）。
 *
 * ## 与既有舷窗系统的关系
 *
 * 这一扇是**专用第 7 扇**（施工图 §11-4 拍板）：玩家改不了它、它也不进注册表，
 * 所以它不在 `PortholeScene` 的管理范围内 —— 建 / 拆 / 世界注销都由本类自己配对完成。
 * 漏掉 `removeWorld` 就是 BUG-0027 那种"给死实体每帧写变换"的形态。
 *
 * @param assembly 装配根（整机原点 = 底座底面中心）
 * @param portholeRoot 舷窗局部系的根（位置 = 窗心，`+Z` 指向房间）
 * @param glass 球冠玻璃面（挂 `PortalComponent` 的那块）
 * @param bezel 窗框圈；材质创建失败时为 `null`（玻璃照常显示）
 * @param mount 整机关节装配
 * @param installation 求解结果（位置 / 朝向 / 球冠几何，供读数与调试用）
 * @param windowId 本扇窗在 `PortholeSpace` 里的 id（拆的时候拿它注销）
 */
@OptIn(ExperimentalSpatialApi::class)
class TelescopeInstallationRig private constructor(
    val assembly: Entity,
    val portholeRoot: Entity,
    val glass: PortholeSurface,
    val bezel: PortholeSurface?,
    val mount: TelescopeMountRig,
    override var installation: TelescopeInstallation,
    val windowId: Long,
    override val mountScale: TelescopeMountScale,
    /**
     * 建窗时用的宇宙实现（组合根注入）。
     *
     * 搬动时要用它"按新窗心重建窗内世界"：`createWorldAt` 把窗心拍进 `SkyRig` 那一刻的副本，
     * 只改实体变换的话，窗外内容仍然按旧窗心摆（星尘会留在原处）。留着这份引用，
     * 抓握层就不必认识 `PortholeSpace`（依赖方向仍是 组合根 → 两边）。
     */
    private val universe: RealPortholeUniverse? = null,
) : TelescopeStandPort {

    /** 窗内的宇宙世界是否已经挂上 Portal。`false` = 窗内只有玻璃色，是可接受的降级。 */
    var portalAttached: Boolean = false
        private set

    /** 整机当前是否放出（幂等写入用；装配出来即可见，所以初始 `true`）。 */
    private var summonVisible: Boolean = true

    /**
     * 整机当前是否放出（只读；`telescope status` 用）。
     *
     * 为什么需要这一行读数：收起时要同时关掉整机、目镜像面、支架屏三处，
     * 缺一处就是"机器没了、屏还浮在墙上"的残影（用户 2026-12-09 第 3 条）。
     * 三处的显隐都没有可观察副作用，只能靠读数回读。
     */
    val summoned: Boolean
        get() = summonVisible

    /**
     * 整机（含球冠舷窗、窗框、像面盘、支架屏、名字条）是否放出。
     *
     * hud-4 的「天文望远镜」收起时调 `false`：显隐写到**每个带网格的子实体**上
     * （`assembly` / `portholeRoot` 都是纯 `Entity()`，给它们写 `isVisible` 是空操作，
     * `TelescopeImageRig` / `TelescopePanelRig` 早踩过这条，见 BUG-0245 一类）。
     * 球冠玻璃额外要关 / 开窗内 `PortalComponent` —— 隐藏挡不住 Portal（BUG-0258）。
     *
     * 只改显隐、不销毁：拆装要走 [dispose]（会注销 Portal 世界），而"收起/放出"
     * 必须是可逆的 —— 每点一次按钮重建一台望远镜会掉帧且丢镜筒朝向。
     */
    fun setVisible(visible: Boolean) {
        if (summonVisible == visible) return
        summonVisible = visible
        // 隐藏挡不住 Portal（BUG-0258 的同一条）：球冠玻璃是"挂着 `PortalComponent` 的窗面"，
        // 只写 `isVisible` 时窗内那片天空 / 地形仍会在原位继续画 —— 收起望远镜却留下一块透视洞。
        // 所以收起时先 `enable = false`，放出时再开回来（没挂上 Portal 的降级形态照旧跳过）。
        runCatching {
            glass.entity.components[PortalComponent::class.java]?.enable = visible
        }.onFailure {
            Log.w(TAG, "TELESCOPE-INSTALL: 窗内 Portal enable=$visible 写入失败 -> ${it.message}")
        }
        var meshCount = 0
        for (root in listOf(assembly, portholeRoot)) {
            val pending = ArrayDeque<Entity>()
            pending.addLast(root)
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                val model = current.components[ModelComponent::class.java]
                if (model != null) {
                    model.isVisible = visible
                    meshCount += 1
                }
                current.getChildren().forEach { pending.addLast(it) }
            }
        }
        Log.i(TAG, "TELESCOPE-INSTALL: 整机${if (visible) "放出" else "收起"}（$meshCount 个网格实体）")
    }

    /**
     * 拆掉整套安装。
     *
     * 顺序是"先注销世界、再释放网格、最后销毁实体"：反过来的话 `PortholeSpace`
     * 会对已经销毁的实体继续写变换（BUG-0027 的形态）。
     *
     * @param universe 建世界时用的实现；`null` 表示当初就没挂上（不用注销）
     */
    fun dispose(universe: RealPortholeUniverse?) {
        if (portalAttached) {
            runCatching { universe?.removeWorld(windowId) }
                .onFailure { Log.w(TAG, "TELESCOPE-INSTALL: 注销宇宙世界失败 -> ${it.message}") }
            portalAttached = false
        }
        runCatching { glass.close() }.onFailure { Log.w(TAG, "TELESCOPE-INSTALL: 释放玻璃失败 -> ${it.message}") }
        runCatching { bezel?.close() }.onFailure { Log.w(TAG, "TELESCOPE-INSTALL: 释放窗框失败 -> ${it.message}") }
        runCatching { portholeRoot.destroy() }
        mount.detach()
        runCatching { assembly.destroy() }
    }

    private fun markPortalAttached() {
        portalAttached = true
    }

    // ────────────────────── 支架自锁定搬动（R5.3） ──────────────────────

    /**
     * 拖动预览：整机与球冠窗一起平移 [deltaM]（米，Stage 坐标）。
     *
     * 只写两个根实体的变换：整机的子实体（关节 / 镜筒 / 支架屏 / 名条）与
     * 球冠窗的子实体（玻璃 / 窗框）都在它们下面，跟着走；**不重建任何网格、不碰窗内宇宙**。
     * 60 Hz 拖动期间若改 `installation` 数据，`TelescopeAssemblyRig` 会以为机器换了位置，
     * 每帧重解像面 —— 那是松手才该发生的重力级操作。
     */
    override fun previewOffset(deltaM: DoubleVec3) {
        val base = installation
        writeAssemblyPose(base.assemblyPositionM + deltaM, base.assemblyRotation)
        writePortholePose(base.portholePositionM + deltaM, base.portholeRotation)
    }

    /** 取消预览：把两个根实体写回 [installation] 的位姿（松手没找到合法墙面时用）。 */
    override fun clearPreview() {
        val base = installation
        writeAssemblyPose(base.assemblyPositionM, base.assemblyRotation)
        writePortholePose(base.portholePositionM, base.portholeRotation)
    }

    /**
     * 提交一次搬动（松手且已解出合法墙面）。
     *
     * 顺序是"先摘旧宇宙、再写位姿、最后按新窗心重建宇宙"：
     * 反过来的话，旧 `SkyRig` 会在新位姿旁边继续摆自己的星尘（BUG-0027 的同类形态）。
     * 宇宙重建失败只降级成玻璃色，不阻止整机搬过去 —— 玩家看到的是"窗里没星空"，
     * 而不是"望远镜弹回原处"。
     */
    override fun commitRelocation(newInstallation: TelescopeInstallation): Boolean {
        if (portalAttached) {
            runCatching { universe?.removeWorld(windowId) }
                .onFailure { Log.w(TAG, "TELESCOPE-RELOCATE: 注销旧宇宙世界失败 -> ${it.message}") }
            portalAttached = false
        }
        installation = newInstallation
        val wroteAssembly = writeAssemblyPose(newInstallation.assemblyPositionM, newInstallation.assemblyRotation)
        val wrotePorthole = writePortholePose(newInstallation.portholePositionM, newInstallation.portholeRotation)
        val world =
            universe?.let { portalUniverse ->
                runCatching {
                        portalUniverse.createWorldAt(
                            windowId = windowId,
                            anchorWorldM = newInstallation.portholePositionM.toSdkVector(),
                            viewport = null,
                        )
                    }
                    .onFailure { Log.w(TAG, "TELESCOPE-RELOCATE: 新宇宙世界创建失败（窗内退回玻璃色）-> ${it.message}") }
                    .getOrNull()
            }
        if (world != null) {
            runCatching {
                    val component = PortalComponent(world)
                    component.allowClipping = false
                    // 收起状态下搬动：新组件默认是开的，必须按当前显隐补一次（否则收起也透出星空）
                    component.enable = summonVisible
                    glass.entity.components.set(component)
                    markPortalAttached()
                    Log.i(TAG, "TELESCOPE-RELOCATE: 窗内宇宙已按新窗心重建（Portal enable=$summonVisible）")
                }
                .onFailure {
                    Log.w(TAG, "TELESCOPE-RELOCATE: Portal 重挂失败（窗内只有玻璃色）-> ${it.message}")
                    runCatching { universe?.removeWorld(windowId) }
                }
        }
        return wroteAssembly || wrotePorthole
    }

    /** 写装配根位姿；没有变换组件（实体已销毁）时返回 `false`。 */
    private fun writeAssemblyPose(positionM: DoubleVec3, rotation: DoubleQuat): Boolean =
        runCatching {
                val transform = assembly.components[TransformComponent::class.java] ?: return false
                transform.setPosition(positionM.toSdkVector())
                transform.setQuaternion(rotation.toSdkQuat())
                true
            }
            .onFailure { Log.w(TAG, "TELESCOPE-RELOCATE: 装配根位姿写入失败 -> ${it.message}") }
            .getOrDefault(false)

    /** 写球冠窗根位姿；没有变换组件时返回 `false`。 */
    private fun writePortholePose(positionM: DoubleVec3, rotation: DoubleQuat): Boolean =
        runCatching {
                val transform = portholeRoot.components[TransformComponent::class.java] ?: return false
                transform.setPosition(positionM.toSdkVector())
                transform.setQuaternion(rotation.toSdkQuat())
                true
            }
            .onFailure { Log.w(TAG, "TELESCOPE-RELOCATE: 舷窗根位姿写入失败 -> ${it.message}") }
            .getOrDefault(false)

    companion object {

        /**
         * 本扇窗在 `PortholeSpace` 里的 id。
         *
         * 取一个远离注册表自增区间的大数：舷窗记录 id 由 1 递增（`PortholeRegistry`），
         * 正常使用到不了 9001；万一将来撞了，`createWorldAt` 会共用同一个世界根
         * （ADR-0017 共享世界），不会崩，但那两扇窗的星尘预算会互相影响。
         */
        const val WINDOW_ID: Long = 9001L

        /** 窗框径向宽度（米）：比既有舷窗边框略宽，因为球冠边缘要压住曲面。 */
        const val BEZEL_WIDTH_M: Double = 0.035

        /** 窗框伸进房间的深度（米）：够薄，不挡目镜视线。 */
        const val BEZEL_FRONT_M: Double = 0.020

        /** 窗框埋进墙里的深度（米）：只是让侧面不漏光，不求穿过整堵墙。 */
        const val BEZEL_BACK_M: Double = 0.060

        /** 窗心到墙边的最小留边（米）：比窗缘再宽一点，保证整圈窗框都在墙内。 */
        const val WALL_MARGIN_M: Float = 0.05f

        /**
         * 在墙面上装一套望远镜。
         *
         * ## 摆放点位怎么选
         *
         * 取**玩家眼睛在墙面上的投影**（只取水平位置），再夹进墙面矩形。理由是：
         * 望远镜是给"站着的那个人"用的，摆在墙正中会离玩家半间房远、目镜够不着。
         *
         * @param content 场景内容容器
         * @param wallFrame 承载墙面（舷窗与望远镜共用它的法线与尺寸）
         * @param eyePositionM 眼位（Stage 坐标，米）；`y` 是眼高、`x/z` 决定水平位置
         * @param universe 窗内宇宙的实现；`null` 时只建玻璃、不挂 Portal
         * @param windowId 窗 id（默认 [WINDOW_ID]，测试可注入）
         * @return 装好的 rig；墙面太小 / 整机加载失败时返回 `null`（Stage 照常运行）
         */
        suspend fun install(
            content: SpatialViewContent,
            wallFrame: PlaneFrame,
            eyePositionM: Vec3,
            universe: RealPortholeUniverse?,
            windowId: Long = WINDOW_ID,
            avoidWallPolygons: List<List<Point2>> = emptyList(),
            preparedMeshes: com.spacetraveler.window.render.WindowMeshTransfer<com.pico.spatial.core.ecs.resource.MeshResource>? = null,
            stillCurrent: () -> Boolean = { true },
        ): TelescopeInstallationRig? {
            val mountScale = TelescopeMountScale.forEyeHeight(eyePositionM.y.toDouble())

            // 先解一次球冠，拿到**这一档眼高真正会用到**的窗缘半径：
            // 墙面留边必须按它算，而不是按"窗口上限" 1.10 m 算 ——
            // 否则 2 m 宽的墙上会把锚点无条件夹到墙心（窗明明放得下）。
            val expectedRimRadiusM =
                runCatching {
                    TelescopeApertureGeometry.solve(
                        distanceM = mountScale.apertureDistanceM,
                        objectiveRadiusM = mountScale.apertureRadiusM,
                        thetaDegrees = TelescopeInstallPlacement.POINTING_HALF_ANGLE_DEGREES,
                        maxRimRadiusM = TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M,
                    ).rimRadiusM
                }.getOrDefault(TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M)

            // 墙面上的锚点：玩家眼睛的墙面投影，只取水平方向；夹进墙面矩形留边。
            // 夹取规则抽在 `TelescopeInstallPlacement.clampWallAnchorX`（纯函数，有单测）：
            // 墙太窄时返回墙心 —— 这是 `noseWall` 为 null 退回 `bestWall` 小墙时的可见后果。
            val planePoint = wallFrame.toPlane(eyePositionM)
            val margin = wallMarginM(expectedRimRadiusM)
            // 已占区：真实舷窗外轮廓的 x 范围，向外扩"窗缘 + 窗框 + 安全余量"
            val occupiedSpans =
                avoidWallPolygons.mapNotNull { polygon ->
                    if (polygon.size < 3) {
                        null
                    } else {
                        val minX = polygon.minOf { it.x } - margin
                        val maxX = polygon.maxOf { it.x } + margin
                        minX..maxX
                    }
                }
            val clampedX =
                TelescopeInstallPlacement.chooseWallAnchorX(
                    desiredX = planePoint.x,
                    wallHalfWidthM = wallFrame.halfWidthM,
                    marginM = margin,
                    occupiedSpansX = occupiedSpans,
                )
                    ?: run {
                        Log.w(TAG, "TELESCOPE-INSTALL: 这面墙被真实舷窗占满，放不下球冠窗（换墙）")
                        return null
                    }
            if (occupiedSpans.isNotEmpty() && clampedX != planePoint.x) {
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "TELESCOPE-INSTALL: 锚点避开舷窗 x=%.3f→%.3f m（已占 %d 段）",
                        planePoint.x,
                        clampedX,
                        occupiedSpans.size,
                    ),
                )
            }
            val anchorOnWall = wallFrame.toWorld(Point2(clampedX, 0f))
            val normal = wallFrame.normalAxis

            val placement =
                runCatching {
                    TelescopeInstallPlacement.solve(
                        wallAnchorM = DoubleVec3(anchorOnWall.x.toDouble(), 0.0, anchorOnWall.z.toDouble()),
                        wallNormalIntoRoom = DoubleVec3(normal.x.toDouble(), 0.0, normal.z.toDouble()),
                        mountScale = mountScale,
                    )
                }.onFailure {
                    Log.w(TAG, "TELESCOPE-INSTALL: 摆放求解失败 -> ${it.message}")
                }.getOrNull()
                    ?: return null

            if (!placement.aperture.accepted) {
                // 不阻止安装：窗缘超限只说明这一档眼高的球冠会压到窗框，
                // 仍然画出来（读数会显示余量为负），否则玩家会以为望远镜没装上。
                Log.w(TAG, "TELESCOPE-INSTALL: 球冠超限 ${placement.aperture.describe(mountScale.apertureDistanceM)}")
            }
            Log.i(TAG, "TELESCOPE-INSTALL: ${placement.describe()}")

            // ① 整机：位置 / 朝向一起写，缩放由 rig 按 mountScale 写在同一层
            val assembly = Entity().setNameExt("TelescopeAssembly")
            runCatching {
                assembly.components[TransformComponent::class.java]?.let { transform ->
                    transform.setPosition(placement.assemblyPositionM.toSdkVector())
                    transform.setQuaternion(placement.assemblyRotation.toSdkQuat())
                }
            }.onFailure { Log.w(TAG, "TELESCOPE-INSTALL: 装配根位姿写入失败 -> ${it.message}") }

            val mount =
                TelescopeMountRig.load(content, assembly, mountScale)
                    ?: run {
                        Log.w(TAG, "TELESCOPE-INSTALL: 整机加载失败，本次不安装望远镜")
                        runCatching { assembly.destroy() }
                        return null
                    }

            // The room may have been rebuilt while loading the mount. Its old portal is closed.
            if (!stillCurrent()) {
                mount.detach()
                runCatching { assembly.destroy() }
                return null
            }

            // ② 舷窗根：位置 / 朝向来自同一份 placement
            val portholeRoot = Entity().setNameExt("TelescopePortholeRoot")
            runCatching {
                portholeRoot.components[TransformComponent::class.java]?.let { transform ->
                    transform.setPosition(placement.portholePositionM.toSdkVector())
                    transform.setQuaternion(placement.portholeRotation.toSdkQuat())
                }
            }.onFailure { Log.w(TAG, "TELESCOPE-INSTALL: 舷窗位姿写入失败 -> ${it.message}") }
            content.addRoomEntity(portholeRoot)

            // ③ 球冠玻璃网格。分段按**几何尺寸**算：窗缘翻倍后 48 段会看出多边形棱。
            val tessellation =
                runCatching {
                    sphericalCapTessellation(
                        capRadiusM = placement.aperture.capRadiusM,
                        rimRadiusM = placement.aperture.rimRadiusM,
                    )
                }.onFailure {
                    Log.w(TAG, "TELESCOPE-INSTALL: 分段求解失败，退回默认 -> ${it.message}")
                }.getOrNull()
            val ringCount = tessellation?.ringCount ?: SPHERICAL_CAP_DEFAULT_RING_COUNT
            val segmentCount = tessellation?.segmentCount ?: SPHERICAL_CAP_DEFAULT_SEGMENT_COUNT
            val cap =
                runCatching {
                    buildSphericalCapPorthole(
                        capRadiusM = placement.aperture.capRadiusM,
                        rimRadiusM = placement.aperture.rimRadiusM,
                        ringCount = ringCount,
                        segmentCount = segmentCount,
                    )
                }.onFailure {
                    Log.w(TAG, "TELESCOPE-INSTALL: 球冠网格生成失败 -> ${it.message}")
                }.getOrNull()
            if (cap == null) {
                runCatching { portholeRoot.destroy() }
                mount.detach()
                runCatching { assembly.destroy() }
                return null
            }
            Log.i(
                TAG,
                "TELESCOPE-INSTALL: 墙=" + String.format(Locale.US, "%.2fx%.2f m", wallFrame.halfWidthM * 2f, wallFrame.halfHeightM * 2f) +
                    " 锚点x=" + String.format(Locale.US, "%.3f m", clampedX) +
                    " 分段=径向$ringCount/周向$segmentCount 玻璃面=${cap.glass.size}",
            )

            // ④ 窗内的宇宙世界（与真实舷窗同一条 API）
            val portalWorld =
                if (universe != null) {
                    runCatching {
                        universe.createWorldAt(
                            windowId = windowId,
                            anchorWorldM = placement.portholePositionM.toSdkVector(),
                            viewport = null,
                        )
                    }.onFailure {
                        Log.w(TAG, "TELESCOPE-INSTALL: 宇宙世界创建失败（窗内退回玻璃色）-> ${it.message}")
                    }.getOrNull()
                } else {
                    null
                }

            val glassMaterial = universe?.faceMaterial ?: FrameMaterialPalette.detachedGlassMaterial()
            val glass =
                PortholeSurface.createSolidOrNull(
                    parent = portholeRoot,
                    name = "TelescopePortholeGlass",
                    returning = preparedMeshes,
                    triangles = cap.glass,
                    material = glassMaterial,
                ) ?: run {
                    Log.w(TAG, "TELESCOPE-INSTALL: 玻璃网格创建失败")
                    if (portalWorld != null) runCatching { universe?.removeWorld(windowId) }
                    runCatching { portholeRoot.destroy() }
                    mount.detach()
                    runCatching { assembly.destroy() }
                    return null
                }

            val bezel =
                runCatching {
                    PortholeSurface.createSolidOrNull(
                        parent = portholeRoot,
                        name = "TelescopePortholeBezel",
                        returning = preparedMeshes,
                        triangles =
                            buildSphericalCapBezel(
                                rimRadiusM = placement.aperture.rimRadiusM,
                                widthM = BEZEL_WIDTH_M,
                                frontM = BEZEL_FRONT_M,
                                backM = BEZEL_BACK_M,
                                segmentCount = segmentCount,
                            ),
                        material = FrameMaterialPalette.frameMaterial(PortholeStyle(FrameThickness.MEDIUM, FrameColor.BLACK)),
                    )
                }.onFailure { Log.w(TAG, "TELESCOPE-INSTALL: 窗框创建失败（玻璃照常显示）-> ${it.message}") }
                    .getOrNull()

            val rig =
                TelescopeInstallationRig(
                    assembly = assembly,
                    portholeRoot = portholeRoot,
                    glass = glass,
                    bezel = bezel,
                    mount = mount,
                    installation = placement,
                    windowId = windowId,
                    mountScale = mountScale,
                    universe = universe,
                )

            // ⑤ Portal：**裁剪必须关掉**（BUG-0056；否则窗外 10 m 以内的内容整层被剔掉）
            if (portalWorld != null) {
                runCatching {
                    val component = PortalComponent(portalWorld)
                    component.allowClipping = false
                    // 世界级状态（backgroundMode / panelColor）不写：那是所有窗共用的。
                    glass.entity.components.set(component)
                    rig.markPortalAttached()
                    Log.i(TAG, "TELESCOPE-INSTALL: Portal 已挂上（allowClipping=false）")
                }.onFailure {
                    Log.w(TAG, "TELESCOPE-INSTALL: Portal 挂载失败（窗内只有玻璃色）-> ${it.message}")
                    runCatching { universe?.removeWorld(windowId) }
                }
            } else {
                Log.w(TAG, "TELESCOPE-INSTALL: 没有可用的宇宙世界，本扇窗只有玻璃色")
            }

            return rig
        }

        /**
         * 留边 = 实际窗缘 + 窗框宽 + 安全余量（米）；墙面比这还窄时夹到墙心。
         *
         * 用**实际窗缘半径**而不是上限：窗口从 0.42 m 扩到 0.84 m 之后，
         * 按上限留边会让 2 m 宽的墙把锚点无条件夹到中间。
         *
         * @param rimRadiusM 这一档装配真正解出的窗缘半径（米）
         */
        private fun wallMarginM(rimRadiusM: Double): Float =
            (rimRadiusM + BEZEL_WIDTH_M).toFloat() + WALL_MARGIN_M
    }
}

/** 双精度位置 → SDK `Vector3`（逐分量搬运，不做单位换算：两边都是米）。 */
private fun DoubleVec3.toSdkVector(): Vector3 = Vector3(x.toFloat(), y.toFloat(), z.toFloat())

/** 双精度四元数 → SDK `Quat`（分量顺序一致，都是 `x, y, z, w`）。 */
private fun DoubleQuat.toSdkQuat(): Quat = Quat(x.toFloat(), y.toFloat(), z.toFloat(), w.toFloat()).normalize()

/** `setName` 的链式包装（SDK 的 `setName` 返回 `Unit`）。 */
private fun Entity.setNameExt(name: String): Entity = apply { setName(name) }

private const val TAG = "ST-TELESCOPE-INSTALL"
