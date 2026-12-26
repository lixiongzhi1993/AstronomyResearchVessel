package com.spacetraveler.universe

import android.graphics.Bitmap
import android.util.Log
import com.spacetraveler.trace.FlightTrace
import com.spacetraveler.trace.TraceChannel
import com.spacetraveler.trace.TraceCounters
import java.util.concurrent.Executors

/**
 * 程序化天图的**后台生成 + 按观察者位置分桶缓存**。
 *
 * ## 为什么需要这一层
 *
 * [createGalaxySkyBitmap] 在 512×256 上要积 3.1 M 次密度（实测成本见它自己的日志，
 * 量级 0.3–2 s）。放在帧循环里会在抵达那一帧卡出一个可见的停顿，
 * 而天图的输入（`galaxyId` + 观察者半径 / 高度）在**跃迁开始时就已知** —— 于是有足够时间先烘好。
 *
 * 所以职责切成两半：
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 本对象 | 后台线程烘位图，按订单键（[GalaxySkyBakeOrder.key]）记住结果（最多 [MAX_READY] 张） |
 * | 组合根 | 每帧轮询 [isReady]，就绪后**在渲染线程**把位图注册成 `TextureResource` |
 *
 * **本对象不碰 `TextureResource`**：它的单次成本是数百毫秒（模拟器 800–919 ms，KB C49/C50），
 * 必须在组合根里"一次一张"地做，不能混进后台烘图循环里；
 * 事务上注册动作由主线程执行，但线程本身**不是**平台要求（KB C50：api-reference 无 `@MainThread`，
 * 实测后台创建可行）。后台线程只产出 CPU 位图。
 *
 * ## 为什么键不是裸星系 id
 *
 * 2026-11-15 起天图要跟着观察者在盘内的位置变（径向 ≥ 0.30 kpc / 纵向 ≥ 0.40 kpc 重烘）。
 * 同一颗星系因此会有**多张**合法天图：键取 `星系id|r<半径桶>|h<高度桶>`（
 * [GalaxySkyBakeOrder] 统一算），方位角不进键 —— 它靠转天球实体免费实现。
 *
 * ## 失败不重试
 *
 * 生成失败（OOM / 参数越界）会记进 [failed]：同一张天图反复失败时，
 * 每帧重试只会刷日志、并把帧率拖下去。
 *
 * **失败后窗外必须改成黑底，不能保留上一颗星系的天**（2026-11-22，缺口 #22 后半）：
 * 上一版这里写"保留当前底图，窗外仍是能看的天空"，那等于让玩家到站后看到**别处**的天空
 * —— 违反「模拟效果最佳」的第一性原理。判据在 `ProceduralSkyFallback`，
 * 组合根用 [hasFailed] 把状态喂进去。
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
            priority = Thread.NORM_PRIORITY - 1
        }
    }

    /** 帧线程只发布压力，所有让步均发生在单个工作线程。 */
    @Volatile var underPressure = false
    private val buffers by lazy { SkyBakeBuffers { underPressure } }
    private val lock = Any()

    /** 已烘好、还没被取走的位图（[takeReady] 取走后由调用方 `recycle()`）。 */
    private val readyBitmaps = HashMap<String, Bitmap>()

    /** [readyBitmaps] 的插入顺序，用于按 LRU 淘汰（ArrayList 很小，线性查找足够）。 */
    private val readyOrder = ArrayList<String>()

    /** 正在烘的订单键（防止同一张天图排两次队）。 */
    private val inFlight = HashSet<String>()
    // 正在计算的任务不中断。未开始的只保留两颗星系各自最新的位置。
    private val waiting = LinkedHashMap<String, GalaxySkyBakeOrder>()
    private var draining = false
    private var generation = 0L

    /** 烘焙失败过的订单键（本次进程内不再重试）。 */
    private val failed = HashSet<String>()

    /**
     * 缓存里最多留几张天图。
     *
     * 2 张 = 2048×1024×4 B = 8 MiB/张，合计约 16 MiB：
     * 够覆盖"刚离开的那一桶 + 正要去的下一桶"这种来回（跟随重烘就是这样一对），
     * 又不至于为了几个可能再也不去的星系常驻几十 MB。
     *
     * 为什么要从"按星系留 2 张"调成"按桶留 2 张"：跟随重烘发生得比换星系频繁，
     * 留 2 张刚好是"当前桶 + 下一桶"；再多就是在等一张已经飞过的旧位置图。
     */
    private const val MAX_READY = 2

    /**
     * 出图包络的宽（等距柱面）。
     *
     * 2026-11-15 模拟器实测：新积分器 256×128 包络 + 192 步 = **91.8 s**；
     * 128×64 包络 + 64 步 ≈ 1/16 成本。包络只决定"带的位置与亮度的分辨率"，
     * 细节由 `GalaxySkyTexture` 的分形层补，所以降到 128×64 观感损失很小。
     */
    private const val SKY_BAKE_ENVELOPE_WIDTH_PX = 128

    /** 出图包络的高（与 [SKY_BAKE_ENVELOPE_WIDTH_PX] 成 2:1）。 */
    private const val SKY_BAKE_ENVELOPE_HEIGHT_PX = 64

    /**
     * 请求烘焙一张天图（幂等）。
     *
     * 已经烘好、正在烘、或烘失败过的订单键直接返回 —— 调用方可以每帧调，
     * 代价只是几次集合查表。
     *
     * @param order 烘焙订单（键 + 星系 id + 观察者参数）
     */
    fun request(order: GalaxySkyBakeOrder) {
        synchronized(lock) {
            if (readyBitmaps.containsKey(order.key) ||
                inFlight.contains(order.key) ||
                failed.contains(order.key)
            ) {
                return
            }
            waiting.remove(order.galaxyId)?.let { inFlight.remove(it.key) }
            waiting[order.galaxyId] = order
            inFlight += order.key
            if (waiting.size > MAX_READY) waiting.remove(waiting.keys.first())?.let { inFlight.remove(it.key) }
            if (draining) return
            draining = true
        }
        bakeExecutor.execute {
            while (true) {
                val epoch: Long
                val next = synchronized(lock) {
                    val id = waiting.keys.firstOrNull()
                    if (id == null) {
                        draining = false
                        return@execute
                    }
                    epoch = generation
                    checkNotNull(waiting.remove(id))
                }
                bake(next, epoch)
            }
        }
    }

    private fun bake(order: GalaxySkyBakeOrder, epoch: Long) {
        val bitmap =
            runCatching {
                // 星点权重表独立于缓存底图，即使命中仍需准备。
                if (order.galaxyId != HomeGalaxy.ID) SkyStarPlacement.fieldOf(order.galaxyId)
                val started = System.nanoTime()
                val pixels = SkyDetailCache.render(
                    order, SKY_BAKE_ENVELOPE_WIDTH_PX, SKY_BAKE_ENVELOPE_HEIGHT_PX, buffers,
                    report = { Log.i(TAG, it) },
                ) { key, bake ->
                    com.spacetraveler.surface.adapter.SkinLibrary.pixels(
                        key, order.galaxyId, SkyDetailCache.COUNT, { true }, bake,
                    )
                }
                val w = GALAXY_SKY_TEXTURE_WIDTH_PX
                val h = GALAXY_SKY_TEXTURE_HEIGHT_PX
                val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                result.setPixels(pixels, 0, w, 0, 0, w, h)
                Log.i(TAG, "GALAXY-SKY: 底图完成 ${w}x$h key=${order.key} elapsedMs=${(System.nanoTime() - started) / 1_000_000}")
                result
            }
                .onFailure { error ->
                    Log.w(TAG, "GALAXY-SKY: 生成失败 星系=${order.galaxyId} 键=${order.key} -> ${error.message}")
                }
                .getOrNull()
        synchronized(lock) {
            if (epoch != generation || order.key in failed) {
                bitmap?.recycle()
                return
            }
            inFlight -= order.key
            if (bitmap == null) {
                failed += order.key
                return
            }
            readyBitmaps[order.key] = bitmap
            readyOrder += order.key
            while (readyOrder.size > MAX_READY) {
                val oldest = readyOrder.removeAt(0)
                val evicted = readyBitmaps.remove(oldest)
                if (evicted != null && !evicted.isRecycled) evicted.recycle()
                Log.i(TAG, "GALAXY-SKY: 缓存淘汰 键=$oldest（只留最近 $MAX_READY 张）")
            }
            Log.i(
                TAG,
                "GALAXY-SKY: 天图已烘好，等待组合根注册 星系=${order.galaxyId} 键=${order.key}" +
                    " 尺寸=${bitmap.width}x${bitmap.height} 缓存=${readyBitmaps.size}/$MAX_READY" +
                    " 观察者R=${"%.2f".format(order.parameters.observerRadiusKpc)}kpc" +
                    " h=${"%.2f".format(order.parameters.observerHeightKpc)}kpc",
            )
            // TRACE-PROBE(P16) 程序化天图烘好：记录"这一趟为哪些星系出过天图"。
            // 后台线程调用；FlightTrace 的计数与出口都是线程安全的。
            FlightTrace.event(TraceChannel.GALAXY, TraceCounters.GALAXY_SKY_READY) {
                "天图烘好 星系=${order.galaxyId} 尺寸=${bitmap.width}x${bitmap.height}" +
                    " 观察者R=${"%.2f".format(order.parameters.observerRadiusKpc)}kpc" +
                    " h=${"%.2f".format(order.parameters.observerHeightKpc)}kpc"
            }
        }
    }

    /**
     * 按星系 id 请求**抵达位置**那一张（观察者取配方默认位置）。
     *
     * 给"只知道要去哪个星系"的调用方（预烘、调试指令）用；跟随重烘请走
     * [request] 的订单重载，否则参数与键会错配。
     *
     * @param galaxyId 星系稳定 id
     */
    fun request(galaxyId: String) = request(GalaxySkyBakeOrder.entry(galaxyId))

    /**
     * 该订单的天图是否已烘好、可以取走。
     *
     * @param key 订单键（[GalaxySkyBakeOrder.key]）
     */
    fun isReady(key: String): Boolean = synchronized(lock) { readyBitmaps.containsKey(key) }

    fun isOutstanding(key: String): Boolean = synchronized(lock) { key in inFlight || key in readyBitmaps }

    /**
     * 该订单是否**已经被判定烘不出来**（本次进程内不再重试）。
     *
     * 给组合根判"要不要改黑底"用：失败之后保留当前底图会显示上一颗星系的天。
     *
     * @param key 订单键
     */
    fun hasFailed(key: String): Boolean = synchronized(lock) { failed.contains(key) }

    /**
     * **调试后门**：把某张天图当场判成烘不出来（`sky fail` 指令用）。
     *
     * 失败支路（改黑底）本来就只在生成失败时走到，而生成失败要 OOM / 参数越界才发生，
     * 模拟器上无法用普通操作触发。这里只改失败账本，不碰烘焙线程与产品路径：
     * 之后 `hasFailed` 返回 `true`，组合根据此改黑底 —— 验的就是产品那条判据。
     *
     * @param key 订单键
     */
    fun markFailedForDebug(key: String) {
        synchronized(lock) {
            inFlight -= key
            waiting.entries.removeAll { it.value.key == key }
            readyOrder.remove(key)
            readyBitmaps.remove(key)?.let { if (!it.isRecycled) it.recycle() }
            failed += key
        }
        Log.w(TAG, "GALAXY-SKY: 调试注入——天图判为烘不出来 键=$key")
    }

    /**
     * 取走该订单的天图（取出即从缓存删除，调用方**必须**负责回收）。
     *
     * 为什么是"取走"而不是"借用"：位图上传 GPU 之后就没用了
     * （见 `GalaxySkyTexture`：`TextureResource.create` 完成后就 `recycle()`），
     * 留在缓存里只会白占 CPU 堆，而且同一张图被重复注册会多占一份 GPU 池（KB C30）。
     *
     * @param key 订单键
     * @return 位图；还没烘好时为 `null`
     */
    fun takeReady(key: String): Bitmap? =
        synchronized(lock) {
            readyOrder.remove(key)
            readyBitmaps.remove(key)
        }

    /**
     * 看一眼已烘好的天图，**不转移所有权**（只给调试导出 PNG 用）。
     *
     * 为什么不能用 [takeReady] 代替：取走之后缓存里就没了，下一次真实换天要重烘一遍
     * （模拟器实测 9.3 s）。导出只是看一眼，不该有这种副作用。
     *
     * @param key 订单键
     * @return 位图；还没烘好时为 `null`。调用方**不得** `recycle()` 它
     */
    fun peek(key: String): Bitmap? = synchronized(lock) { readyBitmaps[key] }

    /**
     * 清空缓存并回收位图（拆舞台 / 测试用）。
     *
     * 在途结果完成后须通过代际检查，失效位图立即回收。
     */
    fun clear() {
        synchronized(lock) {
            readyBitmaps.values.forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            readyBitmaps.clear()
            readyOrder.clear()
            generation++
            waiting.clear()
            inFlight.clear()
            failed.clear()
        }
    }

    /** 程序化天图的日志标签（与全局 TAG 一致）。 */
    private const val TAG = "SpaceTraveler"
}
