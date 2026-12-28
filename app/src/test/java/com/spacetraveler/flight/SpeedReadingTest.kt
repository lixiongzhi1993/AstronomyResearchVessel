package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.FlightTelemetry
import com.spacetraveler.navigation.motionReadout
import com.spacetraveler.navigation.odometerReadout
import com.spacetraveler.readout.ReadoutTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.SpeedUnit

/**
 * 速度读数与时长文本的单测。
 *
 * 这些断言的意义是"**同一个物理量在任何档位下都不会被读成别人的量级**"：
 * 单位换算写错一个系数就会出现"超巡显示 30 万倍光速"这种一眼假但很难查的问题。
 */
class SpeedReadingTest {

    @Test
    fun `亚光速用 km 每秒`() {
        val reading = SpeedReading.of(ThrottleTier.SUBLIGHT, ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND)
        assertEquals(SpeedUnit.KILOMETERS_PER_SECOND, reading.unit)
        assertEquals("200 km/s", reading.text())
    }

    @Test
    fun `超巡用光速倍数`() {
        val oneC = SpeedReading.of(ThrottleTier.SUPERCRUISE, ThrottleTier.LIGHT_SPEED_KM_PER_SECOND)
        assertEquals(SpeedUnit.LIGHT_SPEED, oneC.unit)
        assertEquals("1.0 c", oneC.text())

        val maxC = SpeedReading.of(ThrottleTier.SUPERCRUISE, ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND)
        assertEquals("200 c", maxC.text())
    }

    @Test
    fun `跃迁档各用自己的单位`() {
        val stellar =
            SpeedReading.of(
                ThrottleTier.JUMP_STELLAR,
                ThrottleTier.JUMP_STELLAR.speedBandKmPerSecond().max,
            )
        assertEquals(SpeedUnit.LIGHT_YEARS_PER_SECOND, stellar.unit)
        assertEquals("5.7 ly/s", stellar.text())

        // 星系际跃迁的下限 = 星系内跃迁的上限（阶梯首尾相接），620 ly/s → 0.62 kly/s
        val intergalactic =
            SpeedReading.of(
                ThrottleTier.JUMP_INTERGALACTIC,
                ThrottleTier.JUMP_INTERGALACTIC.speedBandKmPerSecond().min,
            )
        assertEquals(SpeedUnit.KILOLIGHT_YEARS_PER_SECOND, intergalactic.unit)
        assertEquals("0.62 kly/s", intergalactic.text())

        val cluster =
            SpeedReading.of(
                ThrottleTier.JUMP_CLUSTER,
                ThrottleTier.JUMP_CLUSTER.speedBandKmPerSecond().min,
            )
        assertEquals(SpeedUnit.KILOLIGHT_YEARS_PER_SECOND, cluster.unit)
        assertEquals("67 kly/s", cluster.text())

        // 顶档：75.72 Mly/s —— 20 分钟横跨可观测宇宙直径的那一个数
        val cosmic =
            SpeedReading.of(
                ThrottleTier.JUMP_OBSERVABLE,
                ThrottleTier.JUMP_TOP_MAX_LY_PER_SECOND * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR,
            )
        assertEquals(SpeedUnit.MEGALIGHT_YEARS_PER_SECOND, cosmic.unit)
        assertEquals("76 Mly/s", cosmic.text())
    }

    @Test
    fun `HUD 主行一定带档位前缀`() {
        val line = SpeedReading.of(ThrottleTier.JUMP_STELLAR, 0.0).hudLine()
        assertTrue("跃迁档必须一眼可见：$line", line.startsWith("恒星际跃迁"))
        assertTrue(line.contains("ly/s"))
    }

    @Test
    fun `后退速度带负号`() {
        val reading = SpeedReading.of(ThrottleTier.SUBLIGHT, -50.0)
        assertEquals("-50 km/s", reading.text())
    }

