package com.spacetraveler.universe

import android.graphics.Bitmap
import android.util.Log
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * 把 [GalaxySkyRadianceSource] 的视线采样烘成一张**赤道等距柱面**贴图。
 *
 * ## 两级分辨率（为什么不在输出分辨率上直接积分）
 *
 * 盘面、核球、尘埃带都是低频结构：在 512×256 上逐像素积 96 步是 12.6 M 次密度求值，
 * 而同样形状在 256×128 上只需要 3.1 M 次，双线性放大后肉眼无差异
 * （调研稿 §4.9 的推算）。所以：
 *
 * | 层 | 分辨率 | 内容 |
 * | --- | --- | --- |
 * | 包络 | [ENVELOPE_WIDTH_PX]×[ENVELOPE_HEIGHT_PX] | 密度场沿视线的积分（有文献出处） |
 * | 细节 | 输出分辨率 | 分形噪声乘在包络上（**生成的，不是观测**） |
 *
 * ## 与星点、深空层的关系（防双重计数）
 *
 * 这张贴图只含**弥散星光**：本轮不烘入分辨得开的亮星，也不与 HYG 星表叠加
 * （程序化档会关掉 HYG 层，见 `SkyProfile`）。所以当前不存在"同一份光算两遍"。
 * 亮星层是阶段 D 的下一步（调研稿 §4.8 的按星等切分），**不要**用 HYG 凑数 ——
 * 那张星表只在太阳附近成立。
 *
 * ## 亮度与颜色
 *
 * 贴图亮度由 [GalaxySkyRadianceSource.displayBrightness] 给（相对中心的辐射比开方），
 * 颜色由各星族的 B−V 混合 + 消光红化给。为了不出现"几乎全透明的位图
 * `TextureResource.create` 直接报 INVALID_CONTENT"，每个像素的 alpha 恒为 255，
 * 亮度写进 RGB。
 */

/** 包络宽度（像素）。见类注释的"两级分辨率"。 */
const val GALAXY_SKY_ENVELOPE_WIDTH_PX = 256

/** 包络高度（像素）。2:1 等距柱面。 */
const val GALAXY_SKY_ENVELOPE_HEIGHT_PX = 128

/** 程序化天图的默认输出宽度（像素）。2026-11-03：512→1024 提升观感，烘焙仍后台。 */
const val GALAXY_SKY_TEXTURE_WIDTH_PX = 1024

/** 程序化天图的默认输出高度（像素）。 */
const val GALAXY_SKY_TEXTURE_HEIGHT_PX = 512

/**
 * 细节层的基础频率（每弧度的格数）。
 *
 * 8 对应约 7° 一格的斑块：比银河带的宽度小一档，又比单个像素大得多，
 * 所以不会被双线性放大抹平。
 */
const val GALAXY_SKY_DETAIL_FREQUENCY = 8f

/** 细节层的调制幅度：0.30 表示最亮处 ±30%。 */
const val GALAXY_SKY_DETAIL_AMPLITUDE = 0.30f

/** 细节层的分形阶数。4 阶已到 512 宽贴图的像素极限。 */
const val GALAXY_SKY_DETAIL_OCTAVES = 4

/**
 * 全黑处的最低亮度。
 *
 * 0.015 是"能看出这是天空、不是漏光的黑洞"的下限；也是贴图注册
 * 需要的非全黑内容（与 [VoidSkyBackdrop] 不同，那里用纯黑是刻意的）。
 */
const val GALAXY_SKY_FLOOR = 0.015f

/**
 * 生成一张程序化天图。
 *
 * 调用方负责：
 * 1. **不要在主线程调用**（512×256 的实测成本见日志，估算 0.3–2 s）；
 * 2. 上传 GPU 后 `recycle()` 这张位图；
 * 3. 生成结果按 `galaxyId` 校验 —— 星系可能已经换了。
 *
 * @param source 该星系的天图来源（旧自研积分器 / 新积分器 + 底光，见 GalaxySkyRadianceSource）
 * @param widthPx 输出宽（建议 2:1）
 * @param heightPx 输出高
 * @return ARGB_8888 位图，alpha 恒为 255
 */
