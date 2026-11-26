package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.warp.WarpApproachStage
import com.spacetraveler.warp.WarpApproachTimeline
import com.spacetraveler.warp.WarpApproachVisual
import java.util.concurrent.Executors

/**
 * 跃迁逼近的**模型一侧**：把 [WarpApproachTimeline] 的每帧参数落成场景里的一个实体。
 *
 * ## 它解决的三件事
 *
 * | 问题 | 做法 |
 * | --- | --- |
 * | 32² 底盘 + 6 k 点云在模拟器上要 1.3 s（KB C67），塞不进 3 s 光斑窗口 | 后台线程烘，帧循环只取结果 |
 * | 建件（`createWithMeshModel`）要 0.5–1.0 s，会掉一帧 | 只在光斑盖住目标的那几帧建（玩家看不见） |
 * | 逼近期间每帧都要变（距离 / 曝光 / 拉伸） | 只改实体变换与材质基色，**永不重建** |
 *
 * ## 为什么建件要等"光斑已盖住"
 *
 * 建件是同步的、会掉一帧。掉在 `STAR_POINT` 段（窗外还只是一颗光点）会被看成卡顿；
 * 掉在 `GLARE_COVER` 段（整片窗被径向光斑盖住）则完全看不出来 —— 这正是
 * 需求里"光斑遮挡期后台生成模型"那句话的实际收益。
 *
 * ## 降级
 *
 * 建件失败 / 烘焙超时：`modelReady` 一直是 `false`，[WarpApproachTimeline] 自动退回
 * "光斑顶替模型"的分支（画面不会出现空洞，也不会卡在某一帧）。日志会写明降级原因。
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
) {

    /** 平台侧的建 / 摆 / 隐（唯一碰 ECS 的对象；两版共用，见 [GalaxyModelView]）。 */
    private val rig = GalaxyModelView(content, universeWorld, useShaderDisk = useShaderDisk)

    /** 底盘走着色器时不烘贴片（那正是"烘焙完成"这行日志消失的判据）。 */
    private val bakesPlate: Boolean = !useShaderDisk

    /** 单线程烘焙器：一次只烘一个星系，与 `GalaxySkyTextureCache` 同一条纪律。 */
    private val bakeExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "warp-approach-bake").apply { isDaemon = true }
        }

    /** 当前已请求烘焙的星系 id（`null` = 还没请求过）。 */
    private var requestedGalaxyId: String? = null

    /** 后台烘好的成品（一次性取走；取走后置 `null`）。 */
    @Volatile private var baked: GalaxyModelBake.BakedGalaxy? = null

    /** 请求失败 / 建件失败过的星系 id：同一个目标不再重试（避免每帧重烘）。 */
    private var failedGalaxyId: String? = null

    /** 上一次日志里报过的段：只在**变段**时打一行，不刷屏。 */
    private var lastLoggedStage: WarpApproachStage? = null

    /** 模型盘半径（米）：与时间线同一个常数，改一处两边一起变。 */
    private val diskRadiusM: Float = WarpApproachTimeline.MODEL_DISK_RADIUS_M

    /** 模型是否已经建好（时间线的 `modelReady`）。 */
    val isModelBuilt: Boolean get() = rig.isBuilt

    /** 当前摆着的模型属于哪个星系（`null` = 没有模型）。 */
    val builtGalaxyId: String? get() = if (rig.isBuilt) requestedGalaxyId else null

    /**
     * 请求后台烘某个星系的底盘与点云（幂等，每帧调只花几次比较）。
     *
     * @param galaxyId 目标星系稳定 id；与上一次不同则丢弃旧模型、重新烘
     */
    fun prepare(galaxyId: String) {
        if (galaxyId == requestedGalaxyId && failedGalaxyId != galaxyId) return
        if (galaxyId == failedGalaxyId) return
        // 换目标：旧模型立刻摘掉（它现在指向另一颗星系，留着就是错的）
        rig.close()
        baked = null
        requestedGalaxyId = galaxyId
        bakeExecutor.execute {
            val result =
                // **必须走 [bake]（带 `withPlate = bakesPlate`）**：这里曾直接调
                // `GalaxyModelBake.bake(galaxyId)`，默认 `withPlate = true`，于是着色器底盘路
                // 拿到的 `diskProperties == null`，盘面整块不建（BUG-0200 实测）。
                // 现在"要不要烘贴片"只有一个定义处，调用点不会再各写一份。
                runCatching { bake(galaxyId) }
                    .onFailure {
                        Log.w(
                            TAG_APPROACH,
                            "WARP-APPROACH: 烘焙失败 星系=$galaxyId -> " +
                                "${it.javaClass.simpleName}: ${it.message}",
                        )
                    }
                    .getOrNull()
            if (result == null) {
                failedGalaxyId = galaxyId
            } else {
                baked = result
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
     * @param endsWithSkySwap 本段到站是否会换天。`false`（目标层级是团）时段表截止到"模型显现"，
     *   之后是 [WarpApproachTimeline.PASS_THROUGH] 的过站：不贴脸、不白闪（BUG-0159）
     * @return 本帧的视觉参数（调用方据此画光斑 / 白闪、并在 `skySwapDue` 时换天）
     */
    fun advance(
        secondsLeft: Double?,
        haloHalfAngleDeg: Float,
        eyeM: Vector3,
        gazeForwardM: Vector3,
        durationSeconds: Double = WarpApproachTimeline.WINDOW_SECONDS,
        endsWithSkySwap: Boolean = true,
    ): WarpApproachVisual {
        takeBakeIfReady()
        val visual =
            WarpApproachTimeline.visualAt(
                secondsLeft = secondsLeft,
                modelReady = rig.isBuilt,
                haloHalfAngleDeg = haloHalfAngleDeg,
                durationSeconds = durationSeconds,
                endsWithSkySwap = endsWithSkySwap,
            )
        logStageChange(visual)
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
            )
            rig.setExposure(visual.modelExposure)
            rig.setStretch(visual.modelStretch)
            rig.setVisible(visual.modelVisible)
        }
        return visual
    }

    /**
     * **停靠保持**：把模型摆在"整个盘面正好占 [halfAngleDeg] 张角"的距离上并保持可见。
     *
     * ## 与 [advance] 的分工
     *
     * [advance] 跑的是**逼近表演**（六段：光点 → 光斑 → 显形 → 拉线 → 白闪），
     * 时钟是 `warp.countdownSeconds`；表演一结束就该 `clearVisible()`。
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
        val distance = WarpApproachTimeline.distanceForHalfAngle(halfAngleDeg)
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
        if (!rig.isBuilt && baked == null && requestedGalaxyId == null) return
        // 幂等：星点没建出来时也可能已经建了底盘（`.isBuilt` 只看星点那一半），
        // 所以无条件让 View 自己收两半 —— 它会跳过不存在的部分。
        rig.close()
        baked = null
        requestedGalaxyId = null
        lastLoggedStage = null
        Log.i(TAG_APPROACH, "WARP-APPROACH: 模型已收起并释放（下一次逼近重新烘）")
    }

    /**
     * 后台烘一次：底盘 + 点云。
     *
     * 具体参数与"为什么必须是 32²"见 [GalaxyModelBake.bake] —— 离别的模型用的也是
     * 同一份烘焙（盘面倾角必须只有一个定义，否则星点云会浮在盘外）。
     */
    private fun bake(galaxyId: String): GalaxyModelBake.BakedGalaxy =
        GalaxyModelBake.bake(galaxyId, withPlate = bakesPlate)

    /**
     * 后台结果到了就**立刻**建件（趁光斑还盖着）。
     *
     * 建件是同步的、会掉一帧，所以不能等"该显形了"才建 —— 那时窗被光斑擦干净，
     * 掉帧正好被看见。
     */
    private fun takeBakeIfReady() {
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
            )
        if (report == null) {
            failedGalaxyId = ready.galaxyId
            Log.w(TAG_APPROACH, "WARP-APPROACH: 建件失败，退回光斑贴脸（星系=${ready.galaxyId}）")
        }
    }

    /** 段变化时打一行（`WARP-APPROACH: 段 → 模型显现（剩余 2.40 s）`）。 */
    private fun logStageChange(visual: WarpApproachVisual) {
        if (visual.stage == lastLoggedStage) return
        lastLoggedStage = visual.stage
        val center = lastCenterM
        val where =
            if (center == null) "未摆位"
            else "中心=(${"%.2f".format(center.x)}, ${"%.2f".format(center.y)}, ${"%.2f".format(center.z)})"
        Log.i(
            TAG_APPROACH,
            "WARP-APPROACH: 段=${visual.stage.labelZh}（剩余 ${"%.2f".format(visual.secondsLeft)} s / " +
                "模型=$isModelBuilt 世界=${rig.hostedInUniverseWorld} 可见=${visual.modelVisible} / " +
                "$where 距离 ${"%.1f".format(visual.modelDistanceM)} m / " +
                "光斑 ${"%.1f".format(visual.glareHalfAngleDeg)}° @ ${"%.2f".format(visual.glareIntensity)}）",
        )
    }

    /** 视线退化（零向量 / NaN）时退回 Stage 正前方，避免归一化出 NaN。 */
    private fun normalizeOrForward(direction: Vector3): Vector3 {
        val length = direction.length()
        if (!length.isFinite() || length < MINIMUM_DIRECTION_LENGTH) return Vector3(0f, 0f, -1f)
        return Vector3(direction.x / length, direction.y / length, direction.z / length)
    }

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
