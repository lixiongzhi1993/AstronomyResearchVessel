package com.spacetraveler.star

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Icosphere
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.SeededNoise
import com.spacetraveler.testing.writeRgbPng
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **临时工具**：在 JVM 上把"舷窗里看到的恒星"离线画成 PNG，用来在没有头显时判观感。
 *
 * 为什么需要：模拟器的 `screencap` 抓不到空间层（KB C20），星体像不像一颗恒星
 * 只能靠负责人戴头显看。这个渲染器用**与产品完全相同的纯函数**
 * （`StarPhotosphere` / `StarCorona` / `StarLayerLayout`）在 CPU 上重演一遍，
 * 于是"米粒组织够不够细、临边昏暗明不明显"可以先在图上看，再上真机。
 *
 * 它不是单测：环境变量 `STAR_PREVIEW_DIR` 未设置时直接跳过。
 * 只画光球（顶点色插值）+ 日冕 + 日珥，三层材质语义与 `StarAdapter` 一致。
 */
class StarVisualPreviewTest {

    @Test
    fun `渲染舷窗视角预览`() {
        val outputDir = System.getenv("STAR_PREVIEW_DIR") ?: return
        val dir = File(outputDir).apply { mkdirs() }
        // 变体参数（A/B 用）：不给就走产品值
        val frequency = System.getenv("STAR_PREVIEW_FREQ")?.toDouble() ?: StarPhotosphere.GRANULATION_FREQUENCY
        val amplitude = System.getenv("STAR_PREVIEW_AMP")?.toFloat() ?: StarAppearance.DEFAULT_GRANULATION_AMPLITUDE
        val subdivision = System.getenv("STAR_PREVIEW_SUB")?.toInt() ?: PREVIEW_SUBDIVISION
        val fileName = System.getenv("STAR_PREVIEW_NAME") ?: "star-porthole-preview.png"
        val appearance =
            StarAppearance(
                baseColor = LinearRgb(1.0f, 0.94f, 0.99f),
                seed = PREVIEW_SEED,
                granulationAmplitude = amplitude,
            )

        // 与产品日志一致：debug-star-ahead-0 是 G 型黄星，默认半角 25.23°（全角 50.46°）
        val halfAngleDeg = System.getenv("STAR_PREVIEW_HALF_ANGLE")?.toDouble() ?: 25.23
        val halfAngleRad = Math.toRadians(halfAngleDeg)
        val coronaColor = photosphereWhitened(appearance.baseColor, 0.55f, 0.55f)
        val prominenceColor = photosphereWhitened(appearance.baseColor, 0.80f, 0.85f)

        val width = 1152
        val height = 662
        // 舷窗角范围：水平 ±40°、竖直 ±23°（见 StarLayerLayout 的文件头）
        val tanHalfWidth = tan(Math.toRadians(40.0))
        val tanHalfHeight = tan(Math.toRadians(23.0))

        // 球心在 z = +1，半径 = tan(半角)：投影后圆面正好占半角 25.23°
        val centerDistance = 1.0
        val sphereRadius = tan(halfAngleRad)

        val discR = DoubleArray(width * height)
        val discG = DoubleArray(width * height)
        val discB = DoubleArray(width * height)
        val covered = BooleanArray(width * height)
        rasterizePhotosphere(
            width = width,
            height = height,
            appearance = appearance,
            granulationFrequency = frequency,
            subdivision = subdivision,
            centerDistance = centerDistance,
            sphereRadius = sphereRadius,
            tanHalfWidth = tanHalfWidth,
            tanHalfHeight = tanHalfHeight,
            discR = discR,
            discG = discG,
            discB = discB,
            covered = covered,
        )

        val rgb = ByteArray(width * height * 3)
        val coronaTangentLimit = sphereRadius / StarCorona.DISC_EDGE_RATIO
        val boards = StarLayerLayout.unitProminenceBoards(PREVIEW_SEED)

        for (y in 0 until height) {
            val tangentY = tanHalfHeight * (1.0 - 2.0 * (y + 0.5) / height)
            for (x in 0 until width) {
                val tangentX = tanHalfWidth * (2.0 * (x + 0.5) / width - 1.0)
                val index = y * width + x

                var red = discR[index]
                var green = discG[index]
                var blue = discB[index]

                // 日冕：归一化半径 = 切平面半径 / 板半边长
                val radiusTangent = sqrt(tangentX * tangentX + tangentY * tangentY)
                val textureRadius = (radiusTangent / coronaTangentLimit).toFloat()
                if (textureRadius < 1f) {
                    val angle = atan2(tangentY, tangentX)
                    val level =
                        StarCorona.intensityAt(textureRadius, angle, PREVIEW_SEED).toDouble() * CORONA_PEAK
                    red += coronaColor.red * level
                    green += coronaColor.green * level
                    blue += coronaColor.blue * level
                }

                // 日珥：换到每块板的局部坐标后采样同一张贴图（与 StarBillboardBatch 的 UV 一致）
                for (board in boards) {
                    val centerX = board.centerX.toDouble() * sphereRadius
                    val centerY = board.centerY.toDouble() * sphereRadius
                    val halfSize = board.halfSizeM.toDouble() * sphereRadius
                    val radial = board.rotationRadians.toDouble() + PI / 2.0
                    val dirX = cos(radial)
                    val dirY = sin(radial)
                    // 切向单位向量 = (sin a, −cos a)；径向 = (cos a, sin a)
                    val tangentUnitX = -dirY
                    val tangentUnitY = dirX
                    val offsetX = tangentX - centerX
                    val offsetY = tangentY - centerY
                    val localX = offsetX * tangentUnitX + offsetY * tangentUnitY
                    val localY = offsetX * dirX + offsetY * dirY
                    var u = (0.5 + localX / (2.0 * halfSize)).toFloat()
                    if (board.uvRect != UvRect.FULL) u = 1f - u
                    val v = (0.5 + localY / (2.0 * halfSize)).toFloat()
                    if (u < 0f || u > 1f || v < 0f || v > 1f) continue
                    val level =
                        StarCorona.prominenceIntensityAt(
                            u = u,
                            v = v,
                            thickness = 0.05f,
                            apexHeight = StarCorona.PROMINENCE_APEX_DEFAULT,
                            tilt = 0.15f,
                        ).toDouble() * PROMINENCE_PEAK
                    red += prominenceColor.red * level
                    green += prominenceColor.green * level
                    blue += prominenceColor.blue * level
                }

                val slot = index * 3
                rgb[slot] = encodeChannel(red)
                rgb[slot + 1] = encodeChannel(green)
                rgb[slot + 2] = encodeChannel(blue)
            }
        }

        val target = File(dir, fileName)
        writeRgbPng(target, rgb, width, height)
        val discShare = 100.0 * covered.count { it } / (width * height)
        println(
            "STAR-PREVIEW: 已写出 ${target.absolutePath} 圆面占窗面积=${"%.1f".format(discShare)}%",
        )
        assertTrue(target.length() > 0L)
    }

