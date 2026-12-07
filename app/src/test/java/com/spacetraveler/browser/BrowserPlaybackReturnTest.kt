package com.spacetraveler.browser

import com.spacetraveler.media.MediaProjection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「返回浏览」必须回到**点视频的那一页**。
 *
 * 早先的实现无条件 `mode = WEB`：从「流媒体播放」页点一部本机片子，播放器里按返回，
 * 落回的是浏览器首页 —— 用户刚看的那一页（本机视频 / 网络磁盘列表）不见了，
 * 得重新点标签、重新授权读取、重新等目录。这不是崩溃级缺陷，但每次播放都要多走三步。
 *
 * 两条路径各自锁住：
 * - 本机 / 网络磁盘视频 → 回 `HUB`；
 * - 网页里的 `<video>` 接管 → 回 `WEB`（网页引擎一直没销毁，回来还是那一页）。
 */
class BrowserPlaybackReturnTest {

    /** 本机视频：从「流媒体播放」页进播放器，返回时必须回到那一页。 */
    @Test
    fun `本机视频返回流媒体页`() {
        val state = BrowserSessionState()
        state.openHub()
        state.requestPlayback(
            url = "content://media/external/video/media/350",
            projection = MediaProjection.PANORAMA_180_SBS,
            title = "sample_180_sbs.mp4",
        )
        assertEquals(BrowserMode.PLAYER, state.snapshot.mode)

        state.leavePlayer()

        assertEquals(BrowserMode.HUB, state.snapshot.mode)
        assertNull(state.snapshot.playback)
    }

    /** 网页视频：接管后返回，应回到网页形态（地址不变）。 */
    @Test
    fun `网页视频返回网页`() {
        val state = BrowserSessionState()
        state.openHub()
        val offer = WebVideoOffer(sourceUrl = "https://example.com/pano_test.mp4")
        val request = state.requestPlayback(offer, MediaProjection.PANORAMA_360)
        assertEquals(BrowserMode.PLAYER, state.snapshot.mode)
        assertEquals("pano_test.mp4", request?.title)

        state.leavePlayer()

        assertEquals(BrowserMode.WEB, state.snapshot.mode)
    }
}
