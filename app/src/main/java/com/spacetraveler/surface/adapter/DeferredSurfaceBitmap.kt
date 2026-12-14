package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.Bitmap
import android.view.Choreographer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/** Poll on the spatial thread. Only asset IO and CPU bitmap work run off-thread. */
internal class DeferredSurfaceBitmap(private val decode: (Context) -> Bitmap) {
    private var pending: CompletableFuture<Bitmap>? = null

    fun poll(context: Context): Bitmap? {
        val job = pending
        if (job == null) {
            val app = context.applicationContext
            pending = CompletableFuture.supplyAsync({ prepare(app) }, worker)
            return null
        }
        if (!job.isDone || uploadTaken) return null
        // All discs share this budget, even when several are created on the same frame.
        Choreographer.getInstance().postFrameCallback { uploadTaken = false }
        uploadTaken = true
        pending = null
        return job.get()
    }

    fun prepare(context: Context): Bitmap {
        val source = decode(context)
        return try {
            flipRowsForBottomUpSampler(source)
        } finally {
            source.recycle()
        }
    }

    fun clear() {
        pending?.thenAccept { it.recycle() }
        pending = null
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor { Thread(it, "EarthBitmap") }
        var uploadTaken = false
    }
}
