package com.spacetraveler.hud

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.navigation.FlightTelemetry
import com.spacetraveler.navigation.HudPlanetRow
import com.spacetraveler.readout.TargetDistance
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
        targetKind: WarpTargetKind? = null,
        distance: TargetDistance? = null,
        speedKmPerSecond: Double = 42.0,
        dockedName: String? = null,
        dockedDistance: TargetDistance? = null,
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
            warpDistance = distance,
            warpAngleDegrees = 3f,
            dockedStructureName = dockedName,
            dockedStructureKind = if (dockedName == null) null else WarpTargetKind.GALAXY_CLUSTER,
            dockedStructureDistance = dockedDistance,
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
                telemetry(targetName = "S1 b", targetKind = WarpTargetKind.PLANET, distance = TargetDistance.Orbit(0.42)),
            )
        assertEquals("S1 b", snapshot.rows[0].value)
        assertTrue("次读数应带距离", snapshot.rows[0].note!!.contains("轨道 0.42 AU"))
        assertTrue("次读数应带角距", snapshot.rows[0].note!!.contains("3"))
    }

    @Test
    fun `干扰中且逃逸锥未对准时进告警色`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(targetName = "S1 b", targetKind = WarpTargetKind.PLANET),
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
    fun `停靠结构挡路时锁定行写无法继续靠近`() {
        // 第 6 步（2026-11-16）：停在团 / 星系旁、船头对着它、没锁目标 ⇒ 无目标跃迁被封。
        // 面板必须把原因写在玩家正在看的那一行，否则"推杆没反应"会被读成推进器失灵
        val snapshot =
            HudSnapshot.of(
                telemetry(),
                HudPanelExtras(approachBlocked = true),
            )
        assertEquals("未锁定目标", snapshot.rows[0].value)
        assertEquals("当前目标无法继续靠近", snapshot.rows[0].note)
        assertTrue("挡路也是告警，面板要转告警色", snapshot.isAlert)
    }

    @Test
    fun `挡路提示优先于转动船头的提示`() {
        val blocked =
            HudSnapshot.of(telemetry(), HudPanelExtras(approachBlocked = true))
        assertNotEquals("转动船头对准目标", blocked.rows[0].note)
    }

    /**
     * 停靠团 / 星系时那一行改报「停靠」+ **星表距离**。
     *
     * 抵达结构后锁定被清空，旧实现会让面板写"未锁定目标"——玩家看不出自己停在哪，
     * 也读不到距离（设计稿 §2.2 要求这里必须是星表值，不是 5 m 级的渲染距离）。
     */
    @Test
    fun `停靠结构时目标行改成停靠并给出星表距离`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(dockedName = "星系群 PGC 41220", dockedDistance = TargetDistance.LightYears(1.64e8)),
            )
        assertEquals("面板恒为 5 行", 5, snapshot.rows.size)
        assertEquals("停靠", snapshot.rows[0].label)
        assertEquals("星系群 PGC 41220", snapshot.rows[0].value)
        assertTrue(
            "次读数必须是星表距离 + 已停靠：${snapshot.rows[0].note}",
            snapshot.rows[0].note!!.contains("观测 1.6 亿 ly") &&
                snapshot.rows[0].note!!.contains("已停靠"),
        )
    }

    /** 停靠 + 挡路：两个读数都要在（距离说明"它多远"，挡路说明"为什么推不动"）。 */
    @Test
    fun `停靠且挡路时同时给出距离与无法靠近`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(dockedName = "星系群 PGC 41220", dockedDistance = TargetDistance.LightYears(1.64e8)),
                HudPanelExtras(approachBlocked = true),
            )
        val note = snapshot.rows[0].note!!
        assertTrue(note, note.contains("观测 1.6 亿 ly"))
        assertTrue(note, note.contains("当前目标无法继续靠近"))
        assertTrue("挡路也是告警", snapshot.isAlert)
    }

    /** 锁定优先于停靠：玩家在结构旁重新锁了别的东西，行 ① 必须报锁定目标。 */
    @Test
    fun `锁定优先于停靠读数`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(
                    targetName = "S1 b",
                    targetKind = WarpTargetKind.PLANET,
                    distance = TargetDistance.Orbit(0.42),
                    dockedName = "星系群 PGC 41220",
                    dockedDistance = TargetDistance.LightYears(1.64e8),
                ),
            )
        assertEquals("锁定", snapshot.rows[0].label)
        assertEquals("S1 b", snapshot.rows[0].value)
        assertFalse("停靠距离不该盖掉锁定目标的距离", snapshot.rows[0].note!!.contains("1.6 亿 ly"))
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
        val readout = HudSnapshot.of(telemetry(targetName = "S1 b", targetKind = WarpTargetKind.PLANET)).readout()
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

    /**
     * 换界面语言只换措辞，不改结构：五行仍是五行，标签换成英文短词。
     *
     * HUD 画在 3D 贴图上，英文标签长度必须接近：`LOCK/TIER/BODY/INTF/SYS` 与
     * 两个汉字的宽度相当（面板只有 22° 宽，长标签会把整行挤掉）。
     */
    @Test
    fun `英文文案下面板结构与五行标签仍然成立`() {
        val snapshot =
            HudSnapshot.of(
                telemetry(),
                HudPanelExtras(interference = true, escapeConeAligned = true, planetCount = 4),
                com.spacetraveler.readout.ReadoutTexts.English,
            )
        assertEquals("面板恒为 5 行", 5, snapshot.rows.size)
        assertEquals("LOCK", snapshot.rows[0].label)
        assertEquals("TIER", snapshot.rows[1].label)
        assertEquals("BODY", snapshot.rows[2].label)
        assertEquals("INTF", snapshot.rows[3].label)
        assertEquals("SYS", snapshot.rows[4].label)
        assertEquals("No target locked", snapshot.rows[0].value)
        assertEquals("YES", snapshot.rows[3].value)
        assertEquals("Escape cone aligned", snapshot.rows[3].note)
        assertEquals("4 planets", snapshot.rows[4].value)
    }
}


