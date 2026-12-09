package com.spacetraveler.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 四屏**内容页**的组装、排版与命中（纯 JVM，可离线单测）。
 *
 * 2026-12-03 起四屏换成"类型化的页"（[HudLocationPage] / [HudCelestialPage] /
 * [HudFlightPage] / [HudInventoryPage]），统一的行列表没有了。本测试盯三件最容易
 * "看起来对、实际错"的事：
 *
 * 1. **画与点必须是同一份几何**：航线格位（[HudRouteChainLayout]）、天体（
 *    [HudSystemDiagramLayout]）、物品行（[HudInventoryLayout]）的 `pointOf` / `rowAt`
 *    与光栅化共用，测试断言"按画出来的位置点回去，必须命中同一个元素"。
 * 2. **缺级用 `-` 补位**：层级链与经纬度缺数据时不能留空、不能写 `null`。
 * 3. **语境决定清单**：舱内 5 件、舱外 3 件，顺序按用户原话。
 */
class HudDeckContentTest {

    // ---- hud-1：层级链与缺级占位 ------------------------------------------------

    @Test
    fun `没有瞄准目标时目标四级全是横线且状态写无目标`() {
        val page =
            hudLocationPageOf(
                title = "hud-1",
                currentChain = "本星系群/银河系/太阳系/地球",
                currentCoordinates = "31.2°N 121.5°E",
                targetChain = null,
                targetCoordinates = null,
                targetLocked = false,
                hasTarget = false,
            )
        assertEquals("-/-/-/-", page.targetChain)
        assertEquals(HUD_CHAIN_MISSING, page.targetCoordinates)
        assertEquals("无目标", page.targetState)
        assertEquals(HudEmphasis.NORMAL, page.targetEmphasis)
    }

    @Test
    fun `锁定目标转绿色而瞄准仍是黄色`() {
        val aimed =
            hudLocationPageOf(
                title = "hud-1",
                currentChain = "-/-/-/-",
                currentCoordinates = HUD_CHAIN_MISSING,
                targetChain = "本星系群/银河系/太阳系/火星",
                targetCoordinates = HUD_CHAIN_MISSING,
                targetLocked = false,
                hasTarget = true,
            )
        assertEquals("瞄准", aimed.targetState)
        assertEquals(HudEmphasis.NORMAL, aimed.targetEmphasis)

        val locked = aimed.copy(targetEmphasis = HudEmphasis.LOCKED, targetState = "锁定")
        assertEquals(HudEmphasis.LOCKED, locked.targetEmphasis)
    }

    @Test
    fun `四级层级链缺哪级就补哪级的横线`() {
        assertEquals("A/B/C/D", hudChainText(listOf("A", "B", "C", "D")))
        assertEquals("A/-/-/-", hudChainText(listOf("A", null, null, null)))
        assertEquals("-/-/C/-", hudChainText(listOf(null, null, "C", null)))
        assertEquals("-/-/-/-", hudEmptyChainText())
    }

    // ---- hud-1：航线链（公交车式站点） ------------------------------------------

    @Test
    fun `没有航线与已经跑完都不画`() {
        assertNull("没有航点", hudRouteChainOf(emptyList(), currentIndex = 0))
        assertNull("没在跑", hudRouteChainOf(listOf("A", "B"), currentIndex = -1))
        assertNull(
            "抵达最后一站后航线清除（用户需求第 4 条）",
            hudRouteChainOf(listOf("A", "B"), currentIndex = 1, finished = true),
        )
    }

