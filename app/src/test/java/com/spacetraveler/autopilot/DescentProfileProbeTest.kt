package com.spacetraveler.autopilot

import com.spacetraveler.landing.ReactionSpeedLaw
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 垂直段剖面探针（BUG-0207 取证设施）的锁。
 *
 * 锁的是**判据**，不是日志格式：这段代码的价值全在"实测速度 ÷ 律给的速度"这个比值上，
 * 比值错了探针就会把正常降落报成"偏慢"，把 BUG-0207 报成"吻合"。
 */
class DescentProfileProbeTest {

    /** 地球的摆平/下降终点高度（米），与 `SurfaceApproach.LEVEL_ALTITUDE_M` 同一个值。 */
    private val levelAltitudeM = SurfaceApproach.LEVEL_ALTITUDE_M

    @Test
    fun `律给的速度与 ReactionSpeedLaw 同源`() {
        // 375 m 离地、200 m 终点 ⇒ 剩 175 m ⇒ 175/5 = 35 m/s（BUG-0207 的观察点）
        assertEquals(35.0, DescentProfileProbe.lawSpeedMps(375.0, levelAltitudeM), 1e-9)
        // 末段（离地 201 m）落到 1 m/s 的下限，不再按比例趋零
        assertEquals(1.0, DescentProfileProbe.lawSpeedMps(201.0, levelAltitudeM), 1e-9)
        // 低于终点高度也不能给 0（0 会让收敛停住）
        assertEquals(
            ReactionSpeedLaw.MIN_SPEED_M_PER_SECOND,
            DescentProfileProbe.lawSpeedMps(150.0, levelAltitudeM),
            1e-9,
        )
    }

    @Test
    fun `实测速度由两次采样的高度差与时间差给出`() {
        // 一秒掉了 35 m ⇒ 35 m/s
        assertEquals(35.0, DescentProfileProbe.measuredSpeedMps(400.0, 365.0, 1.0), 1e-9)
        // 上升是负数（探针要能分辨方向，不能只看绝对值）
        assertEquals(-10.0, DescentProfileProbe.measuredSpeedMps(300.0, 310.0, 1.0), 1e-9)
        // 首帧 / 时间差非法 / 高度非有限 ⇒ NaN（不允许造一个 0 冒充"没动"）
        assertTrue(DescentProfileProbe.measuredSpeedMps(null, 400.0, 1.0).isNaN())
        assertTrue(DescentProfileProbe.measuredSpeedMps(400.0, 365.0, 0.0).isNaN())
        assertTrue(DescentProfileProbe.measuredSpeedMps(Double.NaN, 365.0, 1.0).isNaN())
    }

    @Test
    fun `BUG-0207 的观察值必须被判成偏慢`() {
        // 原观察：离地 375 m，107 s 只走 36 m。按律应 35 m/s，实测 0.34 m/s。
        val law = DescentProfileProbe.lawSpeedMps(375.0, levelAltitudeM)
        assertEquals(
            DescentProfileVerdict.TOO_SLOW,
            DescentProfileProbe.verdict(0.34, law),
        )
        // 差两个量级，绝不能落进"吻合"
        assertEquals(
            DescentProfileVerdict.TOO_SLOW,
            DescentProfileProbe.verdict(1.0, law),
        )
    }

    @Test
    fun `正常剖面判吻合_末段不被误判成偏慢`() {
        // 律是多少就报多少 ⇒ 吻合
        assertEquals(
            DescentProfileVerdict.MATCH,
            DescentProfileProbe.verdict(35.0, DescentProfileProbe.lawSpeedMps(375.0, levelAltitudeM)),
        )
        // 末段律给 1 m/s，实测 0.7 m/s：比值 0.7 > 0.5，不应报偏慢（否则每次降落都刷告警）
        assertEquals(DescentProfileVerdict.MATCH, DescentProfileProbe.verdict(0.7, 1.0))
        // 差值在 0.5 m/s 以内也不算偏慢（帧率抖动）
        assertEquals(DescentProfileVerdict.MATCH, DescentProfileProbe.verdict(9.6, 10.0))
    }

    @Test
    fun `不动与偏快各有自己的判定`() {
        // 0.01 m/s 视为"离地卡住"，比"偏慢"更具体
        assertEquals(DescentProfileVerdict.NOT_MOVING, DescentProfileProbe.verdict(0.01, 35.0))
        // 律给 5 m/s 却实测 40 m/s ⇒ 有第二个写者在推
        assertEquals(DescentProfileVerdict.TOO_FAST, DescentProfileProbe.verdict(40.0, 5.0))
        // 首帧（NaN）不许判成任何结论
        assertEquals(DescentProfileVerdict.UNKNOWN, DescentProfileProbe.verdict(Double.NaN, 35.0))
    }

    @Test
    fun `长帧必须改报无法判定_不然秒速会虚高两个量级`() {
        // 2026-11-30 首轮实测：`landing start` 后第一帧卡了 2.8 s，位置一次走掉 2.8 s 的量，
        // 而探针按 1.03 s 采样 ⇒ 读出 993 m/s。这不是"偏快"，是采样伪影。
        val longFrame = DescentProfileReading(
            bodyLabel = "地球",
            phaseLabel = "APPROACH",
            altitudeM = 981.0,
            targetAltitudeM = 973.3,
            lawSpeedMps = 156.2,
            measuredSpeedMps = 993.25,
            horizontalSpeedMps = 0.0,
            frameSeconds = 2.8,
        )
        assertEquals(DescentProfileVerdict.UNKNOWN, DescentProfileProbe.verdictOf(longFrame))
        // 同样的数字，帧时长正常 ⇒ 就该报偏快（真有第二个写者时不能放过）
        assertEquals(
            DescentProfileVerdict.TOO_FAST,
            DescentProfileProbe.verdictOf(longFrame.copy(frameSeconds = 0.03)),
        )
    }

    @Test
    fun `日志行字段齐全且判定用中文`() {
        val reading = DescentProfileReading(
            bodyLabel = "地球",
            phaseLabel = "APPROACH",
            altitudeM = 375.0,
            targetAltitudeM = 340.0,
            lawSpeedMps = 35.0,
            measuredSpeedMps = 0.34,
            horizontalSpeedMps = 0.0,
            frameSeconds = 0.031,
        )
        val line = DescentProfileProbe.line(reading)
        // 七个必读字段一个都不能少：天体 / 阶段 / 离地 / 律速 / 实测 / 帧 / 判定
        assertTrue(line, line.contains("天体=地球"))
        assertTrue(line, line.contains("阶段=APPROACH"))
        assertTrue(line, line.contains("离地=375.0m"))
        assertTrue(line, line.contains("律速=35.0m/s"))
        assertTrue(line, line.contains("实测=0.34m/s"))
        assertTrue(line, line.contains("帧=0.03s"))
        assertTrue(line, line.contains("判定=偏慢"))
        // 首帧没有参照时用 "—"，不要写 0.00（0 会被误读成"没动"）
        val firstFrame = DescentProfileProbe.line(reading.copy(measuredSpeedMps = Double.NaN))
        assertTrue(firstFrame, firstFrame.contains("实测=—m/s"))
        assertTrue(firstFrame, firstFrame.contains("判定=无法判定"))
    }
}
