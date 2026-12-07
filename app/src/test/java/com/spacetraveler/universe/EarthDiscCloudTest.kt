package com.spacetraveler.universe

import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.PhaseBasis
import com.spacetraveler.skin.EarthSkin
import com.spacetraveler.universe.adapter.earthDiscLinearInto
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T0 地球圆面**带不带云**的自检（BUG-0156 复现 #4 的回归锁）。
 *
 * ## 为什么需要这组测试
 *
 * 修之前 T0 槽只烘反照率，于是"远看地球一颗云都没有"；跨过 12° 换成 T1 顶点色时
 * 云突然冒出来 —— 用户看到的是"靠近到某一距离后画面突变出现云"。
 * 这条链上有四条判据，错了的症状都只是"云量不对 / 圆盘发白"，截图无法区分原因
 * （空间层截图不可靠，KB C20），所以在这里用**合成皮肤 + 同一份云场**锁住：
 *
 * | 判据 | 错了会怎样 |
 * | --- | --- |
 * | 圆面确实叠上了云 | 又回到"远看没有云" |
 * | 混入比例 ≤ `CloudField.LOW_RES_CLOUD_ALPHA` | 12° 交接时云量跳一次（T1 用的是同一个数） |
 * | 相邻纹素之间没有硬跳变 | 云的轮廓出现多边形 / 直线段（原症状） |
 * | 圆盘边缘（q > 0.94）云退场 | 地球变成一张白色圆片（大气蓝边被盖掉） |
 */
class EarthDiscCloudTest {

    /** 合成皮肤的宽度（纹素）；宽 ≥ 8 是 `EarthSkin.decode` 的下限。 */
    private val width = 32

    /** 合成皮肤的高度（纹素）；等距圆柱要求 = 宽 / 2。 */
    private val height = 16

    /** 海洋色（sRGB）：深蓝。 */
    private val ocean = (30 shl 16) or (60 shl 8) or 120

    /** 陆地色（sRGB）：沙黄。 */
    private val land = (200 shl 16) or (170 shl 8) or 90

