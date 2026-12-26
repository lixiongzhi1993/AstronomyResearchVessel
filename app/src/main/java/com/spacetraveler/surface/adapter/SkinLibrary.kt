package com.spacetraveler.surface.adapter

import android.content.Context
import android.util.Log
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.platform.RenderReserve
import com.spacetraveler.surface.PixelCacheBudget
import com.spacetraveler.surface.SkinPixelStore
import com.spacetraveler.surface.TerrainHeightField
import java.io.File

/** 算法、纹素方向、填边规则变化时提升版本。纹理句柄只供当前进程使用。 */
internal fun skinRecipe(field: TerrainHeightField, body: BodyScale): String =
    "v1|${body.skinKey}|$body|${field.bodySeed}|${field.reliefId}|${field.baseAmplitudeM}|" +
        "${field.amplitudeM}|${field.bandLimitRadiusM}|${field.seaLevel01Override}|" +
        "${field.hasLiquidWater}|${field.usesRealElevation}|${field.usesRealAlbedo}"

/** 进程内一个仓库。open 在开场遮罩下的 IO 线程，图集线程读取，低优先级队列备份。 */
internal object SkinLibrary {
    @Volatile private var store: SkinPixelStore? = null
    @Volatile var system = ""
    private var started = false
    private var listener: (() -> Unit)? = null

    fun watchPressure() {
        if (listener == null) listener = RenderReserve.onTrim {
            store?.trim()
            BodySkinAtlasTextures.trim()
        }
    }

    @Synchronized
    fun open(context: Context, restoredSystem: String?) {
        if (started) return
        started = true
        system = restoredSystem.orEmpty()
        runCatching {
            val bytes = minOf(Runtime.getRuntime().maxMemory() / 12, 64L * 1024 * 1024)
            val writer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { task ->
                Thread(task, "ST-SkinBackup").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
            }
            val cache = SkinPixelStore(File(context.noBackupFilesDir, "skin-pixels"), bytes, writer)
            val stats = cache.open(restoredSystem)
            val budget = PixelCacheBudget(bytes)
            val runtime = Runtime.getRuntime()
            writer.scheduleWithFixedDelay({
                runCatching {
                    val before = budget.limit
                    val used = runtime.totalMemory() - runtime.freeMemory()
                    val swap = swappedBytes()
                    val limit = budget.sample(used, runtime.maxMemory(), swap)
                    if (limit != before) {
                        val freed = cache.resizeResident(limit, system)
                        Log.i("SpaceTraveler", "SKIN-STORE: limit=$limit released=$freed heap=$used swap=$swap")
                    }
                    if (cache.maintain()) Log.i("SpaceTraveler", "SKIN-STORE: snapshot disk=${cache.used}")
                }.onFailure { Log.w("SpaceTraveler", "SKIN-STORE: snapshot failed", it) }
            }, 2L, 2L, java.util.concurrent.TimeUnit.SECONDS)
            store = cache
            Log.i("SpaceTraveler", "SKIN-STORE: start system=$system ram=$bytes $stats")
        }.onFailure { Log.w("SpaceTraveler", "SKIN-STORE: unavailable", it) }
    }

    fun pixels(key: String, location: String, count: Int, demand: () -> Boolean, bake: () -> IntArray): IntArray {
        val cache = store ?: return bake()
        val loaded = cache.obtain(key, location, count, { RenderReserve.enabled }, demand, bake)
        Log.i("SpaceTraveler", "SKIN-STORE: ${loaded.source} system=$location pixels=$count disk=${cache.used} key=${key.take(100)}")
        return loaded.pixels
    }

    // 仅在备份线程读取本进程的状态。内核不提供 VmSwap 时仍可按托管堆调节。
    private fun swappedBytes(): Long? = runCatching {
        File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("VmSwap:") }
                ?.substringAfter(':')?.trim()?.substringBefore(' ')?.toLongOrNull()?.times(1024L)
        }
    }.getOrNull()

    fun touch(key: String) {
        store?.touch(key)
    }
}
