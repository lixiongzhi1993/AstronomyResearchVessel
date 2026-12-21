package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.platform.toVector3
import com.spacetraveler.star.adapter.createGlowMaterial
import com.spacetraveler.universe.StarGlare
import com.spacetraveler.universe.StarGlareOptics
import kotlin.math.abs

/**
 * 整个舷窗世界共用一份。父节点跟天球旋转、缩放，子节点在天球系里计算视角。
 * 两层共用一块单位板和一张径向图。转头只写变换与基色，不换纹理或重传网格。
 */
internal class StarGlareLayer(mesh: MeshResource, texture: TextureResource, private val radiusM: Float) {
    val root = Entity().apply { setName("UniverseStarGlare") }
    private val core = LightPatch(mesh, texture, "StarCore")
    private val scatter = LightPatch(mesh, texture, "StarScatter")
    private var lastStar: Vec3? = null
    private var lastView = Vec3.ZERO
    private var lastGlare: StarGlare? = null

    init {
        root.addChild(core.entity)
        root.addChild(scatter.entity)
    }

    fun update(star: Vec3, glare: StarGlare, forward: Vec3) {
        val previous = lastStar
        // 光源定位比外晕变化更敏感。转头不足约 0.15° 时跳过透明层的 ECS 写入。
        val moved = previous == null || Vec3.dot(previous, star) < STAR_GLARE_REBUILD_DOT
        // 超巡的距离逐帧变化。按上次提交值累计阈值，避免亚像素尺寸反复写入。
        val old = lastGlare
        val changed = old == null || abs(old.halfAngleDegrees - glare.halfAngleDegrees) > 0.002f ||
            abs(old.red - glare.red) > 0.003f || abs(old.green - glare.green) > 0.003f ||
            abs(old.blue - glare.blue) > 0.003f
        if (!moved && !changed && Vec3.dot(lastView, forward) > 0.9999966f) return
        val center = if (moved || previous == null) star else previous
        val profile = StarGlareOptics.profile(center, forward, glare.halfAngleDegrees)
        if (moved || old?.halfAngleDegrees != glare.halfAngleDegrees) {
            val halfSize = radiusM * profile.coreHalfSize
            core.place(center, radiusM, halfSize, halfSize, Vec3.ZERO)
        }
        core.tint(glare, profile.coreGain)
        val offset = profile.scatterOffset
        val direction = (center + offset).normalized()
        scatter.place(
            direction, radiusM, radiusM * profile.scatterHalfLength, radiusM * profile.scatterHalfWidth, offset,
        )
        scatter.tint(glare, profile.scatterGain)
        if (previous == null) {
            core.setVisible(true)
            scatter.setVisible(true)
        }
        lastStar = center
        lastGlare = glare
        lastView = forward
    }

    fun hide() {
        core.setVisible(false)
        scatter.setVisible(false)
        lastStar = null
    }

    private class LightPatch(mesh: MeshResource, texture: TextureResource, name: String) {
        private val material = createGlowMaterial(0f).apply { check(bindGuarded(texture, name)) }
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName(name) }
        private val transform = requireNotNull(entity.components[TransformComponent::class.java])
        private var lastGain = -1f
        private var lastColor: StarGlare? = null

        fun place(direction: Vec3, distance: Float, width: Float, height: Float, axis: Vec3) {
            // 面法线始终指向眼位。正视时散射晕是圆的，任选稳定的面内轴。
            val normal = -direction
            val tangent = axis - normal * Vec3.dot(axis, normal)
            val x = if (tangent.lengthSquared() > 1e-10f) {
                tangent.normalized()
            } else {
                Vec3.cross(if (abs(normal.y) < 0.95f) Vec3.UP else Vec3.RIGHT, normal).normalized()
            }
            transform.setPosition((direction * distance).toVector3())
            transform.setScaleVector(Vector3(width, height, 1f))
            transform.setQuaternion(FlightQuat.quatFromBasis(x, Vec3.cross(normal, x), normal).toSdkQuat())
        }

        fun tint(color: StarGlare, gain: Float) {
            if (lastColor == color && abs(gain - lastGain) < 0.002f) return
            material.setBaseColor(Color4(color.red * gain, color.green * gain, color.blue * gain, 1f))
            lastColor = color
            lastGain = gain
        }

        fun setVisible(visible: Boolean) {
            entity.components[ModelComponent::class.java]?.isVisible = visible
        }
    }
}
