package com.spacetraveler.starmap

import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.warp.WarpLocation

/**
 * 每个飞行会话持有一份。先求星图位置差，再转天球方向。
 * 目标 ID 唯一确定星表位置，重复传入已经换算过的航段也不会再减一次出发点。
 */
class ChartLegs(private val catalog: () -> ChartCatalog?) {
    private var previousCatalog: ChartCatalog? = null
    private var previousLocation: WarpLocation? = null
    private var previousVoid: UniversalPosition? = null
    private var projection: ((WarpTarget) -> WarpTarget?)? = null

    /** 原点或位置未知保留目录几何。位置不变时复用同一投影，供瞄准候选缓存使用。 */
    fun at(location: WarpLocation, void: UniversalPosition?): ((WarpTarget) -> WarpTarget?)? {
        val chart = catalog()
        if (chart === previousCatalog && location == previousLocation && void == previousVoid) return projection
        previousCatalog = chart
        previousLocation = location
        previousVoid = void
        val origin = if (location.isIntergalacticVoid) void else {
            AuthoredSystemPositions.of(location.systemId)
                ?: chart?.let { StarMapTargets.positionOfLocation(location, it)?.lightYears() }
        }
        projection = if (origin == null || !origin.isFinite || origin.isAtOrigin()) null else {
            { target -> leg(target, origin, chart) }
        }
        return projection
    }

    private fun leg(target: WarpTarget, origin: UniversalPosition, chart: ChartCatalog?): WarpTarget? {
        if (target.kind.isCelestialBody) return null
        val point = when {
            HomeReturnTargets.isReturnTarget(target.id) -> UniversalPosition.ORIGIN
            else -> AuthoredSystemPositions.of(target.id)
                ?: chart?.let { StarMapTargets.positionOf(target.id, it)?.lightYears() } ?: return null
        }
        val delta = point.minus(origin)
        val length = delta.lengthLy
        // 中心星系与团中心可能是同一点。这种上下级过渡沿用原来的短段和方向。
        if (!length.isFinite() || length < 1e-8) return null
        val direction = ChartDirection.stageDirection(ChartVector(delta.xLy, delta.yLy, delta.zLy))
        return target.copy(direction = direction, distanceLightYears = length)
    }

    private fun ChartVector.lightYears() = UniversalPosition.ofMegaparsecs(x, y, z)
}
