package com.spacetraveler.musicbox.adapter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.ring.RingBand
import com.spacetraveler.celestial.ring.RingSystemSpec
import com.spacetraveler.musicbox.body.BodyBake
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyRelief
import com.spacetraveler.musicbox.body.BodyRing
import com.spacetraveler.musicbox.body.StellarBake
import com.spacetraveler.musicbox.record.RecordSurface
import com.spacetraveler.surface.AppearanceCap
import com.spacetraveler.surface.adapter.AppearancePack
import com.spacetraveler.surface.adapter.EarthSkinLoader
import com.spacetraveler.surface.adapter.bundledRingKey
import com.spacetraveler.surface.adapter.readRingGeometry
import com.spacetraveler.surface.adapter.readAppearancePack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** 只在工作线程调用。首次收藏定格源图，轨道、全息、列表和导出随后共用。 */
internal class BodySurfaceBaker(private val context: Context) {
    private val bodies = MusicBoxBodyCache(context)

    fun snapshot(descriptor: BodyDescriptor): RecordSurface =
        cached(descriptor) ?: bakeMissing(descriptor)

    private fun cached(descriptor: BodyDescriptor): RecordSurface? =
        runCatching { bodies.loadSurface(descriptor.identity.fingerprint) }.getOrNull()
            ?.let { withLegacyRing(descriptor, it) }

    /** 旧收藏与旧唱片没有星环图时，只补本地可还原的环，不改原唱片和球面。 */
    fun withLegacyRing(descriptor: BodyDescriptor, surface: RecordSurface): RecordSurface {
        if (surface.ring != null || descriptor.stellarTemperatureK != null) return surface
        val folder = File(context.filesDir, "planet-v1/${descriptor.assetSeed}")
        val ring = captureRing(descriptor, matchingPack(descriptor, folder)) ?: return surface
        return RecordSurface(surface.albedo, surface.height, surface.width, ring)
    }

    private fun matchingPack(descriptor: BodyDescriptor, saved: File): AppearancePack? =
        if (saved.isDirectory) runCatching {
            readAppearancePack(saved).takeIf {
                it.planet.bodyId == null && it.planet.matches(descriptor.identity.radiusKm * 1000)
            }
        }.getOrNull() else null

    // 只让首次生成排队。读取已有收藏不等其它天体的噪声烘焙。
    @Synchronized
    private fun bakeMissing(descriptor: BodyDescriptor): RecordSurface {
        val key = descriptor.identity.fingerprint
        cached(descriptor)?.let { return it }
        val surface = bake(descriptor)
        runCatching { bodies.saveSurface(descriptor, surface) }
            .onFailure { Log.w(TAG, "MUSICBOX: 收藏贴图写入失败，保留配方", it) }
        Log.i(TAG, "MUSICBOX: 收藏贴图 ${key.take(8)} width=${surface.width} height.r8=${surface.height.size} ring=${surface.ring != null}")
        return surface
    }

    private fun bake(descriptor: BodyDescriptor): RecordSurface {
        val seed = descriptor.assetSeed
        if (descriptor.stellarTemperatureK != null) {
            val width = if (descriptor.identity.bodyClass == "STAR") BodyRelief.FULL_WIDTH else BodyRelief.PROCEDURAL_WIDTH
            val pixels = StellarBake.pixels(descriptor, width)
            return encode(pixels, width, ByteArray(BodyRelief.SIZE) { -1 })
        }
        val saved = File(context.filesDir, "planet-v1/$seed")
        val pack = matchingPack(descriptor, saved)
        val surface = planet(descriptor, saved, pack != null)
        val ring = captureRing(descriptor, pack) ?: return surface
        return RecordSurface(surface.albedo, surface.height, surface.width, ring)
    }

    private fun captureRing(descriptor: BodyDescriptor, pack: AppearancePack?): BodyRing? {
        if (descriptor.ringArgb != null) return BodyRing.fromDescriptor(descriptor)
        if (pack != null && pack.ring == null) return null
        val seed = descriptor.assetSeed
        val key = if (pack != null) "$seed/ring" else bundledRingKey(descriptor.identity.originBodyLabel)
            ?: return BodyRing.fromDescriptor(descriptor)
        return runCatching {
            val geometry = readRingGeometry(context, pack, key)
            val options = BitmapFactory.Options().apply { inSampleSize = 4 }
            val stream = if (pack == null) context.assets.open("planet-v1/$key.png")
                else File(context.filesDir, "planet-v1/$key.png").inputStream()
            val source = stream.use { requireNotNull(BitmapFactory.decodeStream(it, null, options)) }
            val image = pixels(scaled(source, BodyRing.WIDTH, BodyRing.HEIGHT))
            val band = RingBand(geometry.inner, geometry.outer, 0.004, LinearColor(1.0, 1.0, 1.0))
            val spec = RingSystemSpec(listOf(band), geometry.u.cross(geometry.v).normalized(), geometry.seed)
            BodyRing.capture(spec, image)
        }.onFailure { Log.w(TAG, "MUSICBOX: 星环快照失败 $key", it) }.getOrNull()
            ?: BodyRing.fromDescriptor(descriptor)
    }

