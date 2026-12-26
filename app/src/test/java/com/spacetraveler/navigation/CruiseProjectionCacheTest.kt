package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.systemBodyTargetsOf
import org.junit.Assert.*
import org.junit.Test

class CruiseProjectionCacheTest {
    private val cache = CruiseProjectionCache()
    private val sol = SolarSystem.SYSTEM
    private val position = SystemCruiseState(.5, 0.0, .84)
    private val direction = Vec3.FORWARD

    @Test fun identicalPoseReusesBothListsAndMatchesFreshProjection() {
        val first = cache.project(sol, position, direction)
        val second = cache.project(sol, position.copy(), direction.copy())
        val direct = SystemSkyFromCruise.bodiesOf(sol, position, direction)
        assertEquals(direct, second.bodies)
        assertSame(first.bodies, second.bodies)
        val targets = first.targetsFor(first.bodies)
        assertEquals(systemBodyTargetsOf(sol, direct, position.distanceToStarAu()), targets)
        assertSame(targets, second.targetsFor(second.bodies))
    }

    @Test fun subFloatMotionAndDirectionAndSameIdReplacementInvalidate() {
        val first = cache.project(sol, position, direction)
        val shifted = position.copy(xAu = position.xAu + 1e-11)
        assertEquals(position.positionAu(), shifted.positionAu())
        val moved = cache.project(sol, shifted, direction)
        assertNotSame(first, moved)
        assertEquals(SystemSkyFromCruise.bodiesOf(sol, shifted, direction), moved.bodies)
        val reversed = cache.project(sol, shifted, -direction)
        assertNotSame(moved, reversed)
        assertNotSame(reversed, cache.project(sol.copy(), shifted, -direction))
    }

    @Test fun alteredBodyListCannotPoisonNormalTargets() {
        val p = cache.project(sol, position, direction)
        val ordinary = p.targetsFor(p.bodies)
        val shifted = p.bodies.map { it.copy(direction = -it.direction) }
        val targets = p.targetsFor(shifted)
        assertNotEquals(ordinary, targets)
        assertEquals(systemBodyTargetsOf(sol, shifted, position.distanceToStarAu()), targets)
        assertSame(ordinary, p.targetsFor(p.bodies))
    }
}
