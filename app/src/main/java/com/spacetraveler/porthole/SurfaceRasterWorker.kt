package com.spacetraveler.porthole

import com.spacetraveler.surface.SurfaceViewImage
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 一张画完的曲壳带窗面图（后台线程产出，主线程取走）。
 *
 * @param task 产出它的任务（主线程据此找到窗 id / 贴图槽；**不要**在后台读它的可变字段）
 * @param image 整幅图像与读数（羽化已在后台做完）
 * @param completedNanos 完成时刻（`System.nanoTime()` 口径），写回"上次光栅化时刻"
 */
internal class SurfaceRasterResult(
    val task: SurfaceRenderTask,
    val image: SurfaceViewImage,
    val completedNanos: Long,
)

/**
 * T2 曲壳带 CPU 光栅化的**后台单线程**执行器。
 *
 * ## 为什么必须下沉到工作线程（2026-12-11 真机，不是"优化一下"）
 *
 * 设计早写了这条结论 —— `docs/design/frame-scheduling.md` §11：
 * > 重活是"块内不可中断"（进带一帧 240 ms，`t2Raster` 单次 114 ms）……
 * > 必须**切片 / 下沉工作线程**，并双缓冲。
 *
 * 切片做过了（`SliceJob` 按行判截止），但**切得再细也还是占主线程**：
 * 真机 90 Hz 的一帧只有 11.1 ms，而一张 64 px 窗面在 800 m（近天体、高度频带全开）
 * 要 ~135 ms 的 CPU 数学。按 6 ms/帧摊销，`t2Raster` 仍然每帧吃掉半帧预算，
 * 实测帧体均 5.9 ms（`terrain off` 时只有 3.2 ms）⇒ 帧间隔被顶到 13 ms，锁在 77 fps。
 *
 * 光栅化本身是**纯计算**（`SliceJob` 只依赖冻结的 `viewport` / `painter` / 尺寸，
 * 写自己的 `IntArray`，不碰 ECS、不碰平台对象），所以它是这条链上最适合搬走的一段：
 *
 * | 阶段 | 原实现 | 现在 |
 * | --- | --- | --- |
 * | 光栅化 + 羽化（~135 ms） | 主线程，按 6 ms/帧摊销 | **本类**，整幅一次画完 |
 * | 建贴图（800–919 ms） | `ST-T2-Upload`（2026-11-10 已搬走） | 不变 |
 * | 绑贴图 / 记账（几十微秒） | 主线程 | 不变 |
 *
 * ## 为什么是单线程而不是线程池
 *
 * 同一扇窗同一时刻只该有一个任务在画（`PortholeSpace.surfaceRenderTasks` 按窗 id 去重）。
 * 单线程让"新图先于旧图"的顺序天然成立，也不用为 painter 的复用容器加锁
 * （`TerrainSurfacePainter` 的 scratch 明确写"只被光栅循环在单线程里调用"）。
 *
 * ## 分块只为**可取消**，不是为了摊平
 *
 * 每次 [com.spacetraveler.surface.SurfaceViewRasterizer.SliceJob.renderNextSlice] 只推到
 * [chunkNanos] 截止，块与块之间检查一次 [SurfaceRenderTask.cancelled]：窗休眠 / 换天体 /
 * 换尺寸时主线程置位，本线程最多再算一块就退出，不会把 135 ms 白算完。
 *
 * ## 生命周期
 *
 * 随 `PortholeSpace.dispose()` 调 [shutdown]；线程是 daemon，不会拖住进程退出。
 */
internal class SurfaceRasterWorker(
    threadName: String = "ST-T2-Raster",
    private val chunkNanos: Long = SURFACE_VIEW_FRAME_BUDGET_NANOS,
) {

    /** 单线程执行器；队首任务的画图顺序 = 提交顺序。 */
    private val executor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, threadName).apply { isDaemon = true }
        }

    /** 已画完、等主线程取走的图（后台写、主线程 [drain]）。 */
    private val completed = ConcurrentLinkedQueue<SurfaceRasterResult>()

    /** 本对象是否已销毁：销毁后不再提交、不再往队列里放结果。 */
    @Volatile private var disposed = false

    /** 提交一个任务（主线程调用）。已销毁时直接忽略。 */
    fun submit(task: SurfaceRenderTask) {
        if (disposed) return
        executor.execute { rasterize(task) }
    }

    /**
     * 在后台把一整个任务画完并放进 [completed]。
     *
     * 退化摆位（眼贴窗 / 眼在天体内）的任务 `isComplete` 一开始就是真，
     * 循环一次都不跑，直接 `finish()` 出全透明图 —— 与主线程版本的返回一致。
     */
    private fun rasterize(task: SurfaceRenderTask) {
        val job = task.job
        while (!task.cancelled && !disposed && !job.isComplete) {
            job.renderNextSlice(System.nanoTime() + chunkNanos)
        }
        // 取消 / 销毁：半幅图没有意义，直接丢（调用方已经把任务从在途表里摘掉）
        if (task.cancelled || disposed) return
        completed.add(SurfaceRasterResult(task, job.finish(), System.nanoTime()))
    }

    /**
     * 取走所有已完成的图（主线程调，每帧一次）。
     *
     * 用队列而不是回调：回调会在后台线程上碰 ECS 与贴图槽，
     * 那正是本类的设计要避开的事（后台只算像素，状态变更全在主线程）。
     */
    fun drain(block: (SurfaceRasterResult) -> Unit) {
        while (true) {
            val result = completed.poll() ?: return
            block(result)
        }
    }

    /** 销毁：中断在途任务并清空结果队列（`PortholeSpace.dispose` 调）。 */
    fun shutdown() {
        disposed = true
        completed.clear()
        executor.shutdownNow()
    }
}
