package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 落点对准几何的回归锁（BUG-0191）。
 *
 * ## 这几条在锁什么
 *
 * 航线写了经纬度却落在别处，根因之一是"接近段没有任何'朝落点走'的几何"。
 * 这里的断言直接覆盖那段几何的三个危险点：
 *
 * 1. **分离角 / 弧长**必须是球面真值（线性近似在 90° 附近会报小一半）；
 * 2. 每一步**只减少不越过**（越过会让落点在目标两侧来回穿）；
 * 3. 极点 / 反向 / 非法半径都**不许出 NaN**（一个 NaN 方向会让船停在原地而日志说"在飞"）。
 */
class GroundTrackAlignTest {

    /** 地球平均半径（米）：与 `PlanetLanding` 的地球口径同量级，只用于把角度换成米。 */
    private val earthRadiusM = 6_371_000.0

    /** 赤道上 0°E 的方向（天体固定系：`+Z` 是本初子午线）。 */
    private val equatorPrimeMeridian = DoubleVec3(0.0, 0.0, 1.0)

    /** 赤道上 90°E 的方向（`x = sin(lon)`）。 */
    private val equatorEast90 = DoubleVec3(1.0, 0.0, 0.0)

    @Test
    fun `赤道上相差九十度时弧长是四分之一周长`() {
        val degrees =
            GroundTrackAlign.angularSeparationDegrees(equatorPrimeMeridian, equatorEast90)
        assertEquals(90.0, degrees, 1e-9)

        val arcM = GroundTrackAlign.arcDistanceM(equatorPrimeMeridian, equatorEast90, earthRadiusM)
        assertEquals(Math.PI / 2.0 * earthRadiusM, arcM, 1.0)
    }

    @Test
    fun `同向时分离角与弧长都是零`() {
        val degrees = GroundTrackAlign.angularSeparationDegrees(equatorEast90, equatorEast90)
        assertEquals(0.0, degrees, 1e-12)
        assertEquals(0.0, GroundTrackAlign.arcDistanceM(equatorEast90, equatorEast90, earthRadiusM), 1e-6)
    }

    @Test
    fun `走一步只减少剩余弧长且不越过目标`() {
        val stepM = 100_000.0
        val next =
            GroundTrackAlign.stepToward(equatorPrimeMeridian, equatorEast90, stepM, earthRadiusM)
        val leftM = GroundTrackAlign.arcDistanceM(next, equatorEast90, earthRadiusM)
        val expectedLeftM = Math.PI / 2.0 * earthRadiusM - stepM
        assertEquals("一步之后应恰好少走 stepM", expectedLeftM, leftM, 2.0)
        assertTrue("方向必须是单位向量", kotlin.math.abs(next.length() - 1.0) < 1e-9)
    }

    @Test
    fun `连续小步会单调收敛到目标`() {
        var direction = equatorPrimeMeridian
        var previousLeftM = GroundTrackAlign.arcDistanceM(direction, equatorEast90, earthRadiusM)
        repeat(200) {
            // 每帧 100 km：90° 弧长 10,007 km，200 帧足以走完并触发"最后一步被剩余角夹住"。
            direction = GroundTrackAlign.stepToward(direction, equatorEast90, 100_000.0, earthRadiusM)
            val leftM = GroundTrackAlign.arcDistanceM(direction, equatorEast90, earthRadiusM)
            assertTrue("剩余距离必须单调减少（上一帧 $previousLeftM，这一帧 $leftM）", leftM <= previousLeftM + 1e-6)
            previousLeftM = leftM
        }
        assertTrue("200 帧 × 100 km 之后应已对准，实际剩 ${previousLeftM}m", previousLeftM < 1.0)
    }

    @Test
    fun `一步大于剩余弧长时直接落在目标上而不是穿过去`() {
        val next =
            GroundTrackAlign.stepToward(equatorPrimeMeridian, equatorEast90, 1e12, earthRadiusM)
        assertEquals(0.0, GroundTrackAlign.angularSeparationDegrees(next, equatorEast90), 1e-9)
    }

    @Test
    fun `极点与反向输入不产生NaN`() {
        val northPole = DoubleVec3(0.0, 1.0, 0.0)
        val southPole = DoubleVec3(0.0, -1.0, 0.0)

        val fromPole = GroundTrackAlign.stepToward(northPole, equatorEast90, 50_000.0, earthRadiusM)
        assertTrue("从极点出发也必须是有限单位向量", fromPole.length().let { it.isFinite() && kotlin.math.abs(it - 1.0) < 1e-9 })

        // 正对面（180°）没有唯一大圆：只要求"走了一步、仍是合法方向"。
        val opposite = GroundTrackAlign.stepToward(northPole, southPole, 50_000.0, earthRadiusM)
        assertTrue("反向走一步仍须是有限单位向量", opposite.length().let { it.isFinite() && kotlin.math.abs(it - 1.0) < 1e-9 })
        val movedDegrees = GroundTrackAlign.angularSeparationDegrees(northPole, opposite)
        assertTrue("应真的转了一步，而不是原地不动", movedDegrees > 0.1)
    }

    @Test
    fun `非法半径或非正步长时原地不动`() {
        assertEquals(
            equatorPrimeMeridian,
            GroundTrackAlign.stepToward(equatorPrimeMeridian, equatorEast90, 1000.0, 0.0),
        )
        assertEquals(
            equatorPrimeMeridian,
            GroundTrackAlign.stepToward(equatorPrimeMeridian, equatorEast90, 0.0, earthRadiusM),
        )
        assertEquals(
            equatorPrimeMeridian,
            GroundTrackAlign.stepToward(equatorPrimeMeridian, equatorEast90, Double.NaN, earthRadiusM),
        )
        assertTrue(
            "非法半径时弧长读数是 NaN（未知），不是 0",
            GroundTrackAlign.arcDistanceM(equatorPrimeMeridian, equatorEast90, Double.NaN).isNaN(),
        )
    }
}
