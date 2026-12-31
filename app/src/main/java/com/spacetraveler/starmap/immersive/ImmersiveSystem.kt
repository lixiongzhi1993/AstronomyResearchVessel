package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.universe.MoonDiagram
import kotlin.math.abs

/** 轨道球与放大球共用的表面分类。缺少行星资料时使用普通岩面。 */
enum class ImmersiveSurfaceKind(val stellar: Boolean = false) {
    STAR(true), COMPACT_STAR(true), BLACK_HOLE(true),
    ROCK, ARID, CLOUD, OCEAN, GAS_GIANT, ICE_GIANT,
}

/** 天体在本星表中的外观身份。seed 只依赖完整天体 ID，不受星图尺寸和缩放影响。 */
data class ImmersiveBody(
    val seed: Long,
    val color: ImmersiveFogColor,
    val surface: ImmersiveSurfaceKind,
    val orbitNormal: Vec3,
    /** 着陆系统的天体种子，用于查找内置全球图，与星图纹理噪声种子分开。 */
    val planetSeed: Long? = null,
    /** 飞行目标的完整外观，合成预览和旧记录可缺省。 */
    val scale: BodyScale? = null,
) {
    val star: Boolean get() = surface.stellar
}

/** 选中行星系和展开后的图元共用同一轨道面、相位和径向刻度。 */
data class ImmersiveSystem(
    val balls: List<ImmersivePreviewPoint>,
    val orbits: List<ImmersivePreviewOrbit>,
) {
    val extent = maxOf(
        balls.maxOfOrNull { Vec3(it.x, it.y, it.z).length() + it.radius } ?: 0f,
        orbits.maxOfOrNull { it.center.length() + it.radius + it.thickness } ?: 0f,
    )

    companion object {
        fun of(items: List<ImmersiveStructure>, exclude: String? = null, preview: Boolean = false): ImmersiveSystem {
            val outer = items.maxOfOrNull { it.centerM.length() } ?: 0f
            val scale = if (preview && outer > 0f) 0.86f / outer else 1f
            val balls = ArrayList<ImmersivePreviewPoint>()
            val orbits = ArrayList<ImmersivePreviewOrbit>()
            // 九颗卫星并列时，轨道间隔约为母星半径的 0.206 倍，缩小预览时仍须留缝。
            val minMoon = items.filter { it.moonOrbitCenterM != null }.minOfOrNull { it.radiusM.toFloat() }
            val defaultWidth = if (preview) 0.0028f else 0.00105f
            val width = minMoon?.let { minOf(defaultWidth, it * scale * 0.30f) } ?: defaultWidth
            for (item in items) {
                if (item.tier != ImmersiveTier.CELESTIAL_BODY) continue
                val body = item.body
                val p = item.centerM * scale
                if (item.id != exclude) {
                    balls += ImmersivePreviewPoint(
                        p.x, p.y, p.z, body?.color ?: ImmersiveSceneBuilder.dotColorOf(item),
                        item.radiusM.toFloat() * scale, body?.star == true,
                    )
                }
                // 选中后只移走小球，保留该轨道。双星共用一圈，零半径代表没有稳定圆轨道。
                val satellite = item.moonOrbitCenterM != null
                val origin = item.moonOrbitCenterM?.times(scale) ?: Vec3.ZERO
                val relative = p - origin
                val radius = relative.length()
                if ((!satellite && item.orbitFraction <= 0.0) || radius <= 1e-5f ||
                    orbits.any { it.center == origin && abs(it.radius - radius) < 1e-5f }
                ) continue
                val u = relative / radius
                val v = Vec3.cross(body?.orbitNormal ?: Vec3.UP, u).normalized()
                if (v.lengthSquared() < 0.9f) continue
                val color = if (satellite) LIGHT_RED else if (body?.star == true) GOLD else CYAN
                orbits += ImmersivePreviewOrbit(
                    radius, color, if (satellite) width * MoonDiagram.WIDTH_RATIO else width, u, v, origin,
                )
            }
            return ImmersiveSystem(balls, orbits)
        }

        /** 按实际显示球半径命中。跨过裁剪面的球整颗隐藏，空白和轨道线都不吸附。 */
        fun pick(
            state: ImmersiveChartState, point: Vec3, items: List<ImmersiveStructure>, focus: ImmersiveFocus?,
        ): ImmersiveStructure? {
            if (!ImmersiveGeometry.isInsideCube(point, state.params.cubeEdgeM)) return null
            val zoom = state.pose.layerZoom(state.params)
            val half = state.params.cubeHalfEdgeM.toFloat()
            var best: ImmersiveStructure? = null
            var closest = Float.POSITIVE_INFINITY
            for (item in items) {
                if (!state.canSelect(item) || item.id == state.selection?.id) continue
                val center = state.panM + item.centerM * zoom
                val radius = item.radiusM.toFloat() * zoom
                if (!visible(center, radius, half, focus)) continue
                val d = (point - center).lengthSquared()
                if (d <= radius * radius && (d < closest || d == closest && best != null && item.id < best.id)) {
                    closest = d
                    best = item
                }
            }
            return best
        }

        fun visible(center: Vec3, radius: Float, half: Float, focus: ImmersiveFocus?): Boolean =
            radius > 0f && maxOf(abs(center.x), abs(center.y), abs(center.z)) + radius <= half &&
                (focus == null || focus.clearance(center) > radius)

        private val LIGHT_RED = ImmersiveFogColor(1f, 0.60f, 0.60f)
        private val GOLD = ImmersiveFogColor(0.86f, 0.55f, 0.23f)
        private val CYAN = ImmersiveFogColor(0.24f, 0.61f, 0.80f)
    }
}
