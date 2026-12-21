package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.SavedAppearance
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONObject

/** One worker per active world. Never decode a 4K map in the frame callback. */
class AppearanceAssets(private val context: Context) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = mutableSetOf<String>()
    private val ready = mutableMapOf<String, TextureResource>()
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
                    Log.i("ST-Appearance", "v1 body=$id seed=${pack.planet.seed} ring=${pack.ring?.optString("seed")}")
                    id to pack
                }.onFailure { Log.w("ST-Appearance", "Invalid v1 cache $id", it) }.getOrNull()
            }.toMap()
        }
    }

    fun saved(body: BodyScale): SavedAppearance? =
        packs[body.seed]?.planet?.takeIf { it.matches(body.radiusM) }

    @Synchronized
    fun get(file: String): TextureResource? {
        if (closed) return null
        ready[file]?.let { if (it.valid) return it else ready.remove(file) }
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
                        TextureResource.create(flipped)
                    } finally { flipped.recycle() }
                } finally { bitmap.recycle() }
            }.onSuccess { tex ->
                // Discs are rebuilt when crossing the cap boundary. Retain shared textures
                // until this world closes, even while no ModelEntity references them.
                runCatching { tex.toGlobal() }.onFailure { Log.w("ST-Appearance", "retain $file", it) }
                val discard = synchronized(this) {
                    pending.remove(file)
                    if (!closed) ready[file] = tex
                    closed
                }
                // TextureResource.close 可等待渲染线程。不要持锁等待，也不能中断它。
                if (discard) release(tex)
                else Log.i("ST-Appearance", "ready $file decode+uploadMs=${(System.nanoTime()-start)/1_000_000}")
            }.onFailure { Log.e("ST-Appearance", "fallback $file", it) }
        }
        return null
    }

    private val rings = mutableMapOf<String, RingAsset>()
    fun ring(name: String, body: BodyScale): RingAsset? {
        val pack = packs[body.seed]?.takeIf { it.planet.matches(body.radiusM) }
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
    require(data.getInt("version") == 1)
    val planet = SavedAppearance(data.getString("seed").toLong(), data.getDouble("volume_m3"))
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