    /** 光球的透视光栅化：逐三角形插值顶点色（与 GPU 的顶点着色结果等价）。 */
    private fun rasterizePhotosphere(
        width: Int,
        height: Int,
        appearance: StarAppearance,
        granulationFrequency: Double,
        subdivision: Int,
        centerDistance: Double,
        sphereRadius: Double,
        tanHalfWidth: Double,
        tanHalfHeight: Double,
        discR: DoubleArray,
        discG: DoubleArray,
        discB: DoubleArray,
        covered: BooleanArray,
    ) {
        val vertices = Icosphere.vertices(subdivision)
        val indices = Icosphere.indices(subdivision)

        // 顶点色：按建模那一刻的正对方向烘死（与 StarSphere 完全一致）
        val colorR = DoubleArray(vertices.size)
        val colorG = DoubleArray(vertices.size)
        val colorB = DoubleArray(vertices.size)
        for (index in vertices.indices) {
            val color =
                if (granulationFrequency == StarPhotosphere.GRANULATION_FREQUENCY) {
                    StarPhotosphere.photosphereColorAt(
                        vertices[index],
                        StarLayerLayout.OBSERVER_DIRECTION_IN_LOCAL,
                        appearance,
                    )
                } else {
                    // A/B 变体：与 photosphereColorAt 同一算式，只换米粒频率
                    val mu =
                        DoubleVec3.dot(vertices[index], StarLayerLayout.OBSERVER_DIRECTION_IN_LOCAL)
                            .coerceIn(-1.0, 1.0)
                            .toFloat()
                    val granulation =
                        SeededNoise.fbm(
                            seed = appearance.seed,
                            direction = vertices[index],
                            frequency = granulationFrequency,
                            octaves = StarPhotosphere.GRANULATION_OCTAVES,
                        ).toFloat()
                    val brightness =
                        StarPhotosphere.limbDarkening(mu) *
                            (1f + appearance.granulationAmplitude * granulation) *
                            StarPhotosphere.spotFactorAt(vertices[index], appearance)
                    appearance.baseColor * brightness
                }
            colorR[index] = color.red.toDouble()
            colorG[index] = color.green.toDouble()
            colorB[index] = color.blue.toDouble()
        }

        val screenX = DoubleArray(vertices.size)
        val screenY = DoubleArray(vertices.size)
        val frontFacing = BooleanArray(vertices.size)
        for (index in vertices.indices) {
            val vertex: DoubleVec3 = vertices[index]
            val worldX = vertex.x * sphereRadius
            val worldY = vertex.y * sphereRadius
            val worldZ = centerDistance + vertex.z * sphereRadius
            // 透视投影到切平面 z = 1
            screenX[index] = worldX / worldZ
            screenY[index] = worldY / worldZ
            frontFacing[index] = vertex.z > 0.0
        }

        val pixelWidth = width.toDouble()
        val pixelHeight = height.toDouble()

        fun toPixelX(tangentX: Double): Double =
            (tangentX / tanHalfWidth * 0.5 + 0.5) * pixelWidth - 0.5

        fun toPixelY(tangentY: Double): Double =
            (0.5 - tangentY / tanHalfHeight * 0.5) * pixelHeight - 0.5

        for (triangle in 0 until indices.size / 3) {
            val a = indices[triangle * 3]
            val b = indices[triangle * 3 + 1]
            val c = indices[triangle * 3 + 2]
            if (!frontFacing[a] || !frontFacing[b] || !frontFacing[c]) continue

            val ax = toPixelX(screenX[a])
            val ay = toPixelY(screenY[a])
            val bx = toPixelX(screenX[b])
            val by = toPixelY(screenY[b])
            val cx = toPixelX(screenX[c])
            val cy = toPixelY(screenY[c])

            val minX = max(0, floor(min(ax, min(bx, cx))).toInt())
            val maxX = min(width - 1, ceil(max(ax, max(bx, cx))).toInt())
            val minY = max(0, floor(min(ay, min(by, cy))).toInt())
            val maxY = min(height - 1, ceil(max(ay, max(by, cy))).toInt())
            if (minX > maxX || minY > maxY) continue

            val area = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay)
            if (abs(area) < 1e-12) continue

            for (py in minY..maxY) {
                val sampleY = py + 0.5
                for (px in minX..maxX) {
                    val sampleX = px + 0.5
                    val weightA = ((bx - sampleX) * (cy - sampleY) - (cx - sampleX) * (by - sampleY)) / area
                    val weightB = ((cx - sampleX) * (ay - sampleY) - (ax - sampleX) * (cy - sampleY)) / area
                    val weightC = 1.0 - weightA - weightB
                    if (weightA < -1e-9 || weightB < -1e-9 || weightC < -1e-9) continue
                    val index = py * width + px
                    discR[index] = colorR[a] * weightA + colorR[b] * weightB + colorR[c] * weightC
                    discG[index] = colorG[a] * weightA + colorG[b] * weightB + colorG[c] * weightC
                    discB[index] = colorB[a] * weightA + colorB[b] * weightB + colorB[c] * weightC
                    covered[index] = true
                }
            }
        }
    }

    /** 与 `StarAdapter.coronaGlowColor` / `prominenceGlowColor` 同一算式。 */
    private fun photosphereWhitened(base: LinearRgb, whitening: Float, brightness: Float): LinearRgb =
        base.lerp(LinearRgb(1f, 1f, 1f), whitening).withBrightness(brightness)

    /** 线性值 → 8 位（预览用的简化曝光 + gamma，只求观感可比）。 */
    private fun encodeChannel(value: Double): Byte {
        val compressed = 1.0 - exp(-value * TONE_EXPOSURE)
        val gamma = compressed.coerceIn(0.0, 1.0).pow(1.0 / 2.2)
        return (gamma * 255.0 + 0.5).toInt().coerceIn(0, 255).toByte()
    }

    private companion object {
        /** 预览用的固定种子（产品里由系统 id 派生，预览只求可复现）。 */
        const val PREVIEW_SEED = 0x5A17C0DEL

        /** 细分级别（与产品 `StarSphere` 一致：L5 = 10,242 顶点）。 */
        const val PREVIEW_SUBDIVISION = 5

        /** 日冕在预览里的峰值亮度（与 `CORONA_BRIGHTNESS` 一致）。 */
        const val CORONA_PEAK = 0.85

        /** 日珥峰值亮度（与 `PROMINENCE_BRIGHTNESS` 一致）。 */
        const val PROMINENCE_PEAK = 0.85

        /** 预览曝光：1.6 让光球正面压到接近白而不全白。 */
        const val TONE_EXPOSURE = 1.6
    }
}
