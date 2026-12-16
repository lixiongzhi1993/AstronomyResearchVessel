package com.spacetraveler.star

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.testing.writeRgbPng
import com.spacetraveler.universe.adapter.DISC_EDGE_RATIO
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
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
 * （`StarSurfaceDisc` / `StarCorona`）在 CPU 上重演一遍，
 * 于是"米粒 / 纤维够不够密、护边有没有、日冕有没有铺满窗"可以先在图上看。
 *
 * ## 2026-11-26 起画的是**圆面贴图**，不是球
 *
 * 旧版逐三角形插值 40,962 个顶点的颜色，能表达的细节上限就是顶点间距；
 * 产品既然改成"1024² 圆面贴图 + 圆盘公告板"，预览就必须逐像素采样同一套配方，
 * 否则预览里看到的密度与真机完全不是一回事（那会让 A/B 结论彻底失真）。
 *
 * 它**不是单测**：环境变量 `STAR_PREVIEW_DIR` 未设置时直接跳过。
 * 产物两张：`<name>` 是舷窗视角（光球 + 日冕），`<name>-disc.png` 是原始圆面贴图
 * （供放大看纤维网络，贴图外圈填轮廓色，与产品烘焙一致）。
 */
class StarVisualPreviewTest {

    @Test
    fun `渲染舷窗视角预览`() {
        val outputDir = System.getenv("STAR_PREVIEW_DIR") ?: return
        val dir = File(outputDir).apply { mkdirs() }
        val amplitude = System.getenv("STAR_PREVIEW_AMP")?.toFloat()
            ?: StarAppearance.DEFAULT_GRANULATION_AMPLITUDE
        val fileName = System.getenv("STAR_PREVIEW_NAME") ?: "star-porthole-preview.png"
        // 与产品日志一致：debug-star-ahead-0 是 G 型黄星，默认半角 25.23°（全角 50.46°）
        val halfAngleDeg = System.getenv("STAR_PREVIEW_HALF_ANGLE")?.toDouble() ?: 25.23
        val halfAngleRad = Math.toRadians(halfAngleDeg)

        // G 型太阳色（不是纯白）：纯白会先被曝光压成一片死白，米粒与临边色偏都看不出来，
        // 预览就失去 A/B 的意义。真实系统里基色由黑体拟合给出，G 型大约是 (1, 0.87, 0.66)
        val appearance =
            StarAppearance(
                baseColor = LinearRgb(1.0f, 0.87f, 0.66f),
                seed = PREVIEW_SEED,
                granulationAmplitude = amplitude,
            )
        val gain = StarExposure.surfaceGain(halfAngleDeg.toFloat())
        val coronaColor = StarCorona.glowTint(appearance.baseColor)
        // 圆面外结构（日珥 / 针状体）：与产品同一套纯函数与同一块公告板几何，
        // 所以这里的归一化半径映射与日冕完全一致（见下方 textureRadius 的推导）。
        val limbPixels =
            if (StarLimbStructures.hasStructures(appearance)) {
                StarLimbStructures.renderArgb(LIMB_PREVIEW_SIZE_PX, appearance, includeActiveGlow = true)
            } else {
                null
            }
        val limbColor = photosphereWhitened(appearance.baseColor, 0.22f, 0.78f)

        val width = 1152
        val height = 662
        // 舷窗角范围：水平 ±40°、竖直 ±23°（见 StarLayerLayout 的文件头）
        val tanHalfWidth = tan(Math.toRadians(40.0))
        val tanHalfHeight = tan(Math.toRadians(23.0))
        val discTangentRadius = tan(halfAngleRad)

        val discR = DoubleArray(width * height)
        val discG = DoubleArray(width * height)
        val discB = DoubleArray(width * height)
        val covered = BooleanArray(width * height)
        val rgb = ByteArray(width * height * 3)
        val exposure = gain * gain
        val direction = DoubleArray(3)
        val color = FloatArray(3)

        for (y in 0 until height) {
            val tangentY = tanHalfHeight * (1.0 - 2.0 * (y + 0.5) / height)
            for (x in 0 until width) {
                val tangentX = tanHalfWidth * (2.0 * (x + 0.5) / width - 1.0)
                val index = y * width + x
                val normalizedX = tangentX / discTangentRadius
                val normalizedY = tangentY / discTangentRadius

                var red = 0.0
                var green = 0.0
                var blue = 0.0

                // 光球圆面：与产品烘焙同一套配方（圆外不画 —— 圆盘网格会把它裁掉）
                if (StarSurfaceDisc.directionAt(normalizedX, normalizedY, direction)) {
                    StarSurfaceDisc.colorInto(direction[0], direction[1], direction[2], appearance, color)
                    red = color[0].toDouble()
                    green = color[1].toDouble()
                    blue = color[2].toDouble()
                    discR[index] = red
                    discG[index] = green
                    discB[index] = blue
                    covered[index] = true
                }

                // 日冕：归一化半径 = 切平面半径 / 板半边长。板半边长比光球半径大
                // 1/(DISC_EDGE_RATIO×(1−压入))：产品里板被朝眼睛挪了 2%，内缘再压进
                // 轮廓 `CORONA_SEAM_OVERLAP`（见 StarLayerLayout.coronaHalfSizeM）——
                // 两处补偿在**理想对准**（眼睛在窗心）下等价于"内缘视半径 = R×(1−压入)"，
                // 预览必须带上它，否则预览里永远有一条产品里不存在的黑缝。
                val radiusTangent = sqrt(tangentX * tangentX + tangentY * tangentY)
                val textureRadius =
                    (radiusTangent /
                        (discTangentRadius * (1.0 - StarLayerLayout.CORONA_SEAM_OVERLAP) /
                            StarCorona.DISC_EDGE_RATIO)).toFloat()
                val angle = atan2(tangentY, tangentX)
                if (textureRadius < 1f) {
                    val level = StarCorona.glowAt(textureRadius, -angle, PREVIEW_SEED).toDouble() * CORONA_PEAK
                    red += coronaColor.red * level
                    green += coronaColor.green * level
                    blue += coronaColor.blue * level
                }

                // 日珥层：与日冕同一块板、同一边界比例，强度取自贴图灰度（加法混合）。
                if (limbPixels != null && textureRadius < 1f) {
                    val limbU = (0.5 + 0.5 * textureRadius * cos(angle)).toFloat()
                    val limbV = (0.5 - 0.5 * textureRadius * sin(angle)).toFloat()
                    val limbLevel =
                        sampleGrayscale(limbPixels, LIMB_PREVIEW_SIZE_PX, limbU, limbV).toDouble()
                    red += limbColor.red * limbLevel
                    green += limbColor.green * limbLevel
                    blue += limbColor.blue * limbLevel
                }

                val slot = index * 3
                rgb[slot] = encodeChannel(red * exposure)
                rgb[slot + 1] = encodeChannel(green * exposure)
                rgb[slot + 2] = encodeChannel(blue * exposure)
            }
        }

        val target = File(dir, fileName)
        writeRgbPng(target, rgb, width, height)
        writeDiscTexture(File(dir, fileName.removeSuffix(".png") + "-disc.png"), appearance)
        limbPixels?.let { pixels ->
            writeGrayscalePng(
                File(dir, fileName.removeSuffix(".png") + "-limb.png"),
                pixels,
                LIMB_PREVIEW_SIZE_PX,
            )
        }

        // 客观读数（供 A/B 与修改报告引用）：
        // - 圆面亮度标准差 = 米粒/纤维可读性；- 边缘/中心亮度比 = 临边昏暗强度；
        // - 边缘/中心红蓝比 = 逐通道临边昏暗的"边缘偏橙"
        val discShare = 100.0 * covered.count { it } / (width * height)
        var lumaSum = 0.0
        var lumaSquareSum = 0.0
        var centerLumaSum = 0.0
        var centerCount = 0
        var centerRedBlueSum = 0.0
        var edgeLumaSum = 0.0
        var edgeCount = 0
        var edgeRedBlueSum = 0.0
        for (y in 0 until height) {
            val tangentY = tanHalfHeight * (1.0 - 2.0 * (y + 0.5) / height)
            for (x in 0 until width) {
                val index = y * width + x
                if (!covered[index]) continue
                val tangentX = tanHalfWidth * (2.0 * (x + 0.5) / width - 1.0)
                val radiusRatio = sqrt(tangentX * tangentX + tangentY * tangentY) / discTangentRadius
                val luma = 0.2126 * discR[index] + 0.7152 * discG[index] + 0.0722 * discB[index]
                val redBlue = if (discB[index] > 1e-6) discR[index] / discB[index] else 0.0
                lumaSum += luma
                lumaSquareSum += luma * luma
                if (radiusRatio < 0.25) {
                    centerLumaSum += luma
                    centerRedBlueSum += redBlue
                    centerCount++
                } else if (radiusRatio > 0.85) {
                    edgeLumaSum += luma
                    edgeRedBlueSum += redBlue
                    edgeCount++
                }
            }
        }
        val coveredCount = covered.count { it }.coerceAtLeast(1)
        val mean = lumaSum / coveredCount
        val deviation = sqrt((lumaSquareSum / coveredCount - mean * mean).coerceAtLeast(0.0))
        // 日珥层的客观读数：亮纹素数 / 最高点（以光球半径为单位）/ 平均强度。
        // 判据："最高"必须 > 1.0（真的伸到圆面外），但不应超过 1.30（弧顶上限 0.13 R + 余量）。
        val limbSummary =
            limbPixels?.let { pixels ->
                val size = LIMB_PREVIEW_SIZE_PX
                val half = (size - 1) * 0.5
                val pxPerRadius = StarCorona.DISC_EDGE_RATIO * half
                var lit = 0
                var intensitySum = 0.0
                var maxRadiusRatio = 0.0
                for (row in 0 until size) {
                    for (column in 0 until size) {
                        val intensity = ((pixels[row * size + column] shr 8) and 0xFF) / 255.0
                        if (intensity <= 0.02) continue
                        lit++
                        intensitySum += intensity
                        val dx = column - half
                        val dy = row - half
                        val ratio = sqrt(dx * dx + dy * dy) / pxPerRadius
                        if (ratio > maxRadiusRatio) maxRadiusRatio = ratio
                    }
                }
                "日珥 亮纹素=${lit} 最高=${"%.3f".format(maxRadiusRatio)}R " +
                    "平均=${"%.3f".format(if (lit > 0) intensitySum / lit else 0.0)}"
            } ?: "日珥 无（该星无对流）"
        println(
            "STAR-PREVIEW: ${target.name} 圆面占窗=${"%.1f".format(discShare)}% " +
                "亮度 均值=${"%.3f".format(mean)} 标准差=${"%.3f".format(deviation)} " +
                "中心/边缘亮度=${"%.3f".format(centerLumaSum / centerCount.coerceAtLeast(1))}/" +
                "${"%.3f".format(edgeLumaSum / edgeCount.coerceAtLeast(1))} " +
                "中心/边缘红蓝比=${"%.2f".format(centerRedBlueSum / centerCount.coerceAtLeast(1))}/" +
                "${"%.2f".format(edgeRedBlueSum / edgeCount.coerceAtLeast(1))} " +
                limbSummary,
        )
        assertTrue(target.length() > 0L)
    }