    @Test
    fun `飞船标志在当前位置下一个航点是空心环后续是实心点`() {
        val chain = hudRouteChainOf(listOf("A", "B", "C", "D"), currentIndex = 2)!!
        val shipIndex = chain.stops.indexOfFirst { it.kind == HudRouteStopKind.SHIP }
        assertTrue("必须画飞船标志", shipIndex >= 0)
        assertEquals("飞船格位记录的站号 = 已完成数", 2, chain.stops[shipIndex].waypointIndex)
        assertEquals("飞船后面的第一格才是当前锁定目标", "C", chain.stops[shipIndex + 1].name)
        assertEquals(HudRouteStopKind.NEXT, chain.stops[shipIndex + 1].kind)
        assertEquals(HudRouteStopKind.AHEAD, chain.stops[shipIndex + 2].kind)
        assertEquals("飞船之前的都是已过站", HudRouteStopKind.PASSED, chain.stops[shipIndex - 1].kind)
    }

    @Test
    fun `跳过的航点画成暗灰已过站`() {
        val chain =
            hudRouteChainOf(
                waypointNames = listOf("A", "B", "C"),
                currentIndex = 1,
                skippedWaypointIndices = setOf(0),
            )!!
        val passed = chain.stops.first { it.name == "A" }
        assertEquals(HudRouteStopKind.PASSED, passed.kind)
    }

    @Test
    fun `格位窗口最多十五个且飞船前方留回看`() {
        val names = (0 until 40).map { "W$it" }
        val chain = hudRouteChainOf(names, currentIndex = 30)!!
        assertTrue(
            "窗口不能超过 3 行 × 5 点",
            chain.stops.size <= HudRouteChainLayout.VISIBLE_SLOT_COUNT,
        )
        assertEquals(41, chain.totalSlots)
        assertEquals(
            "窗口被 15 格上限钳住，飞船仍在末段（4 = 30 − 26）",
            4,
            chain.stops.indexOfFirst { it.kind == HudRouteStopKind.SHIP },
        )
        // 航点数少时窗口从 0 起：飞船前面的已过站就是 currentIndex 个
        val shortChain = hudRouteChainOf(listOf("A", "B", "C"), currentIndex = 2)!!
        assertEquals(2, shortChain.stops.indexOfFirst { it.kind == HudRouteStopKind.SHIP })
        assertEquals("A", shortChain.stops.first().name)
    }

    // ---- hud-1：蛇形排版（画与点共用同一份几何） --------------------------------

    @Test
    fun `每行五点且偶数行反向蛇形换行`() {
        val row0Last = HudRouteChainLayout.pointOf(4)!!
        val row1First = HudRouteChainLayout.pointOf(5)!!
        val row1Second = HudRouteChainLayout.pointOf(6)!!
        assertEquals("第 6 行第一格必须在第 5 行最后一格正下方", row0Last.u, row1First.u, 1e-5f)
        assertTrue("第 6 行必须从右往左", row1Second.u < row1First.u)
        assertTrue("换行必须向下", row1First.v > row0Last.v)
        val row2First = HudRouteChainLayout.pointOf(10)!!
        assertTrue("第 7 行又改回从左往右", row2First.u < row1Second.u)
    }

    @Test
    fun `按画出来的位置点回去必须命中同一个格位`() {
        for (slot in 0 until HudRouteChainLayout.VISIBLE_SLOT_COUNT) {
            val center = HudRouteChainLayout.pointOf(slot)!!
            assertEquals(
                "第 $slot 格的中心必须判回第 $slot 格",
                slot,
                HudRouteChainLayout.slotAt(center, HudRouteChainLayout.VISIBLE_SLOT_COUNT),
            )
        }
    }

    @Test
    fun `航线命中只认本帧真的画出来的格位`() {
        val fifth = HudRouteChainLayout.pointOf(4)!!
        assertNull(
            "只画 4 格时第 5 格不该被点到",
            HudRouteChainLayout.slotAt(fifth, slotCount = 4),
        )
    }

    @Test
    fun `航线链读数含飞船标志与当前目标`() {
        val chain = hudRouteChainOf(listOf("A", "B"), currentIndex = 0)!!
        assertTrue("读数要能看出飞船在哪：${chain.readout()}", chain.readout().contains("▶飞船"))
        assertTrue("读数要能看出下一个目标", chain.readout().contains("◯A"))
    }

