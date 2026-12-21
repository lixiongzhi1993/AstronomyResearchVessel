package com.spacetraveler.star

import com.spacetraveler.universe.adapter.DISC_EDGE_RATIO
import kotlin.math.atan
import kotlin.math.sqrt
import kotlin.math.tan
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 断言用的下限（线性亮度）：**"不是黑的"**。
 *
 * 0.18 线性 ≈ sRGB 0.46（118/255）。产品的实测值在轮廓附近约 0.36（圆面临边昏暗 +
 * 色球亮环的叠加），所以这条留有 2 倍余量 —— 它不卡观感调参，
 * 只卡"这里有没有一层在画"。一旦内缘投影落到轮廓外面，这一档就是 0.0，必红。
 */
private const val MIN_VISIBLE_AT_LIMB = 0.18

/** 轮廓外侧紧邻处（1.00–1.04 R）必须有的亮度：色球亮环存在的最小证据。product 实测约 0.45。 */
private const val MIN_VISIBLE_RIM = 0.22

/**
 * **光球轮廓 ↔ 日冕内缘**的接缝连续性锁（负责人 2026-11-26 报"近看一圈黑边"）。
 *
 * ## 这条锁锁什么
 *
 * 两层是**各自独立的几何**：光球是半径 `R` 的圆盘（深度 `d`），日冕是半边长
 * `H` 的正方形板（深度 `d − 0.02R`）。日冕贴图里"圆面以内"的强度恒为 0
 * （[StarCorona.intensityAt] 在 `radius <= DISC_EDGE_RATIO` 时直接返回 0），
 * 所以只要**板上的零强度区投影到眼里时超出光球的轮廓**，那一段就是"没有任何层在画"
 * —— 背景天球的纯黑，就是截图里红圈圈住的那条黑边。
 *
 * 本测试按**产品实际用的公式**逐步算一遍合成剖面，并断言：
 *
 * 1. 沿半径穿过轮廓时，合成亮度不出现"两边都亮、中间掉下去"的凹陷（黑缝）；
 * 2. 轮廓外紧邻处必须有可见的亮环（色球），否则轮廓会读成"球外一圈暗边"。
 *
 * 它不依赖贴图、不依赖 SDK，也不依赖某个具体角度：正是这类"两层几何的比值"
 * 才适合写成纯函数锁。参数改动（板偏移、压入、亮环宽度）一错就红。
 */
class StarSeamContinuityTest {

    @Test
    fun `近看到站与远看都不出现轮廓黑缝`() {
        // 覆盖产品实际用到的四个档：到站 25° / 近星 14° / 超巡 6° / 远处 2°
        val cases =
            listOf(
                14.3 to 25.0f,
                14.3 to 14.0f,
                9.8 to 6.0f,
                900.0 to 2.0f,
            )
        cases.forEach { (eyeDistanceM, halfAngleDeg) ->
            val profile = profile(eyeDistanceM, halfAngleDeg)
            // ① 穿过轮廓的那一段（±1.5%）不许掉成黑的
            val limbWindow = profile.filter { it.kRatio in 0.985..1.015 }
            val darkest = limbWindow.minOf { it.combined }
            assertTrue(
                "眼睛距离 ${eyeDistanceM}m / ${halfAngleDeg}°：轮廓处出现黑边（最低 $darkest < $MIN_VISIBLE_AT_LIMB）",
                darkest >= MIN_VISIBLE_AT_LIMB,
            )
            // ② 轮廓外侧必须有可见的色球亮环（否则轮廓读成"球外一圈暗边"）
            val rimWindow = profile.filter { it.kRatio in 1.0..1.04 }
            val brightestRim = rimWindow.maxOf { it.combined }
            assertTrue(
                "眼睛距离 ${eyeDistanceM}m / ${halfAngleDeg}°：轮廓外没有亮环（最大 $brightestRim < $MIN_VISIBLE_RIM）",
                brightestRim >= MIN_VISIBLE_RIM,
            )
        }
    }

