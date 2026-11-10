package com.spacetraveler.universe

import android.graphics.Bitmap
import android.util.Log
import java.util.concurrent.Executors

/**
 * 程序化天图的**后台生成 + 按星系缓存**。
 *
 * ## 为什么需要这一层
 *
 * [createGalaxySkyBitmap] 在 512×256 上要积 3.1 M 次密度（实测成本见它自己的日志，
 * 量级 0.3–2 s）。放在帧循环里会在抵达那一帧卡出一个可见的停顿，
 * 而天图的输入（`galaxyId`）在**跃迁开始时就已知** —— 于是有足够时间先烘好。
 *
 * 所以职责切成两半：
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 本对象 | 后台线程烘位图，按 `galaxyId` 记住结果（最多 [MAX_READY] 张） |
 * | 组合根 | 每帧轮询 [isReady]，就绪后**在渲染线程**把位图注册成 `TextureResource` |
 *
 * **本对象不碰 `TextureResource`**：那一步必须在渲染线程（见 `VoidSkyBackdrop` 的注释），
 * 后台线程只能产出 CPU 位图。
 *
 * ## 失败不重试
 *
 * 生成失败（OOM / 参数越界）会记进 [failed]：同一张天图反复失败时，
 * 每帧重试只会刷日志、并把帧率拖下去。失败后组合根保留当前底图（通常是照片档那张），
 * 窗外仍是"能看的天空"，不会是黑的。
 */
object GalaxySkyTextureCache {

    /**
     * 后台烘焙线程：**单线程**。
     *
     * 一次生成已经是秒级 CPU 密集型，多线程并发只会互相抢核、让所有窗都更晚拿到图；
     * 玩家同一时刻也只会走进一个星系。
     */
    private val bakeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "galaxy-sky-bake").apply {
            // 守护线程：进程退出时不要为了一次烘焙挂住
            isDaemon = true
        }
    }

    /** 保护下面四份状态；生成线程与帧循环会同时碰它们。 */
    private val lock = Any()

    /** 已烘好、还没被取走的位图（[takeReady] 取走后由调用方 `recycle()`）。 */
    private val readyBitmaps = HashMap<String, Bitmap>()

    /** [readyBitmaps] 的插入顺序，用于按 LRU 淘汰（ArrayList 很小，线性查找足够）。 */
    private val readyOrder = ArrayList<String>()

    /** 正在烘的星系 id（防止同一张天图排两次队）。 */
    private val inFlight = HashSet<String>()

    /** 烘焙失败过的星系 id（本次进程内不再重试）。 */
    private val failed = HashSet<String>()

    /**
     * 缓存里最多留几张天图。
     *
     * 2 张 = 512×256×4 B ≈ 0.5 MB/张，合计约 1 MB CPU 堆：
     * 够覆盖"刚离开的星系 + 即将进入的星系"这种来回，
     * 又不至于为了几个可能再也不去的星系常驻几十 MB。
     */
    private const val MAX_READY = 2

    /**
     * 请求烘焙某个星系的天图（幂等）。
     *
     * 已经烘好、正在烘、或烘失败过的星系直接返回 —— 调用方可以每帧调，
     * 代价只是几次集合查表。
     *
     * @param galaxyId 星系稳定 id（`WarpTarget.id`，同时是参数种子）
     */
    fun request(galaxyId: String) {
        synchronized(lock) {
            if (readyBitmaps.containsKey(galaxyId) ||
                inFlight.contains(galaxyId) ||
                failed.contains(galaxyId)
            ) {
                return
            }
            inFlight += galaxyId
        }
        bakeExecutor.execute {
            val bitmap =
                runCatching {
                        createGalaxySkyBitmap(
                            model = GalaxySkyModel(GalaxySkyParametersDerivation.of(galaxyId)),
                        )
                    }
                    .onFailure { error ->
                        Log.w(TAG, "GALAXY-SKY: 生成失败 星系=$galaxyId -> ${error.message}")
                    }
                    .getOrNull()
            synchronized(lock) {
                inFlight -= galaxyId
                if (bitmap == null) {
                    failed += galaxyId
                    return@execute
                }
                readyBitmaps[galaxyId] = bitmap
                readyOrder += galaxyId
                while (readyOrder.size > MAX_READY) {
                    val oldest = readyOrder.removeAt(0)
                    val evicted = readyBitmaps.remove(oldest)
                    if (evicted != null && !evicted.isRecycled) evicted.recycle()
                    Log.i(TAG, "GALAXY-SKY: 缓存淘汰 星系=$oldest（只留最近 $MAX_READY 张）")
                }
                Log.i(
                    TAG,
                    "GALAXY-SKY: 天图已烘好，等待组合根注册 星系=$galaxyId" +
                        " 尺寸=${bitmap.width}x${bitmap.height} 缓存=${readyBitmaps.size}/$MAX_READY",
                )
            }
        }
    }

    /**
     * 该星系的天图是否已烘好、可以取走。
     *
     * @param galaxyId 星系稳定 id
     */
    fun isReady(galaxyId: String): Boolean = synchronized(lock) { readyBitmaps.containsKey(galaxyId) }

    /**
     * 取走该星系的天图（取出即从缓存删除，调用方**必须**负责回收）。
     *
     * 为什么是"取走"而不是"借用"：位图上传 GPU 之后就没用了
     * （见 `GalaxySkyTexture`：`TextureResource.create` 完成后就 `recycle()`），
     * 留在缓存里只会白占 CPU 堆，而且同一张图被重复注册会多占一份 GPU 池（KB C30）。
     *
     * @param galaxyId 星系稳定 id
     * @return 位图；还没烘好时为 `null`
     */
    fun takeReady(galaxyId: String): Bitmap? =
        synchronized(lock) {
            readyOrder.remove(galaxyId)
            readyBitmaps.remove(galaxyId)
        }

    /**
     * 清空缓存并回收位图（拆舞台 / 测试用）。
     *
     * 正在烘的那一张不打断：它烘完后会落进空缓存，下一次 [clear] 再回收。
     */
    fun clear() {
        synchronized(lock) {
            readyBitmaps.values.forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            readyBitmaps.clear()
            readyOrder.clear()
            inFlight.clear()
            failed.clear()
        }
    }

    /** 程序化天图的日志标签（与全局 TAG 一致）。 */
    private const val TAG = "SpaceTraveler"
}