fun createGalaxySkyBitmap(
    source: GalaxySkyRadianceSource,
    widthPx: Int = GALAXY_SKY_TEXTURE_WIDTH_PX,
    heightPx: Int = GALAXY_SKY_TEXTURE_HEIGHT_PX,
    envelopeWidthPx: Int = GALAXY_SKY_ENVELOPE_WIDTH_PX,
    envelopeHeightPx: Int = GALAXY_SKY_ENVELOPE_HEIGHT_PX,
): Bitmap {
    require(widthPx > 0 && heightPx > 0) { "程序化天图尺寸必须为正：${widthPx}x$heightPx" }
    val startedAt = System.nanoTime()

    // ---- 第一遍：包络（低分辨率积分）----
    val envelopeWidth = envelopeWidthPx.coerceAtLeast(2)
    val envelopeHeight = envelopeHeightPx.coerceAtLeast(2)
    val brightnessGrid = FloatArray(envelopeWidth * envelopeHeight)
    val redGrid = FloatArray(envelopeWidth * envelopeHeight)
    val greenGrid = FloatArray(envelopeWidth * envelopeHeight)
    val blueGrid = FloatArray(envelopeWidth * envelopeHeight)
    var extinctionSum = 0f
    var extinctionPeak = 0f
    for (row in 0 until envelopeHeight) {
        // 等距柱面：v = 0 是北极（b = +90°），v = 1 是南极
        val latitudeDegrees = 90f - (row + 0.5f) * (180f / envelopeHeight)
        for (column in 0 until envelopeWidth) {
            // u = 0.5 对准银心（l = 0°），两侧各 180°
            val longitudeDegrees = (column + 0.5f) * (360f / envelopeWidth) - 180f
            val sample = source.sample(longitudeDegrees, latitudeDegrees)
            val index = row * envelopeWidth + column
            brightnessGrid[index] = source.displayBrightness(sample.radiance)
            redGrid[index] = sample.red
            greenGrid[index] = sample.green
            blueGrid[index] = sample.blue
            extinctionSum += sample.extinctionAv
            if (sample.extinctionAv > extinctionPeak) extinctionPeak = sample.extinctionAv
        }
    }
    // 分段计时：包络积分与细节放大的成本差 2 个数量级，合成一个数字查不出该优化哪一段。
    val envelopeElapsedMs = (System.nanoTime() - startedAt) / 1_000_000

    // ---- 第二遍：放大到输出分辨率 + 分形细节 ----
    val pixels = IntArray(widthPx * heightPx)
    for (row in 0 until heightPx) {
        val v = (row + 0.5f) / heightPx
        for (column in 0 until widthPx) {
            val u = (column + 0.5f) / widthPx
            val brightness = bilinear(brightnessGrid, envelopeWidth, envelopeHeight, u, v)
            val red = bilinear(redGrid, envelopeWidth, envelopeHeight, u, v)
            val green = bilinear(greenGrid, envelopeWidth, envelopeHeight, u, v)
            val blue = bilinear(blueGrid, envelopeWidth, envelopeHeight, u, v)

            // 细节只乘在**有光**的地方：全黑处加噪声会变成满天灰点
            val mask = (brightness / source.displayPeak).coerceIn(0f, 1f)
            val detail = (fractalNoise(u, v) - 0.5f) * 2f
            val modulated =
                (brightness * (1f + detail * GALAXY_SKY_DETAIL_AMPLITUDE * mask))
                    .coerceIn(GALAXY_SKY_FLOOR, 1f)
            val channel = (modulated * 255f).toInt().coerceIn(0, 255)
            val r = (red * channel).toInt().coerceIn(0, 255)
            val g = (green * channel).toInt().coerceIn(0, 255)
            val b = (blue * channel).toInt().coerceIn(0, 255)
            pixels[row * widthPx + column] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
    Log.i(
        TAG_GALAXY_SKY,
        "GALAXY-SKY: 天图已生成 ${widthPx}x${heightPx}" +
            " 来源=${source.describe()}" +
            " 平均消光=${"%.1f".format(extinctionSum / brightnessGrid.size)}mag" +
            " 峰值=${"%.1f".format(extinctionPeak)}mag" +
            " 包络(${envelopeWidth}x${envelopeHeight})=${envelopeElapsedMs}ms" +
            " 细节=${elapsedMs - envelopeElapsedMs}ms 合计=${elapsedMs}ms",
    )
    return bitmap
}

/**
 * 双线性采样包络网格（等距柱面）。
 *
 * @param grid 行优先的包络
 * @param width 包络宽
 * @param height 包络高
 * @param u 横向归一化坐标（0–1，自动环绕）
 * @param v 纵向归一化坐标（0–1，夹紧）
 */
private fun bilinear(grid: FloatArray, width: Int, height: Int, u: Float, v: Float): Float {
    val x = u * width - 0.5f
    val y = v * height - 0.5f
    val x0 = floor(x).toInt()
    val y0 = floor(y).toInt()
    val fx = x - x0
    val fy = y - y0
    val x1 = (x0 + 1).mod(width)
    val y1 = (y0 + 1).coerceIn(0, height - 1)
    val xa = x0.mod(width)
    val ya = y0.coerceIn(0, height - 1)
    val top = grid[ya * width + xa] * (1f - fx) + grid[ya * width + x1] * fx
    val bottom = grid[y1 * width + xa] * (1f - fx) + grid[y1 * width + x1] * fx
    return top * (1f - fy) + bottom * fy
}

/**
 * 球面上的分形值噪声（4 阶）。
 *
 * 用三维方向向量采样而不是 (u, v) 平面坐标：等距柱面在左右边界与两极会接缝，
 * 平面噪声在那两处会露出一条硬边。
 *
 * @param u 横向归一化坐标（0–1）
 * @param v 纵向归一化坐标（0–1）
 * @return 0–1 的噪声值
 */
private fun fractalNoise(u: Float, v: Float): Float {
    val longitude = (u - 0.5f) * 2f * PI.toFloat()
    val latitude = (0.5f - v) * PI.toFloat()
    val x = cos(latitude) * cos(longitude)
    val y = cos(latitude) * sin(longitude)
    val z = sin(latitude)
    var frequency = GALAXY_SKY_DETAIL_FREQUENCY
    var amplitude = 1f
    var sum = 0f
    var normalization = 0f
    for (octave in 0 until GALAXY_SKY_DETAIL_OCTAVES) {
        sum += valueNoise(x * frequency, y * frequency, z * frequency, octave) * amplitude
        normalization += amplitude
        frequency *= 2.03f
        amplitude *= 0.5f
    }
    return (sum / normalization).coerceIn(0f, 1f)
}

/**
 * 三维值噪声：格点上取哈希、内部三线性插值。
 *
 * @param x 采样坐标 x
 * @param y 采样坐标 y
 * @param z 采样坐标 z
 * @param octave 阶数（进哈希种子）
 * @return 0–1
 */
private fun valueNoise(x: Float, y: Float, z: Float, octave: Int): Float {
    val x0 = floor(x)
    val y0 = floor(y)
    val z0 = floor(z)
    val fx = smoothStep(x - x0)
    val fy = smoothStep(y - y0)
    val fz = smoothStep(z - z0)
    val ix = x0.toInt()
    val iy = y0.toInt()
    val iz = z0.toInt()
    val c000 = latticeValue(ix, iy, iz, octave)
    val c100 = latticeValue(ix + 1, iy, iz, octave)
    val c010 = latticeValue(ix, iy + 1, iz, octave)
    val c110 = latticeValue(ix + 1, iy + 1, iz, octave)
    val c001 = latticeValue(ix, iy, iz + 1, octave)
    val c101 = latticeValue(ix + 1, iy, iz + 1, octave)
    val c011 = latticeValue(ix, iy + 1, iz + 1, octave)
    val c111 = latticeValue(ix + 1, iy + 1, iz + 1, octave)
    val bottom = lerp(lerp(c000, c100, fx), lerp(c010, c110, fx), fy)
    val top = lerp(lerp(c001, c101, fx), lerp(c011, c111, fx), fy)
    return lerp(bottom, top, fz)
}

/** 三阶平滑插值曲线 `3t² − 2t³`：值噪声的 C¹ 连续性靠它。 */
private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)

/** 线性插值。 */
private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * 格点哈希 → 0–1。
 *
 * 用一排整数乘法与异或，不用 `Random`：噪声必须每像素可复算，
 * 而且这条路径在一次生成里会被调用几百万次，不能分配对象。
 *
 * @param x 格点 x
 * @param y 格点 y
 * @param z 格点 z
 * @param octave 阶数（混合进哈希，避免各阶噪声完全相同）
 */
private fun latticeValue(x: Int, y: Int, z: Int, octave: Int): Float {
    var hash = x * 374761393 + y * 668265263 + z * 2147483647 + octave * 1274126177
    hash = (hash xor (hash ushr 13)) * 1274126177
    return ((hash xor (hash ushr 16)) and 0x7FFFFFFF) / 2147483647f
}

/**
 * 两个方向的角距（度）。
 *
 * @param longitudeADegrees 方向 A 的经度（度）
 * @param latitudeADegrees 方向 A 的纬度（度）
 * @param longitudeBDegrees 方向 B 的经度（度）
 * @param latitudeBDegrees 方向 B 的纬度（度）
 */
fun skyAngleBetweenDegrees(
    longitudeADegrees: Float,
    latitudeADegrees: Float,
    longitudeBDegrees: Float,
    latitudeBDegrees: Float,
): Float {
    val la = Math.toRadians(longitudeADegrees.toDouble())
    val ba = Math.toRadians(latitudeADegrees.toDouble())
    val lb = Math.toRadians(longitudeBDegrees.toDouble())
    val bb = Math.toRadians(latitudeBDegrees.toDouble())
    val cosine =
        sin(ba) * sin(bb) + cos(ba) * cos(bb) * cos(la - lb)
    return Math.toDegrees(kotlin.math.acos(cosine.coerceIn(-1.0, 1.0))).toFloat()
}

/** 程序化天图的日志标签。 */
private const val TAG_GALAXY_SKY = "SpaceTraveler"
