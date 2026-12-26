package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.SurfaceIdentity
import com.spacetraveler.planet.SurfaceStyle
import com.spacetraveler.platform.RenderReserve
import com.spacetraveler.surface.AppearanceCap
import com.spacetraveler.surface.SavedAppearance
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONObject

/** One worker per active world. Never decode a 4K map in the frame callback. */
class AppearanceAssets(private val context: Context) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = mutableSetOf<String>()
    private val ready = mutableMapOf<String, TextureResource>()
    private val failed = mutableSetOf<String>()
    private var standby: String? = null
    private val trim = RenderReserve.onTrim(::releaseStandby)
    @Volatile private var indexed = false
    internal val catalogReady: Boolean get() = indexed && !closed
    @Volatile private var closed = false
    private val root = File(context.filesDir, "planet-v1")
    // Resolve once per world, before the first texture job. Only numeric folder names are used.
    @Volatile private var packs = emptyMap<Long, AppearancePack>()
    init {
        worker.execute {
            packs = root.listFiles().orEmpty().mapNotNull { folder ->
                val id = folder.name.toLongOrNull() ?: return@mapNotNull null
                if (id.toString() != folder.name) return@mapNotNull null
                runCatching {
                    val pack = readAppearancePack(folder)
                    Log.i("ST-Appearance", "body=$id seed=${pack.planet.seed} ring=${pack.ring?.optString("seed")}")
                    id to pack
                }.onFailure { Log.w("ST-Appearance", "Invalid v1 cache $id", it) }.getOrNull()
            }.toMap()
            indexed = true
        }
    }

    /** 先查玩家原有 v1 包。只允许 v2 包补充程序天体，不能覆盖太阳系专属影像。 */
    fun savedKey(body: BodyScale): Long? {
        val legacy = packs[body.seed]?.planet
        if (legacy != null && legacy.bodyId == null && legacy.matches(body)) return body.seed
        val generated = packs[body.appearanceSeed]?.planet ?: return null
        return body.appearanceSeed.takeIf { generated.bodyId != null && generated.matches(body) }
    }

    internal fun globalFile(body: BodyScale): String? {
        savedKey(body)?.let { return "$it/global.jpg" }
        if (body.surface?.origin == com.spacetraveler.planet.SurfaceOrigin.INFERRED) return null
        return if (body.seed in AppearanceCap.globalSeeds) "${body.seed}-global.jpg" else null
    }

    /** 单个未使用的全球图。工作线程忙时让实际可见天体先走，不排预取队列。 */
    @Synchronized
    internal fun prefetch(body: BodyScale): Boolean {
        if (closed || !RenderReserve.enabled) return true
        if (!indexed || pending.isNotEmpty()) return false
        val file = globalFile(body) ?: return true
        if (ready[file]?.valid == true || file in failed) return true
        releaseStandby()
        standby = file
        enqueue(file)
        Log.i("SpaceTraveler", "ST-Appearance: 预取 $file")
        return true
    }

    @Synchronized
    private fun releaseStandby() {
        val file = standby ?: return
        // 上传中的图在完成时再检查压力状态。已被 get 领取的图不能淘汰。
        if (file in pending) return
        standby = null
        ready.remove(file)?.let { texture -> worker.execute { release(texture) } }
    }

    /** 只检查后台解码是否在途，不领取或触发纹理上传。 */
    @Synchronized
    internal fun preparing(file: String): Boolean = file in pending

    @Synchronized
    fun get(file: String): TextureResource? {
        if (closed || file in failed) return null
        if (standby == file) {
            standby = null
            Log.i("SpaceTraveler", "ST-Appearance: 领取 $file ready=${ready[file]?.valid == true}")
        }
        ready[file]?.let { if (it.valid) return it else ready.remove(file) }
        enqueue(file)
        return null
    }

    private fun enqueue(file: String) {
        if (pending.add(file)) worker.execute {
            if (closed) return@execute
            val start = System.nanoTime()
            runCatching {
                val stream = if ('/' in file) File(root, file).inputStream() else context.assets.open("planet-v1/$file")
                val bitmap = stream.use { requireNotNull(BitmapFactory.decodeStream(it)) }
                try {
                    val flipped = flipRowsForBottomUpSampler(bitmap)
                    try {
                        if (file == "918292-global.jpg" || file == "721619-global.jpg") {
                            repairLongitudeEdges(flipped)
                        }
                        com.spacetraveler.platform.ResourceSubmissions.register("Jpeg") { TextureResource.create(flipped) }
                    } finally { flipped.recycle() }
                } finally { bitmap.recycle() }
            }.onSuccess { tex ->
                // Discs are rebuilt when crossing the cap boundary. Retain shared textures
                // until this world closes, even while no ModelEntity references them.
                runCatching { tex.toGlobal() }.onFailure { Log.w("ST-Appearance", "retain $file", it) }
                val discard = synchronized(this) {
                    pending.remove(file)
                    val drop = closed || (standby == file && !RenderReserve.enabled)
                    if (drop) {
                        if (standby == file) standby = null
                    } else ready[file] = tex
                    drop
                }
                // TextureResource.close 可等待渲染线程。不要持锁等待，也不能中断它。
                if (discard) release(tex)
                else Log.i("ST-Appearance", "ready $file decode+uploadMs=${(System.nanoTime()-start)/1_000_000}")
            }.onFailure {
                synchronized(this) {
                    pending.remove(file)
                    // 预取失败可在真正需要时再试一次。损坏的资源不能每帧重试。
                    if (standby == file) standby = null else if (!closed) failed.add(file)
                }
                Log.e("ST-Appearance", "fallback $file", it)
            }
        }
    }

    private val rings = mutableMapOf<String, RingAsset>()
    fun ring(name: String, body: BodyScale): RingAsset? {
        val pack = packs[body.seed]?.takeIf { it.planet.bodyId == null && it.planet.matches(body) }
        if (pack != null && pack.ring == null) return null
        val key = if (pack != null) "${body.seed}/ring" else bundledRingKey(name) ?: return null
        val texture = get("$key.png") ?: return null
        rings[key]?.takeIf { it.texture === texture }?.let { return it }
        return runCatching {
            val ring = readRingGeometry(context, pack, key)
            RingAsset(texture, ring.seed.toString(), ring.u, ring.v, ring.inner, ring.outer)
                .also { rings[key] = it }
        }.onFailure { Log.w("ST-Appearance", "Invalid ring $key", it) }.getOrNull()
    }

    private fun release(texture: TextureResource) {
        runCatching { texture.close() }.onFailure { Log.w("ST-Appearance", "release", it) }
    }

    override fun close() {
        val retired = synchronized(this) {
            if (closed) return
            closed = true
            standby = null
            // 已排队的任务自行跳过，正在上传的任务完成后自行释放，避免打断 SDK 的 runBlocking。
            worker.shutdown()
            pending.clear()
            rings.clear()
            ready.values.toList().also { ready.clear() }
        }
        retired.forEach(::release)
    }
}

