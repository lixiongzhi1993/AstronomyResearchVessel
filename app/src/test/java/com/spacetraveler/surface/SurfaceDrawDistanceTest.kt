package com.spacetraveler.surface

import com.spacetraveler.planet.BodyScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * R-T3-3「可见极限分三段」的数值锁。
 *
 * ## 为什么这些数字必须钉死
 *
 * 这一层全是**算术**，但算错的后果是画面看出来的："地面视距比整颗小行星还大"、
 * "贴地时地平线外露出世界尽头"、"下降途中天空突然塌一下"。三者都不会抛异常，
 * 只会在某颗天体上看起来不对 —— 而那时已经很难反推是哪个系数错了。
 *
 * 所以这里断言的是**判据与量级**（地球 9 m 是 10.7 km 级、小行星是百米级），
 * 不是"某一位小数"。任何一条改动如果让这些数字偏移一个量级，单测就会先红。
 */
class SurfaceDrawDistanceTest {

    private val earthRadiusM = BodyScale.EARTH_RADIUS_M
    private val moonRadiusM = 1_737_000.0
    private val asteroidRadiusM = 1_000.0
    private val jupiterRadiusM = 69_911_000.0

    private val oneDegree = PI / 180.0

    // ---------------- 地平距与地面视距 ----------------

    @Test
    fun `地球贴地 9 m 的地平距约 10_7 km`() {
        val horizon = SurfaceDrawDistance.horizonDistanceM(earthRadiusM, 9.0)
        assertEquals(10.71, horizon / 1000.0, 0.02)
    }

