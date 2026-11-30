package com.spacetraveler.surface

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.planet.AtmosphereProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SurfaceAmbientLight] 的回归锁：环境光的两段辐照、等距柱状贴图的行方向、可见阈值。
 *
 * 这些数字错了不会崩，只会让"机腹亮起来"或"整艘船过曝"—— 所以必须写成断言，
 * 不能靠"截图看着还行"。
 */
class SurfaceAmbientLightTest {

    private val daySky = LinearRgb(0.52f, 0.62f, 0.78f)

    @Test
    fun `地面反弹份额可调且只改下半球`() {
        // 判据：份额是"下半球辐照 = 地平线色 × 份额"，上半球曲线必须一点不动
        val none = SurfaceAmbientLightModel.of(daySky, groundBounceShare = 0f)
        assertEquals(0f, none.groundBounce.red, 1e-6f)
        assertEquals(0f, none.groundBounce.blue, 1e-6f)
        val half = SurfaceAmbientLightModel.of(daySky, groundBounceShare = 0.5f)
        assertEquals(daySky.green * 0.5f, half.groundBounce.green, 1e-6f)
        // 上半球（地平线以上）与份额无关
        assertEquals(half.colorAtElevationRad(0.0).red, none.colorAtElevationRad(0.0).red, 1e-6f)
        assertEquals(
            half.colorAtElevationRad(Math.PI / 2.0).red,
            none.colorAtElevationRad(Math.PI / 2.0).red,
            1e-6f,
        )
        // 下半球跟着份额走
        assertEquals(0f, none.colorAtElevationRad(-Math.PI / 2.0).red, 1e-6f)
        assertEquals(daySky.red * 0.5f, half.colorAtElevationRad(-Math.PI / 2.0).red, 1e-6f)
    }

    @Test
    fun `地面反弹占天空份额`() {
        val light = SurfaceAmbientLightModel.of(daySky)
        assertEquals(daySky.red * SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE, light.groundBounce.red, 1e-6f)
        assertEquals(daySky.green * SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE, light.groundBounce.green, 1e-6f)
        assertEquals(daySky.blue * SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE, light.groundBounce.blue, 1e-6f)
    }

    @Test
    fun `产品地面反弹份额留在实测标定区间内`() {
        // 判据：0.10–0.20 是 2026-11-24 用户反馈后重新定的区间（"地面附近太亮" ⇒ 从 0.40 降下来）。
        // 机腹亮度与份额的现场关系是 ≈ 1.6 + 50.3 × 份额，所以 0.15 ≈ 9/255：
        // 轮廓可见但不发光，"照亮四周"改由形象随身的点光源承担（`AvatarLamp`）。
        // 有人把它改回 0.40（机腹 24/255、地面附近整片偏亮）或调出区间时，这条会失败 ——
        // 必须重新拍一组读数并更新 `changes/2026-11-24-avatar-lamp-and-third-person-stick.md`。
        val share = SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE
        assertTrue("产品份额 $share 超出实测标定区间 0.10–0.20", share in 0.10f..0.20f)
    }

    @Test
    fun `地面反弹取地形底色的色相但亮度仍按份额`() {
        // 判据：下半球的**亮度**由"天空 × 份额"决定（已标定的那一条），**色度**由地形底色决定。
        // 这样换反照率不会推翻 2026-11-24 那组机腹读数，只改"机腹反射的是什么颜色"。
        val warmGround = LinearRgb(0.30f, 0.20f, 0.12f)
        val skyOnly = SurfaceAmbientLightModel.of(daySky, groundBounceShare = 0.4f)
        val tinted =
            SurfaceAmbientLightModel.of(daySky, groundBounceShare = 0.4f, groundAlbedo = warmGround)
        assertEquals(
            SurfaceAmbientLightModel.luminanceOf(skyOnly.groundBounce),
            SurfaceAmbientLightModel.luminanceOf(tinted.groundBounce),
            1e-4f,
        )
        // 暖色地表 ⇒ 下半球红 > 蓝（原来按天空色是蓝 > 红）
        assertTrue(tinted.groundBounce.red > tinted.groundBounce.blue)
        // 色度完全跟着底色：通道比一致
        assertEquals(
            warmGround.red / warmGround.blue,
            tinted.groundBounce.red / tinted.groundBounce.blue,
            1e-3f,
        )
    }