    /**
     * 原始圆面贴图（正面视角，1024²），与 `createStarSurfaceTexture` 的逐纹素逻辑一致。
     *
     * 圆外填轮廓色：产品这么写是为了双线性采样在边缘不吸黑边，预览照抄才能对上真机轮廓。
     */
    private fun writeDiscTexture(target: File, appearance: StarAppearance) {
        val size = StarSurfaceDisc.TEXTURE_SIZE_PX
        val rgb = ByteArray(size * size * 3)
        val direction = DoubleArray(3)
        val color = FloatArray(3)
        for (row in 0 until size) {
            val normalizedY = StarSurfaceDisc.normalizedYOfRow(row, size)
            for (column in 0 until size) {
                val normalizedX = StarSurfaceDisc.normalizedXOfColumn(column, size)
                if (!StarSurfaceDisc.directionAt(normalizedX, normalizedY, direction)) {
                    StarSurfaceDisc.edgeDirectionAt(normalizedX, normalizedY, direction)
                }
                StarSurfaceDisc.colorInto(direction[0], direction[1], direction[2], appearance, color)
                val slot = (row * size + column) * 3
                // 圆面贴图是 sRGB 编码的（见 `SURFACE_TEXTURE_SRGB`），预览按同样的方式编码
                rgb[slot] = encodeSrgb(color[0])
                rgb[slot + 1] = encodeSrgb(color[1])
                rgb[slot + 2] = encodeSrgb(color[2])
            }
        }
        writeRgbPng(target, rgb, size, size)
    }

