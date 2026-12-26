package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.SurfaceOrigin
import com.spacetraveler.planet.SurfaceStyle
import kotlin.math.*

/** Body convention used by DemLongitude: +Z at longitude zero, +X east. */
class AppearanceCap(lat: Double, lon: Double) {
    private val a = Math.toRadians(lat)
    private val b = Math.toRadians(lon)
    val center = DoubleVec3(cos(a)*sin(b), sin(a), cos(a)*cos(b))
    val east = DoubleVec3(cos(b), 0.0, -sin(b))
    val north = DoubleVec3(-sin(a)*sin(b), cos(a), -sin(a)*cos(b))

    fun covers(outward: DoubleVec3, radiusOverDistance: Double, active: Boolean): Boolean {
        val angularRadius = acos(radiusOverDistance.coerceIn(0.0, 1.0))
        val budget = Math.toRadians(if (active) 51.9 else 51.5) - angularRadius
        return budget >= 0 && center.dot(outward) >= cos(budget)
    }

    companion object {
        val saved = AppearanceCap(0.0, 0.0)
        val globalSeeds = setOf(721619L, 918292L, 717536L, 844791L)
        val bySeed = mapOf(721619L to AppearanceCap(23.0, 10.0),
            918292L to AppearanceCap(-12.0, -70.0), 23017355L to AppearanceCap(0.0, 0.0))
    }
}

/** Saved visuals never resize the physical body or change its orbit. */
data class SavedAppearance(
    val seed: Long,
    val volumeM3: Double,
    val bodyId: String? = null,
    val style: SurfaceStyle? = null,
) {
    /** 旧包允许自选种子，v2 必须逐项匹配当前程序行星的完整身份。 */
    fun matches(body: BodyScale): Boolean {
        if (!matches(body.radiusM)) return false
        if (bodyId == null) return style == null
        val surface = body.surface ?: return false
        return surface.origin == SurfaceOrigin.INFERRED && surface.bodyId == bodyId &&
            surface.seed == seed && surface.style == style
    }

    init { require(volumeM3.isFinite() && volumeM3 > 0) }

    fun matches(radiusM: Double): Boolean =
        abs(Math.cbrt(volumeM3 / (4.0 * PI / 3.0)) - radiusM) <= radiusM * 1e-6
}
