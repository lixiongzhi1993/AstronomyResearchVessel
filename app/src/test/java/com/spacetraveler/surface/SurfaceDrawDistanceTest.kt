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
        // 100 m 现在**够**（1.2·D ≈ 42.8 km < 100 km），这是本次抬上限的要害：
        // 出舱/飞行模式的地板 100 m 从此落在真几何带内（见 SurfaceContact 的注释）。
        assertTrue("100 m 高时 1.2D 约 42.8 km，应当够到地平线", SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, 100.0))
        assertFalse("600 m 高时 1.2D 约 105 km，超过 100 km 上限", SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, 600.0))
        assertEquals(
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
            SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, 600.0),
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

    // ---------------- canUseTerrainBand / θ_ground ----------------

    @Test
    fun `9 m 与 100 m 都允许收地形_600 m 不允许`() {
        assertTrue(SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, 9.0))
        // 100 m 由"不允许"变成"允许"（2026-11-30 抬上限）：它正好是飞行模式的地板，
        // 旧值下地板上的窗外是 T2 画的地，新版是真几何。
        assertTrue(SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, 100.0))
        assertFalse(SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, 600.0))
    }

    @Test
    fun `退带判据必须严格宽于进带判据`() {
        // 单调包含：刚接管（canUseTerrainBand = true）时绝不能被判退带，否则接管当帧就结束。
        for (h in listOf(0.5, 5.0, 87.0, 300.0, 545.0, 560.0, 600.0, 4_900.0)) {
            if (SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, h)) {
                assertTrue(
                    "h=$h 允许进带却不允许留带：两个判据的反了",
                    SurfaceDrawDistance.canKeepTerrainBand(earthRadiusM, h),
                )
            }
        }
        // 滞回区：545 m（进带上沿）判假、**578 m** 之前仍判真 —— 这就是"起飞不硬切"的那段高度。
        // 1.03 作用在视距上，h ≈ D²/(2R) ⇒ 高度上放大到 6.1%（实测 `T3-EXIT 开始交接 578.4m`）。
        assertEquals(545.0, SurfaceDrawDistance.altitudeForHalfAngleM(
            SurfaceDrawDistance.groundCeilingAngleRad(earthRadiusM), earthRadiusM), 2.0)
        assertFalse(SurfaceDrawDistance.canKeepTerrainBand(earthRadiusM, 700.0))
        assertTrue(
            "1.03 倍滞回应让 545–578 m 之间继续留带",
            SurfaceDrawDistance.canKeepTerrainBand(earthRadiusM, 550.0),
        )
        assertTrue(
            "578 m 仍在滞回区里（差 0.2 m）",
            SurfaceDrawDistance.canKeepTerrainBand(earthRadiusM, 577.0),
        )
        assertFalse(
            "579 m 已越过 103 km 视距的滞回上沿",
            SurfaceDrawDistance.canKeepTerrainBand(earthRadiusM, 579.0),
        )
    }

    @Test
    fun `100 km 上限在地球上够到 545 m`() {
        val angle = SurfaceDrawDistance.groundCeilingAngleRad(earthRadiusM)
        val altitude = SurfaceDrawDistance.altitudeForHalfAngleM(angle, earthRadiusM)
        // 旧值（40 km）是 87 m。545 m 是它 6.3 倍 —— 这条就是"真几何从多高开始存在"。
        assertEquals(545.0, altitude, 2.0)
        // 该高度下视距刚好等于上限（这就是"反解"的意思）
        assertEquals(
            SurfaceDrawDistance.GROUND_DRAW_CEILING_M,
            SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, altitude),
            20.0,
        )
        // 角度必须远大于 85°：85° 对应 24.3 km、557 km 地平线，100 km 上限还差 5.6 倍
        assertTrue("θ_ground 应接近 89.25°，实际 ${angle / oneDegree}°", angle > 88.5 * oneDegree)
    }

    @Test
    fun `87 米以下的视距与旧上限逐位相同`() {
        // 抬上限只应该改变 87 m 以上：min(k·D(h), 上限) 在低空根本不触发上限，
        // 所以这两条曲线在 h ≤ 87 m 必须完全相同（不是"接近"）。
        for (h in listOf(0.5, 1.7, 5.0, 9.0, 50.0, 87.0)) {
            val newValue = SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, h)
            val oldValue = SurfaceDrawDistance.groundDrawDistanceM(earthRadiusM, h, ceilingM = 40_000.0)
            assertEquals("离地 ${h}m 的视距被抬上限改动了", oldValue, newValue, 0.0)
        }
    }

    @Test
    fun `视距上限必须留在深度可靠线以内`() {
        // 判据来自 changes/2026-11-17-depth-buffer-measured.md §2.4：~150 km 以上深度不再遮挡。
        // 天空层半径 = 1.5 × 上限，必须 ≤ 那条线，否则穹顶会从地形后面钻出来（BUG-0217 回归）。
        val depthReliableCeilingM = 150_000.0
        assertTrue(
            "1.5 × 上限 ${SurfaceDrawDistance.GROUND_HORIZON_MARGIN * SurfaceDrawDistance.GROUND_DRAW_CEILING_M} " +
                "超过了深度可靠线 $depthReliableCeilingM",
            SurfaceDrawDistance.GROUND_HORIZON_MARGIN * SurfaceDrawDistance.GROUND_DRAW_CEILING_M <= depthReliableCeilingM,
        )
    }

    @Test
    fun `85 度不是 T3 入口`() {
        val altitudeAt85 = SurfaceDrawDistance.altitudeForHalfAngleM(85.0 * oneDegree, earthRadiusM)
        assertEquals(24_300.0, altitudeAt85, 300.0)
        assertFalse(
            "85° 那个高度要 668 km 视距，100 km 上限不可能覆盖",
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

    // ---------------- 门外预装配带（甲，2026-11-30） ----------------

    @Test
    fun `预装配带严格包含接管带`() {
        // 单调包含是这条设计的前提：接管分支自己会装，只有"门关着"的时候才需要预装配。
        // 若哪天反过来（某个高度能画但不能装），预装配就永远跑不到，根因 F-b 会原样回来。
        for (h in listOf(0.5, 5.0, 87.0, 480.0, 545.0, 1_000.0, 2_000.0)) {
            val inTerrainBand = SurfaceDrawDistance.canUseTerrainBand(earthRadiusM, h)
            val inPreloadBand = SurfaceDrawDistance.inPreloadBand(earthRadiusM, h)
            assertTrue("离地 ${h}m 能在 T3 里画，却不在预装配带内", !inTerrainBand || inPreloadBand)
        }
        assertTrue("545 m 是接管高度，必须在两者之内", SurfaceDrawDistance.inPreloadBand(earthRadiusM, 545.0))
        assertTrue("600 m 已在接管高度之上，但仍在预装配带内", SurfaceDrawDistance.inPreloadBand(earthRadiusM, 600.0))
    }

    @Test
    fun `地球预装配上沿约 4_900 m_是接管高度的九倍`() {
        // 2026-11-30 第二轮实测（模拟器）：倍数 2.0（2 180 m）时门外 8.9 s 只装出 7/9 块，
        // 门开时仍差 2 块 ⇒ 接管被推后 1.7 s。倍数 3.0 给到 4 903 m，实测门开那帧就有 10 块。
        // 单块生成实测 1.7–3.3 s（721 顶点，模拟器 CPU），所以带宽由"单块速度"决定而不是秒数。
        val ceiling = SurfaceDrawDistance.preloadCeilingAltitudeM(earthRadiusM)
        assertEquals(4_903.0, ceiling, 30.0)
        val gate = SurfaceDrawDistance.altitudeForHalfAngleM(
            SurfaceDrawDistance.groundCeilingAngleRad(earthRadiusM),
            earthRadiusM,
        )
        assertEquals("预装配上沿 ≈ 9 × 接管高度（视距倍数 3 的几何后果）", 9.0, ceiling / gate, 0.3)
        // 上沿之上不再预装配：否则 25 km 巡航就会开始占建件预算
        assertFalse(SurfaceDrawDistance.inPreloadBand(earthRadiusM, ceiling * 1.01))
        assertFalse("25 km 高度不该预装配", SurfaceDrawDistance.inPreloadBand(earthRadiusM, 25_000.0))
    }

    @Test
    fun `预装配带在 200 m 每秒下降时仍给出 8 秒以上`() {
        // 实测装配 2.629 s（64 槽位）；这条锁保证"最快常规进场"也有 3 倍余量。
        // 若哪天有人把 PRELOAD_REACH_MULTIPLE 调小到 1.2，这里会第一个红。
        val ceiling = SurfaceDrawDistance.preloadCeilingAltitudeM(earthRadiusM)
        val gate = SurfaceDrawDistance.altitudeForHalfAngleM(
            SurfaceDrawDistance.groundCeilingAngleRad(earthRadiusM),
            earthRadiusM,
        )
        val seconds = (ceiling - gate) / 200.0
        assertTrue("200 m/s 下降只给了 ${seconds}s，少于 8 s", seconds >= 8.0)
        val assemblySeconds = 2.629
        assertTrue("余量必须 ≥ 3 倍实测装配耗时（${assemblySeconds}s）", seconds >= assemblySeconds * 3.0)
    }

    @Test
    fun `预装配带在小天体上也成立`() {
        // 1 km 小行星：接管高度只有几米，预装配带仍然严格更宽 —— 这条路径不能因为
        // "小天体上限从来不是约束"就退化成"不预装配"。
        assertTrue(SurfaceDrawDistance.inPreloadBand(asteroidRadiusM, 9.0))
        assertTrue(SurfaceDrawDistance.inPreloadBand(moonRadiusM, 9.0))
        assertTrue(
            "预装配上沿必须高于接管高度（小天体）",
            SurfaceDrawDistance.preloadCeilingAltitudeM(asteroidRadiusM) >
                SurfaceDrawDistance.altitudeForHalfAngleM(
                    SurfaceDrawDistance.groundCeilingAngleRad(asteroidRadiusM),
                    asteroidRadiusM,
                ),
        )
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