    private fun planet(descriptor: BodyDescriptor, saved: File, matches: Boolean): RecordSurface {
        val seed = descriptor.assetSeed
        if (matches) {
            global(false) { File(saved, "global.jpg").inputStream() }?.let { return it }
        }
        if (seed in AppearanceCap.globalSeeds) {
            global(seed == EARTH_SEED) { context.assets.open("planet-v1/$seed-global.jpg") }?.let { return it }
        }
        // 高清程序包只提供颜色，不覆盖玩家的 v1 包、太阳系内置图或独立星环。
        val generated = File(context.filesDir, "planet-v1/${descriptor.appearance.seed}")
        if (generated.isDirectory && generated != saved) {
            val pack = runCatching { readAppearancePack(generated) }.getOrNull()
            if (pack?.planet?.bodyId != null && pack.planet.style == descriptor.surfaceStyle &&
                pack.planet.matches(descriptor.identity.radiusKm * 1000)
            ) {
                global(false) { File(generated, "global.jpg").inputStream() }?.let { return it }
            }
        }
        // 没有全球影像的天体在同一遍程序采样中收集地形、冰面或云顶的高度。
        val width = BodyRelief.PROCEDURAL_WIDTH
        val levels = IntArray(width * width / 2)
        val colors = BodyBake.bakeAlbedo(descriptor.appearance, width, relief = levels)
        val cap = AppearanceCap.bySeed[seed]
        if (cap != null && seed !in AppearanceCap.globalSeeds) {
            runCatching {
                val patch = decode(512, 512) { context.assets.open("planet-v1/$seed-cap.jpg") }
                BodyRelief.overlayCap(colors, width, cap, patch)
            }.onFailure { Log.w(TAG, "MUSICBOX: 球冠读取失败 $seed", it) }
            return encode(colors, width, BodyRelief.fromColor(colors, width))
        }
        return encode(colors, width, BodyRelief.reduce(width) { levels[it] })
    }

    private fun global(earth: Boolean, open: () -> InputStream): RecordSurface? = runCatching {
        val width = BodyRelief.FULL_WIDTH
        val colors = decode(width, width / 2, open)
        val dem = if (earth) runCatching {
            val gray = decode(512, 256) { context.assets.open(EarthSkinLoader.HEIGHT_ASSET) }
            // 真实地球高程的零米约为 140，海底不影响可见海面。
            BodyRelief.reduce(512) { (gray[it] and 255).coerceAtLeast(140) }
        }.getOrNull() else null
        encode(colors, width, dem ?: BodyRelief.fromColor(colors, width))
    }.onFailure { Log.w(TAG, "MUSICBOX: 全球图读取失败，回退配方", it) }.getOrNull()

    /** 先读尺寸，4K JPEG 在解码时即缩到目标规格。 */
    private fun decode(width: Int, height: Int, open: () -> InputStream): IntArray {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth in width..8192 && options.outHeight * width == options.outWidth * height)
        options.inSampleSize = Integer.highestOneBit(options.outWidth / width)
        options.inJustDecodeBounds = false
        val bitmap = open().use { requireNotNull(BitmapFactory.decodeStream(it, null, options)) }
        return pixels(scaled(bitmap, width, height))
    }

    private fun encode(colors: IntArray, width: Int, height: ByteArray): RecordSurface {
        val bitmap = Bitmap.createBitmap(colors, width, width / 2, Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        } finally {
            bitmap.recycle()
        }
        return RecordSurface(output.toByteArray(), height, width)
    }

    companion object {
        private const val EARTH_SEED = 721619L
        private const val TAG = "SpaceTraveler"

        /** 调用者负责 recycle。显示球可以直接上传解码位图，省去两次 ARGB 数组拷贝。 */
        fun decodeBitmap(bytes: ByteArray, width: Int): Bitmap {
            val sourceWidth = requireNotNull(RecordSurface.pngWidth(bytes))
            val options = BitmapFactory.Options().apply {
                inSampleSize = Integer.highestOneBit((sourceWidth / width).coerceAtLeast(1))
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
            return scaled(bitmap, width, width / 2)
        }

        fun decodeAlbedo(bytes: ByteArray, width: Int): IntArray = pixels(decodeBitmap(bytes, width))

        private fun scaled(source: Bitmap, width: Int, height: Int): Bitmap {
            if (source.width == width && source.height == height) return source
            return try {
                Bitmap.createScaledBitmap(source, width, height, true)
            } finally {
                source.recycle()
            }
        }

        private fun pixels(source: Bitmap): IntArray = try {
            IntArray(source.width * source.height).also {
                source.getPixels(it, 0, source.width, 0, 0, source.width, source.height)
            }
        } finally {
            source.recycle()
        }

        fun icon(descriptor: BodyDescriptor, surface: RecordSurface, size: Int): IntArray {
            val width = minOf(surface.width, size * 2)
            val colors = decodeAlbedo(surface.albedo, width)
            val disc = BodyBake.bakeIcon(descriptor.appearance, size, albedo = colors, width = width,
                emissive = descriptor.stellarTemperatureK != null)
            val ring = if (descriptor.identity.bodyClass == "BLACK_HOLE") BodyRing.accretion(descriptor.appearance.seed)
                else surface.ring
            return ring?.frame(disc, size) ?: disc
        }
    }
}
