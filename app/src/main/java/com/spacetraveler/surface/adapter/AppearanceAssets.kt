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
    private var closed = false
    private val root = File(context.filesDir, "planet-v1")
    private data class Pack(val planet: SavedAppearance, val ring: JSONObject?)

    // Resolve once per world, before the first texture job. Only numeric folder names are used.
    @Volatile private var packs = emptyMap<Long, Pack>()
    init {
        worker.execute {
            packs = root.listFiles().orEmpty().mapNotNull { folder ->
                val id = folder.name.toLongOrNull() ?: return@mapNotNull null
                if (id.toString() != folder.name) return@mapNotNull null
                runCatching {
                    val data = JSONObject(File(folder, "manifest.json").readText())
                    require(data.getInt("version") == 1)
                    val planet = SavedAppearance(data.getString("seed").toLong(), data.getDouble("volume_m3"))
                    val ring = data.optJSONObject("ring")
                    require(File(folder, "global.jpg").isFile && File(folder, "cap.jpg").isFile)
                    require(ring == null || File(folder, "ring.png").isFile)
                    Log.i("ST-Appearance", "v1 body=$id seed=${planet.seed} ring=${ring?.optString("seed")}")
                    id to Pack(planet, ring)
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
            val start = System.nanoTime()
            runCatching {
                val stream = if ('/' in file) File(root, file).inputStream() else context.assets.open("planet-v1/$file")
                val bitmap = stream.use { requireNotNull(BitmapFactory.decodeStream(it)) }
                try {
                    val flipped = flipRowsForBottomUpSampler(bitmap)
                    try { TextureResource.create(flipped) } finally { flipped.recycle() }
                } finally { bitmap.recycle() }
            }.onSuccess { tex ->
                // Discs are rebuilt when crossing the cap boundary. Retain shared textures
                // until this world closes, even while no ModelEntity references them.
                runCatching { tex.toGlobal() }.onFailure { Log.w("ST-Appearance", "retain $file", it) }
                synchronized(this) {
                    pending.remove(file)
                    if (closed) tex.close() else ready[file] = tex
                }
                Log.i("ST-Appearance", "ready $file decode+uploadMs=${(System.nanoTime()-start)/1_000_000}")
            }.onFailure { Log.e("ST-Appearance", "fallback $file", it) }
        }
        return null
    }

    private val rings = mutableMapOf<String, RingAsset>()
    fun ring(name: String, body: BodyScale): RingAsset? {
        val pack = packs[body.seed]?.takeIf { it.planet.matches(body.radiusM) }
        if (pack != null && pack.ring == null) return null
        val key = if (pack != null) "${body.seed}/ring" else when (name) {
            "土星" -> "saturn"
            "木星" -> "jupiter"
            "天王星" -> "uranus"
            "海王星" -> "neptune"
            else -> return null
        }
        val texture = get("$key.png") ?: return null
        rings[key]?.takeIf { it.texture === texture }?.let { return it }
        return runCatching {
            val data = pack?.ring ?: JSONObject(context.assets.open("planet-v1/$key.json").bufferedReader().use { it.readText() })
            // Python uses +X for longitude zero. Swap X/Z into the game's body frame.
            fun axis(k: String) = data.getJSONArray(k).let { DoubleVec3(it.getDouble(2), it.getDouble(1), it.getDouble(0)) }
            val u = axis("u")
            val v = axis("v")
            val inner = data.getDouble("inner")
            val outer = data.getDouble("outer")
            require(inner > 1 && outer > inner && outer.isFinite())
            require(kotlin.math.abs(u.length()-1) < 1e-6 && kotlin.math.abs(v.length()-1) < 1e-6 &&
                kotlin.math.abs(u.dot(v)) < 1e-6)
            RingAsset(texture, data.getString("seed").toLong().toString(), u, v, inner, outer)
                .also { rings[key] = it }
        }.onFailure { Log.w("ST-Appearance", "Invalid ring $key", it) }.getOrNull()
    }

    @Synchronized override fun close() {
        closed = true
        worker.shutdownNow()
        ready.values.forEach { it.close() }
        ready.clear()
        rings.clear()
    }
}

data class RingAsset(val texture: TextureResource, val seed: String, val u: DoubleVec3,
    val v: DoubleVec3, val inner: Double, val outer: Double)
