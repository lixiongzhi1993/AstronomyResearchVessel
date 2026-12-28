package com.spacetraveler.universe

import kotlin.math.cos
import kotlin.math.sin

/**
 * 示意图的小轨道以母星为原点，半径用母星图标半径表示。兄弟按真实轨道从内到外排列，
 * 用等角扇区避免多个小球排成一线。只影响缩略图，不改天体位置或航点。
 */
data class MoonDiagram(val parentId: String, val index: Int, val count: Int, val phase: Double) {
    /** 小面板与立体模型共用同一圈距，中心点与卫星外缘均有间隙。 */
    fun distance(parentRadius: Float): Float {
        // 第一圈给两个球和轨道留白。多卫星时半径单调增加，外圈最高 3.55 倍。
        val step = minOf(0.46f, 1.65f / maxOf(1, count - 1))
        return parentRadius * (1.90f + index * step)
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
                val family = byParent[planet.name]?.sortedWith(compareBy<Moon> { it.orbitRadiusAu }.thenBy { it.name }) ?: continue
                val start = (celestialBodySeedOf("${system.id}/diagram/${planet.name}") ushr 11) *
                    (2.0 * Math.PI / (1L shl 53))
                family.forEachIndexed { index, moon ->
                    put(moon.name, MoonDiagram(planet.name, index, family.size, start + 2.0 * Math.PI * index / family.size))
                }
            }
        }
    }
}
