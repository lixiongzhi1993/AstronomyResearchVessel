package com.spacetraveler.surface.cdlod

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 临时探针（调参 / 取证用）：量化各高度、各 `lodDistScale` 下 CDLOD 选出的实例数。
 *
 * 2026-12-14 新增的 `print scale sweep at cabin altitude` 用于回答一个具体问题：
 * **设计 §3.6 的节点数目标 100–200 能不能靠"抬高屏幕误差阈值"（= 调小
 * [CdlodNodeSelector.LOD_DIST_SCALE]）压进去？**
 *
 * 结论（读数，不是回归锁）：低空（5–50 m）默认判据本来就选 580 个左右，压到 100–200 需要
 * `scale ≤ 3.0`，而 [CdlodMorph] 的不等式要求 `scale > 4.04` ⇒ **数学上不可能**。
 * 依据落在 [BUG-0344](../../../../../../../docs/bugs/BUG-0344-egress-gpu-no-retire.md) §3.3.4。
 *
 * 不是回归锁 —— 只打印读数，不参与 `--check` 的语义；改判据前先跑这两个方法确认数字。
 */
class CdlodInstanceCountProbeTest {

    private val radiusM = 6_371_000.0
    private val seed = 123_456_789L

    @Test
    fun `print instance counts by altitude`() {
        val altitudes = listOf(
            5.0, 50.0, 500.0, 5_000.0, 25_000.0, 100_000.0, 500_000.0, 2_000_000.0,
        )
        for (alt in altitudes) {
            val camera = DoubleVec3(0.0, 0.0, radiusM + alt)
            val margin0 =
                CdlodNodeSelector(seed, radiusM, camera, maxLevel = 18, horizonMarginRad = 0.0)
                    .selectNodes()
            val marginHalfDeg =
                CdlodNodeSelector(seed, radiusM, camera, maxLevel = 18, horizonMarginRad = 0.0087)
                    .selectNodes()
            val defaultMargin =
                CdlodNodeSelector(seed, radiusM, camera, maxLevel = 18).selectNodes()
            val unculled =
                CdlodNodeSelector(seed, radiusM, camera, maxLevel = 18, horizonMarginRad = Double.MAX_VALUE)
                    .selectNodes()
            val margin2p5 =
                CdlodNodeSelector(seed, radiusM, camera, maxLevel = 18, horizonMarginRad = 0.0436)
                    .selectNodes()
            val margin3 =
                CdlodNodeSelector(seed, radiusM, camera, maxLevel = 18, horizonMarginRad = 0.0524)
                    .selectNodes()
            println(
                "CDLOD-COUNT 离地=${"%.0f".format(alt)}m " +
                    "margin0=${margin0.size} margin0.5°=${marginHalfDeg.size} " +
                    "默认0.29°=${defaultMargin.size} 2.5°=${margin2p5.size} 3°=${margin3.size} " +
                    "未剔除=${unculled.size}",
            )
        }
        assertTrue(true)
    }

    /**
     * 721 km（舱内实测高度）下，`lodDistScale` 与实例数的关系 + 层级分布。
     *
     * 判据：想压到 100–200 需要多小的 scale；以及那个 scale 是否越过 morph 约束 `> 4.04`。
     */
    @Test
    fun `print scale sweep at cabin altitude`() {
        val camera = DoubleVec3(0.0, 0.0, radiusM + 721_000.0)
        val scales = listOf(5.0, 4.6, 4.2, 4.05, 3.6, 3.0, 2.5, 2.0)
        for (scale in scales) {
            val nodes =
                CdlodNodeSelector(seed, radiusM, camera, lodDistScale = scale).selectNodes()
            val byLevel = nodes.groupingBy { it.level }.eachCount().toSortedMap()
            println(
                "CDLOD-SCALE 721km scale=$scale 实例=${nodes.size} morph约束=${if (scale * 0.35 > Math.sqrt(2.0)) "满足" else "违反"} " +
                    "层级=$byLevel",
            )
        }
        assertTrue(true)
    }
}
