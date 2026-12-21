package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.pico.spatial.core.ecs.resource.TextureResource

/**
 * 把 `assets/earth/albedo_4096.png` 变成一张**能写进材质参数**的贴图（P2-B4 / Gap 17b）。
 *
 * ## 与 [EarthDemTexture] 的分工
 *
 * - 高程图（灰度、2048×1024）→ `DemElevationImage` / 四向邻域，决定**形状**；
 * - 反照率图（彩色、4096×2048 源）→ `AlbedoImage`，决定 DEM 陆地**底色**。
 *
 * 两者必须分开绑：一个 image 节点只能采一张图（KB 06 §4.0.10），
 * 把高程当反照率用就是"整片大陆一片灰"，正是 BUG-0154 §10.6.6 的画面。
 *
 * ## 为什么按 `inSampleSize = 2` 下采样
 *
 * 源图 4096×2048 = 8.4 M 像素（ARGB 约 33 MB），与 [EarthSkinLoader] 读皮肤时同一份
 * 采样参数（`ALBEDO_SAMPLE_SIZE = 2`）。DEM uv 的纹素步长是按 2048 宽的等距柱状图算的
 * （`1/2048`、`1/1024`），落成 2048×1024 后**uv → 纹素**的映射与邻域采样一致；
 * 若保留 4096 宽，同一个 uv 会落在两个纹素之间，肉眼看到的是更细但**更糊**的插值。
 *
 * ## 降级
 *
 * 资产缺失 / 解码失败 / 贴图池满 → 返回 `null`，材质继续采 `.usda` 占位图
 * （`probeDemRamp.png` 的 8 条灰带），`debug 28` 一眼可判，窗面不会变黑也不会抛。
 */
object EarthAlbedoTexture {

    private const val TAG = "EARTH-ALBEDO-TEX"

    private val textures = DeferredSurfaceTexture(TAG, ::decode)

    /** 空间线程轮询，准备期间沿用已有画面。失效句柄自动重建。 */
    fun texture(context: Context): TextureResource? = textures.poll(context)

    internal fun pollTexture(context: Context): TextureResource? = texture(context)

    fun clear() = textures.clear()

    /**
     * 源图 4096×2048 的降采样倍数（→ 2048×1024）。
     *
     * 必须与 `EarthSkinLoader` 的 `ALBEDO_SAMPLE_SIZE` 相同：CPU 皮肤与 GPU 贴图取到的是
     * 同一份分辨率，A/B 对比时"颜色差异"才只来自算法而不是采样。
     */
    private const val ALBEDO_SAMPLE_SIZE = 2

    /**
     * 解码反照率图（`inSampleSize = 2` → 2048×1024）。
     *
     * 不用 `BitmapFactory.Options.inPreferredConfig` 强制 `RGB_565`：
     * SDK 的 `TextureResource.create` 吃 ARGB_8888，先降成 565 只会多一次拷贝与色带。
     */
    private fun decode(context: Context): Bitmap {
        val options = BitmapFactory.Options().apply {
            inSampleSize = ALBEDO_SAMPLE_SIZE
        }
        return context.assets.open(EarthSkinLoader.ALBEDO_ASSET).use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        } ?: error("反照率贴图解码失败：${EarthSkinLoader.ALBEDO_ASSET}")
    }

    /** 反照率贴图的宽（像素）：源 4096 按 `inSampleSize = 2` 下采样后的 2048。 */
    const val ALBEDO_TEXTURE_WIDTH = 2048

    /** 反照率贴图的高（像素）：4096×2048 下采样后 2048×1024。 */
    const val ALBEDO_TEXTURE_HEIGHT = 1024
}
