package com.spacetraveler.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 投影形态的锁：命名口径、循环顺序、打包方式、窗口预览映射与面板宽高比。
 *
 * 这几条是界面按钮与渲染载体（`MediaScreenRig` / `MediaImmersiveRig`）共同依赖的纯函数；
 * 一旦有人"顺手"改了枚举顺序，按钮会跳到别的形态、网格会换成错误的那一种，
 * 而画面上只是一块比例不对的面板 —— 不锁就只能靠肉眼发现。
 */
class MediaProjectionTest {

    /** 按钮循环顺序固定：平面单目 → 左右 → 上下 → 180° → 180° 3D → 360° → 回到平面单目。 */
    @Test
    fun `切换顺序固定且能回到起点`() {
        val order = ArrayList<MediaProjection>()
        var current = MediaProjection.FLAT_MONO
        repeat(MediaProjection.entries.size) {
            order += current
            current = current.next()
        }
        assertEquals(
            listOf("平面", "平面左右", "平面上下", "半球 180", "半球 180 3D", "全球 360"),
            order.map { it.logName },
        )
        assertEquals(MediaProjection.FLAT_MONO, current)
    }

    /** 只有 180° / 360° 三种算沉浸（决定画面进 Stage 还是留在窗口）。 */
    @Test
    fun `沉浸投影有三种`() {
        assertTrue(MediaProjection.PANORAMA_180.isPanoramic)
        assertTrue(MediaProjection.PANORAMA_180_SBS.isPanoramic)
        assertTrue(MediaProjection.PANORAMA_360.isPanoramic)
        assertFalse(MediaProjection.FLAT_MONO.isPanoramic)
        assertFalse(MediaProjection.FLAT_SBS.isPanoramic)
        assertFalse(MediaProjection.FLAT_TB.isPanoramic)
    }

    /** 两眼打包：平面左右 / 上下 + 180° 立体（决定显示模式要不要按眼别取半幅）。 */
    @Test
    fun `两眼打包的投影`() {
        assertTrue(MediaProjection.FLAT_SBS.isStereoscopicPacked)
        assertTrue(MediaProjection.FLAT_TB.isStereoscopicPacked)
        assertTrue(MediaProjection.PANORAMA_180_SBS.isStereoscopicPacked)
        assertFalse(MediaProjection.FLAT_MONO.isStereoscopicPacked)
        // 单眼全景片源是**单眼等距柱状**：标成立体打包会让每只眼各取半张纹理，
        // 整幅 360 被切成两段、朝向全错。
        assertFalse(MediaProjection.PANORAMA_180.isStereoscopicPacked)
        assertFalse(MediaProjection.PANORAMA_360.isStereoscopicPacked)
    }

    /** 打包方式按投影映射；单眼全景必须整幅。 */
    @Test
    fun `打包方式按投影映射`() {
        assertEquals(MediaStereoPacking.MONO, MediaProjection.FLAT_MONO.stereoPacking())
        assertEquals(MediaStereoPacking.SIDE_BY_SIDE, MediaProjection.FLAT_SBS.stereoPacking())
        assertEquals(MediaStereoPacking.TOP_AND_DOWN, MediaProjection.FLAT_TB.stereoPacking())
        assertEquals(MediaStereoPacking.MONO, MediaProjection.PANORAMA_180.stereoPacking())
        assertEquals(
            MediaStereoPacking.SIDE_BY_SIDE,
            MediaProjection.PANORAMA_180_SBS.stereoPacking(),
        )
        assertEquals(MediaStereoPacking.MONO, MediaProjection.PANORAMA_360.stereoPacking())
    }

    /**
     * 180° 与 360° 的**经度跨度**必须分开：180° 片源整幅只覆盖 [-90°, +90°]，
     * 按 360° 去铺会把画面横向压扁一半（人变瘦、地平线错位）。
     */
    @Test
    fun `全景半经度跨度分开`() {
        assertEquals(90f, MediaProjection.PANORAMA_180.halfLongitudeDegrees, 1e-6f)
        assertEquals(90f, MediaProjection.PANORAMA_180_SBS.halfLongitudeDegrees, 1e-6f)
        assertEquals(180f, MediaProjection.PANORAMA_360.halfLongitudeDegrees, 1e-6f)
        assertEquals(0f, MediaProjection.FLAT_SBS.halfLongitudeDegrees, 1e-6f)
    }

    /**
     * 窗口里只能画**平面预览**：球在矩形窗口里会被裁成一块切片（用户 2026-12-06 反馈）。
     */
    @Test
    fun `窗口预览永远映射到平面投影`() {
        assertFalse(MediaProjection.PANORAMA_180.windowCarrier().isPanoramic)
        assertFalse(MediaProjection.PANORAMA_360.windowCarrier().isPanoramic)
        assertFalse(MediaProjection.PANORAMA_180_SBS.windowCarrier().isPanoramic)
        assertEquals(MediaProjection.FLAT_MONO, MediaProjection.PANORAMA_360.windowCarrier())
        // 180° 立体的预览要保留"左右各一半"，否则每只眼会看到两只眼拼在一起的画面。
        assertEquals(MediaProjection.FLAT_SBS, MediaProjection.PANORAMA_180_SBS.windowCarrier())
        assertEquals(MediaProjection.FLAT_SBS, MediaProjection.FLAT_SBS.windowCarrier())
    }

    /** 面板宽高比按**整幅帧**：SBS 把左右两半一起铺在面板上，每只眼取自己那一半。 */
    @Test
    fun `面板宽高比按整幅帧`() {
        val frameAspect = 16f / 9f
        assertEquals(frameAspect, MediaProjection.FLAT_MONO.panelAspect(frameAspect), 1e-6f)
        val sbsFrameAspect = 1280f / 360f
        assertEquals(sbsFrameAspect, MediaProjection.FLAT_SBS.panelAspect(sbsFrameAspect), 1e-6f)
        // 全景在窗口里只是预览：面板比例同样按片源（1:1 的 180° 片 → 方面板）。
        assertEquals(1f, MediaProjection.PANORAMA_180.panelAspect(1f), 1e-6f)
        // 帧尺寸还没到时退回 16:9，不因为 0 或负值把面板算成 0 高
        assertEquals(DEFAULT_FRAME_ASPECT, MediaProjection.FLAT_MONO.panelAspect(0f), 1e-6f)
    }

    /** 每个投影都有配套的内置片源，且**不共用**（拿 2D 片当 3D 片会误判"没有立体感"）。 */
    @Test
    fun `每种投影都有配套片源且互不共用`() {
        val mapped = MediaProjection.entries.map { MediaSource.forProjection(it) }
        assertEquals(MediaProjection.entries.size, mapped.toSet().size)
        assertTrue(MediaSource.SAMPLE_180_SBS in mapped)
        assertTrue(MediaSource.SAMPLE_360 in mapped)
    }
}
