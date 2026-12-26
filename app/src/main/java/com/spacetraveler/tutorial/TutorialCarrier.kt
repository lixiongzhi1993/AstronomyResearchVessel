package com.spacetraveler.tutorial

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.content.LaunchHeading
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.adapter.createHudMaterial
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import kotlin.math.abs

/** 独立于四块 HUD，整组隐藏后仍能看到怎样叫回。面板退场时不留可点击的透明区域。 */
internal class TutorialCarrier(private val content: SpatialViewContent, panel: Entity) : AutoCloseable {
    private val mesh = MeshResource.createBox(Vector3(.001f, .001f, .001f), 0f)
    private val material = createHudMaterial(blending = BlendingMode.TRANSPARENT).apply { setOpacity(0f) }
    private val base = ModelEntity(mesh = mesh, material = material)
    private var heading = LaunchHeading()
    private var center: Vec3? = null
    private var forward = Vec3.FORWARD
    private val scale = 1.38f

    init {
        panel.pose(Vec3(0f, 0f, .005f), FlightQuat.IDENTITY, Vector3(scale, scale, 1f))
        base.addChild(panel)
        base.enabled = false
        content.addRoomEntity(base)
    }

    fun show(viewer: HudViewerPose, dt: Float) {
        if (center == null) heading = LaunchHeading()
        forward = heading.follow(viewer.forward, dt)
        val at = viewer.eyeM + forward * .8f + Vec3.UP * .191f
        base.pose(at, FlightQuat.facing(forward))
        if (center == null) base.enabled = true
        center = at - forward * .005f
    }

    fun contains(eye: Vec3, direction: Vec3): Boolean {
        val at = center ?: return false
        val cosine = Vec3.dot(direction, forward)
        if (cosine < .001f) return false
        val t = Vec3.dot(at - eye, forward) / cosine
        if (t <= 0f) return false
        val delta = eye + direction * t - at
        val halfDpM = .0004f * scale * .5f
        return abs(delta.y) <= LESSON_HEIGHT * halfDpM &&
            abs(Vec3.dot(delta, Vec3.cross(forward, Vec3.UP))) <= LESSON_WIDTH * halfDpM
    }

    fun hide() {
        if (center != null) base.enabled = false
        center = null
    }

    override fun close() {
        hide()
        runCatching { content.removeRoomEntity(base) }
        runCatching { material.close() }
        runCatching { mesh.close() }
    }
}
