package com.spacetraveler.blackhole.adapter

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.blackhole.BlackHoleGlowPaths
import com.spacetraveler.blackhole.BlackHoleImage
import com.spacetraveler.blackhole.BlackHoleLensPixels
import com.spacetraveler.platform.StagedResourceBatch
import java.util.concurrent.Executor

private const val TAG_BLACK_HOLE_BAKE = "SpaceTraveler"

/**
 * 黑洞透镜贴图的**后台烘焙作业**：一次零测地线 + 若干帧着色（吸积盘流转）。
 *
 * ## 为什么要后台
 *
 * 几何（ODE）在模拟器上实测 ≈ 3 s @384²、≈5.6 s @512²（2026-11-25 日志）。
 * 同步烘会把那一帧卡住几秒 —— 抵达动画硬停、帧率归零，违反"逐帧渐变"
 * （`first-principles.mdc` 原则 2）。像素烘焙完毕后由 [pollTextures] 在资源线程逐张注册。
 * 空间线程每次只接收一个句柄，整组成功后才发布。
 *
 * ## 为什么产出**多帧**
 *
 * 光路与时间无关，只有盘面花纹在动（见 [BlackHoleLensPixels]）。
 * 所以先 [BlackHoleLensPixels.bakeGeometry] 一次，再用不同的 `timeRs`
 * 着色 [BlackHoleGlowPaths.ANIMATION_FRAME_COUNT] 次：
 *
 * | 步骤 | 模拟器成本 |
 * | --- | --- |
 * | 几何（一次） | ≈3 s @384² |
 * | 每帧着色 | ≈0.3–0.8 s @384² |
 * | 合计（6 帧） | ≈5–8 s |
 *
 * 每帧重跑 ODE 的方案要 18–34 s，且每帧都要重新付"光线追踪"这笔钱，已放弃。
 *
 * ## 使用方式
 *
 * ```
 * val job = BlackHoleLensBakeJob(seed = starSeed).start()
 * // 帧循环里：
 * if (job.finished) {
 *     val frames = job.frames   // null = 失败 / 被取消
 * }
 * ```
 *
 * 帧线程在作业完成之前**用吸积环贴图降级**（见 `PortholeSpace.ensureBlackHoleGlow`），
 * 不画空场景。作业是守护线程：场景关掉时进程退出不会被它拖住；
 * 关场景 / 换天体会 [cancel]，避免白烧 CPU。
 *
 * @param seed 盘面湍流种子（由天体名派生；同一个种子给出同一套盘）
 * @param sizePx 贴图边长（纹素）
 * @param inclinationDegrees 盘面倾角（度）
 * @param exposure 色调映射曝光
 * @param frameCount 动画帧数（≥ 1；1 = 不动的静态盘）
 * @param phaseStepRs 相邻帧之间的时间步（`R_s/c`）
 */