    @Test
    fun `两位有效数字在两端都可读`() {
        assertEquals("0.0010", formatTwoSignificantDigits(0.001))
        assertEquals("2.0", formatTwoSignificantDigits(2.0))
        assertEquals("12", formatTwoSignificantDigits(12.34))
        assertEquals("3000", formatTwoSignificantDigits(2_997.9))
        assertEquals("0", formatTwoSignificantDigits(0.0))
        assertEquals("—", formatTwoSignificantDigits(Double.NaN))
    }

    @Test
    fun `时长文本跨量级都能读`() {
        assertEquals("8.4 s", formatDuration(8.4))
        assertEquals("2 min 10 s", formatDuration(130.0))
        assertEquals("1 h 20 min", formatDuration(4_800.0))
        assertEquals("0 s", formatDuration(-5.0))
    }

    @Test
    fun `航程文本跨量级都换单位`() {
        assertEquals("12 m", formatOdometerDistance(12.0))
        assertEquals("1.2 km", formatOdometerDistance(1_234.0))
        assertEquals("3.4 千 km", formatOdometerDistance(3_400_000.0))
        assertEquals("5.6 万 km", formatOdometerDistance(5.6e7))
        assertEquals("120 万 km", formatOdometerDistance(1.2e9))
        // 光年档继续带量级词：裸数字 `3600000000 ly` 会把 HUD 撑开（模拟器实测）
        // 以每秒米数和儒略年秒数构造独立样本，防止被测代码和测试同时漏乘千。
        val metersPerLy = 299_792_458.0 * 31_557_600.0
        assertEquals("1.5 亿 km", formatOdometerDistance(149_597_870_700.0))
        assertEquals("0.10 ly", formatOdometerDistance(metersPerLy * 0.1))
        assertEquals("1.0 ly", formatOdometerDistance(metersPerLy))
        assertEquals("1000 ly", formatOdometerDistance(metersPerLy * 999.0))
        assertEquals("1.0 千 ly", formatOdometerDistance(metersPerLy * 1_010.0))
        assertEquals(
            "1.5 千 ly",
            formatOdometerDistance(metersPerLy * 1_500.0),
        )
        assertEquals(
            "1.5 亿 ly",
            formatOdometerDistance(metersPerLy * 1.5e8),
        )
        assertEquals(
            "36 亿 ly",
            formatOdometerDistance(metersPerLy * 3.6e9),
        )
        assertEquals("—", formatOdometerDistance(Double.NaN))
        assertEquals("0 m", formatOdometerDistance(-3.0))
    }

    @Test
    fun `航程文本覆盖 15 个数量级都不超过 10 个字符`() {
        // HUD 的这块位置宽度固定，读数一变长就会把相邻元素挤走（面板被撑大的成因之一）。
        var meters = 1.0
        while (meters < 1e15) {
            val text = formatOdometerDistance(meters)
            assertTrue("$meters → \"$text\" 太长", text.length <= 10)
            meters *= 10.0
        }
    }

    @Test
    fun `速度读数在跃迁量级上不会变成一长串数字`() {
        // 用 Double 存速度的原因：Float 在 1e18 量级只剩 7 位有效数字，
        // 格式化出来会是一串没有意义的尾数。
        val jump = SpeedReading.of(ThrottleTier.JUMP_OBSERVABLE, 2.84e19)
        assertEquals("3.0 Mly/s", jump.text())
        assertTrue("读数必须短", jump.text().length <= 12)
    }

