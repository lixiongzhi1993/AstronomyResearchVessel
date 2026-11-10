package com.spacetraveler.hud

import com.spacetraveler.flight.ThrottleTier
import com.spacetraveler.navigation.FlightTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 面板内容成型的单测。
 *
 * ## 这条测试锁的是什么
 *
 * 面板是"5 行固定结构"：① 目标 ② 飞行 ③ 天体 ④ 干扰 ⑤ 导航。
 * 行数一变，跟随阻尼的视觉节奏就会跳一下；某一区缺失时若整行消失，
 * 玩家会读成"面板坏了"而不是"这一项没有值"。
 *
 * 所以这里逐条守住：**永远 5 行**、缺失写 `—`、干扰时告警色（`isAlert`）、
 * 以及"锁定目标"那一行的两种说法。
 */
class HudSnapshotTest {

    /** 最小可用的遥测快照（其余字段走默认值）。 */
    private fun telemetry(
        targetName: String? = null,
        targetKind: String? = null,
        distanceText: String? = null,
        speedKmPerSecond: Double = 42.0,
    ): FlightTelemetry =
        FlightTelemetry(
            speedKmPerSecond = speedKmPerSecond,
            forwardSpeedKmPerSecond = speedKmPerSecond,
            throttle = 1f,
            throttleLeverPosition = 0.5f,
            tier = ThrottleTier.SUPERCRUISE,
            odometerMeters = 1_200.0,
            targetDescription = null,
            isStationary = false,
            warpTargetName = targetName,
            warpTargetKind = targetKind,
            warpDistanceText = distanceText,
            warpAngleDegrees = 3f,
        )

    @Test
    fun `没有目标时写未锁定而不是留空`() {
        val snapshot = HudSnapshot.of(telemetry())
        assertEquals("面板恒为 5 行", 5, snapshot.rows.size)
        assertEquals("未锁定目标", snapshot.rows[0].value)
        assertEquals("转动船头对准目标", snapshot.rows[0].note)
        assertFalse("没有干扰不该进告警色", snapshot.isAlert)
    }

    @Test
    fun `有目标时距离与角距进次读数`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(targetName = "S1 b", targetKind = "行星", distanceText = "轨道 0.42 AU"),
            )
        assertEquals("S1 b", snapshot.rows[0].value)
        assertTrue("次读数应带距离", snapshot.rows[0].note!!.contains("轨道 0.42 AU"))
        assertTrue("次读数应带角距", snapshot.rows[0].note!!.contains("3"))
    }

    @Test
    fun `干扰中且逃逸锥未对准时进告警色`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(targetName = "S1 b", targetKind = "行星"),
                HudPanelExtras(interference = true, escapeConeAligned = false),
            )
        assertEquals("是", snapshot.rows[3].value)
        assertEquals("逃逸锥 未对准", snapshot.rows[3].note)
        assertTrue("干扰中面板应转告警色", snapshot.isAlert)
    }

    @Test
    fun `干扰中已对准逃逸锥时给出可升档的提示`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(),
                HudPanelExtras(interference = true, escapeConeAligned = true),
            )
        assertEquals("逃逸锥 已对准", snapshot.rows[3].note)
        assertTrue(snapshot.isAlert)
    }

    @Test
    fun `不在行星系时本系行写破折号而不是空白`() {
        val snapshot = HudSnapshot.of(telemetry())
        assertEquals("—", snapshot.rows[4].value)
        assertEquals("不在行星系内", snapshot.rows[4].note)
    }

    @Test
    fun `在行星系时写出行星数并优先显示锁定轨道`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(),
                HudPanelExtras(planetCount = 4, lockedOrbitText = "轨道 0.42 AU", systemLabel = "G 型黄星"),
            )
        assertEquals("4 行星", snapshot.rows[4].value)
        assertEquals("轨道 0.42 AU", snapshot.rows[4].note)
    }

    @Test
    fun `天体行在没有近距离天体时说明视野内没有`() {
        val snapshot = HudSnapshot.of(telemetry())
        assertEquals("—", snapshot.rows[2].value)
        assertEquals("视野内没有贴近的天体", snapshot.rows[2].note)
    }

    @Test
    fun `天体行带半角与离面距离`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(),
                HudPanelExtras(
                    contactBodyLabel = "S1 b",
                    contactHalfAngleDegrees = 21.35f,
                    contactAltitudeText = "离面 120 m",
                ),
            )
        assertEquals("S1 b", snapshot.rows[2].value)
        assertTrue(snapshot.rows[2].note!!.contains("21.4°"))
        assertTrue(snapshot.rows[2].note!!.contains("离面 120 m"))
    }

    @Test
    fun `日志读数把五行拼成一条可 grep 的文本`() {
        val readout = HudSnapshot.of(telemetry(targetName = "S1 b", targetKind = "行星")).readout()
        assertTrue(readout.startsWith(HudSnapshot.TITLE))
        assertTrue("要能直接读出锁定的是谁", readout.contains("锁定=S1 b"))
        assertTrue("五行都要出现", readout.contains("本系="))
    }

    @Test
    fun `次读数的比较按半角量化到 0_1 度`() {
        val base = HudPanelExtras(contactHalfAngleDegrees = 10.00f)
        assertFalse("同一量化格内不算变化", base.differsFrom(HudPanelExtras(contactHalfAngleDegrees = 10.04f)))
        assertTrue("跨量化格算变化", base.differsFrom(HudPanelExtras(contactHalfAngleDegrees = 10.2f)))
    }

    @Test
    fun `本系行星行最多三行且原样进入快照`() {
        val rows =
            listOf(
                HudPlanetRow("p1", "岩石行星 I", "轨道 0.42 AU", locked = true),
                HudPlanetRow("p2", "气巨 II", "轨道 1.10 AU", locked = false),
                HudPlanetRow("p3", "冰巨 III", "轨道 2.30 AU", locked = false),
                HudPlanetRow("p4", "岩石行星 IV", "轨道 5.10 AU", locked = false),
            )
        val snapshot = HudSnapshot.of(telemetry(), HudPanelExtras(planetRows = rows))
        assertEquals("面板只画 3 行，多出来的由平板导航页承担", 3, snapshot.planetRows.size)
        assertEquals("锁定优先的顺序必须原样保留", "p1", snapshot.planetRows[0].id)
        assertTrue("默认不在行星系时行星行为空", HudSnapshot.of(telemetry()).planetRows.isEmpty())
    }

    @Test
    fun `方位角变化会触发重画`() {
        val base = HudPanelExtras(azimuthDegrees = 25f)
        assertFalse("1° 以内的抖动不该重画", base.differsFrom(HudPanelExtras(azimuthDegrees = 25.2f)))
        assertTrue("超过 1° 必须重画（滑块拇指要跟手）", base.differsFrom(HudPanelExtras(azimuthDegrees = 30f)))
    }

    @Test
    fun `日志读数带上方位与行星行`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(),
                HudPanelExtras(
                    azimuthDegrees = -40f,
                    planetRows = listOf(HudPlanetRow("p1", "岩石行星 I", "轨道 0.42 AU", locked = false)),
                ),
            )
        val readout = snapshot.readout()
        assertTrue("要能读出面板方位（滑块结果）", readout.contains("方位=-40°"))
        assertTrue("要能读出行星行内容", readout.contains("岩石行星 I"))
    }
}
