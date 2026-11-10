package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.math.Vec3
import com.spacetraveler.predev.sky.render.BloomFilter
import com.spacetraveler.predev.sky.render.ImageBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 天球的**线性 HDR 画布**：负责"多层叠加到同一组像素"。
 *
 * ## 为什么不用 [ImageBuffer] 直接画
 *
 * `ImageBuffer` 的语义是"同一像素多次采样后求平均"。天球是多层合成的：
 * 弥散光要对超采样求平均，星点与远景星系要**加法叠加**，尘埃要**乘法压暗**。
 * 把三种语义混在一个缓冲里，`addLight` 会被除进采样数（见 `ImageBuffer.addLight` 的注释），
 * 结果星点被平均掉一半。所以这里单独一个画布，最后一次性交给 `ImageBuffer` 做色调映射。
 *
 * ## 接缝
 *
 * 等距圆柱图左右是同一条经线，星点 / 星系贴片的 splat 必须跨接缝回绕，
 * 否则 u≈0 与 u≈1 处会出现一条"被切掉一半"的亮线。由 [horizontalWrap] 控制。
 *
 * @param width 像素宽
 * @param height 像素高
 * @param horizontalWrap 左右是否连通（等距圆柱 = true，立方体面 = false）
 */
class SkyImage(val width: Int, val height: Int, val horizontalWrap: Boolean) {

    /** 三通道交错，`[(y * width + x) * 3 + channel]`。 */
    private val pixels = DoubleArray(width * height * 3)

    init {
        require(width > 0 && height > 0) { "画布尺寸非法：${width}x$height" }
    }

    /** 加法写一个像素（越界忽略；接缝方向自动回绕）。 */
    fun add(x: Int, y: Int, red: Double, green: Double, blue: Double) {
        if (y !in 0 until height) return
        val wrapped = wrapX(x)
        if (wrapped < 0) return
        val index = (y * width + wrapped) * 3
        pixels[index] += red
        pixels[index + 1] += green
        pixels[index + 2] += blue
    }

    /** 加法写一个像素颜色。 */
    fun add(x: Int, y: Int, color: LinearColor) = add(x, y, color.r, color.g, color.b)

    /**
     * 加法高斯 splat（星点 / 星云 / 小星系）。
     *
     * 峰值按 `能量 / (2π σx σy)` 归一化：换分辨率、或靠近两极被拉宽时，
     * 单颗星的**总能量**不变（否则两极的星会突然变亮或变暗）。
     *
     * @param xPixels 中心列（可为小数）
     * @param yPixels 中心行
     * @param sigmaX 横向 σ（像素）：等距圆柱靠两极要除以 `cos(纬度)`
     * @param sigmaY 纵向 σ（像素）
     * @param energy 总能量（线性光 × 像素面积）
     */
    fun splatAdditive(
        xPixels: Double,
        yPixels: Double,
        sigmaX: Double,
        sigmaY: Double,
        energy: LinearColor,
    ) {
        if (energy.r <= 0.0 && energy.g <= 0.0 && energy.b <= 0.0) return
        val sx = max(0.34, sigmaX)
        val sy = max(0.34, sigmaY)
        val peak = 1.0 / (2.0 * PI * sx * sy)
        val radiusX = min(ceil(3.0 * sx).toInt(), width)
        val radiusY = ceil(3.0 * sy).toInt()
        val minY = max(0, floor(yPixels).toInt() - radiusY)
        val maxY = min(height - 1, floor(yPixels).toInt() + radiusY)
        if (minY > maxY) return
        val inverseTwoSigmaXSquared = 1.0 / (2.0 * sx * sx)
        val inverseTwoSigmaYSquared = 1.0 / (2.0 * sy * sy)
        val baseX = floor(xPixels).toInt()
        for (y in minY..maxY) {
            val deltaY = y + 0.5 - yPixels
            val weightY = exp(-deltaY * deltaY * inverseTwoSigmaYSquared)
            if (weightY < 1e-4) continue
            for (offsetX in -radiusX..radiusX) {
                val x = baseX + offsetX
                val deltaX = x + 0.5 - xPixels
                val weight = weightY * exp(-deltaX * deltaX * inverseTwoSigmaXSquared)
                if (weight < 1e-4) continue
                add(x, y, energy.r * peak * weight, energy.g * peak * weight, energy.b * peak * weight)
            }
        }
    }

