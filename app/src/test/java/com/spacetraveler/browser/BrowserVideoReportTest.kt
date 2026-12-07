package com.spacetraveler.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 扩展上报的锁：**消息怎么解析、什么时候该丢掉**。
 *
 * 背景：视频探测走"内容脚本 → 后台脚本 → 原生消息"这条链，字段类型在链上会变
 * （JS 数字到了宿主是 `Double`，缺字段是 `null`）。解析太严会一条都收不到，
 * 太松会把"上一页的按钮"画到新页面上。这里把两侧边界都钉住。
 */
class BrowserVideoReportTest {

    /** 典型一条完整消息：地址、尺寸、时长、位置都能落进 `WebVideoOffer`。 */
    @Test
    fun `完整消息解析成可接管的视频`() {
        val report =
            BrowserVideoReport.fromWire(
                mapOf(
                    "spoVideo" to 1,
                    "pageUrl" to "https://example.com/watch",
                    "mediaActive" to true,
                    "item" to
                        mapOf(
                            "src" to "https://cdn.example.com/v.mp4",
                            "width" to 1920,
                            "height" to 1080,
                            "duration" to 12.5,
                            "left" to 0.1,
                            "top" to 0.2,
                            "frameWidth" to 0.8,
                            "frameHeight" to 0.45,
                            "playing" to true,
                        ),
                ),
            )
        assertNotNull(report)
        assertEquals("https://example.com/watch", report!!.pageUrl)
        assertTrue(report.mediaActive)
        val offer = report.toOffer()
        assertNotNull(offer)
        assertEquals("https://cdn.example.com/v.mp4", offer!!.sourceUrl)
        assertEquals(1920, offer.widthPx)
        assertEquals(1080, offer.heightPx)
        assertEquals(12500L, offer.durationMs)
        assertEquals(0.1f, offer.frame!!.left, 0.0001f)
        assertEquals(0.45f, offer.frame!!.height, 0.0001f)
        assertTrue("完整消息必须能接管", offer.canTakeOver)
    }

    /** 缺 `item`（页面上没视频）解析成功但 `toOffer()` 为空：上层据此撤掉浮层。 */
    @Test
    fun `没有视频时解析成功但不给视频`() {
        val report =
            BrowserVideoReport.fromWire(
                mapOf("spoVideo" to 1, "pageUrl" to "https://example.com/", "mediaActive" to false, "item" to null),
            )
        assertNotNull(report)
        assertNull(report!!.toOffer())
        assertFalse(report.mediaActive)
    }

    /** 版本不对 / 不是本扩展的消息：一律 `null`（别把别处的消息当视频）。 */
    @Test
    fun `版本不认得不解析`() {
        assertNull(BrowserVideoReport.fromWire(mapOf("spoVideo" to 2, "item" to null)))
        assertNull(BrowserVideoReport.fromWire(mapOf("hello" to "world")))
        assertNull(BrowserVideoReport.fromWire(emptyMap()))
    }

    /** 字段缺失 / 类型不对不抛异常：缺的用默认值，坏的那一项当没有。 */
    @Test
    fun `字段缺失与错类型都能容忍`() {
        val report =
            BrowserVideoReport.fromWire(
                mapOf(
                    "spoVideo" to 1,
                    "mediaActive" to "yes",
                    "item" to mapOf("src" to "   ", "width" to "1280", "duration" to "NaN"),
                ),
            )
        assertNotNull(report)
        assertFalse("非布尔的 mediaActive 按 false", report!!.mediaActive)
        val offer = report.toOffer()
        assertNotNull(offer)
        assertNull("空白地址按没给", offer!!.sourceUrl)
        assertEquals("数字字符串也要读得出来", 1280, offer.widthPx)
        assertEquals("NaN 时长按未知", 0L, offer.durationMs)
        assertNull("没有 rect 就不给位置", offer.frame)
    }

    /** 位置比例超出 0..1 也保留原值（使用方 clamp），不在解析层截断。 */
    @Test
    fun `位置比例不截断`() {
        val item =
            BrowserVideoItem.fromWire(
                mapOf("left" to -0.2, "top" to 1.4, "frameWidth" to 0.5, "frameHeight" to 0.5),
            )
        assertEquals(-0.2f, item.frame!!.left, 0.0001f)
        assertEquals(1.4f, item.frame!!.top, 0.0001f)
    }

    /** 同一 origin 的页面都算当前页；跨 origin 的上报必须丢掉。 */
    @Test
    fun `跨 origin 的上报不算当前页`() {
        val report =
            BrowserVideoReport(
                pageUrl = "https://a.example.com/watch?ep=3",
                mediaActive = false,
                item = null,
            )
        assertTrue("同源换路径仍属当前页", report.matchesPage("https://a.example.com/other"))
        assertFalse("换站点必须丢", report.matchesPage("https://b.example.com/other"))
        assertFalse("换协议也算换源", report.matchesPage("http://a.example.com/other"))
    }

    /** 没有地址信息的一侧不设限：避免"不知道当前页"时把一切报告都丢掉。 */
    @Test
    fun `缺地址时不卡页面`() {
        val noPage = BrowserVideoReport(pageUrl = null, mediaActive = false, item = null)
        assertTrue(noPage.matchesPage("https://a.example.com/"))
        val report = BrowserVideoReport(pageUrl = "https://a.example.com/", mediaActive = false, item = null)
        assertTrue(report.matchesPage(null))
    }

    /** 浮层上显示的名字：去掉查询串，取最后一段；只剩域名时显示域名，空地址退回"网页视频"。 */
    @Test
    fun `显示名取地址最后一段`() {
        assertEquals(
            "clip.mp4",
            WebVideoOffer("https://cdn.example.com/v/clip.mp4?sign=abc&exp=1").displayName,
        )
        // 只有站点根路径时没有文件名，退回域名比"网页视频"更有信息量。
        assertEquals("cdn.example.com", WebVideoOffer("https://cdn.example.com/").displayName)
        assertEquals("网页视频", WebVideoOffer(null).displayName)
        assertEquals("网页视频", WebVideoOffer("   ").displayName)
    }

    /** 太小的框不贴按钮（缩略图 / 1 px 广告），正常的框要贴。 */
    @Test
    fun `小框不贴按钮`() {
        assertFalse(WebVideoFrame(left = 0f, top = 0f, width = 0.05f, height = 0.05f).isUsable)
        assertTrue(WebVideoFrame(left = 0f, top = 0f, width = 0.8f, height = 0.5f).isUsable)
    }
}
