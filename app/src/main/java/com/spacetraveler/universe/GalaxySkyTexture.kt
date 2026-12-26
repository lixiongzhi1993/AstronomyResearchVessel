package com.spacetraveler.universe

import android.graphics.Bitmap
import android.util.Log
import com.spacetraveler.universe.adapter.displayBrightness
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
 * 这张贴图含**两层来自同一模型的星**：
 *
 * 1. **弥散层**（包络）—— 未分辨星光的视线积分，就是那条银河带；
 * 2. **点层**（[SkyStarSpeckle]）—— 分辨得出的单颗星，位置跟着弥散层的亮度聚
 *    （[SkyStarPlacement]），所以"带上密、带外疏"与银河带同源于一颗星系模型。
 *
 * 两层在光度上不守恒（点层是额外加上的粒子），这是有意的：真实夜空里银河带上也叠着
 * 分得清的亮星，而"带外没有一颗星"反而不像真的。这里保证的是**位置与颜色同源**，
 * 不是光度守恒。
 *
 * 不与 HYG 星表叠加（程序化档会关掉 HYG 层，见 `SkyProfile`）：那张星表只在太阳附近成立，
 * 拿它凑数会让别的星系也长成"太阳附近那片天"。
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

/**
 * 程序化天图的默认输出宽度（像素）。
 *
 * 2026-12-06：1024 → 2048。负责人反馈"星光太粗"—— 1024 宽贴图上一个纹素是 0.35°，
 * 单颗星至少占 1 纹素，舷窗里就是一团软光；2048 与母星系全景同档
 * （那颗星在窗里约 2–3 像素，和"细密的星点"对得上）。
 *
 * 代价不在输出分辨率本身：银河带与星云是低频结构，按 [DETAIL_MAX_WIDTH_PX] 渲染再
 * 双线性放大；只有**星点**吃到 2048。2026-12-06 模拟器实测：整张 2048×1024 逐像素跑
 * 分形 + 星云要 10.2 s（星云网格 3.2 s 另计），而放大只多 0.3 s 量级。
 */
const val GALAXY_SKY_TEXTURE_WIDTH_PX = 2048

/**
 * 银河带 / 分形细节 / 星云的**最大渲染宽度**（像素）。
 *
 * 1024：分形细节最细的一阶约 0.9°，比 1024 宽贴图的一个纹素（0.35°）粗一倍以上，
 * 所以在这一档渲染不会丢结构；更宽的画布只是把同一份低频内容重算四倍。
 * 输出更宽时由 [upscaleBilinearArgb] 双线性放大 —— 星点仍然逐颗点在**输出**分辨率上，
 * 不会被放大成软团。
 */
const val DETAIL_MAX_WIDTH_PX = 1024

/** 程序化天图的默认输出高度（像素，与宽成 2:1）。 */
const val GALAXY_SKY_TEXTURE_HEIGHT_PX = 1024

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
 * ## 三层内容（2026-12-06 需求 3b 起）
 *
 * | 层 | 来源 | 分辨率 | 变化依据 |
 * | --- | --- | --- | --- |
 * | 银河带 / 核球 / 尘埃 | [GalaxySkyRadianceSource] 视线积分 | 包络 128×64/256×128 → 双线性 | 观察点位置（重烘） |
 * | **星云** | [SkyNebula] 域扭曲分形、[NebulaVolume] 前向积分与尘埃遮蔽 | 网格 512×256 → 双线性 | **只由星系 id 决定** |
 * | **星点** | [SkyStarSpeckle] + [SkyStarPlacement]（跟着带聚）+ 幂律亮度 | 默认使用独立几何层，仅诊断时可烘入贴图 | 只由星系 id 决定 |
 *
 * 后两层**与观察点无关**：玩家在盘内移动时天图会重烘，但星云与星点是同一片
 * （同一种子），所以窗外不会出现"云换了位置"。这也是需求 3b 里
 * "星云效果随高速飞行同步渐变"的答案：**它根本不该随飞行变化**，
 * 变化的是银河带（观察点变了）；任何剖面切换都走同一次白闪，
 * 不允许星云自己另做一套淡入淡出。完整口径见 [SkyNebulaOverlay] 类注释。
 *
 * @param source 该星系的天图来源（旧自研积分器 / 新积分器 + 底光，见 GalaxySkyRadianceSource）
 * @param widthPx 输出宽（建议 2:1）
 * @param heightPx 输出高
 * @param nebulaSeed 星云 / 星点种子（`SkyNebula.seedOf(galaxyId)`）；`0` = 不画这两层
 * @param starCount 星点数量；`0` = 不画星点
 * @param starField 星点采样权重表（[SkyStarPlacement.fieldOf]）：星点沿银河带聚；
 *   `null` = 球面均匀（只给没有星系模型的单测 / 调试用）
 * @return ARGB_8888 位图，alpha 恒为 255
 */
