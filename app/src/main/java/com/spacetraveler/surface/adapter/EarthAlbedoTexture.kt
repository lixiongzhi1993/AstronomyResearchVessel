package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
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

    /** 进程内唯一的一份贴图；`null` 且 [failed] 为 `false` 表示还没建。 */
    private var texture: TextureResource? = null

    /** 上次建件失败过（不再重试，避免每帧一次解码失败刷屏）。 */
    private var failed = false
    private val bitmaps = DeferredSurfaceBitmap(::decode)

    /**
     * 取（必要时先建）反照率贴图。
     *
     * @param context 任意 Context（只用来读 assets，不持有）
     * @return 贴图；失败返回 `null`（调用方降级到占位图）
     */
    fun texture(context: Context): TextureResource? = load(context, deferred = false)

    internal fun pollTexture(context: Context): TextureResource? = load(context, deferred = true)

    private fun load(context: Context, deferred: Boolean): TextureResource? {
        texture?.let { cached ->
            // 与 [EarthDemTexture] 同一条：平台随最后一个材质释放贴图（BUG-0199），
            // 句柄失效就重建，不许把死句柄继续发给材质。
            if (cached.valid) return cached
            runCatching { cached.close() }
            texture = null
        }
        if (failed) return null
        var builtWidth = 0
        var builtHeight = 0
        return runCatching {
            val flipped = if (deferred) bitmaps.poll(context) ?: return null else {
                bitmaps.clear()
                bitmaps.prepare(context)
            }
            builtWidth = flipped.width
            builtHeight = flipped.height
            val created = try {
                TextureResource.create(flipped)
            } finally {
                flipped.recycle()
            }
            // 进程级共用 ⇒ 必须钉成全局：不加这一句，上一件窗面材质释放时平台会连带
            // 关掉它（BUG-0199，与 `sharedBodyImpostorTexture` 同一条）。
            runCatching { created.toGlobal() }
                .onFailure { Log.w(TAG, "反照率贴图转全局资源失败 -> ${it.message}") }
            created
        }.onFailure {
            failed = true
            Log.w(TAG, "反照率贴图建件失败 -> ${it.javaClass.simpleName}: ${it.message}（降级为占位图）")
        }.getOrNull()
            ?.also {
                texture = it
                Log.i(TAG, "反照率贴图已建件 ${builtWidth}×${builtHeight}（写入 AlbedoImage_file）")
            }
    }

    /** 清掉缓存（调试 / 单测时重新加载；正常路径不需要）。 */
    fun clear() {
        bitmaps.clear()
        runCatching { texture?.close() }
        texture = null
        failed = false
    }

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
