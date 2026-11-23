// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyModelDiagnosticsTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** 临时诊断：打印各分量在几个半径上的贡献，用来定位"整张脸过曝"的来源。 */
class GalaxyModelDiagnosticsTest {

    @Test
    fun `打印分量贡献`() {
        val parameters = GalaxyParameters.milkyWay(7L)
        val model = GalaxyModel(parameters)
        val out = DoubleArray(3)
        for (radius in listOf(0.0, 1.0, 2.0, 4.0, 6.0, 9.0, 12.0)) {
            var bestAngle = 0.0
            var bestArm = -1.0
            if (radius > 0.0) {
                for (index in 0 until 1440) {
                    val angle = Math.toRadians(index * 0.25)
                    val weight = model.armProfile(radius, angle)
                    if (weight > bestArm) {
                        bestArm = weight
                        bestAngle = angle
                    }
                }
            }
            val x = radius * cos(bestAngle)
            val z = radius * sin(bestAngle)
            out[0] = 0.0
            out[1] = 0.0
            out[2] = 0.0
            model.accumulateEmissivity(x, 0.0, z, out)
            println(
                "R=%.1f arm=%.3f emissivity=(%.4f, %.4f, %.4f) disk=%.5f bulge=%.5f bar=%.5f halo=%.6f".format(
                    radius, bestArm, out[0], out[1], out[2],
                    model.diskDensity(x, 0.0, z),
                    model.bulgeDensity(x, 0.0, z),
                    model.barDensity(x, 0.0, z),
                    model.haloDensity(x, 0.0, z),
                ),
            )
        }
    }
}