    @Test
    fun `地面视距是地平距的 1_2 倍`() {
        val horizon = SurfaceDrawDistance.horizonDistanceM(earthRadiusM, 9.0)
        val ground = SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 9.0)
        assertEquals(1.2 * horizon, ground, 1e-6)
    }

    @Test
    fun `站姿 1_7 m 时地球视距约 5_6 km`() {
        val ground = SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 1.7)
        assertEquals(5.58, ground / 1000.0, 0.05)
    }

    @Test
    fun `超出上限时按 40 km 封顶`() {
        assertTrue("100 m 高时 1.2D 已超过 40 km", !SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, 100.0))
        assertEquals(
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
            SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 100.0),
            1e-6,
        )
    }

    @Test
    fun `同一高度下不同天体视距差两个量级`() {
        val asteroid = SurfaceDrawDistance.groundDrawDistanceM(asteroidRadiusM, 9.0)
        val earth = SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 9.0)
        val jupiter = SurfaceDrawDistance.groundDrawDistanceM(jupiterRadiusM, 9.0)
        assertEquals("1 km 小行星 9 m 高约 161 m", 161.0, asteroid, 3.0)
        assertTrue("地球应比小行星远 50 倍以上", earth > asteroid * 50.0)
        assertEquals("木星已被 40 km 封顶", SurfaceDrawDistance.GROUND_DRAW_CEILING_M, jupiter, 1e-6)
    }

    @Test
    fun `高度为零时不会退化成零视距`() {
        val ground = SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 0.0)
        assertTrue("h = 0 应按下限 $MIN_EYE 处理，得到正视距", ground > 0.0)
        assertEquals(
            SurfaceDrawDistance.GROUND_HORIZON_MARGIN *
                SurfaceDrawDistance.horizonDistanceM(earthRadiusM, SurfaceDrawDistance.MIN_EYE_ALTITUDE_M),
            ground,
            1e-6,
        )
    }

    // ---------------- canUseTerrainBand / θ_ground ----------------

    @Test
    fun `9 m 悬停允许收地形_100 m 不允许`() {
        assertTrue(SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, 9.0))
        assertFalse(SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, 100.0))
    }

    @Test
    fun `40 km 上限在地球上只够到 87 m`() {
        val angle = SurfaceDrawDistance.groundCeilingAngleRad(earthRadiusM)
        val altitude = SurfaceDrawDistance.altitudeForHalfAngleM(angle, earthRadiusM)
        assertEquals(87.0, altitude, 1.0)
        // 该高度下视距刚好等于上限（这就是"反解"的意思）
        assertEquals(
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
            SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, altitude),
            5.0,
        )
        // 角度必须远大于 85°：85° 对应 24.3 km、557 km 地平线，40 km 差 17 倍
        assertTrue("θ_ground 应接近 89.7°，实际 ${angle / oneDegree}°", angle > 89.0 * oneDegree)
    }

    @Test
    fun `85 度不是 T3 入口`() {
        val altitudeAt85 = SurfaceDrawDistance.altitudeForHalfAngleM(85.0 * oneDegree, earthRadiusM)
        assertEquals(24_300.0, altitudeAt85, 300.0)
        assertFalse(
            "85° 那个高度要 668 km 视距，40 km 上限不可能覆盖",
            SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, altitudeAt85),
        )
    }

    @Test
    fun `小天体上视距上限永远不是约束`() {
        // 1 km 小行星：40 km 上限对应的高度远超"整颗星"的尺度 ⇒ 任何贴地高度都能收地形
        val angle = SurfaceDrawDistance.groundCeilingAngleRad(asteroidRadiusM)
        assertTrue("小天体的 θ_ground 应远小于 60°，实际 ${angle / oneDegree}°", angle < PI / 3.0)
        assertTrue(SurfaceDrawDistance.canUseTerrainBand(asteroidRadiusM, 9.0))
        assertTrue(SurfaceDrawDistance.canUseTerrainBand(moonRadiusM, 9.0))
    }

    // ---------------- 接管带 ----------------

    @Test
    fun `接管带在 60 度开始、在 θ_ground 结束`() {
        val groundAngle = SurfaceDrawDistance.groundCeilingAngleRad(earthRadiusM)
        assertEquals(
            0.0,
            SurfaceDrawDistance.handoverFraction(PI / 3.0, earthRadiusM),
            1e-9,
        )
        assertEquals(
            1.0,
            SurfaceDrawDistance.handoverFraction(groundAngle, earthRadiusM),
            1e-9,
        )
    }

    @Test
    fun `接管带进度单调不减`() {
        val groundAngle = SurfaceDrawDistance.groundCeilingAngleRad(earthRadiusM)
        var previous = -1.0
        for (step in 0..40) {
            val angle = PI / 3.0 + (groundAngle - PI / 3.0) * step / 40.0
            val t = SurfaceDrawDistance.handoverFraction(angle, earthRadiusM)
            assertTrue("t 必须单调不减（step=$step t=$t）", t >= previous - 1e-12)
            previous = t
        }
        assertEquals(1.0, previous, 1e-9)
    }

    @Test
    fun `接管带外的进度被夹在 0 与 1`() {
        assertEquals(0.0, SurfaceDrawDistance.handoverFraction(10.0 * oneDegree, earthRadiusM), 1e-12)
        assertEquals(
            1.0,
            SurfaceDrawDistance.handoverFraction(89.99 * oneDegree, earthRadiusM),
            1e-12,
        )
    }

    @Test
    fun `小天体的接管带退化成硬切`() {
        // θ_ground < 60° ⇒ 一进 T3 就完全用地面试距
        assertEquals(
            1.0,
            SurfaceDrawDistance.handoverFraction(PI / 3.0, asteroidRadiusM),
            1e-12,
        )
        assertEquals(
            0.0,
            SurfaceDrawDistance.handoverFraction(PI / 3.0 - 0.01, asteroidRadiusM),
            1e-12,
        )
    }

    @Test
    fun `对数插值在中点是几何平均`() {
        val space = SurfaceDrawDistance.SPACE_DRAW_DISTANCE_M
        val ground = 12_850.0
        val middle = SurfaceDrawDistance.handoverDrawDistanceM(space, ground, 0.5)
        assertEquals(kotlin.math.sqrt(space * ground), middle, middle * 1e-9)
        // 线性插值会给出 5e11（等于没缩水），这里必须明显更小
        assertTrue("中点必须远小于线性插值的 5e11", middle < 1e9)
    }

    @Test
    fun `接管带两端分别给出太空段与地面段`() {
        val space = SurfaceDrawDistance.SPACE_DRAW_DISTANCE_M
        val ground = 12_850.0
        assertEquals(space, SurfaceDrawDistance.handoverDrawDistanceM(space, ground, 0.0), 1e-3)
        assertEquals(ground, SurfaceDrawDistance.handoverDrawDistanceM(space, ground, 1.0), 1e-9)
    }

    @Test
    fun `接管带内严格单调递减`() {
        val space = SurfaceDrawDistance.SPACE_DRAW_DISTANCE_M
        val ground = 12_850.0
        var previous = Double.MAX_VALUE
        for (step in 0..20) {
            val t = step / 20.0
            val distance = SurfaceDrawDistance.handoverDrawDistanceM(space, ground, t)
            assertTrue("t=$t 时必须比上一档更近（$distance ≥ $previous）", distance < previous)
            previous = distance
        }
    }

    @Test
    fun `太空段视距低于能力门槛时直接拒绝`() {
        val failure =
            runCatching {
                SurfaceDrawDistance.handoverDrawDistanceM(
                    spaceDrawDistanceM = 1.0e9,
                    groundDrawDistanceM = 12_850.0,
                    t = 0.5,
                )
            }.exceptionOrNull()
        assertTrue("降太空视距必须被 require 拦住", failure is IllegalArgumentException)
    }

    // ---------------- 表面角位移 ----------------

    @Test
    fun `地球走 111_2 km 星空转 1 度`() {
        val radians = SurfaceDrawDistance.surfaceAngularTravelRad(111_200.0, earthRadiusM)
        assertEquals(1.0, radians / oneDegree, 0.01)
    }

    @Test
    fun `1 km 小行星走 17_5 m 星空转 1 度`() {
        val radians = SurfaceDrawDistance.surfaceAngularTravelRad(17.5, asteroidRadiusM)
        assertEquals(1.0, radians / oneDegree, 0.05)
    }

    @Test
    fun `表面角位移与半径成反比`() {
        val earth = SurfaceDrawDistance.surfaceAngularTravelRad(1000.0, earthRadiusM)
        val asteroid = SurfaceDrawDistance.surfaceAngularTravelRad(1000.0, asteroidRadiusM)
        assertEquals("走同样米数，半径小 6371 倍则角度大 6371 倍", 6371.0, asteroid / earth, 1.0)
    }

    private companion object {
        const val MIN_EYE = SurfaceDrawDistance.MIN_EYE_ALTITUDE_M
    }
}
