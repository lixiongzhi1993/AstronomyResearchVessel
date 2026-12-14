package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.debug.DEBUG_DEM_RAMP

/**
 * 把 `assets/earth/height_2048.png` 变成一张**能写进材质参数**的贴图（ADR-0024 §4 的 P2）。
 *
 * ## 为什么在适配层、为什么是进程级缓存
 *
 * 这张图是**静态资产**（地球高程，等距柱状 2048×1024 灰度），
 * 所有窗面、所有帧用的都是同一份；每次 `apply` 都 `create` 一张 8 MB 的
 * `TextureResource` 会把 SDK 的独立贴图池吃满（KB C30：池子满了 `create` 直接 NO_MEMORY）。
 * 所以这里按进程缓存一份，`EarthSkin` 那边重复读的是**另一条**通道（CPU 灰度字节数组），互不影响。
 *
 * ## 为什么用它而不是让材质采样 bundle 里的图
 *
 * 材质参数的名字是 `<image 节点名>_file`（KB 06 §4.0.10），运行期换图**不改采样器**
 * （`filtertype` / `addressmode` 来自 `.usda`）。这样 DEM 可以按天体换，
 * 而不必为每颗行星重新打包 bundle。
 *
 * ## 降级
 *
 * 资产缺失 / 解码失败 / 贴图池满 → 返回 `null`，材质继续采样 `.usda` 里的占位图
 * （8 条灰带，一眼能看出"贴图没进来"），不会抛、不会把窗面画黑。
 */
object EarthDemTexture {

    private const val TAG = "EARTH-DEM-TEX"

    /** 进程内唯一的一份贴图；`null` 且 [failed] 为 `false` 表示还没建。 */
    private var texture: TextureResource? = null

    /** 上次失败的原因（只用于日志与调试读数，`null` = 没失败过）。 */
    private var failed = false
    private val bitmaps = DeferredSurfaceBitmap(::decode)

    /**
     * 取（必要时先建）DEM 贴图。
     *
     * @param context 任意 Context（只用来读 assets，不持有）
     * @return 贴图；失败返回 `null`（调用方降级到占位图）
     */
    fun texture(context: Context): TextureResource? = load(context, deferred = false)

    internal fun pollTexture(context: Context): TextureResource? = load(context, deferred = true)

    private fun load(context: Context, deferred: Boolean): TextureResource? {
        texture?.let { cached ->
            // 平台会随"最后一个持有它的材质"一起回收贴图（BUG-0199 实测：同进程第二次
            // 进地表带时，七个端口全部抛 `closed TextureResource`，23 548 次）。句柄失效
            // 就不能再发出去，必须重建 —— 否则缓存会一直把死句柄喂给材质。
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
            // **必须钉成全局资源**：本对象是进程级单例，而材质释放时平台会连带关掉
            // 挂在它上面的贴图（与 `sharedBodyImpostorTexture` 同一条，BUG-0112/0115/0199）。
            // 少了这一句，第一次离开地表带就等于把这张贴图关掉，第二次进来必然抛。
            runCatching { created.toGlobal() }
                .onFailure { Log.w(TAG, "DEM 贴图转全局资源失败 -> ${it.message}") }
            created
        }.onFailure {
            failed = true
            Log.w(TAG, "DEM 贴图建件失败 -> ${it.javaClass.simpleName}: ${it.message}（降级为占位图）")
        }.getOrNull()
            ?.also {
                texture = it
                // 尺寸取实际位图（标定斜坡是 256×256），不要用恒定的 2048×1024 常量。
                Log.i(TAG, "DEM 贴图已建件 ${builtWidth}×${builtHeight}（写入 DemElevationImage_file）")
            }
    }

    /** 清掉缓存（调试 / 单测时重新加载；正常路径不需要）。 */
    fun clear() {
        bitmaps.clear()
        runCatching { texture?.close() }
        texture = null
        failed = false
    }

    /** 解码高程图：灰度 PNG 解成 ARGB 后三通道相同，着色器取 `.r` 即可。 */
    private fun decode(context: Context): Bitmap {
        if (DEBUG_DEM_RAMP) return rampBitmap()
        return context.assets.open(EarthSkinLoader.HEIGHT_ASSET).use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: error("高程贴图解码失败：${EarthSkinLoader.HEIGHT_ASSET}")
    }

    /**
     * 标定用的 256 级水平斜坡（见 [DEBUG_DEM_RAMP]）：第 x 列灰度 = x，所有行相同。
     *
     * 宽高都取 256 是为了让"列 = 灰度级"一一对应：窗内读到屏幕亮度即得一个采样列，
     * 也就反解出节点图那条链此刻算出的 `u`（见 ADR-0024 §13）。
     *
     * 2026-11-23 还试过一版 32×32 黑白棋盘（格边 8 px）用来分开「uv 恒定」与「采样塌到顶层 mip」：
     * 窗内整片 255（白）而不是 189（= 0.5），说明采样器没有塌 mip、uv 确实停在某个白格上。
     * 棋盘只给奇偶性、给不出绝对列号，所以正式版仍用斜坡。
     */
    private fun rampBitmap(): Bitmap {
        val size = 256
        val pixels = IntArray(size * size)
        for (row in 0 until size) {
            for (column in 0 until size) {
                val gray = column
                pixels[row * size + column] = 0xFF000000.toInt() or (gray shl 16) or (gray shl 8) or gray
            }
        }
        Log.i(TAG, "DEM 标定：使用 256 级灰阶斜坡（DEBUG_DEM_RAMP）")
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    /** 高程贴图的宽（像素）：与 `EarthSkin` 的 2048 同一张，纹素步长 1/2048 ≈ 0.18°。 */
    const val HEIGHT_TEXTURE_WIDTH = 2048

    /** 高程贴图的高（像素）。 */
    const val HEIGHT_TEXTURE_HEIGHT = 1024
}
