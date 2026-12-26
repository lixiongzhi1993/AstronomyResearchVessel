package com.spacetraveler.surface.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.BodySkinAtlas
import com.spacetraveler.surface.BodySkinAtlasBake
import com.spacetraveler.surface.BodySkinEquirect
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.CubeSphereAtlas

/**
 * [BodySkinAtlas] → 平台贴图，并**按天体缓存**。
 *
 * ## 为什么必须缓存
 *
 * `TextureResource.create(Bitmap)` 在模拟器上单次 **800–919 ms**（KB C50），
 * 而 S 壳与 T1 代理都要用同一张图集。不缓存就会为一个天体上传两次，
 * 进/出 T1 带各一次。
 *
 * ## 为什么升到 `global`
 *
 * 与 `PlanetProxyMeshCache` 同一个坑（BUG-0112）：贴图只被材质间接引用时，
 * 平台可能在实体被摘除后把资源关掉；再进 T1 带就是"贴图已关闭"。
 * `toGlobal()` 把生命周期钉到进程级，代价是这些图集**永不回收** ——
 * 因此缓存只保留最近 [MAX_CACHED_BODIES] 颗，且淘汰时**不 close**
 * （可能仍被某个正在淡出的代理引用；关掉会让画面闪黑）。
 *
 * ## 图集按完整身份隔离，避免同名哈希碰撞时串图
 *
 * CPU 和 GPU 均按完整配方、投影和尺寸隔离。版本号仍按天体通知显示层重新领取。
 */
object BodySkinAtlasTextures {
    const val MAX_CACHED_BODIES = 4

