package com.spacetraveler.content

import com.spacetraveler.flight.FlightSave
import com.spacetraveler.flight.FlightSaveCodec
import com.spacetraveler.flight.FlightState
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.sound.adapter.launchGain
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.tablet.FLIGHT_SAVE_INTERVAL_SECONDS
import com.spacetraveler.universe.BodyAddress
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.window.demo.installDefaultPortholes
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.RoomSurfaceSet
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.session.PortholeRegistryCodec
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LaunchSceneTest {
    @Test fun horizontalFollowIsDelayedAndStableAtZenith() {
        val h = LaunchHeading()
        assertEquals(Vec3.FORWARD.z, h.follow(Vec3.FORWARD, .01f).z, 1e-5f)
        val turned = h.follow(Vec3(1f, .7f, 0f), .04f)
        assertTrue(turned.x in .01f.. .4f)
        assertEquals(0f, turned.y)
        assertEquals(turned, h.follow(Vec3.UP, 2f))
        val left = h.follow(Vec3(-.01f, 0f, 1f), 6f)
        val right = h.follow(Vec3(.01f, 0f, 1f), .12f)
        assertTrue(Vec3.dot(left, right) > .999f)
    }

    @Test fun timelineWaitsForRealWorkThenHoldsBlackUntilPlaced() {
        val t = LaunchTimeline()
        assertFalse(t.enter())
        repeat(20) { t.step(.1f, 0f, false) }
        assertEquals(1f, t.darkness, .001f)
        assertEquals(0f, t.panel)
        repeat(25) { t.step(.1f, 0f, false) }
        assertTrue(t.enter())
        assertFalse(t.enter())
        repeat(80) { t.step(.1f, .48f, false) }
        assertTrue(t.ring)
        assertEquals(.36f, t.progress, .001f)
        assertFalse(t.black)
        repeat(35) { t.step(.1f, 1f, false) }
        assertTrue(t.black)
        assertEquals(0f, t.light)
        assertEquals(1f, t.veil)
        val before = t.progress
        repeat(90) { t.step(.1f, 1f, false) }
        assertTrue(t.progress > before && t.progress < 1f)
        assertFalse(t.finished)
        assertTrue(t.ring)
        assertEquals(1f, t.ringAlpha)
        repeat(14) {
            t.step(.1f, 1f, true)
            assertEquals(t.veil, t.ringAlpha, .0001f)
            assertEquals(t.veil > 0f, t.ring)
            if (t.veil < 1f) assertEquals(1f, t.progress)
        }
        assertTrue(t.finished)
        assertEquals(0f, t.veil)
    }

    @Test fun instantPreloadStillShowsGradualProgressAndWaitsForMount() {
        val t = LaunchTimeline()
        repeat(45) { t.step(.1f, 0f, false) }
        assertTrue(t.enter())
        repeat(30) { t.step(.1f, 1f, false) }
        assertTrue(t.progress in .4f.. .5f)
        assertTrue(t.ring && !t.black)
        repeat(30) { t.step(.1f, 1f, false) }
        assertTrue(t.black && t.ring && t.progress < 1f)
        repeat(30) { t.step(.1f, 1f, true) }
        assertTrue(t.finished && !t.ring)
    }

    @Test fun launchMusicFadesOverTenSeconds() {
        assertEquals(1f, launchGain(0))
        assertEquals(.5f, launchGain(5000))
        assertEquals(0f, launchGain(10000))
        assertEquals(0f, launchGain(12000))
    }

    @Test fun firstWallHasOneOrdinaryDeletableWindowAndNoSideBackfill() {
        val frame = PlaneFrame(Vec3(0f, 1.3f, -2f), Vec3.RIGHT, Vec3.UP, -Vec3.FORWARD, 2f, 1.3f)
        val host = HostSurface(SurfaceKind.FRONT, frame, frame.toHostPlane(PlaneId(7)))
        val walls = RoomSurfaceSet(listOf(host, host.copy(kind = SurfaceKind.LEFT)))
        val eye = Vec3(.4f, 1.6f, 0f)
        val registry = PortholeRegistry()
        assertNull(installDefaultPortholes(registry, RoomSurfaceSet(emptyList()), eye, Vec3.FORWARD))
        val center = installDefaultPortholes(registry, walls, eye, Vec3.FORWARD)
        assertEquals(Vec3(.4f, 1.6f, -2f), center)
        val window = registry.snapshot().single()
        assertFalse(window.autoInstalled || window.isVirtual)
        assertTrue(window.isAttachedToWall)
        val w = window.outline[1].x - window.outline[0].x
        val h = window.outline[2].y - window.outline[1].y
        assertEquals(2.2f, w, 1e-5f)
        assertEquals(1.618034f, w / h, 1e-5f)
        assertNull(installDefaultPortholes(registry, walls, eye, Vec3.FORWARD))
        registry.remove(window.id)
        val saved = PortholeRegistryCodec.decode(PortholeRegistryCodec.encode(registry.snapshot(), registry.peekNextId()))!!
        val next = PortholeRegistry().apply { restore(saved.records, saved.nextId) }
        assertNull(installDefaultPortholes(next, walls, eye, Vec3.FORWARD))
    }

    @Test fun orbitProjectsIntoWindowAndFullShipPoseSurvivesSave() {
        val scene = SolarSystemOpening
        val bodies = SystemSkyFromCruise.bodiesOf(SolarSystem.SYSTEM, scene.cruise, scene.STAR_STAGE_DIRECTION)
        val altitude = scene.distanceToEarthAu() * SurfaceProximity.METERS_PER_AU - BodyScale.EARTH_RADIUS_M
        assertEquals(scene.ALTITUDE_M, altitude, .01)
        val front = Vec3(.8f, 0f, -.6f)
        val model = FlightQuat.facing(front + Vec3.UP * .2f)
        val sky = scene.skyRotation(front)
        val pose = FlightState().withModelAttitude(model).withShipAttitude(sky.conjugate() * model)
        val earth = pose.skyRotation.rotate(bodies[SolarSystem.EARTH_INDEX + 1].direction)
        val sun = pose.skyRotation.rotate(bodies.first().direction)
        assertEquals(-.5f, earth.y, 1e-5f)
        assertEquals(.8660254f, Vec3.dot(earth, front), 1e-5f)
        assertTrue(sun.y > .6f && Vec3.dot(sun, front) > .7f)
        assertEquals(60f, FLIGHT_SAVE_INTERVAL_SECONDS)
        val save = FlightSave(BodyAddress(systemId = SolarSystem.ID), UniversalPosition.ORIGIN,
            scene.cruise.positionAuDouble(), pose.headingDirection(), pose.upDirection(), scene.STAR_STAGE_DIRECTION, null)
        val read = FlightSaveCodec.decode(FlightSaveCodec.encode(save))!!
        assertEquals(save.systemPositionAu, read.systemPositionAu)
        val restored = FlightQuat.facing(read.heading, read.upDirection)
        assertTrue(Vec3.dot(restored.rotate(Vec3.UP), pose.upDirection()) > .99999f)
        assertTrue(Vec3.dot(restored.rotate(Vec3.FORWARD), pose.headingDirection()) > .99999f)
    }

    @Test fun creditsIncludeReleaseAttributionsAndAlbum() {
        val page = File("src/main/assets/browser/credits.html").readText()
        for (name in listOf("robotanimator", "Animal Animator", "Pooleside", "Solar System Scope", "Tully",
            "'Wayfarer' by Scott Buckley", "'The Miracle of Flight' by Scott Buckley",
            "\"Arcadia\" Kevin MacLeod (incompetech.com)", "USUAN1100326",
            "Storey-Fisher", "David Nash", "Mattia Verga", "DevPoly3D", "creativecommons.org/licenses/by-sa/4.0/",
            "'Age of Wonder' by Scott Buckley - released under CC-BY 4.0. www.scottbuckley.com.au")) {
            assertTrue(name, name in page)
        }
        File("src/main/assets/musicbox/SOURCE.md").forEachLine { row ->
            if (row.firstOrNull()?.isDigit() == true && ". [" in row) {
                val url = row.substringAfter("](").substringBefore(')')
                assertTrue(url, url in page)
            }
        }
    }
}
