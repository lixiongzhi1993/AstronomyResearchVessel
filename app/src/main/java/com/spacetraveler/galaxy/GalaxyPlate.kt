package com.spacetraveler.galaxy

import com.spacetraveler.math.LinearColor
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 一张**烘好的星系贴片**：显示编码的 ARGB 像素（alpha 恒为 255），可直接上传成 GPU 贴图。
 *
 * ## 为什么出口是 `IntArray` 而不是 `Bitmap`
 *
 * `com.spacetraveler.galaxy` 是纯算法包（禁 `android.*` / `com.pico.spatial.*`）。
 * 位图格式与上传由 `universe/adapter` 负责，这里只交像素；
 * 于是同一份烘焙结果既能进图集（`DeepSkyAtlas`），也能进单张贴片（`GalaxySpriteRig`），
 * 还能在 JVM 单测里逐像素断言。
 *
 * ## 像素约定（与深空形态图集完全一致）
 *
 * | 项 | 约定 |
 * | --- | --- |
 * | alpha | 恒为 255（材质是加法混合，黑＝什么都不加，边缘不需要透明） |
 * | RGB | 色度 × 强度，最亮通道归一到 255（"最亮通道 = 1"） |
 * | 边缘 | 圆形淡出到 0（四边形是方的，不淡出会露出硬边方块） |
 *
 * @param widthPx 宽（像素）
 * @param heightPx 高（像素）
 * @param argb 行优先 ARGB，长度 = `widthPx × heightPx`
 */
