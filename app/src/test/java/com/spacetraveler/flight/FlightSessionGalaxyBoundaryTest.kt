package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「盘外边界」的会话层锁（需求 1b 的第二条产品触发条件）。
 *
 * 它只管一件事：**层级从"星系内"退回"团内虚空"**，而且必须保留团那一级
 * （否则 HUD 的四级链条会少一级，团内虚空会被显示成团外深空）。
 * "什么时候算飞出盘外"是 `GalacticOdometry.hasLeftDisk()` 的职责，在那一类里锁。
 */
class FlightSessionGalaxyBoundaryTest {

    /** 盘内的那颗恒星系：用来验"越界会清掉锁定目标"。 */
    private fun systemTarget() =
        WarpTarget(
            id = "sys:inner",
            name = "内圈恒星系",
            kind = WarpTargetKind.PLANETARY_SYSTEM,
            direction = Vec3(0f, 0f, -1f),
            distanceLightYears = 12.0,
            parentId = "galaxy:test",
        )

    @Test
    fun `飞出盘外把层级退回团内虚空并保留团`() {
        val session =
            FlightSession(
                initialLocation =
                    WarpLocation(clusterId = "cluster:test", galaxyId = "galaxy:test", systemId = "sys:inner"),
            )
        assertTrue(session.crossGalaxyBoundary(null))
        assertEquals(
            "只掉星系这一级：团要保留，恒星系要清掉",
            WarpLocation(clusterId = "cluster:test"),
            session.location,
        )
        assertEquals("HUD 文案应是团内虚空", "团内虚空", session.location.describe())
    }

    @Test
    fun `本来就不在星系内时是空操作`() {
        val session = FlightSession(initialLocation = WarpLocation(clusterId = "cluster:test"))
        assertFalse("没有星系可离开", session.crossGalaxyBoundary(null))
        assertEquals(WarpLocation(clusterId = "cluster:test"), session.location)
    }

    @Test
    fun `越界清掉锁定目标与落点`() {
        val target = systemTarget()
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(target)),
                initialLocation = WarpLocation(clusterId = "cluster:test", galaxyId = "galaxy:test"),
            )
        assertTrue(session.lockTarget(target))
        assertNotNull("锁定之后必须有目标", session.warpTarget())

        assertTrue(session.crossGalaxyBoundary(null))
        assertNull("盘外没有可继续飞的目标", session.warpTarget())
        assertNull("盘外的落点必须清掉", session.lastLanding)
    }

    @Test
    fun `重复调用幂等`() {
        val session =
            FlightSession(initialLocation = WarpLocation(clusterId = "cluster:test", galaxyId = "galaxy:test"))
        assertTrue(session.crossGalaxyBoundary(null))
        assertFalse("第二次已经没有星系可离开", session.crossGalaxyBoundary(null))
        assertEquals(WarpLocation(clusterId = "cluster:test"), session.location)
    }
}
