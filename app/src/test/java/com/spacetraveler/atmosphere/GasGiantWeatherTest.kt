package com.spacetraveler.atmosphere

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 气巨天气场（P2-B9 ④）的纯函数锁。
 *
 * 验收句原文：「`seed + 时间` 决定密度，纯函数可测」。所以这里的每条测试都只吃
 * `(种子, 位置, 时间)` 三样东西，不碰模拟器、不读文件、不摸 SDK。
 *
 * 覆盖的六条：
 *
 * 1. 同种子 / 同位置 / 同时间 ⇒ **逐位相同**（可复现）；
 * 2. 换种子 ⇒ 密度不同（天体之间不是同一套天气）；
 * 3. 时间推进 ⇒ 同一位置密度变化（画面会动，而不是一张静止贴图）；
 * 4. **纬向风平流不变性**：沿风向平移 `v·Δt` 后，`t + Δt` 的密度不变
 *    （风是"推着图案走"，不是"另起一套噪声"）；
 * 5. 涡旋是**局部**的：涡心权重接近 1、5 km 外为 0；
 * 6. 值域恒在 `[-1, 1]`，负时间按 0 处理（不出现 NaN / Infinity）。
 */
class GasGiantWeatherTest {

    private val seed = 20_260_203L

    @Test
    fun `同种子同时间同位置逐位相同`() {
        val first = GasGiantWeather.of(seed)
        val second = GasGiantWeather.of(seed)
        for (time in listOf(0.0, 3.5, 120.0)) {
            for (east in listOf(-2_000.0, 0.0, 1_234.5)) {
                assertEquals(
                    "同种子在 t=$time, east=$east 处必须逐位相同",
                    first.densityAt(east, 750.0, time),
                    second.densityAt(east, 750.0, time),
                    0.0,
                )
            }
        }
        assertEquals("诊断读数也必须一致", first.describe(), second.describe())
    }

    @Test
    fun `换种子后天气不同`() {
        val first = GasGiantWeather.of(seed)
        val other = GasGiantWeather.of(seed + 1)
        var maxDifference = 0.0
        for (index in 0 until 12) {
            val east = (index - 6) * 311.0
            maxDifference = maxOf(maxDifference, abs(first.densityAt(east, 420.0, 7.0) - other.densityAt(east, 420.0, 7.0)))
        }
        assertTrue("换一个种子后密度几乎没变（最大差 $maxDifference）：天气没有绑在种子上", maxDifference > 0.05)
    }

    @Test
    fun `时间推进后同一位置密度变化`() {
        val weather = GasGiantWeather.of(seed)
        val start = weather.densityAt(600.0, -300.0, 0.0)
        var maxDifference = 0.0
        for (step in 1..20) {
            val later = weather.densityAt(600.0, -300.0, step * 1.5)
            maxDifference = maxOf(maxDifference, abs(later - start))
        }
        assertTrue("30 s 内同一位置的密度只变了 $maxDifference：天气是静止的", maxDifference > 0.1)
    }

    @Test
    fun `纬向风是平流而不是另起一套噪声`() {
        val weather = GasGiantWeather.of(seed)
        // 取一个远离所有涡旋的位置：涡旋场半径 4.5 km + 最大半径 1.8 km，50 km 外一定是 0。
        val eastM = 50_000.0
        val northM = 60_000.0
        val startDensity = weather.densityAt(eastM, northM, 0.0)
        for (deltaSeconds in listOf(1.0, 7.0, 45.0)) {
            // 图案随风向东漂 `v·Δt`：在 t + Δt 时刻回到"同一个图案点"要沿着风向走同样距离。
            val advectedEast = eastM + weather.windEastMs * deltaSeconds
            val advectedNorth = northM + weather.windNorthMs * deltaSeconds
            assertEquals(
                "Δt=$deltaSeconds s 后沿风向平移，密度必须不变（风是平流，不是新噪声）",
                startDensity,
                weather.densityAt(advectedEast, advectedNorth, deltaSeconds),
                1e-9,
            )
        }
    }

    @Test
    fun `涡旋只影响自己周围`() {
        val weather = GasGiantWeather.of(seed)
        val storm = weather.storms.first()
        assertTrue("涡旋表不能为空", weather.storms.isNotEmpty())
        val sample = GasGiantWeather.Sample()
        // `storms` 按强度从大到小排序 ⇒ 第一颗就是最强涡旋；在它 t=0 的涡心采样，
        // 包络 = 1 ⇒ 核心权重应当**逐位等于**它的强度。
        // （不在 t>0 采样：涡旋漂移比流慢 15%，在平流坐标里涡心会往回走，采样点会偏开涡心。）
        weather.sample(storm.centerEastM, storm.centerNorthM, 0.0, sample)
        assertEquals(
            "涡心处的核心权重 ${sample.stormCore} 应当等于涡旋强度 ${storm.strength}",
            storm.strength,
            sample.stormCore,
            1e-9,
        )
        // 6 倍半径处可能正好落进**另一个**更大的涡旋（A 方案半径翻倍后 3–6 个涡旋会重叠），
        // 所以要取一个对**所有**涡旋都足够远的点，而不是对第一颗涡旋 6 倍半径。
        val farEast = weather.storms.maxOf { hypot(it.centerEastM, it.centerNorthM) + it.radiusM } + 5_000.0
        weather.sample(farEast, farEast, 0.4, sample)
        assertEquals("所有涡旋覆盖范围之外必须完全没有涡旋权重", 0.0, sample.stormCore, 1e-12)
    }

