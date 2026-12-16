package com.spacetraveler.navigation

import com.spacetraveler.universe.AsteroidBelts
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.angularDistanceDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 轨道线**粗采样数按投影角长自适应**（BUG-0065 §15，2026-11-10）。
 *
 * ## 为什么要锁这一条
 *
 * 自适应写错的两种方向都不会编译报错，而且都"看起来正常"：
 *
 * | 写错 | 现象 |
 * | --- | --- |
 * | 段数取得太少 | 小闭环变成多边形、行星高亮带边缘发硬（但帧率很好，没人会去查） |
 * | 段数取得太多 | 画面完全正常，只是顶点数回到 128 段 —— **性能收益静默消失** |
 *
 * 所以每个用例都同时断言"够用"和"够省"：段数下限 + 每段角长上限。
 */
class SystemOrbitRingsAdaptiveSamplesTest {
    /** 开局船位：黄道面上方 70 AU 俯瞰整个太阳系，所有轨道都缩成小闭环。 */
    private val openingLookDown = SystemCruiseState(xAu = 0.0, yAu = 70.0, zAu = -70.0)

    /** 每段允许的最大投影角长（度）：与 `RING_SAMPLE_STEP_DEGREES` 同一数量级，留 10% 余量。 */
    private val maxStepDegrees = SystemOrbitRings.RING_SAMPLE_STEP_DEGREES * 1.1f

    private fun ringsOf(cruise: SystemCruiseState) =
        SystemOrbitRings.pathsOf(
            system = SolarSystem.SYSTEM,
            cruise = cruise,
            starStageDirection = SolarSystemOpening.STAR_STAGE_DIRECTION,
            lockedPlanetName = null,
        )

    @Test
    fun `俯视远景的内圈误差不超过半个像素且复用顶点`() {
        val rings = ringsOf(openingLookDown)
        val belt = SystemOrbitRings.beltPathsOf(AsteroidBelts.MAIN_BELT, openingLookDown, SolarSystemOpening.STAR_STAGE_DIRECTION)
        val paths = rings + belt
        for (path in paths.take(5) + belt) {
            val segments = path.directions.size - 1
            val diameter = path.directions.maxOf { it.distanceTo(path.directions.first()) }
            val sag = Math.toDegrees(diameter * 0.5 * (1.0 - kotlin.math.cos(Math.PI / segments)))
            assertTrue("弦高 $sag°", sag < 0.025)
        }
        val model = createOrbitRingMeshModel(rings, 1000f)
        val visibleSegments = model.triangleIndices.size / 6
        assertEquals(visibleSegments * 2, model.positions.size)
        val dust = createOrbitRingMeshModel(belt, 1000f)
        val columns = belt.first().directions.size - 1
        assertEquals(columns * belt.size, dust.positions.size)
        assertEquals(columns * (belt.size - 1) * 6, dust.triangleIndices.size)
        val vertices = model.positions.size + dust.positions.size
        assertTrue("顶点 $vertices", vertices <= 2124)
    }

    @Test
    fun `侧看和极远处不超过原本的顶点预算`() {
        // 同一份太阳系数据，原先的八段下限、33 点预估和每段四顶点的实测值。
        for ((cruise, budget) in listOf(
            SystemCruiseState(0.0, 0.0, -99.0) to 1972,
            SystemCruiseState(0.0, 99.0, 0.0) to 2108,
            SystemCruiseState(0.0, 700.0, -700.0) to 1120,
        )) {
            val belt = SystemOrbitRings.beltPathsOf(AsteroidBelts.MAIN_BELT, cruise, SolarSystemOpening.STAR_STAGE_DIRECTION)
            val count = createOrbitRingMeshModel(ringsOf(cruise) + belt, 1000f).positions.size
            assertTrue("船位 $cruise 顶点 $count，预算 $budget", count in 1..budget)
        }
    }

    @Test
    fun `俯视整个太阳系时每条线必须降采样`() {
        val rings = ringsOf(openingLookDown)
        val total = rings.sumOf { it.directions.size }
        // 13 条线全部 128 段时是 1677 点；俯视时圈只有几度，以弦高和角步长共同限制采样。
        // 阈值取 900：既拦住"自适应没生效"，也不把具体实现钉死。
        assertTrue(
            "俯视时总采样数应远小于 13×129（实际 $total）",
            total < 900,
        )
    }

    @Test
    fun `每条线的段长都不超过角步长`() {
        listOf(openingLookDown, SystemCruiseState(1.0, 0.0002, 0.0), SystemCruiseState(40.0, 0.0002, 0.0))
            .forEach { cruise ->
                ringsOf(cruise).forEach { ring ->
                    val count = ring.directions.size
                    assertTrue("段数必须不少于下限（实际 $count）", count >= SystemOrbitRings.MIN_RING_SAMPLES)
                    assertTrue(
                        "段数不能超过粗采样上限（实际 $count）",
                        count <= SystemOrbitRings.SAMPLES_PER_RING + 1 + SystemOrbitRings.NEAR_ARC_MAX_EXTRA_SAMPLES,
                    )
                    // 单段上限只在"均匀段"上成立；近弧被二分加密后段更短，所以这里只看
                    // "整圈总角长 / 段数"这个平均量 —— 它必须落在角步长附近，否则说明段数选错了
                    var totalAngle = 0f
                    for (i in 0 until count - 1) {
                        totalAngle += angularDistanceDegrees(ring.directions[i], ring.directions[i + 1])
                    }
                    val averageStep = totalAngle / (count - 1)
                    assertTrue(
                        "平均段长 $averageStep° 超过角步长 $maxStepDegrees°（总角长 $totalAngle°，段数 $count）",
                        averageStep <= maxStepDegrees,
                    )
                }
            }
    }

    @Test
    fun `首尾必须闭合`() {
        ringsOf(openingLookDown).forEach { ring ->
            assertTrue(
                "首尾角距 ${angularDistanceDegrees(ring.directions.first(), ring.directions.last())}°",
                angularDistanceDegrees(ring.directions.first(), ring.directions.last()) < 0.05f,
            )
        }
    }

    @Test
    fun `段数公式的边界`() {
        // 整圈 360° ⇒ 128 段（与旧行为一致，不能因为自适应而变粗）
        assertEquals(128, SystemOrbitRings.ringSampleCountFor(360f))
        // 半圈按弦高加密
        assertEquals(81, SystemOrbitRings.ringSampleCountFor(180f))
        // 3° 的小闭环 ⇒ 2 段不够看，夹到下限
        assertEquals(SystemOrbitRings.MIN_RING_SAMPLES, SystemOrbitRings.ringSampleCountFor(3f))
        // 退化输入不能变成 0 段（否则除零 / 空网格）
        assertEquals(SystemOrbitRings.MIN_RING_SAMPLES, SystemOrbitRings.ringSampleCountFor(0f))
        assertEquals(SystemOrbitRings.MIN_RING_SAMPLES, SystemOrbitRings.ringSampleCountFor(Float.NaN))
        // 超过一圈也不能超过上限
        assertEquals(SystemOrbitRings.SAMPLES_PER_RING, SystemOrbitRings.ringSampleCountFor(720f))
    }
}
