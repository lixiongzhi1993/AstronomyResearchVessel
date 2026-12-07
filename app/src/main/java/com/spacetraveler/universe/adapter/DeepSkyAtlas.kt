package com.spacetraveler.universe.adapter

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.universe.DEEP_SKY_ATLAS_HEIGHT_PX
import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.DEEP_SKY_ATLAS_WIDTH_PX
import com.spacetraveler.universe.DEEP_SKY_TILE_PX
import com.spacetraveler.universe.DeepSkyAtlasFile
import com.spacetraveler.universe.deepSkyTileChroma
import com.spacetraveler.universe.deepSkyTileIntensity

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
 * ## 为什么星系格走离线烘焙、其余格仍在 CPU 上算
 *
 * - 着色器：本平台的 `UnlitMaterial` 不支持自定义 shader（见 `docs/design/universe-visuals.md` §1.1），
 *   只能走固定管线，所以形状只能进贴图。
 * - 星系格（0–25）要的是"真正的星系"：三层结构（弥散光 / 尘埃 / 星点）由
 *   `GalaxyBake` 渲染（与贴脸模型、内部天球同一份配方）。一格 64 px 就要几百毫秒，
 *   26 格是**十几秒**——放进启动路径等于启动卡死，所以它随仓库以
 *   [DEEP_SKY_ATLAS_ASSET_NAME] 的形式携带，运行时只读一次 PNG。
 * - 其余 6 格（辉光 / 星团 / 星云）是解析函数画的，131 072 次求值 < 20 ms，
 *   而且它们**必须**留一条不用资产也能走的路径：资产缺失 / 版本不符时这里就是兜底。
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
 * 所有舷窗共用一份。**首次取用必须在同一个线程完成**：这里的 `?:` 缓存不是线程安全的，
 * 并发调用会各自 `create` 一份、多占显存。
 *
 * 线程**不要求**是渲染线程 —— 官方 api-reference 没有 `@MainThread`，2026-11-10 实测
 * 后台线程创建可行（KB C50）。限制在首次取用路径上纯粹是**成本**：模拟器单次 800–919 ms。
 *
 * ## 传 `context` 就用离线烘焙的那张
 *
 * 星系格是 `GalaxyBake` 真渲染出来的（见 [DEEP_SKY_ATLAS_ASSET_NAME]），
 * 装配期烘一次要十几秒，所以它随仓库携带着；运行时只是读一张 PNG。
 * 不传 `context`（JVM 单测 / 预览）或资产缺失时回退到解析函数现场生成 —— 两条路径布局、
 * UV、格号完全一致，所以"换成烘焙图集"不是一次视觉切换，只是同一批格换了更真实的图案。
 *
 * @param context 读 `assets/deepsky/` 用；为 `null` 时只用解析函数
 */
fun sharedDeepSkyAtlasTexture(context: Context? = null): TextureResource =
    cachedDeepSkyAtlasTexture?.takeIf { it.valid } ?: (
        context?.let { loadBakedDeepSkyAtlasTexture(it) } ?: createDeepSkyAtlasTexture()
        ).also { texture ->
            // 进程级共用 ⇒ 必须钉成全局资源：它被交给每扇窗的深空层材质，材质释放时
            // 平台会连带关掉挂着的贴图（BUG-0112 实测），而缓存仍指着它（BUG-0115）
            runCatching { texture.toGlobal() }
                .onFailure { Log.w(TAG_DEEP_SKY_ATLAS, "深空形态图集转全局资源失败 -> ${it.message}") }
            cachedDeepSkyAtlasTexture = texture
        }

