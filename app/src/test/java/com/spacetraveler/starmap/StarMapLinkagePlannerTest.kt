package com.spacetraveler.starmap

import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 联动序列的**纯逻辑**（ADR-0028 D2）。
 *
 * 钉住的是"该播哪几段、缩到哪、跳过什么"：这些判据以前只能靠模拟器上看一眼，
 * 现在必须能在 JVM 上逐条说清。画面好不好看仍属于模拟器 / 真机的事。
 */
class StarMapLinkagePlannerTest {

    private val nearPgc = 7
    private val farPgc = 9
    private val nearPosition = ChartVector(0.5, 0.0, 0.0)
    private val farPosition = ChartVector(100.0, 0.0, 0.0)

    private val catalog = ChartCatalog(
        groups = listOf(
            GalaxyGroupRecord(nearPgc, memberCount = 100, positionMpc = nearPosition),
            GalaxyGroupRecord(farPgc, memberCount = 100, positionMpc = farPosition),
        ),
        linkFrom = IntArray(0),
        linkTo = IntArray(0),
    )

    private fun viewOn(focusMpc: ChartVector, viewRadiusMpc: Double) = StarMapView(
        focusMpc = focusMpc,
        viewRadiusMpc = viewRadiusMpc,
        yawRadians = 0.0,
        pitchRadians = 0.0,
    )

    private fun waypointOfCluster(pgc: Int) = StarMapWaypoint(
        id = StarMapTargets.clusterIdOf(pgc),
        tier = StarMapWaypointTier.GALAXY_CLUSTER,
        worldMpc = catalog.groupOf(pgc)?.positionMpc ?: ChartVector.ZERO,
    )

    private fun waypointOfSystem(pgc: Int, ordinal: Int): StarMapWaypoint {
        val group = catalog.groupOf(pgc) ?: error("测试星表缺群 $pgc")
        val star = ChartStarField.headStars(pgc, ordinal + 1)[ordinal]
        return StarMapWaypoint(
            id = StarMapTargets.systemIdOf(pgc, ordinal),
            tier = StarMapWaypointTier.PLANETARY_SYSTEM,
            worldMpc = group.positionMpc + star.offsetMpc,
        )
    }

    // ------------------------------------------------------------------ LCA

    /** 不同群 ⇒ 宇宙；同群不同行星系 ⇒ 团；同群同系 ⇒ 行星系；起点未知 ⇒ 不判。 */
    @Test
    fun `公共父结构三档`() {
        val shipInNearCluster = StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, nearPgc)
        assertEquals(
            StarMapCommonParent.UNIVERSE,
            StarMapLinkagePlanner.commonParentOf(shipInNearCluster, waypointOfCluster(farPgc)),
        )