internal fun createGalaxySkyBitmap(
    source: GalaxySkyRadianceSource,
    widthPx: Int = GALAXY_SKY_TEXTURE_WIDTH_PX,
    heightPx: Int = GALAXY_SKY_TEXTURE_HEIGHT_PX,
    envelopeWidthPx: Int = GALAXY_SKY_ENVELOPE_WIDTH_PX,
    envelopeHeightPx: Int = GALAXY_SKY_ENVELOPE_HEIGHT_PX,
    nebulaSeed: Long = 0L,
    starCount: Int = 0,
    starField: SkyStarPlacement.Field? = null,
    buffers: SkyBakeBuffers? = null,
): Bitmap {
    val pixels = renderGalaxySkyPixels(
        source, widthPx, heightPx, envelopeWidthPx, envelopeHeightPx, nebulaSeed, starCount, starField,
        report = { Log.i(TAG_GALAXY_SKY, it) },
        buffers = buffers,
    )
    return Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
    }
}

// 生产尺寸固定，分形只依赖 UV。一次计算占 2 MiB；其它尺寸仍按需计算。
private var cachedDetail: FloatArray? = null

@Synchronized
private fun standardDetail(buffers: SkyBakeBuffers?): FloatArray {
    cachedDetail?.let { return it }
    return FloatArray(DETAIL_MAX_WIDTH_PX * (DETAIL_MAX_WIDTH_PX / 2)) { index ->
        if (index % DETAIL_MAX_WIDTH_PX == 0) buffers?.yieldIfBusy()
        val u = (index % DETAIL_MAX_WIDTH_PX + 0.5f) / DETAIL_MAX_WIDTH_PX
        val v = (index / DETAIL_MAX_WIDTH_PX + 0.5f) / (DETAIL_MAX_WIDTH_PX / 2)
        (fractalNoise(u, v) - 0.5f) * 2f
    }.also { cachedDetail = it }
}

/** 超预算时每约 2 ms 交出线程三倍时长。按射线检查，单条慢射线不会积累长时间欠账。 */
internal fun skyBakePauseNanos(elapsed: Long): Long =
    if (elapsed < 2_000_000L) 0L else 3L * elapsed.coerceAtMost(4_000_000L)

/** 仅供单个烘焙线程复用。Bitmap.setPixels 返回后不再引用这两个数组。 */
internal class SkyBakeBuffers(private val busy: () -> Boolean = { false }) {
    private var lastSlice = 0L

    /** 在持续超预算时把积分分片。保留全部射线和步数，每片最多休息 12ms，避免永久饿死。 */
    fun yieldIfBusy() {
        if (!busy()) {
            lastSlice = 0L
            return
        }
        val now = System.nanoTime()
        if (lastSlice == 0L) lastSlice = now
        val pause = skyBakePauseNanos(now - lastSlice)
        if (pause == 0L) return
        java.util.concurrent.locks.LockSupport.parkNanos(pause)
        lastSlice = System.nanoTime()
    }

    val detail = IntArray(DETAIL_MAX_WIDTH_PX * (DETAIL_MAX_WIDTH_PX / 2))
    val pixels = IntArray(GALAXY_SKY_TEXTURE_WIDTH_PX * GALAXY_SKY_TEXTURE_HEIGHT_PX)
}