    /**
     * 双线性采样日珥贴图的灰度（R 通道）。
     *
     * 贴图是"强度写在 RGB、alpha 恒 255"的灰度图；超出 `[0,1]` 的 uv 返回 0 ——
     * 产品里板外不会被绘制，预览按同一语义裁掉。
     *
     * @param pixels ARGB 像素（长度 `size²`）
     * @param size 边长
     * @param u 横向 uv（0 = 板左缘）
     * @param v 纵向 uv（0 = 板上缘）
     */
    private fun sampleGrayscale(pixels: IntArray, size: Int, u: Float, v: Float): Float {
        if (u <= 0f || u >= 1f || v <= 0f || v >= 1f) return 0f
        val x = u * (size - 1)
        val y = v * (size - 1)
        val x0 = x.toInt().coerceIn(0, size - 2)
        val y0 = y.toInt().coerceIn(0, size - 2)
        val fx = x - x0
        val fy = y - y0
        fun at(column: Int, row: Int): Float {
            val value = ((pixels[row * size + column] shr 8) and 0xFF) / 255f
            return if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)
        }
        val top = at(x0, y0) * (1f - fx) + at(x0 + 1, y0) * fx
        val bottom = at(x0, y0 + 1) * (1f - fx) + at(x0 + 1, y0 + 1) * fx
        return top * (1f - fy) + bottom * fy
    }

    /**
     * 把日珥层的 ARGB 灰度贴图（强度在 RGB）写成 PNG，供放大检查细丝是否连续。
     *
     * 贴图在加法混合下使用，"全黑 = 不发光"；预览直接按灰度输出，
     * 黑色区域就是实际不上色的区域。
     *
     * @param target 输出文件
     * @param pixels ARGB 像素（长度 `size²`）
     * @param size 边长（纹素）
     */
    private fun writeGrayscalePng(target: File, pixels: IntArray, size: Int) {
        val rgb = ByteArray(size * size * 3)
        for (index in pixels.indices) {
            val value = ((pixels[index] shr 8) and 0xFF).toByte()
            rgb[index * 3] = value
            rgb[index * 3 + 1] = value
            rgb[index * 3 + 2] = value
        }
        writeRgbPng(target, rgb, size, size)
    }

    /** 与 `StarAdapter.coronaGlowColor` 同一算式。 */
    private fun photosphereWhitened(base: LinearRgb, whitening: Float, brightness: Float): LinearRgb =
        base.lerp(LinearRgb(1f, 1f, 1f), whitening).withBrightness(brightness)

    /**
     * 线性值 → 8 位。
     *
     * **按 sRGB 直接编码、不做曝光与 gamma 压缩**（2026-11-26 修正）：产品的材质是
     * `setApplyToneMapping(false)` 的 `UnlitMaterial`，屏幕上拿到的就是
     * `sRGB(线性值)`。旧预览额外套了 `1 − e^{−1.6x}` + `x^{1/2.2}`，
     * 把圆面的 34% 峰谷压成 10%，于是"预览里看不出米粒"其实只是预览自己的曝光问题
     * —— 那会让 A/B 结论完全反过来。
     */
    private fun encodeChannel(value: Double): Byte = encodeSrgb(value.toFloat())

    /** 线性值 → sRGB 字节（与 `createStarSurfaceTexture` 的编码一致）。 */
    private fun encodeSrgb(value: Float): Byte {
        val clamped = value.coerceIn(0f, 1f)
        val encoded =
            if (clamped <= 0.0031308f) {
                clamped * 12.92f
            } else {
                1.055f * clamped.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f
            }
        return StarSurfaceDisc.channelByte(encoded).toByte()
    }

    private companion object {
        /** 预览用的固定种子（产品里由系统 id 派生，预览只求可复现）。 */
        const val PREVIEW_SEED = 0x5A17C0DEL

        /** 取脉动周期中间亮度，0.92 的平方近似为 0.85。 */
        const val CORONA_PEAK = 0.85

        /**
         * 预览用的日珥贴图边长。
         *
         * 与产品同为 1024：细丝宽约 1.2 纹素，降档后在预览里会糊成一片雾，
         * 就分不清"针状体毛边"和"贴图糊"。预览是一次性离线渲染，慢一点无所谓。
         */
        const val LIMB_PREVIEW_SIZE_PX = StarLimbStructures.TEXTURE_SIZE_PX
    }
}
