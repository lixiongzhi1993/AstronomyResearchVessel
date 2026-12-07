package com.spacetraveler.surface.cloud

import com.spacetraveler.surface.CloudDeck
import com.spacetraveler.surface.CloudDomeShading
import com.spacetraveler.surface.CloudField
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.adapter.domeVertexElevationRad

/**
 * 地面天空**云贴图**（贴图云）：把云穹顶的"不透明度 + 相对亮度"烘进一张 RGBA 位图。
 *
 * ## 为什么要贴图，而不是顶点色
 *
 * 顶点色云穹顶的角分辨率由顶点数决定（128 × 96 段 ⇒ 方位 `2.8°/顶点`），
 * 云边只能靠线性插值糊过去；而真机上的**体积云着色器**（GPU 片元步进）虽然逐像素准确，
 * 却把整块 GPU 吃满（2026-12-06 真机实测：合成天空 + 体积云 `2.4 fps`，
 * 同一台机器、同一处地表、同样的地形，换成顶点色天空 + 无云是 `32.7 fps`）。
 *
 * 贴图正好补在两者之间：**逐像素细节**由一张预先烘好的位图给出，运行时只是
 * 一张球面网格 + 一次纹理采样 —— 没有体积步进，也没有几千片粒子。
 *
 * ## 通道约定（与顶点色路径完全一致）
 *
 * | 通道 | 量 | 含义 |
 * | --- | --- | --- |
 * | A | 不透明度（0–255） | 这条视线被云挡住的比例 |
 * | R / G / B | 相对亮度（[CloudDomeShading.SHADED_BRIGHTNESS_SHARE]–1） | 云顶亮、云底暗的自阴影 |
 *
 * 写在材质上时：屏幕结果 = `天空·(1−A) + 云基色·昼夜因子·RGB·A`。
 * 与顶点色版唯一的区别是"逐像素"而不是"逐顶点"。
 *
 * ## 行映射必须和网格一致
 *
 * 云的仰角**不是均匀铺的**（见 `domeVertexElevationRad`：0–12° 加密到 0.45°/行，
 * 天顶 3.6°/行）。网格顶点的 `v` 是"纬线序号 / 纬线段数"，所以位图的行也必须用
 * **同一套映射**取仰角，否则贴上去的云会沿仰角方向拉伸 / 压缩。
 * 这里取 [HEIGHT_ROW_MULTIPLIER] = 2：偶数行正好落在网格顶点的仰角上，奇数行取两行的
 * 中点（多给一倍的纵向细节，且不引入新的映射规则）。
 *
 * ## 为什么不做"等距柱状（整球经度纬度）"
 *
 * 那样贴图与网格的换基就变成两次（网格 → 天体经纬 → 贴图），换一个落点还要重新对齐
 * 接缝；而现在的本地 ENU 参数化里，`u` 就是方位角一圈、`v` 就是仰角一行，
 * 与 [cloudTextureDomeMeshModel] 的 `uv0` 逐位对应 —— 接缝不会出现，也不需要特殊处理。
 */
object CloudDomeTexture {

    /** 贴图默认宽度（像素）：`360° / 768 ≈ 0.47°/像素`，是顶点色路径（2.8°）的 6 倍。 */
    const val DEFAULT_WIDTH: Int = 768

    /**
     * 贴图行数相对"网格纬线段数"的倍数。
     *
     * 取 2 而不是更高：贴图成本与行数成正比（本机 JVM 实测单像素约 0.017 ms，
     * 768 × 193 约 3.4 s，真机后台烘一次可接受）；再翻倍收益已经落到云斑本身
     * 角尺度之下，白白让降落多等几秒。
     */
    const val HEIGHT_ROW_MULTIPLIER: Int = 2

