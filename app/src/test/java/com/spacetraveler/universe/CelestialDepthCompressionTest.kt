package com.spacetraveler.universe

import com.spacetraveler.universe.CelestialDepthCompression
import com.spacetraveler.universe.CelestialRenderPlacement
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 巡航径向压缩：角径保真、近限 C¹、单调连续。
 *
 * 算法出处见 `CelestialDepthCompression` 文件头（InertialRef / ADR-0003）。
 */
class CelestialDepthCompressionTest {

    /** 太阳型主星半径（AU）：约 0.00465 AU。 */
    private val starRadiusAu = 0.00465

    /** 到站落点距（AU）：14° 半角约定量级。 */
    private val arrivalDistanceAu = 0.0187

    /** 到站渲染距（米）：舷窗壳典型值。 */
    private val arrivalRenderM = 10.0

    private fun place(distanceAu: Double): CelestialRenderPlacement =
        CelestialDepthCompression.placementOf(
            radiusAu = starRadiusAu,
            distanceAu = distanceAu,
            arrivalDistanceAu = arrivalDistanceAu,
            arrivalRenderDistanceM = arrivalRenderM,
        )

    @Test
    fun `渲染角径与物理 asin 一致`() {
        for (scale in listOf(0.5, 1.0, 2.0, 5.0, 20.0, 100.0)) {
            val dAu = arrivalDistanceAu * scale
            val placement = place(dAu)
            val expectedDeg = Math.toDegrees(asin(starRadiusAu / dAu))
            assertEquals("scale=$scale", expectedDeg, placement.halfAngleDegrees, 1e-9)
            val renderedDeg =
                Math.toDegrees(asin(placement.renderRadiusM / placement.renderDistanceM))
            assertEquals("scale=$scale rendered", expectedDeg, renderedDeg, 1e-9)
        }
    }

    @Test
    fun `贴表面时角径趋近90度而不是卡在45度`() {
        // 这条守的是 2026-11-03 修的缺陷：`atan` 的天花板是 45°，
        // 于是 T1→T2（60°）与 T2→T3（85°）边界永远不可达、天体贴脸也不铺满视野。
        //
        // 判据按高度排：h = 0.4R 时刚刚越过 45°，h = 0.001R 时必须逼近 90°。
        val altitudes = listOf(0.4, 0.1, 0.01, 0.001, 0.0001)
        var previous = 0.0
        for (altitudeFraction in altitudes) {
            val radiusAu = 1.0
            val dAu = radiusAu * (1.0 + altitudeFraction)
            val placement =
                CelestialDepthCompression.placementOf(
                    radiusAu = radiusAu,
                    distanceAu = dAu,
                    arrivalDistanceAu = dAu * 10.0,
                    arrivalRenderDistanceM = 10.0,
                )
            val expectedDeg = Math.toDegrees(asin(1.0 / (1.0 + altitudeFraction)))
            assertEquals(
                "h=${altitudeFraction}R",
                expectedDeg,
                placement.physicalHalfAngleDegrees,
                1e-9,
            )
            assertTrue(
                "角径必须随高度降低单调增大：h=${altitudeFraction}R 得到 " +
                    "${placement.physicalHalfAngleDegrees}°（上一个 $previous°）",
                placement.physicalHalfAngleDegrees > previous,
            )
            previous = placement.physicalHalfAngleDegrees
        }
        assertTrue(
            "h=0.4R 必须已越过 atan 的 45° 天花板",
            Math.toDegrees(asin(1.0 / 1.4)) > 45.0,
        )
        assertTrue("贴表面时必须逼近 90°，实际 $previous°", previous > 89.0)
    }

    @Test
    fun `到站时理想距等于壳距且不做压缩`() {
        val placement = place(arrivalDistanceAu)
        assertEquals(arrivalRenderM, placement.idealRenderDistanceM, 1e-12)
        assertEquals(arrivalRenderM, placement.renderDistanceM, 1e-12)
        val expectedR = sin(asin(starRadiusAu / arrivalDistanceAu)) * arrivalRenderM
        assertEquals(expectedR, placement.renderRadiusM, 1e-12)
    }

