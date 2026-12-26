package com.spacetraveler.media.adapter

import android.view.Surface
import com.pico.spatial.core.ecs.resource.SurfaceRenderTexture
import com.pico.spatial.core.ecs.resource.VideoMaterial

/**
 * 一个片源只有一条视频输出。解码器向 Android Surface 写帧，窗口和沉浸球面共享纹理。
 * 两个场景的销毁顺序不固定，纹理必须跨场景持有，最后由 [MediaPlayerRig] 统一释放。
 */
class MediaVideoOutput internal constructor() : AutoCloseable {
    private var texture: SurfaceRenderTexture? = null
    private var surface: Surface? = null
    private var closed = false

    private fun sharedTexture(): SurfaceRenderTexture {
        check(!closed) { "视频输出已关闭" }
        texture?.let { return it }
        val created = SurfaceRenderTexture()
        try {
            created.toGlobal()
            check(created.valid) { "视频纹理未就绪" }
            texture = created
            return created
        } catch (failure: Throwable) {
            runCatching { created.close() }
            throw failure
        }
    }

    internal fun bind(material: VideoMaterial) {
        material.bindSurfaceRenderTexture(sharedTexture())
    }

    internal fun decoderSurface(): Surface {
        surface?.let { return it }
        val acquired = checkNotNull(sharedTexture().acquireSurface()) { "无法取得视频输出面" }
        surface = acquired
        check(acquired.isValid) { "视频输出面已失效" }
        return acquired
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            surface?.release()
        } finally {
            surface = null
            texture?.close()
            texture = null
        }
    }
}