    @Test
    fun `地形底色缺失或过暗时下半球退回天空色`() {
        // 判据：没有地形（真空 / 装配失败）或底色接近纯黑时，不能拿它做色度归一
        // （会除一个接近 0 的数，放大成噪声），必须退回"天空色 × 份额"。
        val expected = daySky * 0.4f
        val missing = SurfaceAmbientLightModel.bounceOf(daySky, null, 0.4f)
        assertEquals(expected.red, missing.red, 1e-6f)
        assertEquals(expected.blue, missing.blue, 1e-6f)
        val blackGround = LinearRgb(0f, 0f, 0f)
        val dark = SurfaceAmbientLightModel.bounceOf(daySky, blackGround, 0.4f)
        assertEquals(expected.green, dark.green, 1e-6f)
    }

    @Test
    fun `白昼天空可见、真空夜面不可见`() {
        assertTrue(SurfaceAmbientLightModel.of(daySky).isVisible)
        assertFalse(SurfaceAmbientLightModel.of(LinearRgb(0.0008f, 0.0009f, 0.0012f)).isVisible)
    }

    @Test
    fun `环境光指数停在机腹与受光面的比对得上地形的档位`() {
        // 判据来自 2026-11-29 模拟器实测（报告：changes/2026-11-29-surface-ambient-exponent-10.md）：
        // 机腹/受光面的**线性**比 —— 指数 7 → 0.040、9 → 0.132、10 → 0.262、11 → 0.454；
        // 地形着色器（`terrainChunk.glsl`）的同一口径是 `lightFactor = 0.30 + 0.70 × lambert` ⇒ 0.30。
        // 这条锁的不是"好看"，而是拦住"改回与平台默认环境光持平（7.0）"这类回退 ——
        // 7.0 时船体是黑剪影（用户 2026-11-29 报的"暗淡无光"就是这个比值造成的）。
        val exponent = SurfaceAmbientLightModel.INTENSITY_EXPONENT
        assertTrue("环境光指数 $exponent < 9：阴影面/受光面远小于地形的 0.30", exponent >= 9f)
        assertTrue("环境光指数 $exponent > 11：机腹会亮过受光面，成「发光」", exponent <= 11f)
    }

    @Test
    fun `地平线以上按穹顶同一条曲线压暗`() {
        val light = SurfaceAmbientLightModel.of(daySky)
        // 地平线处 = 天空色本身（与穹顶基色逐分量相等）
        assertEquals(daySky.red, light.colorAtElevationRad(0.0).red, 1e-6f)
        // 天顶 = 天空色 × ZENITH_BRIGHTNESS_SHARE（与穹顶顶点色同一份常数）
        val zenith = light.colorAtElevationRad(Math.PI / 2.0)
        assertEquals(daySky.red * AtmosphereSky.ZENITH_BRIGHTNESS_SHARE.toFloat(), zenith.red, 1e-5f)
        // 单调：仰角越高越暗
        val mid = light.colorAtElevationRad(Math.toRadians(6.0))
        assertTrue(mid.red < daySky.red)
        assertTrue(zenith.red < mid.red)
    }

    @Test
    fun `天顶份额逐通道时环境光天顶也必须偏蓝`() {
        // V3：穹顶顶点色已经是逐通道份额，如果环境光还用标量，船体吃到的上半球就是灰的
        // （"天空看着蓝、船体却是"灰"的错位）。这里锁住两者用同一组份额。
        val shares = AtmosphereSky.zenithShares(hasAtmosphere = true, profile = AtmosphereProfile.EARTH)
        val light = SurfaceAmbientLightModel.of(daySky, zenithShares = shares)
        val zenith = light.colorAtElevationRad(Math.PI / 2.0)
        assertEquals(daySky.red * shares.red, zenith.red, 1e-5f)
        assertEquals(daySky.green * shares.green, zenith.green, 1e-5f)
        assertEquals(daySky.blue * shares.blue, zenith.blue, 1e-5f)
        val horizonRatio = daySky.blue / daySky.red
        val zenithRatio = zenith.blue / zenith.red
        assertTrue("天顶 B/R（$zenithRatio）必须高于地平线（$horizonRatio）", zenithRatio > horizonRatio * 1.5f)
        // 地平线仍必须逐分量等于天空色（与穹顶基色无缝）
        assertEquals(daySky.red, light.colorAtElevationRad(0.0).red, 1e-6f)
        assertEquals(daySky.blue, light.colorAtElevationRad(0.0).blue, 1e-6f)
    }

