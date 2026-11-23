package com.spacetraveler.hud

import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.navigation.HudPlanetRow
import com.spacetraveler.readout.ReadoutTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 四面板的内容分配与行排版（纯 JVM，可离线单测）。
 *
 * 覆盖三件最容易"看起来对、实际错"的事：
 * 1. 五条基础读数**一条都不能丢**（拆成四块时最怕某条被覆盖）；
 * 2. 行星行的 `targetId` 必须挂在**画出来的那一行**上（挂错行 = 指着 A 锁到 B）；
 * 3. 行矩形与行号必须自洽（光栅化与命中用同一组数）。
 */
class HudDeckContentTest {

    /** 造一份"什么都有"的快照：锁定 + 3 颗行星 + 干扰。 */
    private fun snapshotWithPlanets(alert: Boolean = true): HudSnapshot =
        HudSnapshot(
            title = HudSnapshot.TITLE,
            subtitle = "银河系 / 太阳系",
            rows =
                listOf(
                    HudRow("锁定", "岩石行星 II", "距离 0.42 AU"),
                    HudRow("档位", "超巡 · 12.4 km/s", "杆位 62%"),
                    HudRow("天体", "恒星", "半角 2.1°"),
                    HudRow("干扰", if (alert) "是" else "否", "逃逸锥 未对准"),
                    HudRow("本系", "3 行星", "太阳"),
                ),
            planetRows =
                listOf(
                    HudPlanetRow(id = "p1", name = "岩石行星 I", detailText = "轨道 0.31 AU", locked = false),
                    HudPlanetRow(id = "p2", name = "岩石行星 II", detailText = "轨道 0.42 AU", locked = true),
                    HudPlanetRow(id = "p3", name = "气态巨星", detailText = "轨道 5.20 AU", locked = false),
                ),
            azimuthDegrees = 0f,
            isAlert = alert,
        )

    @Test
    fun `五条基础读数拆到四块面板后一条都不丢`() {
        val contents = hudDeckContents(snapshotWithPlanets())
        assertEquals("四块必须全有内容", HudPanelSlot.entries.size, contents.size)

        val values = contents.values.flatMap { content -> content.lines.map { it.value } }
        listOf("岩石行星 II", "超巡 · 12.4 km/s", "恒星", "是", "3 行星").forEach { expected ->
            assertTrue("缺少读数：$expected（实际=$values）", values.any { it == expected })
        }
    }

    @Test
    fun `导航面板的行星行挂着目标 id 且锁定的那颗有圆点`() {
        val navigation = hudDeckContents(snapshotWithPlanets()).getValue(HudPanelSlot.NAVIGATION)
        val planetLines = navigation.lines.filter { it.targetId != null }

        assertEquals("三颗行星都要能锁", listOf("p1", "p2", "p3"), planetLines.map { it.targetId })
        assertEquals("只有当前锁定的那颗带标记", listOf("p2"), planetLines.filter { it.locked }.map { it.targetId })
    }

    @Test
    fun `每块面板不超过四行`() {
        hudDeckContents(snapshotWithPlanets()).values.forEach { content ->
            assertTrue("${content.title} 行数=${content.lines.size}", content.lines.size <= HudDeckLayout.MAX_LINE_COUNT)
        }
    }

    @Test
    fun `干扰时只有天体面板转告警色`() {
        val contents = hudDeckContents(snapshotWithPlanets(alert = true))
        assertTrue(contents.getValue(HudPanelSlot.CELESTIAL).isAlert)
        assertTrue(
            "其余三块不该跟着变色",
            HudPanelSlot.entries
                .filter { it != HudPanelSlot.CELESTIAL }
                .none { contents.getValue(it).isAlert },
        )
    }

    @Test
    fun `行号落在自己的行矩形内且行与行不重叠`() {
        for (index in 0 until HudDeckLayout.MAX_LINE_COUNT) {
            val rect = HudDeckLayout.lineRect(index)
            val middle = HudPanelPoint(u = 0.5f, v = (rect.v0 + rect.v1) / 2f)
            assertEquals("第 $index 行的中点必须判回第 $index 行", index, HudDeckLayout.lineIndexAt(middle))
            if (index > 0) {
                val previous = HudDeckLayout.lineRect(index - 1)
                assertTrue("第 $index 行上边不能压到上一行", rect.v0 >= previous.v1 - 1e-6f)
            }
        }
    }

    @Test
    fun `标题区不算任何一行`() {
        assertNull(HudDeckLayout.lineIndexAt(HudPanelPoint(u = 0.5f, v = 0.02f)))
    }

    @Test
    fun `落点取到的目标 id 与画出来的那一行一致`() {
        val navigation = hudDeckContents(snapshotWithPlanets()).getValue(HudPanelSlot.NAVIGATION)
        // 第 0 行是"锁定"读数（不可锁），第 1..3 行是 p1..p3
        val secondRow = HudDeckLayout.lineRect(1)
        val point = HudPanelPoint(u = 0.5f, v = (secondRow.v0 + secondRow.v1) / 2f)
        assertEquals("p1", hudDeckLockTargetAt(navigation, point))
        assertNull("锁定读数行不可锁", hudDeckLockTargetAt(navigation, HudPanelPoint(0.5f, 0.22f)))
    }

