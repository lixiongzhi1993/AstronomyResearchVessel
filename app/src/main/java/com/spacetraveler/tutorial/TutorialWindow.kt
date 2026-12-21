package com.spacetraveler.tutorial

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.porthole.PortholeSpace
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.PortholeVisual
import com.spacetraveler.window.shape.Point2

/** 和实舱共用玻璃、边框、Portal 与星空渲染。临时窗与网格只在这个世界内有效。 */
internal class TutorialWindow(content: SpatialViewContent, sky: TextureResource, stars: StarCatalog?,
    initial: PlaneFrame) : AutoCloseable {
    private val space = PortholeSpace(content, sky, stars)
    private val windowId = 1L
    private val visual = PortholeVisual.create(content, windowId, initial,
        space.createUniverseWorld(windowId, initial.originM.toVector3()), space.portalMaterial)
    private var frame: PlaneFrame? = null
    private var attached = false
    private var highlighted = false
    private val glass = run {
        // PortholeVisual 的边框从轮廓向外延伸，抓握位置指向边框中心。
        val x = TutorialPractice.HALF_WIDTH - TutorialPractice.RIM / 2
        val y = TutorialPractice.HALF_HEIGHT - TutorialPractice.RIM / 2
        PortholeRecord(windowId, PortholeState.REAL, emptyList(),
            listOf(Point2(-x, -y), Point2(x, -y), Point2(x, y), Point2(-x, y)),
            PortholeStyle(FrameThickness.THIN, FrameColor.SILVER), null, Point2(0f, 0f))
    }

    fun hide() = visual.setCaptureHidden(true)

    fun draw(plane: PlaneFrame, center: Vec3, snap: Boolean, highlight: Boolean, eye: Vec3) {
        visual.setCaptureHidden(false)
        if (frame != plane || attached != snap || highlighted != highlight) {
            frame = plane
            attached = snap
            highlighted = highlight
            val style = if (highlight) glass.style.copy(color = FrameColor.GOLD) else glass.style
            val host = if (snap) plane.toHostPlane(PlaneId(1L)) else null
            visual.setGrabPose(null, null)
            visual.update(glass.copy(host = host, style = style), plane)
        }
        if (!snap) visual.setGrabPose(center, plane.rotation)
        space.followEye(eye)
        space.pumpSkyLayers()
        space.maintainSkyLayers()
    }

    override fun close() {
        visual.destroy()
        space.removeUniverseWorld(windowId)
        space.dispose()
    }
}
