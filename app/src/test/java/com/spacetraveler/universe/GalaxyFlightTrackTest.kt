package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalacticOdometry
import com.spacetraveler.tablet.GalaxyFlightTrack
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.*
import org.junit.Test

class GalaxyFlightTrackTest {
    private val id = StarMapTargets.galaxyIdOf(10009)
    private val ly = GalacticOdometry.LIGHT_YEARS_PER_KPC
    private val track = GalaxyFlightTrack()
    private val initial = WarpLocation(galaxyId = id)

    @Test
    fun landingUsesChartAndRepeatedFramesDoNotResetTheObserver() {
        val first = initial.copy(systemId = StarMapTargets.systemIdOf(10009, 1))
        val second = initial.copy(systemId = StarMapTargets.systemIdOf(10009, 2))
        val a = track.advance(first, 0.0, DoubleVec3.ZERO, false, null)!!
        val disk = track.placement!!
        val landing = disk.landing(first.systemId)!!
        val odometer = track.follow.odometry
        assertEquals(landing.radiusKpc, odometer.rawRadiusKpc, 1e-6)
        assertEquals(landing.azimuthDegrees, odometer.rawObserver!!.azimuthDegrees, 1e-6)
        assertNull(track.advance(first, ly, disk.frame.poleSky, false, null))
        assertEquals(landing.heightKpc + 1, odometer.rawObserver!!.heightKpc, 1e-6)
        val b = track.advance(second, ly * 5, disk.frame.poleSky, false, null)!!
        assertNotEquals(a.key, b.key)
        assertEquals(disk.landing(second.systemId)!!.heightKpc, odometer.rawObserver!!.heightKpc, 1e-6)
        assertNull(disk.landing(StarMapTargets.systemIdOf(1014, 1)))
    }

    @Test
    fun onlyWithinGalaxyTransitChangesDiskPosition() {
        track.advance(initial, 0.0, DoubleVec3.ZERO, false, null)
        val pole = track.placement!!.frame.poleSky
        track.advance(initial, ly, pole, true, id)
        track.advance(initial, 101 * ly, pole, true, HomeGalaxy.ID)
        track.advance(initial, 120 * ly, pole, false, null)
        assertEquals(1.0, track.follow.odometry.rawObserver!!.heightKpc, 1e-8)
        track.advance(WarpLocation(), 121 * ly, pole, false, null)
        assertFalse(track.follow.isTracking)
    }

    @Test
    fun localHighResolutionHomeIsRestoredOnReturn() {
        val follow = track.follow
        val start = WarpLocation(galaxyId = HomeGalaxy.ID)
        val photo = track.advance(start, 0.0, DoubleVec3.ZERO, false, null)!!
        assertTrue(follow.usesHomePanorama)
        follow.onBound(photo.key)
        val pole = track.placement!!.frame.poleSky
        track.advance(start, ly, pole, false, null)
        val away = follow.poll().bakeOrder!!
        assertFalse(follow.usesHomePanorama)
        follow.onBound(away.key)
        track.advance(start, ly * 2, -pole, false, null)
        follow.poll()
        assertTrue(follow.usesHomePanorama)
        assertEquals(photo.key, follow.pendingSkyKey)
    }

    @Test
    fun textureAndStarPointsShareTheSamePoleUnderPitchAndYaw() {
        val disk = GalaxySkyPlacement(id)
        val r = FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), 1.57f)
        val pose = com.spacetraveler.porthole.GalaxyBandPose()
        assertTrue(pose.update(0f, disk.pole, disk.orientation))
        assertFalse(pose.update(0f, disk.pole, disk.orientation))
        val band = r * pose.bandToSky
        val stars = r * pose.starsToSky
        assertTrue((r.rotate(disk.pole) - band.rotate(Vec3.UP)).lengthSquared() < 1e-8f)
        assertTrue((stars.rotate(galacticToEquatorialDirection(0f, 0f)) -
            band.rotate(Vec3(-1f, 0f, 0f))).lengthSquared() < 1e-8f)
        assertTrue((stars.rotate(galacticToEquatorialDirection(90f, 0f)) -
            band.rotate(Vec3(0f, 0f, 1f))).lengthSquared() < 1e-8f)
        // 只改变所在位置。盘心有视差，盘极不变，恒星方向不能跟着观察者绕银极转动。
        for (yaw in listOf(1.57f, 3.14f, -3.14f, -1.89f, .2f)) {
            assertTrue(pose.update(yaw, disk.pole, disk.orientation))
            assertFalse(pose.update(yaw, disk.pole, disk.orientation))
            val next = r * pose.bandToSky
            assertTrue((r.rotate(disk.pole) - next.rotate(Vec3.UP)).lengthSquared() < 1e-8f)
            assertTrue((next.rotate(Vec3.FORWARD) - band.rotate(Vec3.FORWARD)).length() > .1f)
            assertEquals(stars, r * pose.starsToSky)
        }
    }

    @Test
    fun authoredHomeTargetsUseTheSunAsTheOriginOfTravel() {
        val disk = GalaxySkyPlacement(HomeGalaxy.ID)
        val sun = disk.landing(SolarSystem.ID)!!
        assertEquals(8.15, sun.radiusKpc, 1e-9)
        val remnant = CompactRemnantCatalog.entries.first()
        val point = disk.landing(remnant.systemId)!!
        val angle = Math.toRadians(point.azimuthDegrees)
        val delta = DoubleVec3(point.radiusKpc * kotlin.math.cos(angle) - sun.radiusKpc,
            point.heightKpc, point.radiusKpc * kotlin.math.sin(angle))
        assertEquals(remnant.distanceLightYears, delta.length() * ly, 1e-5)
    }
}