    /**
     * 加法高斯 splat（**扩展天体**：星云 / 星团 / 小星系）。
     *
     * 与 [splatAdditive] 的区别是归一化方式：这里 **峰值 = 面亮度**，
     * 不按 1/(2πσ²) 归一化。所以同一个星云换个分辨率、或换个距离，
     * 面亮度不变（变大只是"占的像素变多"）——这符合直觉，也是 ADR-0003 的约定。
     *
     * @param peak 面亮度（线性光，直接写进像素）
     */
    fun splatExtended(
        xPixels: Double,
        yPixels: Double,
        sigmaX: Double,
        sigmaY: Double,
        peak: LinearColor,
    ) {
        if (peak.r <= 0.0 && peak.g <= 0.0 && peak.b <= 0.0) return
        val sx = max(0.34, sigmaX)
        val sy = max(0.34, sigmaY)
        val radiusX = min(ceil(3.0 * sx).toInt(), width)
        val radiusY = ceil(3.0 * sy).toInt()
        val minY = max(0, floor(yPixels).toInt() - radiusY)
        val maxY = min(height - 1, floor(yPixels).toInt() + radiusY)
        if (minY > maxY) return
        val inverseTwoSigmaXSquared = 1.0 / (2.0 * sx * sx)
        val inverseTwoSigmaYSquared = 1.0 / (2.0 * sy * sy)
        val baseX = floor(xPixels).toInt()
        for (y in minY..maxY) {
            val deltaY = y + 0.5 - yPixels
            val weightY = exp(-deltaY * deltaY * inverseTwoSigmaYSquared)
            if (weightY < 1e-4) continue
            for (offsetX in -radiusX..radiusX) {
                val x = baseX + offsetX
                val deltaX = x + 0.5 - xPixels
                val weight = weightY * exp(-deltaX * deltaX * inverseTwoSigmaXSquared)
                if (weight < 1e-4) continue
                add(x, y, peak.r * weight, peak.g * weight, peak.b * weight)
            }
        }
    }

    /**
     * 乘性压暗的高斯 splat（尘埃团块）。
     *
     * @param peakOpacity 中心挡掉的比例（0–1）
     * @param transmissionMap 可选的尘埃透射率图：同步压暗，星点层才知道"这里被挡住了"
     * @param minimumTransmission 透射率下限（与弥散光同一条下限）
     */
    fun splatAttenuate(
        xPixels: Double,
        yPixels: Double,
        sigmaX: Double,
        sigmaY: Double,
        peakOpacity: Double,
        transmissionMap: FloatArray? = null,
        minimumTransmission: Double = 0.05,
    ) {
        if (peakOpacity <= 0.0) return
        val sx = max(0.4, sigmaX)
        val sy = max(0.4, sigmaY)
        val radiusX = min(ceil(3.0 * sx).toInt(), width)
        val radiusY = ceil(3.0 * sy).toInt()
        val minY = max(0, floor(yPixels).toInt() - radiusY)
        val maxY = min(height - 1, floor(yPixels).toInt() + radiusY)
        if (minY > maxY) return
        val inverseTwoSigmaXSquared = 1.0 / (2.0 * sx * sx)
        val inverseTwoSigmaYSquared = 1.0 / (2.0 * sy * sy)
        val baseX = floor(xPixels).toInt()
        for (y in minY..maxY) {
            val deltaY = y + 0.5 - yPixels
            val weightY = exp(-deltaY * deltaY * inverseTwoSigmaYSquared)
            if (weightY < 1e-3) continue
            for (offsetX in -radiusX..radiusX) {
                val x = baseX + offsetX
                val deltaX = x + 0.5 - xPixels
                val weight = weightY * exp(-deltaX * deltaX * inverseTwoSigmaXSquared)
                if (weight < 1e-3) continue
                attenuate(x, y, peakOpacity * weight)
                if (transmissionMap != null) {
                    val wrappedX = wrapX(x)
                    if (wrappedX >= 0) {
                        val index = y * width + wrappedX
                        transmissionMap[index] =
                            (transmissionMap[index] * (1.0 - peakOpacity * weight))
                                .toFloat()
                                .coerceAtLeast(minimumTransmission.toFloat())
                    }
                }
            }
        }
    }

    /** 乘性压暗（尘埃团块用）；`opacity` = 挡掉的比例。 */
    fun attenuate(x: Int, y: Int, opacity: Double) {
        if (y !in 0 until height || opacity <= 0.0) return
        val wrapped = wrapX(x)
        if (wrapped < 0) return
        val index = (y * width + wrapped) * 3
        val factor = (1.0 - opacity).coerceIn(0.0, 1.0)
        pixels[index] *= factor
        pixels[index + 1] *= factor
        pixels[index + 2] *= factor
    }

