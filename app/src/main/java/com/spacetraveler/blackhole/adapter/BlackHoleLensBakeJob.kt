package com.spacetraveler.blackhole.adapter

import android.util.Log
import com.spacetraveler.blackhole.BlackHoleGlowPaths
import com.spacetraveler.blackhole.BlackHoleImage
import com.spacetraveler.blackhole.BlackHoleLensPixels

private const val TAG_BLACK_HOLE_BAKE = "SpaceTraveler"

/**
 * 黑洞透镜贴图的**后台烘焙作业**。
 *
 * ## 为什么要后台
 *
 * 512² 在模拟器上实测 ≈ 5.6 s（2026-11-25 日志）。同步烘会把那一帧卡住 5.6 s ——
 * 抵达动画硬停、帧率归零，违反"逐帧渐变"（`first-principles.mdc` 原则 2）。
 * 所以像素计算放这里，帧线程只做 `Bitmap.setPixels` + 建贴图（几毫秒）。
 *
 * ## 使用方式
 *
 * ```
 * val job = BlackHoleLensBakeJob(seed = starSeed, sizePx = 512).start()
 * // 帧循环里：
 * if (job.finished) {
 *     val pixels = job.pixels   // null = 失败 / 被取消
 * }
 * ```
 *
 * 帧线程在作业完成之前**用吸积环贴图降级**（见 `PortholeSpace.ensureBlackHoleGlow`），
 * 不画空场景。作业是守护线程：场景关掉时进程退出不会被它拖住；
 * 关场景 / 换天体会 [cancel]，避免白烧 CPU。
 *
 * @param seed 盘面湍流种子（由天体名派生；同一个种子给出同一张盘）
 * @param sizePx 贴图边长（纹素）
 * @param inclinationDegrees 盘面倾角（度）
 * @param exposure 色调映射曝光
 */
class BlackHoleLensBakeJob(
    val seed: Long,
    val sizePx: Int = BlackHoleGlowPaths.BAKED_TEXTURE_SIZE_PX,
    val inclinationDegrees: Double = BlackHoleGlowPaths.BAKED_INCLINATION_DEGREES,
    val exposure: Double = BlackHoleImage.DEFAULT_EXPOSURE,
) {

    /** 烘焙结果（行优先 ARGB）；`null` = 还没好 / 失败 / 被取消。 */
    @Volatile
    var pixels: IntArray? = null
        private set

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
                    val result =
                        BlackHoleLensPixels.bake(
                            sizePx = sizePx,
                            seed = seed,
                            inclinationDegrees = inclinationDegrees,
                            exposure = exposure,
                            isCancelled = { cancelled },
                        )
                    pixels = result
                    val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
                    if (result == null) {
                        Log.i(TAG_BLACK_HOLE_BAKE, "BLACKHOLE: 透镜贴图烘焙被取消（已用 ${elapsedMs}ms）")
                    } else {
                        Log.i(
                            TAG_BLACK_HOLE_BAKE,
                            "BLACKHOLE: 透镜贴图烘焙完成 ${sizePx}x${sizePx} " +
                                "倾角=${"%.1f".format(inclinationDegrees)}° " +
                                "种子=0x${java.lang.Long.toHexString(seed)} 耗时=${elapsedMs}ms",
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

    /** 取消（场景关闭 / 换天体）。已经结束的作业不受影响。 */
    fun cancel() {
        cancelled = true
    }
}
