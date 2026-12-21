package com.spacetraveler.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地址栏解析的锁：网址 / 主机名 / 搜索 / 内置页 / 空白。
 *
 * 这几条判据决定了"用户敲一行字之后到底打不打得开"，是排查"页面打不开"时的第一分叉点，
 * 所以逐条钉死。
 */
class BrowserAddressTest {

    /** 空白输入不导航（null = 保持当前页）。 */
    @Test
    fun `空白输入不导航`() {
        assertNull(resolveBrowserAddress(""))
        assertNull(resolveBrowserAddress("   \t\n "))
    }

    /** 带协议的网址原样使用（大小写不敏感）。 */
    @Test
    fun `带协议原样使用`() {
        assertEquals("https://example.com/a?b=1", resolveBrowserAddress("https://example.com/a?b=1")?.url)
        assertEquals("http://example.com", resolveBrowserAddress("HTTP://example.com")?.url)
        assertEquals("file:///sdcard/x.html", resolveBrowserAddress("file:///sdcard/x.html")?.url)
        assertFalse(resolveBrowserAddress("https://example.com")!!.isSearch)
    }

    /** 裸域名补 https，并回显补全后的 URL。 */
    @Test
    fun `裸域名补协议`() {
        val result = resolveBrowserAddress("example.com")
        assertEquals("https://example.com", result?.url)
        assertFalse(result!!.isSearch)

        val withPort = resolveBrowserAddress("localhost:8080/x")
        assertEquals("https://localhost:8080/x", withPort?.url)
        assertFalse(withPort!!.isSearch)
    }

    /** 自然语言走搜索：URL 里带编码后的词，标签保留原话。 */
    @Test
    fun `自然语言走搜索`() {
        val result = resolveBrowserAddress("vr 视频 怎么拍")
        assertTrue(result!!.isSearch)
        assertTrue(result.url.startsWith("https://www.bing.com/search?q="))
        // 空格编码成 %20（不是 +），中文按 UTF-8 百分号编码
        assertTrue(result.url.contains("%20"))
        assertFalse(result.url.contains(" "))
        assertEquals("vr 视频 怎么拍", result.label)
    }

    /** 内置页面简写展开成 file:///android_asset/。 */
    @Test
    fun `内置页简写展开`() {
        val result = resolveBrowserAddress("android_asset/browser/home.html")
        assertEquals("file:///android_asset/browser/home.html", result?.url)
        assertFalse(result!!.isSearch)
        // 多写一个斜杠也认
        assertEquals(
            "file:///android_asset/x.html",
            resolveBrowserAddress("android_asset//x.html")?.url,
        )
    }

    /** 首段带点但后续有路径时，仍按主机名处理。 */
    @Test
    fun `主机名带路径`() {
        assertEquals("https://example.com/a/b", resolveBrowserAddress("example.com/a/b")?.url)
    }

    /** 句子里带点但含空格，不许被当成网址。 */
    @Test
    fun `含空格不判为网址`() {
        assertTrue(resolveBrowserAddress("看看 example.com 这个站")!!.isSearch)
    }
}