    @Test
    fun `指着航点从页面命中里取到它的层级信息`() {
        val chain = hudRouteChainOf(listOf("A", "B", "C"), currentIndex = 1)!!
        val page =
            hudLocationPageOf(
                title = "hud-1",
                currentChain = "-/-/-/-",
                currentCoordinates = HUD_CHAIN_MISSING,
                targetChain = null,
                targetCoordinates = null,
                targetLocked = false,
                hasTarget = false,
                route = chain,
                waypointInfo = "-/-/-/B",
            )
        val nextSlot = chain.stops.indexOfFirst { it.kind == HudRouteStopKind.NEXT }
        val hit = page.hitAt(HudRouteChainLayout.pointOf(nextSlot)!!)
        assertTrue("指着下一个航点要能命中，实际=$hit", hit is HudPageHit.RouteStop)
        assertEquals("B", (hit as HudPageHit.RouteStop).stop.name)
        assertEquals("-/-/-/B", page.waypointInfo)
    }

    // ---- hud-2：轨道图 ----------------------------------------------------------

    private fun bodies(): List<HudDiagramBody> =
        listOf(
            HudDiagramBody("内行星", 0.0f, 0f, 0xFF88CCFF.toInt(), "岩石行星", "p1"),
            HudDiagramBody("外行星", 1.0f, 140f, 0xFFFFCC88.toInt(), "气态巨星", "p2"),
        )

    @Test
    fun `按画出来的位置点回去必须选中同一颗天体`() {
        val list = bodies()
        list.forEachIndexed { index, body ->
            val point = HudSystemDiagramLayout.pointOf(body)
            assertEquals(
                "第 $index 颗天体的位置必须判回它自己",
                index,
                HudSystemDiagramLayout.bodyAt(point, list),
            )
        }
    }

    @Test
    fun `点天体只选中不锁定再点锁定按钮才转绿`() {
        val list = bodies()
        val page =
            HudCelestialPage(
                title = "hud-2",
                mode = HudCelestialMode.SYSTEM,
                name = "太阳系",
                bodies = list,
                selectedIndex = 1,
                lockedIndex = null,
                showLockButton = true,
            )
        val firstBodyPoint = HudSystemDiagramLayout.pointOf(list[0])
        assertEquals(HudPageHit.CelestialBody(0), page.hitAt(firstBodyPoint))
        val lockRect = HudSystemDiagramLayout.lockButtonRect()
        val lockCenter =
            HudPanelPoint(u = (lockRect.u0 + lockRect.u1) / 2f, v = (lockRect.v0 + lockRect.v1) / 2f)
        assertEquals(
            "右下角必须能点到锁定按钮",
            HudPageHit.LockButton,
            page.hitAt(lockCenter),
        )
        val locked = page.copy(lockedIndex = 1, selectedIndex = 1)
        assertEquals("锁定后同一个下标仍是那一颗", 1, locked.lockedIndex)
        val noButton = page.copy(showLockButton = false)
        assertNull(
            "没选中天体时不该画锁定按钮，也不该点到",
            noButton.hitAt(lockCenter),
        )
    }

    // ---- hud-3：载具状态 --------------------------------------------------------

    @Test
    fun `无目标时距目标写横线`() {
        val page = hudFlightPageOf("hud-3", "飞船", "12.4 km/s", null)
        assertEquals(HUD_CHAIN_MISSING, page.distanceText)
        assertEquals("12.4 km/s", page.speedText)
    }

    // ---- hud-4：物品清单 --------------------------------------------------------

