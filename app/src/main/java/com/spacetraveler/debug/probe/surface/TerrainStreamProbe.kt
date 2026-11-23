package com.spacetraveler.debug.probe.surface

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.ChunkMesh
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.TerrainChunkMeshBuilder
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainLodPolicy
import com.spacetraveler.surface.TerrainStreamRequest
import com.spacetraveler.surface.TerrainStreamState
import com.spacetraveler.surface.TerrainStreamTick
import com.spacetraveler.surface.TerrainStreamer
import com.spacetraveler.surface.adapter.TerrainMeshPool
import com.spacetraveler.surface.adapter.chunkMeshModel
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * T3 流式调度的**设备侧驱动探针**：让 [TerrainStreamer] 在模拟器 / 真机上真的跑一遍。
 *
 * ## 为什么需要它（而不是只靠 JVM 单测）
 *
 * `TerrainStreamerTest` 已经锁住了调度逻辑，但它证明不了三件事：
 *
 * 1. **真实网格能被平台接受** —— 625 顶点、块内相对坐标、顶点色的 [ChunkMesh]
 *    经 [TerrainMeshPool] 走 `createWithMeshModel` / `replaceWithMeshModel`，
 *    坏网格（索引越界、颜色数组长度不符）只会在设备上失败；
 * 2. **上传成本** —— 只有设备上量到的 `replace` 毫秒数说得清"一帧一块"够不够；
 * 3. **常驻在真实调度里生效** —— 毫米档常驻（`pinnedChunks`）是"不淘汰 + 优先生成"，
 *    单测能断言集合，但"跑满若干帧后常驻块仍在画面上、且没被 LRU 归还"要在设备上跑出来。
 *
 * ## 输入是**合成位姿**，这不是"相机驱动"
 *
 * 模拟器里没有着陆路径（调试指令只有 `arrival` / `star` / `tier` / `lever`），相机永远
 * 到不了天体表面 9 m 处；切片 D 的 `terrainRoot`（ENU→Stage）也还没定型。
 * 所以本探针**只借用几何与调度，不主张画面**：
 *
 * - 位姿是显式参数（默认"9 m 悬停"与"305 m 巡航"两个点）；
 * - 池子里的实体**不可见**（见 [TerrainMeshPool] 的类注释）；
 * - 结论只在"调度 / 槽位 / 上传成本"这三件事上成立，**不能**据此说"地形画出来了"。
 *
 * 真实相机下的取证属于切片 D；那时本探针的驱动代码原样可用，只把位姿换掉。
 *
 * ## 三段与判据
 *
 * | 段 | 位姿 | 期望 |
 * | --- | --- | --- |
 * | A | 9 m 悬停 | 常驻 > 0；常驻块一次都不被归还 |
 * | B | 305 m 巡航 | 常驻 = 0（30 m 档外一块都没有） |
 * | C | 回到 9 m 但 `isTerrainEnabled = false` | 逐帧归还，最终 `IDLE`、在画 = 0 |
 *
 * 三段共用同一个 [TerrainStreamer] 与同一个池 —— 真实会话里也是"从贴地到巡航再到离开"，
 * 每段各建一个流送器会把槽位守恒与 LRU 都验成假的。
 *
 * @param content 房间侧容器（池子的实体挂在它下面；不可见时挂哪都一样）
 */
class TerrainStreamProbe(private val content: SpatialViewContent) {

    /** 是否正在跑：第二次 `run` 会被拒，避免两个探针抢同一个池子。 */
    var isRunning: Boolean = false
        private set

    /** 最近一次回执（多行）；没跑过时是一句提示。 */
    private var report: String = "T3-PIN: 还没跑过（`surface pin run` 起一次）"

    /** 当前（或最近一次）探针任务。 */
    private var job: Job? = null

    /** 最近一次回执，供 `surface pin` 逐行打出来。 */
    fun lastReport(): String = report

