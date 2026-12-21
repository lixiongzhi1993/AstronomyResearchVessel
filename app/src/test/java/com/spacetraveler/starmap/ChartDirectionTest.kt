package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2

/**
 * 星图坐标 → 天球方向的旋转锁。
 *
 * ## 为什么这组断言值得写
 *
 * 三层旋转（超星系 → 银道 → 赤道 → Stage）在代码里是一串矩阵乘法，**
 * 写反一个 ax** 只会让整张星图相对窗外星空转 180°，而不会有任何异常**。
 * 玩家看到的现象是"星图上的星系在这边、窗外却在背面"——一个只能靠肉眼发现的错误。
 *
 * 所以这里用两个**独立于实现**的天文事实做判据：
 * - 银心（l=0, b=0）在赤道 J2000 的坐标是 RA 266.405°、Dec −28.936°
 * - 北银极（b=+90）在赤道 J2000 的坐标是 RA 192.859°、Dec +27.128°
 *
 * 两个方向在银道系里是正交的，所以它们同时成立就能排除"整体旋转对、但某一轴反了"的情形。
 */
class ChartDirectionTest {

    /** 银心方向：银道 (1, 0, 0) → 星图坐标 → Stage 方向，反解回 RA/Dec。 */
    @Test
    fun `银心方向映射到赤道坐标 266 405 与 -28 936`() {
        val world = ChartDirection.galacticToWorld(ChartVector(1.0, 0.0, 0.0))
        val stage = ChartDirection.stageDirection(world)
        val rightAscension = Math.toDegrees(atan2(-stage.z.toDouble(), stage.x.toDouble()))
            .let { if (it < 0.0) it + 360.0 else it }
        val declination = Math.toDegrees(asin(stage.y.toDouble().coerceIn(-1.0, 1.0)))
        assertEquals(266.405, rightAscension, 0.02)
        assertEquals(-28.936, declination, 0.02)
    }

    /** 北银极：银道 (0, 0, 1) → 星图坐标 → Stage 方向，反解回 RA/Dec。 */
    @Test
    fun `北银极映射到赤道坐标 192 859 与 +27 128`() {
        val world = ChartDirection.galacticToWorld(ChartVector(0.0, 0.0, 1.0))
        val stage = ChartDirection.stageDirection(world)
        val rightAscension = Math.toDegrees(atan2(-stage.z.toDouble(), stage.x.toDouble()))
            .let { if (it < 0.0) it + 360.0 else it }
        val declination = Math.toDegrees(asin(stage.y.toDouble().coerceIn(-1.0, 1.0)))
        assertEquals(192.859, rightAscension, 0.02)
        assertEquals(27.128, declination, 0.02)
    }

    /** 超星系 → 银道 → 超星系 的往返必须回到原点（旋转是正交的，不该有缩放）。 */
    @Test
    fun `银道坐标往返不变`() {
        val samples = listOf(
            ChartVector(1.0, 0.0, 0.0),
            ChartVector(0.31, -0.72, 0.62).normalized(),
            ChartVector(-0.11, 0.05, -0.99).normalized(),
            ChartVector(0.0, 0.0, 1.0),
        )
        for (sample in samples) {
            val roundTrip = ChartDirection.worldToGalactic(ChartDirection.galacticToWorld(sample))
            assertEquals(sample.x, roundTrip.x, 1e-12)
            assertEquals(sample.y, roundTrip.y, 1e-12)
            assertEquals(sample.z, roundTrip.z, 1e-12)
        }
    }

    /** 银经银纬回读：银道 (l, b) 放回星图再读出来，必须还是 (l, b)。 */
    @Test
    fun `银经银纬回读一致`() {
        val samples = listOf(0.0 to 0.0, 137.37 to 0.0, 47.37 to 6.32, 300.0 to -60.0)
        for ((longitude, latitude) in samples) {
            val l = Math.toRadians(longitude)
            val b = Math.toRadians(latitude)
            val galactic = ChartVector(
                kotlin.math.cos(b) * kotlin.math.cos(l),
                kotlin.math.cos(b) * kotlin.math.sin(l),
                kotlin.math.sin(b),
            )
            val (readLongitude, readLatitude) =
                ChartDirection.galacticLongitudeLatitude(ChartDirection.galacticToWorld(galactic))
            assertEquals(longitude, readLongitude, 1e-9)
            assertEquals(latitude, readLatitude, 1e-9)
        }
    }

    /** 零向量不能给出 NaN 方向：星表占位行会走到这里。 */
    @Test
    fun `零向量方向退回正前方而不是 NaN`() {
        val stage = ChartDirection.stageDirection(ChartVector.ZERO)
        assertEquals(0f, stage.x, 0f)
        assertEquals(0f, stage.y, 0f)
        assertEquals(-1f, stage.z, 0f)
        val (longitude, latitude) = ChartDirection.galacticLongitudeLatitude(ChartVector.ZERO)
        assertEquals(0.0, longitude, 0.0)
        assertEquals(0.0, latitude, 0.0)
    }

    /** 方向必须是单位向量：`WarpTarget.direction` 的下游按角距比较，长度不为 1 会污染角距。 */
    @Test
    fun `天球方向始终是单位向量`() {
        for (index in 0 until 200) {
            val world = ChartVector(
                (index * 37 % 400 - 200).toDouble(),
                (index * 53 % 400 - 200).toDouble(),
                (index * 71 % 400 - 200).toDouble(),
            )
            val stage = ChartDirection.stageDirection(world)
            assertEquals(1.0, stage.length().toDouble(), 1e-6)
            // 长度不能靠"输入刚好是单位向量"来保证
            assertEquals(1.0, ChartDirection.worldToGalactic(world).normalized().length(), 1e-12)
            assertEquals(true, abs(stage.length() - 1f) < 1e-5f)
        }
    }
}
