package com.spacetraveler.universe

import android.graphics.Bitmap
import com.pico.spatial.core.ecs.resource.TextureResource
import kotlin.math.pow

/**
 * 抵达行星系后画在窗外的**天体圆面**贴图（恒星 / 行星共用一张）。
 *
 * ## 为什么不能复用星点晕圈那张贴图（这是实测缺陷的修复）
 *
 * 星点晕圈贴图是**点状 PSF**：高斯核 `σ=0.10`、外层 `(1−r)³` 裙。把它的四边形
 * 放到 1.14° 半角（抵达时距中心天体 0.154 AU 的真实张角）上，亮核只剩半径的约 10%
 * —— 也就是 **0.1° 左右**，在窗面上和一颗普通星点没有区别；行星的 0.35° 下限
 * 更是直接缩到看不见。负责人 2026-11-01 的反馈「抵达星系团、退出跃迁后前方没有
 * 看到恒星天体」对应的就是这个现象：天体层确实装上了、日志 `天体=7` 也在，
 * 但画出来只有一个亮点，读不出"我停在恒星旁边"。
 *
 * 所以本贴图把四边形的一半留给**实心圆面**（带临边昏暗），另一半留给**外发光**：
 *
 * ```
 * v(r) = 1 − 0.30·(r/E)²         r ≤ 0.92E   （圆面内部，越靠边越暗）
 *       E → G 平滑过渡            0.92E < r < E
 *       G · (1 − t)²              E ≤ r ≤ 1    （外发光，t 从 0 到 1）
 * ```
 *
 * 其中 `E = 1 / BODY_HALO_SCALE` 是圆面占四边形的比例，`G` 是圆面边缘的发光强度。
 *
 * ## 为什么四边形要比物理张角大 [BODY_HALO_SCALE] 倍
 *
 * 圆面本身必须**正好等于物理张角**（`tan(半角) × 球半径`），否则恒星的大小就与
 * 距离脱钩了。而亮星外面两层光晕（大气散射 + 光学系统 PSF）远大于圆面本身，
 * 所以四边形按 [BODY_HALO_SCALE] 放大、把圆面画在中间对应比例的位置上。
 * 本文件只负责"四边形半径归一化后的强度曲线"，放大倍数由
 * `BodyImpostorMesh` 与 [BODY_HALO_SCALE] 一起消费。
 *
 * ## 强度写在 RGB、alpha 恒为 255（与星点 / 拖尾同一约定）
 *
 * 加法混合下引擎按 `src×a + dst` 还是 `src + dst` 实现没有文档，两种都成立需要
 * 强度进 RGB；顺带绕开"几乎全透明的位图 `TextureResource.create` 直接报
 * `INVALID_CONTENT`"这个实测坑（见 `StarGlareTexture.kt`）。
 *
 * @param sizePx 贴图边长（纹素）。64 足够：恒星圆面在窗面上 10–40 像素宽
 * @return GPU 贴图资源；调用方必须**缓存复用**（每调一次就多占一份显存）
 */
