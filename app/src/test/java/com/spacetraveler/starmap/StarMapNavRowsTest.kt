package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星图搜索区「行」的成型锁（缺口 #20）。
 *
 * 界面只负责画 [StarMapNavRow]，所以"名字 / 距离 / ETA / 是否已锁定"必须在纯函数里定死。
 * 这里同时锁住"星表没就绪时不炸、不画半成品"（面板在载入的几秒里就会组合一次）。
 */
class StarMapNavRowsTest {

    private fun catalog(): ChartCatalog =
        ChartCatalog(
            groups =
                listOf(
                    GalaxyGroupRecord(
                        pgc = 1000,
                        memberCount = 12,
                        positionMpc = ChartVector(20.0, 0.0, 0.0),
                    ),
                ),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )

    /** 星表未就绪 / 查询为空 ⇒ 空行，不抛异常。 */
    @Test
    fun `星表未就绪或空查询时没有行`() {
        assertTrue(starMapSearchRows(null, "1000", null).isEmpty())
        assertTrue(starMapSearchRows(catalog(), "", null).isEmpty())
        assertTrue(starMapSearchRows(catalog(), "1000", null, limit = 0).isEmpty())
    }

    /** 行里必须带距离与 ETA：列表的意义就是"这个目标有多远、要飞多久"。 */
    @Test
    fun `搜索行带距离与 ETA`() {
        val rows = starMapSearchRows(catalog(), "1000", lockedId = null, limit = 2)
        assertEquals(2, rows.size)
        assertEquals(StarMapTargets.clusterIdOf(1000), rows[0].id)
        assertTrue(rows[0].detailText().contains("ly"))
        assertTrue(rows[0].detailText().contains("约 "))
        assertFalse(rows[0].locked)
    }

    /** 已锁定的行必须标出来（界面据此画绿字并禁止再点）。 */
    @Test
    fun `已锁定目标在行里被标出`() {
        val locked = StarMapTargets.systemIdOf(1000, 1)
        val rows = starMapSearchRows(catalog(), "1000", lockedId = locked, limit = 20)
        val row = rows.first { it.id == locked }
        assertTrue(row.locked)
        assertTrue(rows.filter { it.id != locked }.none { it.locked })
    }

    /** 书签 / 历史的 id 可能已不在当前星表：跳过，不画空名字。 */
    @Test
    fun `解析不出的存档 id 被跳过`() {
        val rows =
            starMapListRows(
                catalog = catalog(),
                ids = listOf(StarMapTargets.clusterIdOf(1000), "chart:group/777"),
                lockedId = null,
            )
        assertEquals(1, rows.size)
        assertEquals(StarMapTargets.clusterIdOf(1000), rows[0].id)
        assertTrue(starMapListRows(null, listOf(StarMapTargets.clusterIdOf(1000)), null).isEmpty())
    }

    /** 关闭虚拟天体时只出群（与搜索同一条开关，不要在行成型处再判一次别的规则）。 */
    @Test
    fun `关闭虚拟天体时只出群这一级`() {
        val rows =
            starMapSearchRows(
                catalog = catalog(),
                query = "1000",
                lockedId = null,
                limit = 20,
                virtualBodies = false,
            )
        assertEquals(1, rows.size)
        assertEquals(StarMapTargets.clusterIdOf(1000), rows[0].id)
        assertEquals("星系群 PGC 1000", rows[0].label)
    }
}
