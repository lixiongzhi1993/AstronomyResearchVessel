package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 书签 / 最近访问列表的规则锁（缺口 #20）。
 *
 * 这里只测纯数据：去重、最近优先、容量上限、存档编解码的"全有或全无"。
 * Android 偏好 IO 在 `StarMapNavStore`，JVM 测不到，也不该测。
 */
class StarMapTargetListTest {

    private val cluster = "chart:group/1000"
    private val galaxy = "chart:group/1000/g0"
    private val system = "chart:group/1000/g0/s3"

    /** 新条目插最前，旧条目顺序不变。 */
    @Test
    fun `新增插到最前`() {
        val list = StarMapTargetList.empty(3).add(cluster).add(galaxy)
        assertEquals(listOf(galaxy, cluster), list.ids)
    }

    /** 重复收藏 = 移到最前，不产生第二条。 */
    @Test
    fun `重复新增只移到最前`() {
        val list = StarMapTargetList.empty(3).add(cluster).add(galaxy).add(cluster)
        assertEquals(listOf(cluster, galaxy), list.ids)
        assertEquals(2, list.size)
    }

    /** 已在最前时不产生新对象（Compose 靠引用/相等跳过重组）。 */
    @Test
    fun `已在最前时不改变实例`() {
        val list = StarMapTargetList.empty(3).add(cluster)
        assertTrue(list === list.add(cluster))
    }

    /** 超容量丢末尾，且容量永远是满的。 */
    @Test
    fun `超容量丢末尾`() {
        var list = StarMapTargetList.empty(2)
        list = list.add(cluster).add(galaxy).add(system)
        assertEquals(listOf(system, galaxy), list.ids)
    }

    /** 非法 id 不写进去（否则下次启动解析失败，玩家看到"书签自己没了"）。 */
    @Test
    fun `非法 id 被忽略且不抛异常`() {
        val list = StarMapTargetList.empty(3)
        for (bad in listOf("", "chart:group/abc", "chart:group/1000/g1", "cluster:Abell 1656")) {
            assertTrue("非法 id \"$bad\" 必须被忽略", list.add(bad) === list)
        }
    }

    /** 移除与清空。 */
    @Test
    fun `移除与清空`() {
        val list = StarMapTargetList.empty(3).add(cluster).add(galaxy)
        assertEquals(listOf(cluster), list.remove(galaxy).ids)
        // 移除不存在的 id 不该清空列表（也不产生新实例）
        assertTrue(list.remove("chart:group/9") === list)
        assertTrue(list.clear().isEmpty)
        assertEquals(3, list.clear().capacity)
    }

    /** 编解码往返：顺序、容量都不变。 */
    @Test
    fun `编解码往返保持顺序`() {
        val list = StarMapTargetList.empty(4).add(cluster).add(galaxy).add(system)
        val decoded = StarMapTargetList.decode(list.encode(), 4)!!
        assertEquals(list, decoded)
    }

    /** 空列表也能往返：必须存成"合法的空"，不能变成"没有存档"。 */
    @Test
    fun `空列表往返`() {
        val empty = StarMapTargetList.empty(4)
        assertEquals(empty, StarMapTargetList.decode(empty.encode(), 4))
    }

    /** 版本不符 / 行数不符 / 超容量：整份作废，不部分接受。 */
    @Test
    fun `存档不可信时整份作废`() {
        assertNull(StarMapTargetList.decode(null, 4))
        assertNull(StarMapTargetList.decode("", 4))
        assertNull(StarMapTargetList.decode("v=2\nids=chart:group/1", 4))
        assertNull(StarMapTargetList.decode("v=1", 4))
        assertNull(StarMapTargetList.decode("v=1\nids=chart:group/1\n多余一行", 4))
        assertNull(StarMapTargetList.decode("v=1\nids=$cluster|$galaxy|$system", 2))
    }

    /** 存档里任一条 id 非法 / 重复 ⇒ 整份作废（顺序与条目都不许半信半疑）。 */
    @Test
    fun `非法或重复 id 使整份存档作废`() {
        assertNull(StarMapTargetList.decode("v=1\nids=chart:group/1|chart:group/x", 4))
        assertNull(StarMapTargetList.decode("v=1\nids=chart:group/1|chart:group/1", 4))
        assertNull(StarMapTargetList.decode("v=1\nids=chart:group/1/g1", 4))
    }

    /** 每次新增都要保持"无重复"这条构造不变量。 */
    @Test
    fun `构造时拒绝重复与超容量`() {
        assertTrue(
            runCatching { StarMapTargetList(listOf(cluster, cluster), 4) }.isFailure,
        )
        assertTrue(
            runCatching { StarMapTargetList(listOf(cluster, galaxy), 1) }.isFailure,
        )
        assertTrue(runCatching { StarMapTargetList(emptyList(), 0) }.isFailure)
    }

    /** 容量语义：书签比历史长（历史只用来回看最近去过哪）。 */
    @Test
    fun `默认容量书签大于历史`() {
        assertTrue(StarMapTargetList.BOOKMARK_CAPACITY > StarMapTargetList.HISTORY_CAPACITY)
        assertTrue(StarMapTargetList.empty(StarMapTargetList.HISTORY_CAPACITY).isEmpty)
    }
}
