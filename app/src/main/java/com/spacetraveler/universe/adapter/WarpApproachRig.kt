package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.PendingResource
import com.spacetraveler.galaxy.ClusterEmission
import com.spacetraveler.warp.WarpApproachStage
import com.spacetraveler.warp.WarpApproachTimeline
import com.spacetraveler.warp.WarpApproachVisual
import java.util.concurrent.Executors

/**
 * 跃迁逼近的**模型一侧**：把 [WarpApproachTimeline] 的每帧参数应用到窗外的分层实体。
 *
 * 与目标绑定时开始后台烘焙。主线程在数据就绪后建件，从远方光点到贴脸只更新同一套
 * 点云和盘面的变换、曝光与拖迹。失败时仅保留导航信标，避免二维图集再次放大。
 *
 * ## 线程
 *
 * [prepare] / [advance] / [close] 只在场景线程调用。后台生成纹理与网格资源，
 * 场景线程分帧创建材质与实体，过期结果交回主线程释放。
 */
class WarpApproachRig(
    content: SpatialViewContent,
    /**
     * 共享宇宙世界根（舷窗 Portal 的那棵树）；`null` = 世界还没建。
     *
     * 逼近模型必须在**窗外**可见，所以它挂的是这棵树，不是房间的 `content`
     * （见 [GalaxyModelRig] 的同名参数说明）。
     */
    universeWorld: (() -> Entity?)? = null,
    /**
     * 深空形态图集（`sharedDeepSkyAtlasTexture` 的取用口）——**星系团**那条路要用。
     *
     * 团的成员星系是"深空形态图集里的一格贴图"，而星系那条路用的是本类自己合成的
     * PSF / 底盘图集。传 lambda 而不是 `Context`：组合根已经知道该读哪份资源
     * （`appContext`），适配层不该再自己决定一次。
     *
     * `null` = 没有这条通道：只保留团信标。
     */
    deepSkyAtlasProvider: (() -> TextureResource)? = null,
) {

    /** 深空形态图集的取用口（团那条路要用；`null` = 没有这条通道）。 */
    private val atlasProvider = deepSkyAtlasProvider

    /** 两端共用预烘的远近云层，离开星系时的盘面仍由 GalaxyModelView 管理。 */
    private val rig = GalaxyModelRig(content, universeWorld, approach = true)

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
     * 后台合并 GalaxyClusterApproachLayout 的成员贴片，场景线程只装配实体。
     */
    private var requestedClusterMemberCount: Int? = null

    private val pending = PendingResource<String, GalaxyModelRig.Uploaded>(bakeExecutor, rig::discardOnMain)

    private var lastLoggedStage: WarpApproachStage? = null
    private var lastLoggedVisible = false
    private var lensStrength = 0f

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
     * 现在保留所有成员星系，以较少背景星点在有限角径内展示团的分布。
     * 图集缺失时只保留导航信标，避免把团错误地画成目的星系。
     *
     * @param clusterId 团稳定 id（布局种子；同一个团永远同一张构图）
     * @param memberCount 星表成员数（`<= 0` 时按 0 处理，只影响片数）
     */
    fun prepareCluster(clusterId: String, memberCount: Int, lens: Float = 0f) {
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
        if (targetId == requestedGalaxyId && requestedClusterMemberCount == clusterMemberCount &&
            (lensStrength > 0f) == (lens > 0f)) return
        lensStrength = lens
        // 换目标：旧模型立刻摘掉（它现在指向另一颗星系 / 另一个团，留着就是错的）
        rig.close()
        pending.clear()
        lastCenterM = null
        requestedGalaxyId = targetId
        requestedClusterMemberCount = clusterMemberCount
        val atlas = if (clusterMemberCount != null) atlasProvider?.invoke() else null
        if (clusterMemberCount != null && atlas == null) {
            Log.w(TAG_APPROACH, "WARP-APPROACH: 团图集缺失，保留信标（$targetId）")
            return
        }
        pending.request(targetId) {
            val start = System.nanoTime()
            val result = if (clusterMemberCount == null) {
                val galaxy = GalaxyModelBake.approach(targetId, diskRadiusM, lens)
                rig.upload(targetId, galaxy.starCount, galaxy.models, diskRadiusM, pixels = galaxy.atlas)
            } else {
                // 团只展开至 44°。保留整个成员分布，背景光点等距抽样。
                val members = clusterPassField(targetId, clusterMemberCount)
                val field = createClusterApproachMeshModel(
                    members, diskRadiusM, lens, WarpApproachTimeline.clusterMemberScale,
                )
                val emission = ClusterEmission.bake(targetId)
                val gas = emission.diskUv.run { glowQuad(diskRadiusM, u0, v0, u1, v1) }
                val point = emission.starUv.run { glowQuad(diskRadiusM, u0, v0, u1, v1) }
                rig.upload(targetId, members.spriteCount, listOf(field, gas, point), diskRadiusM,
                    pixels = emission, memberAtlas = atlas)
            }
            Log.i(TAG_APPROACH, "WARP-APPROACH: 后台烘焙及上传 目标=$targetId 耗时=${(System.nanoTime() - start) / 1_000_000}ms")
            result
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
                cluster = requestedClusterMemberCount != null,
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
            rig.placeAt(
                centerM = center,
                // 盘面正对观察者：从模型中心指向眼睛 = 视线反向
                towardViewerM = Vector3(-direction.x, -direction.y, -direction.z),
                skyRadiusM = visual.modelDistanceM,
            )
            lastCenterM = rig.positionM ?: center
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
        pending.clear()
        requestedGalaxyId = null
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
        // 未请求目标时避免反复释放。
        if (!rig.isBuilt && requestedGalaxyId == null) return
        // 包括已经上传但尚未挂接完的网格，以及在后台准备中的资源。
        rig.close()
        pending.clear()
        requestedGalaxyId = null
        requestedClusterMemberCount = null
        lastLoggedStage = null
        Log.i(TAG_APPROACH, "WARP-APPROACH: 模型已收起并释放（下一次逼近重新烘）")
    }

    /** 同一目标只消费一次后台结果，后续帧推进装配。 */
    private fun takeBakeIfReady() {
        val id = requestedGalaxyId ?: return
        val ready = pending.take(id)?.getOrElse {
            Log.w(TAG_APPROACH, "WARP-APPROACH: 后台准备失败，保留信标（$id）", it)
            return
        }
        if (!rig.attachApproach(ready)) {
            Log.w(TAG_APPROACH, "WARP-APPROACH: 建件失败，保留信标（$id）")
        }
    }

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
                "$where 天球半径 ${"%.1f".format(visual.modelDistanceM)} m / " +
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

    private companion object {
        /** 方向退化判据（米）：小于它就不信这次视线。 */
        const val MINIMUM_DIRECTION_LENGTH = 1e-4f

        /** 日志标签（与全局 TAG 一致）。 */
        const val TAG_APPROACH = "SpaceTraveler"
    }
}
