package com.spacetraveler.musicbox.adapter

import android.util.Log
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.record.RecordSurface

/** 颜色与高度位移球共用一个生命周期。材质绑定时才回到主线程。 */
internal class BodyVisual private constructor(
    val color: TextureResource,
    val mesh: MeshResource?,
    val width: Int,
    val attachment: BodyAttachment?,
) : AutoCloseable {
    val valid: Boolean get() = color.valid && mesh?.valid != false

    fun bind(entity: ModelEntity, material: UnlitMaterial, fallback: MeshResource) {
        check(valid)
        val model = checkNotNull(entity.components[ModelComponent::class.java])
        material.setBaseColorTexture(color)
        model.mesh = mesh ?: fallback
        attachment?.bind(entity)
    }

    override fun close() {
        attachment?.close()
        runCatching { mesh?.close() }
        runCatching { color.close() }
    }

    companion object {
        fun create(descriptor: BodyDescriptor, surface: RecordSurface, requestedWidth: Int, name: String): BodyVisual {
            val width = minOf(surface.width, requestedWidth)
            val bitmap = BodySurfaceBaker.decodeBitmap(surface.albedo, width)
            val color = try {
                TextureResource.create(bitmap)
            } finally {
                bitmap.recycle()
            }
            val mesh = runCatching { MusicBoxAssets.reliefMesh(surface.height, requestedWidth, name) }
                .onFailure { Log.w("SpaceTraveler", "MUSICBOX: 位移网格失败，使用普通球 $name", it) }.getOrNull()
            val attachment = runCatching { BodyAttachment.create(descriptor, surface.ring, name) }
                .onFailure { Log.w("SpaceTraveler", "MUSICBOX: 附属模型失败 $name", it) }.getOrNull()
            val visual = BodyVisual(color, mesh, width, attachment)
            // SDK 默认在最后一个实体解除绑定时回收。缩略和全息缓存必须跨换绑存活，
            // 所有权由缓存持有，淘汰、下轨或场景销毁时显式 close。
            try {
                color.toGlobal()
                mesh?.toGlobal()
            } catch (error: Exception) {
                visual.close()
                throw error
            }
            Log.i("SpaceTraveler", "MUSICBOX: $name width=$width relief=${mesh != null} attachment=${attachment?.label}")
            return visual
        }
    }
}
