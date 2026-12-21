package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 联动取景半径（纯函数）。
 *
 * 需求原文的判据是："星图放大到此结构边界任意一点触及星图显示边界时则停止放大"
 * ——因为锁定的目标往往**不在结构中心**。所以视半径 = 结构上离瞄准点最远的那一点，
 * 而不是结构的半径本身。这里逐级钉住这条。
 */
class StarMapFramingTest {

    private val pgc = 7
    private val groupPosition = ChartVector(0.5, 0.0, 0.0)
    private val catalog = ChartCatalog(
        groups = listOf(GalaxyGroupRecord(pgc, memberCount = 100, positionMpc = groupPosition)),
        linkFrom = IntArray(0),
        linkTo = IntArray(0),
    )

    // -------------------------------------------------------------- 团半径

    /** 富团 ≈ Abell 半径；稀疏散群落到下限，不会缩成一个点。 */
    @Test
    fun `团半径由成员数立方根给出`() {
        assertEquals(StarMapFraming.ABELL_RADIUS_MPC, StarMapFraming.clusterRadiusMpc(1000), 1e-9)
        // Ngal 只有 1 个 ⇒ 按 1000^(−1/3) 外推会掉到 0.21 Mpc，被下限兜住
        assertEquals(StarMapFraming.MIN_CLUSTER_RADIUS_MPC, StarMapFraming.clusterRadiusMpc(1), 1e-9)
        assertEquals(StarMapFraming.MIN_CLUSTER_RADIUS_MPC, StarMapFraming.clusterRadiusMpc(0), 1e-9)
        // 单调：成员越多，团越大
        assertTrue(StarMapFraming.clusterRadiusMpc(500) > StarMapFraming.clusterRadiusMpc(50))
    }

    // -------------------------------------------------------------- 团取景

    /**
     * 瞄准点在团中心：视半径 ≈ (团半径 × 取景余量)，并且**仍然落在团档**。
     *
     * 落在团档这一条很关键：视半径一旦跨过星系分界，点云会从"全宇宙的团"换成
     * "这一颗星系的盘"，画面层级自己跳了一档。
     */
    @Test
    fun `瞄准团中心时按团半径取景且不跨档`() {
        val radius = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, pgc),
            groupPosition,
        )
        assertNotNull(radius)
        val expected = StarMapFraming.clusterRadiusMpc(100) * StarMapFraming.FRAME_MARGIN
        assertEquals(expected, radius!!, 1e-9)
        assertTrue(radius > StarMapScale.GALAXY_VIEW_MPC)
        assertEquals(StarMapLevel.CLUSTER_REGION, StarMapScale.level(radius))
    }

    /**
     * 瞄准点偏离团心：视半径必须把**离瞄准点最远的那一侧**也装进来。
     *
     * 这就是需求里"锁定目标不是团正中心、团也不是规则球形"那条；只按团半径取景
     * 会把另一侧裁掉。
     */
    @Test
    fun `瞄准点偏离团心时把远侧也装进来`() {
        val centered = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, pgc),
            groupPosition,
        )!!
        val offCenter = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, pgc),
            groupPosition + ChartVector(0.5, 0.0, 0.0),
        )!!
        assertTrue(offCenter > centered)
        val expected = (0.5 + StarMapFraming.clusterRadiusMpc(100)) * StarMapFraming.FRAME_MARGIN
        assertEquals(expected, offCenter, 1e-9)
    }

    /** 稀疏散群取景不得掉进星系档（下限由星系分界 × 1.02 给出）。 */
    @Test
    fun `稀疏团的取景半径不低于星系分界`() {
        val tiny = ChartCatalog(
            groups = listOf(GalaxyGroupRecord(11, memberCount = 2, positionMpc = ChartVector(3.0, 0.0, 0.0))),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )
        val radius = StarMapFraming.framingRadiusMpc(
            tiny,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, 11),
            ChartVector(3.0, 0.0, 0.0),
        )!!
        assertTrue(radius > StarMapScale.GALAXY_VIEW_MPC)
        assertEquals(StarMapLevel.CLUSTER_REGION, StarMapScale.level(radius))
    }

    // -------------------------------------------------------------- 星系取景

    /** 星系取景落在星系档：大于行星系分界、小于等于团档分界。 */
    @Test
    fun `星系取景落在星系档`() {
        val radius = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY, pgc),
            groupPosition,
        )!!
        assertTrue(radius > StarMapScale.SYSTEM_VIEW_MPC)
        assertTrue(radius <= StarMapScale.GALAXY_VIEW_MPC)
        assertEquals(StarMapLevel.GALAXY, StarMapScale.level(radius))
    }

    /** 瞄准点离盘心越远，取景半径越大（盘的另一侧要装进来）。 */
    @Test
    fun `星系取景随偏离盘心增大`() {
        val atCenter = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY, pgc),
            groupPosition,
        )!!
        val offCenter = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.GALAXY, pgc),
            groupPosition + ChartVector(0.05, 0.0, 0.0),
        )!!
        assertTrue(offCenter > atCenter)
    }

    // ------------------------------------------------------------ 行星系取景

    /** 行星系取景装得下最外层天体，且不超出"星系内的放大上限"。 */
    @Test
    fun `行星系取景装下最外层天体`() {
        val system = ChartPlanetarySystem.of(pgc, 0)
        val star = ChartStarField.headStars(pgc, 1).first()
        val starWorld = groupPosition + star.offsetMpc
        val radius = StarMapFraming.framingRadiusMpc(
            catalog,
            StarMapStructureRef(StarMapStructureRef.Kind.PLANETARY_SYSTEM, pgc, 0),
            starWorld,
        )!!
        val outermost = system.outerRadiusAu() * StarMapScale.MPC_PER_AU * StarMapScale.SYSTEM_FRAME_MARGIN
        assertTrue(radius >= outermost * 0.999)
        assertTrue(radius >= StarMapScale.MIN_VIEW_MPC)
        assertTrue(radius <= StarMapScale.SYSTEM_VIEW_MPC * 4.0)
    }

    /** 查不到的群 / 越界的行星系序号：返回 null（调用方保持当前视半径，不乱放大）。 */
    @Test
    fun `结构查不到时返回空`() {
        assertNull(
            StarMapFraming.framingRadiusMpc(
                catalog,
                StarMapStructureRef(StarMapStructureRef.Kind.GALAXY, 999999),
                ChartVector.ZERO,
            ),
        )
        assertNull(
            StarMapFraming.framingRadiusMpc(
                catalog,
                StarMapStructureRef(StarMapStructureRef.Kind.PLANETARY_SYSTEM, pgc, 99_999),
                groupPosition,
            ),
        )
    }

    /** 读数可用（日志每段联动都会打一行）。 */
    @Test
    fun `描述可用`() {
        assertTrue(StarMapFraming.describe(StarMapStructureRef(StarMapStructureRef.Kind.GALAXY, 42)).isNotEmpty())
        assertTrue(
            StarMapFraming.describe(
                StarMapStructureRef(StarMapStructureRef.Kind.PLANETARY_SYSTEM, 42, 3),
            ).isNotEmpty(),
        )
    }
}
