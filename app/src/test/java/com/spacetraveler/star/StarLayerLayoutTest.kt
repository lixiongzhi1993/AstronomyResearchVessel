package com.spacetraveler.star

import com.spacetraveler.blackhole.AccretionDiskLight
import com.spacetraveler.blackhole.BlackHoleGlowPaths
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.tan

/**
 * 星体层几何布局的回归锁。
 *
 * 重点卡三件事：**张角保真**（按眼睛距离算，不是按天球半径）、
 * **日冕对齐光球轮廓**、**日珥落在圆面边缘而不是圆面中央**。
 */
class StarLayerLayoutTest {

    private val oneDegreeRad = Math.toRadians(1.0)

    @Test
    fun `渲染半径等于 tan 半角乘眼睛距离`() {
        val distanceM = 14.0
        val halfAngle = Math.toRadians(25.0)
        val radius = StarLayerLayout.photosphereRadiusM(distanceM, halfAngle)
        assertEquals(tan(halfAngle) * distanceM, radius, 1e-9)
    }

    @Test
    fun `半角 25 度的 14 米距离上半径约 6_53 米`() {
        // 25° 的 tan = 0.4663；14 m × 0.4663 ≈ 6.53 m
        val radius = StarLayerLayout.photosphereRadiusM(14.0, Math.toRadians(25.0))
        assertEquals(6.53, radius, 0.02)
    }

    @Test
    fun `按天球半径算会明显偏小 —— 这就是必须传眼睛距离的原因`() {
        val halfAngle = Math.toRadians(25.0)
        val byEye = StarLayerLayout.photosphereRadiusM(14.3, halfAngle)
        val bySkySphere = StarLayerLayout.photosphereRadiusM(9.8, halfAngle)
        // 9.8 / 14.3 ≈ 0.69：小球在屏幕上会小掉三成
        assertTrue("按天球半径算的半径 $bySkySphere 没有明显小于按眼睛距离算的 $byEye", bySkySphere < byEye * 0.75)
    }

    @Test
    fun `日冕板的半边长让圆面对齐光球轮廓`() {
        val radius = 3.0
        val half = StarLayerLayout.coronaHalfSizeM(radius)
        // 贴图里的圆面半径 = 半边长 × DISC_EDGE_RATIO，必须等于光球半径
        assertEquals(radius, half * StarCorona.DISC_EDGE_RATIO, 1e-6)
        assertTrue("日冕板应该比光球大", half > radius)
    }

    @Test
    fun `黑洞的板把整个吸积盘装进贴图、阴影轮廓对齐光球`() {
        // 黑洞用引力透镜贴图（`createBlackHoleLensTexture`），阴影只占板半边的 0.28：
        // 板必须比日冕的大一圈，否则 8.5 R_s 的盘会被裁在贴图边界上（一条直边）。
        val radiusM = 2.0
        val blackHoleHalfSize =
            StarLayerLayout.coronaHalfSizeM(radiusM, BlackHoleGlowPaths.BAKED_EDGE_RATIO.toDouble())
        assertEquals(
            "阴影轮廓必须正好落在光球半径上",
            radiusM,
            blackHoleHalfSize * BlackHoleGlowPaths.BAKED_EDGE_RATIO,
            1e-9,
        )
        assertTrue(
            "黑洞的板必须比恒星日冕的板大（阴影只占 0.28 而不是 0.45）",
            blackHoleHalfSize > StarLayerLayout.coronaHalfSizeM(radiusM),
        )
        // 贴图能表达的碰撞参数上限 = 阴影（2.598 R_s）/ 0.28 ≈ 9.28 R_s，必须包住盘外缘
        val impactLimitRs = BlackHoleGlowPaths.SHADOW_RADIUS_RS / BlackHoleGlowPaths.BAKED_EDGE_RATIO
        assertTrue(
            "贴图必须装得下整个盘（上限 $impactLimitRs R_s vs 盘外缘 ${AccretionDiskLight.OUTER_RADIUS_RS} R_s）",
            impactLimitRs > AccretionDiskLight.OUTER_RADIUS_RS,
        )
    }