    @Test
    fun `停留计时按目标 id 记且换目标要重计`() {
        val dwell = HudLockDwell(requiredSeconds = 0.6)
        assertNull(dwell.update("p1", 0.0))
        assertNull(dwell.update("p1", 0.5))
        assertNull("0.5 s 还不够", dwell.update("p1", 0.5))
        assertEquals("满 0.6 s 才触发", "p1", dwell.update("p1", 0.6))
        assertNull("触发过就不再触发", dwell.update("p1", 0.7))
        assertNull("换目标必须清零重计", dwell.update("p2", 0.8))
        assertEquals("p2 自己满 0.6 s", "p2", dwell.update("p2", 1.41))
    }

    @Test
    fun `一直指着图标满零四秒才展开`() {
        val dwell = HudHoldDwell(requiredSeconds = 0.4)
        assertEquals(false, dwell.update(holding = true, nowSeconds = 0.0))
        assertEquals(false, dwell.update(holding = true, nowSeconds = 0.39))
        assertEquals(true, dwell.update(holding = true, nowSeconds = 0.41))
        assertEquals(false, dwell.update(holding = true, nowSeconds = 0.42))
        assertEquals("中断后必须重计", false, dwell.update(holding = false, nowSeconds = 0.5))
        assertEquals(false, dwell.update(holding = true, nowSeconds = 0.6))
    }

    @Test
    fun `空快照也能拼出四块面板`() {
        val contents = hudDeckContents(HudSnapshot.IDLE)
        assertEquals(4, contents.size)
        val navigation = contents.getValue(HudPanelSlot.NAVIGATION)
        assertTrue("没有行星时要写一句说明而不是留白", navigation.lines.any { it.value.contains("不在行星系内") })
    }

    @Test
    fun `读数行文本可打印且不含空标签`() {
        hudDeckContents(snapshotWithPlanets()).forEach { (slot, content) ->
            val readout = content.readout()
            assertTrue("${slot.displayName} 读数不能为空", readout.isNotBlank())
            content.lines.forEach { line ->
                assertTrue("标签不能为空", line.label.isNotBlank())
                assertTrue("值不能为空", line.value.isNotBlank())
            }
        }
    }

    /**
     * 英文界面：标题与空态说明必须真的换掉，且**一个汉字都不能剩**。
     *
     * 为什么用 `IDLE`：它是唯一一份"所有分支都走空态"的快照，
     * 正好覆盖标题 + 空态行这两处最容易漏掉的硬编码。
     */
    @Test
    fun `英文界面的四块面板标题与空态说明不含中文`() {
        val contents = hudDeckContents(HudSnapshot.idle(ReadoutTexts.English), ReadoutTexts.English)

        assertEquals(
            "四块标题按设计稿只留缩写",
            listOf("NAV", "FLY", "SKY", "AUX"),
            HudPanelSlot.entries.map { slot -> contents.getValue(slot).title },
        )
        val navigation = contents.getValue(HudPanelSlot.NAVIGATION)
        assertTrue(
            "没有行星时要写英文说明",
            navigation.lines.any { it.value == "Not in a system" },
        )
        contents.forEach { (slot, content) ->
            assertNoCjk("${slot.name} 标题", content.title)
            content.lines.forEach { line ->
                assertNoCjk("${slot.name} 标签", line.label)
                assertNoCjk("${slot.name} 值", line.value)
                line.note?.let { note -> assertNoCjk("${slot.name} 次读数", note) }
            }
        }
    }

    /** 英文界面的航线行：标签 / 进度 / 跳过原因同一套判定、换一份措辞。 */
    @Test
    fun `英文界面的航线行与跳过行不含中文`() {
        val route =
            HudRouteReadout(
                running = true,
                waypointNumber = 1,
                waypointCount = 2,
                phaseLabel = "SEEKING",
                skippedCount = 1,
                lastSkipBodyLabel = "Ceres",
                lastSkipReason = RouteSkipReason.SCAN_TIMEOUT,
                draftWaypointCount = 2,
            )
        val snapshot =
            HudSnapshot(
                title = "NAV",
                subtitle = "Sol",
                rows = emptyList(),
                isAlert = false,
                route = route,
            )
        val contents = hudDeckContents(snapshot, ReadoutTexts.English)

        val flight = contents.getValue(HudPanelSlot.FLIGHT)
        val routeLine = flight.lines.single { it.label == "ROUTE" }
        assertEquals("wp 1/2", routeLine.value)
        assertEquals("phase=SEEKING · skipped=1", routeLine.note)

        val auxiliary = contents.getValue(HudPanelSlot.AUXILIARY)
        val skipLine = auxiliary.lines.single { it.label == "SKIP" }
        assertEquals("1 waypoint", skipLine.value)
        assertEquals("Ceres:scan timed out", skipLine.note)

        listOf(flight, auxiliary).forEach { content ->
            content.lines.forEach { line ->
                assertNoCjk("航线读数标签", line.label)
                assertNoCjk("航线读数主值", line.value)
                line.note?.let { note -> assertNoCjk("航线读数次值", note) }
            }
        }
    }

    /** 断言一段文本里没有 CJK 统一表意文字（英文界面的硬要求）。 */
    private fun assertNoCjk(what: String, text: String) {
        assertTrue("$what 含汉字：$text", !CJK.containsMatchIn(text))
    }

    private companion object {

        /** CJK 统一表意文字（够用：本项目界面文案只用简体中文）。 */
        val CJK = Regex("[\\u4e00-\\u9fff]")
    }
}
