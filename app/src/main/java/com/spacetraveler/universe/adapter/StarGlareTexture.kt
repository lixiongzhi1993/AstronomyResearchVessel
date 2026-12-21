package com.spacetraveler.universe.adapter

import android.graphics.Bitmap
import android.util.Log
import com.spacetraveler.platform.perfTrace
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.universe.StarGlareOptics
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

private const val CENTRAL_GLARE_SIZE_PX = 192

/**
 * 亮核和散射晕共用的径向分布。内侧衰减快，外侧留柔和的尾光，边缘一阶连续。
 * 形状与增益由实时视向控制，纹理自身在任意方位的同一半径上都等亮。
 */
internal fun centralGlareIntensityAt(dx: Float, dy: Float): Float {
    val r2 = dx * dx + dy * dy
    if (r2 >= 1f) return 0f
    val h = StarGlareOptics.HALF_LIGHT_RADIUS
    val q = r2 / (h * h)
    val edge = 1f - r2
    return (0.52f * exp(-0.75f * q) + 0.48f / (1f + 0.62f * q)) * edge * edge
}

/**
 * 生成星点**晕圈**用的径向衰减贴图。
 *
 * ## 为什么需要这张图
 *
 * 真实亮星的光晕来自 PSF（点扩散函数）的"幂律裙"：一个很亮的小核心，
 * 外面跟着一段按 `1/r²` 量级衰减的散射能量。本平台没有后期处理
 * （见 `docs/design/universe-visuals.md` §1.1），做不出全屏 glare，
 * 只能用"每颗星自带一圈更大的加法四边形"来近似。
 *
 * 如果这个四边形用恒定颜色，屏幕上就是一个**硬边方块**；
 * 所以必须给它一张中心亮、边缘归零的贴图。这张图就是那个衰减曲线。
 *
 * ## 形状
 *
 * `v(r) = 0.70·exp(−(r/0.10)²) + 0.30·(1−r)³`，再乘 `(1−r)` 让边缘严格归零。
 *
 * - 前一项是高斯核：保证中心 1–2 个像素足够亮；
 * - 后一项是幂律裙的粗糙近似：让过渡段是"慢慢淡下去"而不是线性斜坡；
 * - `(1−r)` 包络：四边形边界处必须为 0，否则会看到方框。
 *
 * ## 为什么把强度写在 RGB 而 alpha 恒为 255
 *
 * 加法混合下引擎按 `src×a + dst` 还是 `src + dst` 实现没有文档；把强度放进 RGB，
 * 两种实现的结果一致。副作用是这张图"整张不透明"，
 * 恰好也绕开了一个实测坑：**几乎全透明的位图 `TextureResource.create` 会报
 * `INVALID_CONTENT` 直接崩**（见 `UniverseStage.kt` 星空贴图处的注释）。
 *
 * @param sizePx 贴图边长（纹素）。64 足够：屏幕上晕圈只有 5–16 像素宽，
 *   更大的图只会多占显存，不会更平滑
 * @return GPU 贴图资源；调用方必须**缓存复用**（每调一次就多占一份显存）
 */
fun createStarGlareTexture(sizePx: Int = STAR_GLARE_TEXTURE_SIZE_PX): TextureResource =
    createGlareTexture(sizePx, central = false)

// 固定的中央恒星晕圈只保留一份像素（144 KiB），不在后台触碰场景与 SDK 资源。
private val centralPixels by lazy { glarePixels(CENTRAL_GLARE_SIZE_PX, central = true) }

internal fun prepareCentralGlarePixels() {
    centralPixels
}

