package com.spacetraveler.window.render

import com.spacetraveler.platform.addRoomEntity
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.room.WallPatch
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.shape.PlaneTriangle
import com.spacetraveler.window.shape.Point2

internal fun gridLines(surface: HostSurface): List<PlaneTriangle> = buildList {
    fun rect(l: Float, b: Float, r: Float, t: Float) {
        if (l >= r || b >= t) return
        val a = Point2(l,b)
        val c = Point2(r,t)
        add(PlaneTriangle(a, Point2(r,b), c))
        add(PlaneTriangle(a, c, Point2(l,t)))
    }
    val w = surface.frame.halfWidthM
    val h = surface.frame.halfHeightM
    for (p in surface.patches.ifEmpty { listOf(WallPatch(-w,w,-h,h)) }) {
        // 实测补丁可能在最长连续段以外，仍可参与三点吸附。
        val measured = surface.supportPoints.isNotEmpty()
        val l = if (measured) p.minU else maxOf(-w,p.minU)
        val r = if (measured) p.maxU else minOf(w,p.maxU)
        val b = if (measured) p.minV else maxOf(-h,p.minV)
        val t = if (measured) p.maxV else minOf(h,p.maxV)
        rect(l,b,r,minOf(t,b+.008f))
        rect(l,maxOf(b,t-.008f),r,t)
        rect(l,b,minOf(r,l+.008f),t)
        rect(maxOf(l,r-.008f),b,r,t)
        for (i in kotlin.math.ceil(l*5).toInt()..kotlin.math.floor(r*5).toInt()) {
            val x = i * .2f
            rect(maxOf(l,x-.002f),b,minOf(r,x+.002f),t)
        }
        for (i in kotlin.math.ceil(b*5).toInt()..kotlin.math.floor(t*5).toInt()) {
            val y = i * .2f
            rect(l,maxOf(b,y-.002f),r,minOf(t,y+.002f))
        }
    }
}

// 同一平面重新扫描后可能扩大或出现缺口。仅位置和朝向改变时可以复用局部网格。
internal fun HostSurface.sameGridAs(other: HostSurface): Boolean =
    frame.halfWidthM == other.frame.halfWidthM && frame.halfHeightM == other.frame.halfHeightM &&
        supportPoints.isEmpty() == other.supportPoints.isEmpty() && patches == other.patches

internal class SnapGuides(private val content: SpatialViewContent) {
    private class Grid(val root: Entity, val lines: PortholeSurface, val ink: UnlitMaterial, val source: HostSurface) {
        var frame: PlaneFrame? = null
        var ready = false
        fun close() {
            root.destroy()
            lines.close()
            ink.close()
        }
    }
    private val grids = mutableMapOf<PlaneId, Grid>()

    private fun create(surface: HostSurface): Grid? {
        val triangles = gridLines(surface)
        if (triangles.isEmpty()) return null
        val root = Entity()
        content.addRoomEntity(root)
        val ink = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setCullingMode(MaterialCullingMode.NONE)
            setBaseColor(Color4(.18f,.72f,1f,1f))
            setOpacity(.48f)
            setApplyToneMapping(false)
            toGlobal()
        }
        val lines = PortholeSurface.createOrNull(root, "SnapGrid", triangles, ink)
        if (lines == null) {
            root.destroy()
            ink.close()
            return null
        }
        return Grid(root, lines, ink, surface)
    }

    fun show(surfaces: List<HostSurface>, target: HostSurface?) {
        val active = grids.iterator()
        while (active.hasNext()) {
            val (id, grid) = active.next()
            if (surfaces.none { it.planeId == id && it.sameGridAs(grid.source) }) {
                active.remove()
                grid.close()
            }
        }
        for (surface in surfaces) {
            val grid = grids[surface.planeId] ?: (create(surface) ?: continue).also { grids[surface.planeId] = it }
            val frame = surface.frame
            if (grid.frame != frame) {
                val p = frame.originM + frame.normalAxis * .012f
                grid.root.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(p.x,p.y,p.z))
                    setQuaternion(frame.rotation)
                }
                grid.frame = frame
            }
            val ready = surface.planeId == target?.planeId
            if (grid.ready != ready) {
                grid.ink.setBaseColor(if (ready) Color4(.18f,1f,.42f,1f) else Color4(.18f,.72f,1f,1f))
                grid.ink.setOpacity(if (ready) .88f else .48f)
                grid.ready = ready
            }
        }
    }

    fun close() {
        grids.values.forEach { it.close() }
        grids.clear()
    }
}

