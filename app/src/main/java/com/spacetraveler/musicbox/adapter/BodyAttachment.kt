package com.spacetraveler.musicbox.adapter

import android.graphics.Bitmap
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.spacetraveler.compact.CompactStructure
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyRing
import com.spacetraveler.star.adapter.createStarMeshResource
import com.spacetraveler.star.adapter.starBillboardBoundingBox
import com.spacetraveler.star.buildJetMesh
import com.spacetraveler.surface.RingProxy
import com.spacetraveler.surface.adapter.createRingMaterial
import com.spacetraveler.surface.adapter.createRingResource
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** 以球半径为单位的子模型。全息与手中实体各绑一次，共用网格和贴图。 */
internal class BodyAttachment private constructor(
    val label: String,
    private val mesh: MeshResource,
    private val texture: TextureResource?,
) : AutoCloseable {
    private val children = mutableMapOf<ModelEntity, ModelEntity>()

    fun bind(parent: ModelEntity) {
        if (parent in children) return
        val material = if (texture != null) createRingMaterial(texture)
        else UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setApplyToneMapping(false)
        }
        material.setDepthTest(true)
        material.setDepthWrite(false)
        val child = ModelEntity(mesh = mesh, material = material)
        child.setName("MusicBox-$label")
        parent.addChild(child)
        children[parent] = child
    }

    fun detach() {
        children.values.forEach { runCatching { it.destroy() } }
        children.clear()
    }

    override fun close() {
        detach()
        runCatching { mesh.close() }
        runCatching { texture?.close() }
    }

    companion object {
        fun create(descriptor: BodyDescriptor, ring: BodyRing?, name: String): BodyAttachment? {
            val result = when (descriptor.identity.bodyClass) {
                "NEUTRON_STAR" -> jets(name)
                "BLACK_HOLE" -> disc(BodyRing.accretion(descriptor.appearance.seed), name, "accretion")
                else -> ring?.let { disc(it, name, "ring") }
            } ?: return null
            try {
                result.mesh.toGlobal()
                result.texture?.toGlobal()
                return result
            } catch (e: Exception) {
                result.close()
                throw e
            }
        }

        private fun disc(ring: BodyRing, name: String, label: String): BodyAttachment {
            val spec = ring.spec
            val pole = spec.pole.normalized()
            // 赤道环略微前倾，平视全息球时也能看清环缝。
            val axis = if (abs(pole.y) > 0.999) {
                DoubleVec3(0.0, cos(BodyRing.TILT), sin(BodyRing.TILT))
            } else pole
            val ref = if (abs(axis.z) < 0.9) DoubleVec3(0.0, 0.0, 1.0) else DoubleVec3(1.0, 0.0, 0.0)
            val v = axis.cross(ref).normalized()
            val u = v.cross(axis)
            val data = RingProxy.textured(u, v, spec.innerRadius, spec.outerRadius)
            val bitmap = Bitmap.createBitmap(ring.pixels(), BodyRing.WIDTH, BodyRing.HEIGHT, Bitmap.Config.ARGB_8888)
            val texture = try { TextureResource.create(bitmap) } finally { bitmap.recycle() }
            try {
                return BodyAttachment(label, createRingResource(data, "$name-$label"), texture)
            } catch (e: Exception) {
                texture.close()
                throw e
            }
        }

        private fun jets(name: String): BodyAttachment {
            val data = buildJetMesh(0.0, CompactStructure.JET_SPINE_RADII, 0.38f, 0.72f, 1f)
            // 只压缩轴向跨度和中心线偏移，保留喷口粗细。两端各限制在五个球半径内。
            for (i in 0 until data.vertexCount) {
                val station = (i / CompactStructure.JET_RING_SEGMENTS) % CompactStructure.JET_SPINE_STATIONS
                val distance = CompactStructure.stationAxialRadii(station)
                val center = CompactStructure.centerline(0.0, distance)
                val sign = if (data.positions[3 * i + 1] < 0) -1 else 1
                val shift = sign * ((1 + 4 * CompactStructure.stationSpan(station)) / distance - 1)
                data.positions[3 * i] += (shift * center.x).toFloat()
                data.positions[3 * i + 1] += (shift * center.y).toFloat()
                data.positions[3 * i + 2] += (shift * center.z).toFloat()
            }
            val mesh = createStarMeshResource(data, starBillboardBoundingBox(data), "$name-jets")
            return BodyAttachment("jets", mesh, null)
        }
    }
}
