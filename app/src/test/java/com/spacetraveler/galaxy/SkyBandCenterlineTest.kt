package com.spacetraveler.galaxy

import com.spacetraveler.universe.adapter.displayBrightness
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **回归锁**：天图在银道面中心（`b = 0°`）不能出现一条横贯的窄暗槽。
 *
 * ## 锁的是什么现象
 *
 * 2026-11 出现过"星河中间有一条明显的暗条纹"的观感。根因不是某一处代码写错，而是
 * 这类模型很容易犯的一种结构性错误：尘埃用 `exp(-|y|/h)` 的**解析薄片**铺满盘面，
 * 观察者又恰好落在 `y = 0`，于是 `b = 0` 的视线在盘里走十几 kpc、穿过的尘埃最多，
 * 透射率被压到最低——在亮脊正中刻出一条几十像素宽、360° 不断的暗线。
 *
 * 所以这里不看画面、不看贴图，只问一句可断言的话：
 * **同一银经上，`|b| ≤ 0.5°` 的最暗值不得低于该经线上峰值的一定比例。**
 *
 * ## 为什么阈值取 0.90
 *
 * 2026-11-24 实测（seed 7、192 步、`dustOpacityScale = 0.10`）：8 条银经上
 * `|b|≤0.5°` 的最小值与峰值之比最低为 0.94。未修时 `l = 0°` 只有 0.28 ——
 * 那就是一条把核球劈开、绕天一圈不断的槽。
 *
 * 0.90 不是"越接近 1 越好"：真实银河的暗带本来就有点压中心（大裂隙），
 * 取 0.90 既留出这点余量，又拦得住"中心比两侧暗一档"的回归。
 *
 * ## 为什么不锁显示亮度
 *
 * `displayBrightness` 会先扣掉各向同性底光（占中心亮度的 43%），再开方。
 * 在带上较暗的银经（如 `l = 90°`），扣底光会把 0.7% 的辐射差放大成 10% 的显示差，
 * 于是"带脊本来就在 +1°"（盘面翘曲）也会被判成暗槽。用它当比例锁只会锁出假阳性，
 * 所以这里只锁辐射亮度；显示曲线是辐射亮度的单调函数，中心线不凹陷时它也不会凹。
 *
 * ## 适用范围
 *
 * 只锁**内部视角**（`InteriorSkyRadiance`）。外部视角的盘面暗带由
 * `GalaxySceneRenderer` 单独约束，两者共用同一个 `GalaxyModel`。
 */
class SkyBandCenterlineTest {

    @Test
    fun `银道面中心线不应出现窄暗槽`() {
        val radiance = InteriorSkyRadiance(
            parameters = InteriorSkyParameters(marchSteps = 192),
            galaxy = GalaxyParameters.milkyWay(seed = 7L),
        )
        val longitudes = listOf(0.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0)
        val latitudes = (-16..16).map { it * 0.25 } // -4°..+4°，0.25° 一格
        for (longitude in longitudes) {
            val samples = latitudes.map { latitude -> radiance.sample(longitude, latitude) }
            val peakRadiance = samples.maxOf { it.radiance }
            // 只看中心线两侧 ±0.5°：更宽的暗带是"带的两翼"，不是"槽"
            val centerIndices = latitudes.indices.filter { abs(latitudes[it]) <= 0.5 }
            val darkestCenterRadiance = centerIndices.minOf { samples[it].radiance }
            val radianceRatio = darkestCenterRadiance / peakRadiance
            assertTrue(
                "l=%.0f°：中心线辐射亮度是峰值的 %.3f（下限 0.90），疑似被解析尘埃刻出暗槽；"
                    .format(longitude, radianceRatio) +
                    "剖面=" +
                    latitudes.zip(samples) { b, s -> "%.2f:%.3f".format(b, s.radiance / peakRadiance) }
                        .joinToString(" "),
                radianceRatio >= MIN_CENTERLINE_RADIANCE_RATIO,
            )
        }
    }

    @Test
    fun `天图任何方向都不是纯黑`() {
        val radiance = InteriorSkyRadiance(
            parameters = InteriorSkyParameters.forBake(),
            galaxy = GalaxyParameters.milkyWay(seed = 7L),
        )
        // 银极方向穿过最薄的盘层，是最暗的方向；再沿若干银经各取两条低纬视线。
        val latitudes = listOf(90.0, -90.0, 60.0, -60.0, 30.0, -30.0, 0.0, 5.0, -5.0)
        for (longitude in listOf(0.0, 90.0, 180.0, 270.0)) {
            for (latitude in latitudes) {
                val display = radiance.displayBrightness(radiance.sample(longitude, latitude).radiance)
                assertTrue(
                    "l=%.0f° b=%.0f° 的显示亮度是 %.4f，低于底光下限（会看成黑洞）".format(longitude, latitude, display),
                    display >= InteriorSkyRadiance.AMBIENT_DISPLAY_FLOOR - 1e-9,
                )
            }
        }
    }

    private companion object {
        /** 中心线最暗处相对峰值的下限（辐射亮度）：2026-11-24 实测最低 0.94。 */
        const val MIN_CENTERLINE_RADIANCE_RATIO: Double = 0.90
    }
}