internal fun glarePixels(sizePx: Int, central: Boolean): IntArray {
    val pixels = IntArray(sizePx * sizePx)
    val center = (sizePx - 1) * 0.5f
    val invCenter = 1f / center

    for (y in 0 until sizePx) {
        val dy = (y - center) * invCenter
        for (x in 0 until sizePx) {
            val dx = (x - center) * invCenter
            val value = if (central) {
                // 位图按 sRGB 采样，先编码线性光强以保住窄星芒与柔光的暗端。
                val light = centralGlareIntensityAt(dx, dy)
                if (light <= 0.0031308f) 12.92f * light else 1.055f * light.pow(1f / 2.4f) - 0.055f
            } else {
                glareIntensityAt(sqrt(dx * dx + dy * dy))
            }
            val level = (value * 255f).toInt().coerceIn(0, 255)
            // alpha 固定 255：强度全在 RGB 里，理由见文件头
            pixels[y * sizePx + x] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
    return pixels
}

private fun createGlareTexture(sizePx: Int, central: Boolean): TextureResource {
    val pixels = perfTrace("ST/glarePixels") {
        if (central && sizePx == CENTRAL_GLARE_SIZE_PX) centralPixels else glarePixels(sizePx, central)
    }
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val texture = try {
        bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        perfTrace("ST/glareTexture") { TextureResource.create(bitmap) }
    } finally {
        bitmap.recycle()
    }
    Log.i(TAG_STAR_GLARE, "STAR-GLARE: 晕圈贴图 ${sizePx}x${sizePx} 已创建")
    return texture
}

/**
 * 全局共享的晕圈贴图。普通星点用 64² 的径向图，中央恒星的两层散射共用 192² 的无方向径向图。
 *
 * 所有舷窗共用一份：每调一次 `TextureResource.create` 就多占一份显存，
 * 而这张图内容永远相同。**首次取用必须在同一个线程完成**：`?:` 缓存不是线程安全的，
 * 并发调用会各自建一份。
 *
 * 线程**不要求**是渲染线程（KB C50：api-reference 无 `@MainThread`，实测后台创建可行）；
 * 限制在首次取用纯粹是成本 —— 模拟器单次 800–919 ms，不能每帧调。
 */
fun sharedStarGlareTexture(central: Boolean = false): TextureResource {
    val cached = if (central) cachedCentralGlareTexture else cachedStarGlareTexture
    if (cached != null && cached.valid) return cached
    val texture = if (central) createGlareTexture(CENTRAL_GLARE_SIZE_PX, central = true) else createStarGlareTexture()
    // 同一张图可能挂到多个材质，不能随第一间舱室释放。
    runCatching { texture.toGlobal() }
        .onFailure { Log.w(TAG_STAR_GLARE, "STAR-GLARE: 晕圈贴图转全局资源失败 -> ${it.message}") }
    if (central) cachedCentralGlareTexture = texture else cachedStarGlareTexture = texture
    return texture
}

private var cachedCentralGlareTexture: TextureResource? = null
private var cachedStarGlareTexture: TextureResource? = null

/**
 * 生成**星尘拖尾**用的条带贴图：沿长度方向均匀、横跨宽度方向软边。
 *
 * ## 为什么不能复用星点晕圈那张图
 *
 * 晕圈贴图是**点状**的（高斯核 σ=0.10 + `(1−r)³` 裙）：把 64×64 的径向衰减
 * 拉伸到一条 0.18 m × 甚至 130 屏幕像素长的四边形上，只有中间十几像素是亮的，
 * 两头几乎归零 —— 画面里看到的是"一个亮点"，不是"一条拖尾"，速度感会打折。
 *
 * ## 形状
 *
 * 沿长度（u）**恒定**：拖尾的"头亮尾暗"由顶点色承担（见 `universe/StarDustMesh`），
 * 贴图再叠一层端部衰减就变成两头都淡的短棒。
 *
 * 横跨宽度（v）：`w = 1 − d²`（`d` 是到中心线的归一化距离），再取三次方
 * `w³`。取三次方是因为一次方的"平顶"会让 5 像素宽的拖尾看起来像一根生硬的线，
 * 三次方后中间亮、两侧快速收窄，读起来是一个发光点被拉长。
 *
 * alpha 与星点晕圈一样固定 255、强度写在 RGB 里（加法混合下两种实现结果一致），
 * 同时也绕开"几乎全透明的位图注册不上"这个实测坑。
 *
 * @param sizePx 贴图边长（纹素）。64 足够：横向只跨 4–8 屏幕像素
 * @return GPU 贴图资源；调用方必须**缓存复用**
 */
fun createStarDustStreakTexture(sizePx: Int = STAR_DUST_TEXTURE_SIZE_PX): TextureResource {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(sizePx * sizePx)
    val invLast = 1f / (sizePx - 1).toFloat()
    for (y in 0 until sizePx) {
        // v 方向是"横跨宽度"；u 方向恒定，所以按行算一次就够
        val value = streakIntensityAt(y * invLast)
        val level = (value * 255f).toInt().coerceIn(0, 255)
        val packed = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        for (x in 0 until sizePx) {
            pixels[y * sizePx + x] = packed
        }
    }
    bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)

    val texture = TextureResource.create(bitmap)
    bitmap.recycle()
    Log.i(TAG_STAR_GLARE, "STAR-GLARE: 星尘拖尾贴图 ${sizePx}x${sizePx} 已创建")
    return texture
}

/**
 * 全局共享的星尘拖尾贴图（64×64，约 16 KB）。理由与 [sharedStarGlareTexture] 相同。
 */
fun sharedStarDustStreakTexture(): TextureResource =
    cachedStarDustStreakTexture?.takeIf { it.valid } ?: createStarDustStreakTexture().also { texture ->
        // 同上：星尘材质每扇窗各一份，贴图是共用的那一张（BUG-0115）
        runCatching { texture.toGlobal() }
            .onFailure { Log.w(TAG_STAR_GLARE, "STAR-GLARE: 星尘拖尾贴图转全局资源失败 -> ${it.message}") }
        cachedStarDustStreakTexture = texture
    }

/** 已缓存的星尘拖尾贴图；`toGlobal()` 过，常驻到进程结束。 */
private var cachedStarDustStreakTexture: TextureResource? = null

/**
 * 拖尾贴图在**横跨宽度**方向的强度（沿长度方向恒定）。
 *
 * 抽成函数是为了能单测形状（中间最亮、两侧归零、单调），不必等截图。
 *
 * @param normalizedWidth 横跨宽度的归一化位置：0 = 一侧边缘，0.5 = 中心线，1 = 另一侧边缘
 * @return 强度 0–1；越界值按 clamp 处理
 */
internal fun streakIntensityAt(normalizedWidth: Float): Float {
    val distance = (normalizedWidth * 2f - 1f).coerceIn(-1f, 1f)
    val window = 1f - distance * distance
    return (window * window * window).coerceIn(0f, 1f)
}

/** 星尘拖尾贴图边长（纹素）。 */
const val STAR_DUST_TEXTURE_SIZE_PX = 64


/**
 * 归一化半径 `r∈[0,1]` 处的光晕强度（0–1，中心为 1）。
 *
 * 抽成函数是为了能单测：形状参数改了之后可以直接比对采样值，
 * 不用每次都装到模拟器里看截图。
 *
 * @param radius 归一化半径（0 = 四边形中心，1 = 内切圆边界）
 * @return 强度；`radius ≥ 1` 时恒为 0
 */
internal fun glareIntensityAt(radius: Float): Float {
    if (radius >= 1f) return 0f
    val core = GLARE_CORE_WEIGHT * exp(-((radius / GLARE_CORE_SIGMA) * (radius / GLARE_CORE_SIGMA)))
    val skirt = GLARE_SKIRT_WEIGHT * (1f - radius).let { it * it * it }
    // 乘 (1−r) 保证边界严格归零，避免硬边方块
    return ((core + skirt) * (1f - radius)).coerceIn(0f, 1f)
}

private const val TAG_STAR_GLARE = "SpaceTraveler"

/** 晕圈贴图边长（纹素）。64 在 5–16 屏幕像素的尺寸下已经足够平滑。 */
const val STAR_GLARE_TEXTURE_SIZE_PX = 64

/** 高斯核的权重：中心总强度里"锐核"占多少。 */
private const val GLARE_CORE_WEIGHT = 0.70f

/** 高斯核的 σ（归一化半径单位）。0.10 ≈ 半径的 1/10 处衰减到 1/e。 */
private const val GLARE_CORE_SIGMA = 0.10f

/** 幂律裙的权重。与 [GLARE_CORE_WEIGHT] 之和为 1，保证中心值 = 1。 */
private const val GLARE_SKIRT_WEIGHT = 0.30f
