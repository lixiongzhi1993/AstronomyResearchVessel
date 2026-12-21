package com.spacetraveler.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * hud-4 **行实体归属**的 JVM 锁（BUG-0307 H8 前半）。
 *
 * 锁三件事：
 * 1. 平台给了行实体时，命中行**以平台为准**，不被 uv 反推覆盖（"低了一格"的结构性解法）；
 * 2. 平台没给（模拟器 / 未拆实体）时退化成 uv 反推，行为与旧实现一致；
 * 3. 实体名可逆，且槽位不一致时**不采信**（防止点 A 屏按 B 屏行号执行）。
 */
class HudRowAttributionTest {

    /** hud-4 当前所在的槽位（名字里的槽位必须与它一致才采信）。 */
    private val slot = HudPanelSlot.HUD_4

    @Test
    fun `平台给了行实体时以平台为准`() {
        // 落点故意放在第一格（uv 反推 = 0），平台却说第 5 行
        val point = centerOf(0)
        val hit = HudInventoryLayout.cellAt(point, cellCount = 8, targetEntityRow = 5)
        assertEquals("平台命中优先，uv 只算格内纵向读数", 5, hit)
    }

    @Test
    fun `平台行号超出本屏格数时退回 uv 反推`() {
        val point = centerOf(0)
        // 只有 3 件物品，平台却给了第 5 行（实体没跟着刷新）：必须退回几何
        assertEquals(0, HudInventoryLayout.cellAt(point, cellCount = 3, targetEntityRow = 5))
        assertEquals("负行号同样退回几何", 0, HudInventoryLayout.cellAt(point, cellCount = 3, targetEntityRow = -1))
    }

    @Test
    fun `没有平台行号时行为与旧实现一致`() {
        assertEquals(0, HudInventoryLayout.cellAt(centerOf(0), 8))
        assertEquals(7, HudInventoryLayout.cellAt(centerOf(7), 8))
        assertNull("行缝 / 页面标题区不归任何行", HudInventoryLayout.cellAt(HudPanelPoint(0.5f, 0.02f), 8))
    }

    @Test
    fun `实体名可逆`() {
        for (index in 0 until HudInventoryLayout.MAX_CELLS) {
            val name = HudRowEntities.nameOf(slot, index)
            assertEquals("$index 的名字必须能解回自己：$name", slot to index, HudRowEntities.parse(name))
            assertEquals(index, HudRowEntities.rowOf(name, slot))
        }
    }

    @Test
    fun `不是行实体的名字一律不采信`() {
        assertNull(HudRowEntities.parse(null))
        assertNull(HudRowEntities.parse(""))
        assertNull(HudRowEntities.parse("hud.deck.panel"))
        assertNull(HudRowEntities.parse("hud4.row.HUD_4"))
        assertNull(HudRowEntities.parse("hud4.row.HUD_4.x"))
        assertNull("越界行号不算", HudRowEntities.parse("hud4.row.HUD_4.99"))
        assertNull("未知槽位不算", HudRowEntities.parse("hud4.row.NOT_A_SLOT.0"))
    }

    @Test
    fun `槽位不一致的行实体不采信`() {
        val name = HudRowEntities.nameOf(HudPanelSlot.HUD_1, 3)
        assertNull("点在 HUD_4 却拿到 LEFT_UP 的行号：宁可退回 uv", HudRowEntities.rowOf(name, slot))
        assertEquals(3, HudRowEntities.rowOf(name, HudPanelSlot.HUD_1))
    }

    @Test
    fun `页面命中把平台行号变成物品`() {
        val items = HudInventoryItem.entries.take(6)
        val entries =
            items.map { item ->
                HudInventoryEntry(item = item, label = item.shipLabel, deployed = false)
            }
        val page = HudInventoryPage(title = "物品", contextLabel = "舱内", entries = entries)
        val hit = page.hitAt(centerOf(0), targetEntityRow = 4) as? HudPageHit.InventoryRow
        assertEquals("平台说第 4 行就是第 4 件", items[4].id, hit?.item?.id)
    }

    /** 第 [index] 格的中心点（归一化面板坐标）。 */
    private fun centerOf(index: Int): HudPanelPoint {
        val rect = HudInventoryLayout.cellRect(index)
        return HudPanelPoint(u = (rect.u0 + rect.u1) / 2f, v = (rect.v0 + rect.v1) / 2f)
    }
}
