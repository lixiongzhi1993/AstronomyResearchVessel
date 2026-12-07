package com.spacetraveler.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页标签行的锁：**「流媒体播放」永远在第 1 位，删不掉也换不掉**。
 *
 * 这是用户明确提出的硬约束（"此标签始终在第一位，不允许被替换"），
 * 所以每条破坏路径都要有一条能失败的用例。
 */
class BrowserHomeTilesTest {

    private fun web(id: String, label: String, url: String) =
        BrowserTile(id = id, label = label, target = BrowserTileTarget.Web(url))

    /** 空输入也必须有固定第 1 位。 */
    @Test
    fun `空列表也补上固定第一位`() {
        val tiles = BrowserHomeTiles.normalize(emptyList())
        assertEquals(1, tiles.size)
        assertEquals(BrowserHomeTiles.STREAMING_ID, tiles.first().id)
        assertEquals("流媒体播放", tiles.first().label)
        assertEquals(BrowserTileTarget.Streaming, tiles.first().target)
    }

    /** 用户标签原顺序跟在固定位后面。 */
    @Test
    fun `固定位在 user 标签之前`() {
        val tiles =
            BrowserHomeTiles.normalize(
                listOf(web("a", "A", "https://a.com"), web("b", "B", "https://b.com")),
            )
        assertEquals(listOf("streaming", "a", "b"), tiles.map { it.id })
    }

    /** 用户标签占用固定位 id 时被丢弃（不允许顶替）。 */
    @Test
    fun `占用固定位 id 的标签被丢弃`() {
        val impostor = web(BrowserHomeTiles.STREAMING_ID, "假的流媒体", "https://evil.com")
        val tiles = BrowserHomeTiles.normalize(listOf(impostor))
        assertEquals(1, tiles.size)
        assertEquals(BrowserTileTarget.Streaming, tiles.first().target)
    }

    /** 重复 id 只留第一次。 */
    @Test
    fun `重复 id 只留第一次`() {
        val tiles =
            BrowserHomeTiles.normalize(
                listOf(web("a", "第一次", "https://a.com"), web("a", "第二次", "https://a2.com")),
            )
        assertEquals(2, tiles.size)
        assertEquals("第一次", tiles[1].label)
    }

    /** 固定位删不掉。 */
    @Test
    fun `固定位删不掉`() {
        val tiles = BrowserHomeTiles.without(emptyList(), BrowserHomeTiles.STREAMING_ID)
        assertEquals(1, tiles.size)
        assertEquals(BrowserHomeTiles.STREAMING_ID, tiles.first().id)
    }

    /** 普通标签删得掉。 */
    @Test
    fun `普通标签可以删除`() {
        val base = listOf(web("a", "A", "https://a.com"), web("b", "B", "https://b.com"))
        val tiles = BrowserHomeTiles.without(base, "a")
        assertEquals(listOf("streaming", "b"), tiles.map { it.id })
    }

    /** 固定位换不掉（换成别的网址也不行）。 */
    @Test
    fun `固定位换不掉`() {
        val replacement = web(BrowserHomeTiles.STREAMING_ID, "换个站", "https://x.com")
        val tiles =
            BrowserHomeTiles.replacing(emptyList(), BrowserHomeTiles.STREAMING_ID, replacement)
        assertEquals(BrowserTileTarget.Streaming, tiles.first().target)
    }

    /** 追加：新标签进末尾，固定位仍在第 1。 */
    @Test
    fun `追加标签后固定位仍在第一`() {
        val tiles = BrowserHomeTiles.withAdded(emptyList(), web("a", "A", "https://a.com"))
        assertEquals(listOf("streaming", "a"), tiles.map { it.id })
        // 再加一次同 id 不重复
        val again = BrowserHomeTiles.withAdded(tiles, web("a", "又加", "https://a2.com"))
        assertEquals(2, again.size)
    }

    /** 各操作都不修改入参（不可变）。 */
    @Test
    fun `不修改入参`() {
        val input = listOf(web("a", "A", "https://a.com"))
        val snapshot = input.toList()
        BrowserHomeTiles.withAdded(input, web("b", "B", "https://b.com"))
        BrowserHomeTiles.without(input, "a")
        assertEquals(snapshot, input)
        assertFalse(BrowserHomeTiles.isFixed(input.first()))
        assertTrue(BrowserHomeTiles.isFixed(BrowserHomeTiles.STREAMING_TILE))
    }

    /** 历史栈：中间导航丢掉前进段。 */
    @Test
    fun `历史中间导航丢弃前进段`() {
        var history = BrowserHistory()
        history = history.push("https://a.com")
        history = history.push("https://b.com")
        history = history.push("https://c.com")
        assertEquals("https://c.com", history.current)

        history = history.back().back()
        assertEquals("https://a.com", history.current)
        assertTrue(history.canGoForward)

        history = history.push("https://d.com")
        assertEquals("https://d.com", history.current)
        assertFalse(history.canGoForward)
        assertEquals(listOf("https://a.com", "https://d.com"), history.entries)
    }

    /** 历史栈：重复导航同一页不产生空后退。 */
    @Test
    fun `历史重复导航不新增`() {
        val history = BrowserHistory().push("https://a.com").push("https://a.com")
        assertEquals(1, history.entries.size)
        assertFalse(history.canGoBack)
    }

    /** 空历史的能力位都是 false，且 current 为 null。 */
    @Test
    fun `空历史能力位`() {
        val history = BrowserHistory()
        assertNull(history.current)
        assertFalse(history.canGoBack)
        assertFalse(history.canGoForward)
        assertEquals(history, history.back())
        assertEquals(history, history.forward())
    }

    /** 超上限时丢最旧。 */
    @Test
    fun `历史上限丢最旧`() {
        var history = BrowserHistory()
        repeat(80) { index -> history = history.push("https://p$index.com") }
        assertEquals(64, history.entries.size)
        assertEquals("https://p79.com", history.current)
        assertEquals("https://p16.com", history.entries.first())
    }
}