    @Test
    fun `显示屏 km 每秒读数在大于 10000 时切指数记法`() {
        // 负责人 2026-12-14 需求 3：以 km/s 为单位的读数会被零撑满，> 10000 用指数。
        // 阈值是"严格大于"：10000 本身仍是定点。
        assertEquals("10000", formatSpeedKmPerSecondReadout(10_000.0))
        assertEquals("-10000", formatSpeedKmPerSecondReadout(-10_000.0))
        assertEquals("1.0e4", formatSpeedKmPerSecondReadout(10_001.0))
        assertEquals("1.2e4", formatSpeedKmPerSecondReadout(12_345.0))
        assertEquals("-1.2e4", formatSpeedKmPerSecondReadout(-12_345.0))
        assertEquals("3.4e7", formatSpeedKmPerSecondReadout(33_800_000.0))
        assertEquals("1.2e19", formatSpeedKmPerSecondReadout(1.2e19))
        // 进位不能印成 `10.0e4`（底数必须 ∈ [1, 10)）
        assertEquals("1.0e5", formatSpeedKmPerSecondReadout(99_999.0))
        // 小量级仍走两位有效数字，不换成指数
        assertEquals("200", formatSpeedKmPerSecondReadout(200.0))
        assertEquals("0.0012", formatSpeedKmPerSecondReadout(0.0012))
        assertEquals("—", formatSpeedKmPerSecondReadout(Double.NaN))
    }

    @Test
    fun `HUD 速度读数在超巡量级切成指数`() {
        // 三块显示屏（HUD / 驾驶台 / 座舱）都读 telemetry.speedReadout
        val telemetry =
            FlightTelemetry(
                speedKmPerSecond = 33_800_000.0,
                forwardSpeedKmPerSecond = 33_800_000.0,
                throttle = 1f,
                throttleLeverPosition = 1f,
                tier = ThrottleTier.SUPERCRUISE,
                odometerMeters = 1e9,
                targetDescription = null,
                isStationary = false,
            )
        assertEquals("3.4e7 km/s", telemetry.speedReadout)
        assertTrue("读数不能被零撑满：${telemetry.speedReadout}", telemetry.speedReadout.length <= 12)
    }

    @Test
    fun `跃迁速度的合速度不会溢出成无穷`() {
        // Float 的平方在 1.8e19 就溢出：直接平方再开方会得到 Infinity，
        // HUD 上就是"— Mly/s"（模拟器实测踩到过）。平方和必须用 Double 累加。
        val velocity = FlightVelocity(forwardKmPerSecond = 3.4e20)
        assertTrue("合速度必须是有限值", velocity.magnitude().isFinite())
        assertEquals(3.4e20, velocity.magnitude().toDouble(), 1e19)

        val telemetry =
            FlightTelemetry(
                speedKmPerSecond = velocity.magnitude().toDouble(),
                forwardSpeedKmPerSecond = velocity.forwardKmPerSecond.toDouble(),
                throttle = 1f,
                throttleLeverPosition = 1f,
                tier = ThrottleTier.JUMP_CLUSTER,
                odometerMeters = 1e25,
                targetDescription = null,
                isStationary = false,
            )
        assertFalse("跃迁读数不能变成破折号占位", telemetry.speedReadout.contains("—"))
        assertFalse("航程不能变成破折号占位", telemetry.odometerReadout(ReadoutTexts.Chinese).contains("—"))
    }

    @Test
    fun `遥测里的航程在跃迁量级也不会溢出`() {
        // positionMeters 在跃迁时会到 1e23 米量级，模长的平方同样会溢出
        val position = Vec3(1e23f, 2e23f, 2e23f)
        val meters = position.length().toDouble()
        assertTrue("模长必须是有限值", meters.isFinite())
        assertFalse(formatOdometerDistance(meters).contains("—"))
    }

    @Test
    fun `HUD 快照里的速度与航程都是短文本`() {
        val telemetry =
            FlightTelemetry(
                speedKmPerSecond = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND,
                forwardSpeedKmPerSecond = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND,
                throttle = 1f,
                throttleLeverPosition = 0.5f,
                tier = ThrottleTier.SUBLIGHT,
                odometerMeters = 1.2e9,
                targetDescription = null,
                isStationary = false,
            )
        assertEquals("200 km/s", telemetry.speedReadout)
        assertEquals("航程 120 万 km", telemetry.odometerReadout(ReadoutTexts.Chinese))
        assertEquals("航行中", telemetry.motionReadout(ReadoutTexts.Chinese))
    }
}