    @Test
    fun `地平线以下恒为地面反弹`() {
        val light = SurfaceAmbientLightModel.of(daySky)
        assertEquals(light.groundBounce.red, light.colorAtElevationRad(-0.001).red, 1e-6f)
        assertEquals(light.groundBounce.red, light.colorAtElevationRad(-Math.PI / 2.0).red, 1e-6f)
    }

    @Test
    fun `等距柱状贴图首行是天顶末行是天底`() {
        // 方向判据不能用产品份额：份额一旦接近 0.5，末行（地面反弹）就可能比首行（天顶）亮，
        // 那样这条断言测的就不是"行序"而是"份额大小"。这里显式钉一组"天顶远暗于地面"的份额只验方向。
        val light = SurfaceAmbientLightModel.of(
            daySky,
            groundBounceShare = 0.5f,
            zenithShares = LinearRgb(0.10f, 0.10f, 0.10f),
        )
        val height = 4
        val pixels = light.equirectPixels(2, height, topIsZenith = true)
        assertEquals(2 * height, pixels.size)
        // 首行天顶：更暗；末行天底：地面色
        val topRed = (pixels[0] shr 16) and 0xFF
        val bottomRed = (pixels[3 * 2] shr 16) and 0xFF
        assertTrue(topRed < bottomRed)
    }

    @Test
    fun `翻转贴图上下方向只影响行的顺序`() {
        val light = SurfaceAmbientLightModel.of(daySky)
        val upright = light.equirectPixels(2, 4, topIsZenith = true)
        val flipped = light.equirectPixels(2, 4, topIsZenith = false)
        for (row in 0 until 4) {
            assertEquals(upright[(3 - row) * 2], flipped[row * 2])
        }
    }

    @Test
    fun `等距柱状贴图的下半球用的是地形底色而不是天空色`() {
        // 判据（锁的是"模型 → 贴图字节"这一跳，2026-11-24 实测贴图下半球 `(147,134,117)` 暖沙）：
        // 暖色地表时下半球必须 R > G > B；没有地表时必须仍是天空色的 B > R。
        // 这条能拦住"接了地面底色但 equirectPixels 忘了用它"这种只在真机上看出来的错。
        val warmGround = LinearRgb(0.81f, 0.67f, 0.50f)
        val tinted = SurfaceAmbientLightModel.of(daySky, groundBounceShare = 0.4f, groundAlbedo = warmGround)
        val bottom = tinted.equirectPixels(width = 2, height = 4)[3 * 2]
        val red = (bottom shr 16) and 0xFF
        val green = (bottom shr 8) and 0xFF
        val blue = bottom and 0xFF
        assertTrue("下半球应为暖色（R>G>B），实际 $red/$green/$blue", red > green && green > blue)
        val skyOnly = SurfaceAmbientLightModel.of(daySky, groundBounceShare = 0.4f)
        val skyBottom = skyOnly.equirectPixels(width = 2, height = 4)[3 * 2]
        assertTrue("没有地形时下半球应仍是天空色（B>R）", (skyBottom and 0xFF) > ((skyBottom shr 16) and 0xFF))
    }

    @Test
    fun `夜面没有直射阳光就没有地面反弹`() {
        // 判据（2026-11-24 深夜，任务「夜面关掉反弹」）：反弹的能量来自太阳直射到地面再反射，
        // 没有直射就没有这一项。`sun phase -58°` 时天空走气辉底色（(0.14,0.16,0.20)，高于可见阈值
        // ⇒ IBL 仍挂着），旧模型会按 0.40 给机腹打一层带暖色相的光 —— 那是用画面掩盖模拟缺失。
        val airglow = LinearRgb(0.140f, 0.160f, 0.200f)
        val night = SurfaceAmbientLightModel.of(airglow, sunlightShare = 0f)
        assertEquals(0f, night.groundBounceShare, 0f)
        assertEquals(0f, night.groundBounce.red, 0f)
        assertEquals(0f, night.groundBounce.green, 0f)
        assertEquals(0f, night.groundBounce.blue, 0f)
        // 上半球照常（夜里的星空 / 气辉仍要照亮朝上的面）
        assertEquals(airglow.red, night.colorAtElevationRad(0.0).red, 1e-6f)
        // 贴图下半球全是 0（不是"很暗"，是逐位为零）
        val bottom = night.equirectPixels(width = 2, height = 4)[3 * 2]
        assertEquals(0, bottom and 0xFFFFFF)
    }