    /** 读一个像素（已叠加的结果，未曝光 / 未色调映射）。接缝方向自动回绕。 */
    fun get(x: Int, y: Int): LinearColor {
        if (y !in 0 until height) return LinearColor.BLACK
        val wrapped = wrapX(x)
        if (wrapped < 0) return LinearColor.BLACK
        val index = (y * width + wrapped) * 3
        return LinearColor(pixels[index], pixels[index + 1], pixels[index + 2])
    }

    /** Rec.709 亮度。 */
    fun luminance(x: Int, y: Int): Double {
        if (y !in 0 until height) return 0.0
        val wrapped = wrapX(x)
        if (wrapped < 0) return 0.0
        val index = (y * width + wrapped) * 3
        return 0.2126 * pixels[index] + 0.7152 * pixels[index + 1] + 0.0722 * pixels[index + 2]
    }

    /** 全图平均亮度（线性），供日志与指标参考。 */
    fun meanLuminance(): Double {
        var sum = 0.0
        for (index in 0 until width * height) {
            sum += 0.2126 * pixels[index * 3] +
                0.7152 * pixels[index * 3 + 1] +
                0.0722 * pixels[index * 3 + 2]
        }
        return sum / (width * height)
    }

    /**
     * 就地叠一层屏幕空间泛光（[BloomFilter]）。
     *
     * 只在**高动态范围**上做：星点与核球的能量超过阈值才会外溢，尘埃与暗带不会。
     * 若在这里就压成 8 位，泛光会把整张图提亮成一团雾（这正是旧版"太糊"的一半原因）。
     *
     * @param strength 泛光强度（0 = 关闭）
     * @param threshold 阈值（线性亮度）
     */
    fun applyBloom(strength: Double, threshold: Double) {
        if (strength <= 0.0) return
        BloomFilter.apply(pixels, width, height, strength, threshold)
    }

    /**
     * 转成可写 PNG 的 [ImageBuffer]。
     *
     * @param exposure 整体曝光（乘在线性光上，再走 ACES + gamma）
     */
    fun toImageBuffer(exposure: Double = 1.0): ImageBuffer {
        val buffer = ImageBuffer(width, height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = (y * width + x) * 3
                buffer.set(
                    x,
                    y,
                    LinearColor(
                        pixels[index] * exposure,
                        pixels[index + 1] * exposure,
                        pixels[index + 2] * exposure,
                    ),
                )
            }
        }
        return buffer
    }

    /** 左右回绕；不连通时越界返回 -1（表示丢弃）。 */
    private fun wrapX(x: Int): Int = when {
        x in 0 until width -> x
        horizontalWrap -> ((x % width) + width) % width
        else -> -1
    }

    companion object {

        /**
         * 星点 PSF 的 σ（像素）。
         *
         * 与 `GalaxySceneRenderer.STAR_PSF_SIGMA_PIXELS` 同一个值：同一台"望远镜"里，
         * 天球上的星与星系外景里的星必须一样锐利，否则两套资产拼在一起会露馅。
         * 0.62 ≈ 一个半像素宽：既保证单颗星至少点亮一个像素（σ < 0.5 会随亚像素位置闪烁），
         * 又不会把相邻两颗星糊成一片。
         */
        const val STAR_PSF_SIGMA_PIXELS = 0.62
    }
}

/**
 * 天球投影：`像素 ↔ 方向`，以及"一个角尺寸对应多少像素"。
 *
 * 两个实现：等距圆柱（母图）与立方体单面（运行时 cube map）。
 * 星点与星系贴片都用这里给出的**各向异性**像素尺度做 splat——
 * 等距圆柱在两极会把点拉成横线，立方体面在角上会把点缩小，这些都不是"风格"，
 * 是投影本身的性质，必须补回来。
 */
interface SkyProjection {

    val width: Int
    val height: Int

    /** 等距圆柱的左右边界是否连通。 */
    val horizontalWrap: Boolean

    /** 像素中心（可为小数，用于抖动与超采样）对应的方向。 */
    fun directionFor(xPixels: Double, yPixels: Double): Vec3

    /** 方向对应的像素坐标（可能越界；调用方自行判断可见性）。 */
    fun pixelFor(direction: Vec3): Pair<Double, Double>