    @Test
    fun `涡旋随时间旋转`() {
        val weather = GasGiantWeather.of(seed)
        val storm = weather.storms.first()
        // 半圈 = π / |ω| 秒：螺旋臂整片翻到对面，涡心处的密度必须不同。
        val halfTurnSeconds = Math.PI / abs(storm.spinRadPerSecond)
        val start = weather.densityAt(storm.centerEastM, storm.centerNorthM, 0.0)
        val halfTurn = weather.densityAt(storm.centerEastM, storm.centerNorthM, halfTurnSeconds)
        assertTrue(
            "半圈后涡心密度没变（$start → $halfTurn）：涡旋没有在转",
            abs(halfTurn - start) > 0.05,
        )
    }

    @Test
    fun `密度恒在正负一之间且负时间不产生非数`() {
        val weather = GasGiantWeather.of(seed)
        val sample = GasGiantWeather.Sample()
        for (timeIndex in 0..10) {
            val time = timeIndex * 12.0
            for (eastIndex in -8..8) {
                for (northIndex in -8..8) {
                    weather.sample(eastIndex * 480.0, northIndex * 480.0, time, sample)
                    assertTrue("t=$time 的密度越界：${sample.density}", sample.density in -1.0..1.0)
                    assertTrue("t=$time 的涡旋权重越界：${sample.stormCore}", sample.stormCore in 0.0..1.0)
                    assertTrue("t=$time 出现非数密度", sample.density.isFinite())
                }
            }
        }
        // 负时间按 0 处理：回放 / 时钟回绕不能把天气推到非物理状态
        weather.sample(100.0, 200.0, -30.0, sample)
        assertTrue("负时间产生了非数密度", sample.density.isFinite())
        assertEquals(
            "负时间必须等价于 0（不倒退）",
            weather.densityAt(100.0, 200.0, 0.0),
            weather.densityAt(100.0, 200.0, -30.0),
            0.0,
        )
    }

    @Test
    fun `风与涡旋参数都在设计范围内`() {
        for (offset in 0 until 24) {
            val weather = GasGiantWeather.of(seed + offset * 7_919L)
            assertTrue(
                "纬向风 ${weather.windEastMs} 超出 ±[${GasGiantWeather.ZONAL_WIND_MIN_MS}, ${GasGiantWeather.ZONAL_WIND_MAX_MS}]",
                abs(weather.windEastMs) in GasGiantWeather.ZONAL_WIND_MIN_MS..GasGiantWeather.ZONAL_WIND_MAX_MS,
            )
            assertTrue(
                "经向风 ${weather.windNorthMs} 超过 ${GasGiantWeather.MERIDIONAL_WIND_MAX_MS}",
                abs(weather.windNorthMs) <= GasGiantWeather.MERIDIONAL_WIND_MAX_MS + 1e-9,
            )
            assertTrue(
                "涡旋个数 ${weather.storms.size} 超出 [${GasGiantWeather.STORM_COUNT_MIN}, ${GasGiantWeather.STORM_COUNT_MAX}]",
                weather.storms.size in GasGiantWeather.STORM_COUNT_MIN..GasGiantWeather.STORM_COUNT_MAX,
            )
            for (storm in weather.storms) {
                assertTrue(
                    "涡心 (${storm.centerEastM}, ${storm.centerNorthM}) 超出 ${GasGiantWeather.STORM_FIELD_RADIUS_M} m",
                    hypot(storm.centerEastM, storm.centerNorthM) <= GasGiantWeather.STORM_FIELD_RADIUS_M + 1e-6,
                )
                assertTrue(
                    "涡旋半径 ${storm.radiusM} 超出设计范围",
                    storm.radiusM in GasGiantWeather.STORM_RADIUS_MIN_M..GasGiantWeather.STORM_RADIUS_MAX_M,
                )
                assertTrue(
                    "涡旋角速度 ${storm.spinRadPerSecond} 超出设计范围",
                    abs(storm.spinRadPerSecond) in
                        GasGiantWeather.STORM_SPIN_MIN_RAD_PER_SECOND..GasGiantWeather.STORM_SPIN_MAX_RAD_PER_SECOND,
                )
                assertTrue(
                    "涡旋强度 ${storm.strength} 超出 A 方案范围 " +
                        "[${GasGiantWeather.STORM_STRENGTH_MIN}, " +
                        "${GasGiantWeather.STORM_STRENGTH_MIN + GasGiantWeather.STORM_STRENGTH_RANGE}]",
                    storm.strength in
                        GasGiantWeather.STORM_STRENGTH_MIN..
                        (GasGiantWeather.STORM_STRENGTH_MIN + GasGiantWeather.STORM_STRENGTH_RANGE + 1e-9),
                )
            }
        }
    }
}
