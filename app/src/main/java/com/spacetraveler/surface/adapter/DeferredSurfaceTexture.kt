package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.platform.PendingResource
import java.util.concurrent.Executors

/** BUG-0399。两张静态地球图串行创建，空间线程每帧至多接收一个新句柄。 */
internal class DeferredSurfaceTexture(
    private val tag: String,
    private val decode: (Context) -> Bitmap,
) {
    private val pending = PendingResource<Unit, TextureResource>(worker) { stale ->
        Handler(Looper.getMainLooper()).post { runCatching { stale.close() } }
    }
    private var cached: TextureResource? = null
    private var failed = false

    fun poll(context: Context): TextureResource? {
        cached?.let {
            if (it.valid) return it
            // BUG-0199。上一次离开地表带时，平台可能已回收这个句柄。
            runCatching { it.close() }
            cached = null
        }
        if (failed) return null
        val app = context.applicationContext
        pending.request(Unit) { build(app) }
        if (claimedThisFrame) return null
        val ready = pending.take(Unit) ?: return null
        return ready.fold(
            onSuccess = { texture ->
                Choreographer.getInstance().postFrameCallback { claimedThisFrame = false }
                claimedThisFrame = true
                if (!texture.valid) {
                    runCatching { texture.close() }
                    return null
                }
                runCatching { texture.toGlobal() }
                    .onFailure { Log.w(tag, "贴图转全局资源失败 -> ${it.message}") }
                cached = texture
                texture
            },
            onFailure = {
                failed = true
                Log.w(tag, "贴图建件失败，保留占位图", it)
                null
            },
        )
    }

    private fun build(context: Context): TextureResource {
        val source = decode(context)
        val flipped = try {
            flipRowsForBottomUpSampler(source)
        } finally {
            source.recycle()
        }
        return try {
            val start = SystemClock.elapsedRealtime()
            com.spacetraveler.platform.ResourceSubmissions.register("Earth") { TextureResource.create(flipped) }.also {
                Log.i(tag, "贴图已建件 ${flipped.width}×${flipped.height} 注册=${SystemClock.elapsedRealtime() - start}ms 线程=${Thread.currentThread().name}")
            }
        } finally {
            flipped.recycle()
        }
    }

    fun clear() {
        pending.clear()
        runCatching { cached?.close() }
        cached = null
        failed = false
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor { Thread(it, "EarthTexture") }
        var claimedThisFrame = false
    }
}
