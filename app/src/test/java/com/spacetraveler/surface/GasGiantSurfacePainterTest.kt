package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `GasGiantSurfacePainter` 的**带限与"不是岩质"**事实锁。
 *
 * 气巨最容易犯的错是"用岩质色板画出大陆斑"（`landing-next-implementation-plan.md` §8 风险表）。
 * 这里锁两件事：
 *
 * 1. 涡旋的 octave 数**随纹素变粗而减少**（远处不能有细旋涡，否则就是闪烁的花斑）；
 * 2. 细节只做**小幅亮度调制**（±18%），不会像大陆那样整片换色 —— 这是"气巨没有固体地表"的
 *    数值表现：同一个点在"有全部细节"与"只剩条带"两种采样下必须还是同一个颜色档。
 */
class GasGiantSurfacePainterTest {

    /** 木星级：11 R⊕，有大气。 */
    private val jupiter = BodyScale.fromRadiusEarth(11.0, 2.5, hasAtmosphere = true, seed = 20_260_203L)

    private val toBodyX = DoubleVec3(1.0, 0.0, 0.0)
    private val toBodyY = DoubleVec3(0.0, 1.0, 0.0)
    private val toBodyZ = DoubleVec3(0.0, 0.0, 1.0)
    private val sunDirection = DoubleVec3(0.3, 0.4, -0.87).normalized()
    private val centerDirection = DoubleVec3(0.0, 0.0, -1.0)

    /** 眼距取 1.05 R：贴着云顶看，此时纹素最细。 */
    private fun painter(eyeDistanceM: Double = jupiter.radiusM * 1.05) =
        GasGiantSurfacePainter(
            body = jupiter,
            seed = jupiter.seed,
            toBodyX = toBodyX,
            toBodyY = toBodyY,
            toBodyZ = toBodyZ,
            sunDirectionBody = sunDirection,
            centerDirectionUnit = centerDirection,
            eyeDistanceM = eyeDistanceM,
        )

    /** 造一个命中：法线取任意单位方向，距离不参与颜色判定。 */
    private fun hitAt(normal: DoubleVec3) = SurfaceRayHit(normal.normalized(), 1_000.0)

    /** 极细纹素必须用满 octave（近处才放细节）。 */
    @Test
    fun `极细纹素用满 octave`() {
        assertEquals(GasGiantSurfacePainter.MAX_OCTAVES, painter().octavesForTexel(0.001))
    }

    /** 极粗纹素必须**一层都不叠**（远处叠上去只会混叠成花斑）。 */
    @Test
    fun `极粗纹素不叠 octave`() {
        // 最粗特征米数 = R / SWIRL_FREQUENCY，纹素超过它的 1/4 就无法分辨
        val coarsestFeatureM = jupiter.radiusM / GasGiantSurfacePainter.SWIRL_FREQUENCY
        assertEquals(0, painter().octavesForTexel(coarsestFeatureM))
        assertEquals(0, painter().octavesForTexel(coarsestFeatureM * 10.0))
    }

    /** octave 数随纹素地距**单调不增**，且恒在 0..MAX。 */
    @Test
    fun `octave 数随纹素地距单调不增`() {
        var previous = Int.MAX_VALUE
        var texel = 1.0
        while (texel < 5_000_000.0) {
            val octaves = painter().octavesForTexel(texel)
            assertTrue("纹素 $texel m 的 octave 数 $octaves 越界", octaves in 0..GasGiantSurfacePainter.MAX_OCTAVES)
            assertTrue("纹素 $texel m 的 octave 数 $octaves 不应多于更细处的 $previous", octaves <= previous)
            previous = octaves
            texel *= 1.3
        }
    }

    /** 非法 / 零纹素地距按"最细"处理，不能返回负 octave 或抛异常。 */
    @Test
    fun `非法纹素地距按最细处理`() {
        assertEquals(GasGiantSurfacePainter.MAX_OCTAVES, painter().octavesForTexel(0.0))
        assertEquals(GasGiantSurfacePainter.MAX_OCTAVES, painter().octavesForTexel(Double.NaN))
        assertEquals(GasGiantSurfacePainter.MAX_OCTAVES, painter().octavesForTexel(Double.POSITIVE_INFINITY))
    }

