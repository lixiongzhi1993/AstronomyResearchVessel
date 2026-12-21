package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudField
import org.junit.Test

/**
 * 临时测量（不入库）：云场在**外部视角足迹**下的不透明度直方图与边缘密度。
 *
 * 判据含义：积云 = 两头重（很多 0、很多 1、中间少）+ 单位像素梯度大；
 * 糊斑 = 中间一坨（0.3–0.7）+ 梯度小。
 */
class CloudWarpMeasure {

    @Test
    fun measure() {
        val count = 6_000
        val radiusM = 6_371_000.0
        val coverage = 0.5
        val sampler = CloudField.Sampler(bodySeed = 12_345L)
        val dirs =
            (0 until count).map { index ->
                val y = 1.0 - 2.0 * (index + 0.5) / count
                val ring = kotlin.math.sqrt(1.0 - y * y)
                val theta = index * 2.39996322972865332
                doubleArrayOf(kotlin.math.cos(theta) * ring, y, kotlin.math.sin(theta) * ring)
            }
        println("WARP_STRENGTH=${CloudField.WARP_STRENGTH} OCTAVES=${CloudField.WARP_OCTAVES}")
        for (footprintM in doubleArrayOf(145.0, 1_081.0, 2_311.0, 18_482.0, 77_802.0)) {
            val values =
                dirs.map { d ->
                    sampler.shellDensity(d[0], d[1], d[2], radiusM, footprintM, coverage, 0)
                }
            val clear = values.count { it < 0.05 }
            val solid = values.count { it > 0.95 }
            val mid = count - clear - solid
            val mean = values.average()
            // 边缘密度：沿经度方向推 1 像素的弧长（= footprintM）再取差
            val stepRad = footprintM / radiusM
            val gradients =
                dirs.indices.map { i ->
                    val d = dirs[i]
                    // 绕 Y 轴转一个小角度
                    val cos = kotlin.math.cos(stepRad)
                    val sin = kotlin.math.sin(stepRad)
                    val x = d[0] * cos + d[2] * sin
                    val z = -d[0] * sin + d[2] * cos
                    val other = sampler.shellDensity(x, d[1], z, radiusM, footprintM, coverage, 0)
                    kotlin.math.abs(other - values[i])
                }
            val sortedGradients = gradients.sorted()
            println(
                "足迹=%8.0f  晴=%.1f%% 实=%.1f%% 中=%.1f%% 均值=%.3f  |∇|中位=%.3f p95=%.3f".format(
                    footprintM,
                    100.0 * clear / count,
                    100.0 * solid / count,
                    100.0 * mid / count,
                    mean,
                    sortedGradients[sortedGradients.size / 2],
                    sortedGradients[(sortedGradients.size * 0.95).toInt()],
                ),
            )
        }
    }
}
