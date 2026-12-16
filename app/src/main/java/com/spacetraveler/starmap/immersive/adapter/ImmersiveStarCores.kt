package com.spacetraveler.starmap.immersive.adapter

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.ImmersiveCellCut
import com.spacetraveler.starmap.immersive.ImmersiveFieldView
import com.spacetraveler.starmap.immersive.ImmersiveFogColor
import com.spacetraveler.starmap.immersive.ImmersiveGlow
import com.spacetraveler.starmap.immersive.ImmersiveParticle
import com.spacetraveler.starmap.immersive.ImmersivePreviewPoint
import com.spacetraveler.starmap.immersive.ImmersiveSceneDot
import com.spacetraveler.starmap.immersive.ImmersiveSystem

/** 每个亮核是六顶点实心八面体，深度与双眼视差来自几何。只把外围光芒留给加法层。 */
internal class ImmersiveStarCores(private val view: ImmersiveFieldView, count: Int) {
    private val positions = ArrayList<Vector3>(count * 6)
    private val colors = ArrayList<Color4>(count * 6)
    private val indices = ArrayList<Int>(count * 24)

    fun field(dots: List<ImmersiveSceneDot>, stars: List<ImmersiveParticle>): MeshModel? {
        for (dot in dots) {
            val r = 0.0017f + 0.12f * ImmersiveGlow.halfWidthM(dot.structure.id)
            add(dot.positionM, r, dot.color.lerp(WHITE, 0.52f))
        }
        for (star in stars) {
            add(star.center * view.half, star.radius * view.half * 0.115f, star.color, star.opacity)
        }
        return model()
    }

    fun preview(points: List<ImmersivePreviewPoint>): MeshModel? {
        for (p in points) {
            add(Vec3(p.x, p.y, p.z), (p.radius * 0.29f).coerceIn(0.003f, 0.019f), p.color.lerp(WHITE, 0.38f))
        }
        return model()
    }

    private fun add(p: Vec3, r: Float, color: ImmersiveFogColor, brightness: Float = 1f) {
        val cut = view.cut
        if (cut != null && ImmersiveCellCut.nearby(cut, p, r)) return
        val center = p * view.scale + view.offset
        if (!ImmersiveSystem.visible(center, r * view.scale, view.half, view.focus)) return
        val base = positions.size
        positions += Vector3(p.x + r, p.y, p.z)
        positions += Vector3(p.x, p.y + r, p.z)
        positions += Vector3(p.x - r, p.y, p.z)
        positions += Vector3(p.x, p.y - r, p.z)
        positions += Vector3(p.x, p.y, p.z + r)
        positions += Vector3(p.x, p.y, p.z - r)
        val c = Color4(color.red * brightness, color.green * brightness, color.blue * brightness, 1f)
        repeat(6) { colors += c }
        for (i in TRIANGLES) indices += base + i
    }

    private fun model(): MeshModel? = if (indices.isEmpty()) null else
        MeshModel(positions = positions, triangleIndices = indices, colors = colors)

    companion object {
        private val WHITE = ImmersiveFogColor(1f, 1f, 1f)
        private val TRIANGLES = intArrayOf(0,1,4, 1,2,4, 2,3,4, 3,0,4, 1,0,5, 2,1,5, 3,2,5, 0,3,5)
    }
}
