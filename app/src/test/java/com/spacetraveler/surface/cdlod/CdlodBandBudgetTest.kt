package com.spacetraveler.surface.cdlod

import com.spacetraveler.celestial.noise.TcHashU32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * [CdlodBandBudget] 的 JVM 测试（OVGrid「距离决定 octave」的 CDLOD 逐顶点距离版）。
 *
 * 锁的核心不变量：
 * 1. **范围**：任何距离的 `maxBand ∈ [0, 11]`，且 band 0（大陆轮廓）在一切距离都保留；
 * 2. **单调**：距离越远，`maxBand` 越小（只裁不增；近处算全部段，远处只算低频）；
 * 3. **奈奎斯特判据本身**：对任意距离按公式 `nyquist = dist × 0.1`、`波长 ≥ nyquist`
 *    重算，结果与 `maxBandForDistance` 逐位一致 —— 防有人改系数或波长表而忘了同步；
 * 4. **与旧 level 口径在 leaf 边界等价**：`dist = levelSize × 2.5`（leaf 细分边界）时，
 *    `maxBandForDistance(dist)` == 旧 `maxBandFor(level)` 按 `nyquist = levelSize/4` 的值
 *    —— 这是「距离连续」替代「level 离散」且**不改变每个 leaf 该算多少段**的锚点。
 */
class CdlodBandBudgetTest {

    private val radiusM = 6_371_000.0 // 地球半径

    /** 某 level 节点覆盖的地表弧长（米）。 */
    private fun levelSizeM(level: Int): Double = radiusM * (Math.PI / 2.0) / (1 shl level)

    /** leaf 细分边界距离：`dist ≈ levelSize × LOD_DIST_SCALE × 0.5`（节点选择 §3.6）。 */
    private fun leafBoundaryDistM(level: Int): Double =
        levelSizeM(level) * CdlodNodeSelector.LOD_DIST_SCALE * 0.5

    /** 按奈奎斯特判据独立重算（只依赖公开的波长表与 `nyquist = dist × 0.1`）。 */
    private fun expectedMaxBandByDistance(distM: Double): Int {
        val nyquistM = distM * 0.1
        var maxBand = 0
        for (index in TcHashU32.VERTEX_BANDS.indices) {
            if (TcHashU32.VERTEX_BANDS[index].wavelengthM.toDouble() >= nyquistM) {
                maxBand = index
            } else {
                break
            }
        }
        return maxBand
    }

    /** 旧 level 口径的参考值：`nyquist = 2 × (levelSize / 8) = levelSize / 4`。 */
    private fun expectedMaxBandByLevel(level: Int): Int {
        val nyquistM = levelSizeM(level) / 4.0
        var maxBand = 0
        for (index in TcHashU32.VERTEX_BANDS.indices) {
            if (TcHashU32.VERTEX_BANDS[index].wavelengthM.toDouble() >= nyquistM) {
                maxBand = index
            } else {
                break
            }
        }
        return maxBand
    }

    /** 覆盖全距离范围的对数采点（贴地 1 m → 1 AU），用于单调性 / 范围 / 奈奎斯特一致。 */
    private fun distanceSamples(): List<Double> {
        val samples = ArrayList<Double>()
        var d = 1.0
        while (d < 1.6e11) {
            samples += d
            d *= 1.6
        }
        samples += 1.6e11
        return samples
    }

    @Test
    fun `maxBand stays within the band table bounds at every distance`() {
        for (dist in distanceSamples()) {
            val band = CdlodBandBudget.maxBandForDistance(dist)
            assertTrue("dist=$dist 的 maxBand=$band 应 ∈ [0,11]", band in 0..11)
        }
    }

    @Test
    fun `maxBand is monotonically non-increasing with distance`() {
        var previous = Int.MAX_VALUE
        for (dist in distanceSamples()) {
            val band = CdlodBandBudget.maxBandForDistance(dist)
            assertTrue("dist=$dist 的 maxBand=$band 不应大于更近的 $previous", band <= previous)
            previous = band
        }
    }

    @Test
    fun `maxBand agrees with the nyquist rule at every distance`() {
        for (dist in distanceSamples()) {
            assertEquals(
                "dist=$dist 的 maxBand 应等于按 nyquist=dist×0.1 重算的值",
                expectedMaxBandByDistance(dist),
                CdlodBandBudget.maxBandForDistance(dist),
            )
        }
    }

    @Test
    fun `leaf boundary distance maps to the same band as the level rule`() {
        // 距离连续替代 level 离散的锚点：在 leaf 细分边界上，两者必须给出同一个 maxBand，
        // 否则「改口径」会悄悄改变每个 leaf 该算的频带段数（性能 / 观感双漂移）。
        for (level in 0..18) {
            val dist = leafBoundaryDistM(level)
            assertEquals(
                "level=$level leaf 边界距离 $dist 的 maxBand 应与旧 level 口径一致",
                expectedMaxBandByLevel(level),
                CdlodBandBudget.maxBandForDistance(dist),
            )
        }
    }

    @Test
    fun `far distance keeps only the continental band`() {
        // 1 AU：nyquist = 1.5e10 m，比 band 0（2,800 km）还大，所有 band 都亚奈奎斯特 → 只留 band 0。
        assertEquals(0, CdlodBandBudget.maxBandForDistance(1.5e11))
    }

    @Test
    fun `near-surface distance includes all bands`() {
        // 离地 5 m：nyquist = 0.5 m，比 band 11（1.8 m）还小 → 全段 0..11 都算。
        assertEquals(11, CdlodBandBudget.maxBandForDistance(5.0))
    }

    @Test
    fun `intermediate distances hit documented thresholds`() {
        // 与 GLSL `cdMaxBand` 的阈值逐项对齐（nyquist = dist × 0.1）。
        // dist=1000 m → nyquist=100 m：band 7（340 m）够格、band 8（85 m）混叠 → maxBand=7。
        assertEquals(7, CdlodBandBudget.maxBandForDistance(1_000.0))
        // dist=100 m → nyquist=10 m：band 9（21 m）够格、band 10（5.5 m）混叠 → maxBand=9。
        assertEquals(9, CdlodBandBudget.maxBandForDistance(100.0))
    }

    @Test
    fun `invalid inputs throw`() {
        try {
            CdlodBandBudget.maxBandForDistance(-1.0)
            fail("负距离应抛异常")
        } catch (_: IllegalArgumentException) {
            // 预期
        }
        try {
            CdlodBandBudget.maxBandForDistance(Double.NaN)
            fail("NaN 距离应抛异常")
        } catch (_: IllegalArgumentException) {
            // 预期
        }
        try {
            CdlodBandBudget.maxBandForDistance(Double.POSITIVE_INFINITY)
            fail("+∞ 距离应抛异常")
        } catch (_: IllegalArgumentException) {
            // 预期
        }
    }
}