    @Test
    fun `暮光段反弹随直射份额连续衰减`() {
        // 判据：不能硬切。日落那条带里份额应当单调递减，且中点约等于基准的一半。
        val base = SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE
        val full = SurfaceAmbientLightModel.effectiveBounceShare(base, 1f)
        val half = SurfaceAmbientLightModel.effectiveBounceShare(base, 0.5f)
        val quarter = SurfaceAmbientLightModel.effectiveBounceShare(base, 0.25f)
        assertEquals(base, full, 0f)
        assertEquals(base * 0.5f, half, 1e-6f)
        assertEquals(base * 0.25f, quarter, 1e-6f)
        assertTrue("暮光段必须单调", full > half && half > quarter)
        // 非有限输入按 0 处理：宁可没有反弹，也不要在贴图里写 NaN
        assertEquals(0f, SurfaceAmbientLightModel.effectiveBounceShare(base, Float.NaN), 0f)
        // 超出 [0,1] 的输入夹住，不能把份额放大到基准以上
        assertEquals(base, SurfaceAmbientLightModel.effectiveBounceShare(base, 3f), 0f)
    }

    @Test
    fun `白天满直射时反弹与产品份额逐位相等`() {
        // 判据：这条改动**不许**动白天的读数。2026-11-24 那组机腹 `24.12 / 24.26` 的标定
        // 都是在"太阳 45°、直射份额 1"下拍的，所以 sunlightShare=1 必须逐位还原。
        val withShare = SurfaceAmbientLightModel.of(daySky, sunlightShare = 1f)
        val legacy = SurfaceAmbientLightModel.of(daySky)
        assertEquals(
            SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE,
            withShare.groundBounceShare,
            0f,
        )
        assertEquals(legacy.groundBounceShare, withShare.groundBounceShare, 0f)
        assertEquals(legacy.groundBounce.red, withShare.groundBounce.red, 0f)
        assertEquals(legacy.groundBounce.blue, withShare.groundBounce.blue, 0f)
    }

    @Test
    fun `反照率色相与直射份额互不干扰`() {
        // 判据：两件事各管一半 —— 直射份额只缩放亮度，地形底色只改色度。
        // 夜里带地形底色也不能有残余（否则"夜面关掉反弹"会被底部色相漏回来）。
        val warmGround = LinearRgb(0.81f, 0.67f, 0.50f)
        val day = SurfaceAmbientLightModel.of(daySky, groundAlbedo = warmGround, sunlightShare = 1f)
        val night = SurfaceAmbientLightModel.of(daySky, groundAlbedo = warmGround, sunlightShare = 0f)
        assertEquals(0f, night.groundBounce.red, 0f)
        assertTrue("白天地面反弹必须是暖色", day.groundBounce.red > day.groundBounce.blue)
        // 半档直射：色度比不变，亮度减半
        val dusk = SurfaceAmbientLightModel.of(daySky, groundAlbedo = warmGround, sunlightShare = 0.5f)
        assertEquals(day.groundBounce.red / day.groundBounce.blue, dusk.groundBounce.red / dusk.groundBounce.blue, 1e-4f)
        assertEquals(
            SurfaceAmbientLightModel.luminanceOf(day.groundBounce) * 0.5f,
            SurfaceAmbientLightModel.luminanceOf(dusk.groundBounce),
            1e-4f,
        )
    }

    @Test
    fun `alpha 恒为不透明`() {
        val light = SurfaceAmbientLightModel.of(daySky)
        val pixels = light.equirectPixels(2, 2)
        assertTrue(pixels.all { ((it shr 24) and 0xFF) == 0xFF })
    }

    @Test
    fun `尺寸非法不崩`() {
        val light = SurfaceAmbientLightModel.of(daySky)
        assertEquals(1, light.equirectPixels(0, 0).size)
    }

    @Test
    fun `线性零写出的字节是零`() {
        val light = SurfaceAmbientLightModel.of(LinearRgb(0f, 0f, 0f))
        val pixel = light.equirectPixels(1, 1)[0]
        assertEquals(0, pixel and 0xFFFFFF)
    }
}