class GalaxyPlate(
    val widthPx: Int,
    val heightPx: Int,
    val argb: IntArray,
) {
    init {
        require(widthPx > 0 && heightPx > 0) { "贴片尺寸必须为正：${widthPx}x$heightPx" }
        require(argb.size == widthPx * heightPx) {
            "像素数 ${argb.size} 与尺寸 ${widthPx}x$heightPx 不符"
        }
    }

    /**
     * 取某像素的 ARGB；越界返回 0（全黑全透明）。
     *
     * @param x 列（像素）
     * @param y 行（像素）
     */
    fun argbAt(x: Int, y: Int): Int =
        if (x in 0 until widthPx && y in 0 until heightPx) argb[y * widthPx + x] else 0

    /**
     * 全图**最亮的单通道**值（0–255）。
     *
     * 用途：判断"这张贴片是不是空白的"，以及归一化前的峰值。
     */
    fun peakChannelLevel(): Int {
        var peak = 0
        for (pixel in argb) {
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            if (red > peak) peak = red
            if (green > peak) peak = green
            if (blue > peak) peak = blue
        }
        return peak
    }

    /**
     * 非零像素占全图的比例（0–1）。
     *
     * 用途：烘焙自检 —— 一个"几乎没有内容"的贴片上屏后只是一个点，
     * 而参数错了（例如视场把盘面推到画面外）正是这种形态。
     */
    fun coverageRatio(): Double {
        var lit = 0
        for (pixel in argb) {
            if ((pixel and 0x00FFFFFF) != 0) lit++
        }
        return lit.toDouble() / argb.size
    }

    /** 供日志的一行摘要。 */
    fun summary(): String =
        "${widthPx}x$heightPx 峰值=${peakChannelLevel()} 覆盖=%.1f%%".format(coverageRatio() * 100.0)

    /**
     * 三通道均值（0–255）。
     *
     * 用途：亮度标定（[adjustedToMeanLevel]）与烘焙自检。加法混合下，
     * 一个天体在天上"亮多少"正比于这格的均值 × 它在屏幕上占的面积，而不是峰值。
     */
    fun meanChannelLevel(): Double {
        var sum = 0.0
        for (pixel in argb) {
            sum += ((pixel shr 16) and 0xFF).toDouble()
            sum += ((pixel shr 8) and 0xFF).toDouble()
            sum += (pixel and 0xFF).toDouble()
        }
        return sum / (argb.size * 3.0)
    }

    /**
     * 压到给定的**三通道均值**，峰值仍留在 255（**亮度标定**，不是美化）。
     *
     * ## 为什么需要它
     *
     * [fromHdr] 把每格峰值归一到 255（图集约定：真实亮度由顶点色承担）。
     * 但"峰值相同"不等于"看起来一样亮"：同一套配方渲染出来的椭圆星系，
     * 弥散面积可以从占满整格到只剩中心一个小核，均值能差一个数量级
     * （2026-11-15 实测 26 个星系格：均值 35–127，而解析图集同一批格是 4–32）。
     * 直接上图集的话，天球上会出现"几颗星系比别处亮一整个档"——那不是星表说的。
     *
     * 所以按**原解析图集同一格的均值**做一次 gamma 压缩：形状 / 旋臂 / 尘埃全部来自
     * 真实渲染，只有"整格平均亮度"对齐到已经调好看的那一版。峰值不动，
     * 所以亮核仍然能顶到 255（对比度反而更强，雾感减少）。
     *
     * ## 为什么用 gamma 而不是乘系数
     *
     * 乘系数会同时压低峰值（亮核变灰，星系失去"点"的感觉），
     * 而 gamma 只压中间调、保留 255 端。
     *
     * ## 为什么用二分而不是解析解
     *
     * 均值是 gamma 的**非线性泛函**（`E[x^γ] ≠ E[x]^γ`）：按"均值 → 幂"反解出来
     * 会偏高 2–5 倍（2026-11-15 实测：按解析解算出的 γ=2.02 只把均值从 38.8 压到 27.8，
     * 目标是 5.84）。这里在 256 级直方图上二分，几十次迭代即可，且不碰像素，
     * 同一直方图既是搜索输入也是结果校验。
     *
     * @param targetMeanLevel 目标三通道均值（0–255，通常取解析图集同一格的均值）
     * @param maxGamma gamma 上限：太大时中间调会被压成纯黑，旋臂细节整片消失
     * @return 新贴片（本对象不变）；`targetMeanLevel ≤ 0` 或已足够暗时原样返回
     */
    fun adjustedToMeanLevel(targetMeanLevel: Double, maxGamma: Double = 3.5): GalaxyPlate {
        val histogram = IntArray(256)
        for (pixel in argb) {
            histogram[(pixel shr 16) and 0xFF]++
            histogram[(pixel shr 8) and 0xFF]++
            histogram[pixel and 0xFF]++
        }
        val sampleCount = argb.size * 3
        var currentMean = 0.0
        for (level in 0..255) currentMean += level.toDouble() * histogram[level] / sampleCount

        if (targetMeanLevel <= 0.0 || currentMean <= 0.0) return this
        if (currentMean <= targetMeanLevel) return this

        // 二分 gamma：越高越暗，所以目标是"均值落在 target 上"
        var low = 1.0
        var high = maxGamma
        var gamma = maxGamma
        repeat(GAMMA_SEARCH_ITERATIONS) {
            gamma = (low + high) * 0.5
            val mean = meanAfterGamma(histogram, sampleCount, gamma)
            if (mean > targetMeanLevel) low = gamma else high = gamma
        }
        if (gamma <= 1.0) return this

        // 落到整数查表值上：每通道只有 256 个可能值，逐像素求幂没有必要
        val lut = IntArray(256) { level ->
            (255.0 * (level / 255.0).pow(gamma)).roundToInt().coerceIn(0, 255)
        }
        val adjusted = IntArray(argb.size)
        for (position in argb.indices) {
            val pixel = argb[position]
            adjusted[position] =
                (0xFF shl 24) or
                    (lut[(pixel shr 16) and 0xFF] shl 16) or
                    (lut[(pixel shr 8) and 0xFF] shl 8) or
                    lut[pixel and 0xFF]
        }
        return GalaxyPlate(widthPx = widthPx, heightPx = heightPx, argb = adjusted)
    }

    /**
     * 按 256 级直方图估算"施加 gamma 之后的三通道均值"（0–255）。
     *
     * @param histogram 每级计数（三通道合计）
     * @param sampleCount 直方图总计数（= 像素数 × 3）
     * @param gamma 压缩指数
     */
    private fun meanAfterGamma(histogram: IntArray, sampleCount: Int, gamma: Double): Double {
        var sum = 0.0
        for (level in 0..255) {
            val count = histogram[level]
            if (count == 0) continue
            sum += 255.0 * (level / 255.0).pow(gamma) * count
        }
        return sum / sampleCount
    }

    companion object {
        /**
         * 把线性 HDR 缓冲变成显示编码的贴片。
         *
         * ## 步骤不能换
         *
         * 1. **曝光归一**（线性光上乘常数）：把线性峰值拉到 [exposureLinearPeak]；
         * 2. **圆形淡出**（线性光上乘）：在编码后乘会让边缘出现"灰圈"（sRGB 非线性）；
         * 3. **色调映射**（ACES 近似 + gamma，见 [LinearColor.toDisplaySrgb]）；
         * 4. **峰值归一化**：把全图最亮通道拉到 255。
         *
         * 第 4 步是**约定**而不是美化：图集的所有格都遵守"最亮通道 = 1"，
         * 真实亮度由顶点色（星等 / 表面亮度）承担；不归一化会让某些格子整体偏亮，
         * 同一片天里"有的星系比别的亮一个数量级"，而那并不是星表说的。
         *
         * ## 为什么第 1 步不能省（2026-11-15 加）
         *
         * ACES 拟合在 `x ≈ 1` 就开始并顶：`x = 1 → 0.80`、`x = 4 → 0.98`，
         * 也就是说线性值超过 1 的那一片会被压到几乎同一种白。
         * 渲染器给的原始 HDR 峰值常常在 3–30（椭圆星系尤其高），
         * 不先归一会让整个核球 **饱和成一块白斑**，细节直接丢失；
         * 而且在 8 位显示空间再怎么压 gamma 也救不回来（已有像素全是 255）。
         * 曝光归一放在色调映射**之前**，细节就还在线性光里。
         *
         * @param hdr 三通道交错线性光，`[(y·width + x)·3 + channel]`
         * @param width 宽（像素）
         * @param height 高（像素）
         * @param edgeFadeStart 圆形淡出的起始半径比例（相对半幅），`0.9` = 从 90% 处开始淡出
         * @param exposureLinearPeak 曝光目标：把线性峰值拉到这个值再进色调映射。
         *   `1.0` = 峰值落在 ACES 的拐点；传 `0` 或负数关闭（按渲染器的原始曝光走）
         */
        fun fromHdr(
            hdr: DoubleArray,
            width: Int,
            height: Int,
            edgeFadeStart: Double = 0.90,
            exposureLinearPeak: Double = 1.0,
        ): GalaxyPlate {
            require(hdr.size >= width * height * 3) { "HDR 缓冲小于 ${width}x$height" }
            val pixels = IntArray(width * height)
            val halfWidth = width * 0.5
            val halfHeight = height * 0.5
            var peak = 0
            val exposureScale = exposureScaleFor(hdr, width, height, exposureLinearPeak)

            for (y in 0 until height) {
                for (x in 0 until width) {
                    val fade = circularFade(
                        radius = hypot((x + 0.5 - halfWidth) / halfWidth, (y + 0.5 - halfHeight) / halfHeight),
                        fadeStart = edgeFadeStart,
                    )
                    val index = (y * width + x) * 3
                    val color = LinearColor(
                        hdr[index] * fade * exposureScale,
                        hdr[index + 1] * fade * exposureScale,
                        hdr[index + 2] * fade * exposureScale,
                    )
                    val (red, green, blue) = color.toDisplaySrgb()
                    if (red > peak) peak = red
                    if (green > peak) peak = green
                    if (blue > peak) peak = blue
                    pixels[y * width + x] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                }
            }

            // 归一化：峰值不是 255 时整图按同一比例放大 / 缩小（保持色度不变）。
            // 用 round 而不是截断：`254 * (255/254)` 在双精度下可能是 254.999…，截断会把峰值留在 254。
            if (peak in 1..254) {
                val scale = 255.0 / peak
                for (position in pixels.indices) {
                    val pixel = pixels[position]
                    val red = (((pixel shr 16) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
                    val green = (((pixel shr 8) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
                    val blue = ((pixel and 0xFF) * scale).roundToInt().coerceIn(0, 255)
                    pixels[position] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                }
            }
            return GalaxyPlate(widthPx = width, heightPx = height, argb = pixels)
        }

        /**
         * 线性 HDR 的 **N×N 块平均**（整数倍缩小）。
         *
         * 超采样必须在**线性光**上平均：显示编码的平均会让亮边缘偏暗
         * （sRGB 是凹曲线，平均值落在编码空间的中间而不是能量中间）。
         *
         * @param hdr 三通道交错线性光
         * @param width 原宽（必须是 [factor] 的整数倍，否则余数按最后一块补齐）
         * @param height 原高
         * @param factor 缩小倍数（≥ 1）
         * @return 缩小后的 HDR 与尺寸
         */
        fun downsampleHdr(hdr: DoubleArray, width: Int, height: Int, factor: Int): DownsampledHdr {
            if (factor <= 1) return DownsampledHdr(hdr, width, height)
            val targetWidth = maxOf(1, width / factor)
            val targetHeight = maxOf(1, height / factor)
            val target = DoubleArray(targetWidth * targetHeight * 3)
            for (targetY in 0 until targetHeight) {
                for (targetX in 0 until targetWidth) {
                    var red = 0.0
                    var green = 0.0
                    var blue = 0.0
                    var samples = 0
                    for (dy in 0 until factor) {
                        val sourceY = targetY * factor + dy
                        if (sourceY >= height) continue
                        for (dx in 0 until factor) {
                            val sourceX = targetX * factor + dx
                            if (sourceX >= width) continue
                            val index = (sourceY * width + sourceX) * 3
                            red += hdr[index]
                            green += hdr[index + 1]
                            blue += hdr[index + 2]
                            samples++
                        }
                    }
                    if (samples == 0) continue
                    val inverse = 1.0 / samples
                    val index = (targetY * targetWidth + targetX) * 3
                    target[index] = red * inverse
                    target[index + 1] = green * inverse
                    target[index + 2] = blue * inverse
                }
            }
            return DownsampledHdr(target, targetWidth, targetHeight)
        }

        /** 缩小后的 HDR 与尺寸。 */
        data class DownsampledHdr(
            /** 三通道交错线性光。 */
            val hdr: DoubleArray,
            /** 宽（像素）。 */
            val width: Int,
            /** 高（像素）。 */
            val height: Int,
        )

        /**
         * 曝光归一系数：把线性 HDR 的峰值拉到 [targetPeak]。
         *
         * 峰值取三通道最大，且**只在平滑区域之外**也照实取最大 ——
         * 星系贴片里最亮的往往是 HII 结或星点精灵，让它们定曝光会让整幅变暗；
         * 这里按"峰值 = targetPeak"处理，再用 gamma 标定整体均值（见
         * [GalaxyPlate.adjustedToMeanLevel]），两步合起来才是最终亮度。
         *
         * @param hdr 三通道交错线性光
         * @param width 宽（像素）
         * @param height 高（像素）
         * @param targetPeak 目标线性峰值；`≤ 0` 表示不归一（返回 1.0）
         * @return 乘到每个通道上的常数
         */
        private fun exposureScaleFor(hdr: DoubleArray, width: Int, height: Int, targetPeak: Double): Double {
            if (targetPeak <= 0.0) return 1.0
            var peak = 0.0
            for (index in 0 until width * height * 3) {
                val value = hdr[index]
                if (value > peak) peak = value
            }
            if (peak <= 0.0 || !peak.isFinite()) return 1.0
            return targetPeak / peak
        }

        /**
         * 圆形淡出系数：`start` 以内为 1，`1.0` 处为 0，之间按 smoothstep 过渡。
         *
         * @param radius 归一化半径（相对半幅，角点处约 1.414）
         * @param fadeStart 开始淡出的半径比例
         */
        private fun circularFade(radius: Double, fadeStart: Double): Double {
            if (radius <= fadeStart) return 1.0
            if (radius >= 1.0) return 0.0
            val t = (radius - fadeStart) / (1.0 - fadeStart)
            return 1.0 - t * t * (3.0 - 2.0 * t)
        }

        /** 勾股（局部实现，避免与 `kotlin.math.hypot` 的重载混淆）。 */
        private fun hypot(x: Double, y: Double): Double = kotlin.math.sqrt(x * x + y * y)

        /**
         * 亮度标定里二分 gamma 的迭代次数。
         *
         * 24 次在 [1, 3.5] 上把区间收到 1.5e-7，远小于 8 位输出能分辨的差异；
         * 每次只遍历 256 级直方图，整张 64×64 贴片的标定耗时在微秒级。
         */
        private const val GAMMA_SEARCH_ITERATIONS = 24
    }
}