    /**
     * 起一次探针（异步）。
     *
     * 立刻返回一行提示，**不阻塞调试线程**：装配槽位要建 [slotCapacity] 份网格，
     * 模拟器上约 0.5 s/份 —— 同步等会把调试指令的 HTTP 连接拖到超时。
     *
     * @param scope 探针的生命周期作用域（组合根传主线程作用域：`MeshResource` 的装配与
     *   `replaceWithMeshModel` 都按主线程调用写）
     * @param hoverAltitudeM 悬停段离**平均球面**的高度（米，> 0）；`null` = 9 m
     * @param cruiseAltitudeM 巡航段高度（米，> 0）；`null` = 305 m
     * @param framesPerPhase 每段跑多少帧（60 fps 口径）；`null` = 90
     * @param slotCapacity 槽位数（必须 = `TerrainStreamer.slotCapacity`）；`null` = 9。
     *   四环共 36 块装不进 9 槽，于是能顺带把 `DEGRADED` 的槽位裁剪读数带出来
     * @return 一行提示（正在跑 / 已有一次在跑 / 参数非法）
     */
    fun start(
        scope: CoroutineScope,
        hoverAltitudeM: Double? = null,
        cruiseAltitudeM: Double? = null,
        framesPerPhase: Int? = null,
        slotCapacity: Int? = null,
    ): String {
        val hover = hoverAltitudeM ?: DEFAULT_HOVER_ALTITUDE_M
        val cruise = cruiseAltitudeM ?: DEFAULT_CRUISE_ALTITUDE_M
        val frames = framesPerPhase ?: DEFAULT_FRAMES_PER_PHASE
        val slots = slotCapacity ?: DEFAULT_SLOT_CAPACITY
        if (isRunning) return "T3-PIN: 探针正在跑（等它出回执，再发 `surface pin` 读）"
        if (!hover.isFinite() || hover <= 0.0) {
            return "T3-PIN: 悬停高度必须是正的有限米数（收到 $hover）"
        }
        if (!cruise.isFinite() || cruise <= 0.0) {
            return "T3-PIN: 巡航高度必须是正的有限米数（收到 $cruise）"
        }
        if (frames <= 0) return "T3-PIN: 每段帧数必须 > 0（收到 $frames）"
        if (slots <= 0) return "T3-PIN: 槽位数必须 > 0（收到 $slots）"
        isRunning = true
        report =
            "T3-PIN: 已开始（悬停 ${formatAltitude(hover)} / 巡航 ${formatAltitude(cruise)} " +
                "各 $frames 帧，槽位 $slots）；稍后发 `surface pin` 读回执"
        job =
            scope.launch {
                val text =
                    runCatching {
                            run(
                                hoverAltitudeM = hover,
                                cruiseAltitudeM = cruise,
                                framesPerPhase = frames,
                                slotCapacity = slots,
                            )
                        }
                        .onFailure { Log.w(TAG, "T3-PIN: 探针异常 -> ${it.javaClass.simpleName}: ${it.message}") }
                        .getOrElse { "T3-PIN: 探针异常，未完成（看 T3-PIN 警告）" }
                report = text
                text.lineSequence().forEach { Log.i(TAG, it) }
                isRunning = false
            }
        return report
    }

    /** 场景拆掉时取消未完成的探针（池子的释放由 [run] 的 `finally` 负责）。 */
    fun cancel() {
        job?.cancel()
        job = null
        isRunning = false
    }