    /**
     * 该方向上一弧度对应多少像素（x, y）。
     *
     * 用途：把角尺寸（星云半径 / 星系角径）换算成高斯 σ，
     * 以及等距圆柱两极的横向拉伸补偿。
     */
    fun pixelsPerRadian(direction: Vec3): Pair<Double, Double>

    /** 投影中心处的"一弧度 = 多少像素"，作为星点 PSF 的基准。 */
    val basePixelsPerRadian: Double
}

/** 等距圆柱投影（2:1 母图）。方向约定见 [SkyRenderer]。 */
class EquirectProjection(override val width: Int, override val height: Int) : SkyProjection {

    override val horizontalWrap: Boolean = true

    override val basePixelsPerRadian: Double = width / (2.0 * PI)

    override fun directionFor(xPixels: Double, yPixels: Double): Vec3 =
        SkyRenderer.directionForEquirect(xPixels / width, yPixels / height)

    override fun pixelFor(direction: Vec3): Pair<Double, Double> {
        val (u, v) = SkyRenderer.equirectUv(direction)
        return Pair(u * width, v * height)
    }

    override fun pixelsPerRadian(direction: Vec3): Pair<Double, Double> {
        val normalized = direction.normalized()
        val latitude = kotlin.math.asin(normalized.y.coerceIn(-1.0, 1.0))
        // 横向：整个圆周 width 像素铺 2π；纬度高时同样的角度只占更少像素，
        // 所以要除以 cos(纬度) 才能得到"这个位置上 1 弧度占多少像素"。
        val cosLatitude = max(0.02, cos(latitude))
        val horizontal = width / (2.0 * PI) / cosLatitude
        val vertical = height / PI
        return Pair(horizontal, vertical)
    }
}

/** 立方体单面投影（90° 视场）：`s/t ∈ [-1,1]`。 */
class CubeFaceProjection(
    override val width: Int,
    private val face: SkyRenderer.CubeFace,
    private val tanHalfFov: Double = 1.0,
) : SkyProjection {

    override val height: Int = width

    override val horizontalWrap: Boolean = false

    override val basePixelsPerRadian: Double = width / (2.0 * tanHalfFov)

    /** 面的三轴基：`right = faceUp × forward`，`up = forward × right`。 */
    private val right: Vec3 = face.faceUp.cross(face.forward).normalized()
    private val up: Vec3 = face.forward.cross(right).normalized()

    override fun directionFor(xPixels: Double, yPixels: Double): Vec3 {
        // 像素中心：x ∈ [0, width) → s ∈ [-1, 1]；y 向下 → t 向上。
        val s = (2.0 * xPixels / width - 1.0) * tanHalfFov
        val t = (1.0 - 2.0 * yPixels / width) * tanHalfFov
        return (face.forward + right * s + up * t).normalized()
    }

    override fun pixelFor(direction: Vec3): Pair<Double, Double> {
        val depth = direction.dot(face.forward)
        // 不在本面朝向内（含背面）：返回 NaN，让调用方跳过。
        // 不判这一条的话，"背后的星系"会因为 depth→0 得到爆掉的 s/t，
        // 进而被当成一颗几十万像素的贴片（实测 2.9° 的星系算出 21355 px）。
        if (depth <= 1e-6) return Pair(Double.NaN, Double.NaN)
        val s = direction.dot(right) / depth / tanHalfFov
        val t = direction.dot(up) / depth / tanHalfFov
        if (abs(s) > 1.02 || abs(t) > 1.02) return Pair(Double.NaN, Double.NaN)
        return Pair((s + 1.0) * 0.5 * width - 0.5, (1.0 - t) * 0.5 * width - 0.5)
    }

    override fun pixelsPerRadian(direction: Vec3): Pair<Double, Double> {
        val depth = direction.dot(face.forward)
        if (depth < 1e-3) return Pair(basePixelsPerRadian, basePixelsPerRadian)
        val s = direction.dot(right) / depth / tanHalfFov
        val t = direction.dot(up) / depth / tanHalfFov
        val sumSquares = s * s + t * t
        val scale = width / 2.0
        // 中心投影的角尺度：ds 方向的角增量 = √(1+t²)/(1+s²+t²) · ds。
        val horizontal = scale * (1.0 + sumSquares) / sqrt(1.0 + t * t) / tanHalfFov
        val vertical = scale * (1.0 + sumSquares) / sqrt(1.0 + s * s) / tanHalfFov
        return Pair(horizontal, vertical)
    }
}
