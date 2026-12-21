package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 航线草稿的回归锁（缺口 #4）：编辑顺序、越界移除、存盘往返、坏存档整份拒绝。
 *
 * 这些都是导航页按钮会撞到的情形："加了两颗天体""移除中间那一行""重启后读回来"，
 * 不是理论上的边角。
 */
class RouteDraftTest {

    private fun earth() = RouteTarget("地球", 31.2304, 121.4737, RouteAction.LAND)

    private fun ceres() = RouteTarget("谷神星", 0.0, 0.0, RouteAction.LAND)

    @Test
    fun `追加保持顺序且允许同一颗天体出现两次`() {
        val draft = RouteDraft.EMPTY.append(earth()).append(ceres()).append(earth())

        assertEquals(3, draft.waypointCount)
        // 地球 → 谷神星 → 地球 是合法航线（M1 验收跑过反向段），不许按天体去重
        assertEquals(listOf("地球", "谷神星", "地球"), draft.waypoints.map { it.bodyLabel })
        assertEquals("地球", draft.waypointAt(2)?.bodyLabel)
        assertNull(draft.waypointAt(3))
    }

    @Test
    fun `移除中间一行只删那一行`() {
        val draft = RouteDraft.EMPTY.append(earth()).append(ceres()).append(earth())

        val removed = draft.without(1)

        assertEquals(listOf("地球", "地球"), removed.waypoints.map { it.bodyLabel })
        // 原草稿不可变：界面误用旧实例时不能悄悄少一站
        assertEquals(3, draft.waypointCount)
    }

    @Test
    fun `移除越界下标原样返回同一实例`() {
        val draft = RouteDraft.EMPTY.append(earth())

        assertSame(draft, draft.without(-1))
        assertSame(draft, draft.without(1))
    }

    @Test
    fun `清空后是空草稿但航点对象还可重新加入`() {
        val draft = RouteDraft.EMPTY.append(earth()).cleared()

        assertTrue(draft.isEmpty)
        assertEquals(0, draft.waypointCount)
        assertEquals(1, draft.append(ceres()).waypointCount)
    }

    @Test
    fun `编成文本再解析得到同一条草稿`() {
        val draft = RouteDraft.EMPTY.append(earth()).append(ceres())

        val decoded = RouteDraft.decode(draft.encode())

        assertEquals(draft, decoded)
        assertEquals(draft.plan(), decoded?.plan())
    }

    @Test
    fun `存盘文本有一行不合法就整份当没有`() {
        val text = "# SpaceTraveler 航线 v1\nLAND|地球|95.0|0.0\n"

        assertNull(RouteDraft.decode(text))
    }

    @Test
    fun `空文本解析成空草稿而不是失败`() {
        val decoded = RouteDraft.decode("# SpaceTraveler 航线 v1\n")

        assertEquals(RouteDraft.EMPTY, decoded)
    }
}
