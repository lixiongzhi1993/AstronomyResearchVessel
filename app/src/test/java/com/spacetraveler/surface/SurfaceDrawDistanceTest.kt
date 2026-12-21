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
    fun `超出上限时按 100 km 封顶`() {
        // 100 m 现在**够**（1.2·D ≈ 42.8 km < 100 km）：出舱 / 飞行模式的地板 100 m
        // 从此落在真几何带内（见 SurfaceContact 的注释）。
        assertTrue(
            "100 m 高时 1.2D 约 42.8 km，不该被上限夹住",
            SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 100.0) <
                SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
        )
        assertEquals(
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
            SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 600.0),
            1e-6,
        )
        assertEquals(
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
            SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 25_000.0),
            1e-6,
        )
    }

    @Test
    fun `同一高度下不同天体视距差两个量级`() {
        val asteroid = SurfaceDrawDistance.groundDrawDistanceM(asteroidRadiusM, 9.0)
        val earth = SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 9.0)
        assertEquals("1 km 小行星 9 m 高约 161 m", 161.0, asteroid, 3.0)
        assertTrue("地球应比小行星远 50 倍以上", earth > asteroid * 50.0)
        // 封顶只在"天体很大 + 高度也不低"时发生：木星 9 m 的 1.2D 才 42.6 km，够不上 100 km。
        assertEquals(
            "木星 600 m 时已被 100 km 封顶",
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
            SurfaceDrawDistance.groundDrawDistanceM(jupiterRadiusM, 600.0),
            1e-6,
        )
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

    // ---------------- 地面视距与深度可靠线（接管门退场后仅剩的两条不变式） ----------------

    @Test
    fun `视距上限必须留在深度可靠线以内`() {
        // 深度缓冲 40 km 内可靠（KB 06 §4.0.6）；视距上限只是"要画多远"，
        // 渲染侧再由 `TerrainRenderCompression` 压进这 100 km 以内。
        assertTrue(
            "地面视距上限 ${SurfaceDrawDistance.GROUND_DRAW_CEILING_M}m 超过深度可缩放的安全上限",
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M <= 150_000.0,
        )
    }

    @Test
    fun `地面视距在高空被上限夹住而地平覆盖不被夹`() {
        // 两个口径的分工：`groundDrawDistanceM` 是**渲染**预算（夹到上限），
        // `horizonReachM` 是**规划**真值（不夹）。混用会让远带被误判成"画不到地平"。
        val high = SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 985_000.0)
        assertEquals(SurfaceDrawDistance.GROUND_DRAW_CEILING_M, high, 1e-6)
        assertTrue(
            "规划覆盖必须大于渲染上限（否则压缩系数恒为 1）",
            SurfaceDrawDistance.horizonReachM(earthRadiusM, 985_000.0) > high,
        )
    }

    // ---------------- 全程分级加载（2026-12-11：接管门已退场） ----------------

    @Test
    fun `地平覆盖随高度单调增长且不夹到上限`() {
        // `horizonReachM` 是"要画到地平线需要多远"的**真实**覆盖，不再夹到 100 km。
        // 夹断发生在渲染侧（`TerrainRenderCompression`），不在规划判据里 ——
        // 两个口径混在一起会让"200 km 高度只画 100 km"重新变成产品上限。
        var previous = 0.0
        for (h in listOf(1.0, 100.0, 1_000.0, 10_000.0, 100_000.0, 985_000.0)) {
            val reach = SurfaceDrawDistance.horizonReachM(earthRadiusM, h)
            assertTrue("h=$h：地平覆盖必须随高度增长（上一档 $previous，本档 $reach）", reach > previous)
            previous = reach
        }
        // 985 km ≈ 1.12 倍地球半径：1.2 × 地平距 ≈ 4.41e6 m（地平距本身 3 677 km）。
        // 注意这不是 §8.1 探针表的"覆盖"（那里是 30° 半角内的球冠弧长 3 335 km），两个量不同名。
        val high = SurfaceDrawDistance.horizonReachM(earthRadiusM, 985_000.0)
        assertTrue("985 km 的地平覆盖 ${high}m 偏离 1.2×地平距（≈4.41e6 m）", high in 4_300_000.0..4_500_000.0)
    }

    @Test
    fun `地平覆盖对小天体也不退化成零`() {
        // 1 km 小行星离地 9 m：覆盖必须是有限正数，且远小于地球同高度
        val small = SurfaceDrawDistance.horizonReachM(asteroidRadiusM, 9.0)
        assertTrue("小行星覆盖必须为正：$small", small > 0.0 && small.isFinite())
        assertTrue("小行星覆盖必须远小于地球：$small", small < SurfaceDrawDistance.horizonReachM(earthRadiusM, 9.0))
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
