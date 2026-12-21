package com.spacetraveler.star.adapter

import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.star.StarAppearance
import com.spacetraveler.star.StarCorona
import com.spacetraveler.star.StarLimbStructures
import com.spacetraveler.star.StarSurfaceDisc

private const val TAG_STAR_BAKE = "SpaceTraveler"

/**
 * 恒星**圆面 + 日冕贴图**的后台烘焙作业。
 *
 * ## 为什么必须有它（BUG-0203）
 *
 * 模拟器实测：512² 圆面贴图在主线程上要 **910 ms**（CPU 烘焙 605 + GPU 上传 305），
 * 512² 日冕再 **400 ms**（烘焙约 220 + 上传约 180），换一颗星合计约 **1.3 s** 的整帧停顿，
 * 期间调试通道 1.8 s 内的指令都执行不到。而这两笔成本**都不需要主线程**：
 *
 * | 步骤 | 能否搬走 | 依据 |
 * | --- | --- | --- |
 * | 逐纹素光栅（[starSurfaceArgbPixels] / [coronaArgbPixels]） | 能，本来就是纯 Kotlin | — |
 * | `Bitmap.createBitmap` + `setPixels` | 能，`Bitmap` 不是渲染线程对象 | — |
 * | `TextureResource.create(Bitmap)` | 能，**模拟器已验证** | KB C50（无 `@MainThread`；项目 T2 窗面早就在后台建图） |
 *
 * ## 降级策略：**先降级、后替换**（对应交接里"先降级还是先等"的前置问题）
 *
 * 作业不保证在"挂上星体"那一帧就绪，所以调用方先用 96² 的占位贴图
 * （[PLACEHOLDER_TEXTURE_SIZE_PX]，同一套配方）把星体画出来；本作业完成后再换成 512²。
 * 选"先降级"而不是"先等"的理由：
 *
 * 1. 等 = 主线程停 1.3 s，正是要修的缺陷；
 * 2. 占位与成品只差清晰度（同配方、同颜色、同临边昏暗、同冕流相位），
 *    换图那一刻不是"换脸"，符合 `first-principles.mdc` 原则 2 的"不许硬切"；
 * 3. 抵达动画的起点角径只有 0.7°，那时 96 纹素已经够用 —— 玩家大概率看不到占位。
 *
 * ## 线程与所有权
 *
 * - 后台线程只写本类字段，**不碰 ECS**；帧线程 [takeSurfaceTexture] / [takeCoronaTexture]
 *   取走后由调用方负责 `close()`（与 `PortholeSpace.releaseStarResources` 记账一致）。
 * - 若后台 `TextureResource.create` 被平台拒绝（没有渲染上下文之类），保留像素数组，
 *   由帧线程 [takeSurfacePixels] 取回、在主线程补建一次 —— 慢，但不会让星体没表面。
 * - 换星 / 关场景必须 [cancel] + [close]：线程是守护线程，但仍在烧 CPU。
 *
 * @param appearance 光球外观（基色 / 米粒 / 黑子 / 种子）
 * @param seed 天体种子（日冕冕流相位、光球米粒相位同源）
 * @param surfaceSizePx 圆面贴图边长（纹素）
 * @param coronaSizePx 日冕贴图边长（纹素）
 * @param bakeCorona `false` = 只要圆面（黑洞的"光晕"走引力透镜烘焙，不用日冕贴图）
 * @param limbSizePx 圆面外结构（日珥）贴图边长（纹素）
 * @param bakeLimb `false` = 不要日珥层（致密残骸 / 无对流恒星）
 */
