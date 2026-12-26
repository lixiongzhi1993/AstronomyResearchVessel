package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.PendingResource
import com.spacetraveler.platform.perfTrace
import com.spacetraveler.warp.GalaxyDepartureTimeline
import com.spacetraveler.warp.GalaxyDepartureVisual
import com.spacetraveler.warp.WarpApproachTimeline
import java.util.concurrent.Executors
import kotlin.math.floor

/**
 * 星系离别的**模型一侧**：把 [GalaxyDepartureTimeline] 的每帧参数落成场景里的一个实体。
 *
 * ## 它解决的问题
 *
 * 需求 1b 要的画面是「星系呈星系模型状态远离 → 缩小 → 像素点大小消失」。Q2=B 拍板保留
 * 真 3D 点云模型，所以离开星系那一刻起，窗外必须有一颗**真的星系**在退远，
 * 而不是把内部天图淡出。做法与逼近完全对称：**一次建件、只改距离**，从不重建。
 *
 * ## 为什么自己持有一件模型（不复用 `WarpApproachRig`）
 *
 * 两个驱动者共用一个实体就会出现"谁写可见性"的双写：逼近窗口一关就
 * `clearVisible()`，那一帧会顺手把离别的模型也藏掉。两份资源（图集 + 6 k 星点）
 * 的代价是确定的，耦合的代价是随机的 —— 所以各持一件，各自 `close`。
 *
 * ## 方位固定在开始的那一帧
 *
 * 模型的位置只由"开始时的眼睛 → 舷窗中心"决定，之后玩家怎么转头都不改。
 * 星系是**世界里的东西**，跟着头转就等于贴在屏幕上的一张图
 * （与 `spatial-app-dev` 的"位置只由天球方向 + 船姿态决定"同一条纪律）。
 *
 * ## 降级
 *
 * 烘焙没赶上（[MODEL_WAIT_SECONDS] 内没建好）：整段离别放弃 —— 舞台不显示任何东西，
 * 只留一行日志。宁可"窗外直接是虚空"，也不能让一颗星系在飞船已经飞走 10 秒后才蹦出来。
 *
 * ## 线程
 *
 * [start] / [advance] / [stop] / [close] 只在场景线程调用。后台生成并上传未绑定资源，领取后才建实体。
 */
