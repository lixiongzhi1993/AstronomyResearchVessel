package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 航点放置与飞船贴天体（需求第 6、9、10 条）的回归锁。
 *
 * 锁四件事：
 * 1. 微波背景不能建航点；
 * 2. 高于行星系的层级只能把航点贴在结构表面；
 * 3. 行星系里靠近天体表面（3 cm 内）自动吸附，否则自由放置并夹进立方体；
 * 4. 飞船标志在天体放大过程中贴到对应经纬度。
 */
class ImmersiveWaypointTest {

    private val params = ImmersiveChartParams.DEFAULT

    private fun structure(
        tier: ImmersiveTier,
        centerM: Vec3 = Vec3.ZERO,
        radiusM: Double = 0.05,
        id: String = tier.name.lowercase(),
    ): ImmersiveStructure = ImmersiveStructure(
        id = id,
        tier = tier,
        name = tier.displayName,
        centerM = centerM,
        radiusM = radiusM,
    )

    @Test
    fun `微波背景不能创建航点`() {
        assertFalse(ImmersiveWaypointPlacement.canCreate(ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND))
        assertNull(
            ImmersiveWaypointPlacement.begin(
                structure(ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND),
                params,
            ),
        )
    }

    @Test
    fun `除微波背景外每一层都能创建航点`() {
        for (tier in ImmersiveTier.entries) {
            if (tier == ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND) continue
            assertTrue("$tier 应该能建航点", ImmersiveWaypointPlacement.canCreate(tier))
        }
    }

    @Test
    fun `高于行星系的层级只能贴在结构表面`() {
        assertTrue(ImmersiveWaypointPlacement.requiresStructureSurface(ImmersiveTier.OBSERVABLE_UNIVERSE))
        assertTrue(ImmersiveWaypointPlacement.requiresStructureSurface(ImmersiveTier.GALAXY_CLUSTER))
        assertTrue(ImmersiveWaypointPlacement.requiresStructureSurface(ImmersiveTier.GALAXY))
        assertFalse(ImmersiveWaypointPlacement.requiresStructureSurface(ImmersiveTier.PLANETARY_SYSTEM))
        assertFalse(ImmersiveWaypointPlacement.requiresStructureSurface(ImmersiveTier.CELESTIAL_BODY))
    }

    @Test
    fun `星系团航点起始点在结构表面`() {
        val cluster = structure(ImmersiveTier.GALAXY_CLUSTER, centerM = Vec3(0.2f, 0.1f, 0.3f), radiusM = 0.05)
        val draft = ImmersiveWaypointPlacement.begin(cluster, params)!!
        assertEquals(ImmersiveWaypointAttachment.STRUCTURE_SURFACE, draft.attachment)
        assertEquals(cluster.id, draft.hostId)
        assertEquals(0.05, (draft.positionM - cluster.centerM).length().toDouble(), 1e-6)
    }

    @Test
    fun `拖动星系团航点会被投影回结构表面`() {
        val cluster = structure(ImmersiveTier.GALAXY_CLUSTER, radiusM = 0.05)
        val draft = ImmersiveWaypointPlacement.begin(cluster, params)!!
        val moved = ImmersiveWaypointPlacement.dragTo(
            draft = draft,
            targetM = Vec3(1f, 0f, 0f),
            params = params,
            hostStructure = cluster,
        )
        assertEquals(ImmersiveWaypointAttachment.STRUCTURE_SURFACE, moved.attachment)
        assertEquals(0.05f, moved.positionM.x, 1e-6f)
        assertEquals(0.0f, moved.positionM.y, 1e-6f)
        assertEquals(0.0f, moved.positionM.z, 1e-6f)
    }

    @Test
    fun `行星系航点起始是自由悬浮 可以夹进立方体`() {
        val system = structure(ImmersiveTier.PLANETARY_SYSTEM, centerM = Vec3(0.1f, 0f, 0.2f))
        val draft = ImmersiveWaypointPlacement.begin(system, params)!!
        assertEquals(ImmersiveWaypointAttachment.FREE, draft.attachment)

        val moved = ImmersiveWaypointPlacement.dragTo(
            draft = draft,
            targetM = Vec3(5f, 0f, 0f),
            params = params,
            hostStructure = system,
        )
        assertEquals(ImmersiveWaypointAttachment.FREE, moved.attachment)
        assertNull(moved.hostId)
        assertEquals(params.cubeHalfEdgeM.toFloat(), moved.positionM.x, 1e-6f)
    }

