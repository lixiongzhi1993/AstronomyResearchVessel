package com.spacetraveler.landing

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.TerrainHeightField
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LandingSite] / [LandingFootprint] / [LandingDescent] 的判据（纯函数，JVM 可测）。
 *
 * ## 为什么这些断言值得写
 *
 * 「降落按钮可点」是一个**玩家可见的二值结论**，而它的输入是三个人造门槛
 * （200 m / 30° / 3 m）。这类门槛最容易被"顺手调一下"改掉：改完仍然编译通过、
 * 模拟器里也能落，只是某些星球上再也找不到降落点（或反过来处处都能落）。
 * 所以门槛本身要用**人造地形**锁住：一块 20° 的坡必须给绿、40° 的必须给红。
 *
 * 人造足迹由 [patchOf] 直接构造 —— 不经过 `TerrainHeightField`，
 * 这样"倾角 20°"是构造出来的准确值，而不是噪声里量出来的近似值。
 */
class LandingSiteTest {

    // ---- 平整度与倾角 ----

    @Test
    fun `完全平坦的足迹是零倾角零起伏且可降落`() {
        val reading = LandingSite.assessPatch(patchOf { _, _ -> 0.0 }, altitudeM = 100.0)
        assertEquals(LandingSite.Verdict.READY, reading.verdict)
        assertEquals(0.0, reading.slopeDegrees, SLOPE_EPSILON_DEGREES)
        assertEquals(0.0, reading.roughnessM, RESIDUAL_EPSILON_M)
    }

    @Test
    fun `二十度的坡仍然是绿盘`() {
        val slopeRad = Math.toRadians(20.0)
        val reading = LandingSite.assessPatch(patchOf { east, _ -> tan(slopeRad) * east }, altitudeM = 80.0)
        assertEquals(20.0, reading.slopeDegrees, SLOPE_EPSILON_DEGREES)
        assertEquals(LandingSite.Verdict.READY, reading.verdict)
    }

    @Test
    fun `三十度以内仍然是绿盘`() {
        // 需求写的是"大于 30° 显示红色"，所以 30° 以内必须是绿的。
        // 这里不取正 30°：那是判据的刀刃，浮点最后一位就能把它翻成 TOO_STEEP，
        // 与"边界含不含在内"这个产品问题无关（产品口径见 `MAX_SLOPE_DEGREES` 的注释）。
        val slopeRad = Math.toRadians(29.5)
        val reading = LandingSite.assessPatch(patchOf { east, _ -> tan(slopeRad) * east }, altitudeM = 80.0)
        assertEquals(29.5, reading.slopeDegrees, SLOPE_EPSILON_DEGREES)
        assertEquals(LandingSite.Verdict.READY, reading.verdict)
    }

    @Test
    fun `四十度的坡是红盘`() {
        val slopeRad = Math.toRadians(40.0)
        val reading = LandingSite.assessPatch(patchOf { east, _ -> tan(slopeRad) * east }, altitudeM = 80.0)
        assertEquals(LandingSite.Verdict.TOO_STEEP, reading.verdict)
        assertFalse(reading.canLand)
    }

    @Test
    fun `平地上一块五米的石头判为太崎岖`() {
        // 中心抬起 5 m、其余为 0：最小二乘平面只抬 5/37 ≈ 0.14 m，残差约 4.9 m > 3 m。
        // 这正是"平地上有巨石"的形态（倾角为 0，但落上去会翻）。
        val reading =
            LandingSite.assessPatch(
                patchOf { east, north -> if (east == 0.0 && north == 0.0) 5.0 else 0.0 },
                altitudeM = 60.0,
            )
        assertEquals(LandingSite.Verdict.TOO_ROUGH, reading.verdict)
        assertTrue(reading.roughnessM > LandingSite.MAX_ROUGHNESS_M)
    }

    @Test
    fun `超过两百米不再评估地形`() {
        val reading = LandingSite.assessPatch(patchOf { _, _ -> 0.0 }, altitudeM = 250.0)
        assertEquals(LandingSite.Verdict.TOO_HIGH, reading.verdict)
        assertFalse(reading.canLand)
        // 太高时不该给出倾角 / 起伏读数（界面会写"降到 200 m 以下可降落"）
        assertTrue(reading.slopeDegrees.isNaN())
    }

    @Test
    fun `采样点太少时不冒充可降落`() {
        val patch = LandingSite.Patch(points = emptyList(), rings = 0, sectors = 0, footprintRadiusM = 10.0)
        assertEquals(LandingSite.Verdict.NO_TERRAIN, LandingSite.assessPatch(patch, 100.0).verdict)
    }

    // ---- 足迹半径 ----

