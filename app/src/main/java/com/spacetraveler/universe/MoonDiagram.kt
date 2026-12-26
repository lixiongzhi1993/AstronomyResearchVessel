package com.spacetraveler.universe

import kotlin.math.cos
import kotlin.math.sin

/**
 * 示意图的小轨道以母星为原点，半径用母星图标半径表示。兄弟按真实轨道从内到外排列，
 * 用等角扇区避免多个小球排成一线。只影响缩略图，不改天体位置或航点。
 */
data class MoonDiagram(val parentId: String, val index: Int, val count: Int, val phase: Double) {
    /** 小面板上留出轨道线与中心点间隙。大模型有更多空间区分多个环。 */
    fun distance(parentRadius: Float, spacious: Boolean = false): Float {
        val span = if (spacious) 5.2f else 2.15f
        return parentRadius * (2.35f + span * index / maxOf(3, count - 1))
    }

    /** 平面坐标 X 向右，Y 向上。 */
    val x = cos(phase).toFloat()
    val y = sin(phase).toFloat()

    companion object {
        /** 未展开的外观比例，与真实卫星直径无关。 */
        const val RADIUS_RATIO = 0.5f
        /** 线宽比例同时用于实景与示意图。 */
        const val WIDTH_RATIO = 0.5f
        /** 淡红仅用于示意图。 */
        val ORBIT_ARGB = 0xFFFF9999.toInt()

        /** 为每颗卫星分配局部轨道序号。不可用母星不生成悬空的点。 */
        fun of(system: PlanetarySystem): Map<String, MoonDiagram> = buildMap {
            val byParent = system.moons.groupBy { it.parentName }
            for (planet in system.planets) {
                val family = byParent[planet.name]?.sortedBy { it.orbitRadiusAu } ?: continue
                val start = (celestialBodySeedOf("${system.id}/diagram/${planet.name}") ushr 11) *
                    (2.0 * Math.PI / (1L shl 53))
                family.forEachIndexed { index, moon ->
                    put(moon.name, MoonDiagram(planet.name, index, family.size, start + 2.0 * Math.PI * index / family.size))
                }
            }
        }
    }
}
