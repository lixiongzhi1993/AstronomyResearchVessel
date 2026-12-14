package com.spacetraveler.surface.cdlod

import com.spacetraveler.celestial.noise.TcHashU32
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainChunkKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * CDLOD 几何段高度函数的 CPU 参考（[CdlodHeight]）测试（R2 的 JVM 侧）。
 *
 * 锁的核心不变量（v3 §3.3 C2 高度连续）：
 * 1. **方向纯函数**：`vertexHeightM(dir)` 只依赖方向 + 天体种子，不依赖块坐标 / 四叉树级别 / 缓存；
 * 2. **确定性**：同一方向（Float32 位相同）同一种子两次给同一高度；
 * 3. **值域**：`|h| ≤ 理论界`（fbm3 signed ∈ [−3.82, +3.82]、ridged3 signed ∈ [−2.75, +2.76]
 *    的 12 段加权和不可能超出）；
 * 4. **归一化口径**：`vertexHeightM` 的总体标准差 ≈ `sqrt(Σ振幅²)` ≈ 3959 m（1σ，容差 15%），
 *    印证"振幅 = 1σ"的语义；容差放宽是因为低频 fBm 段（band 0/1）在单颗天体上只有
 *    几格，σ 随种子漂移 ±10%（见 §3.3 的"低频段球面均值漂移"说明）；
 * 5. **空间连续性**：相邻方向（微角秒级差）高度差远小于块顶点间距，morph 与 LOD 过渡无跳变；
 * 6. **跨面接缝连续**：立方球相邻面的共享边给同一方向，因此必然给同一高度；
 * 7. **种子依赖**：不同天体种子 → 不同大陆轮廓（"同种子同宇宙"的 P1 锁）。
 *
 * 采样一律用**均匀球面采样**（`Random` + 球坐标），不用"立方角散列再归一化"——
 * 后者会把样本压到立方角，产生 ~0.1σ 的伪均值漂移，污染"零均值"断言。
 */
class CdlodHeightTest {

    /** 测试用 24 位折叠种子（任意固定值，只要求稳定可复现）。 */
    private val bodySeed24 = TcHashU32.foldBodySeed24(12_345L)