    @Test
    fun `靠近天体表面三厘米内自动吸附`() {
        val system = structure(ImmersiveTier.PLANETARY_SYSTEM, centerM = Vec3.ZERO, radiusM = 0.2)
        val body = structure(ImmersiveTier.CELESTIAL_BODY, centerM = Vec3(0.3f, 0f, 0f), radiusM = 0.1)
        val draft = ImmersiveWaypointPlacement.begin(system, params)!!

        val nearSurface = Vec3(0.3f + 0.1f + 0.02f, 0f, 0f)
        val snapped = ImmersiveWaypointPlacement.dragTo(
            draft = draft,
            targetM = nearSurface,
            params = params,
            hostStructure = system,
            body = body,
        )
        assertEquals(ImmersiveWaypointAttachment.BODY_SURFACE, snapped.attachment)
        assertEquals(body.id, snapped.hostId)
        assertEquals(0.1, (snapped.positionM - body.centerM).length().toDouble(), 1e-5)
    }

    @Test
    fun `离天体表面太远则保持自由`() {
        val system = structure(ImmersiveTier.PLANETARY_SYSTEM)
        val body = structure(ImmersiveTier.CELESTIAL_BODY, centerM = Vec3(0.3f, 0f, 0f), radiusM = 0.05)
        val draft = ImmersiveWaypointPlacement.begin(system, params)!!

        val far = Vec3(0.3f + 0.05f + 0.04f, 0f, 0f)
        val free = ImmersiveWaypointPlacement.dragTo(
            draft = draft,
            targetM = far,
            params = params,
            hostStructure = system,
            body = body,
        )
        assertEquals(ImmersiveWaypointAttachment.FREE, free.attachment)
    }

    @Test
    fun `确认草稿会把黄色小球变成正式航点`() {
        val system = structure(ImmersiveTier.PLANETARY_SYSTEM)
        val draft = ImmersiveWaypointPlacement.begin(system, params)!!
        val waypoint = draft.confirm(id = "w1", name = "航点 1", coordinatesLabel = "坐标")
        assertEquals("w1", waypoint.id)
        assertEquals(ImmersiveWaypointAttachment.FREE, waypoint.attachment)
        assertEquals(draft.positionM, waypoint.positionM)
    }

    @Test
    fun `飞船标志在未选中时与小球重合 选中后贴到经纬度`() {
        val body = structure(
            ImmersiveTier.CELESTIAL_BODY,
            centerM = Vec3(0.1f, 0.2f, 0.3f),
            radiusM = 0.2,
        )
        val latitude = PI / 6.0
        val longitude = PI / 3.0

        val atCenter = ImmersiveShipOnBody.markerPosition(body, latitude, longitude, attachFraction = 0.0)
        assertEquals(body.centerM, atCenter)

        val onSurface = ImmersiveShipOnBody.markerPosition(body, latitude, longitude, attachFraction = 1.0)
        val expected = ImmersiveGeometry.surfacePoint(body.centerM, body.radiusM, latitude, longitude)
        assertEquals(expected.x, onSurface.x, 1e-6f)
        assertEquals(expected.y, onSurface.y, 1e-6f)
        assertEquals(expected.z, onSurface.z, 1e-6f)

        val halfway = ImmersiveShipOnBody.markerPosition(body, latitude, longitude, attachFraction = 0.5)
        assertEquals(0.1, (halfway - body.centerM).length().toDouble(), 1e-6)
    }

    @Test
    fun `由飞船位置反算天体经纬度`() {
        val body = structure(ImmersiveTier.CELESTIAL_BODY, radiusM = 0.2)
        val point = ImmersiveGeometry.surfacePoint(body.centerM, body.radiusM, 0.3, -0.4)
        val coordinate = ImmersiveShipOnBody.latitudeLongitudeOf(body, point)
        assertNotNull(coordinate)
        assertEquals(0.3, coordinate!!.latitudeRad, 1e-5)
        assertEquals(-0.4, coordinate.longitudeRad, 1e-5)
    }

    @Test
    fun `飞船在天体表面一厘米内才算落在天体上`() {
        val body = structure(ImmersiveTier.CELESTIAL_BODY, radiusM = 0.2)
        assertTrue(ImmersiveShipOnBody.isShipOnBody(body, Vec3(0.205f, 0f, 0f)))
        assertFalse(ImmersiveShipOnBody.isShipOnBody(body, Vec3(0.22f, 0f, 0f)))
        assertTrue(abs(ImmersiveShipOnBody.ON_SURFACE_TOLERANCE_M - 0.01) < 1e-9)
    }
}
