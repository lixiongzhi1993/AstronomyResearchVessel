package com.spacetraveler.sound

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SolarSystem

/** 音源实体只承载方位。用飞船在行星系内的双精度位置计算距天体中心的半径倍数。 */
internal object BodyMusicDistance {
    const val EMITTER_DISTANCE_M = 2f

    fun emitter(eyeM: Vec3, directionRoom: Vec3): Vec3? {
        val length = directionRoom.length()
        if (!length.isFinite() || length < 1e-6f || !eyeM.lengthSquared().isFinite()) return null
        return eyeM + directionRoom * (EMITTER_DISTANCE_M / length)
    }

    private val earth by lazy {
        SystemSkyFromCruise.planetCentersLocalAuDouble(SolarSystem.SYSTEM)[SolarSystem.EARTH_INDEX]
    }

    fun earthRadii(ship: SystemCruiseState): Double =
        earth.distanceTo(ship.positionAuDouble()) * SurfaceProximity.METERS_PER_AU / BodyScale.EARTH_RADIUS_M

    fun centralRadii(ship: SystemCruiseState, system: PlanetarySystem): Double =
        ship.distanceToStarAu() / (system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU)

    fun gain(radii: Double): Float =
        if (!radii.isFinite() || radii < 0.0) 0f else ((20.0 - radii) / 10.0).coerceIn(0.0, 1.0).toFloat()
}

/** 一次播放的距离衰减与唱片机压低。被接管后即使取下唱片也不再抬高音量。 */
internal class BodyMusicMix {
    private var duckStart: Double? = null
    private var duckLevel = 0f
    private var lastLevel = 1f
    val ducking get() = duckStart != null
    var finished = false
        private set

    fun level(nowSeconds: Double, radii: Double, recordPlaying: Boolean, source: Float = 1f): Float {
        if (finished) return 0f
        val distance = BodyMusicDistance.gain(radii)
        val current = source * distance
        if (recordPlaying && !ducking) {
            duckStart = nowSeconds
            duckLevel = current * .5f
        }
        val start = duckStart
        val fade = if (start == null) 1f else (1.0 - (nowSeconds - start) / 30.0).coerceIn(0.0, 1.0).toFloat()
        finished = distance == 0f || fade == 0f
        lastLevel = if (start == null) current else minOf(lastLevel, current, duckLevel * fade)
        return lastLevel
    }
}

/** 预生成、读档和开场曲结束都不会产生到站事件。每次实际抵达只允许起播一次。 */
internal class ArrivalMusicGate {
    private var pending: String? = null

    fun arrive(systemId: String) {
        pending = systemId
    }

    fun ready(systemId: String?, radii: Double, recordPlaying: Boolean): Boolean {
        if (systemId != pending || recordPlaying || BodyMusicDistance.gain(radii) <= 0f) pending = null
        return pending != null
    }

    fun started() {
        pending = null
    }
}
