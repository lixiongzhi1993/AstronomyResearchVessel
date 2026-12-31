package com.spacetraveler.universe

import kotlin.math.ln1p

/**
 * 行星系示意图的同心带。半径单位为画图时的一颗行星，不能用于实际飞行。
 * 两侧先容纳各自最远的卫星和半个球，余量再按真实轨道的对数间距分配。
 * 首尾也留边，避免最外侧的卫星被面板边缘剪掉。没有卫星时沿用原有布局。
 */
class OrbitDiagram private constructor(
    private val lanes: Map<String, Float>,
    val bodyFraction: Float,
) {
    /** [inner, outer] 范围内的归一化半径。只按稳定标识查找，与名称翻译、列表顺序无关。 */
    fun fraction(id: String): Float? = lanes[id]

    private data class Lane(val id: String, val au: Double, val extent: Double)

    companion object {
        private const val GAP = 0.85
        private const val PHYSICAL_WEIGHT = 0.10

        fun of(system: PlanetarySystem): OrbitDiagram? {
            if (system.moonDiagrams.isEmpty()) return null
            val families = system.moonDiagrams.values.groupBy { it.parentId }
            val planets = system.planets.map { p ->
                val reach = families[p.name]?.maxOfOrNull { it.distance(1f) + MoonDiagram.RADIUS_RATIO }
                Lane(p.name, p.semiMajorAxisAu, reach?.toDouble() ?: 1.0)
            }
            val companions = system.companions.map { Lane(it.name, it.semiMajorAxisAu, 1.65) }
            val lanes = (planets + companions).sortedWith(compareBy<Lane> { it.au }.thenBy { it.id })
            if (lanes.isEmpty()) return null
            val offsets = DoubleArray(lanes.size)
            offsets[0] = lanes.first().extent + GAP
            for (i in 1 until lanes.size) {
                val a = lanes[i - 1].extent
                val b = lanes[i].extent
                // 即使只有一侧带卫星，也不能让红圈贴到相邻的行星线上。
                offsets[i] = offsets[i - 1] + maxOf(a + b, 1.72 * maxOf(a, b)) + GAP
            }
            val total = offsets.last() + lanes.last().extent + GAP
            val inner = logRadius(lanes.first().au)
            val span = logRadius(lanes.last().au) - inner
            val weight = if (span > 1e-9) PHYSICAL_WEIGHT else 0.0
            val body = (1.0 - weight) / total
            val centers = lanes.mapIndexed { index, lane ->
                val real = if (weight > 0.0) (logRadius(lane.au) - inner) / span else 0.0
                lane.id to (offsets[index] * body + weight * real).toFloat()
            }.toMap()
            return OrbitDiagram(centers, body.toFloat())
        }

        private fun logRadius(au: Double) = ln1p(if (au.isFinite()) au.coerceAtLeast(0.0) * 10.0 else 0.0)
    }
}