    @Test
    fun `三四五三角形的外接圆半径是二点五`() {
        assertEquals(2.5, LandingFootprint.circumradiusM(0.0, 0.0, 3.0, 0.0, 0.0, 4.0), 1e-12)
    }

    @Test
    fun `三点共线时外接圆半径为无穷大`() {
        // 共线意味着"没有一个圆包住它们"：返回无穷让调用方判"足迹无意义"，
        // 而不是拿一个 0 去与门槛比较（0 会让任何地形都判成可降落）。
        val radius = LandingFootprint.circumradiusM(0.0, 0.0, 1.0, 1.0, 2.0, 2.0)
        assertTrue(radius.isInfinite())
    }

    @Test
    fun `现役起落架布局的足迹半径与实测真值一致`() {
        // 2026-11-24 起由 starship_v1_rigged.glb 的 LandingGear_Deploy 末帧实测：
        // 三点外接圆 4.022084 m（旧值 3.333 m 来自 hull_v1 的 14.40 倍缩放，已作废）。
        // 断言窄区间而不是相等：常数被"顺手调一下"时会立刻发现足迹尺寸变了。
        assertEquals(4.022084, LandingFootprint.radiusM, 1e-3)
    }

    // ---- 下沉剖面 ----

    @Test
    fun `下沉速度按反应时间限速（越近越慢且下限一米每秒）`() {
        // 2026-11-21 起与起飞共用 ReactionSpeedLaw：v = max(h/5, 1 m/s)。
        // 200 m 处 40 m/s、100 m 处 20 m/s、5 m 处 1 m/s（下限），三者都必须精确命中。
        assertEquals(LandingDescent.TOP_SPEED_M_PER_SECOND, LandingDescent.speedAtHeightM(200.0), 1e-9)
        assertEquals(20.0, LandingDescent.speedAtHeightM(100.0), 1e-9)
        assertEquals(LandingDescent.TOUCHDOWN_SPEED_M_PER_SECOND, LandingDescent.speedAtHeightM(0.0), 1e-9)
        // 下限生效区间：h ≤ 5 m 时速度恒为 1 m/s，不再趋近 0
        assertEquals(1.0, LandingDescent.speedAtHeightM(2.0), 1e-9)
        // 单调：越接近地面越慢，否则观感是"砸"在悬停高度上
        assertTrue(LandingDescent.speedAtHeightM(150.0) > LandingDescent.speedAtHeightM(50.0))
    }

    @Test
    fun `零时长不推进`() {
        assertEquals(120.0, LandingDescent.nextHeightM(120.0, 0.0), 1e-12)
        assertEquals(120.0, LandingDescent.nextHeightM(120.0, -1.0), 1e-12)
    }

    @Test
    fun `最后一步会被夹到零而不是穿下去`() {
        // 一步 1 s、剩余 10 cm：速度 ≥ 2 m/s，必须先判"这一步走完"再返回 0
        assertEquals(0.0, LandingDescent.nextHeightM(0.10, 1.0), 1e-12)
    }

    @Test
    fun `从两百米落到悬停约二十三点四秒`() {
        // 反应时间律：v = h/5（指数段）直到 h = 5 m，再用 1 m/s 走完最后 5 m。
        // 解析解 = 5·ln(200/5) + 5 = 5·3.689 + 5 ≈ 23.4 s。
        var height = LandingSite.MAX_ALTITUDE_M
        var seconds = 0.0
        val step = 1.0 / 60.0
        while (height > 0.0 && seconds < 120.0) {
            height = LandingDescent.nextHeightM(height, step)
            seconds += step
        }
        // 逐帧中点积分比解析值略慢，容差给 ±10%
        assertEquals(ReactionSpeedLaw.secondsToCoverM(LandingSite.MAX_ALTITUDE_M), seconds, seconds * 0.10)
        assertTrue("用时=${seconds}s", seconds in 20.0..26.0)
    }

    // ---- 海面落点 ----

    @Test
    fun `深海盆地上的足迹是平的且可降落`() {
        // 负责人 2026-11-20 口径：停在海面。判定与全息盘都用**接触面**高度，
        // 于是海底的坡与坑不参与判定 —— 玩家看到的是平的洋面，就不能判成"太陡 / 太崎岖"。
        val radiusM = BodyScale.EARTH_RADIUS_M
        val wet =
            TerrainHeightField(
                bodySeed = 991L,
                amplitudeM = 6_000.0,
                bandLimitRadiusM = radiusM,
                hasLiquidWater = true,
            )
        val up = deepSeaDirection(wet, radiusM)
        assertTrue("选出来的方向必须在海面以下（高度=${wet.heightM(up)}m）", wet.heightM(up) < -100.0)

        val patch = LandingSite.samplesOf(wet, radiusM, up, LandingFootprint.radiusM)
        assertTrue(
            "足迹内每一点都必须是海面 0 m（实际 ${patch.points.map { it.heightM }.distinct()}）",
            patch.points.all { it.heightM == 0.0 },
        )
        val reading = LandingSite.assessPatch(patch, altitudeM = 100.0)
        assertEquals(LandingSite.Verdict.READY, reading.verdict)
        assertEquals(0.0, reading.slopeDegrees, 1e-9)
        assertEquals(0.0, reading.roughnessM, 1e-9)
    }