data class RingAsset(val texture: TextureResource, val seed: String, val u: DoubleVec3,
    val v: DoubleVec3, val inner: Double, val outer: Double)

/** 舷窗与天体收藏共用 v1 目录和版本校验，调用方再核对实际半径。 */
internal fun bundledRingKey(name: String): String? = when (name) {
    "土星" -> "saturn"
    "木星" -> "jupiter"
    "天王星" -> "uranus"
    "海王星" -> "neptune"
    else -> null
}

internal data class RingGeometry(
    val seed: Long, val u: DoubleVec3, val v: DoubleVec3, val inner: Double, val outer: Double,
)

/** 舷窗和收藏保持同一坐标变换及半径校验。 */
internal fun readRingGeometry(context: Context, pack: AppearancePack?, key: String): RingGeometry {
    val data = pack?.ring ?: JSONObject(context.assets.open("planet-v1/$key.json").bufferedReader().use { it.readText() })
    fun axis(k: String) = data.getJSONArray(k).let { DoubleVec3(it.getDouble(2), it.getDouble(1), it.getDouble(0)) }
    val u = axis("u")
    val v = axis("v")
    val inner = data.getDouble("inner")
    val outer = data.getDouble("outer")
    require(inner > 1 && outer > inner && outer.isFinite())
    require(kotlin.math.abs(u.length() - 1) < 1e-6 && kotlin.math.abs(v.length() - 1) < 1e-6 &&
        kotlin.math.abs(u.dot(v)) < 1e-6)
    return RingGeometry(data.getString("seed").toLong(), u, v, inner, outer)
}

internal data class AppearancePack(val planet: SavedAppearance, val ring: JSONObject?)

internal fun readAppearancePack(folder: File): AppearancePack {
    val data = JSONObject(File(folder, "manifest.json").readText())
    val seed = data.getString("seed").toLong()
    val volume = data.getDouble("volume_m3")
    val planet = when (data.getInt("version")) {
        1 -> SavedAppearance(seed, volume)
        2 -> {
            val id = data.getString("bodyId")
            require(folder.name == seed.toString() && seed == SurfaceIdentity.seedOf(id))
            require(!data.has("ring"))
            // 只读图头，拒绝把星图预览或缩略图当作高清纹理绑定。
            for ((file, height) in listOf("global.jpg" to 2048, "cap.jpg" to 4096)) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(File(folder, file).path, bounds)
                require(bounds.outWidth == 4096 && bounds.outHeight == height)
            }
            SavedAppearance(seed, volume, id, SurfaceStyle.valueOf(data.getString("style")))
        }
        else -> error("未知行星贴图版本")
    }
    val ring = data.optJSONObject("ring")
    require(File(folder, "global.jpg").isFile && File(folder, "cap.jpg").isFile)
    require(ring == null || File(folder, "ring.png").isFile)
    return AppearancePack(planet, ring)
}

// 全球图经度首尾有源图暗边。只读写两侧各两列，避开整张 4K 图的额外拷贝。
private fun repairLongitudeEdges(bitmap: android.graphics.Bitmap) {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 6) return
    val west = IntArray(h)
    val east = IntArray(h)
    bitmap.getPixels(west, 0, 1, 2, 0, 1, h)
    bitmap.getPixels(east, 0, 1, w - 3, 0, 1, h)
    val middle = IntArray(h) { averageRgb(west[it], east[it]) }
    for (y in 0 until h) {
        west[y] = averageRgb(west[y], middle[y])
        east[y] = averageRgb(east[y], middle[y])
    }
    bitmap.setPixels(middle, 0, 1, 0, 0, 1, h)
    bitmap.setPixels(west, 0, 1, 1, 0, 1, h)
    bitmap.setPixels(east, 0, 1, w - 2, 0, 1, h)
    bitmap.setPixels(middle, 0, 1, w - 1, 0, 1, h)
}

internal fun averageRgb(a: Int, b: Int): Int =
    (a and b) + (((a xor b) and 0x00fefefe) ushr 1)