    /**
     * 跑完三段并拼出回执。
     *
     * @return 多行文本（每行都已带 `T3-PIN:` 前缀，可直接进日志）
     */
    private suspend fun run(
        hoverAltitudeM: Double,
        cruiseAltitudeM: Double,
        framesPerPhase: Int,
        slotCapacity: Int,
    ): String {
        val body = BodyScale(radiusM = EARTH_RADIUS_M, gravityG = 1.0, hasAtmosphere = true, seed = BODY_SEED)
        val field = TerrainHeightField.forBody(body)
        // 太阳方向只为顶点色：指向 +X。高度是方向的纯函数，取哪个方向都不影响几何。
        val sunDirection = DoubleVec3(1.0, 0.0, 0.0)
        // 脚下方向取 +Y 面中心：远离立方球 12 个角点（角点处 3×3 邻块更容易越界被丢掉）
        val subPoint = DoubleVec3(0.0, 1.0, 0.0)

        val streamer = TerrainStreamer(slotCapacity = slotCapacity)
        val pool = TerrainMeshPool(content = content, slotCapacity = slotCapacity)
        val builtMeshes = HashMap<TerrainChunkKey, ChunkMesh>()
        try {
            val placeholder =
                TerrainChunkMeshBuilder.build(
                    key = placeholderKey(subPoint, hoverAltitudeM),
                    field = field,
                    body = body,
                    sunDirection = sunDirection,
                )
            // 每个槽位各自一份模型：`createWithMeshModel` 会持有点集，复用同一个对象没有依据
            if (!pool.prepare { chunkMeshModel(placeholder) }) {
                return "T3-PIN: 槽位建件失败（池子不够 / 模型被拒，看 T3-POOL 警告）"
            }
            Log.i(
                TAG,
                "T3-PIN: ${pool.describe()} 建件合计=%.1fms 最坏=%.1fms"
                    .format(Locale.US, pool.createTotalMs, pool.createMaxMs),
            )

            val hover =
                runPhase(
                    name = "A 悬停${formatAltitude(hoverAltitudeM)}",
                    streamer = streamer,
                    pool = pool,
                    field = field,
                    body = body,
                    sunDirection = sunDirection,
                    subPoint = subPoint,
                    altitudeM = hoverAltitudeM,
                    frames = framesPerPhase,
                    terrainEnabled = true,
                    builtMeshes = builtMeshes,
                )
            val cruise =
                runPhase(
                    name = "B 巡航${formatAltitude(cruiseAltitudeM)}",
                    streamer = streamer,
                    pool = pool,
                    field = field,
                    body = body,
                    sunDirection = sunDirection,
                    subPoint = subPoint,
                    altitudeM = cruiseAltitudeM,
                    frames = framesPerPhase,
                    terrainEnabled = true,
                    builtMeshes = builtMeshes,
                )
            // 离开地形带：位姿仍停在悬停点，但组合根判定"这一帧不许用真几何"
            val leave =
                runPhase(
                    name = "C 离带（仍悬停${formatAltitude(hoverAltitudeM)}）",
                    streamer = streamer,
                    pool = pool,
                    field = field,
                    body = body,
                    sunDirection = sunDirection,
                    subPoint = subPoint,
                    altitudeM = hoverAltitudeM,
                    frames = framesPerPhase,
                    terrainEnabled = false,
                    builtMeshes = builtMeshes,
                )

            val pinnedWorks = hover.pinnedChunkCount > 0 && cruise.pinnedChunkCount == 0
            val pinnedSurvived = hover.pinnedEvictedCount == 0
            val balanceOk = hover.slotBalanceOk && cruise.slotBalanceOk && leave.slotBalanceOk
            val uploadOk =
                pool.uploadFailureCount == 0 &&
                    hover.failedBuilds + cruise.failedBuilds + leave.failedBuilds == 0
            val leftCleanly = leave.finalState == TerrainStreamState.IDLE && leave.resident == 0
            val allOk = pinnedWorks && pinnedSurvived && balanceOk && uploadOk && leftCleanly
            return buildString {
                append(pool.describe()).append('\n')
                append(hover.describe()).append('\n')
                append(cruise.describe()).append('\n')
                append(leave.describe()).append('\n')
                append("T3-PIN: 判据 常驻生效=").append(yesNo(pinnedWorks))
                append("（悬停 ").append(hover.pinnedChunkCount).append(" 块 / 巡航 ")
                append(cruise.pinnedChunkCount).append(" 块）")
                append(" 常驻被淘汰=").append(hover.pinnedEvictedCount)
                append(" 槽位守恒=").append(yesNo(balanceOk))
                append(" 上传失败=").append(pool.uploadFailureCount)
                append(" 离带清空=").append(yesNo(leftCleanly))
                append(" 综合=").append(yesNo(allOk))
            }
        } finally {
            builtMeshes.clear()
            pool.close()
        }
    }