    @Test
    fun `贴脸时球面必须停在窗平面之后`() {
        // 2026-11-03 用户截图：贴近恒星时看到的是**内表面**，而且"永远不变大"。
        // 根因：clearance 从**眼睛**量，球面被钉在脸前 0.35 m —— 距离恒定 ⇒ 既像在内部、
        // 又不可能有逼近感。而舷窗只渲染窗外的世界，眼睛在窗后 4.47 m（实测）。
        //
        // 判据：球面 ≥ 窗平面 + 0.35 m，且角径仍要盖满舷窗（半角 7.5° × 5.0°）。
        val eyeToWindowM = 4.47
        val skyBodyDepthM = 9.0
        val clearance = eyeToWindowM + CelestialDepthCompression.MIN_EYE_CLEARANCE_M
        val radiusAu = 0.004390
        // 主星表面刷回高度：太阳级恒星约 0.1% R，物理半角 ≈ 87.4°
        val distanceAu = radiusAu * 1.001
        val placement =
            CelestialDepthCompression.placementOf(
                radiusAu = radiusAu,
                distanceAu = distanceAu,
                arrivalDistanceAu = 0.0187,
                arrivalRenderDistanceM = 10.0,
                maxRenderDistanceM = skyBodyDepthM,
                minEyeClearanceM = clearance,
            )
        val eyeClearanceM = placement.renderDistanceM - placement.renderRadiusM
        assertTrue(
            "眼净空 $eyeClearanceM 必须 ≥ 眼到窗 $eyeToWindowM + 0.35（否则球面插进房间）",
            eyeClearanceM >= eyeToWindowM + CelestialDepthCompression.MIN_EYE_CLEARANCE_M - 1e-9,
        )
        assertTrue(
            "球心距不得越出天球可画深度",
            placement.renderDistanceM <= skyBodyDepthM + 1e-9,
        )
        // 舷窗 1.2 × 0.8 m、距眼 4.47 m ⇒ 半角 7.65° × 5.11°
        assertTrue(
            "角径 ${placement.halfAngleDegrees}° 必须盖满舷窗（水平半角 7.65°）",
            placement.halfAngleDegrees > 7.65,
        )
    }

    @Test
    fun `球面被窗平面推开时角径才会真的随逼近增长`() {
        // "没有指数级变大"的根因是球面距离恒定。修好之后：
        // 在角径还没撞到窗平面钳制的那一段（≤ 约 28°），渲染角径必须**跟着物理角径走**。
        val eyeToWindowM = 4.47
        val skyBodyDepthM = 9.0
        val clearance = eyeToWindowM + CelestialDepthCompression.MIN_EYE_CLEARANCE_M
        val radiusAu = 0.004390
        var previous = 0.0
        for (halfAngleDeg in listOf(8.0, 12.0, 16.0, 20.0, 24.0)) {
            val sinHalf = kotlin.math.sin(Math.toRadians(halfAngleDeg))
            val distanceAu = radiusAu / sinHalf
            val placement =
                CelestialDepthCompression.placementOf(
                    radiusAu = radiusAu,
                    distanceAu = distanceAu,
                    arrivalDistanceAu = 0.0187,
                    arrivalRenderDistanceM = 10.0,
                    maxRenderDistanceM = skyBodyDepthM,
                    minEyeClearanceM = clearance,
                )
            assertEquals(
                "${halfAngleDeg}° 的渲染角径必须保真（这一段还没撞到窗平面钳制）",
                halfAngleDeg,
                placement.halfAngleDegrees,
                1e-6,
            )
            assertTrue(
                "${halfAngleDeg}° 必须比上一档更大（单调增长，实际 ${placement.halfAngleDegrees}）",
                placement.halfAngleDegrees > previous,
            )
            previous = placement.halfAngleDegrees
        }
    }

    @Test
    fun `近距靠推远球心保角径而不是缩半径`() {
        // 旧实现在这里会缩半径 → 角径回收（越近反而越小）。现在的判据是：
        // ① 渲染角径仍等于物理角径；② 球面恰好停在眼睛前方净空处。
        val radiusAu = 1.0
        for (altitudeFraction in listOf(0.5, 0.1, 0.01)) {
            val dAu = radiusAu * (1.0 + altitudeFraction)
            val placement =
                CelestialDepthCompression.placementOf(
                    radiusAu = radiusAu,
                    distanceAu = dAu,
                    arrivalDistanceAu = dAu * 10.0,
                    arrivalRenderDistanceM = 10.0,
                )
            val physicalDeg = Math.toDegrees(asin(1.0 / (1.0 + altitudeFraction)))
            assertEquals(
                "h=${altitudeFraction}R 的渲染角径必须保真",
                physicalDeg,
                placement.halfAngleDegrees,
                1e-6,
            )
            assertEquals(
                "h=${altitudeFraction}R 的球面必须停在净空处",
                CelestialDepthCompression.MIN_EYE_CLEARANCE_M,
                placement.renderDistanceM - placement.renderRadiusM,
                1e-9,
            )
        }
    }