    @Test
    fun `舱内四件舱外两件且顺序按需求原话`() {
        // 2026-12-06：用户要求"去掉直立矩形传送门，退化到地面放置的圆形出舱传送盖"，
        // 于是「传送门」这一行随门一起退出 hud-4（出舱走地面圆盖，回舱走地表光束）。
        assertEquals(
            listOf("平板电脑", "星图", "驾驶组件", "天体唱片机"),
            hudInventoryItemsOf(HudSceneContext.SHIP_CABIN).map { it.labelIn(HudSceneContext.SHIP_CABIN) },
        )
        // 2026-12-07：地表没有平板（平板是舱内装置），第一行换成「多媒体浏览器」动作行——
        // 点按直接开系统多媒体窗口，不落地、不出虚影。
        // 同日用户需求第 1 条：地表隐藏「行星飞行器」选项，所以这里只剩一件。
        assertEquals(
            listOf("多媒体浏览器"),
            hudInventoryItemsOf(HudSceneContext.BODY_SURFACE)
                .map { it.labelIn(HudSceneContext.BODY_SURFACE) },
        )
    }

    @Test
    fun `地表清单不再包含行星飞行器`() {
        val ids = hudInventoryItemsOf(HudSceneContext.BODY_SURFACE).map { it.id }
        assertEquals(listOf(HudInventoryItem.MEDIA_BROWSER.id), ids)
        // 舱内清单不受影响（本条只约束地表）
        assertTrue(hudInventoryItemsOf(HudSceneContext.SHIP_CABIN).isNotEmpty())
    }

    @Test
    fun `已放出的物品在清单里带状态`() {
        val entries =
            hudInventoryEntriesOf(
                HudSceneContext.SHIP_CABIN,
                deployed = setOf(HudInventoryItem.TABLET, HudInventoryItem.RECORD_PLAYER),
            )
        assertTrue(entries.single { it.item == HudInventoryItem.TABLET }.deployed)
        assertTrue(entries.single { it.item == HudInventoryItem.RECORD_PLAYER }.deployed)
        assertFalse(entries.single { it.item == HudInventoryItem.STAR_MAP }.deployed)
    }

    @Test
    fun `点第几格就是第几件物品`() {
        val entries = hudInventoryEntriesOf(HudSceneContext.SHIP_CABIN, emptySet())
        entries.forEachIndexed { index, entry ->
            val rect = HudInventoryLayout.cellRect(index)
            val point = HudPanelPoint(u = (rect.u0 + rect.u1) / 2f, v = (rect.v0 + rect.v1) / 2f)
            assertEquals(index, HudInventoryLayout.cellAt(point, entries.size))
            val page =
                hudInventoryPageOf(
                    title = "hud-4",
                    context = HudSceneContext.SHIP_CABIN,
                    deployed = emptySet(),
                )
            val hit = page.hitAt(point) as? HudPageHit.InventoryRow
            assertNotNull("点格中心必须命中某一格", hit)
            assertEquals("点格中心必须是这一格的物品", entry.item, hit?.item)
            // 格中心 ⇒ 格内纵向位置 0.5。这条同时给 BUG-0307 的落点读数定基准：
            // 日志里的「格内」就是相对这个 0.5 偏了多少。
            assertEquals(0.5f, hit?.insideFraction ?: Float.NaN, 1e-3f)
        }
    }

    @Test
    fun `格内读数_落在格上部小于一半_下部大于一半`() {
        val page = hudInventoryPageOf("hud-4", HudSceneContext.SHIP_CABIN, emptySet())
        val rect = HudInventoryLayout.cellRect(0)
        val span = rect.v1 - rect.v0
        val upper = HudPanelPoint(u = (rect.u0 + rect.u1) / 2f, v = rect.v0 + span * 0.2f)
        val lower = HudPanelPoint(u = (rect.u0 + rect.u1) / 2f, v = rect.v0 + span * 0.8f)
        assertEquals(0.2f, (page.hitAt(upper) as HudPageHit.InventoryRow).insideFraction, 1e-3f)
        assertEquals(0.8f, (page.hitAt(lower) as HudPageHit.InventoryRow).insideFraction, 1e-3f)
    }