    // ---- 读数 ----

    @Test
    fun `只有可降落且没在下降时按钮才可点`() {
        val ready =
            LandingReadout(
                verdict = LandingSite.Verdict.READY,
                altitudeM = 90.0,
                slopeDegrees = 8.0,
                roughnessM = 0.4,
                bodyName = "测试行星",
            )
        assertTrue(ready.canRequest)
        assertTrue(ready.showsDisk)
        assertFalse(ready.copy(descending = true).canRequest)
        // 太高时不该画盘（否则盘会挂在舱里描述一块还没进入评估范围的地面）
        assertFalse(ready.copy(verdict = LandingSite.Verdict.TOO_HIGH).showsDisk)
        // 没有地形时同样不画盘
        assertFalse(ready.copy(verdict = LandingSite.Verdict.NO_TERRAIN).showsDisk)
    }

    /**
     * 扫出一处**深海**方向（天体坐标系单位向量）：地形高 ≤ −[minDepthM]。
     *
     * 不写死经纬度：种子一换地形就变，硬编码的"深海点"会变成陆地。
     *
     * @param field 高度场（用它自己的 `heightM` 判深度，**不是**接触面高度）
     * @param radiusM 天体半径（米，扫描用不到数值本身，只作记录）
     * @param minDepthM 至少多深才算深海（米）
     */
    private fun deepSeaDirection(
        field: TerrainHeightField,
        radiusM: Double,
        minDepthM: Double = 1_000.0,
    ): DoubleVec3 {
        for (latitudeDeg in -75..75 step 15) {
            val latitude = Math.toRadians(latitudeDeg.toDouble())
            for (longitudeDeg in 0 until 360 step 15) {
                val longitude = Math.toRadians(longitudeDeg.toDouble())
                val direction =
                    DoubleVec3(
                        Math.cos(latitude) * Math.sin(longitude),
                        Math.sin(latitude),
                        Math.cos(latitude) * Math.cos(longitude),
                    )
                if (field.heightM(direction) < -minDepthM) return direction
            }
        }
        throw AssertionError("半径 ${radiusM} 的高度场上找不到深于 ${minDepthM}m 的方向")
    }

    /**
     * 一块人造足迹：中心 + [LandingSite.RING_COUNT] 环 × [LandingSite.SECTORS_PER_RING] 方位。
     *
     * @param footprintRadiusM 足迹半径（米）
     * @param heightAt 由切平面坐标（东 / 北，米）给出高度（米）
     */
    private fun patchOf(
        footprintRadiusM: Double = 10.0,
        heightAt: (eastM: Double, northM: Double) -> Double,
    ): LandingSite.Patch {
        val points = ArrayList<LandingSite.PatchPoint>(1 + LandingSite.RING_COUNT * LandingSite.SECTORS_PER_RING)
        points.add(LandingSite.PatchPoint(0.0, 0.0, heightAt(0.0, 0.0)))
        for (ring in 1..LandingSite.RING_COUNT) {
            val radius = footprintRadiusM * ring.toDouble() / LandingSite.RING_COUNT.toDouble()
            for (sector in 0 until LandingSite.SECTORS_PER_RING) {
                val azimuth = TWO_PI * sector.toDouble() / LandingSite.SECTORS_PER_RING.toDouble()
                val eastM = cos(azimuth) * radius
                val northM = sin(azimuth) * radius
                points.add(LandingSite.PatchPoint(eastM, northM, heightAt(eastM, northM)))
            }
        }
        return LandingSite.Patch(
            points = points,
            rings = LandingSite.RING_COUNT,
            sectors = LandingSite.SECTORS_PER_RING,
            footprintRadiusM = footprintRadiusM,
        )
    }

    companion object {
        /** 倾角断言的容差（度）：拟合是精确解，浮点误差远小于它。 */
        private const val SLOPE_EPSILON_DEGREES = 1e-6

        /** 起伏断言的容差（米）：同上。 */
        private const val RESIDUAL_EPSILON_M = 1e-6

        private const val TWO_PI = Math.PI * 2.0
    }
}