    /**
     * 跑一段：每帧喂请求、执行生成 / 上传 / 归还。
     *
     * ## 生成为什么在 `Dispatchers.Default` 上
     *
     * `TerrainChunkMeshBuilder.build` 是 625 个顶点 × 多层噪声的 CPU 活，真实组合根也放在
     * 后台线程。这里用 `withContext` 而不是 `launch`：调度必须**等到结果**才能报告
     * `onBuildFinished`，而 `withContext` 只挂起、不阻塞主线程
     * （`modular-decoupling.mdc` §三：不要在 UI 线程同步等）。
     *
     * @param builtMeshes 生成完、还没上传的顶点（跨段保留：块的几何是方向的纯函数，
     *   换段后同一块仍是同一份顶点，丢掉只会白付一次生成）
     */
    private suspend fun runPhase(
        name: String,
        streamer: TerrainStreamer,
        pool: TerrainMeshPool,
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        subPoint: DoubleVec3,
        altitudeM: Double,
        frames: Int,
        terrainEnabled: Boolean,
        builtMeshes: MutableMap<TerrainChunkKey, ChunkMesh>,
    ): PhaseReport {
        val plan =
            TerrainLodPolicy.plan(
                bodySeed = body.seed,
                bodyRadiusM = body.radiusM,
                subPointDirection = subPoint,
                eyeAltitudeM = altitudeM,
            )
        // 位姿在本段内不动，所以常驻集算一次就够（真实组合根是每帧算，代价是 27 次 sqrt）
        val pinned =
            if (terrainEnabled) {
                TerrainLodPolicy.millimeterPinnedChunks(plan, body.radiusM, subPoint, altitudeM)
            } else {
                emptySet()
            }
        var builds = 0
        var uploads = 0
        var evictions = 0
        var pinnedEvicted = 0
        var failedBuilds = 0
        var lastTick: TerrainStreamTick? = null
        for (frame in 1..frames) {
            val tick =
                streamer.update(
                    TerrainStreamRequest(
                        bodySeed = body.seed,
                        bodyRadiusM = body.radiusM,
                        subPointDirection = subPoint,
                        eyeAltitudeM = altitudeM,
                        // 舷窗朝正下方看：让"同环内按注视夹角排序"这条也走一遍真实分支
                        viewDirection = subPoint,
                        deltaSeconds = FRAME_SECONDS,
                        isTerrainEnabled = terrainEnabled,
                        pinnedChunks = pinned,
                    ),
                )
            lastTick = tick
            for (task in tick.builds) {
                builds++
                val chunk =
                    runCatching {
                            withContext(Dispatchers.Default) {
                                TerrainChunkMeshBuilder.build(
                                    key = task.key,
                                    field = field,
                                    body = body,
                                    sunDirection = sunDirection,
                                )
                            }
                        }
                        .onFailure { Log.w(TAG, "T3-PIN: 生成失败 ${task.key.path()} -> ${it.message}") }
                        .getOrNull()
                if (chunk == null) {
                    failedBuilds++
                    streamer.onBuildFailed(task.key)
                    continue
                }
                // 算完时已经不需要的块由调度直接丢弃并归还槽位，这份顶点也不要留着
                if (streamer.onBuildFinished(task.key)) {
                    builtMeshes[task.key] = chunk
                }
            }
            for (task in tick.uploads) {
                uploads++
                val chunk = builtMeshes.remove(task.key)
                if (chunk == null) {
                    failedBuilds++
                    streamer.onUploadFailed(task.key)
                    continue
                }
                if (pool.upload(task.slotIndex, task.key, chunk)) {
                    streamer.onUploadFinished(task.key)
                } else {
                    streamer.onUploadFailed(task.key)
                }
            }
            for (key in tick.evictions) {
                evictions++
                // 常驻块被归还就是"常驻失效"——这是本探针最想看见的一条判据
                if (pinned.contains(key)) pinnedEvicted++
                pool.hide(key)
            }
            // 每帧让 16 ms：不是拿时间当同步机制，而是复现 60 fps 的令牌桶节奏
            // （"每秒新块 ≤ 8"只在真实帧间隔下才有意义）
            delay(FRAME_INTERVAL_MS)
        }
        val tick =
            lastTick
                ?: return PhaseReport(
                    name = name,
                    finalState = TerrainStreamState.IDLE,
                    frames = 0,
                    lastTick = null,
                    builds = 0,
                    uploads = 0,
                    evictions = 0,
                    pinnedEvictedCount = 0,
                    slotBalance = slotBalance(streamer),
                    slotCapacity = streamer.slotCapacity,
                    failedBuilds = 0,
                )
        return PhaseReport(
            name = name,
            finalState = tick.state,
            frames = frames,
            lastTick = tick,
            builds = builds,
            uploads = uploads,
            evictions = evictions,
            pinnedEvictedCount = pinnedEvicted,
            slotBalance = slotBalance(streamer),
            slotCapacity = streamer.slotCapacity,
            failedBuilds = failedBuilds,
        )
    }

