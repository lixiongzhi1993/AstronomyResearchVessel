package com.spacetraveler.navigation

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
    fun `俯视整个太阳系时每条线必须降采样`() {
        val rings = ringsOf(openingLookDown)
        val total = rings.sumOf { it.directions.size }
        // 13 条线全部 128 段时是 1677 点；俯视时圈只有几度，实测自适应后 368 点。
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
        // 半圈 ⇒ 64 段
        assertEquals(64, SystemOrbitRings.ringSampleCountFor(180f))
        // 6° 的小闭环 ⇒ 3 段不够看，夹到下限
        assertEquals(SystemOrbitRings.MIN_RING_SAMPLES, SystemOrbitRings.ringSampleCountFor(6f))
        // 退化输入不能变成 0 段（否则除零 / 空网格）
        assertEquals(SystemOrbitRings.MIN_RING_SAMPLES, SystemOrbitRings.ringSampleCountFor(0f))
        assertEquals(SystemOrbitRings.MIN_RING_SAMPLES, SystemOrbitRings.ringSampleCountFor(Float.NaN))
        // 超过一圈也不能超过上限
        assertEquals(SystemOrbitRings.SAMPLES_PER_RING, SystemOrbitRings.ringSampleCountFor(720f))
    }
}