    @Test
    fun `日冕内缘必须投影在光球轮廓以内`() {
        listOf(1.5 to 0.5, 14.3 to 25.0, 56.0 to 6.0, 900.0 to 2.0).forEach { (eyeDistanceM, halfAngleDeg) ->
            val radiusM = StarLayerLayout.photosphereRadiusM(eyeDistanceM, Math.toRadians(halfAngleDeg))
            val offsetM = StarLayerLayout.coronaForwardOffsetM(radiusM)
            val boardDistanceM = eyeDistanceM - offsetM
            val halfSizeM = StarLayerLayout.coronaHalfSizeM(radiusM, eyeDistanceM)
            // 内缘（贴图里零强度区的边界）的**视半径**，与光球轮廓的视半径比较
            val innerEdgeAngle = atan(halfSizeM * StarCorona.DISC_EDGE_RATIO / boardDistanceM)
            val limbAngle = atan(radiusM / eyeDistanceM)
            assertTrue(
                "d=${eyeDistanceM}m θ=${halfAngleDeg}°：内缘视半径 $innerEdgeAngle 超出轮廓 $limbAngle",
                innerEdgeAngle < limbAngle,
            )
            // 压入量必须落在"能盖住暗带、又不会明显缩进球里"的区间
            val overlap = 1.0 - tan(innerEdgeAngle) / tan(limbAngle)
            assertTrue("压入量 $overlap 太小，盖不住临边昏暗 + mip 软化", overlap > 0.015)
            assertTrue("压入量 $overlap 太大，日冕会缩进光球里", overlap < 0.04)
        }
    }

    /** 剖面上的一点：`kRatio` 是"屏幕角半径 / 光球轮廓角半径"。 */
    private data class Sample(val kRatio: Double, val combined: Double)

    /**
     * 按产品公式算一条穿过轮廓的合成亮度剖面（线性亮度，未归一）。
     *
     * 逐点做的是**真实投影**：同一个屏幕角在两层各自的深度上对应不同的平面半径 ——
     * 这正是黑缝的成因，用"归一化半径直接相加"会把它盖掉。
     *
     * @param eyeDistanceM 眼睛到光球中心的距离（米）
     * @param halfAngleDeg 光球轮廓的视半角（度）
     */
    private fun profile(
        eyeDistanceM: Double,
        halfAngleDeg: Float,
    ): List<Sample> {
        val halfAngleRad = Math.toRadians(halfAngleDeg.toDouble())
        val radius = StarLayerLayout.photosphereRadiusM(eyeDistanceM, halfAngleRad)
        val offsetM = StarLayerLayout.coronaForwardOffsetM(radius)
        val boardDistanceM = eyeDistanceM - offsetM
        val halfSizeM = StarLayerLayout.coronaHalfSizeM(radius, eyeDistanceM)
        val limbRadius = tan(halfAngleRad) * eyeDistanceM

        val samples = ArrayList<Sample>(121)
        for (index in 0..120) {
            val k = 0.90 + index * 0.0015
            val screenAngle = atan(k * tan(halfAngleRad))
            // ① 光球：平面半径 = tan(角) × 眼睛距离；超出 R 就没有圆面
            val discRadius = tan(screenAngle) * eyeDistanceM
            val disc =
                if (discRadius <= limbRadius) {
                    val normalized = discRadius / limbRadius
                    val mu = sqrt((1.0 - normalized * normalized).coerceAtLeast(0.0))
                    StarPhotosphere.limbDarkeningGreen(mu.toFloat()).toDouble() * DISC_BASE_GREEN
                } else {
                    0.0
                }
            // ② 日冕：板在自己的深度上；贴图坐标 = 板内归一化半径
            val boardRadius = tan(screenAngle) * boardDistanceM
            val textureRadius = (boardRadius / halfSizeM).toFloat()
            val corona = StarCorona.intensityAt(textureRadius, CORONA_SAMPLE_ANGLE, SEED) * CORONA_LUMINANCE
            samples.add(Sample(k, disc + corona))
        }
        return samples
    }

    private companion object {
        /** 光球的绿通道基色（太阳档，线性）。只影响"剖面里圆面有多亮"，不影响接缝形状。 */
        const val DISC_BASE_GREEN = 0.95

        /**
         * 日冕的线性亮度（基色 × `CORONA_BRIGHTNESS`）。
         *
         * 取 0.75 —— **小于**产品实际值（0.85 × 白化后的基色），
         * 所以这条锁比产品更严：如果它能过，产品一定过。
         */
        const val CORONA_LUMINANCE = 0.62

        /** 取一个"冕流中等强度"的角度：不取条纹最亮处，避免个别角度把缝盖住。 */
        const val CORONA_SAMPLE_ANGLE = 0.9

        /** 固定种子：测试里不允许出现"这次刚好有条纹盖住"的偶然。 */
        const val SEED = 9876L
    }
}
