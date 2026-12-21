package com.spacetraveler.universe

import com.spacetraveler.math.Vec3

/**
 * 视线前方最近的一个深空天体。
 *
 * @param target 天体（星表记录）
 * @param angularDistanceDegrees 它偏离视线中心的角距（度，0 = 正中心）
 */
data class DeepSkySighting(
    val target: DeepSkyObject,
    val angularDistanceDegrees: Float,
) {
    /** 界面上的一行说明，例如 `M31 Andromeda Galaxy（星系） 偏 3.4°`。 */
    fun describe(): String =
        "${target.name}（${target.type.label}） 偏 " +
            String.format(java.util.Locale.US, "%.1f", angularDistanceDegrees) + "°"
}

/**
 * 在深空星表里找"船头正对着的那个天体"。
 *
 * ## 为什么要预先算方向
 *
 * 星表有 2000 多条记录，每帧对每条算一次三角函数（sin/cos/acos）会让主线程掉帧。
 * 方向只跟天体本身有关，构造时算一次，之后只做点积。
 *
 * ## 为什么不是"最近的天体"而是"视线附近最显眼的"
 *
 * 视线上可能正好有一个 15 等的暗星系，肉眼根本看不见；把它当导航目标没有意义。
 * 所以先筛"认得出来"的天体（有星等且亮于 [BRIGHT_ENOUGH_MAGNITUDE]，
 * 或视直径大于 [LARGE_ENOUGH_ARCMIN]），再在筛选结果里取角距最小的。
 * 一个都不满足时退化为"全部天体里角距最小的"，保证界面上总有东西可指。
 *
 * @param catalog 深空星表
 */
class DeepSkyTargetFinder(private val catalog: DeepSkyCatalog) {

    /** 与 [catalog.objects] 一一对应的单位方向（惰性算一次）。 */
    private val directions: List<Vec3> by lazy {
        catalog.objects.map { celestialUnitDirection(it.rightAscensionHours, it.declinationDegrees) }
    }

    /** 每个天体是否"足够显眼"（与 [catalog.objects] 一一对应，惰性算一次）。 */
    private val recognizable: List<Boolean> by lazy {
        catalog.objects.map { object_ ->
            val bright = object_.magnitude?.let { it <= BRIGHT_ENOUGH_MAGNITUDE } == true
            val large = object_.majorAxisArcmin >= LARGE_ENOUGH_ARCMIN
            bright || large
        }
    }

    /**
     * 找视线附近最显眼的深空天体。
     *
     * @param direction 视线方向（世界 / Stage 坐标）
     * @param maxAngleDegrees 搜索半径（度）。超过这个角距就当"前方没有目标"，返回 null
     * @return 命中时返回天体与角距；没有命中（含星表为空 / 方向退化）返回 null
     */
    fun sightingToward(direction: Vec3, maxAngleDegrees: Float = DEFAULT_SEARCH_RADIUS_DEG): DeepSkySighting? {
        if (catalog.objects.isEmpty()) return null
        if (direction.normalized().lengthSquared() < 1e-6f) return null

        var bestRecognizableIndex = -1
        var bestRecognizableAngle = Float.MAX_VALUE
        var bestAnyIndex = -1
        var bestAnyAngle = Float.MAX_VALUE

        val unit = direction.normalized()
        catalog.objects.indices.forEach { index ->
            val angle = angularDistanceDegrees(unit, directions[index])
            if (angle < bestAnyAngle) {
                bestAnyAngle = angle
                bestAnyIndex = index
            }
            if (recognizable[index] && angle < bestRecognizableAngle) {
                bestRecognizableAngle = angle
                bestRecognizableIndex = index
            }
        }

        val index = if (bestRecognizableIndex >= 0) bestRecognizableIndex else bestAnyIndex
        val angle = if (bestRecognizableIndex >= 0) bestRecognizableAngle else bestAnyAngle
        if (index < 0 || angle > maxAngleDegrees) return null
        return DeepSkySighting(catalog.objects[index], angle)
    }

    private companion object {
        /** 搜索半径（度）。舷窗视野约 15°，给到 20° 就能覆盖"稍微偏一点"的情况。 */
        const val DEFAULT_SEARCH_RADIUS_DEG = 20f

        /** 视为"肉眼可见"的星等上限。6.5 等是暗天肉眼极限，这里放宽到 8 等以覆盖双筒可见目标。 */
        const val BRIGHT_ENOUGH_MAGNITUDE = 8f

        /** 视为"大目标"的视直径（角分）。10′ 约是月亮视直径的 1/3，舷窗里看得出形状。 */
        const val LARGE_ENOUGH_ARCMIN = 10f
    }
}