    /**
     * 烘一张云贴图。
     *
     * @param widthPx 宽度（像素，必须 > 0）。列数对应方位角一整圈
     * @param meridianSegments 网格纬线段数（生产值 = `cloudDomeMeshModel` 的纬线段数）；
     *   贴图行数 = `meridianSegments × [HEIGHT_ROW_MULTIPLIER] + 1`
     * @param seed 天体种子（与 T2 / 顶点色路径同一个云场）
     * @param coverage 云量（与 T2 同一个值）
     * @param frame 落点当地 ENU 基（决定"天上这一片云是哪一片"）
     * @param deck 该天体的云带高度表
     * @param alphaShare 中高天不透明度份额（1.0 = 只画这一层；贴图路径默认 1.0，
     *   因为不再叠粒子层）
     * @return 烘好的位图与统计；`coverage ≤ 0` 时返回全透明位图（调用方照常能绑，
     *   只是看不见 —— 与"晴天"是同一种画面）
     */
    fun bake(
        widthPx: Int = DEFAULT_WIDTH,
        meridianSegments: Int,
        seed: Long,
        coverage: Double,
        frame: SurfaceFrame,
        deck: CloudDeck = CloudDeck.EARTH,
        alphaShare: Double = 1.0,
    ): CloudDomeTextureBake {
        require(widthPx > 0) { "云贴图宽度必须 > 0，收到 $widthPx" }
        require(meridianSegments > 0) { "纬线段数必须 > 0，收到 $meridianSegments" }
        val heightPx = meridianSegments * HEIGHT_ROW_MULTIPLIER + 1
        val pixels = IntArray(widthPx * heightPx)
        // 采样器与中间容器一次建好、逐像素复用（每个像素新建会多出十几万个短命对象）
        val sampler = CloudField.Sampler(seed, deck)
        val scratch = CloudDomeShading.Scratch()
        // 每一行的仰角只算一次（一行的所有像素共用同一个仰角）
        val rowElevations = rowElevations(meridianSegments, heightPx)
        var cloudyPixels = 0
        var maxAlpha = 0.0

        for (row in 0 until heightPx) {
            val elevation = rowElevations[row]
            // 行距：远云带的覆盖度面积平均要按**真实行距**取子样本（与顶点色路径同一口径）
            val elevationStep =
                when {
                    row + 1 < heightPx -> rowElevations[row + 1] - elevation
                    row > 0 -> elevation - rowElevations[row - 1]
                    else -> Math.toRadians(0.45)
                }
            // 像素中心对应的方位：`u = (column + 0.5) / width`，顶点侧 `u = parallel / segments`
            val share = CloudDomeShading.domeAlphaShare(elevation, alphaShare)
            for (column in 0 until widthPx) {
                val azimuth = Math.PI * 2.0 * (column + 0.5) / widthPx
                val hasCloud =
                    CloudDomeShading.sample(
                        sampler = sampler,
                        frame = frame,
                        elevationRad = elevation,
                        azimuthRad = azimuth,
                        coverage = coverage,
                        scratch = scratch,
                        // 贴图是"穹顶底图"的逐像素版本，档位与顶点色路径一致
                        band = CloudDomeShading.ElevationBand.FAR_BAND,
                        elevationStepRad = elevationStep,
                    )
                if (!hasCloud) {
                    // 晴空：alpha = 0（不混合）。RGB 仍写白，云边插值不会因为邻居是黑被拖暗
                    pixels[row * widthPx + column] = 0x00FFFFFF
                    continue
                }
                val opacity = (scratch.opacity * share).coerceIn(0.0, 1.0)
                if (opacity <= MIN_OPACITY_TO_STORE) {
                    pixels[row * widthPx + column] = 0x00FFFFFF
                    continue
                }
                val brightness = scratch.brightness.coerceIn(0.0, 1.0)
                val channel = (brightness * 255.0 + 0.5).toInt().coerceIn(0, 255)
                val alpha = (opacity * 255.0 + 0.5).toInt().coerceIn(0, 255)
                pixels[row * widthPx + column] = (alpha shl 24) or (channel shl 16) or (channel shl 8) or channel
                cloudyPixels++
                if (opacity > maxAlpha) maxAlpha = opacity
            }
        }
        return CloudDomeTextureBake(
            widthPx = widthPx,
            heightPx = heightPx,
            argb = pixels,
            opaqueShare = cloudyPixels.toDouble() / pixels.size,
            maxAlpha = maxAlpha,
        )
    }

    /**
     * 第 `row` 行的仰角（弧度）：与网格顶点同一套映射（见 [domeVertexElevationRad]）。
     *
     * 偶数行落在网格顶点仰角上，奇数行取相邻两行的中点 —— 这样 `uv0.v = 行号 / 段数`
     * 时贴图与顶点**逐行对齐**，不会出现"贴图比网格高半行"的偏移。
     *
     * @param meridianSegments 网格纬线段数
     * @param row 行号（0..行数−1；0 = 天底、最后一行 = 天顶）
     * @param heightPx 行数（必须是 `meridianSegments × HEIGHT_ROW_MULTIPLIER + 1`）
     * @return 仰角（弧度，地平线以上为正）
     */
    fun rowElevationRad(meridianSegments: Int, row: Int, heightPx: Int): Double {
        val position = row.toDouble() * meridianSegments / (heightPx - 1)
        val lower = Math.floor(position).toInt().coerceIn(0, meridianSegments)
        val upper = (lower + 1).coerceAtMost(meridianSegments)
        val fraction = position - lower
        val lowerElevation = domeVertexElevationRad(lower, meridianSegments)
        if (fraction <= 0.0) return lowerElevation
        val upperElevation = domeVertexElevationRad(upper, meridianSegments)
        return lowerElevation + (upperElevation - lowerElevation) * fraction
    }

    /** 整张位图每一行的仰角（一次算好，烘焙内循环只查表）。 */
    private fun rowElevations(meridianSegments: Int, heightPx: Int): DoubleArray =
        DoubleArray(heightPx) { rowElevationRad(meridianSegments, it, heightPx) }

    /**
     * 低于这个不透明度的像素直接写全透明。
     *
     * 0.004 ≈ 1/255：8 位 alpha 已经存不出来，写进去反而会在云边留下一条"1 级灰"的脏边。
     */
    private const val MIN_OPACITY_TO_STORE = 0.004
}

/**
 * 一张烘好的云贴图。
 *
 * @param widthPx 宽度（像素）
 * @param heightPx 行数（= `纬线段数 × [CloudDomeTexture.HEIGHT_ROW_MULTIPLIER] + 1`）
 * @param argb 像素（**直通 alpha**，`0xAARRGGBB`：A = 不透明度、RGB = 相对亮度）
 * @param opaqueShare 有云像素的占比（0–1；诊断用："云真的烘出来了吗"）
 * @param maxAlpha 最大不透明度（0–1；诊断用）
 */
data class CloudDomeTextureBake(
    val widthPx: Int,
    val heightPx: Int,
    val argb: IntArray,
    val opaqueShare: Double,
    val maxAlpha: Double,
)