    @Test
    fun `日珥板贴在圆面边缘、并且朝外拱`() {
        val boards = StarLayerLayout.unitProminenceBoards(seed = 42L)
        assertEquals(StarLayerLayout.PROMINENCE_COUNT, boards.size)
        boards.forEach { board ->
            val centerRadius = kotlin.math.sqrt(board.centerX * board.centerX + board.centerY * board.centerY)
            // 板心 = 圆面半径 1 + 半边长 ⇒ 弧的基线（板内 v=0 的那条边）正好落在圆周上
            assertEquals(1f + board.halfSizeM, centerRadius, 1e-4f)
            assertTrue("板心落在圆面内部：$centerRadius", centerRadius > 1f)
            // 几何都在 z=0 平面上，Z 由实体位置与朝向给（见 StarLayerLayout 的文件头）
            assertEquals(0f, board.centerZ, 0f)
        }
    }

    @Test
    fun `日珥布局是确定性的`() {
        val first = StarLayerLayout.unitProminenceBoards(seed = 7L)
        val second = StarLayerLayout.unitProminenceBoards(seed = 7L)
        first.zip(second).forEach { (a, b) ->
            assertEquals(a.centerX, b.centerX, 0f)
            assertEquals(a.centerY, b.centerY, 0f)
            assertEquals(a.halfSizeM, b.halfSizeM, 0f)
        }
        // 换种子必须换布局，否则"每颗星的日珥位置一样"
        val other = StarLayerLayout.unitProminenceBoards(seed = 8L)
        assertTrue(
            "换种子后日珥落点没变",
            first.zip(other).any { (a, b) -> kotlin.math.abs(a.centerX - b.centerX) > 1e-4f },
        )
    }

    @Test
    fun `光球半径为 0 或负数时不会算出非法半径`() {
        assertTrue(StarLayerLayout.photosphereRadiusM(1.0, 0.0) == 0.0)
        // require 会拦下非正距离：这是"调用方把距离算错"的早期报警
        var threw = false
        try {
            StarLayerLayout.photosphereRadiusM(0.0, oneDegreeRad)
        } catch (expected: IllegalArgumentException) {
            threw = true
        }
        assertTrue("非正距离应当直接抛错，而不是静默产出 0", threw)
    }

    // ---- 摆位：天体位置由天球方向决定（2026-11-02 修正）----

    /** 窗心（Stage 坐标，米）：模拟器里前墙中心大致在这个量级。 */
    private val skyRoot = DoubleVec3(0.0, 2.0, -4.2)

    /** 眼睛：Stage 原点上方 1.6 m。 */
    private val eye = DoubleVec3(0.0, 1.6, 0.0)

    @Test
    fun `星球中心落在眼睛加上天球方向乘距离的位置`() {
        val direction = DoubleVec3(0.6, 0.0, -0.8)
        val placement =
            StarLayerLayout.placementOf(
                starStageDirection = direction,
                starDistanceM = 14.0,
                photosphereRadiusM = 3.0,
                skyRootWorldM = skyRoot,
                eyeWorldM = eye,
            )
        val expectedCenter = eye + direction * 14.0 - skyRoot
        assertEquals(expectedCenter.x, placement.photosphereCenterM.x, 1e-9)
        assertEquals(expectedCenter.y, placement.photosphereCenterM.y, 1e-9)
        assertEquals(expectedCenter.z, placement.photosphereCenterM.z, 1e-9)
    }

    @Test
    fun `公告板法线指向眼睛 —— 这就是完整日冕的判据`() {
        // 负责人 2026-11-02：光晕板心与摄像机两点连线必须垂直于板面。
        // 换任何天球方向，法线都必须等于"星球中心 → 眼睛"。
        val directions =
            listOf(
                DoubleVec3(0.0, 0.0, -1.0),
                DoubleVec3(1.0, 0.0, 0.0),
                DoubleVec3(0.0, 0.6, -0.8),
                DoubleVec3(-0.36, 0.48, 0.8),
            )
        directions.forEach { direction ->
            val placement =
                StarLayerLayout.placementOf(
                    starStageDirection = direction,
                    starDistanceM = 14.0,
                    photosphereRadiusM = 3.0,
                    skyRootWorldM = skyRoot,
                    eyeWorldM = eye,
                )
            val centerWorld = placement.photosphereCenterM + skyRoot
            val expectedNormal = (eye - centerWorld).normalized()
            assertTrue(
                "方向 $direction 的法线应为 $expectedNormal，实际 ${placement.billboardNormal}",
                placement.billboardNormal.distanceTo(expectedNormal) < 1e-9,
            )
            assertTrue("法线必须是单位向量", kotlin.math.abs(placement.billboardNormal.length() - 1.0) < 1e-9)
        }
    }

