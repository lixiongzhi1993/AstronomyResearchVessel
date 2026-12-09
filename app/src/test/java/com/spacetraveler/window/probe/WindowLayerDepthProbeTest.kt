package com.spacetraveler.window.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 窗口 3D 面偏置探针的**回归锁**。
 *
 * 这些用例拦的是三类真实缺陷形态：
 * 1. 偏置被改回 0（面与窗面共面 → 紫白 / 黑白栅格，转头时移动）；
 * 2. 偏置只改到"新建的面"、已挂着的面没跟着动（A/B 里画面不变，误判成"不是共面问题"）；
 * 3. 窗口重挂时同一个面被登记两次（读数里显示"叠了两层"，诱导去查并不存在的重复 attach）。
 *
 * 探针本身不碰平台类型，所以这些判断全部能在 JVM 上跑。
 */
class WindowLayerDepthProbeTest {

    /** 制造一个可记录"被应用了多少"的假面。 */
    private class FakeLayer(val name: String) {
        /** 最近一次被应用的偏置（米）；未应用过为 `null`。 */
        var appliedBiasM: Float? = null

        /** 探针读数的固定尺寸（米 / 像素）。 */
        var facts = WindowLayerDepthProbe.Facts(name, "网页", 1.6f, 0.9f, 1280, 800)

        /** 注册到探针，返回登记用的 key。 */
        fun register(key: String = name, kind: String = "网页"): String {
            WindowLayerDepthProbe.register(
                key = key,
                kind = kind,
                facts = { facts.copy(kind = kind) },
                applyBias = { meters -> appliedBiasM = meters },
            )
            return key
        }
    }

    @Test
    fun `默认偏置不为 0——共面会出栅格`() {
        WindowLayerDepthProbe.reset()
        assertEquals(WindowLayerDepthProbe.DEFAULT_BIAS_M, WindowLayerDepthProbe.biasM, 0.000001f)
        assertTrue(WindowLayerDepthProbe.biasM > 0f)
    }

    @Test
    fun `注册时立刻应用当前偏置`() {
        WindowLayerDepthProbe.reset()
        val layer = FakeLayer("BrowserPage_main")
        layer.register()
        assertEquals(WindowLayerDepthProbe.DEFAULT_BIAS_M, layer.appliedBiasM!!, 0.000001f)
    }

    @Test
    fun `改偏置会应用到所有已注册的面`() {
        WindowLayerDepthProbe.reset()
        val web = FakeLayer("BrowserPage_main")
        val video = FakeLayer("MediaPreviewPanel")
        web.register(kind = "网页")
        video.register(kind = "视频")
        WindowLayerDepthProbe.setBiasM(0.012f)
        assertEquals(0.012f, web.appliedBiasM!!, 0.000001f)
        assertEquals(0.012f, video.appliedBiasM!!, 0.000001f)
        assertEquals(0.012f, WindowLayerDepthProbe.biasM, 0.000001f)
    }

    @Test
    fun `偏置被夹进 0 到上限之间`() {
        WindowLayerDepthProbe.reset()
        WindowLayerDepthProbe.setBiasM(1f)
        assertEquals(WindowLayerDepthProbe.MAX_BIAS_M, WindowLayerDepthProbe.biasM, 0.000001f)
        WindowLayerDepthProbe.setBiasM(-1f)
        assertEquals(0f, WindowLayerDepthProbe.biasM, 0.000001f)
    }

    @Test
    fun `z0 是复现模式`() {
        WindowLayerDepthProbe.reset()
        val layer = FakeLayer("BrowserPage_main")
        layer.register()
        WindowLayerDepthProbe.command("z0")
        assertEquals(0f, WindowLayerDepthProbe.biasM, 0.000001f)
        assertEquals(0f, layer.appliedBiasM!!, 0.000001f)
    }

    @Test
    fun `z10 回来时是 10 毫米`() {
        WindowLayerDepthProbe.reset()
        WindowLayerDepthProbe.command("z0")
        WindowLayerDepthProbe.command("z10")
        assertEquals(0.01f, WindowLayerDepthProbe.biasM, 0.000001f)
    }

    @Test
    fun `偏置为 0 时判据说共面`() {
        assertTrue(WindowLayerDepthProbe.verdict(0f).contains("共面"))
        assertTrue(WindowLayerDepthProbe.verdict(0f).contains("栅格"))
        assertTrue(WindowLayerDepthProbe.verdict(0.01f).contains("已推开"))
    }

    @Test
    fun `同一个面重挂不增加层数`() {
        WindowLayerDepthProbe.reset()
        val layer = FakeLayer("BrowserPage_main")
        layer.register()
        layer.register()
        assertTrue(WindowLayerDepthProbe.describe().contains("层数=1"))
    }

    @Test
    fun `同类面出现多个时读数报警`() {
        WindowLayerDepthProbe.reset()
        FakeLayer("BrowserPage_main").register(key = "a", kind = "网页")
        FakeLayer("BrowserPage_other").register(key = "b", kind = "网页")
        val readout = WindowLayerDepthProbe.describe()
        assertTrue(readout.contains("层数=2"))
        assertTrue(readout.contains("同类面出现多个"))
    }

    @Test
    fun `注销后层数减少且读数可读`() {
        WindowLayerDepthProbe.reset()
        val layer = FakeLayer("MediaPreviewPanel")
        layer.register(kind = "视频")
        WindowLayerDepthProbe.unregister("MediaPreviewPanel")
        val readout = WindowLayerDepthProbe.describe()
        assertTrue(readout.contains("没有注册任何 3D 面"))
    }

    @Test
    fun `尺寸为 0 时读数报警`() {
        WindowLayerDepthProbe.reset()
        val layer = FakeLayer("BrowserPage_main")
        layer.facts = WindowLayerDepthProbe.Facts("BrowserPage_main", "网页", 0f, 0f, 0, 0)
        layer.register()
        assertTrue(WindowLayerDepthProbe.describe().contains("尺寸为 0"))
    }

    @Test
    fun `不认识的参数以失败开头`() {
        WindowLayerDepthProbe.reset()
        assertTrue(WindowLayerDepthProbe.command("abc").startsWith("失败："))
    }

    @Test
    fun `空参数是读状态`() {
        WindowLayerDepthProbe.reset()
        FakeLayer("BrowserPage_main").register()
        assertTrue(WindowLayerDepthProbe.command(null).contains("window probe："))
        assertTrue(WindowLayerDepthProbe.command("status").contains("window probe："))
    }
}
