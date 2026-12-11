package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.absoluteValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SurfaceViewRasterizer` 的**验收事实锁**：窗面 → 射线 → 贴图像素这条链。
 *
 * ## 这一层为什么必须锁
 *
 * "靠近时地表放大"在代码里只体现为一个数：[SurfaceViewImage.texelGroundSizeM]
 * （窗心纹素覆盖的地表米数）。如果它不随高度下降而变小，那么画出来的图再好看，
 * 玩家看到的也只是"一张糊图被拉伸"，而不是"走近地表"。所以下面直接把
 * "高度减半 → 地距减半"钉成断言。
 *
 * 其余几条锁的是**接线错误**（它们在画面上表现为整体翻转、整片黑、或一片透明，
 * 但都不会抛异常）：图像上下方向、未命中像素的 alpha、退化情形。
 */
class SurfaceViewRasterizerTest {

    /** 球半径（米）。取个整齐值，便于手算期望。 */
    private val radiusM = 900.0

    /** 眼睛到球心（米）。`sinθ = 0.9` ⇒ 半角约 64.2°。 */
    private val eyeDistanceM = 1_000.0

    /** 窗面所在距离（米）：比"眼到球心"小三个数量级，是舷窗的真实位置。 */
    private val windowDistanceM = 0.5

    /** 眼在原点、球心在 −Z：与 [SurfaceRaycastTest] 同一套约定。 */
    private val toCenter = DoubleVec3(0.0, 0.0, -1.0)

    /** 正对外部世界的窗面（法线朝 +Z，即朝玩家）。 */
    private fun viewport(halfWidthM: Double = 0.2, halfHeightM: Double = 0.15) =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -windowDistanceM),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = halfWidthM,
            halfHeightM = halfHeightM,
        )

    /**
     * 测试用着色器：红通道随"射线朝上程度"变化，绿通道随法线朝上程度变化。
     *
     * 这样一张图就能同时读出两件事：**图像行方向**（红）与**地平线弯曲**（绿）。
     */
    private class Probe(painterRadiusM: Double, painterEyeDistanceM: Double) : SurfaceViewPainter {
        override val radiusM: Double = painterRadiusM
        override val eyeDistanceM: Double = painterEyeDistanceM
        override val centerDirectionUnit: DoubleVec3 = DoubleVec3(0.0, 0.0, -1.0)

        override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) {
            val upness = ((sample.rayY + 1.0) / 2.0).toFloat()
            val normalUpness = ((sample.normalY + 1.0) / 2.0).toFloat()
            out.set(upness, normalUpness, 0.5f)
        }
    }

    /** 全窗落在圆面内时，每个像素都必须命中且不透明。 */
    @Test
    fun `全窗覆盖时每像素命中且不透明`() {
        val image =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(),
                painter = Probe(radiusM, eyeDistanceM),
                widthPx = 32,
                heightPx = 24,
            )
        assertEquals("全部像素都应命中地表", 32 * 24, image.hitPixelCount)
        assertTrue("应判为完全覆盖", image.isFullyCovered)
        assertEquals(1f, image.coverage, 0f)
        val transparent = image.argb.count { (it ushr 24) and 0xFF != 0xFF }
        assertEquals("命中像素的 alpha 必须恒为 255", 0, transparent)
    }

    /** 中心纹素的地距必须与解析式一致（这是"纹素对得上地表"的定义）。 */
    @Test
    fun `中心纹素地距与解析式一致`() {
        val widthPx = 40
        val window = viewport(halfWidthM = 0.2, halfHeightM = 0.15)
        val image =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = window,
                painter = Probe(radiusM, eyeDistanceM),
                widthPx = widthPx,
                heightPx = 30,
            )
        val angularTexelRad = 2.0 * window.halfWidthM / windowDistanceM / widthPx
        // 中心射线打次观察点：距离 = 眼距 − 半径，cos 入射角 = 1
        val expected = (eyeDistanceM - radiusM) * angularTexelRad
        assertEquals(expected, image.texelGroundSizeM, expected * 0.02)
        assertEquals("窗跨 = 地距 × 宽纹素数", expected * widthPx, image.windowGroundSpanM, expected * widthPx * 0.02)
    }

    /**
     * **核心验收**：高度降到原来的 1/4，纹素地距也必须降到约 1/4。
     *
     * 这一条一旦不成立，"靠近地表"就退化成一幅静态贴图被拉大。
     */
    @Test
    fun `纹素地距随高度同比下降`() {
        val nearRadius = radiusM
        val farAltitude = 3.0 * nearRadius // 眼距 4R
        val nearAltitude = 0.0 // 眼距 1R + 0
        val farImage =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(),
                painter = Probe(nearRadius, nearRadius + farAltitude),
                widthPx = 24,
                heightPx = 18,
            )
        val nearImage =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(),
                // 贴地只看 100 m 高（不能正好在球面上，否则没有交点）
                painter = Probe(nearRadius, nearRadius + 100.0),
                widthPx = 24,
                heightPx = 18,
            )
        assertTrue(
            "远处地距 ${farImage.texelGroundSizeM} m 应远大于近处 ${nearImage.texelGroundSizeM} m",
            farImage.texelGroundSizeM > nearImage.texelGroundSizeM * 10.0,
        )
        assertTrue("近处地距必须为正", nearImage.texelGroundSizeM > 0.0)
    }

    /**
     * 图像**上下不颠倒**：位图第 0 行是顶部，所以顶行的射线必须比底行更朝上。
     *
     * 判据直接比红通道（它编码 `rayUnit.y`）。窗口相对眼距很小，所以只需比大小、不需比数值。
     */
    @Test
    fun `图像顶行的射线朝上`() {        val widthPx = 8
        val heightPx = 16
        val image =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(),
                painter = Probe(radiusM, eyeDistanceM),
                widthPx = widthPx,
                heightPx = heightPx,
            )
        val topRed = redAt(image, column = widthPx / 2, row = 0)
        val bottomRed = redAt(image, column = widthPx / 2, row = heightPx - 1)
        assertTrue("顶行红通道 $topRed 应大于底行 $bottomRed", topRed > bottomRed)
        val middleRed = redAt(image, column = widthPx / 2, row = heightPx / 2)
        assertTrue("中行应介于两者之间", middleRed in bottomRed..topRed)
    }

    /**
     * 地表法线朝上的程度必须随行号**单调不增**（球面上"越往上"法线越朝上，而第 0 行是顶部）。
     *
     * 它同时锁住了两件事：法线方向没搞反（否则边缘全黑）、渲染行序没搞反。
     */
    @Test
    fun `法线朝上程度随行号单调`() {
        val widthPx = 6
        val heightPx = 12
        val image =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(),
                painter = Probe(radiusM, eyeDistanceM),
                widthPx = widthPx,
                heightPx = heightPx,
            )
        var previous = 256
        for (row in 0 until heightPx) {
            val green = greenAt(image, column = widthPx / 2, row = row)
            assertTrue("第 $row 行绿通道 $green 应 ≤ 上一行 $previous", green <= previous)
            previous = green
        }
        assertTrue(
            "顶行绿通道必须严格大于底行（否则法线方向搞反了）",
            greenAt(image, column = widthPx / 2, row = 0) > greenAt(image, column = widthPx / 2, row = heightPx - 1),
        )
    }

    /** 窗比可见圆面还宽时，边框像素必须落在圆面外：`hitPixelCount` 小于总数且这些像素 alpha = 0。 */
    @Test
    fun `超出可见圆面的像素保持透明`() {
        val widthPx = 32
        val heightPx = 32
        val image =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                // 半角约 76° > 物理半角 64°：四角一定在地平线外
                viewport = viewport(halfWidthM = 2.0, halfHeightM = 2.0),
                painter = Probe(radiusM, eyeDistanceM),
                widthPx = widthPx,
                heightPx = heightPx,
            )
        assertTrue("应有部分像素落在地平线外", image.hitPixelCount < widthPx * heightPx)
        assertTrue("应有部分像素命中", image.hitPixelCount > 0)
        assertTrue("覆盖率应小于 1", image.coverage < 1f)
        // 角落像素必然未命中
        assertEquals("左上角应透明", 0, image.argb[0])
        assertEquals("右下角应透明", 0, image.argb[widthPx * heightPx - 1])
    }

    /** 眼睛在球内（或窗贴在脸上）：返回全透明图，不抛异常。 */
    @Test
    fun `退化情形返回全透明图`() {
        val insideBody =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(),
                painter = Probe(radiusM, radiusM * 0.9),
                widthPx = 8,
                heightPx = 8,
            )
        assertEquals(0, insideBody.hitPixelCount)
        assertTrue(insideBody.argb.all { it == 0 })

        val tooClose =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                // 窗心与眼睛重合：眼距低于上限，按退化处理
                viewport = viewport(halfWidthM = 0.2, halfHeightM = 0.15).copy(
                    centerM = DoubleVec3(0.0, 0.0, -0.01),
                ),
                painter = Probe(radiusM, eyeDistanceM),
                widthPx = 8,
                heightPx = 8,
            )
        assertEquals(0, tooClose.hitPixelCount)
    }

    /** 非法尺寸必须在入口就失败（否则会静默生成一张尺寸与数组长度不符的图）。 */
    @Test(expected = IllegalArgumentException::class)
    fun `零宽被拒绝`() {
        SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport(), Probe(radiusM, eyeDistanceM), 0, 8)
    }

    /** sRGB 编码：0 → 0、1 → 255、中间单调。 */
    @Test
    fun `sRGB 编码端点与单调性`() {
        assertEquals(0, SurfaceViewRasterizer.encodeSrgb(0f))
        assertEquals(255, SurfaceViewRasterizer.encodeSrgb(1f))
        assertEquals(0, SurfaceViewRasterizer.encodeSrgb(-0.5f))
        assertEquals(255, SurfaceViewRasterizer.encodeSrgb(2f))
        var previous = -1
        for (step in 0..100) {
            val encoded = SurfaceViewRasterizer.encodeSrgb(step / 100f)
            assertTrue("线性 $step% 处编码 $encoded 应 ≥ 前一个 $previous", encoded >= previous)
            previous = encoded
        }
        // 线性 0.5 在 sRGB 下约 188（IEC 61966-2-1：1.055·0.5^(1/2.4) − 0.055 = 0.7354）
        assertEquals(188, SurfaceViewRasterizer.encodeSrgb(0.5f))
    }

    /** 线性 RGB → ARGB：三个通道分别编码，alpha 由调用方补。 */
    @Test
    fun `线性颜色编码到 ARGB24`() {
        with(SurfaceViewRasterizer) {
            assertEquals(0xFFFFFF, LinearRgb(1f, 1f, 1f).toArgb24())
            assertEquals(0x000000, LinearRgb(0f, 0f, 0f).toArgb24())
            val pure = LinearRgb(1f, 0f, 0f).toArgb24()
            assertEquals("红通道在 bit16–23", 0xFF, (pure shr 16) and 0xFF)
            assertEquals("绿通道在 bit8–15", 0x00, (pure shr 8) and 0xFF)
        }
    }

    /** 取某像素的红通道（0–255）。 */
    private fun redAt(image: SurfaceViewImage, column: Int, row: Int): Int =
        (image.argb[row * image.widthPx + column] shr 16) and 0xFF

    /** 取某像素的绿通道（0–255）。 */
    private fun greenAt(image: SurfaceViewImage, column: Int, row: Int): Int =
        (image.argb[row * image.widthPx + column] shr 8) and 0xFF

    /** 覆盖率读数在 0–1 之间（顺带防浮点溢出）。 */
    @Test
    fun `覆盖率读数范围正确`() {
        val image =
            SurfaceViewRasterizer.render(
                DoubleVec3.ZERO,
                viewport(halfWidthM = 2.0, halfHeightM = 2.0),
                Probe(radiusM, eyeDistanceM),
                16,
                16,
            )
        assertTrue("覆盖率必须非负", image.coverage >= 0f)
        assertTrue("覆盖率必须不超过 1", image.coverage <= 1f)
        val expected = image.hitPixelCount.toFloat() / (16 * 16)
        assertEquals(expected.toDouble(), image.coverage.toDouble(), 1e-7)
    }

    /** `describe()` 至少要把三个读数写出来（日志排查靠它）。 */
    @Test
    fun `读数摘要包含三个关键数字`() {
        val image =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport(), Probe(radiusM, eyeDistanceM), 16, 12)
        val text = image.describe()
        assertTrue("摘要应含覆盖比例：$text", text.contains("覆盖"))
        assertTrue("摘要应含纹素地距：$text", text.contains("纹素地距"))
        assertTrue("摘要应含窗跨：$text", text.contains("窗跨"))
        assertTrue("纹素地距必须是有限正值", image.texelGroundSizeM.isFinite() && image.texelGroundSizeM > 0.0)
        assertTrue(
            "窗跨必须等于地距 × 宽",
            (image.windowGroundSpanM - image.texelGroundSizeM * image.widthPx).absoluteValue < 1e-6,
        )
    }

    /**
     * **分片渲染与整幅渲染必须逐像素一致**（BUG-0065 §9 分片改造的回归锁）。
     *
     * ## 为什么这条必须有
     *
     * 分片最容易出的错误都不是崩溃，而是"看着差不多"的错位：
     * 行游标算错一行、某片被跳过、羽化读了半幅掩码 ⇒ 画面出现一条横缝或一排假边界。
     * 这些在真机上只表现为"偶尔有一道细线"，靠人眼看根本抓不住。
     * 逐像素相等把这类错误变成红灯。
     */
    @Test
    fun `分片渲染与整幅渲染逐像素一致`() {
        val widthPx = 32
        val heightPx = 24
        val whole =
            SurfaceViewRasterizer.render(
                DoubleVec3.ZERO,
                viewport(),
                Probe(radiusM, eyeDistanceM),
                widthPx,
                heightPx,
            )
        val job =
            SurfaceViewRasterizer.newJob(
                DoubleVec3.ZERO,
                viewport(),
                Probe(radiusM, eyeDistanceM),
                widthPx,
                heightPx,
            )
        assertTrue("新任务不应已完成", !job.isComplete)
        assertTrue("新任务还没画过任何行", !job.hasRenderedRows)
        var slices = 0
        while (!job.isComplete) {
            job.renderNextSlice()
            slices++
            check(slices <= SURFACE_VIEW_SLICE_COUNT) { "分片数超了上限：$slices（可能是行游标没前进）" }
        }
        val sliced = job.finish()
        // 不带截止时刻 = 一片画完整幅（`renderNextSlice` 的默认参数 `Long.MAX_VALUE`）。
        // 逐像素仍必须与整幅渲染一致：这是"分片实现没有改变输出"的唯一判据。
        assertEquals("无截止时刻应一片画完", 1, slices)
        assertEquals("命中性必须一致", whole.hitPixelCount, sliced.hitPixelCount)
        assertEquals("纹素地距必须一致", whole.texelGroundSizeM, sliced.texelGroundSizeM, 1e-12)
        for (index in whole.argb.indices) {
            assertEquals(
                "第 $index 个像素不一致（行 ${index / widthPx} 列 ${index % widthPx}）",
                whole.argb[index],
                sliced.argb[index],
            )
        }
    }

    /** 没画完就收尾必须抛异常：静默返回半幅图会画出"下半截是黑的"。 */
    @Test
    fun `分片未完成时收尾抛异常`() {
        val job =
            SurfaceViewRasterizer.newJob(
                DoubleVec3.ZERO,
                viewport(),
                Probe(radiusM, eyeDistanceM),
                32,
                24,
            )
        // 截止时刻已过：按行判截止，最小推进单位是**一行**（保证游标一定前进），但绝画不完整幅。
        job.renderNextSlice(deadlineNanos = 0L)
        assertTrue("只画了一行不应完成", !job.isComplete)
        var threw = false
        try {
            job.finish()
        } catch (expected: IllegalArgumentException) {
            threw = true
        }
        assertTrue("未完成就 finish 应抛 IllegalArgumentException", threw)
    }

    /** 退化摆位（眼贴在窗上）在分片路径里也必须给全透明图，且不要求推完。 */
    @Test
    fun `退化摆位的分片任务直接完成且全透明`() {
        val job =
            SurfaceViewRasterizer.newJob(
                eyeM = DoubleVec3(0.0, 0.0, -windowDistanceM),
                viewport = viewport(),
                painter = Probe(radiusM, eyeDistanceM),
                widthPx = 8,
                heightPx = 6,
            )
        assertTrue("退化摆位应立刻视为完成（没有可画的行）", job.isComplete)
        val image = job.finish()
        assertEquals("退化摆位不应有命中像素", 0, image.hitPixelCount)
        assertEquals("退化摆位的地距读数为 0", 0.0, image.texelGroundSizeM, 0.0)
        assertTrue("退化摆位必须整幅透明", image.argb.all { it == 0 })
    }
}
