package com.spacetraveler.universe

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource

/**
 * 把 [deepSkyTileIntensity] 定义的 32 种形态烘成**一张单行图集**。
 *
 * ## RGB 里存什么
 *
 * 图集同时存**形状**与**色度**（2026-11-02 起，见 `DeepSkyTileColor.kt`）：
 *
 * | 像素 | RGB | 顶点色 |
 * | --- | --- | --- |
 * | 烘色的格（星系、四种星云） | 色度 × 强度 | 只给亮度（白 × 亮度） |
 * | 不烘色的格（弥散辉光、星团颗粒） | 灰阶强度 | 仍由类型 tint 带色度 |
 *
 * 这样做的原因：一个四边形只有 4 个顶点，顶点色只能表达"整块一个颜色"，
 * 而"核球偏红、旋臂偏蓝"是格内逐像素的差异，只能在烘贴图时写进去。
 *
 * ## 为什么在 CPU 上逐像素算，而不是用着色器 / 烘焙 PNG
 *
 * - 着色器：本平台的 `UnlitMaterial` 不支持自定义 shader（见 `docs/design/universe-visuals.md` §1.1），
 *   只能走固定管线，所以形状只能进贴图。
 * - 烘成 PNG 进 assets：多一份二进制资产、多一次解码（约 0.5 MB 位图），
 *   而且改一个参数就要重跑脚本、重新打包。CPU 生成只花约 131 072 次求值，
 *   实测在渲染线程首次加载时耗时 < 20 ms，与"读 PNG + 解码"同级。
 *
 * ## 尺寸与显存
 *
 * 2048×64 × 4 B = 0.5 MB。2068 个天体各建一张贴图会直接顶到显存上限，
 * 而一张图集只多一次纹理采样。
 *
 * ## 为什么是一行（而不是 8×4）
 *
 * 理由见 `DeepSkyAppearance.kt` 的头部注释：UV 的 `v` 方向约定没有文档，
 * 排成一行后 `v` 翻转只让格内图案上下镜像，**不会整行错位**到别的天体类型。
 *
 * @return GPU 贴图；调用方必须**缓存复用**（每调一次就多占 0.5 MB 显存）
 */
fun createDeepSkyAtlasTexture(): TextureResource {
    val width = DEEP_SKY_ATLAS_WIDTH_PX
    val height = DEEP_SKY_ATLAS_HEIGHT_PX
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(width * height)
    var nonEmptyTiles = 0

    for (tileIndex in 0 until DEEP_SKY_ATLAS_TILE_COUNT) {
        val originX = tileIndex * DEEP_SKY_TILE_PX
        var tileHasContent = false
        for (pixelY in 0 until DEEP_SKY_TILE_PX) {
            // 位图行号向下增、`ny` 向上增，所以这里反过来算
            val ny = 1f - (pixelY + 0.5f) / DEEP_SKY_TILE_PX * 2f
            val rowOffset = pixelY * width + originX
            for (pixelX in 0 until DEEP_SKY_TILE_PX) {
                val nx = (pixelX + 0.5f) / DEEP_SKY_TILE_PX * 2f - 1f
                val level = (deepSkyTileIntensity(tileIndex, nx, ny) * 255f).toInt().coerceIn(0, 255)
                if (level > 0) tileHasContent = true
                val chroma = deepSkyTileChroma(tileIndex, nx, ny)
                pixels[rowOffset + pixelX] =
                    if (chroma == null) {
                        // 不烘色的格：灰阶，色度由顶点色承担（alpha 固定 255、强度写进 RGB，
                        // 与星点晕圈同一约定，见 StarGlareTexture 文件头）
                        (0xFF shl 24) or (level shl 16) or (level shl 8) or level
                    } else {
                        // 烘色的格：色度 × 强度，逐通道
                        val red = (chroma.first * level).toInt().coerceIn(0, 255)
                        val green = (chroma.second * level).toInt().coerceIn(0, 255)
                        val blue = (chroma.third * level).toInt().coerceIn(0, 255)
                        (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                    }
            }
        }
        if (tileHasContent) nonEmptyTiles++
    }

    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    val texture = TextureResource.create(bitmap)
    // 上传后位图数据已在 GPU，留着只是白占 0.5 MB 堆内存
    bitmap.recycle()
    Log.i(
        TAG_DEEP_SKY_ATLAS,
        "DEEP-SKY: 形态图集 ${width}x${height} 已创建（$nonEmptyTiles/$DEEP_SKY_ATLAS_TILE_COUNT 格有内容）",
    )
    return texture
}

/**
 * 全局共享的形态图集（2048×64，约 0.5 MB）。
 *
 * 所有舷窗共用一份。**只允许在渲染线程首次取用**：`TextureResource.create`
 * 会注册 GPU 资源，跨线程不安全；取用后常驻到进程结束。
 */
fun sharedDeepSkyAtlasTexture(): TextureResource =
    cachedDeepSkyAtlasTexture ?: createDeepSkyAtlasTexture().also { cachedDeepSkyAtlasTexture = it }

/** 已缓存的图集；与星点晕圈贴图同一生命周期。 */
private var cachedDeepSkyAtlasTexture: TextureResource? = null

/**
 * 图集里一格的 UV 矩形。
 *
 * @property u0 左边缘的 `u`
 * @property v0 一条边（`v` 较小侧）的 `v`
 * @property u1 右边缘的 `u`
 * @property v1 另一条边（`v` 较大侧）的 `v`
 */
internal data class DeepSkyTileUvRect(
    val u0: Float,
    val v0: Float,
    val u1: Float,
    val v1: Float,
)

/**
 * 图集某一格的 UV 矩形，已向内缩半个纹素。
 *
 * 缩半个纹素是必须的：双线性采样会在格边界取到相邻格的颜色，
 * 不缩边时旋涡星系会带上一道来自隔壁"星团颗粒"的亮线。
 *
 * 因为图集只有一行，`v` 方向占满 `[0,1]`；`v` 的上下翻转不影响取到哪一格。
 *
 * @param tileIndex 图集格号（[deepSkyTileOf] 的输出）
 * @return 该格在 `[0,1]²` 里的 UV 矩形
 */
internal fun deepSkyTileUvRect(tileIndex: Int): DeepSkyTileUvRect {
    val insetX = UV_HALF_TEXEL / DEEP_SKY_ATLAS_WIDTH_PX
    val insetY = UV_HALF_TEXEL / DEEP_SKY_ATLAS_HEIGHT_PX
    val left = tileIndex * DEEP_SKY_TILE_PX.toFloat() / DEEP_SKY_ATLAS_WIDTH_PX + insetX
    val right = (tileIndex + 1) * DEEP_SKY_TILE_PX.toFloat() / DEEP_SKY_ATLAS_WIDTH_PX - insetX
    return DeepSkyTileUvRect(u0 = left, v0 = insetY, u1 = right, v1 = 1f - insetY)
}

private const val TAG_DEEP_SKY_ATLAS = "SpaceTraveler"

/** 半个纹素（位图坐标），用于 UV 内缩。 */
private const val UV_HALF_TEXEL = 0.5f
