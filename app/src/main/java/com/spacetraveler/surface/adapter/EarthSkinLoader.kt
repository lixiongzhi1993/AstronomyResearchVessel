package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.spacetraveler.skin.EarthSkin

/**
 * 把 `assets/earth/` 下烘好的真实地球皮肤读成 [EarthSkin]。
 *
 * ## 为什么在适配层
 *
 * `EarthSkin` 是纯数据 + 纯函数（`com.spacetraveler.skin`，不依赖任何平台类型），
 * 而这里要碰 `Context` / `BitmapFactory` / 贴图池。领域层不认识 `Context`
 * （`modular-decoupling.mdc`），所以"读哪张图、按什么采样率解"只能在适配层决定。
 *
 * ## 为什么要 `inSampleSize = 2`
 *
 * 资产里的反照率是 4096×2048。按 2048×1024 解码：
 * - 像素数 8.4 M → 2.1 M，Java 堆从 33 MB 降到 8 MB（模拟器的池子很小，见 KB C30）；
 * - 2.2° 的代理顶点间距在 2048 宽上仍有 12.5 个纹素，**肉眼无差**；
 * - GPU 侧的逐像素皮肤会另用全尺寸贴图（`setBaseColorTexture`），不受这里影响。
 *
 * ## 降级
 *
 * 资源缺失 / 解码失败 / 尺寸不符 → 返回 `null`，调用方退回程序化色板（旧行为）。
 * **不允许**抛出去：地球皮肤只是外观升级，没有它也必须能飞能落地。
 */
object EarthSkinLoader {

    private const val TAG = "EARTH-SKIN"

    /** 反照率资产（`tools/earth/bake_earth.py` 产出，4096×2048 PNG）。 */
    const val ALBEDO_ASSET = "earth/albedo_4096.png"

    /** 高程资产（同脚本产出，2048×1024 灰度 PNG）。 */
    const val HEIGHT_ASSET = "earth/height_2048.png"

    /** 反照率的解码降采样倍率：2 ⇒ 2048×1024（理由见类注释）。 */
    private const val ALBEDO_SAMPLE_SIZE = 2
    /** 进程内只解一次：8 MB 的像素数组没有理由每次进行星系都重读。 */
    private var cached: EarthSkin? = null

    /** 上一次失败的原因（只用于日志与调试面板，`null` = 没失败过）。 */
    var lastFailure: String? = null
        private set

    /**
     * 取地球皮肤；失败返回 `null`（并记日志）。
     *
     * @param context 任意 Context（内部只用 `assets`，不会持有它）
     */
    fun load(context: Context): EarthSkin? {
        cached?.let { return it }
        return runCatching { decode(context) }
            .onFailure {
                lastFailure = it.message ?: it::class.java.simpleName
                Log.w(TAG, "EARTH-SKIN: 真实地球皮肤加载失败 -> $lastFailure（退回程序化色板）")
            }
            .getOrNull()
            ?.also {
                cached = it
                Log.i(
                    TAG,
                    "EARTH-SKIN: 已加载真实地球皮肤 ${it.albedoWidth}×${it.albedoHeight} · " +
                        "${it.levelCount} 级 mip · 高程 ${it.heightWidth}×${it.heightHeight}",
                )
            }
    }

    /** 清掉进程缓存（调试 / 单测需要重新加载时用）。 */
    fun clearCache() {
        cached = null
        lastFailure = null
    }

    /** 真正做解码的一步，拆出来便于失败时定位是"哪个资产坏了"。 */
    private fun decode(context: Context): EarthSkin {
        val albedo = decodeAlbedo(context)
        val height = decodeHeight(context)
        return EarthSkin.decode(
            albedoArgb = albedo.pixels,
            albedoWidth = albedo.width,
            albedoHeight = albedo.height,
            heightGray = height.gray,
            heightWidth = height.width,
            heightHeight = height.height,
        )
    }

    /** 反照率：JPEG → `IntArray(0xRRGGBB)`。 */
    private fun decodeAlbedo(context: Context): BitmapPixels {
        val options =
            BitmapFactory.Options().apply {
                inSampleSize = ALBEDO_SAMPLE_SIZE
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        val bitmap =
            context.assets.open(ALBEDO_ASSET).use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: error("反照率解码失败：$ALBEDO_ASSET")
        return try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            // 只留 RGB：`EarthSkin` 不关心 alpha，留 ARGB 会让 mip 平均把透明像素算进来
            for (index in pixels.indices) pixels[index] = pixels[index] and 0xFFFFFF
            BitmapPixels(pixels, bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    /** 高程：灰度 PNG → `ByteArray`（取红通道；灰度图三通道相同）。 */
    private fun decodeHeight(context: Context): GrayPixels {
        // 先读尺寸再按需要降采样：资产的 2048×1024 已经是目标尺寸，不缩放。
        val bitmap =
            context.assets.open(HEIGHT_ASSET).use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: error("高程解码失败：$HEIGHT_ASSET")
        return try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val gray = ByteArray(pixels.size)
            for (index in pixels.indices) {
                gray[index] = (pixels[index] and 0xFF).toByte()
            }
            GrayPixels(gray, bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    /** 反照率的解码结果（`IntArray` + 尺寸）。 */
    private class BitmapPixels(val pixels: IntArray, val width: Int, val height: Int)

    /** 高程的解码结果（灰度字节 + 尺寸）。 */
    private class GrayPixels(val gray: ByteArray, val width: Int, val height: Int)
}