    @Test
    fun `壳深不足时回收角径但仍不穿眼`() {
        val radiusAu = 1.0
        val dAu = radiusAu * 1.0001
        val placement =
            CelestialDepthCompression.placementOf(
                radiusAu = radiusAu,
                distanceAu = dAu,
                arrivalDistanceAu = 10.0,
                arrivalRenderDistanceM = 10.0,
                maxRenderDistanceM = 9.5,
            )
        assertEquals("球心不得超出壳深上限", 9.5, placement.renderDistanceM, 1e-12)
        assertTrue(
            "壳深受限时角径必须回收（小于物理值）",
            placement.halfAngleDegrees < placement.physicalHalfAngleDegrees,
        )
        assertTrue(
            "回收后仍不得穿眼",
            placement.renderDistanceM - placement.renderRadiusM >=
                CelestialDepthCompression.MIN_EYE_CLEARANCE_M - 1e-9,
        )
    }

    @Test
    fun `近限处导数连续_shellSpan等于nearLimit时为1`() {
        val near = arrivalRenderM
        val span = near
        val left = CelestialDepthCompression.compressDerivative(near - 1e-9, near, span)
        val at = CelestialDepthCompression.compressDerivative(near, near, span)
        val right = CelestialDepthCompression.compressDerivative(near + 1e-9, near, span)
        assertEquals(1.0, left, 1e-12)
        assertEquals(1.0, at, 1e-12)
        assertEquals(1.0, right, 1e-6)
    }

    @Test
    fun `距离单调增大时压缩距与半径连续无跳`() {
        var previousD = Double.NaN
        var previousR = Double.NaN
        var previousIdeal = 0.0
        val steps = 200
        for (i in 0..steps) {
            val scale = 1.0 + i * (50.0 / steps)
            val placement = place(arrivalDistanceAu * scale)
            if (previousD.isFinite()) {
                assertTrue(
                    "d_c 应随远离单调不减 scale=$scale",
                    placement.renderDistanceM + 1e-12 >= previousD,
                )
                // 角径变小 ⇒ 同壳上半径应变小；允许数值噪声
                assertTrue(
                    "R_c 应随远离单调不增 scale=$scale",
                    placement.renderRadiusM <= previousR + 1e-9,
                )
                val jumpD = abs(placement.renderDistanceM - previousD)
                val jumpIdeal = abs(placement.idealRenderDistanceM - previousIdeal)
                // 压缩后的步长不应超过理想步长的若干倍（无离散重建尖峰）
                assertTrue(
                    "相邻帧 d_c 跳变过大 scale=$scale jump=$jumpD idealStep=$jumpIdeal",
                    jumpD <= jumpIdeal + 1e-9 || jumpIdeal < 1e-15,
                )
            }
            previousD = placement.renderDistanceM
            previousR = placement.renderRadiusM
            previousIdeal = placement.idealRenderDistanceM
        }
    }

    @Test
    fun `近限内压缩恒等`() {
        val near = 10.0
        val span = 10.0
        assertEquals(5.0, CelestialDepthCompression.compressDistanceM(5.0, near, span), 0.0)
        assertEquals(10.0, CelestialDepthCompression.compressDistanceM(10.0, near, span), 0.0)
    }

    @Test
    fun `非法入参不抛异常并给出有限退化值`() {
        val bad =
            CelestialDepthCompression.placementOf(
                radiusAu = -1.0,
                distanceAu = 1.0,
                arrivalDistanceAu = 1.0,
                arrivalRenderDistanceM = 10.0,
            )
        assertTrue(bad.renderDistanceM.isFinite() && bad.renderDistanceM > 0.0)
        assertEquals(0.0, bad.halfAngleDegrees, 0.0)
    }