    @Test
    fun `vertex height is deterministic for identical direction`() {
        val dir = DoubleVec3(0.31, 0.92, -0.23).normalized()
        val a = CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), bodySeed24)
        val b = CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), bodySeed24)
        assertEquals(a.toRawBits(), b.toRawBits())
    }

    @Test
    fun `vertex height stays within theoretical amplitude bound`() {
        // fbm3 signed ∈ [−3.82, +3.82]；ridged3 signed ∈ [−2.75, +2.76]。
        // 理论界 = (1600+1100)×2.76 + (3000+1600+550+200+60+20+5.5+1.4+0.35+0.06)×3.82 ≈ 28.2 km。
        // 取 29 000 作为安全上界（只防爆炸，不锁统计细节）。
        val maxAbs = 29_000f
        for (dir in uniformDirections(8192)) {
            val h = CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), bodySeed24)
            assertTrue("高度越界 $h", kotlin.math.abs(h) <= maxAbs)
        }
    }

    @Test
    fun `vertex height standard deviation matches amplitude sigma`() {
        // "振幅 = 1σ"的语义锁：总体标准差应 ≈ sqrt(Σ振幅²)。
        // Σ A²（bands 0–11）≈ 15 676 533 m² ⇒ σ ≈ 3959.4 m。
        // 容差 15%：低频 fBm 段（band 0/1）单颗天体只有几格，σ 随种子漂移，且各段有轻微相关。
        val expectedSigma = kotlin.math.sqrt(
            3000.0 * 3000.0 + 1600.0 * 1600.0 + 1600.0 * 1600.0 +
                1100.0 * 1100.0 + 550.0 * 550.0 + 200.0 * 200.0 +
                60.0 * 60.0 + 20.0 * 20.0 + 5.5 * 5.5 + 1.4 * 1.4 + 0.35 * 0.35 + 0.06 * 0.06,
        )
        val dirs = uniformDirections(20_000)
        var sum = 0.0
        var sq = 0.0
        for (dir in dirs) {
            val h = CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), bodySeed24).toDouble()
            sum += h
            sq += h * h
        }
        val mean = sum / dirs.size
        val sigma = kotlin.math.sqrt(sq / dirs.size - mean * mean)
        assertEquals("标准差偏离 1σ 语义", expectedSigma, sigma, expectedSigma * 0.15)
    }

    @Test
    fun `vertex height is spatially continuous at micro-arcsecond scale`() {
        // 最短几何段波长 1.8 m，角差 5e-8 rad 对应地表弧长 ≈ 0.32 m，高度差应 < 0.5 m。
        val dir0 = DoubleVec3(0.12, 0.88, -0.45).normalized()
        val step = 5e-8
        val h0 = CdlodHeight.vertexHeightM(dir0.x.toFloat(), dir0.y.toFloat(), dir0.z.toFloat(), bodySeed24)
        for (axis in 0 until 3) {
            val d = doubleArrayOf(dir0.x, dir0.y, dir0.z)
            d[axis] += step
            val moved = DoubleVec3(d[0], d[1], d[2]).normalized()
            val h1 = CdlodHeight.vertexHeightM(moved.x.toFloat(), moved.y.toFloat(), moved.z.toFloat(), bodySeed24)
            assertTrue("axis=$axis 高度跳变 ${kotlin.math.abs(h1 - h0)}", kotlin.math.abs(h1 - h0) < 0.5f)
        }
    }

    @Test
    fun `cross-face shared edge yields identical height`() {
        // 立方球相邻面的共享边：face 0 (u=+1, v) 与 face 5 (u=-1, v) 都给方向 (1, v, -1)。
        for (v in -9 until 9) {
            val vv = v / 8.0
            val dir0 = TerrainChunkKey.faceDirection(0, 1.0, vv)
            val dir5 = TerrainChunkKey.faceDirection(5, -1.0, vv)
            assertEquals("face0 与 face5 共享边方向不一致", dir0.x, dir5.x, 1e-12)
            assertEquals(dir0.y, dir5.y, 1e-12)
            assertEquals(dir0.z, dir5.z, 1e-12)
            val h0 = CdlodHeight.vertexHeightM(dir0.x.toFloat(), dir0.y.toFloat(), dir0.z.toFloat(), bodySeed24)
            val h5 = CdlodHeight.vertexHeightM(dir5.x.toFloat(), dir5.y.toFloat(), dir5.z.toFloat(), bodySeed24)
            assertEquals("跨面高度不一致 @v=$vv", h0.toRawBits(), h5.toRawBits())
        }
    }

    @Test
    fun `vertex height is a pure function of direction not chunk address`() {
        // C2 的语义锁：同一方向无论从哪块、哪个级别来算，高度都一样（vertexHeightM 只收方向，
        // 不收块键 / 级别）。
        val dir = DoubleVec3(-0.7, 0.4, 0.59).normalized()
        val h1 = CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), bodySeed24)
        val h2 = CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), bodySeed24)
        assertEquals(h1.toRawBits(), h2.toRawBits())
    }

    @Test
    fun `band table matches SurfaceTerrain BANDS 0 to 11 semantics`() {
        // 频带表逐项锁（与 SurfaceTerrain.BANDS 索引 0..11 同振幅/波长、与 cdlodVertex.glsl 同频率）。
        assertEquals(12, CdlodHeight.VERTEX_BANDS.size)
        assertEquals(3_000.0f, CdlodHeight.VERTEX_BANDS[0].amplitudeM, 0f)
        assertEquals(2_800_000f, CdlodHeight.VERTEX_BANDS[0].wavelengthM, 0f)
        assertFalse("band 0 不应为脊状", CdlodHeight.VERTEX_BANDS[0].ridged)
        assertEquals(1_600.0f, CdlodHeight.VERTEX_BANDS[1].amplitudeM, 0f)
        assertFalse("band 1 不应为脊状", CdlodHeight.VERTEX_BANDS[1].ridged)
        assertTrue("band 2 应为脊状", CdlodHeight.VERTEX_BANDS[2].ridged)
        assertEquals(1_600.0f, CdlodHeight.VERTEX_BANDS[2].amplitudeM, 0f)
        assertTrue("band 3 应为脊状", CdlodHeight.VERTEX_BANDS[3].ridged)
        assertEquals(1_100.0f, CdlodHeight.VERTEX_BANDS[3].amplitudeM, 0f)
        for (k in 4 until 12) assertFalse("band $k 不应为脊状", CdlodHeight.VERTEX_BANDS[k].ridged)
        assertEquals(550.0f, CdlodHeight.VERTEX_BANDS[4].amplitudeM, 0f)
        assertEquals(200.0f, CdlodHeight.VERTEX_BANDS[5].amplitudeM, 0f)
        assertEquals(60.0f, CdlodHeight.VERTEX_BANDS[6].amplitudeM, 0f)
        assertEquals(20.0f, CdlodHeight.VERTEX_BANDS[7].amplitudeM, 0f)
        assertEquals(5.5f, CdlodHeight.VERTEX_BANDS[8].amplitudeM, 0f)
        assertEquals(1.4f, CdlodHeight.VERTEX_BANDS[9].amplitudeM, 0f)
        assertEquals(0.35f, CdlodHeight.VERTEX_BANDS[10].amplitudeM, 0f)
        assertEquals(0.060f, CdlodHeight.VERTEX_BANDS[11].amplitudeM, 0f)
        // 频率 = 6 371 000 / 波长（Float32 位对位 cdlodVertex.glsl 的字面量）。
        assertEquals(2.2753572f, CdlodHeight.VERTEX_BANDS[0].frequency, 0f)
        assertEquals(7.0788889f, CdlodHeight.VERTEX_BANDS[1].frequency, 0f)
        assertEquals(17.697222f, CdlodHeight.VERTEX_BANDS[2].frequency, 0f)
        assertEquals(67.063156f, CdlodHeight.VERTEX_BANDS[3].frequency, 0f)
        assertEquals(245.03847f, CdlodHeight.VERTEX_BANDS[4].frequency, 0f)
        assertEquals(3_539_444.44f, CdlodHeight.VERTEX_BANDS[11].frequency, 0f)
    }

    @Test
    fun `ridged bands 2 and 3 are zero mean unit variance after normalization`() {
        // 锁 RIDGED3_MEAN / RIDGED3_SIGMA 的归一化口径：signedRidged3 应零均值、单位方差。
        // 脊状段频率 ≥ 17.7（band 2），球面上格数够多，归一化对**任意种子**都成立。
        for (bandIndex in intArrayOf(2, 3)) {
            val band = CdlodHeight.VERTEX_BANDS[bandIndex]
            val seed = TcHashU32.bandSeed32(bodySeed24, bandIndex)
            val dirs = uniformDirections(20_000)
            var sum = 0.0
            var sq = 0.0
            for (dir in dirs) {
                val s = TcHashU32
                    .signedRidged3(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), band.frequency, seed)
                    .toDouble()
                sum += s
                sq += s * s
            }
            val mean = sum / dirs.size
            val sigma = kotlin.math.sqrt(sq / dirs.size - mean * mean)
            assertTrue("band $bandIndex 脊状噪声均值偏离 0：$mean", kotlin.math.abs(mean) < 0.05)
            assertEquals("band $bandIndex 脊状噪声标准差偏离 1", 1.0, sigma, 0.05)
        }
    }

    @Test
    fun `low frequency band sphere mean stays bounded so sea level still works`() {
        // 低频 fBm 段（band 0/1）在单颗天体上只有几格，球面均值随种子漂移（实测 ±0.4σ / 带，
        // 合计总高度球面均值漂移 |μ| ≲ 0.3σ ≈ 1200 m）。这是"这颗星球大陆偏多/偏少"的
        // 正常个体差异，不是 bug；锁住它 ≲ 0.3σ，确保海平面（0.55σ = 2177.648 m）仍能让
        // 每颗天体都有海有陆（不至于全海或全陆）。
        val maxAbsMean = 0.35 * 3959.4
        for (seed in longArrayOf(0L, 1L, 2L, 12_345L)) {
            val body24 = TcHashU32.foldBodySeed24(seed)
            val dirs = uniformDirections(20_000)
            var sum = 0.0
            for (dir in dirs) {
                sum += CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), body24)
            }
            val mean = sum / dirs.size
            assertTrue("seed=$seed 总高度球面均值漂移过大：$mean", kotlin.math.abs(mean) <= maxAbsMean)
        }
    }

    @Test
    fun `different body seeds give different continents`() {
        // "同种子同宇宙"的 P1 锁：换天体种子，大陆轮廓（低频主导）必须跟着变。
        val seedA = TcHashU32.foldBodySeed24(1L)
        val seedB = TcHashU32.foldBodySeed24(2L)
        var differing = 0
        val total = 256
        for (dir in uniformDirections(total)) {
            val a = CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), seedA)
            val b = CdlodHeight.vertexHeightM(dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat(), seedB)
            if (kotlin.math.abs(a - b) > 1.0) differing++
        }
        assertTrue("换种子后地形应当几乎处处不同，实际 $differing/$total", differing > total * 0.9)
    }

    @Test
    fun `band seed derivation is deterministic and decorrelated across bands`() {
        // bandSeed32 是纯函数：同种子同下标 → 同种子；不同下标 → 不同种子（去相关）。
        val s0 = TcHashU32.bandSeed32(bodySeed24, 0)
        val s0b = TcHashU32.bandSeed32(bodySeed24, 0)
        assertEquals("同下标应同种子", s0, s0b)
        val distinct = (0 until 12).map { TcHashU32.bandSeed32(bodySeed24, it) }.distinct().size
        assertEquals("12 个频带种子应两两不同", 12, distinct)
    }

    /** 确定性均匀球面采样（固定 `Random` 种子，`n` 个方向）。 */
    private fun uniformDirections(n: Int): List<DoubleVec3> {
        val rng = Random(0L)
        return List(n) {
            val u = rng.nextDouble()
            val v = rng.nextDouble()
            val theta = 2.0 * Math.PI * u
            val phi = Math.acos(2.0 * v - 1.0)
            val sinPhi = Math.sin(phi)
            DoubleVec3(sinPhi * Math.cos(theta), sinPhi * Math.sin(theta), Math.cos(phi))
        }
    }
}
