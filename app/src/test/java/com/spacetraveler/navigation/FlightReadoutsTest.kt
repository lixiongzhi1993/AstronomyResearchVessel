package com.spacetraveler.navigation

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.readout.TargetDistance
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `FlightTelemetry` 派生读数的回归锁（2026-11-23 把措辞从数据类拆到 `readout` 之后）。
 *
 * ## 锁的是什么
 *
 * - **判定只有一份**：哪一句该出现、按什么优先（锁定 > 停靠、挡路 > 转向提示）
 *   写在扩展函数里，中英文共用；这里用中文口径逐字钉住旧行为。
 * - **英文不走中文兜底**：同一个状态在 English 下必须给英文，不能因为漏了一个分支
 *   就退回中文（那种失败在贴图上很难一眼看出）。
 */
class FlightReadoutsTest {

    private val chinese = ReadoutTexts.Chinese
    private val english = ReadoutTexts.English

    /** 造一份只关心读数派生字段的快照。 */
    private fun telemetry(
        warpTargetName: String? = null,
        warpTargetKind: WarpTargetKind? = null,
        warpDistance: TargetDistance? = null,
        warpAngleDegrees: Float? = null,
        warpStatus: WarpStatus? = null,
        dockedName: String? = null,
        dockedKind: WarpTargetKind? = null,
        dockedDistance: TargetDistance? = null,
        headingName: String? = null,
        headingKind: WarpTargetKind? = null,
        headingDistance: TargetDistance? = null,
        headingLocked: Boolean = false,
        overdriveHoldFraction: Float = 0f,
    ): FlightTelemetry =
        FlightTelemetry(
            speedKmPerSecond = 42.0,
            forwardSpeedKmPerSecond = 42.0,
            throttle = 0.45f,
            throttleLeverPosition = ThrottleLever.ZERO_SPEED_POSITION,
            tier = ThrottleTier.SUPERCRUISE,
            odometerMeters = 1.2e9,
            targetDescription = null,
            isStationary = false,
            warpPhase = warpStatus?.phase ?: WarpPhase.IDLE,
            warpTargetName = warpTargetName,
            warpTargetKind = warpTargetKind,
            warpDistance = warpDistance,
            warpAngleDegrees = warpAngleDegrees,
            warpStatus = warpStatus,
            overdriveHoldFraction = overdriveHoldFraction,
            headingCandidateName = headingName,
            headingCandidateKind = headingKind,
            headingCandidateDistance = headingDistance,
            isHeadingCandidateLocked = headingLocked,
            dockedStructureName = dockedName,
            dockedStructureKind = dockedKind,
            dockedStructureDistance = dockedDistance,
        )

    @Test
    fun `所在层级与航程油门读数复刻旧文本`() {
        val snapshot = telemetry()
        assertEquals("所在 - / - / - / -", snapshot.locationChainReadout(chinese))
        assertEquals("航程 120 万 km", snapshot.odometerReadout(chinese))
        assertEquals("油门 45%", snapshot.throttleReadout(chinese))
        assertEquals("航行中", snapshot.motionReadout(chinese))
        assertNull("没在升档时不该有进度读数", snapshot.overdriveHoldReadout(chinese))
    }

    @Test
    fun `没有候选时船头那一行给出禁用理由`() {
        val snapshot = telemetry()
        assertEquals("船头朝向：视野内没有可锁定目标", snapshot.headingCandidateReadout(chinese))
        assertTrue(snapshot.headingCandidateReadout(english).startsWith("Ahead:"))
        assertEquals("锁定", snapshot.lockButtonLabel(chinese))
        assertEquals("Lock", snapshot.lockButtonLabel(english))
    }

    @Test
    fun `有候选时给出名字层级与距离`() {
        val snapshot =
            telemetry(
                headingName = "S1 b",
                headingKind = WarpTargetKind.PLANET,
                headingDistance = TargetDistance.Orbit(0.42),
            )
        assertEquals("船头朝向：S1 b（行星） · 轨道 0.42 AU", snapshot.headingCandidateReadout(chinese))
        assertEquals("Ahead: S1 b (planet) · Orbit 0.42 AU", snapshot.headingCandidateReadout(english))
    }

    @Test
    fun `锁着候选时按钮写已锁定`() {
        val snapshot = telemetry(headingName = "S1 b", headingKind = WarpTargetKind.PLANET, headingLocked = true)
        assertEquals("已锁定", snapshot.lockButtonLabel(chinese))
        assertEquals("Locked", snapshot.lockButtonLabel(english))
    }

    @Test
    fun `跃迁头部优先报锁定目标再报停靠结构`() {
        val locked = telemetry(warpTargetName = "S1 b", warpTargetKind = WarpTargetKind.PLANET)
        assertEquals("S1 b（行星）", locked.warpHeadline(chinese))
        assertEquals("S1 b (planet)", locked.warpHeadline(english))

        val docked = telemetry(dockedName = "星系群 PGC 41220", dockedKind = WarpTargetKind.GALAXY_CLUSTER)
        assertEquals("星系群 PGC 41220（星系团）", docked.warpHeadline(chinese))
        assertEquals("No target locked", telemetry().warpHeadline(english))
    }

    @Test
    fun `跃迁详情：无目标时是提示语或停靠读数`() {
        assertEquals("点「锁定」锁定船头朝向的目标", telemetry().warpDetail(chinese))

        val docked =
            telemetry(
                dockedName = "星系群 PGC 41220",
                dockedKind = WarpTargetKind.GALAXY_CLUSTER,
                dockedDistance = TargetDistance.LightYears(1.6e8),
            )
        assertEquals("观测 1.6 亿 ly · 已停靠", docked.dockedStructureDetail(chinese))
        assertEquals("观测 1.6 亿 ly · 已停靠", docked.warpDetail(chinese))
    }

    @Test
    fun `跃迁详情：超出确认锥时提示自行转向`() {
        val snapshot =
            telemetry(
                warpTargetName = "S1",
                warpTargetKind = WarpTargetKind.PLANETARY_SYSTEM,
                warpDistance = TargetDistance.LightYears(1.2),
                warpAngleDegrees = 75f,
            )
        assertEquals("1.2 ly · 偏 75°（在视野外，需自行转向）", snapshot.warpDetail(chinese))
        assertEquals("1.2 ly · Off 75° (out of view, turn to face)", snapshot.warpDetail(english))
    }

    @Test
    fun `跃迁状态行按界面语言渲染同一份结构`() {
        val snapshot =
            telemetry(
                warpTargetName = "S1",
                warpStatus = WarpStatus(WarpPhase.CHARGING, targetName = "S1", elapsedSeconds = 1.2, totalSeconds = 3.0),
            )
        assertEquals("对齐充能 1.2 s / 3.0 s", snapshot.warpStatusLine(chinese))
        assertEquals("Charging 1.2 s / 3.0 s", snapshot.warpStatusLine(english))
        assertEquals("", telemetry().warpStatusLine(chinese))
    }
}

