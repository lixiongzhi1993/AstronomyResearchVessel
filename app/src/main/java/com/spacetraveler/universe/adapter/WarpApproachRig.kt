package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.universe.DEEP_SKY_ATLAS_HEIGHT_PX
import com.spacetraveler.universe.DEEP_SKY_ATLAS_WIDTH_PX
import com.spacetraveler.universe.GalaxyClusterApproachLayout
import com.spacetraveler.warp.WarpApproachStage
import com.spacetraveler.warp.WarpApproachTimeline
import com.spacetraveler.warp.WarpApproachVisual
import java.util.concurrent.Executors

/**
 * 跃迁逼近的**模型一侧**：把 [WarpApproachTimeline] 的每帧参数落成场景里的一个实体。
 *
 * 与目标绑定时开始后台烘焙。主线程在数据就绪后建件，从远方光点到贴脸只更新同一套
 * 点云和盘面的变换、曝光与拖迹。失败时仅保留导航信标，避免二维图集再次放大。
 *
 * ## 线程
 *
 * [prepare] / [advance] / [close] 只在主线程（帧循环）调用；烘焙线程只碰纯 CPU 数据
 * （[GalaxyParameters] / [GalaxyPlate] / [GalaxyCloud]），不碰 ECS。
 */
class WarpApproachRig(
    private val content: SpatialViewContent,
    /**
     * 共享宇宙世界根（舷窗 Portal 的那棵树）；`null` = 世界还没建。
     *
     * 逼近模型必须在**窗外**可见，所以它挂的是这棵树，不是房间的 `content`
     * （见 [GalaxyModelRig] 的同名参数说明）。
     */
    universeWorld: (() -> Entity?)? = null,
    /**
     * 底盘走不走着色器（`true` = 片元现画，不烘贴片）。
     *
     * 值由组合根算一次（`PortholeEditorHost`），**不要**在这里再探测一次：
     * 探测要解析整张节点图，每帧一次就是白花时间。
     */
    useShaderDisk: Boolean = false,
    /**
     * 深空形态图集（`sharedDeepSkyAtlasTexture` 的取用口）——**星系团**那条路要用。
     *
     * 团的成员星系是"深空形态图集里的一格贴图"，而星系那条路用的是本类自己合成的
     * PSF / 底盘图集。传 lambda 而不是 `Context`：组合根已经知道该读哪份资源
     * （`appContext`），适配层不该再自己决定一次。
     *
     * `null` = 没有这条通道：团目标退回"单颗星系模型"（观感不对，但不会画空场景）。
     */
    deepSkyAtlasProvider: (() -> TextureResource)? = null,
) {

    /** 深空形态图集的取用口（团那条路要用；`null` = 没有这条通道）。 */
    private val atlasProvider = deepSkyAtlasProvider

    /** 平台侧的建 / 摆 / 隐（唯一碰 ECS 的对象；两版共用，见 [GalaxyModelView]）。 */
    private val rig = GalaxyModelView(content, universeWorld, useShaderDisk = useShaderDisk, approach = true)

    /** 底盘走着色器时不烘贴片（那正是"烘焙完成"这行日志消失的判据）。 */
    private val bakesPlate: Boolean = !useShaderDisk

    /** 单线程烘焙器：一次只烘一个星系，与 `GalaxySkyTextureCache` 同一条纪律。 */
    private val bakeExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "warp-approach-bake").apply { isDaemon = true }
        }

    /** 当前已请求烘焙的目标 id（星系或团；`null` = 还没请求过）。 */
    private var requestedGalaxyId: String? = null

    /**
     * 当前目标的**团成员数**（星表 `Ngal`）。`null` = 目标是一颗星系，走星系那条路。
     *
     * 团这条路不烘单颗星系：它在后台把团体积摊成 4 层成员贴片（见
     * `GalaxyClusterApproachLayout`），主线程只负责建件。
     */
    private var requestedClusterMemberCount: Int? = null

    /** 后台烘好的成品（一次性取走；取走后置 `null`）。 */
    @Volatile private var baked: GalaxyModelBake.BakedGalaxy? = null

    /** 后台烘好的**团**成品（一次性取走；取走后置 `null`）。 */
    @Volatile private var bakedCluster: BakedCluster? = null

    /** 请求失败 / 建件失败过的星系 id：同一个目标不再重试（避免每帧重烘）。 */
    private var failedGalaxyId: String? = null

    /** 上一次日志里报过的段：只在**变段**时打一行，不刷屏。 */
    private var lastLoggedStage: WarpApproachStage? = null
    private var lastLoggedVisible = false

    /** 模型盘半径（米）：与时间线同一个常数，改一处两边一起变。 */
    private val diskRadiusM: Float = WarpApproachTimeline.MODEL_DISK_RADIUS_M

    /** 模型是否已经建好（时间线的 `modelReady`）。 */
    val isModelBuilt: Boolean get() = rig.isBuilt

    /** 当前摆着的模型属于哪个星系（`null` = 没有模型）。 */
    val builtGalaxyId: String? get() = if (rig.isBuilt) requestedGalaxyId else null

    /**
     * 请求后台烘某个**星系**的底盘与点云（幂等，每帧调只花几次比较）。
     *
     * @param galaxyId 目标星系稳定 id；与上一次不同则丢弃旧模型、重新烘
     */
    private var lensStrength = 0f

    fun prepare(galaxyId: String, lens: Float = 0f) {
        request(galaxyId, clusterMemberCount = null, lens = lens)
    }

    /**
     * 请求后台摊一个**星系团**（整团放大，不烘单颗星系模型）。
     *
     * ## 为什么团必须走另一条路（2026-12-11 负责人反馈）
     *
     * 旧实现把团 id 直接喂给 [GalaxyModelBake.bake]，于是"整个星系团"在窗外是
     * **一张单星系贴图在原地放大**。负责人原话：
     * 「应该为星系团整体放大，生成更多星系小贴图，而不是其中一个星系贴图在放大」。
     *
     * 现在团在后台被摊成 4 层成员贴片（核心 / 主体 / 晕 / 团缘模糊），
     * 放大时按 `pointFillFraction` 逐层淡入 —— 这就是"不断生成更多星系小贴图"。
     *
     * 没有深空形态图集通道（[atlasProvider] 为 `null`）时退回 [prepare]：
     * 观感不对，但不会画空场景，日志会写明降级。
     *
     * @param clusterId 团稳定 id（布局种子；同一个团永远同一张构图）
     * @param memberCount 星表成员数（`<= 0` 时按 0 处理，只影响片数）
     */
    fun prepareCluster(clusterId: String, memberCount: Int, lens: Float = 0f) {
        if (atlasProvider == null) {
            Log.w(
                TAG_APPROACH,
                "WARP-APPROACH: 没有深空形态图集通道，团目标退回单星系模型（$clusterId）",
            )
            prepare(clusterId, lens)
            return
        }
        request(clusterId, clusterMemberCount = memberCount.coerceAtLeast(0), lens = lens)
    }

    /**
     * 请求烘焙（星系 / 团统一入口，幂等）。
     *
     * @param targetId 目标 id
     * @param clusterMemberCount `null` = 星系；非 `null` = 团（值 = 星表成员数）
     */
    private fun request(targetId: String, clusterMemberCount: Int?, lens: Float) {
        // 航段内锁存透镜，换档不重建。停靠切回无透镜的几何。
        if (targetId == requestedGalaxyId && (lensStrength > 0f) == (lens > 0f)) return
        if (targetId == failedGalaxyId) return
        lensStrength = lens
        // 换目标：旧模型立刻摘掉（它现在指向另一颗星系 / 另一个团，留着就是错的）
        rig.close()
        baked = null
        bakedCluster = null
        lastCenterM = null
        requestedGalaxyId = targetId
        requestedClusterMemberCount = clusterMemberCount
        if (clusterMemberCount != null) {
            bakeCluster(targetId, clusterMemberCount, lens)
            return
        }
        bakeExecutor.execute {
            val result =
                // **必须走 [bake]（带 `withPlate = bakesPlate`）**：这里曾直接调
                // `GalaxyModelBake.bake(galaxyId)`，默认 `withPlate = true`，于是着色器底盘路
                // 拿到的 `diskProperties == null`，盘面整块不建（BUG-0200 实测）。
                // 现在"要不要烘贴片"只有一个定义处，调用点不会再各写一份。
                runCatching { bake(targetId, lens) }
                    .onFailure {
                        Log.w(
                            TAG_APPROACH,
                            "WARP-APPROACH: 烘焙失败 星系=$targetId -> " +
                                "${it.javaClass.simpleName}: ${it.message}",
                        )
                    }
                    .getOrNull()
            if (result == null) {
                failedGalaxyId = targetId
            } else {
                baked = result
            }
        }
    }

    /**
     * 后台摊一个团：布局（纯数据）→ 每层一个网格模型。
     *
     * 全程不碰 ECS / GPU，所以能放在烘焙线程；主线程只做 `createWithMeshModel`。
     *
     * @param clusterId 团 id
     * @param memberCount 星表成员数
     */
    private fun bakeCluster(clusterId: String, memberCount: Int, lens: Float) {
        val atlas = atlasProvider?.invoke()
        if (atlas == null) {
            // 图集取不到（资产缺失 / 首次取用失败）：退回单星系，别画空场景
            Log.w(TAG_APPROACH, "WARP-APPROACH: 深空形态图集取不到，团退回单星系模型（$clusterId）")
            failedGalaxyId = clusterId
            return
        }
        bakeExecutor.execute {
            val startedAtNanos = System.nanoTime()
            val result =
                runCatching {
                    val shells = clusterDetailLayers(
                        GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount), diskRadiusM, lens,
                    )
                    val models =
                        shells.map { shell ->
                            createClusterApproachMeshModel(shell, clusterRadiusM = diskRadiusM, lensStrength = lens)
                        }
                    val sprites = shells.sumOf { it.spriteCount }
                    Log.i(
                        TAG_APPROACH,
                        "WARP-APPROACH: 团布局完成 团=$clusterId 成员=$memberCount / ${shells.size} 层 / " +
                            "$sprites 片（星系 ${GalaxyClusterApproachLayout.totalGalaxyCountOf(memberCount)} 片 + " +
                            "光点 ${GalaxyClusterApproachLayout.totalPointCountOf(memberCount)} 个，" +
                            "只有前方 ${GalaxyClusterApproachLayout.GALAXY_CONE_FULL_ANGLE_DEG}° 全角锥内是星系贴片） / " +
                            "${(System.nanoTime() - startedAtNanos) / 1_000_000} ms",
                    )
                    BakedCluster(
                        clusterId = clusterId,
                        shells = models,
                        spriteCount = sprites,
                        atlas = atlas,
                    )
                }
                    .onFailure {
                        Log.w(
                            TAG_APPROACH,
                            "WARP-APPROACH: 团布局失败 团=$clusterId -> ${it.javaClass.simpleName}: ${it.message}",
                        )
                    }
                    .getOrNull()
            if (result == null) {
                failedGalaxyId = clusterId
            } else {
                bakedCluster = result
            }
        }
    }

    /** 上一次摆位用的模型中心（Stage 坐标，米）；只给日志用，回答"它到底摆在哪"。 */
    private var lastCenterM: Vector3? = null

    /**
     * 推进一帧：算出该画成什么样，并把模型摆到位。
     *
     * @param secondsLeft 逼近时钟剩余秒（表演段剩余；`null` = 窗口还没开）
     * @param haloHalfAngleDeg 光点占位的半角（第 ① 段用；窗口没开时给 [WarpApproachTimeline.NO_CLOCK]）
     * @param eyeM 眼睛位置（Stage 坐标，米）
     * @param gazeForwardM 视线正前方（单位向量，Stage 坐标）：模型沿它摆到窗外
     * @param durationSeconds 本次表演段总时长（秒，5–10，来自逼近预算）：六段按比例缩放
     * @param skyRadiusM 天空背景球的实际半径，包含运行时缩放
     * @return 本帧的视觉参数（调用方据此画白闪、并在 `skySwapDue` 时换天）
     */
    fun advance(
        secondsLeft: Double?,
        haloHalfAngleDeg: Float,
        eyeM: Vector3,
        gazeForwardM: Vector3,
        durationSeconds: Double = WarpApproachTimeline.WINDOW_SECONDS,
        skyRadiusM: Float,
    ): WarpApproachVisual {
        takeBakeIfReady()
        val visual =
            WarpApproachTimeline.visualAt(
                secondsLeft = secondsLeft,
                modelReady = rig.isBuilt,
                haloHalfAngleDeg = haloHalfAngleDeg,
                durationSeconds = durationSeconds,
                skyRadiusM = skyRadiusM,
            )
        if (rig.isBuilt) {
            // 世界可能在建件之后才建出来（玩家先开窗后跃迁，或换房间重建过世界）
            rig.ensureUniverseHosted()
            val direction = normalizeOrForward(gazeForwardM)
            val center =
                Vector3(
                    eyeM.x + direction.x * visual.modelDistanceM,
                    eyeM.y + direction.y * visual.modelDistanceM,
                    eyeM.z + direction.z * visual.modelDistanceM,
                )
            lastCenterM = center
            rig.placeAt(
                centerM = center,
                // 盘面正对观察者：从模型中心指向眼睛 = 视线反向
                towardViewerM = Vector3(-direction.x, -direction.y, -direction.z),
                skyRadiusM = visual.modelDistanceM,
            )
            rig.setExposure(visual.modelExposure)
            // 原地放大 + 逐层填充（2026-12-11：不再收缩距离）
            rig.setScale(visual.modelScale)
            rig.setPointFill(visual.pointFillFraction)
            rig.setStretch(visual.modelStretch)
            rig.setVisible(visual.modelVisible)
        }
        logStageChange(visual)
        return visual
    }

    /**
     * **停靠保持**：固定中心距离，按 [halfAngleDeg] 反算倍率并保持可见。
     *
     * ## 与 [advance] 的分工
     *
     * [advance] 跑的是**逼近表演**（六段：光点 → 立体放大 → 曝光回落 → 拉线 → 白闪），
     * 时钟是航段的 ARRIVE 预算；表演一结束就该 `clearVisible()`。
     * 停靠是表演**之后**的稳定态：目标已经是终点（没有内部结构可去），模型就该一直挂在那儿，
     * 由 `DockingSweep` 把张角从 25° 收到 30°（全角 50° → 60°），之后不再变。
     *
     * 所以这里不走 [WarpApproachTimeline]：它按秒给"这一帧该怎么变"，而停靠期间**没有时钟**。
     *
     * @param galaxyId 停靠的那颗星系（必须是"没有内部目标"的终点）
     * @param halfAngleDeg 盘面应当占的半角（度），由 `DockingSweep` 给
     * @param eyeM 眼睛位置（Stage 坐标，米）
     * @param gazeForwardM 视线正前方（不必归一化）：模型沿它摆到窗外
     * @return `true` = 本帧模型已可见；`false` = 还没烘好 / 建件失败（调用方据此记日志）
     */
    fun holdDocked(
        galaxyId: String,
        halfAngleDeg: Float,
        eyeM: Vector3,
        gazeForwardM: Vector3,
    ): Boolean {
        prepare(galaxyId)
        takeBakeIfReady()
        if (!rig.isBuilt) return false
        rig.ensureUniverseHosted()
        val direction = normalizeOrForward(gazeForwardM)
        val distance = WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M
        val center =
            Vector3(
                eyeM.x + direction.x * distance,
                eyeM.y + direction.y * distance,
                eyeM.z + direction.z * distance,
            )
        lastCenterM = center
        rig.placeAt(
            centerM = center,
            towardViewerM = Vector3(-direction.x, -direction.y, -direction.z),
        )
        // 停靠期间不该有曝光过冲与拉线：那是表演段的参数
        rig.setExposure(WarpApproachTimeline.NORMAL_EXPOSURE)
        // 停靠是稳定态：恒距调整角径、所有星点层都要亮（分层只服务逼近的"填充"观感）
        rig.setScale(WarpApproachTimeline.scaleForHalfAngle(halfAngleDeg))
        rig.setPointFill(1f)
        rig.setStretch(1f)
        rig.setVisible(true)
        return true
    }

    /** 释放模型与烘焙线程（幂等）。 */
    fun close() {
        rig.close()
        baked = null
        requestedGalaxyId = null
        failedGalaxyId = null
        bakeExecutor.shutdownNow()
        Log.i(TAG_APPROACH, "WARP-APPROACH: 已释放（模型与烘焙线程）")
    }

    /**
     * **收掉**模型：摘实体并释放它的网格 / 贴图 / 材质（**不**结束烘焙线程）。
     *
     * ## 为什么是销毁而不是 `isVisible = false`
     *
     * 逼近窗口关掉之后（拉到站、越过、取消跃迁），模型是"摆在窗外 2.4 m 的一盘亮光"。
     * 以前只置不可见，实体留在共享宇宙世界树里：
     *
     * 1. `ModelComponent.isVisible` 在**着色器图材质**实体上反复切换后不再恢复绘制
     *    （KB 06 §4.0.4.1，2026-11-16 实测）；反过来，"设了 false 但平台仍画"同样不可证伪。
     * 2. 换天 / 换世界树之后，同一份实体会被重新解释到新的相对方位上 ——
     *    负责人 2026-11-25 描述的"贴脸白闪后，同一颗星系从后方出现再远去"就是这个形态
     *    （[BUG-0103](../../../../docs/bugs/BUG-0103-galaxy-impostor-lingering-after-arrival.md)）。
     *
     * 按世界尺度契约（[`docs/changes/2026-11-25-world-scale-scene-teardown.md`]）：
     * 这一段表演已经结束，场景就该没。下一次逼近会重新烘一颗（1.3 s），而窗口有 10 s 预算。
     */
    fun clearVisible() {
        // 早退：窗口关着时这个函数**每帧**都会被调（`advanceWarpApproach` 的关闭分支），
        // 不早退就会每帧 close 一遍并刷一行日志。三个字段都空 = 真的没东西可收。
        if (!rig.isBuilt && baked == null && bakedCluster == null && requestedGalaxyId == null) return
        // 幂等：星点没建出来时也可能已经建了底盘（`.isBuilt` 只看星点那一半），
        // 所以无条件让 View 自己收两半 —— 它会跳过不存在的部分。
        rig.close()
        baked = null
        bakedCluster = null
        requestedGalaxyId = null
        requestedClusterMemberCount = null
        lastLoggedStage = null
        Log.i(TAG_APPROACH, "WARP-APPROACH: 模型已收起并释放（下一次逼近重新烘）")
    }

    /**
     * 后台烘一次：底盘 + 点云。
     *
     * 具体参数与"为什么必须是 32²"见 [GalaxyModelBake.bake] —— 离别的模型用的也是
     * 同一份烘焙（盘面倾角必须只有一个定义，否则星点云会浮在盘外）。
     */
    private fun bake(galaxyId: String, lens: Float): GalaxyModelBake.BakedGalaxy =
        // `layeredStars = true`：原地放大时逐层填充新光点，盘缘点合并成软团块降开销
        GalaxyModelBake.bake(galaxyId, withPlate = bakesPlate, layeredStars = true, lensStrength = lens)

    /** 数据就绪就建件，优先在远航阶段完成。 */
    private fun takeBakeIfReady() {
        takeClusterBakeIfReady()
        val ready = baked ?: return
        baked = null
        if (ready.galaxyId != requestedGalaxyId) return
        val report =
            rig.show(
                cloud = ready.cloud,
                plate = ready.plate,
                diskProperties = ready.diskProperties,
                diskRadiusM = diskRadiusM,
                axisRatio = APPROACH_AXIS_RATIO.toDouble(),
                starLayers = ready.cloudShells,
                lensStrength = lensStrength,
            )
        if (report == null) {
            failedGalaxyId = ready.galaxyId
            Log.w(TAG_APPROACH, "WARP-APPROACH: 建件失败，仅保留信标（星系=${ready.galaxyId}）")
        }
    }

    /**
     * 团演示建件（每层一次 `createWithMeshModel`）。
     *
     * 主线程做的是**建件**，不是布局：布局与顶点数组都已在烘焙线程算完。
     */
    private fun takeClusterBakeIfReady() {
        val ready = bakedCluster ?: return
        bakedCluster = null
        if (ready.clusterId != requestedGalaxyId) return
        val report =
            rig.showCluster(
                models = ready.shells,
                sharedTexture = ready.atlas,
                atlasWidthPx = DEEP_SKY_ATLAS_WIDTH_PX,
                atlasHeightPx = DEEP_SKY_ATLAS_HEIGHT_PX,
                spriteCount = ready.spriteCount,
                clusterRadiusM = diskRadiusM,
            )
        if (report == null) {
            failedGalaxyId = ready.clusterId
            Log.w(TAG_APPROACH, "WARP-APPROACH: 团建件失败，仅保留信标（团=${ready.clusterId}）")
        }
    }

    /** 段变化时打一行（`WARP-APPROACH: 段 → 模型显现（剩余 2.40 s）`）。 */
    private fun logStageChange(visual: WarpApproachVisual) {
        if (visual.stage == lastLoggedStage && visual.modelVisible == lastLoggedVisible) return
        lastLoggedVisible = visual.modelVisible
        lastLoggedStage = visual.stage
        val center = lastCenterM
        val where =
            if (center == null) "未摆位"
            else "中心=(${"%.2f".format(center.x)}, ${"%.2f".format(center.y)}, ${"%.2f".format(center.z)})"
        Log.i(
            TAG_APPROACH,
            "WARP-APPROACH: 段=${visual.stage.labelZh}（剩余 ${"%.2f".format(visual.secondsLeft)} s / " +
                "模型=$isModelBuilt 类型=${if (requestedClusterMemberCount == null) "星系" else "团"} " +
                "世界=${rig.hostedInUniverseWorld} 可见=${visual.modelVisible} / " +
                "$where 距离 ${"%.1f".format(visual.modelDistanceM)} m / " +
                "放大 ${"%.2f".format(visual.modelScale)}× 填充 ${"%.2f".format(visual.pointFillFraction)} / " +
                "全角=${"%.2f".format(2f * WarpApproachTimeline.halfAngleForScale(visual.modelScale))}° / " +
                "透镜=$lensStrength / 曝光 ${"%.2f".format(visual.modelExposure)}）",
        )
    }

    /** 视线退化（零向量 / NaN）时退回 Stage 正前方，避免归一化出 NaN。 */
    private fun normalizeOrForward(direction: Vector3): Vector3 {
        val length = direction.length()
        if (!length.isFinite() || length < MINIMUM_DIRECTION_LENGTH) return Vector3(0f, 0f, -1f)
        return Vector3(direction.x / length, direction.y / length, direction.z / length)
    }

    /**
     * 后台摊好的一整团（主线程只负责把网格变成 mesh 实体）。
     *
     * @param clusterId 团 id（用来校验"还是不是同一个目标"）
     * @param shells 从亮到暗的各层网格（核心 / 主体 / 晕 / 团缘模糊）
     * @param spriteCount 各层贴片总数（建件读数）
     * @param atlas 深空形态图集（**调用方持有**，模型释放时不关它）
     */
    private class BakedCluster(
        val clusterId: String,
        val shells: List<MeshModel>,
        val spriteCount: Int,
        val atlas: TextureResource,
    )

    /** 后台烘焙的成品类型（烘焙本体在 [GalaxyModelBake]，逼近与离别共用一份）。 */
    private companion object {

        /** 盘面倾角（短轴 / 长轴）：与 [GalaxyModelBake.AXIS_RATIO] 同一个数。 */
        const val APPROACH_AXIS_RATIO = GalaxyModelBake.AXIS_RATIO

        /** 方向退化判据（米）：小于它就不信这次视线。 */
        const val MINIMUM_DIRECTION_LENGTH = 1e-4f

        /** 日志标签（与全局 TAG 一致）。 */
        const val TAG_APPROACH = "SpaceTraveler"
    }
}