    /** 半径与眼距必须原样透出（光栅器要靠它们判断命中）。 */
    @Test
    fun `半径与眼距原样透出`() {
        val instance = painter(eyeDistanceM = jupiter.radiusM * 1.2)
        assertEquals(jupiter.radiusM, instance.radiusM, 0.0)
        assertEquals(jupiter.radiusM * 1.2, instance.eyeDistanceM, 0.0)
        assertEquals(0.0, instance.centerDirectionUnit.distanceTo(centerDirection), 0.0)
    }

    /** 颜色必须恒在可显示范围内（叠加条带与涡旋后越界会得到发白的带）。 */
    @Test
    fun `颜色始终在可显示范围内`() {
        val instance = painter()
        for (latitudeStep in -9..9) {
            val latitude = latitudeStep / 10.0 * (Math.PI / 2)
            for (longitudeStep in 0..11) {
                val longitude = longitudeStep / 12.0 * 2.0 * Math.PI
                val normal =
                    DoubleVec3(
                        cos(latitude) * cos(longitude),
                        sin(latitude),
                        cos(latitude) * sin(longitude),
                    )
                val hit = hitAt(normal)
                for (texel in listOf(1.0, 1_000.0, 100_000.0, 10_000_000.0)) {
                    val color = instance.colorAt(hit, -centerDirection, texel)
                    assertTrue("纬度 $latitude 处红通道 ${color.red} 越界", color.red in 0f..1f)
                    assertTrue("纬度 $latitude 处绿通道 ${color.green} 越界", color.green in 0f..1f)
                    assertTrue("纬度 $latitude 处蓝通道 ${color.blue} 越界", color.blue in 0f..1f)
                }
            }
        }
    }

    /** 同输入必须同输出（涡旋用固定种子，否则每次抵达看到的云都不一样）。 */
    @Test
    fun `同输入颜色可复现`() {
        val instance = painter()
        val hit = hitAt(DoubleVec3(0.2, 0.3, 0.93))
        val first = instance.colorAt(hit, -centerDirection, 5_000.0)
        val second = instance.colorAt(hit, -centerDirection, 5_000.0)
        assertEquals(first.red, second.red, 0.0f)
        assertEquals(first.green, second.green, 0.0f)
        assertEquals(first.blue, second.blue, 0.0f)
    }

    /**
     * **"不是岩质"的数值判据**：把纹素从极细换到极粗（涡旋从满层掉到零层），
     * 同一点的颜色只能有小幅变化 —— 不允许出现大陆斑那种整片换色。
     */
    @Test
    fun `细节开关只造成小幅亮度调制`() {
        val instance = painter()
        val finest = 1.0
        val coarsest = jupiter.radiusM // 远超最粗特征，保证 octaves = 0
        var worstRatio = 0.0
        for (step in 0..23) {
            val latitude = (step / 24.0 - 0.5) * Math.PI
            val normal = DoubleVec3(0.0, sin(latitude), cos(latitude))
            val hit = hitAt(normal)
            val withDetail = instance.colorAt(hit, -centerDirection, finest)
            val bandOnly = instance.colorAt(hit, -centerDirection, coarsest)
            val reference = maxOf(bandOnly.red, 1e-3f).toDouble()
            worstRatio = maxOf(worstRatio, abs(withDetail.red - bandOnly.red).toDouble() / reference)
        }
        // 条带 ±18% × 涡旋 ±18% ⇒ 最坏相对差约 1.18 / 0.82 − 1 ≈ 0.44；取 0.8 作宽松上界。
        assertTrue("细节开关造成的最大相对亮度变化 $worstRatio，应 < 0.8", worstRatio < 0.8)
    }

    /** 不同纬度必须给出不同的条带亮度（否则"纬向条带"这个叙事不成立）。 */
    @Test
    fun `不同纬度亮度不同`() {
        val instance = painter()
        val coarsest = jupiter.radiusM // octaves = 0：只剩条带
        val brightnesses =
            (-4..4).map { step ->
                val latitude = step / 4.0 * (Math.PI / 2) * 0.95
                val normal = DoubleVec3(0.0, sin(latitude), cos(latitude))
                instance.colorAt(hitAt(normal), -centerDirection, coarsest).green
            }
        val spread = (brightnesses.maxOrNull() ?: 0f) - (brightnesses.minOrNull() ?: 0f)
        assertTrue("各纬度的绿通道只有 $spread 的差，看不出条带", spread > 0.02f)
    }
}