    @Test
    fun `半角极大时半径被钳在眼睛前方间隙外`() {
        // d ≈ R → θ→45°+；再近则 tan(θ)·d 会超过 d
        val placement =
            CelestialDepthCompression.placementOf(
                radiusAu = 1.0,
                distanceAu = 1.001,
                arrivalDistanceAu = 10.0,
                arrivalRenderDistanceM = 10.0,
            )
        assertTrue(
            placement.renderDistanceM - placement.renderRadiusM >=
                CelestialDepthCompression.MIN_EYE_CLEARANCE_M - 1e-9,
        )
    }

    @Test
    fun `clampOutsideEye在间隙内缩小半径`() {
        val cleared = CelestialDepthCompression.clampOutsideEye(10.0, 10.0)
        assertEquals(10.0 - CelestialDepthCompression.MIN_EYE_CLEARANCE_M, cleared.renderRadiusM, 1e-12)
    }

    /**
     * 缩半径版的**渲染角径**必须与物理角径同一个式子（`asin`）。
     *
     * 缩半径是为了把球面推出眼睛前方，代价是角径回收；回收后的球在视野里就是
     * "半径 r、球心距 d 的球"，半角定义式仍是 `asin(r/d)`。
     * 修前这里用的是 `atan(r/d)`（0.35 m 间隙、10 m 球心距下 43.98° vs 74.80°），
     * 与本文件 `placementOf` 的口径冲突 —— 本断言就是拦住它的那一条。
     */
    @Test
    fun `clampOutsideEye的渲染角径与物理角径同口径`() {
        val cleared = CelestialDepthCompression.clampOutsideEye(10.0, 10.0)
        assertEquals(cleared.physicalHalfAngleDegrees, cleared.halfAngleDegrees, 1e-9)
        // 同口径的数值判据：asin(9.65/10)=74.80°；若用 atan 会得到 43.98°
        assertEquals(74.80, cleared.halfAngleDegrees, 0.01)
    }

    @Test
    fun `舷窗实测尺度下保真上限是27点7度`() {
        // 2026-11-03 模拟器读数：眼到窗 4.47 m + 0.35 m 间隙 = c 4.82 m，壳深 10 × 0.90 = 9 m。
        // sinθ = 1 − 4.82/9 = 0.46444 → 27.68°。这个数就是日志里"渲染角径停在 27.7°"的来源。
        val limit =
            CelestialDepthCompression.maxFaithfulHalfAngleDeg(
                minEyeClearanceM = 4.82,
                maxRenderDistanceM = 9.0,
            )
        assertEquals(27.68, limit, 0.02)
    }

    @Test
    fun `超过保真上限后渲染角径被回收`() {
        // 断言"上限"不是随便给的数：刚好在上限时仍保真，超过之后必然缩水。
        val clearance = 4.82
        val maxDistance = 9.0
        val limitRad =
            Math.toRadians(
                CelestialDepthCompression.maxFaithfulHalfAngleDeg(clearance, maxDistance),
            )
        fun halfAngleAt(physicalDeg: Double): Double {
            val sinHalf = sin(Math.toRadians(physicalDeg))
            val placement =
                CelestialDepthCompression.placementOf(
                    radiusAu = 1.0,
                    // 由 asin(R/d) = θ 反解距离，保证物理角就是传入的角
                    distanceAu = 1.0 / sinHalf,
                    arrivalDistanceAu = 100.0,
                    arrivalRenderDistanceM = 100.0,
                    maxRenderDistanceM = maxDistance,
                    minEyeClearanceM = clearance,
                )
            return Math.toDegrees(asin((placement.renderRadiusM / placement.renderDistanceM).coerceIn(0.0, 1.0)))
        }
        assertEquals(Math.toDegrees(limitRad), halfAngleAt(Math.toDegrees(limitRad)), 0.05)
        val beyond = Math.toDegrees(limitRad) + 15.0
        assertTrue("超过上限后必须回收角径", halfAngleAt(beyond) < beyond - 1.0)
    }

    @Test
    fun `保真上限的退化分支`() {
        // 不限制壳深 → 90°；间隙不小于壳深 → 连一点角都保不住。
        assertEquals(90.0, CelestialDepthCompression.maxFaithfulHalfAngleDeg(4.82, 0.0), 0.0)
        assertEquals(0.0, CelestialDepthCompression.maxFaithfulHalfAngleDeg(9.0, 9.0), 0.0)
    }
}