        val shipInNearSystem = StarMapStructureRef(
            StarMapStructureRef.Kind.PLANETARY_SYSTEM,
            nearPgc,
            starIndex = 0,
        )
        assertEquals(
            StarMapCommonParent.GALAXY_CLUSTER,
            StarMapLinkagePlanner.commonParentOf(shipInNearSystem, waypointOfSystem(nearPgc, 1)),
        )
        assertEquals(
            StarMapCommonParent.PLANETARY_SYSTEM,
            StarMapLinkagePlanner.commonParentOf(shipInNearSystem, waypointOfSystem(nearPgc, 0)),
        )
        assertNull(StarMapLinkagePlanner.commonParentOf(null, waypointOfCluster(nearPgc)))
    }

    /** 层级降级链：`systemId` 不在星图里（开局 `"Sol"`）时用能解析的 galaxy。 */
    @Test
    fun `飞船结构按最深可解析层级降级`() {
        val ref = StarMapLinkagePlanner.structureOfLocation(
            WarpLocation(
                clusterId = StarMapTargets.clusterIdOf(nearPgc),
                galaxyId = StarMapTargets.galaxyIdOf(nearPgc),
                systemId = "Sol",
            ),
        )
        assertNotNull(ref)
        assertEquals(StarMapStructureRef.Kind.GALAXY, ref!!.kind)
        assertEquals(nearPgc, ref.pgc)
        assertNull(StarMapLinkagePlanner.structureOfLocation(WarpLocation(systemId = "Sol")))
    }

    // ------------------------------------------------------------- 缩小判据

    /** `r_now < r_out × 0.98` 才缩；已经够粗 / 没有缩小目标都不缩。 */
    @Test
    fun `缩小判据带百分之二容差`() {
        val target = 10.0
        assertTrue(StarMapLinkagePlanner.needsZoomOut(1.0, target))
        assertTrue(!StarMapLinkagePlanner.needsZoomOut(target * 0.985, target))
        assertTrue(!StarMapLinkagePlanner.needsZoomOut(target, target))
        assertTrue(!StarMapLinkagePlanner.needsZoomOut(1.0, null))
        assertTrue(!StarMapLinkagePlanner.needsZoomOut(0.0, target))
    }

    /** 跨团取景比例是几何常量：约 1.169（壳 × 1.10、标志贴 97% 边界）。 */
    @Test
    fun `跨团取景比例约一点一六九`() {
        assertEquals(1.169, StarMapLinkagePlanner.crossClusterFitPerDistance(), 0.001)
        assertEquals(
            100.0 * StarMapLinkagePlanner.crossClusterFitPerDistance(),
            StarMapLinkagePlanner.crossClusterFitRadiusMpc(100.0),
            1e-9,
        )
    }

    // --------------------------------------------------------------- 段列表

    /** 跨团：从行星系尺度触发 ⇒ 四段齐全。 */
    @Test
    fun `跨团从细尺度触发是四段`() {
        val goal = StarMapLinkageGoal(
            waypoint = waypointOfCluster(farPgc),
            zoomOutRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC,
            frameRadiusMpc = StarMapLinkagePlanner.crossClusterFitRadiusMpc(
                (waypointOfCluster(farPgc).worldMpc - nearPosition).length(),
            ),
        )
        val stages = StarMapLinkagePlanner.stagesOf(viewOn(nearPosition, 1e-7), goal)
        assertEquals(
            listOf(
                StarMapLinkageStage.ZOOM_OUT,
                StarMapLinkageStage.PAN,
                StarMapLinkageStage.FRAME,
                StarMapLinkageStage.LOCK,
            ),
            stages,
        )
    }

    /** 已经够粗（= 开局尺度）⇒ 不缩小，直接平移 + 取景。 */
    @Test
    fun `已经够粗时跳过缩小段`() {
        val goal = StarMapLinkageGoal(
            waypoint = waypointOfCluster(farPgc),
            zoomOutRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC,
            frameRadiusMpc = 500.0,
        )
        val stages = StarMapLinkagePlanner.stagesOf(viewOn(nearPosition, StarMapView.HOME_VIEW_RADIUS_MPC), goal)
        assertEquals(
            listOf(StarMapLinkageStage.PAN, StarMapLinkageStage.FRAME, StarMapLinkageStage.LOCK),
            stages,
        )
    }

    /** 缩小目标与取景目标几乎相等（< 5% 对数）⇒ 并进取景，不"缩出去又缩回来"。 */
    @Test
    fun `缩小与取景接近时并进取景`() {
        val goal = StarMapLinkageGoal(
            waypoint = waypointOfCluster(farPgc),
            zoomOutRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC,
            frameRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC * 0.98,
        )
        val stages = StarMapLinkagePlanner.stagesOf(viewOn(nearPosition, 1e-7), goal)
        assertTrue(StarMapLinkageStage.ZOOM_OUT !in stages)
        assertEquals(
            listOf(StarMapLinkageStage.PAN, StarMapLinkageStage.FRAME, StarMapLinkageStage.LOCK),
            stages,
        )
    }

    /** 取景半径算不出来（结构查不到）⇒ 只有平移 + 锁定，不能凭空取景。 */
    @Test
    fun `没有取景半径时不排取景段`() {
        val goal = StarMapLinkageGoal(
            waypoint = waypointOfCluster(farPgc),
            zoomOutRadiusMpc = null,
            frameRadiusMpc = null,
        )
        assertEquals(
            listOf(StarMapLinkageStage.PAN, StarMapLinkageStage.LOCK),
            StarMapLinkagePlanner.stagesOf(viewOn(nearPosition, 1.0), goal),
        )
    }

    // ------------------------------------------------------------- 每段动画

    /** 缩小段：焦点不动、视半径到 `r_out`、段名是 ZOOM_OUT。 */
    @Test
    fun `缩小段只改视半径`() {
        val view = viewOn(nearPosition, 1e-7)
        val goal = StarMapLinkageGoal(
            waypoint = waypointOfCluster(farPgc),
            zoomOutRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC,
        )
        val motion = StarMapLinkagePlanner.motionFor(StarMapLinkageStage.ZOOM_OUT, view, goal)
        assertNotNull(motion)
        assertEquals(StarMapLinkageStage.ZOOM_OUT, motion!!.stage)
        assertEquals(view.focusMpc, motion.focusToMpc)
        assertEquals(StarMapView.HOME_VIEW_RADIUS_MPC, motion.radiusToMpc, 0.0)
    }

    /** 焦点已经在航点上（< 2% 视半径）⇒ 平移段跳过。 */
    @Test
    fun `焦点已在航点上时跳过平移`() {
        val view = viewOn(nearPosition, 1.0)
        val goal = StarMapLinkageGoal(
            waypoint = StarMapWaypoint(
                id = StarMapTargets.clusterIdOf(nearPgc),
                tier = StarMapWaypointTier.GALAXY_CLUSTER,
                worldMpc = nearPosition + ChartVector(0.001, 0.0, 0.0),
            ),
        )
        assertNull(StarMapLinkagePlanner.motionFor(StarMapLinkageStage.PAN, view, goal))
    }

    /** 视半径已经在取景半径上（< 2% 对数）⇒ 取景段跳过。 */
    @Test
    fun `视半径已在取景半径上时跳过取景`() {
        val view = viewOn(farPosition, 0.1)
        val goal = StarMapLinkageGoal(
            waypoint = waypointOfCluster(farPgc),
            frameRadiusMpc = 0.1 * 1.01,
        )
        assertNull(StarMapLinkagePlanner.motionFor(StarMapLinkageStage.FRAME, view, goal))
    }

    /** 锁定段没有动画（它是"圈变绿"的状态变化）。 */
    @Test
    fun `锁定段没有动画`() {
        val goal = StarMapLinkageGoal(waypoint = waypointOfCluster(nearPgc))
        assertNull(StarMapLinkagePlanner.motionFor(StarMapLinkageStage.LOCK, StarMapView.HOME, goal))
    }

    // ------------------------------------------------------------- 取景半径

    /**
     * 跨团取景：`r_fit = 1.169 × |S − W|`，且不低于目标结构自己的取景半径、不超过开局视半径。
     */
    @Test
    fun `跨团取景按飞船与目标的距离`() {
        val waypoint = waypointOfCluster(farPgc)
        val distance = (waypoint.worldMpc - nearPosition).length()
        val fit = StarMapLinkagePlanner.frameRadiusMpc(
            catalog = catalog,
            waypoint = waypoint,
            shipWorldMpc = nearPosition,
            parent = StarMapCommonParent.UNIVERSE,
        )
        assertNotNull(fit)
        assertEquals(StarMapLinkagePlanner.crossClusterFitRadiusMpc(distance), fit!!, 1e-6)
        assertTrue(fit <= StarMapView.HOME_VIEW_RADIUS_MPC)
    }

    /** 非跨团：用目标结构自己的取景半径（团在这里是 ~1 Mpc 量级），不套跨团公式。 */
    @Test
    fun `同团取景用结构自己的半径`() {
        val waypoint = waypointOfCluster(nearPgc)
        val structural = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, nearPgc),
            waypoint.worldMpc,
        )
        val fit = StarMapLinkagePlanner.frameRadiusMpc(
            catalog = catalog,
            waypoint = waypoint,
            shipWorldMpc = nearPosition,
            parent = StarMapCommonParent.GALAXY_CLUSTER,
        )
        assertNotNull(fit)
        assertEquals(structural!!, fit!!, 1e-9)
    }

    /** 跨团且飞船位置未知（标记隐藏）：退回结构取景，不能用不存在的距离算 r_fit。 */
    @Test
    fun `跨团但没有飞船位置时退回结构取景`() {
        val waypoint = waypointOfCluster(farPgc)
        val structural = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, farPgc),
            waypoint.worldMpc,
        )
        val fit = StarMapLinkagePlanner.frameRadiusMpc(
            catalog = catalog,
            waypoint = waypoint,
            shipWorldMpc = null,
            parent = StarMapCommonParent.UNIVERSE,
        )
        assertEquals(structural, fit)
    }
}