    @Test
    fun `日冕与日珥沿法线朝眼睛前移且不共面`() {
        val placement =
            StarLayerLayout.placementOf(
                starStageDirection = DoubleVec3(0.0, 0.0, -1.0),
                starDistanceM = 14.0,
                photosphereRadiusM = 3.0,
                skyRootWorldM = skyRoot,
                eyeWorldM = eye,
            )
        val normal = placement.billboardNormal
        val center = placement.photosphereCenterM
        val coronaDepth = DoubleVec3.dot(placement.coronaCenterM - center, normal)
        val prominenceDepth = DoubleVec3.dot(placement.prominenceCenterM - center, normal)
        assertTrue("日冕必须朝眼睛一侧：$coronaDepth", coronaDepth > 0.0)
        assertTrue("日珥必须比日冕更靠前：$prominenceDepth vs $coronaDepth", prominenceDepth > coronaDepth)
        assertEquals(3.0, placement.coronaHalfSizeM * StarCorona.DISC_EDGE_RATIO, 1e-9)
    }

    @Test
    fun `距离变远而半径不变时只改角径与球心，各层尺寸不动`() {
        val near =
            StarLayerLayout.placementOf(
                starStageDirection = DoubleVec3(0.0, 0.0, -1.0),
                starDistanceM = 14.0,
                photosphereRadiusM = 3.0,
                skyRootWorldM = skyRoot,
                eyeWorldM = eye,
            )
        val far =
            StarLayerLayout.placementOf(
                starStageDirection = DoubleVec3(0.0, 0.0, -1.0),
                starDistanceM = 56.0,
                photosphereRadiusM = 3.0,
                skyRootWorldM = skyRoot,
                eyeWorldM = eye,
            )
        // 半径与日冕板尺寸是"天体尺寸"，不随距离变 —— 抵达逼近只挪位置
        assertEquals(3.0, far.photosphereRadiusM, 1e-9)
        assertEquals(near.coronaHalfSizeM, far.coronaHalfSizeM, 1e-9)
        // 球心沿视线后移到 56 m 处（方向恒为 -Z；局部坐标要减天球球心）
        assertEquals(eye.z - 56.0 - skyRoot.z, far.photosphereCenterM.z, 1e-9)
        assertEquals("朝向不变（仍在正前方）", 1.0, far.billboardNormal.z, 1e-6)
    }

    @Test
    fun `位置用冻结的眼睛、朝向用实时的眼睛`() {
        val movedEye = DoubleVec3(eye.x + 1.0, eye.y, eye.z)
        val placement =
            StarLayerLayout.placementOf(
                starStageDirection = DoubleVec3(0.0, 0.0, -1.0),
                starDistanceM = 100.0,
                photosphereRadiusM = 3.0,
                skyRootWorldM = skyRoot,
                eyeWorldM = movedEye,
                positionEyeWorldM = eye,
            )
        // 球心按冻结眼算：玩家横移 1 m，天体在原地（角位置因此改变 ⇒ 视差）
        val expectedCenter = eye + DoubleVec3(0.0, 0.0, -100.0)
        assertEquals(0.0, placement.photosphereCenterM.distanceTo(expectedCenter - skyRoot), 1e-9)
        // 法线仍指向**当前**眼睛：公告板必须正对玩家，否则日冕会被看扁
        val fromCenterToMovedEye = movedEye - expectedCenter
        val expectedNormal = fromCenterToMovedEye.normalized()
        assertEquals(0.0, placement.billboardNormal.distanceTo(expectedNormal), 1e-9)
    }

    @Test
    fun `天球方向退化时退回正前方而不是算出 NaN`() {
        val placement =
            StarLayerLayout.placementOf(
                starStageDirection = DoubleVec3.ZERO,
                starDistanceM = 14.0,
                photosphereRadiusM = 3.0,
                skyRootWorldM = skyRoot,
                eyeWorldM = eye,
            )
        assertTrue("球心不能是 NaN", placement.photosphereCenterM.x.isFinite() && placement.photosphereCenterM.z.isFinite())
        assertEquals("正前方的星，法线朝 +Z（指回眼睛）", 1.0, placement.billboardNormal.z, 1e-6)
    }
}