fun createBodyImpostorTexture(sizePx: Int = BODY_IMPOSTOR_TEXTURE_SIZE_PX): TextureResource {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(sizePx * sizePx)
    val center = (sizePx - 1) * 0.5f
    val invCenter = 1f / center
    for (y in 0 until sizePx) {
        val dy = (y - center) * invCenter
        for (x in 0 until sizePx) {
            val dx = (x - center) * invCenter
            // 归一化半径：中心 0、四边形边界 1（角上 √2 被 clamp 到 1 后归零）
            val radius = kotlin.math.sqrt(dx * dx + dy * dy)
            val level = (bodyImpostorIntensityAt(radius) * 255f).toInt().coerceIn(0, 255)
            pixels[y * sizePx + x] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
    bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)

    val texture = TextureResource.create(bitmap)
    // 上传完就回收：位图留在堆里只是白占内存
    bitmap.recycle()
    return texture
}

/**
 * 全局共享的天体圆面贴图（64×64，约 16 KB）。
 *
 * 所有舷窗、所有行星系共用一份：内容永远相同，而 `TextureResource.create`
 * 每调一次就多占一份显存。**只允许在渲染线程首次取用**（跨线程不安全）。
 */
fun sharedBodyImpostorTexture(): TextureResource =
    cachedBodyImpostorTexture ?: createBodyImpostorTexture().also { cachedBodyImpostorTexture = it }

/** 已缓存的天体贴图；取用后常驻到进程结束（与星点晕圈贴图同一生命周期）。 */
private var cachedBodyImpostorTexture: TextureResource? = null

/**
 * 归一化半径 `r∈[0,1]` 处的强度（0–1）：圆面为平台、边缘平滑落下、外侧是发光裙。
 *
 * 抽成纯函数是为了单测能直接断言形状（"圆面是不是真的占满物理半径"），
 * 不必等装到模拟器看截图（KB C20：空间层截图不可靠）。
 *
 * @param radius 归一化半径：0 = 四边形中心，1 = 四边形边界（圆面边界是 [DISC_EDGE_RATIO]）
 * @return 强度；`r ≥ 1` 时恒为 0（四边形边界必须归零，否则会看到方框）
 */
internal fun bodyImpostorIntensityAt(radius: Float): Float {
    if (radius >= 1f) return 0f
    val r = radius.coerceAtLeast(0f)
    val edge = DISC_EDGE_RATIO
    val rimStart = edge * RIM_START_SHARE
    if (r <= rimStart) {
        // 圆面内部：临边昏暗，读到的是"一个球面"而不是一张白纸
        val normalized = r / edge
        return (1f - LIMB_DARKENING * normalized * normalized).coerceIn(0f, 1f)
    }
    if (r < edge) {
        // 圆面边缘：从临边亮度平滑压到发光强度，占的角宽不到一个像素，但缺了会看到硬边
        val t = (r - rimStart) / (edge - rimStart)
        val smooth = t * t * (3f - 2f * t)
        val rimBrightness = 1f - LIMB_DARKENING * RIM_START_SHARE * RIM_START_SHARE
        return rimBrightness + (GLOW_EDGE_BRIGHTNESS - rimBrightness) * smooth
    }
    // 外侧发光：二次幂衰减，保证四分之一半径处仍看得出光晕、边界处严格归零
    val t = (r - edge) / (1f - edge)
    return (GLOW_EDGE_BRIGHTNESS * (1f - t).pow(2)).coerceIn(0f, 1f)
}

/** 天体四边形相对**物理角半径**的放大倍数：圆面 1 份 + 外侧发光 1.6 份。 */
const val BODY_HALO_SCALE = 2.6f

/** 圆面在四边形里的归一化半径（`1 / BODY_HALO_SCALE`）：圆面正好等于物理张角。 */
internal const val DISC_EDGE_RATIO = 1f / BODY_HALO_SCALE

/** 天体贴图边长（纹素）。圆面在窗面上 10–40 像素宽，64 已经足够平滑。 */
const val BODY_IMPOSTOR_TEXTURE_SIZE_PX = 64

/**
 * **实体圆面**贴图边长（纹素）：**256**。
 *
 * 为什么比旧的加法贴图大 4 倍：加法贴图只有「强度」一路信息，边界的软硬由亮度曲线决定；
 * 实体贴图多了一路 **alpha = 覆盖度**，而覆盖度的过渡带宽度是按纹素算的。
 * 圆面半径占四边形的 [DISC_EDGE_RATIO]（38.5%），64 纹素时圆面只有 24.6 纹素，
 * 临边过渡带（圆面半径的 [DISC_AA_BAND_SHARE]）只剩 2.5 纹素 —— 缩到屏幕上
 * 一个 20 像素的行星时，这条过渡带不足 1 像素，alpha 只能取到过渡带里的某一个值，
 * 边界于是随亚像素位置跳动，看起来就是**锯齿**。256 纹素下同一条过渡带有 10 纹素，
 * 缩小 5 倍后仍有 2 个屏幕像素，边缘是连续变化的。
 *
 * 代价：256×256 ARGB = 256 KB，全局共享一份（所有舷窗、所有天体共用）。
 */
const val BODY_DISC_TEXTURE_SIZE_PX = 256

/** 圆面内部的临边昏暗幅度：边缘亮度降到 `1 − 0.30 = 0.70`。 */
private const val LIMB_DARKENING = 0.30f

/** 临边过渡的起点（占圆面半径的比例）：最后 8% 用来把边缘平滑落到发光强度。 */
private const val RIM_START_SHARE = 0.92f

/** 圆面边缘处的发光强度（= 外发光裙的起点亮度）。 */
private const val GLOW_EDGE_BRIGHTNESS = 0.30f

/**
 * **实体圆面**贴图的 alpha 通道：归一化半径处的**覆盖度**（0–1）。
 *
 * ## 与 [bodyImpostorIntensityAt] 的分工
 *
 * 那个是"亮度"（加法层用，光源越亮越亮）；这个是"挡住了多少背景"。
 * 实体天体必须分两路：圆面内部 `alpha = 1`（完全挡住背后的星点），
 * 圆面边界上是 1 → [DISC_GLOW_ALPHA] 的平滑过渡（这一条过渡带就是抗锯齿），
 * 四边外是外发光裙。如果只把亮度写进 RGB、alpha 恒为 1，
 * 四边形会变成一块**实心方玻璃**——星点被挡住，但圆面外面也被挡住。
 *
 * ## 为什么边界不是 1 → 0 而 1 → [DISC_GLOW_ALPHA]
 *
 * 外发光裙需要一个非零起点，否则圆面边界外侧会出现一圈"透明的黑缝"，
 * 看起来像行星外面套了个环。所以覆盖度先落到裙的起点亮度，再由裙的曲线收到 0。
 *
 * 过渡带的宽度取圆面半径的 [DISC_AA_BAND_SHARE]（10%），**以物理半径为中心**：
 * 前一半在圆面内、后一半在圆面外，于是 alpha = 0.5 的等值线正好落在物理半径上，
 * 天体的视大小不会因为抗锯齿而缩水。
 *
 * @param radius 归一化半径：0 = 四边形中心，1 = 四边形边界（圆面边界是 [DISC_EDGE_RATIO]）
 * @return 覆盖度 0–1；`r ≥ 1` 恒为 0（四边形边界必须归零，否则会看到方框）
 */
internal fun bodyDiscCoverageAt(radius: Float): Float {
    if (radius >= 1f) return 0f
    val r = radius.coerceAtLeast(0f)
    val edge = DISC_EDGE_RATIO
    val halfBand = edge * DISC_AA_BAND_SHARE * 0.5f
    val innerEdge = edge - halfBand
    val outerEdge = edge + halfBand
    if (r <= innerEdge) return 1f
    if (r < outerEdge) {
        // smoothstep 而不是线性：线性斜坡在两端有可见的折角（Mach band），
        // 缩到屏幕上就是一圈发亮的细边
        val t = (r - innerEdge) / (outerEdge - innerEdge)
        val smooth = t * t * (3f - 2f * t)
        return 1f + (DISC_GLOW_ALPHA - 1f) * smooth
    }
    // 外发光裙：二次幂衰减，与加法贴图的裙同形（观感不改，只是改成 alpha over）
    val t = ((r - outerEdge) / (1f - outerEdge)).coerceIn(0f, 1f)
    return (DISC_GLOW_ALPHA * (1f - t) * (1f - t)).coerceIn(0f, 1f)
}

/**
 * **实体圆面**贴图的 RGB：归一化半径处的**自身亮度**（0–1，不含 alpha）。
 *
 * 圆面内部按临边昏暗降暗（读到的是球面而不是一张白纸），圆面外保持临边亮度 ——
 * 外发光的"暗"由 [bodyDiscCoverageAt] 的 alpha 承担，RGB 不该再暗一次，
 * 否则光晕会变成两层衰减、看起来像黑边。
 *
 * @param radius 归一化半径（同上）
 * @return 亮度 0–1
 */
internal fun bodyDiscBrightnessAt(radius: Float): Float {
    val edge = DISC_EDGE_RATIO
    val normalized = (radius.coerceAtLeast(0f) / edge).coerceAtMost(1f)
    return (1f - LIMB_DARKENING * normalized * normalized).coerceIn(0f, 1f)
}

/**
 * 生成**实体圆面**贴图（alpha 当覆盖度用，配 `BODY_SOLID_DRAW_STYLE`）。
 *
 * ## 每个纹素取 4×4 倍采样
 *
 * 覆盖度的过渡带只有圆面半径的 10%，在 256 纹素下是 10 纹素宽；
 * 逐纹素单点采样会让过渡带里出现**台阶**（相邻纹素跳 10% 覆盖度），
 * 缩小后在屏幕上是一条条同心细环。4×4 倍采样把每个纹素的值变成真正的面积平均，
 * 台阶消失。代价只是一次性的 256×256×16 ≈ 100 万次求值，换成帧率上的零。
 *
 * ## 为什么这张图可以带真 alpha
 *
 * 已知坑是"**几乎全透明**的位图 `TextureResource.create` 报 `INVALID_CONTENT`"
 * （见 `StarGlareTexture.kt`）。这张图不是"几乎全透明"：圆面内部是 alpha = 255，
 * 覆盖了整个图中心约 15% 的面积，与窗面贴图（未被地表命中的像素 alpha = 0 也照常注册）
 * 同一档。取用侧仍然保留了失败兜底（见 `PortholeSpace.attachBodyImpostorIfReady`）。
 *
 * @param sizePx 贴图边长（纹素）
 * @return GPU 贴图资源；调用方必须**缓存复用**
 */
fun createBodyDiscTexture(sizePx: Int = BODY_DISC_TEXTURE_SIZE_PX): TextureResource {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(sizePx * sizePx)
    val center = (sizePx - 1) * 0.5f
    val invCenter = 1f / center
    val invSamples = 1f / DISC_SUPERSAMPLE_GRID
    // 纹素内的采样点偏移（以纹素为单位）：0.125 / 0.375 / 0.625 / 0.875，即 4×4 的格心
    for (y in 0 until sizePx) {
        for (x in 0 until sizePx) {
            var coverageSum = 0f
            var brightnessSum = 0f
            for (sy in 0 until DISC_SUPERSAMPLE_GRID) {
                val sampleY = y + (sy + 0.5f) * invSamples
                val dy = (sampleY - center) * invCenter
                for (sx in 0 until DISC_SUPERSAMPLE_GRID) {
                    val sampleX = x + (sx + 0.5f) * invSamples
                    val dx = (sampleX - center) * invCenter
                    val radius = kotlin.math.sqrt(dx * dx + dy * dy)
                    coverageSum += bodyDiscCoverageAt(radius)
                    brightnessSum += bodyDiscBrightnessAt(radius)
                }
            }
            val sampleCount = (DISC_SUPERSAMPLE_GRID * DISC_SUPERSAMPLE_GRID).toFloat()
            val alpha = ((coverageSum / sampleCount) * 255f).toInt().coerceIn(0, 255)
            val level = ((brightnessSum / sampleCount) * 255f).toInt().coerceIn(0, 255)
            pixels[y * sizePx + x] = (alpha shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
    bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)

    val texture = TextureResource.create(bitmap)
    bitmap.recycle()
    return texture
}

/**
 * 全局共享的**实体圆面**贴图（256×256，约 256 KB）。
 *
 * 理由同 [sharedBodyImpostorTexture]：内容永远相同，每调一次就多占一份显存。
 * **只允许在渲染线程首次取用**。
 */
fun sharedBodyDiscTexture(): TextureResource =
    cachedBodyDiscTexture ?: createBodyDiscTexture().also { cachedBodyDiscTexture = it }

/** 已缓存的实体圆面贴图；取用后常驻到进程结束。 */
private var cachedBodyDiscTexture: TextureResource? = null

/**
 * 覆盖度过渡带占圆面半径的比例：**10%**。
 *
 * 为什么不是更窄：过渡带就是抗锯齿本身，1 个屏幕像素以下的带宽等于没有抗锯齿。
 * 一个 1.14° 的恒星在窗面上圆面直径约 40 像素，10% 的半径 = 2 像素带宽，刚好够。
 * 为什么不是更宽：超过 20% 时圆面边界会明显发虚，天体看起来像没对上焦。
 */
internal const val DISC_AA_BAND_SHARE = 0.10f

/**
 * 圆面边界外侧的光晕起点覆盖度：**0.42**。
 *
 * 取值来自旧加法实现的等价换算：旧版圆面边缘亮度 `0.30`、临边亮度 `0.70`，
 * 换算成 alpha over 就是 `0.30 / 0.70 ≈ 0.42`（剩余亮度由亮度曲线承担），
 * 于是"行星外那一圈淡光"的观感与改之前一致。
 */
private const val DISC_GLOW_ALPHA = 0.42f

/** 每个纹素的超采样网格边长（4×4 = 16 次求值），理由见 [createBodyDiscTexture]。 */
private const val DISC_SUPERSAMPLE_GRID = 4
