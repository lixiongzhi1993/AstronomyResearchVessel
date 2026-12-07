package com.spacetraveler.browser

import com.spacetraveler.media.MediaProjection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 网页视频接管的锁：**什么地址能接管、什么不能、默认选哪个投影**。
 *
 * 背景：网页的像素归引擎所有，3D / 180° / 全景必须由我们的播放器重播一遍才能投影。
 * 所以"能不能拿到可播地址"决定了按钮出不出、点了有没有用 —— 这条边界写错，
 * 用户看到的就是"点了没反应"。
 */
class WebVideoOfferTest {

    /** http / https / file / content 都能接管。 */
    @Test
    fun `常见协议可接管`() {
        listOf(
            "https://cdn.example.com/a.mp4",
            "http://cdn.example.com/a.m3u8",
            "file:///sdcard/Movies/a.mp4",
            "content://media/external/video/1",
        ).forEach { url ->
            val offer = WebVideoOffer(sourceUrl = url)
            assertEquals("$url 应可接管", WebVideoTakeover.SUPPORTED, offer.takeover)
            assertTrue("$url 应可接管", offer.canTakeOver)
            assertNull("$url 不应有阻止原因", offer.blockReason)
        }
    }

    /** blob: 不能接管，并给出原因。 */
    @Test
    fun `blob 源不可接管且有原因`() {
        val offer = WebVideoOffer(sourceUrl = "blob:https://site/9f2c-11")
        assertEquals(WebVideoTakeover.BLOB_SOURCE, offer.takeover)
        assertFalse(offer.canTakeOver)
        assertNotNull(offer.blockReason)
        // 原因里必须点明"可在页面里正常观看"，否则用户会以为整个页面废了
        assertTrue(offer.blockReason!!.contains("页面"))
    }

    /** data: 与未知协议分别有独立原因（不合并成一句"失败"）。 */
    @Test
    fun `内联与未知协议分别归类`() {
        assertEquals(
            WebVideoTakeover.INLINE_DATA,
            WebVideoOffer(sourceUrl = "data:video/mp4;base64,AAAA").takeover,
        )
        assertEquals(
            WebVideoTakeover.UNKNOWN_SCHEME,
            WebVideoOffer(sourceUrl = "rtsp://cam/stream").takeover,
        )
    }

    /** 没有源地址（画布合成 / 没给）不能接管。 */
    @Test
    fun `没有源地址不可接管`() {
        assertEquals(WebVideoTakeover.NO_SOURCE, WebVideoOffer(sourceUrl = null).takeover)
        assertEquals(WebVideoTakeover.NO_SOURCE, WebVideoOffer(sourceUrl = "   ").takeover)
    }

    /** 纯音频不给投影入口（哪怕地址可播）。 */
    @Test
    fun `纯音频不给投影入口`() {
        val offer = WebVideoOffer(sourceUrl = "https://a.com/x.mp3", hasVideoTrack = false)
        assertEquals(WebVideoTakeover.SUPPORTED, offer.takeover)
        assertFalse(offer.canTakeOver)
    }

    /** 尺寸未知时宽高比退回 16:9，不出现 0 或除零。 */
    @Test
    fun `尺寸未知退回十六比九`() {
        assertEquals(16f / 9f, WebVideoOffer(sourceUrl = "https://a.com/a.mp4").aspect, 0.0001f)
        assertEquals(2f, WebVideoOffer("https://a.com/a.mp4", 2048, 1024).aspect, 0.0001f)
    }

    /** 文件名线索决定默认投影（Wolvic 那套约定）。 */
    @Test
    fun `地址线索推断默认投影`() {
        assertEquals(
            MediaProjection.PANORAMA_360,
            WebVideoOffer("https://a.com/street_360.mp4").suggestedProjection,
        )
        assertEquals(
            MediaProjection.PANORAMA_180_SBS,
            WebVideoOffer("https://a.com/sample_180_sbs.mp4").suggestedProjection,
        )
        assertEquals(
            MediaProjection.PANORAMA_180,
            WebVideoOffer("https://a.com/sample_180_mono.mp4").suggestedProjection,
        )
        assertEquals(
            MediaProjection.FLAT_SBS,
            WebVideoOffer("https://a.com/flat_sbs.mp4").suggestedProjection,
        )
        assertEquals(
            MediaProjection.FLAT_TB,
            WebVideoOffer("https://a.com/over-under.mp4").suggestedProjection,
        )
        assertEquals(
            MediaProjection.FLAT_MONO,
            WebVideoOffer("https://a.com/plain.mp4").suggestedProjection,
        )
    }

    /** 360 优先于 180：`360` 里虽然没有 `180`，但 `vr180_360` 这类命名要取整球。 */
    @Test
    fun `三百六优先于一百八`() {
        assertEquals(
            MediaProjection.PANORAMA_360,
            WebVideoOffer("https://a.com/vr180_pack_360.mp4").suggestedProjection,
        )
    }
}