class StarSurfaceBakeJob(
    val appearance: StarAppearance,
    val seed: Long,
    val surfaceSizePx: Int = StarSurfaceDisc.TEXTURE_SIZE_PX,
    val coronaSizePx: Int = CORONA_TEXTURE_SIZE_PX,
    val bakeCorona: Boolean = true,
    val limbSizePx: Int = StarLimbStructures.TEXTURE_SIZE_PX,
    val bakeLimb: Boolean = StarLimbStructures.hasStructures(appearance),
    val photosphereGlow: Boolean = true,
) {

    /** 所有跨线程字段共用一把锁：发布 / 取走 / 关闭都是短临界区。 */
    private val lock = Any()

    /** 圆面贴图（后台建好、还没被取走）。 */
    @Volatile
    private var surfaceTexture: TextureResource? = null

    /** 日冕贴图（后台建好、还没被取走）。 */
    @Volatile
    private var coronaTexture: TextureResource? = null

    /** 圆面外结构（日珥）贴图（后台建好、还没被取走）。 */
    @Volatile
    private var limbTexture: TextureResource? = null

    /** 后台建图失败时留下的像素（帧线程补建用）。 */
    @Volatile
    private var surfacePixels: IntArray? = null

    /** 同上，日冕。 */
    @Volatile
    private var coronaPixels: IntArray? = null

    /** 同上，日珥。 */
    @Volatile
    private var limbPixels: IntArray? = null

    /** 作业是否结束（成功 / 失败 / 取消都算结束）。 */
    @Volatile
    var finished: Boolean = false
        private set

    /** 失败原因（取消不算失败）。 */
    @Volatile
    var failure: Throwable? = null
        private set

    /** 取消标记；置位后后台线程在下一段开始前退出。 */
    @Volatile
    private var cancelled: Boolean = false

    /** 已关闭标记：关闭之后不再发布新贴图（避免取不到就泄漏）。 */
    private var closed: Boolean = false

    /** 后台线程名（出现在平台线程列表里，便于排查"谁在烧 CPU"）。 */
    private val thread: Thread =
        Thread({ run() }, "StarSurfaceBake-${surfaceSizePx}").apply { isDaemon = true }

    /** 启动后台烘焙（幂等：重复调用只会启动一次）。 */
    fun start(): StarSurfaceBakeJob {
        runCatching { thread.start() }
            .onFailure { Log.w(TAG_STAR_BAKE, "STAR-BAKE: 烘焙线程启动失败 -> ${it.message}") }
        return this
    }

    /** 取消：后台线程在下一个检查点退出。已经产出的贴图仍由 [close] 负责释放。 */
    fun cancel() {
        cancelled = true
    }

    /**
     * 取走已经建好的圆面贴图。
     *
     * @return 贴图；`null` = 还没好 / 后台建图失败（这时看 [takeSurfacePixels]）
     */
    fun takeSurfaceTexture(): TextureResource? = synchronized(lock) {
        surfaceTexture.also { surfaceTexture = null }
    }

    /** 取走已经建好的日冕贴图；`null` = 还没好。 */
    fun takeCoronaTexture(): TextureResource? = synchronized(lock) {
        coronaTexture.also { coronaTexture = null }
    }

    /** 取走已经建好的日珥贴图；`null` = 还没好 / 本星没有这一层。 */
    fun takeLimbTexture(): TextureResource? = synchronized(lock) {
        limbTexture.also { limbTexture = null }
    }

    /**
     * 取走后台建图失败时留下的圆面像素（帧线程在主线程补建）。
     *
     * 取走即清空：同一份像素只会补建一次。
     */
    fun takeSurfacePixels(): IntArray? = synchronized(lock) {
        surfacePixels.also { surfacePixels = null }
    }

    /** 取走后台建图失败的日冕像素；语义与 [takeSurfacePixels] 相同。 */
    fun takeCoronaPixels(): IntArray? = synchronized(lock) {
        coronaPixels.also { coronaPixels = null }
    }

    /** 取走后台建图失败的日珥像素；语义与 [takeSurfacePixels] 相同。 */
    fun takeLimbPixels(): IntArray? = synchronized(lock) {
        limbPixels.also { limbPixels = null }
    }

    /**
     * 关闭本作业还留着的贴图（调用方没取走的那部分）。
     *
     * **幂等**。换星 / 关场景时在 [cancel] 之后调用；已经取走交给材质的贴图不在这里关
     * （所有权已经转移，由 `PortholeSpace.releaseStarResources` 统一记账）。
     */
    fun close() {
        val leftovers =
            synchronized(lock) {
                closed = true
                listOfNotNull(surfaceTexture, coronaTexture, limbTexture).also {
                    surfaceTexture = null
                    coronaTexture = null
                    limbTexture = null
                    surfacePixels = null
                    coronaPixels = null
                    limbPixels = null
                }
            }
        leftovers.forEach { runCatching { it.close() } }
    }

    /** 后台线程主体：先圆面、再日冕、再日珥；每段都检查取消与关闭。 */
    private fun run() {
        val startedAtNanos = System.nanoTime()
        try {
            bakeSurface(startedAtNanos)
            if (bakeCorona) bakeCorona(startedAtNanos)
            if (bakeLimb) bakeLimb(startedAtNanos)
        } catch (t: Throwable) {
            // OOM 之类的 Error 也要接住：否则帧线程永远等不到 finished
            failure = t
            Log.w(TAG_STAR_BAKE, "STAR-BAKE: 贴图烘焙失败 -> ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            finished = true
            val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
            Log.i(
                TAG_STAR_BAKE,
                "STAR-BAKE: 后台烘焙结束 ${elapsedMs}ms（圆面 ${surfaceSizePx}² · " +
                    (if (bakeCorona) "日冕 ${coronaSizePx}²" else "日冕 跳过") + "）" +
                    if (cancelled) "（已取消）" else "",
            )
        }
    }

    /** 圆面：光栅 → 后台建图 → 发布（失败则留像素给主线程）。 */
    private fun bakeSurface(startedAtNanos: Long) {
        if (cancelled) return
        val bakedAtNanos = System.nanoTime()
        val pixels = starSurfaceArgbPixels(surfaceSizePx, appearance)
        val rasterMs = (System.nanoTime() - bakedAtNanos) / 1_000_000
        if (cancelled) return
        val texture =
            runCatching { textureFromArgbPixels(pixels, surfaceSizePx) }
                .onFailure {
                    Log.w(
                        TAG_STAR_BAKE,
                        "STAR-BAKE: 后台建圆面贴图失败，改由主线程补建 -> ${it.message}",
                    )
                }
                .getOrNull()
        val uploadMs = (System.nanoTime() - bakedAtNanos) / 1_000_000 - rasterMs
        val totalMs = (System.nanoTime() - startedAtNanos) / 1_000_000
        if (texture == null) {
            synchronized(lock) { if (!closed) surfacePixels = pixels }
            return
        }
        val taken = synchronized(lock) {
            if (closed) {
                true
            } else {
                surfaceTexture = texture
                false
            }
        }
        if (taken) {
            runCatching { texture.close() }
            return
        }
        Log.i(
            TAG_STAR_BAKE,
            "STAR-BAKE: 圆面贴图 ${surfaceSizePx}² 后台就绪 光栅=${rasterMs}ms " +
                "建图=${uploadMs}ms 合计=${totalMs}ms ${appearance.describe()}",
        )
    }

    /** 日冕：与圆面同一套流程。 */
    private fun bakeCorona(startedAtNanos: Long) {
        if (cancelled) return
        val bakedAtNanos = System.nanoTime()
        val pixels = coronaArgbPixels(coronaSizePx, seed, StarCorona.DISC_EDGE_RATIO, photosphereGlow)
        val rasterMs = (System.nanoTime() - bakedAtNanos) / 1_000_000
        if (cancelled) return
        val texture =
            runCatching { textureFromArgbPixels(pixels, coronaSizePx) }
                .onFailure {
                    Log.w(
                        TAG_STAR_BAKE,
                        "STAR-BAKE: 后台建日冕贴图失败，改由主线程补建 -> ${it.message}",
                    )
                }
                .getOrNull()
        val uploadMs = (System.nanoTime() - bakedAtNanos) / 1_000_000 - rasterMs
        val totalMs = (System.nanoTime() - startedAtNanos) / 1_000_000
        if (texture == null) {
            synchronized(lock) { if (!closed) coronaPixels = pixels }
            return
        }
        val taken = synchronized(lock) {
            if (closed) {
                true
            } else {
                coronaTexture = texture
                false
            }
        }
        if (taken) {
            runCatching { texture.close() }
            return
        }
        Log.i(
            TAG_STAR_BAKE,
            "STAR-BAKE: 日冕贴图 ${coronaSizePx}² 后台就绪 光栅=${rasterMs}ms " +
                "建图=${uploadMs}ms 合计=${totalMs}ms",
        )
    }

    /** 日珥：与圆面同一套流程（1024²，光栅是高斯泼溅，通常比日冕快）。 */
    private fun bakeLimb(startedAtNanos: Long) {
        if (cancelled) return
        val rasterAtNanos = System.nanoTime()
        val pixels = StarLimbStructures.renderArgb(limbSizePx, appearance, includeActiveGlow = true)
        val rasterMs = (System.nanoTime() - rasterAtNanos) / 1_000_000
        if (cancelled) return
        val texture =
            runCatching { textureFromArgbPixels(pixels, limbSizePx) }
                .onFailure {
                    Log.w(
                        TAG_STAR_BAKE,
                        "STAR-BAKE: 后台建日珥贴图失败，改由主线程补建 -> ${it.message}",
                    )
                }
                .getOrNull()
        val uploadMs = (System.nanoTime() - rasterAtNanos) / 1_000_000 - rasterMs
        val totalMs = (System.nanoTime() - startedAtNanos) / 1_000_000
        if (texture == null) {
            synchronized(lock) { if (!closed) limbPixels = pixels }
            return
        }
        val taken = synchronized(lock) {
            if (closed) {
                true
            } else {
                limbTexture = texture
                false
            }
        }
        if (taken) {
            runCatching { texture.close() }
            return
        }
        Log.i(
            TAG_STAR_BAKE,
            "STAR-BAKE: 日珥贴图 ${limbSizePx}² 后台就绪 光栅=${rasterMs}ms " +
                "建图=${uploadMs}ms 合计=${totalMs}ms",
        )
    }
}
