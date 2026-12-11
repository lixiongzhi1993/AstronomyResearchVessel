package com.spacetraveler.surface.tiled

import com.spacetraveler.math.DoubleVec3
import org.junit.Test
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * 临时标定探针（不是验收测试）：各眼高下"覆盖 / 地平 / 误差 / 叶块数"的实际值，
 * 用于判断 `T3` 接管高度上限能放到多高。**选完判据后本文件应删除**。
 */
class TiledAltitudeProbe {

    private val r = 6_371_000.0
    private val seed = -4213041532L
    private val ground = DoubleVec3(0.2, 0.3, 0.9)

    @Test
    fun `各眼高的覆盖与误差`() {
        for (budget in listOf(64, 96, 128, 256)) {
            val planner = TiledTerrainPlanner(TiledPlannerSettings(maxLeafCount = budget))
            for (altitude in listOf(1.65, 5.0, 20.0, 87.0, 300.0, 800.0, 1200.0, 2000.0, 5000.0, 15000.0, 50000.0, 200000.0, 985000.0)) {
                val plan = planner.plan(
                    bodySeed = seed,
                    bodyRadiusM = r,
                    subPointDirection = ground,
                    eyeAltitudeM = altitude,
                    viewDirection = -ground.normalized(),
                    maxLeafCount = budget,
                )
                val coverageShare = if (plan.horizonM > 0) plan.coverageM / plan.horizonM else 0.0
                // 地面在视野里占的**角半径**（从脚下垂直向下算）：acos(R/(R+h))
                val capDeg = Math.toDegrees(acos(r / (r + altitude)))
                println(
                    "ALT budget=$budget h=${altitude.toInt()}m 地冠角=${"%.2f".format(capDeg)}° → " +
                        "叶=${plan.leafCount} 覆盖=${"%.0f".format(plan.coverageM)}m " +
                        "地平=${"%.0f".format(plan.horizonM)}m " +
                        "份额=${"%.2f".format(coverageShare)} ε=${"%.1f".format(plan.minEpsilonPx)}…" +
                        "${"%.1f".format(plan.maxEpsilonPx)}px 失衡=${plan.unbalancedPairs}",
                )
            }
        }
    }

    @Test
    fun `地平角半径与覆盖缺口换算成像素`() {
        // 96° / 1840 px ⇒ 0.0009 rad/px
        val pxPerRad = 1840.0 / (96.0 * Math.PI / 180.0)
        for (altitude in listOf(800.0, 1200.0, 2000.0, 5000.0, 15000.0, 50000.0, 200000.0)) {
            val capRad = acos(r / (r + altitude))
            val horizon = sqrt(2 * r * altitude + altitude * altitude)
            println(
                "CAP h=${altitude.toInt()}m 地冠=${"%.3f".format(Math.toDegrees(capRad))}° " +
                    "=${"%.0f".format(capRad * pxPerRad)}px 地平=${"%.1f".format(horizon / 1000)}km",
            )
        }
    }
}