/** 与设备共用的像素烘焙路径。分离平台位图分配，便于离线对照相同观察位置。 */
internal fun renderGalaxySkyPixels(
    source: GalaxySkyRadianceSource,
    widthPx: Int,
    heightPx: Int,
    envelopeWidthPx: Int,
    envelopeHeightPx: Int,
    nebulaSeed: Long,
    starCount: Int = 0,
    starField: SkyStarPlacement.Field? = null,
    gridOf: (Long) -> SkyNebulaOverlay.NebulaColorGrid = { SkyNebulaOverlay.gridOf(it) },
    report: ((String) -> Unit)? = null,
    buffers: SkyBakeBuffers? = null,
): IntArray {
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
            buffers?.yieldIfBusy()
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

    // ---- 第一遍半：星云（低分辨率网格，星云是低频结构）----
    // 种子为 0 表示"这张图不要星云"（调试 / 单测路径），跳过整段。
    // 网格由 `SkyNebulaOverlay` 按种子缓存：天图跟随重烘会用同一个种子反复取它。
    val nebulaGrid = if (nebulaSeed != 0L) gridOf(nebulaSeed) else null
    val nebulaElapsedMs = (System.nanoTime() - startedAt) / 1_000_000 - envelopeElapsedMs

    // ---- 第二遍：银河带 + 分形细节 + 星云，**在受限宽度上渲染** ----
    //
    // 这一遍每像素要跑 4 阶分形 + 星云颜色及透射率双线性采样，是整张图最贵的一段
    // （2026-12-06 模拟器实测：2048×1024 上 10.2 s，1024×512 上约 2.5 s）。
    // 但它的内容全是低频的：细节层最细一阶 ≈0.9°、星云网格每格 0.70°，
    // 都远大于 1024 宽贴图的一个纹素（0.35°）。所以在 [DETAIL_MAX_WIDTH_PX]
    // 这一档算一次，再双线性放大 —— 结构不丢，成本降到 1/4。
    //
    // **星点不跟着放大**：它们逐颗点在输出分辨率上（见第三遍），
    // "细密"正是靠这一点，放大星点会把它变回软团。
    val detailWidthPx = widthPx.coerceAtMost(DETAIL_MAX_WIDTH_PX)
    val detailHeightPx = (heightPx.toLong() * detailWidthPx / widthPx).toInt().coerceAtLeast(1)
    val noise = if (detailWidthPx == DETAIL_MAX_WIDTH_PX && detailHeightPx == DETAIL_MAX_WIDTH_PX / 2) {
        standardDetail(buffers)
    } else null
    val detailPixels = buffers?.detail?.takeIf { it.size == detailWidthPx * detailHeightPx }
        ?: IntArray(detailWidthPx * detailHeightPx)
    for (row in 0 until detailHeightPx) {
        buffers?.yieldIfBusy()
        val v = (row + 0.5f) / detailHeightPx
        for (column in 0 until detailWidthPx) {
            val u = (column + 0.5f) / detailWidthPx
            val brightness = bilinear(brightnessGrid, envelopeWidth, envelopeHeight, u, v)
            val red = bilinear(redGrid, envelopeWidth, envelopeHeight, u, v)
            val green = bilinear(greenGrid, envelopeWidth, envelopeHeight, u, v)
            val blue = bilinear(blueGrid, envelopeWidth, envelopeHeight, u, v)

            // 细节只乘在**有光**的地方：全黑处加噪声会变成满天灰点
            val mask = (brightness / source.displayPeak).coerceIn(0f, 1f)
            val detail = noise?.get(row * detailWidthPx + column) ?: ((fractalNoise(u, v) - 0.5f) * 2f)
            val modulated =
                (brightness * (1f + detail * GALAXY_SKY_DETAIL_AMPLITUDE * mask))
                    .coerceIn(GALAXY_SKY_FLOOR, 1f)
            var packed = if (nebulaGrid?.transmission != null) {
                NebulaVolume.diskArgb(modulated, red, green, blue)
            } else {
                val channel = (modulated * 255f).toInt().coerceIn(0, 255)
                (0xFF shl 24) or
                    ((red * channel).toInt().coerceIn(0, 255) shl 16) or
                    ((green * channel).toInt().coerceIn(0, 255) shl 8) or
                    (blue * channel).toInt().coerceIn(0, 255)
            }
            // 先衰减背景再加云层自发光。无体积层的网格沿用原有加法。
            if (nebulaGrid != null) {
                packed = SkyNebulaOverlay.compositeArgb(packed, u, v, nebulaGrid)
            }
            detailPixels[row * detailWidthPx + column] = packed
        }
    }
    val detailElapsedMs = (System.nanoTime() - startedAt) / 1_000_000 - envelopeElapsedMs - nebulaElapsedMs

    // ---- 第二遍半：放大到输出分辨率（只在输出比细节档更大时）----
    val pixels =
        if (detailWidthPx == widthPx && detailHeightPx == heightPx) {
            detailPixels
        } else {
            if (widthPx == detailWidthPx * 2 && heightPx == detailHeightPx * 2) {
                upscaleDouble(detailPixels, detailWidthPx, detailHeightPx, buffers?.pixels)
            } else {
                upscaleBilinearArgb(detailPixels, detailWidthPx, detailHeightPx, widthPx, heightPx)
            }
        }
    val upscaleElapsedMs =
        (System.nanoTime() - startedAt) / 1_000_000 - envelopeElapsedMs - nebulaElapsedMs - detailElapsedMs

    // ---- 第三遍：星点（逐颗点绘，亚像素高斯 + 亮星淡晕）----
    // 位置由 `starField` 给：跟着银河带聚（见 `SkyStarPlacement`），不是球面均匀。
    if (starCount > 0) {
        for (speck in SkyStarSpeckle.specks(nebulaSeed, starCount, starField)) {
            SkyStarSpeckle.stamp(pixels, widthPx, heightPx, speck)
        }
    }
    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
    report?.invoke(
        "GALAXY-SKY: 天图已生成 ${widthPx}x${heightPx}" +
            " 来源=${source.describe()}" +
            " 平均消光=${"%.1f".format(extinctionSum / brightnessGrid.size)}mag" +
            " 峰值=${"%.1f".format(extinctionPeak)}mag" +
            " 包络(${envelopeWidth}x${envelopeHeight})=${envelopeElapsedMs}ms" +
            " 星云(${if (nebulaGrid != null) "${SkyNebulaOverlay.GRID_WIDTH_PX}x${SkyNebulaOverlay.GRID_HEIGHT_PX}" else "关"})=${nebulaElapsedMs}ms" +
            " 细节(${detailWidthPx}x$detailHeightPx)=${detailElapsedMs}ms" +
            " 放大=${upscaleElapsedMs}ms" +
            " 星点=${if (starCount > 0) starCount else 0}" +
            " 合计=${elapsedMs}ms",
    )
    return pixels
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
 * 2× 放大的像素中心权重只有 1/4 与 3/4。相邻列复用纵向插值，
 * 以 16 为分母，末尾只截断一次。红蓝分开 16 位，相加最大 4080，不会串位。
 */
internal fun upscaleDouble(source: IntArray, width: Int, height: Int, reusable: IntArray? = null): IntArray {
    val stride = width * 2
    val target = reusable?.takeIf { it.size == source.size * 4 } ?: IntArray(source.size * 4)
    for (y in 0 until height * 2) {
        val a = ((y - 1) / 2) * width
        val b = ((y + 1) / 2).coerceAtMost(height - 1) * width
        val bottom = if (y % 2 == 0) 3 else 1
        val top = 4 - bottom
        val row = y * stride
        var rb = (source[a + width - 1] and 0xff00ff) * top + (source[b + width - 1] and 0xff00ff) * bottom
        var g = (source[a + width - 1] and 0xff00) * top + (source[b + width - 1] and 0xff00) * bottom
        for (x in 0 until width) {
            val rightRb = (source[a + x] and 0xff00ff) * top + (source[b + x] and 0xff00ff) * bottom
            val rightG = (source[a + x] and 0xff00) * top + (source[b + x] and 0xff00) * bottom
            val i = row + x * 2
            target[if (x == 0) row + stride - 1 else i - 1] =
                packWeighted(rb * 3 + rightRb, g * 3 + rightG)
            target[i] = packWeighted(rb + rightRb * 3, g + rightG * 3)
            rb = rightRb
            g = rightG
        }
    }
    return target
}

private fun packWeighted(rb: Int, g: Int): Int =
    (255 shl 24) or ((rb ushr 4) and 0xff00ff) or ((g ushr 4) and 0xff00)

/**
 * 把一张 ARGB 位图双线性放大到目标尺寸（横向环绕、纵向夹紧，与等距柱面同口径）。
 *
 * 用在"低频内容按 [DETAIL_MAX_WIDTH_PX] 渲染、再铺满输出分辨率"这一段：
 * 横向环绕保证左右接缝处不出现一条竖线，纵向夹紧保证两极不越界。
 *
 * @param source 源像素（行优先 ARGB）
 * @param sourceWidth 源宽
 * @param sourceHeight 源高
 * @param targetWidth 目标宽
 * @param targetHeight 目标高
 * @return 目标像素（新数组）
 */
internal fun upscaleBilinearArgb(
    source: IntArray,
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
): IntArray {
    val target = IntArray(targetWidth * targetHeight)
    val scaleX = sourceWidth.toFloat() / targetWidth
    val scaleY = sourceHeight.toFloat() / targetHeight
    for (row in 0 until targetHeight) {
        // 采样点对齐像素中心，避免整体半个纹素的平移
        val y = (row + 0.5f) * scaleY - 0.5f
        val y0 = floor(y).toInt()
        val fy = y - y0
        val topRow = y0.coerceIn(0, sourceHeight - 1) * sourceWidth
        val bottomRow = (y0 + 1).coerceIn(0, sourceHeight - 1) * sourceWidth
        val rowOffset = row * targetWidth
        for (column in 0 until targetWidth) {
            val x = (column + 0.5f) * scaleX - 0.5f
            val x0 = floor(x).toInt()
            val fx = x - x0
            val left = x0.mod(sourceWidth)
            val right = (x0 + 1).mod(sourceWidth)
            val topLeft = source[topRow + left]
            val topRight = source[topRow + right]
            val bottomLeft = source[bottomRow + left]
            val bottomRight = source[bottomRow + right]
            val red = lerpChannel(topLeft, topRight, bottomLeft, bottomRight, 16, fx, fy)
            val green = lerpChannel(topLeft, topRight, bottomLeft, bottomRight, 8, fx, fy)
            val blue = lerpChannel(topLeft, topRight, bottomLeft, bottomRight, 0, fx, fy)
            target[rowOffset + column] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }
    return target
}

/**
 * 双线性插值一个通道。
 *
 * @param topLeft 左上像素（ARGB）
 * @param topRight 右上像素
 * @param bottomLeft 左下像素
 * @param bottomRight 右下像素
 * @param shift 通道位移（红 16 / 绿 8 / 蓝 0）
 * @param fx 横向权重 0–1
 * @param fy 纵向权重 0–1
 * @return 0–255 的通道值
 */
private fun lerpChannel(
    topLeft: Int,
    topRight: Int,
    bottomLeft: Int,
    bottomRight: Int,
    shift: Int,
    fx: Float,
    fy: Float,
): Int {
    val top = ((topLeft shr shift) and 0xFF) * (1f - fx) + ((topRight shr shift) and 0xFF) * fx
    val bottom = ((bottomLeft shr shift) and 0xFF) * (1f - fx) + ((bottomRight shr shift) and 0xFF) * fx
    return (top * (1f - fy) + bottom * fy).toInt().coerceIn(0, 255)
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