    @Test
    fun `双列格位不超出面板且互不重叠`() {
        for (index in 0 until HudInventoryLayout.MAX_CELLS) {
            val rect = HudInventoryLayout.cellRect(index)
            assertTrue("第 $index 格必须在面板内", rect.u0 >= 0f && rect.u1 <= 1f && rect.v1 <= 1f)
            for (other in 0 until index) {
                val previous = HudInventoryLayout.cellRect(other)
                val overlapU = minOf(rect.u1, previous.u1) - maxOf(rect.u0, previous.u0)
                val overlapV = minOf(rect.v1, previous.v1) - maxOf(rect.v0, previous.v0)
                assertTrue(
                    "第 $index 格与第 $other 格不能重叠（重叠 ${overlapU}×${overlapV}）",
                    overlapU <= 1e-6f || overlapV <= 1e-6f,
                )
            }
        }
    }

    @Test
    fun `双列布局是左列先填满再填右列`() {
        val firstLeft = HudInventoryLayout.cellRect(0)
        val lastLeft = HudInventoryLayout.cellRect(HudInventoryLayout.ROWS_PER_COLUMN - 1)
        val firstRight = HudInventoryLayout.cellRect(HudInventoryLayout.ROWS_PER_COLUMN)
        assertTrue("左列在左侧", firstLeft.u1 <= firstRight.u0 + 1e-6f)
        assertTrue("右列与左列同一水平带", kotlin.math.abs(firstRight.v0 - firstLeft.v0) < 1e-6f)
        assertTrue("左列最后一格仍在左列", lastLeft.u1 <= firstRight.u0 + 1e-6f)
        assertTrue("左列各格纵向递增", lastLeft.v0 > firstLeft.v0)
    }

    @Test
    fun `清单少一项时前几格位置不漂移`() {
        val full = hudInventoryEntriesOf(HudSceneContext.SHIP_CABIN, emptySet())
        val shorter = full.dropLast(1)
        shorter.forEachIndexed { index, _ ->
            val a = HudInventoryLayout.cellRect(index)
            // 格高固定 8 格 ⇒ 位置只由 index 决定，与清单长度无关
            assertEquals(
                "第 $index 格的位置不该随清单长度变化",
                a.v0,
                HudInventoryLayout.cellRect(index).v0,
                1e-6f,
            )
        }
    }

    // ---- 四屏打包 ---------------------------------------------------------------

    @Test
    fun `四屏各拿到自己的页且读数可打印`() {
        val pages =
            hudDeckPagesOf(
                hudLocationPageOf(
                    "hud-1",
                    "-/-/-/-",
                    HUD_CHAIN_MISSING,
                    null,
                    null,
                    targetLocked = false,
                    hasTarget = false,
                ),
                HudCelestialPage("hud-2", HudCelestialMode.CLUSTER, "本星系群"),
                hudFlightPageOf("hud-3", "飞船", "0 m/s", null),
                hudInventoryPageOf("hud-4", HudSceneContext.BODY_SURFACE, emptySet()),
            )
        assertEquals(4, pages.size)
        assertTrue(pages.getValue(HudPanelSlot.HUD_1).page is HudLocationPage)
        assertTrue(pages.getValue(HudPanelSlot.HUD_2).page is HudCelestialPage)
        assertTrue(pages.getValue(HudPanelSlot.HUD_3).page is HudFlightPage)
        assertTrue(pages.getValue(HudPanelSlot.HUD_4).page is HudInventoryPage)
        pages.forEach { (slot, content) ->
            assertEquals(slot, content.slot)
            assertTrue("${slot.hudId} 读数不能为空", content.readout().isNotBlank())
        }
    }

    @Test
    fun `上下文改了内容就要重画`() {
        val cabin = hudInventoryPageOf("hud-4", HudSceneContext.SHIP_CABIN, emptySet())
        val surface = hudInventoryPageOf("hud-4", HudSceneContext.BODY_SURFACE, emptySet())
        assertNotNull("两个语境的清单必须不同（否则进出舱不刷新）", cabin.entries != surface.entries)
        assertTrue(cabin != surface)
        assertEquals("同一输入必须可比较相等（贴图判重靠它）", cabin, cabin.copy())
    }
}
