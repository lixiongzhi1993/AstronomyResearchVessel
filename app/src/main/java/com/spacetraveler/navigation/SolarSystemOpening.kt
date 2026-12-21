package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.universe.SolarSystem
import kotlin.math.cos
import kotlin.math.sin

/** 太阳系内真实船位。地心距约 8171 km，全程用双精度计算 AU 差值。 */
object SolarSystemOpening {
    const val ALTITUDE_M = 1_800_000.0
    val STAR_STAGE_DIRECTION: Vec3 get() = Vec3.FORWARD
    private val earth by lazy {
        SystemSkyFromCruise.planetCentersLocalAuDouble(SolarSystem.SYSTEM)[SolarSystem.EARTH_INDEX]
    }

    // 船看地心的视线与日向张开约 70°，高于地球约 51° 的视半径，太阳不被遮挡。
    val cruise: SystemCruiseState by lazy {
        val angle = Math.toRadians(70.0)
        val towardEarth = -earth.normalized() * cos(angle) - DoubleVec3(0.0, sin(angle), 0.0)
        val distanceAu = (BodyScale.EARTH_RADIUS_M + ALTITUDE_M) / SurfaceProximity.METERS_PER_AU
        val ship = earth - towardEarth * distanceAu
        SystemCruiseState(ship.x, ship.y, ship.z)
    }

    private fun direction(local: DoubleVec3) = SystemSkyFromCruise.stageDirectionOf(
        Vec3(local.x.toFloat(), local.y.toFloat(), local.z.toFloat()), STAR_STAGE_DIRECTION,
    )

    val viewDirectionToStar by lazy { direction(-cruise.positionAuDouble()) }
    val earthStageDirection by lazy { direction(earth - cruise.positionAuDouble()) }
    fun distanceToEarthAu() = earth.distanceTo(cruise.positionAuDouble())
    fun distanceToStarAu() = cruise.distanceToStarAu()
    fun headline() = "太阳系 · 地球近地轨道 · 高度 1,800 km"
    fun earthAzimuthRadians() = SystemSkyFromCruise.planetAzimuthRadians(
        SolarSystem.ID, SolarSystem.EARTH_INDEX, SolarSystem.SYSTEM.planets.size,
    )

    /** R 为天球到舱室的旋转。用地心与太阳构成基，再将地心压到水平线以下 30°。 */
    fun skyRotation(forward: Vec3): FlightQuat {
        val flat = Vec3(forward.x, 0f, forward.z).normalized()
        val horizon = if (flat.lengthSquared() > .5f) flat else Vec3.FORWARD
        val target = horizon * .8660254f - Vec3.UP * .5f
        return (FlightQuat.facing(target) *
            FlightQuat.facing(earthStageDirection, viewDirectionToStar).conjugate()).normalized()
    }
}