    /**
     * 一段的结果。
     *
     * @param lastTick 本段最后一帧的原始读数（`null` = 一帧都没跑）
     */
    private data class PhaseReport(
        val name: String,
        val finalState: TerrainStreamState,
        val frames: Int,
        val lastTick: TerrainStreamTick?,
        val builds: Int,
        val uploads: Int,
        val evictions: Int,
        val pinnedEvictedCount: Int,
        val slotBalance: Int,
        val slotCapacity: Int,
        val failedBuilds: Int,
    ) {

        /** 本段最后一帧生效的常驻块数。 */
        val pinnedChunkCount: Int get() = lastTick?.pinnedChunkCount ?: 0

        /** 已在画面上的块数。 */
        val resident: Int get() = lastTick?.residentChunkCount ?: 0

        /** 槽位守恒：在画 + 在飞 + 待传 + 上传中 + 空闲 必须恰好等于槽位总数。 */
        val slotBalanceOk: Boolean get() = slotBalance == slotCapacity

        /** 一行读数（`T3-PIN:` 前缀 + 段名 + 调度计数）。 */
        fun describe(): String {
            val tick = lastTick
            val wanted = tick?.wantedChunkCount ?: 0
            val dropped = tick?.droppedByCapacity ?: 0
            val droppedPinned = tick?.droppedPinnedCount ?: 0
            return "T3-PIN: $name 帧=$frames 状态=$finalState 计划=$wanted 丢=$dropped " +
                "常驻=$pinnedChunkCount 弃常驻=$droppedPinned 生成=$builds 上传=$uploads 归还=$evictions " +
                "淘汰常驻=$pinnedEvictedCount 在画=$resident 槽位=$slotBalance/$slotCapacity 建件失败=$failedBuilds"
        }
    }

    /** 占位网格用的块：悬停高度下最近一环的第一块（顶点数与真实块完全一致）。 */
    private fun placeholderKey(subPoint: DoubleVec3, altitudeM: Double): TerrainChunkKey =
        TerrainLodPolicy
            .plan(
                bodySeed = BODY_SEED,
                bodyRadiusM = EARTH_RADIUS_M,
                subPointDirection = subPoint,
                eyeAltitudeM = altitudeM,
                ringCount = 1,
            )
            .first()
            .chunks
            .first()

    private companion object {
        /** 日志标签（与全项目一致）。 */
        const val TAG = "SpaceTraveler"

        /** 地球半径（米）：地形级别表与真实尺度都按它标定（`TerrainChunkKey` 的级别注释）。 */
        const val EARTH_RADIUS_M = 6_371_000.0

        /** 探针用的固定天体种子：同一份几何每次跑都一样，回执可复现。 */
        const val BODY_SEED = 20_261_117L

        /** 默认悬停高度（米）：与设计里"9 m 悬停 ⇒ L19 / 19 m 块"的口径一致。 */
        const val DEFAULT_HOVER_ALTITUDE_M = 9.0

        /** 默认巡航高度（米）：设计里"305 m 巡航 ⇒ L11"的口径。 */
        const val DEFAULT_CRUISE_ALTITUDE_M = 305.0

        /**
         * 每段默认帧数：90 帧 ≈ 1.5 s。
         *
         * 为什么是 90：令牌桶是 8 块/秒 + burst 2 s，90 帧足够把 9 个槽位填满并让 LRU 跑几轮；
         * 再长只是在重复同样的状态，回执不会多出信息。
         */
        const val DEFAULT_FRAMES_PER_PHASE = 90

        /**
         * 默认槽位数：9。
         *
         * 为什么不是产品的 36：装配要建 36 份 625 顶点网格（模拟器实测 90 ms/份含挂载 ⇒ ~3.3 s），
         * 而本探针验的是"常驻不被淘汰"，9 个槽位已经装得下最近一环的全部常驻块；
         * 同时 9 < 36（四环）会自动走到 `DEGRADED` 的槽位裁剪分支，顺带把"丢="读数带出来。
         */
        const val DEFAULT_SLOT_CAPACITY = 9

        /** 一帧的秒数（60 fps）：令牌桶按秒累积，用错的帧长会让"每秒新块"失真。 */
        const val FRAME_SECONDS = 1.0 / 60.0

        /** 帧间隔（毫秒）：只复现 60 fps 节奏，不是同步机制。 */
        const val FRAME_INTERVAL_MS = 16L

        /** 槽位守恒的左边：在画 + 在飞 + 待传 + 上传中 + 空闲。 */
        fun slotBalance(streamer: TerrainStreamer): Int =
            streamer.residentChunkCount +
                streamer.inFlightCount +
                streamer.pendingUploadCount +
                streamer.uploadingCount +
                streamer.freeSlotCount

        /** 判据文案：`是` / `否`（回执里读起来比 true/false 顺）。 */
        fun yesNo(value: Boolean): String = if (value) "是" else "否"

        /** 高度文案：悬停是米级，巡航是百米级，整数米够读。 */
        fun formatAltitude(altitudeM: Double): String =
            if (altitudeM < 1_000.0) {
                "%.0fm".format(Locale.US, altitudeM)
            } else {
                "%.2fkm".format(Locale.US, altitudeM / 1_000.0)
            }
    }
}
