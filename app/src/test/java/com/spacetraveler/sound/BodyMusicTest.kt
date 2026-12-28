package com.spacetraveler.sound

import com.spacetraveler.math.Vec3
import com.spacetraveler.sound.adapter.EarthOpeningMusic
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.SolarSystem
import org.junit.Assert.*
import org.junit.Test

class BodyMusicTest {
    @Test fun offCenterObserverHearsTheCentralBodyAlongTheVisibleRay() {
        val eye = Vec3(-1.6f, 1.23f, 3.5f)
        val sky = Vec3(0.2f, 0.96f, 0.2f).normalized()
        val room = com.spacetraveler.math.FlightQuat.fromLocalEuler(0.42f, -1.14f, 0.7f).rotate(sky)
        val observed = BodyMusicDistance.emitter(eye, room * 4.1f)!! - eye
        assertEquals(2f, observed.length(), 1e-5f)
        assertTrue((observed.normalized() - room).length() < 1e-5f)
        assertNull(BodyMusicDistance.emitter(eye, Vec3.ZERO))
        assertNull(BodyMusicDistance.emitter(eye, Vec3(Float.NaN, 1f, 0f)))
    }

    @Test fun earthEmitterFollowsDirectionAtTwoMetersRegardlessOfSkyRadius() {
        val music = EarthOpeningMusic()
        val eye = Vec3(3f, 1.65f, -2f)
        val direction = SolarSystemOpening.earthStageDirection
        for (radius in listOf(1f, 10f, 60f)) {
            val offset = music.emitterPosition(eye, direction * radius) - eye
            assertEquals(2f, offset.length(), 1e-5f)
            assertEquals(1f, Vec3.dot(offset.normalized(), direction.normalized()), 1e-5f)
        }
        assertEquals(Vec3(5f, 1.65f, -2f), music.emitterPosition(eye, Vec3.RIGHT))
    }

    @Test fun orbitIsNearEarthButFarFromCentralBody() {
        val ship = SolarSystemOpening.cruise
        assertEquals(1.0 + SolarSystemOpening.ALTITUDE_M / BodyScale.EARTH_RADIUS_M,
            BodyMusicDistance.earthRadii(ship), 1e-7)
        assertEquals(1f, BodyMusicDistance.gain(BodyMusicDistance.earthRadii(ship)))
        assertEquals(0f, BodyMusicDistance.gain(BodyMusicDistance.centralRadii(ship, SolarSystem.SYSTEM)))
        val radius = SolarSystem.SYSTEM.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        val nearStar = SystemCruiseState(9 * radius, 12 * radius, 0.0)
        assertEquals(15.0, BodyMusicDistance.centralRadii(nearStar, SolarSystem.SYSTEM), 1e-8)
    }

    @Test fun distanceIsContinuousAndLeavingEndsThisPlayback() {
        val mix = BodyMusicMix()
        assertEquals(1f, mix.level(1.0, 10.0, false))
        assertEquals(.5f, mix.level(2.0, 15.0, false))
        assertEquals(.9f, mix.level(3.0, 11.0, false))
        assertEquals(0f, mix.level(4.0, 20.0, false))
        assertTrue(mix.finished)
        assertEquals(0f, mix.level(5.0, 2.0, false))
        assertEquals(0f, BodyMusicDistance.gain(Double.NaN))
        assertEquals(0f, BodyMusicDistance.gain(Double.POSITIVE_INFINITY))
    }

    @Test fun recordHalvesActualLevelAndFadesEvenIfRemoved() {
        for (source in listOf(1f, .6f)) {
            val mix = BodyMusicMix()
            assertEquals(source * .5f, mix.level(1.0, 15.0, false, source))
            assertEquals(source * .25f, mix.level(2.0, 15.0, true, source))
            assertTrue(mix.ducking)
            assertEquals(source * .125f, mix.level(17.0, 3.0, false, source))
            assertFalse(mix.finished)
            assertEquals(0f, mix.level(32.0, 3.0, false, source))
            assertTrue(mix.finished)
        }
    }

    @Test fun distanceCanEndDuckEarly() {
        val mix = BodyMusicMix()
        assertEquals(.5f, mix.level(9.0, 1.2, true))
        assertEquals(0f, mix.level(10.0, 21.0, true))
        assertTrue(mix.finished)
    }

    @Test fun onlyActualArrivalCanPlayEvenIfRestoredNearStar() {
        val gate = ArrivalMusicGate()
        val sol = SolarSystem.ID
        assertFalse(gate.ready(sol, 2.0, false))
        gate.arrive(sol)
        repeat(3) { assertTrue(gate.ready(sol, 2.0, false)) }
        gate.started()
        assertFalse(gate.ready(sol, 2.0, false))
        gate.arrive(sol)
        assertFalse(gate.ready(sol, 10.0, true))
        assertFalse(gate.ready(sol, 10.0, false))
        gate.arrive(sol)
        assertFalse(gate.ready(sol, 20.0, false))
        assertFalse(gate.ready(sol, 2.0, false))
        gate.arrive(sol)
        assertFalse(gate.ready(null, 1.0, false))
        assertFalse(gate.ready(sol, 1.0, false))
        gate.arrive(sol)
        assertTrue(gate.ready(sol, 1.0, false))
    }
}