class GalaxyDepartureRig(
    private val content: SpatialViewContent,
    /** 共享宇宙世界根（舷窗 Portal 的那棵树）；`null` = 世界还没建（见 [GalaxyModelRig]）。 */
    private val universeWorld: (() -> Entity?)? = null,
    /** 首次复核会加载资源包和节点图，只由烘焙线程调用。 */
    private val useShaderDisk: () -> Boolean = { false },
) {

    /** 场景只持有已领取的模型。切换目标时旧任务仍可独立结束。 */
    private var active: GalaxyModelView? = null

    /** 单线程烘焙器：一次只烘一颗（与逼近、天图烘焙同一条纪律）。 */
    private val bakeExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "galaxy-departure-bake").apply { isDaemon = true }
        }

    /** 正在离别的星系 id（`null` = 没在跑）。 */
    private var requestedGalaxyId: String? = null

    private class Prepared(
        val view: GalaxyModelView,
        val galaxy: GalaxyModelBake.BakedGalaxy,
        val upload: GalaxyModelRig.Uploaded?,
    )

    private val pending = PendingResource<String, Prepared>(bakeExecutor) { result ->
        result.upload?.let(result.view::discardDeparture)
    }

    /** 建件失败过的星系 id：同一颗不再重试（避免每次离别都白烘 1.3 s）。 */
    private var failedGalaxyId: String? = null

    /** 请求时刻（纳秒）：用来判"烘焙是不是没赶上"。 */
    private var requestedAtNanos = 0L

    /** 表演时钟是否已经起跑（起跑点 = 模型建好的那一帧，不是触发的那一帧）。 */
    private var clockStarted = false

    /** 已走过的表演秒数（只累加 `deltaSeconds`，不读墙钟）。 */
    private var elapsedSeconds = 0.0

    /**
     * 演示用：把时钟钉在某一秒（`null` = 正常推进）。
     *
     * 模拟器的空间层在连续截图里经常整段冻结（KB C20：一套 25 s 的动画只刷新了 2 次），
     * 所以"逐帧看它变小"必须靠**静止在某一秒**再连拍，而不是指望动画被连续截下来。
     */
    private var heldSeconds: Double? = null

    /** 开始那一帧定下的视线方向（单位向量，Stage 坐标）；之后不变。 */
    private var fixedDirection: Vector3? = null

    /** 上一次打日志的进度格（0.5 s 一格）；只为"5 s 里只打 10 行"服务。 */
    private var lastLoggedStep = -1

    /** 是否正在跑一段离别（模型可能还没建好）。 */
    val isRunning: Boolean get() = requestedGalaxyId != null

    /** 正在离别的星系 id（没有则 `null`）。 */
    val galaxyId: String? get() = requestedGalaxyId

    /**
     * 把表演时钟钉在某一秒（演示取证用；见 [heldSeconds]）。
     *
     * @param seconds 要钉住的秒数；`null` = 恢复正常推进。必须在 [start] **之前**或之后立刻调
     */
    fun holdAt(seconds: Double?) {
        heldSeconds = seconds
        if (seconds != null) elapsedSeconds = seconds
    }

    /**
     * 开始一段离别并排入烘焙（幂等：同一颗星系重复调用只花几次比较）。
     *
     * 后台生成并上传一层星点。场景回调只领取当前目标，建实体和着色器底盘。
     *
     * @param galaxyId 刚离开的那颗星系；换一颗会丢掉上一件的模型与烘焙
     */
    fun start(galaxyId: String) {
        if (galaxyId == requestedGalaxyId) return
        active?.close()
        active = null
        pending.clear()
        requestedGalaxyId = null
        clockStarted = false
        elapsedSeconds = 0.0
        fixedDirection = null
        lastLoggedStep = -1
        if (galaxyId == failedGalaxyId) {
            Log.w(TAG_DEPARTURE, "GALAXY-DEPARTURE: 跳过（星系=$galaxyId 上一次建件失败过）")
            return
        }
        requestedGalaxyId = galaxyId
        requestedAtNanos = System.nanoTime()
        Log.i(
            TAG_DEPARTURE,
            "GALAXY-DEPARTURE: 开始 星系=$galaxyId 起点 ${"%.1f".format(GalaxyDepartureTimeline.START_DISTANCE_M)} m" +
                "（全角 ${"%.1f".format(GalaxyDepartureTimeline.angularDiameterDeg(GalaxyDepartureTimeline.START_DISTANCE_M))}°）" +
                " → ${"%.0f".format(GalaxyDepartureTimeline.END_DISTANCE_M)} m" +
                "（<${GalaxyDepartureTimeline.PIXEL_ANGULAR_DIAMETER_DEGREES}°/px）",
        )
        pending.request(galaxyId) {
            // 先用实际材质探测结果决定是否需要贴片。这里只准备资源，读取世界和挂实体仍在领取后。
            val shader = perfTrace("ST/prepare/DepartureDisk") { useShaderDisk() }
            val rig = GalaxyModelView(content, universeWorld, useShaderDisk = shader)
            val galaxy = GalaxyModelBake.bake(galaxyId, withPlate = !shader)
            val upload = try {
                perfTrace("ST/prepare/Departure") {
                    rig.uploadDeparture(galaxy, WarpApproachTimeline.MODEL_DISK_RADIUS_M, GalaxyModelBake.AXIS_RATIO.toDouble())
                }
            } catch (failure: Exception) {
                Log.w(TAG_DEPARTURE, "GALAXY-DEPARTURE: 后台上传失败，沿用同步建件", failure)
                null
            }
            Prepared(rig, galaxy, upload)
        }
    }

    /**
     * 推进一帧：算出该画成什么样，并把模型摆到位。
     *
     * @param deltaSeconds 本帧秒数（乘过演示倍率）；非正值只做"取烘焙结果"，不推进时钟
     * @param eyeM 眼睛位置（Stage 坐标，米）
     * @param directionM 视线方向（**不必**归一化）：只在第一帧用来定方位
     * @return 本帧读数；没在跑（或已放弃）时返回 `null`
     */
    fun advance(deltaSeconds: Float, eyeM: Vector3, directionM: Vector3): GalaxyDepartureVisual? {
        val galaxyId = requestedGalaxyId ?: return null
        takeBakeIfReady()
        val rig = active
        if (rig == null || !rig.isBuilt) {
            // 烘焙没赶上的兜底：超时就整段放弃，别让模型在飞船飞走之后才蹦出来
            val waited = (System.nanoTime() - requestedAtNanos) / 1_000_000_000.0
            if (failedGalaxyId == galaxyId || waited >= MODEL_WAIT_SECONDS) {
                Log.w(
                    TAG_DEPARTURE,
                    "GALAXY-DEPARTURE: 放弃（星系=$galaxyId 模型未就绪 等待=${"%.1f".format(waited)} s" +
                        " 失败=${failedGalaxyId == galaxyId}）—— 窗外直接是虚空",
                )
                stop()
                return null
            }
            return GalaxyDepartureVisual(
                elapsedSeconds = 0.0,
                modelReady = false,
                modelVisible = false,
                modelDistanceM = GalaxyDepartureTimeline.START_DISTANCE_M,
                angularDiameterDeg = GalaxyDepartureTimeline.angularDiameterDeg(
                    GalaxyDepartureTimeline.START_DISTANCE_M,
                ),
                angularDiameterPixels = 0f,
                finished = false,
            )
        }
        rig.ensureUniverseHosted()
        // 世界可能在建件之后才建出来（玩家先开窗后离别，或换房间重建过世界）
        val direction = fixedDirection ?: normalizeOrForward(directionM).also {
            fixedDirection = it
            clockStarted = true
            Log.i(
                TAG_DEPARTURE,
                "GALAXY-DEPARTURE: 模型就绪 星系=$galaxyId 方位=(${"%.2f".format(it.x)}, " +
                    "${"%.2f".format(it.y)}, ${"%.2f".format(it.z)}) 世界=${rig.hostedInUniverseWorld}",
            )
        }
        if (clockStarted && deltaSeconds > 0f && deltaSeconds.isFinite() && heldSeconds == null) {
            elapsedSeconds += deltaSeconds
        }
        heldSeconds?.let { elapsedSeconds = it }
        val visual = GalaxyDepartureTimeline.visualAt(elapsedSeconds, modelReady = true)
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
        )
        rig.setExposure(WarpApproachTimeline.NORMAL_EXPOSURE)
        rig.setVisible(visual.modelVisible)
        logProgress(galaxyId, visual)
        if (visual.finished) {
            Log.i(
                TAG_DEPARTURE,
                "GALAXY-DEPARTURE: 结束 星系=$galaxyId 用时=${"%.2f".format(visual.elapsedSeconds)} s" +
                    " 末距=${"%.0f".format(visual.modelDistanceM)} m" +
                    " 末角径=${"%.3f".format(visual.angularDiameterDeg)}°" +
                    "（${"%.2f".format(visual.angularDiameterPixels)} px）→ 已隐藏",
            )
            stop()
        }
        return visual
    }

    /**
     * 收掉这一段：隐藏模型并释放它的 GPU 资源（幂等，**不**结束烘焙线程）。
     *
     * 下一段离别会重新 `start` 并重新烘一颗（1.3 s）—— 模型只服务一段 5 s 的表演，
     * 留着一张 6 k 星点的网格过夜没有意义。
     */
    fun stop() {
        active?.setVisible(false)
        active?.close()
        active = null
        requestedGalaxyId = null
        pending.clear()
        clockStarted = false
        elapsedSeconds = 0.0
        fixedDirection = null
        lastLoggedStep = -1
        heldSeconds = null
    }

    /** 释放模型与烘焙线程（幂等；拆舞台时调）。 */
    fun close() {
        stop()
        bakeExecutor.shutdownNow()
        Log.i(TAG_DEPARTURE, "GALAXY-DEPARTURE: 已释放（模型与烘焙线程）")
    }

    /** 先核对任务代次，已取消的任务只释放自身资源。 */
    private fun takeBakeIfReady() {
        val id = requestedGalaxyId ?: return
        val result = pending.take(id)?.getOrElse {
            failedGalaxyId = id
            Log.w(TAG_DEPARTURE, "GALAXY-DEPARTURE: 烘焙失败 星系=$id", it)
            return
        } ?: return
        val ready = result.galaxy
        val rig = result.view
        active = rig
        val success = if (result.upload != null) {
            perfTrace("ST/publish/Departure") {
                rig.attachDeparture(result.upload, ready.diskProperties, WarpApproachTimeline.MODEL_DISK_RADIUS_M)
            }
        } else {
            rig.show(
                cloud = ready.cloud,
                plate = ready.plate,
                diskProperties = ready.diskProperties,
                diskRadiusM = WarpApproachTimeline.MODEL_DISK_RADIUS_M,
                axisRatio = GalaxyModelBake.AXIS_RATIO.toDouble(),
            ) != null
        }
        if (!success) {
            failedGalaxyId = ready.galaxyId
            Log.w(TAG_DEPARTURE, "GALAXY-DEPARTURE: 建件失败（星系=${ready.galaxyId}）")
        }
    }

    /**
     * 每 0.5 s 打一行进度（5 s 的表演最多 10 行）。
     *
     * 为什么要打距离与像素：模拟器的空间层出图不稳（KB C20），"我看不见"永远不能当结论；
     * 有了这几行，就能区分"没画出来"与"画小了"，也能核对对数曲线有没有按预期走。
     *
     * @param galaxyId 正在离别的星系
     * @param visual 本帧读数
     */
    private fun logProgress(galaxyId: String, visual: GalaxyDepartureVisual) {
        val step = floor(visual.elapsedSeconds / LOG_STEP_SECONDS).toInt()
        if (step == lastLoggedStep) return
        lastLoggedStep = step
        Log.i(
            TAG_DEPARTURE,
            "GALAXY-DEPARTURE: 星系=$galaxyId t=${"%.2f".format(visual.elapsedSeconds)} s" +
                " 距离=${"%.1f".format(visual.modelDistanceM)} m" +
                " 角径=${"%.2f".format(visual.angularDiameterDeg)}°" +
                "（${"%.1f".format(visual.angularDiameterPixels)} px）" +
                " 可见=${visual.modelVisible}",
        )
    }

    /** 视线退化（零向量 / NaN）时退回 Stage 正前方，避免归一化出 NaN。 */
    private fun normalizeOrForward(direction: Vector3): Vector3 {
        val length = direction.length()
        if (!length.isFinite() || length < MINIMUM_DIRECTION_LENGTH) return Vector3(0f, 0f, -1f)
        return Vector3(direction.x / length, direction.y / length, direction.z / length)
    }

    private companion object {

        /**
         * 等模型的秒数上限（秒）。
         *
         * 32² 底盘 + 6 k 星点在模拟器上 1.3 s（KB C67），给到 3 s 是留一倍余量；
         * 再等下去玩家的飞船已经飞远了，一颗突然出现的星系比"没有表演"更糟。
         */
        const val MODEL_WAIT_SECONDS = 3.0

        /** 进度日志的间隔（秒）。 */
        const val LOG_STEP_SECONDS = 0.5

        /** 方向退化判据（米）：小于它就不信这次视线。 */
        const val MINIMUM_DIRECTION_LENGTH = 1e-4f

        /** 日志标签（与全局 TAG 一致）。 */
        const val TAG_DEPARTURE = "SpaceTraveler"
    }
}