class BlackHoleLensBakeJob(
    val seed: Long,
    val sizePx: Int = BlackHoleGlowPaths.ANIMATION_TEXTURE_SIZE_PX,
    val inclinationDegrees: Double = BlackHoleGlowPaths.BAKED_INCLINATION_DEGREES,
    val exposure: Double = BlackHoleImage.DEFAULT_EXPOSURE,
    val frameCount: Int = BlackHoleGlowPaths.ANIMATION_FRAME_COUNT,
    val phaseStepRs: Double = BlackHoleGlowPaths.ANIMATION_PHASE_STEP_RS,
) {

    /** 全部动画帧（行优先 ARGB）；`null` = 还没好 / 失败 / 被取消。 */
    @Volatile
    var frames: List<IntArray>? = null
        private set

    /** 第一帧（= 静态帧）；帧线程在"只想要一张图"的路径上用它。 */
    val firstFrame: IntArray? get() = frames?.firstOrNull()

    /** 失败原因（帧线程打日志用）；取消不算失败。 */
    @Volatile
    var failure: Throwable? = null
        private set

    /** 作业是否已经结束（成功 / 失败 / 取消都算结束）。 */
    @Volatile
    var finished: Boolean = false
        private set

    /** 取消标记：置位后后台线程在下一行开始时退出。 */
    @Volatile
    private var cancelled: Boolean = false

    /** 后台线程名（出现在平台线程列表里，便于排查"谁在烧 CPU"）。 */
    private val thread: Thread =
        Thread(
            {
                val startedAtNanos = System.nanoTime()
                try {
                    val geometry =
                        BlackHoleLensPixels.bakeGeometry(
                            sizePx = sizePx,
                            inclinationDegrees = inclinationDegrees,
                            isCancelled = { cancelled },
                        )
                    if (geometry == null) {
                        Log.i(TAG_BLACK_HOLE_BAKE, "BLACKHOLE: 透镜几何烘焙被取消")
                    } else {
                        val geometryMs = (System.nanoTime() - startedAtNanos) / 1_000_000
                        val produced = ArrayList<IntArray>(frameCount.coerceAtLeast(1))
                        for (frame in 0 until frameCount.coerceAtLeast(1)) {
                            val shaded =
                                BlackHoleLensPixels.shade(
                                    geometry = geometry,
                                    seed = seed,
                                    timeRs = frame * phaseStepRs,
                                    exposure = exposure,
                                    isCancelled = { cancelled },
                                )
                            if (shaded == null) break
                            produced += shaded
                        }
                        if (produced.size == frameCount.coerceAtLeast(1)) {
                            frames = produced
                        }
                        val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
                        Log.i(
                            TAG_BLACK_HOLE_BAKE,
                            "BLACKHOLE: 透镜贴图烘焙完成 ${sizePx}x$sizePx 帧数=${produced.size} " +
                                "命中像素=${geometry.hitCount()} 几何=${geometryMs}ms " +
                                "合计=${elapsedMs}ms 倾角=${"%.1f".format(inclinationDegrees)}° " +
                                "种子=0x${java.lang.Long.toHexString(seed)}",
                        )
                    }
                } catch (t: Throwable) {
                    // OOM 之类的 Error 也要接住：否则线程静默死掉，帧线程永远等不到 finished
                    failure = t
                    Log.w(TAG_BLACK_HOLE_BAKE, "BLACKHOLE: 透镜贴图烘焙失败 -> ${t.javaClass.simpleName}: ${t.message}")
                } finally {
                    finished = true
                }
            },
            "BlackHoleLensBake-$sizePx",
        ).apply {
            isDaemon = true
        }

    /** 启动后台烘焙（幂等：重复调用只会启动一次）。 */
    fun start(): BlackHoleLensBakeJob {
        runCatching { thread.start() }
            .onFailure { Log.w(TAG_BLACK_HOLE_BAKE, "BLACKHOLE: 烘焙线程启动失败 -> ${it.message}") }
        return this
    }

    private var uploads: StagedResourceBatch<TextureResource>? = null

    /** 仅空间线程调用。像素和注册任务都已完成才移交整组资源。 */
    internal fun pollTextures(
        worker: Executor,
        accept: (TextureResource) -> Unit,
    ): Result<List<TextureResource>>? {
        if (!finished || cancelled) return null
        val images = frames
        if (images == null || images.size != frameCount.coerceAtLeast(1)) {
            return Result.failure(failure ?: IllegalStateException("透镜像素帧不完整"))
        }
        val batch = uploads ?: StagedResourceBatch(
            count = images.size,
            worker = worker,
            discard = { stale: TextureResource ->
                Handler(Looper.getMainLooper()).post { runCatching { stale.close() } }
            },
            create = { index -> createBlackHoleLensTexture(images[index], sizePx) },
        ).also { uploads = it }
        return batch.poll(accept)
    }

    /** 空间线程取消烘焙，同时回收已创建但未交接的贴图。 */
    fun cancel() {
        cancelled = true
        uploads?.clear()
    }
}