/**
 * 读离线烘焙的形态图集并注册成 GPU 贴图。
 *
 * 文件格式见 [DeepSkyAtlasFile]（裸 RGB，无 alpha）：这里读字节 → 解码 → 填进
 * `ARGB_8888` 位图（alpha 恒 255，加法混合下黑 = 什么都不加）。
 *
 * 失败一律返回 `null`（资产管理失误不该让整个星空起不来）：调用方回退到
 * [createDeepSkyAtlasTexture]，只多花约 20 ms 的 CPU 求值。
 *
 * 尺寸必须与解析版本**逐像素对齐**（[DEEP_SKY_ATLAS_WIDTH_PX] × [DEEP_SKY_ATLAS_HEIGHT_PX]）：
 * 图集是"一行 32 格"，任何一格错位都会让所有天体取到隔壁格的图案。
 *
 * @param context 应用上下文（只用来开 assets）
 * @return 注册好的贴图；文件缺失 / 解码失败 / 尺寸不符时为 `null`
 */
fun loadBakedDeepSkyAtlasTexture(context: Context): TextureResource? =
    runCatching {
            val bytes = context.assets.open(DEEP_SKY_ATLAS_ASSET_PATH).use { it.readBytes() }
            val pixels = DeepSkyAtlasFile.decode(bytes)
            if (pixels == null) {
                Log.w(
                    TAG_DEEP_SKY_ATLAS,
                    "DEEP-SKY: 烘焙图集 $DEEP_SKY_ATLAS_ASSET_PATH 解码失败（magic/版本/长度不符），回退解析图集",
                )
                return null
            }
            if (pixels.width != DEEP_SKY_ATLAS_WIDTH_PX || pixels.height != DEEP_SKY_ATLAS_HEIGHT_PX) {
                Log.w(
                    TAG_DEEP_SKY_ATLAS,
                    "DEEP-SKY: 烘焙图集尺寸 ${pixels.width}x${pixels.height} 与期望 " +
                        "${DEEP_SKY_ATLAS_WIDTH_PX}x$DEEP_SKY_ATLAS_HEIGHT_PX 不符，回退解析图集",
                )
                return null
            }
            val bitmap = Bitmap.createBitmap(pixels.width, pixels.height, Bitmap.Config.ARGB_8888)
            val argb = IntArray(pixels.width * pixels.height)
            for (index in argb.indices) {
                val offset = index * 3
                val red = pixels.rgb[offset].toInt() and 0xFF
                val green = pixels.rgb[offset + 1].toInt() and 0xFF
                val blue = pixels.rgb[offset + 2].toInt() and 0xFF
                argb[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
            bitmap.setPixels(argb, 0, pixels.width, 0, 0, pixels.width, pixels.height)
            try {
                TextureResource.create(bitmap)
            } finally {
                // 像素已在 GPU，留着的只是 0.5 MB 堆
                bitmap.recycle()
            }.also {
                Log.i(TAG_DEEP_SKY_ATLAS, "DEEP-SKY: 烘焙图集 $DEEP_SKY_ATLAS_ASSET_PATH 已注册")
            }
        }
        .onFailure { Log.w(TAG_DEEP_SKY_ATLAS, "DEEP-SKY: 烘焙图集读取失败 -> ${it.message}") }
        .getOrNull()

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

/**
 * 离线烘焙的形态图集**文件名**（写在 `assets/deepsky/` 下）。
 *
 * 生成方式见 `GalaxyAtlasBakeTest`：它用 `GalaxyBake` 把 26 个星系格真渲染出来，
 * 其余 6 格（辉光 / 星团 / 星云）走解析函数，再拼成与运行时同一布局的 2048×64 条带。
 * 运行时只读一次文件（格式见 [DeepSkyAtlasFile]），不再在启动时烘十几秒。
 */
const val DEEP_SKY_ATLAS_ASSET_NAME = "deep_sky_atlas.bin"

/** 离线形态图集在 assets 里的相对路径。 */
const val DEEP_SKY_ATLAS_ASSET_PATH = "deepsky/$DEEP_SKY_ATLAS_ASSET_NAME"

/** 半个纹素（位图坐标），用于 UV 内缩。 */
private const val UV_HALF_TEXEL = 0.5f