    /** 合成皮肤：一半海洋一半陆地（只为让底色足够暗，云的提亮才可测）。 */
    private val skin: EarthSkin = run {
        val pixels = IntArray(width * height) { ocean }
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (y in height / 2 - 2..height / 2 + 2 && x in width / 2 - 2..width / 2 + 2) {
                    pixels[y * width + x] = land
                }
            }
        }
        EarthSkin.decode(
            albedoArgb = pixels,
            albedoWidth = width,
            albedoHeight = height,
            heightGray = ByteArray(width * height),
            heightWidth = width,
            heightHeight = height,
        )
    }

    /** 云层种子：任意固定值（只要求"同一份场"两边一致，具体值不影响判据）。 */
    private val seed = 987_654L

    /** 云量：与地球默认配方同档（0.8）。 */
    private val coverage = 0.8

    /** 云色：与 `BodyImpostorTexture` 里同一条公式（白往大气散射色拉一截）。 */
    private val cloudColor: DoubleArray =
        DoubleArray(3).also { out ->
            CloudField.litCloudColor(0.16, 0.34, 0.78, out)
        }

    /** 只烘反照率的线性色（对照组）。 */
    private fun albedoOnly(east: Double, north: Double): MutableLinearRgb {
        val out = MutableLinearRgb()
        earthDiscLinearInto(
            east = east,
            north = north,
            view = PhaseBasis.DEFAULT_VIEW,
            skin = skin,
            cloudSampler = null,
            cloudCoverage = 0.0,
            cloudColor = cloudColor,
            out = out,
        )
        return out
    }

    /** 带云的线性色。 */
    private fun withCloud(east: Double, north: Double): MutableLinearRgb {
        val out = MutableLinearRgb()
        earthDiscLinearInto(
            east = east,
            north = north,
            view = PhaseBasis.DEFAULT_VIEW,
            skin = skin,
            cloudSampler = CloudField.Sampler(seed),
            cloudCoverage = coverage,
            cloudColor = cloudColor,
            out = out,
        )
        return out
    }

    /** 感知亮度（线性）：云是白 => 只要叠上了，亮度一定上升。 */
    private fun luminance(color: MutableLinearRgb): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

    @Test
    fun `云量大于 0 时圆面上确实叠了云`() {
        // 扫圆面内部（q < 0.9）的一整片：云是"部分覆盖"的，不可能每一点都亮，
        // 但按旧圆团遮罩统计的晴空比例（约 17%）远低于一半。
        var brighter = 0
        var samples = 0
        val step = 0.1
        var north = -0.9
        while (north <= 0.9) {
            var east = -0.9
            while (east <= 0.9) {
                if (east * east + north * north < 0.81) {
                    samples++
                    if (luminance(withCloud(east, north)) > luminance(albedoOnly(east, north)) + 0.01f) {
                        brighter++
                    }
                }
                east += step
            }
            north += step
        }
        assertTrue("采样点太少（$samples），测试本身失效", samples > 100)
        val share = brighter.toDouble() / samples
        assertTrue(
            "叠上云的比例应超过 40%（实测 ${"%.2f".format(share)}）；" +
                "为 0 说明 T0 又回到「远看没有云」",
            share > 0.40,
        )
    }

    @Test
    fun `云的混入比例不超过与 T1 共用的上限`() {
        // 对每个采样点反推"往云色走了多少"，它必须 ≤ LOW_RES_CLOUD_ALPHA。
        // 这条防的是有人在 T0 这一侧单独写一个更大的 alpha（12° 交接时云量跳一次）。
        val cap = CloudField.LOW_RES_CLOUD_ALPHA.toFloat()
        var checked = 0
        var north = -0.8
        while (north <= 0.8) {
            var east = -0.8
            while (east <= 0.8) {
                val base = albedoOnly(east, north)
                val mixed = withCloud(east, north)
                val target = cloudColor[0].toFloat()
                val denominator = target - base.red
                if (abs(denominator) > 0.05f) {
                    val ratio = (mixed.red - base.red) / denominator
                    assertTrue(
                        "混入比例 ${"%.3f".format(ratio)} 超过上限 $cap（east=$east north=$north）",
                        ratio <= cap + 0.002f,
                    )
                    checked++
                }
                east += 0.05
            }
            north += 0.05
        }
        assertTrue("没有可检验的采样点（$checked）", checked > 100)
    }

    @Test
    fun `圆面的云量逐点等于 CloudField 的同一份场`() {
        // 这条锁的是"单一云场"：T0 圆面必须**只**读 `CloudField.Sampler.proxyDensity`，
        // 不许像旧实现那样自己按格取哈希。推理方式：把合成后的颜色反推成"往云色走了多少"，
        // 再与 CloudField 现算的 `density × LOW_RES_CLOUD_ALPHA × 边缘退场` 逐点比较。
        val sampler = CloudField.Sampler(seed)
        var checked = 0
        var north = -0.7
        while (north <= 0.7) {
            var east = -0.7
            while (east <= 0.7) {
                val qSquared = east * east + north * north
                if (qSquared < 0.80) {
                    val base = albedoOnly(east, north)
                    val mixed = withCloud(east, north)
                    val denominator = cloudColor[0].toFloat() - base.red
                    if (abs(denominator) > 0.05f) {
                        val actual = (mixed.red - base.red) / denominator
                        val direction = PhaseBasis.DEFAULT_VIEW.directionAt(east, north, kotlin.math.sqrt(1.0 - qSquared))
                        val density =
                            sampler.proxyDensity(
                                direction.x,
                                direction.y,
                                direction.z,
                                com.spacetraveler.skin.EarthDiscBake.FOOTPRINT_RAD,
                                coverage,
                            )
                        val expected = (density * CloudField.LOW_RES_CLOUD_ALPHA).toFloat()
                        assertEquals(
                            "圆面云量与 CloudField 不一致（east=$east north=$north）",
                            expected,
                            actual,
                            0.004f,
                        )
                        checked++
                    }
                }
                east += 0.05
            }
            north += 0.05
        }
        assertTrue("没有可检验的采样点（$checked）", checked > 100)
    }

    @Test
    fun `圆盘边缘的云退场 保留大气蓝边`() {
        // q = 0.97 已经在 0.94 → 0.99 的退场带里，云应基本消失
        val edgeDelta = luminance(withCloud(0.97, 0.0)) - luminance(albedoOnly(0.97, 0.0))
        assertTrue("圆盘边缘仍在叠云（差值 $edgeDelta）：地球会变成白色圆片", edgeDelta < 0.01f)
    }

    @Test
    fun `云量为 0 时与只烘反照率逐通道相同`() {
        val out = MutableLinearRgb()
        earthDiscLinearInto(
            east = 0.3,
            north = -0.2,
            view = PhaseBasis.DEFAULT_VIEW,
            skin = skin,
            cloudSampler = CloudField.Sampler(seed),
            cloudCoverage = 0.0,
            cloudColor = cloudColor,
            out = out,
        )
        val base = albedoOnly(0.3, -0.2)
        assertEquals(base.red, out.red, 1e-6f)
        assertEquals(base.green, out.green, 1e-6f)
        assertEquals(base.blue, out.blue, 1e-6f)
    }
}