    private class Slot(val texture: TextureResource, val target: String, var touched: Long) {
        var claimed = false
        fun discardUnused() {
            // 从未交给材质的预测纹理可安全撤销。已被领取的句柄仍遵循原舞台所有权。
            if (!claimed) worker.execute { runCatching { texture.close() } }
        }
    }
    private class Slots : LinkedHashMap<String, Slot>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Slot>?): Boolean {
            if (size <= MAX_CACHED_BODIES) return false
            eldest?.value?.discardUnused()
            return true
        }

        fun trim() {
            entries.removeAll { (_, slot) ->
                if (!slot.claimed) slot.discardUnused()
                !slot.claimed
            }
        }
    }

    private val cache = Slots()
    private val equirectCache = Slots()
    // 不在帧回调上读盘或等待 SDK。单工作线程按优先级领取任务，抢先处理实际可见的请求。
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { work ->
        Thread(work, "ST-BodySkin").apply { isDaemon = true }
    }
    private val jobs = LinkedHashMap<String, Job>()
    private val failed = HashSet<String>()
    private val cubeVersions = HashMap<String, Int>()
    private val equirectVersions = HashMap<String, Int>()
    private var draining = false
    @Volatile private var destination: String? = null
    private class Job(val target: String, @Volatile var demand: Boolean, val build: (Job) -> TextureResource) {
        var background = false
    }

    private fun restorePriority(job: Job) {
        if (!job.background) return
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT) }
        job.background = false
    }

    private class Obsolete : RuntimeException()

    private fun visible(slots: Slots, skinKey: String, versions: Map<String, Int>): Int = synchronized(jobs) {
        val version = versions[skinKey] ?: return 0
        val now = System.nanoTime()
        for ((key, slot) in slots) {
            if (slot.target == skinKey && (slot.touched == 0L || now - slot.touched >= 30_000_000_000L)) {
                slot.touched = now
                worker.execute { SkinLibrary.touch(key) }
            }
        }
        version
    }

    fun versionOf(skinKey: String) = visible(cache, skinKey, cubeVersions)
    fun equirectVersionOf(skinKey: String) = visible(equirectCache, skinKey, equirectVersions)

    internal fun select(target: String?) { destination = target }

    /** 只在目标和投影路径已经由调用方确认后投递。 */
    internal fun anticipate(field: TerrainHeightField, body: BodyScale, cube: Boolean) {
        if (destination != body.skinKey || !com.spacetraveler.platform.RenderReserve.enabled) return
        // 飞行中先进入圆面。先生成较小的等距投影，避免首次完整立方烘焙挡住圆面。
        cachedEquirectOf(field, body, speculative = true)
        if (cube) cachedTextureOf(field, body, speculative = true)
    }

    internal fun pending(skinKey: String): Boolean = synchronized(jobs) {
        jobs.values.any { it.target == skinKey }
    }

    private fun checkpoint(job: Job) {
        if (!job.demand) {
            if (destination != job.target || !com.spacetraveler.platform.RenderReserve.enabled ||
                synchronized(jobs) { jobs.values.any { it.demand && it !== job } }
            ) throw Obsolete()
        }
        if (job.demand) restorePriority(job)
        if (com.spacetraveler.platform.ResourceSubmissions.busy()) Thread.sleep(if (job.demand) 1L else 12L)
    }

    private fun request(
        key: String, body: BodyScale, cube: Boolean, speculative: Boolean, build: (Job) -> TextureResource,
    ): TextureResource? = synchronized(jobs) {
        val slots = if (cube) cache else equirectCache
        slots[key]?.let {
            if (it.texture.valid) {
                if (!speculative) it.claimed = true
                val now = System.nanoTime()
                if (!speculative && (it.touched == 0L || now - it.touched > 30_000_000_000L)) {
                    it.touched = now
                    worker.execute { SkinLibrary.touch(key) }
                }
                return it.texture
            }
            slots.remove(key)
        }
        if (key in failed) return null
        val existing = jobs[key]
        if (existing != null) {
            if (!speculative) existing.demand = true
            return null
        }
        jobs[key] = Job(body.skinKey, !speculative, build)
        if (!draining) {
            draining = true
            worker.execute { drain() }
        }
        null
    }

    private fun drain() {
        while (true) {
            val (key, job) = synchronized(jobs) {
                val next = jobs.entries.firstOrNull { it.value.demand } ?: jobs.entries.firstOrNull()
                if (next == null) {
                    draining = false
                    return
                }
                next.key to next.value
            }
            val result = runCatching {
                checkpoint(job)
                // 仅预测烘焙使用较低的系统调度优先级，真正被领取时恢复。
                if (!job.demand) {
                    runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
                    job.background = true
                }
                try {
                    job.build(job)
                } finally {
                    restorePriority(job)
                }
            }
            synchronized(jobs) {
                // 可见请求可能刚好在取消检查之后到达，不能把它一起丢掉。
                if (!(job.demand && result.exceptionOrNull() is Obsolete)) {
                    jobs.remove(key)
                    val cube = key.startsWith("cube:")
                    val versions = if (cube) cubeVersions else equirectVersions
                    result.onSuccess {
                        (if (cube) cache else equirectCache)[key] = Slot(it, job.target, if (job.demand) System.nanoTime() else 0L)
                        versions[job.target] = (versions[job.target] ?: 0) + 1
                    }.onFailure {
                        if (it !is Obsolete) {
                            if (job.demand) failed.add(key)
                            Log.w(TAG, "SKIN-ATLAS: 后台生产失败 ${job.target}", it)
                        }
                    }
                }
            }
        }
    }

    fun cachedTextureOf(
        field: TerrainHeightField,
        body: BodyScale,
        faceSize: Int = BodySkinAtlasBake.DEFAULT_FACE_SIZE,
        speculative: Boolean = false,
    ): TextureResource? {
        val key = "cube:$faceSize:" + skinRecipe(field, body)
        val system = SkinLibrary.system
        return request(key, body, true, speculative) { job ->
            val started = System.nanoTime()
            val count = CubeSphereAtlas.atlasWidth(faceSize) * CubeSphereAtlas.atlasHeight(faceSize)
            val pixels = SkinLibrary.pixels(key, system, count, { job.demand }) {
                BodySkinAtlasBake.bake(field, body, faceSize) { checkpoint(job) }.pixels
            }
            checkpoint(job)
            val built = System.nanoTime()
            val atlas = BodySkinAtlas(faceSize, pixels)
            upload(atlas).also {
                Log.i(TAG, "SKIN-ATLAS: ${atlas.describe()} 种子=${body.seed} 准备=${(built-started)/1e6}ms 上传=${(System.nanoTime()-built)/1e6}ms")
            }
        }
    }

    fun cachedEquirectOf(
        field: TerrainHeightField,
        body: BodyScale,
        width: Int = BodySkinAtlasBake.DEFAULT_EQUIRECT_WIDTH,
        height: Int = BodySkinAtlasBake.DEFAULT_EQUIRECT_HEIGHT,
        speculative: Boolean = false,
    ): TextureResource? {
        val key = "eq:${width}x$height:" + skinRecipe(field, body)
        val system = SkinLibrary.system
        return request(key, body, false, speculative) { job ->
            val started = System.nanoTime()
            val pixels = SkinLibrary.pixels(key, system, width * height, { job.demand }) {
                BodySkinAtlasBake.bakeEquirect(field, body, width, height) { checkpoint(job) }.pixels
            }
            checkpoint(job)
            val built = System.nanoTime()
            val skin = BodySkinEquirect(width, height, pixels)
            uploadEquirect(skin).also {
                Log.i(TAG, "SKIN-EQ: ${skin.describe()} 种子=${body.seed} 准备=${(built-started)/1e6}ms 上传=${(System.nanoTime()-built)/1e6}ms")
            }
        }
    }

    internal fun trim() = synchronized(jobs) {
        cache.trim()
        equirectCache.trim()
    }

    fun forget() = synchronized(jobs) {
        trim()
        cache.clear()
        equirectCache.clear()
        failed.clear()
    }

    fun describe(): String = synchronized(jobs) {
        "图集缓存=${cache.size}/$MAX_CACHED_BODIES 圆面皮肤=${equirectCache.size}/$MAX_CACHED_BODIES 烘焙中=${jobs.size}"
    }

    /**
     * 等距圆柱皮肤的位图上传（P1b）。
     *
     * 与 [upload] 的唯一差别是**行序翻转**：平台 image 采样是 bottom-up，
     * 而等距圆柱皮肤是"行 0 = 北极"，不翻会把南北半球镜像（纬度符号反了）。
     */
    private fun uploadEquirect(skin: BodySkinEquirect): TextureResource {
        val rowPixels = IntArray(skin.width)
        val flipped = IntArray(skin.width * skin.height)
        for (row in 0 until skin.height) {
            val sourceRow = skin.height - 1 - row
            System.arraycopy(skin.pixels, sourceRow * skin.width, rowPixels, 0, skin.width)
            System.arraycopy(rowPixels, 0, flipped, row * skin.width, skin.width)
        }
        val bitmap = Bitmap.createBitmap(skin.width, skin.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(flipped, 0, skin.width, 0, 0, skin.width, skin.height)
        val created =
            try {
                com.spacetraveler.platform.ResourceSubmissions.register("Planet") { TextureResource.create(bitmap) }
            } finally {
                bitmap.recycle()
            }
        runCatching { created.toGlobal() }
        return created
    }

    private fun upload(atlas: BodySkinAtlas): TextureResource {
        val bitmap = Bitmap.createBitmap(atlas.width, atlas.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(atlas.pixels, 0, atlas.width, 0, 0, atlas.width, atlas.height)
        val created =
            try {
                com.spacetraveler.platform.ResourceSubmissions.register("Planet") { TextureResource.create(bitmap) }
            } finally {
                bitmap.recycle()
            }
        // 钉到进程级：与网格代理同一条纪律（BUG-0112）
        runCatching { created.toGlobal() }
        return created
    }

    private const val TAG = "SpaceTraveler"
}
