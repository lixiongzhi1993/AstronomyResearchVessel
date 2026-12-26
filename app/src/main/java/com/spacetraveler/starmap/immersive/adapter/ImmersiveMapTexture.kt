package com.spacetraveler.starmap.immersive.adapter

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.spacetraveler.frame.FrameDataGate
import com.spacetraveler.platform.TextureBinding
import java.util.concurrent.Executor

/** 只保留最近使用的一张 GPU 图和一个在途任务。切换目标时不把上一张图套在新模型上。 */
internal class ImmersiveMapTexture(
    private val worker: Executor,
    private val site: String,
    val material: UnlitMaterial,
) {
    private val gate = FrameDataGate()
    private val main = Handler(Looper.getMainLooper())
    private var texture: TextureResource? = null
    private var ready: String? = null
    private var retryAt = 0L

    fun clear() = gate.want("")

    fun request(key: String, width: Int, height: Int, pixels: () -> IntArray): Boolean {
        gate.want(key)
        if (ready == key && texture?.valid == true) return true
        if (gate.isInFlight || android.os.SystemClock.uptimeMillis() < retryAt) return false
        val ticket = gate.begin(key) ?: return false
        worker.execute {
            val next = runCatching {
                val bitmap = Bitmap.createBitmap(pixels(), width, height, Bitmap.Config.ARGB_8888)
                try {
                    com.spacetraveler.platform.ResourceSubmissions.register("Chart") { TextureResource.create(bitmap) }
                } finally {
                    bitmap.recycle()
                }
            }.onFailure { Log.w("SpaceTraveler", "IMMERSIVE: $site 生成失败", it) }.getOrNull()
            main.post {
                if (!gate.finish(ticket, key)) {
                    TextureBinding.retire(next, "$site 过期")
                } else if (next != null && TextureBinding.bindBaseColor(material, next, site)) {
                    TextureBinding.retire(texture, "$site 换图")
                    texture = next
                    ready = key
                    Log.i("SpaceTraveler", "IMMERSIVE: $site 已绑定 $key ${width}×$height")
                } else {
                    TextureBinding.retire(next, "$site 失败")
                    retryAt = android.os.SystemClock.uptimeMillis() + 2000L
                }
            }
        }
        return false
    }

    fun dispose() {
        gate.invalidate()
        TextureBinding.retire(texture, "$site 收尾")
        texture = null
    }
}
