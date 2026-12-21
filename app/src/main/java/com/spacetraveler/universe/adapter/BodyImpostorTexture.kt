package com.spacetraveler.universe.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.celestial.shading.PlanetSurfaceShader
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.PhaseBasis
import com.spacetraveler.skin.EarthDiscBake
import com.spacetraveler.skin.EarthSkin
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.smoothstep
import kotlin.math.sqrt
import kotlin.math.pow

/**
 * 抵达行星系后画在窗外的**天体圆面**贴图（恒星 / 行星共用一张）。
 *
 * ## 为什么不能复用星点晕圈那张贴图（这是实测缺陷的修复）
 *
 * 星点晕圈贴图是**点状 PSF**：高斯核 `σ=0.10`、外层 `(1−r)³` 裙。把它的四边形
 * 放到 1.14° 半角（远景成员的缩略张角）上，亮核只剩半径的约 10%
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
 * 每调一次就多占一份显存。**首次取用必须在同一个线程完成**（`?:` 缓存非线程安全，
 * 并发调用会各建一份）。线程不要求是渲染线程，见 KB C50。
 */
fun sharedBodyImpostorTexture(): TextureResource =
    cachedBodyImpostorTexture?.takeIf { it.valid } ?: createBodyImpostorTexture().also { texture ->
        // 进程级共用 ⇒ 必须钉成全局资源：它被交给每个天体圆面材质，材质释放时平台会
        // 连带关掉挂着的贴图（BUG-0112 实测），而缓存仍指着它（BUG-0115）
        runCatching { texture.toGlobal() }
            .onFailure { Log.w(TAG_BODY_IMPOSTOR, "天体圆面贴图转全局资源失败 -> ${it.message}") }
        cachedBodyImpostorTexture = texture
    }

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
 * **实体圆面**贴图**每个槽**的边长（纹素）：**256**。
 *
 * 为什么比旧的加法贴图大 4 倍：加法贴图只有「强度」一路信息，边界的软硬由亮度曲线决定；
 * 实体贴图多了一路 **alpha = 覆盖度**，而覆盖度的过渡带宽度是按纹素算的。
 * 圆面半径占四边形的 [DISC_EDGE_RATIO]（38.5%），64 纹素时圆面只有 24.6 纹素，
 * 临边过渡带（圆面半径的 [DISC_AA_BAND_SHARE]）只剩 2.5 纹素 —— 缩到屏幕上
 * 一个 20 像素的行星时，这条过渡带不足 1 像素，alpha 只能取到过渡带里的某一个值，
 * 边界于是随亚像素位置跳动，看起来就是**锯齿**。256 纹素下同一条过渡带有 10 纹素，
 * 缩小 5 倍后仍有 2 个屏幕像素，边缘是连续变化的。
 *
 * 代价：见 [BODY_DISC_ATLAS_WIDTH_PX]（两个槽合计 512 KB，全局共享一份）。
 */
const val BODY_DISC_TEXTURE_SIZE_PX = 256

/**
 * **实体圆面图集**的宽度（纹素）：两个槽并排，`2 × 256 = 512`。
 *
 * ## 为什么要做图集，而不是给地球单独一份贴图
 *
 * 天体层是「一个 mesh + 一份材质 + 一张贴图」一次 draw call（`BodyImpostorMesh` 文件头）。
 * 整层只有一处 `setBaseColorTexture`，所以"给地球换一张图"等价于给地球换一个材质、
 * 换一个实体、再套一遍可见性 / 淡出 / 补挂的全部逻辑 —— 那是天体层最容易出缺陷的地方
 * （BUG-0064 / BUG-0112 / BUG-0115）。
 *
 * 把地球的圆面塞进**同一张**图集的一个槽、只在顶点 UV 上平移半个贴图宽度，
 * 就地从"一份材质"变成"两种外观"，装配逻辑一行都不用改。
 *
 * ## 槽位布局（2026-11-22 扩槽，B1）
 *
 * | 槽 | 序号 | 画什么 |
 * | --- | --- | --- |
 * | [BodyDiscSkin.GENERIC] | 0 | 通用天体：径向渐变强度（恒星 / 类地行星，颜色靠顶点色 tint） |
 * | [BodyDiscSkin.EARTH] | 1 | 真实地球：正交投影的真实反照率（`EarthDiscBake`） |
 * | [BodyDiscSkin.GAS_GIANT] | 2 | 气巨：暖色纬向条带（木星 / 土星） |
 * | [BodyDiscSkin.ICE_GIANT] | 3 | 冰巨：青蓝纬向条带（天王星 / 海王星） |
 * | [BodyDiscSkin.DESERT] | 4 | 荒漠：沙色矿物地表（火星 / 水星 / 卫星） |
 * | [BodyDiscSkin.ICE] | 5 | 冰质：冰原 + 深盆（冰质矮行星，可达路径待决策） |
 *
 * 高（v）方向所有槽相同（`[0, 1]`），所以顶点 UV 只需要按槽序号平移 u。
 *
 * ## 为什么扩槽而不是给每类天体一份材质
 *
 * 天体层是「一个 mesh + 一份材质 + 一张贴图」一次 draw call。多一份材质就多一个实体、
 * 多一套可见性 / 淡出 / 补挂逻辑 —— 那是天体层历史上丢层最密集的地方。
 * 只在同一张图集上平移 UV，装配路径完全不变。
 *
 * 代价：宽 1536 × 高 256（约 1.5 MB 显存），进程内只有一份。
 */

/** 图集槽数。新增一类圆面 = 在 [BodyDiscSkin] 末尾加一项，宽度自动跟着变。 */
const val BODY_DISC_SLOT_COUNT = 6

/**
 * 图集宽度（纹素）：槽数 × 单槽宽度。
 *
 * 声明在 [BODY_DISC_SLOT_COUNT] 之后：Kotlin 顶层 `const val` 按文件顺序求值，
 * 反过来写会报 "must be initialized"。
 */
const val BODY_DISC_ATLAS_WIDTH_PX = BODY_DISC_TEXTURE_SIZE_PX * BODY_DISC_SLOT_COUNT

/**
 * 一个天体用图集里的**哪个槽**画圆面。
 *
 * 这是"同一天体只有一层皮"（`ADR-0023`）在 T0 上的落点：内容不同，几何与装配完全相同。
 * 生产者（`SystemSkyFromCruise` / `SystemSkyLayout`）按 [`BodyDiscSkinRules`] 决定槽位，
 * `BodyImpostorMesh` 只负责把 UV 平移到槽里。
 */
enum class BodyDiscSkin(
    /**
     * 这个槽按哪个外观预置烘（`null` = 不走 `celestial` 配方：
     * 通用槽是纯强度渐变，地球槽走 `EarthDiscBake` 的真实反照率）。
     *
     * 放在枚举上而不是另建一张映射表：新增一类圆面时"槽位 / UV / 配方"三件事
     * 必须在同一处声明，否则漏改一处就是"槽位对了但画的是别的天体"。
     */
    val discPreset: PlanetPreset? = null,
) {
    /** 通用圆面：径向渐变 + 临边昏暗，**只有强度没有颜色**（颜色靠顶点色 tint）。 */
    GENERIC,

    /** 真实地球：正交投影的真实反照率（大洲 / 海洋 / 极冠）。 */
    EARTH,

    /** 气巨：暖色纬向条带（木星 / 土星）。条带来自 `PlanetPreset.GAS_GIANT`。 */
    GAS_GIANT(PlanetPreset.GAS_GIANT),

    /** 冰巨：青蓝色纬向条带（天王星 / 海王星）。条带来自 `PlanetPreset.ICE_GIANT`。 */
    ICE_GIANT(PlanetPreset.ICE_GIANT),

    /** 荒漠：沙色 / 暗斑矿物地表，没有蓝色海洋（火星 / 水星 / 无大气卫星）。 */
    DESERT(PlanetPreset.DESERT),

    /**
     * 冰质：冰原 + 深盆 + 脊线（冰质矮行星：冥王星 / 妊神星 / 鸟神星 / 阋神星）。
     *
     * 可达路径由 [`BodyDiscSkinRules`] 的**平衡温度判据**给出（≤ [DWARF_ICE_MAX_TEMPERATURE_K]
     * 的矮行星），不需要新增 `PlanetKind`：谷神星（≈164 K）仍是荒漠。
     */
    ICE(PlanetPreset.ICE),
    ;

    /** 槽在图集里的序号（枚举顺序即 UV 顺序，新增项只能加在末尾）。 */
    val slotIndex: Int get() = ordinal

    /** 槽在 u 方向的起点（`slotIndex / 槽数`）。 */
    val atlasUOrigin: Float get() = slotIndex.toFloat() / BODY_DISC_SLOT_COUNT

    /** 一个槽占图集宽度的比例。 */
    val atlasWidthShare: Float get() = 1f / BODY_DISC_SLOT_COUNT

    /**
     * 这个槽里存的是不是**反照率**（带颜色）。
     *
     * `true` ⇒ 顶点色必须置白（只保留相位亮度），否则等于给反照率叠两层滤色；
     * `false` ⇒ 槽里只有强度，顶点色必须保留生成侧 tint。
     * 这与地球槽的既有口径是同一条规则（BUG-0149 / `BodyImpostorMesh` 的 `bakeCarriesAlbedo`）。
     */
    val bakeCarriesAlbedo: Boolean get() = this != GENERIC

    /**
     * 把"整张四边形"的 UV 平移进本槽。
     *
     * @param u 0–1 的槽内横向坐标
     * @return 图集内的横向坐标
     */
    fun atlasU(u: Float): Float = atlasUOrigin + u * atlasWidthShare
}

/**
 * T0 圆面贴图要叠的**云层输入**（纯数据，无 `surface` 依赖的调用侧只碰它）。
 *
 * ## 为什么 T0 也要画云（BUG-0156 复现 #4 的主症状）
 *
 * 修之前 T0 槽只烘反照率：**远看地球一颗云都没有**，跨过 12°（T0 → T1）时
 * T1 的顶点色突然带出云 ⇒ 用户看到的是"靠近到某一距离后画面突变出现云"。
 * 三个距离段（T0 圆面 / T1 顶点色 / T2 片元）必须用**同一份云场**，
 * 否则每一段的交界都是一次跳变。
 *
 * ## 为什么只带 `seed` 与 `coverage` 两个数
 *
 * 云场的唯一入口是 `CloudField.Sampler(seed)`；采样器在烘焙线程里按需构造
 * （纯函数、无状态），跨线程传一个 `Sampler` 反而会把"谁的线程"变成隐式约定。
 *
 * @param seed 天体的 `BodyScale.seed`（与 T1 / T2 同源，否则云系位置会换一片）
 * @param coverage 云量（0–1，来自 `PlanetAppearanceSource`，与 T1 顶点色同源）
 */
data class DiscCloudInput(
    val seed: Long,
    val coverage: Double,
)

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
 * 生成**实体圆面图集**（`BODY_DISC_ATLAS_WIDTH_PX × BODY_DISC_TEXTURE_SIZE_PX`）。
 *
 * 左槽是通用圆面（与旧版 256 贴图逐像素等价），右槽是真实地球的圆面。
 *
 * ## 每个纹素取 4×4 倍采样（通用槽）
 *
 * 覆盖度的过渡带只有圆面半径的 10%，在 256 纹素下是 10 纹素宽；
 * 逐纹素单点采样会让过渡带里出现**台阶**（相邻纹素跳 10% 覆盖度），
 * 缩小后在屏幕上是一条条同心细环。4×4 倍采样把每个纹素的值变成真正的面积平均，
 * 台阶消失。代价只是一次性的 256×256×16 ≈ 100 万次求值，换成帧率上的零。
 *
 * ## 地球槽只取 1 个样本
 *
 * 它没有"硬边界"要抗锯齿：颜色来自反照率（本身连续），圆面边界混的是大气蓝，
 * 而覆盖度过渡带有 20 纹素宽 —— 再超采样只是把 100 ms 变成 400 ms。
 *
 * ## 没有皮肤时地球槽画什么
 *
 * 与左槽完全相同（通用圆面）。这样"关掉真实皮肤"（`DEBUG_EARTH_REAL_SKIN=false`）时，
 * 地球的圆面看起来与改动前一致，A/B 对比才有唯一变量。
 *
 * ## 为什么这张图可以带真 alpha
 *
 * 已知坑是"**几乎全透明**的位图 `TextureResource.create` 报 `INVALID_CONTENT`"
 * （见 `StarGlareTexture.kt`）。这张图不是"几乎全透明"：两个圆面内部都是 alpha = 255，
 * 覆盖了整个图中心约 15% 的面积，与窗面贴图（未被地表命中的像素 alpha = 0 也照常注册）
 * 同一档。取用侧仍然保留了失败兜底（见 `PortholeSpace.attachBodyImpostorIfReady`）。
 *
 * @param earthSkin 真实地球皮肤；`null` = 不烘地球，地球槽退化成通用圆面
 * @param earthView 地球槽画**哪半球**（`phaseBasisOf(观察者方向)`）；默认
 *   [PhaseBasis.DEFAULT_VIEW]（`+Z`，非洲 / 欧洲）—— 那是 BUG-0149 修复前的固定观感
 * @param staticSlotPixels 除地球槽外**所有槽**已经算好的像素（`BODY_DISC_ATLAS_WIDTH_PX × BODY_DISC_TEXTURE_SIZE_PX`）；
 *   重烘地球槽时传它可以整段搬运（约 1.5 MB 的 memcpy），省掉通用槽的 4×4 超采样
 *   （约 150 ms）与四张行星圆面的程序化烘焙。`null` = 现算
 * @param earthCloud 地球槽要叠的云层；`null` = 不画云（旧观感 / 没有地球大气时）
 * @return GPU 贴图资源；调用方必须**缓存复用**
 */
fun createBodyDiscAtlas(
    earthSkin: EarthSkin? = null,
    earthView: PhaseBasis = PhaseBasis.DEFAULT_VIEW,
    staticSlotPixels: IntArray? = null,
    earthCloud: DiscCloudInput? = null,
): TextureResource {
    val slot = BODY_DISC_TEXTURE_SIZE_PX
    val width = BODY_DISC_ATLAS_WIDTH_PX
    val startNanos = System.nanoTime()
    val pixels = IntArray(width * slot)
    val reusable = staticSlotPixels?.takeIf { it.size >= width * slot }
    val fillStaticStart = System.nanoTime()
    if (reusable == null) {
        fillStaticDiscSlots(pixels, width)
        // 顺手记进缓存：下一次重烘地球槽时全部静态槽直接搬运
        rememberStaticDiscSlots(pixels, width, slot)
    } else {
        // 整段搬运：静态槽不依赖皮肤、观察者与云，内容在进程内永远相同
        System.arraycopy(reusable, 0, pixels, 0, width * slot)
    }
    val fillStaticNanos = System.nanoTime() - fillStaticStart
    val earthOffset = BodyDiscSkin.EARTH.slotIndex * slot
    if (earthSkin != null) {
        fillEarthDiscSlot(
            pixels,
            width,
            xOffsetPx = earthOffset,
            skin = earthSkin,
            view = earthView,
            cloud = earthCloud,
        )
    } else {
        // 没有皮肤：地球槽退化成通用圆面（复制 GENERIC 槽），
        // 保证"关掉真实皮肤"时只有一处差异（颜色来源），A/B 对比才有唯一变量
        val genericOffset = BodyDiscSkin.GENERIC.slotIndex * slot
        for (y in 0 until slot) {
            System.arraycopy(pixels, y * width + genericOffset, pixels, y * width + earthOffset, slot)
        }
    }
    val fillAllNanos = System.nanoTime() - startNanos
    val stats = measureDiscAtlasSlots(pixels, width, slot)
    lastDiscAtlasStats = stats
    val bitmap = Bitmap.createBitmap(width, slot, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, slot)
    val createStart = System.nanoTime()
    val texture = TextureResource.create(bitmap)
    val createNanos = System.nanoTime() - createStart
    bitmap.recycle()
    // 这段耗时决定「按观察者重烘圆面」（BUG-0149 方案 A）能不能做：
    // 重烘必须换一份贴图资源，而 `TextureResource.create` 没有原地更新入口。
    // 只有 create 够便宜（< 30 ms）才允许在飞行中重烘；否则得换成"UV 直接采样等距圆柱"
    // 那一类零重建方案。像素填充那一段是纯 CPU，可与 create 分开看。
    Log.i(
        TAG_BODY_IMPOSTOR,
        "圆面图集: 建图耗时 静态槽=${fillStaticNanos / 1_000_000}ms" +
            " 全部填充=${fillAllNanos / 1_000_000}ms" +
            " 上传=${createNanos / 1_000_000}ms" +
            " 尺寸=${width}x$slot" +
            " 地球中心=${earthView.outward.describe(2)}" +
            " 槽统计=${discAtlasStatsLine(stats)}",
    )
    return texture
}

/**
 * 一个图集槽的像素统计（B1 验收"各槽位都有像素"的判据）。
 *
 * @param skin 槽位
 * @param opaqueCount 覆盖度 > 0 的纹素数（圆面 + 外发光裙）
 * @param coreCount 覆盖度 ≥ 0.9 的纹素数（实体圆面）
 * @param meanRed 圆面内部（覆盖度 ≥ 0.9）的平均红，0–255 的 sRGB 字节
 * @param meanGreen 同上，绿
 * @param meanBlue 同上，蓝
 * @param rowContrast 圆面内部**逐行均亮度**的标准差（0–255）：气巨的纬向条带让这个值大，
 *   荒漠 / 冰质的无规则斑块让这个值小。它是"形态可分"的判据，与均色互补。
 */
data class DiscSlotStats(
    val skin: BodyDiscSkin,
    val opaqueCount: Int,
    val coreCount: Int,
    val meanRed: Int,
    val meanGreen: Int,
    val meanBlue: Int,
    val rowContrast: Int,
)

/** 最近一次建图的每槽统计；`null` = 还没建过。调试指令 `disc atlas` 读它。 */
@Volatile
var lastDiscAtlasStats: List<DiscSlotStats>? = null
    private set

/**
 * 统计每个槽的覆盖像素与圆面均色。
 *
 * 圆面内部（alpha ≥ 0.9 × 255）的均值就是"这个槽画出来是什么颜色"，
 * 用来在日志 / 调试指令里判"四类圆面是否真的可分"，不必依赖空间层截图（KB C20）。
 *
 * @param pixels 图集像素（ARGB，行宽 [BODY_DISC_ATLAS_WIDTH_PX]）
 * @param width 图集行宽
 * @param slot 槽宽 / 槽高（纹素）
 */
internal fun measureDiscAtlasSlots(pixels: IntArray, width: Int, slot: Int): List<DiscSlotStats> =
    BodyDiscSkin.entries.map { skin ->
        val xOffset = skin.slotIndex * slot
        var opaque = 0
        var core = 0
        var sumRed = 0L
        var sumGreen = 0L
        var sumBlue = 0L
        val rowMeans = ArrayList<Double>(slot)
        for (y in 0 until slot) {
            var rowLumaSum = 0.0
            var rowLumaCount = 0
            for (x in 0 until slot) {
                val argb = pixels[y * width + xOffset + x]
                val alpha = (argb ushr 24) and 0xFF
                if (alpha <= 0) continue
                opaque++
                if (alpha < 230) continue
                core++
                val red = (argb ushr 16) and 0xFF
                val green = (argb ushr 8) and 0xFF
                val blue = argb and 0xFF
                sumRed += red
                sumGreen += green
                sumBlue += blue
                rowLumaSum += (red + green + blue) / 3.0
                rowLumaCount++
            }
            if (rowLumaCount > 0) rowMeans.add(rowLumaSum / rowLumaCount)
        }
        val divisor = core.coerceAtLeast(1)
        DiscSlotStats(
            skin = skin,
            opaqueCount = opaque,
            coreCount = core,
            meanRed = (sumRed / divisor).toInt(),
            meanGreen = (sumGreen / divisor).toInt(),
            meanBlue = (sumBlue / divisor).toInt(),
            rowContrast = rowContrastOf(rowMeans),
        )
    }

/**
 * 逐行均亮度**相邻差分**的标准差（四舍五入到 0–255）。
 *
 * ## 为什么先差分再求标准差
 *
 * 圆面本身有临边昏暗：行均值从中心到边缘是一条平滑的低频曲线，直接求标准差
 * 会把"球面明暗"当成对比度（实测荒漠槽也能得到 25，与气巨同为 25 —— 判据失效）。
 * 相邻行差分把低频趋势消掉，只剩条带那种逐行振荡 —— 气巨 / 冰巨大，荒漠 / 冰质小。
 *
 * @param rowMeans 每一行（只统计覆盖度 ≥ 0.9 的纹素）的平均亮度；空行不参与
 * @return 差分的标准差；行数 < 3 时返回 0
 */
private fun rowContrastOf(rowMeans: List<Double>): Int {
    if (rowMeans.size < 3) return 0
    val differences = ArrayList<Double>(rowMeans.size - 1)
    for (index in 1 until rowMeans.size) differences.add(rowMeans[index] - rowMeans[index - 1])
    val mean = differences.average()
    val variance = differences.sumOf { (it - mean) * (it - mean) } / differences.size
    return kotlin.math.sqrt(variance).toInt().coerceIn(0, 255)
}

/** 把 [DiscSlotStats] 拼成一行日志（每槽 `名字 覆盖/实体 均色 行对比`）。 */
internal fun discAtlasStatsLine(stats: List<DiscSlotStats>): String =
    stats.joinToString(" ") { s ->
        "${s.skin.name}(${s.opaqueCount}/${s.coreCount} ${s.meanRed},${s.meanGreen},${s.meanBlue} c${s.rowContrast})"
    }

/**
 * 往图集里所有**不依赖观察者**的槽写像素：通用、气巨、冰巨、荒漠、冰质。
 *
 * 这五槽在进程内永远相同（内容只由预设色板与固定种子决定），所以结果会被
 * [rememberStaticDiscSlots] 缓存，重烘地球槽时不再重算。
 *
 * @param pixels 图集像素（ARGB，行宽 [BODY_DISC_ATLAS_WIDTH_PX]）
 * @param width 图集行宽
 */
private fun fillStaticDiscSlots(pixels: IntArray, width: Int) {
    val slot = BODY_DISC_TEXTURE_SIZE_PX
    fillGenericDiscSlot(pixels, width, xOffsetPx = BodyDiscSkin.GENERIC.slotIndex * slot)
    fillPlanetDiscSlot(pixels, width, BodyDiscSkin.GAS_GIANT, xOffsetPx = BodyDiscSkin.GAS_GIANT.slotIndex * slot)
    fillPlanetDiscSlot(pixels, width, BodyDiscSkin.ICE_GIANT, xOffsetPx = BodyDiscSkin.ICE_GIANT.slotIndex * slot)
    fillPlanetDiscSlot(pixels, width, BodyDiscSkin.DESERT, xOffsetPx = BodyDiscSkin.DESERT.slotIndex * slot)
    fillPlanetDiscSlot(pixels, width, BodyDiscSkin.ICE, xOffsetPx = BodyDiscSkin.ICE.slotIndex * slot)
}

/**
 * 往图集的左槽写"通用圆面"（径向渐变 + 临边昏暗 + 外发光裙）。
 *
 * @param pixels 图集像素（ARGB，行优先，行宽 [BODY_DISC_ATLAS_WIDTH_PX]）
 * @param width 图集行宽（纹素）
 * @param xOffsetPx 槽的起始列（左槽 0、右槽 [BODY_DISC_TEXTURE_SIZE_PX]）
 */
private fun fillGenericDiscSlot(pixels: IntArray, width: Int, xOffsetPx: Int) {
    val sizePx = BODY_DISC_TEXTURE_SIZE_PX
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
            pixels[y * width + xOffsetPx + x] = (alpha shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
}

/**
 * 往图集的一个**行星槽**写圆面（气巨 / 冰巨 / 荒漠 / 冰质）。
 *
 * ## 为什么直接调 `PlanetSurfaceShader.sample`，而不是另写一套配色
 *
 * T1 的顶点色、T2 的近景片元都走 `PlanetSurfaceShader`。T0 圆面如果自己复制一份
 * 条带公式，12° 跨带时必然"换一张脸"（历史上"远处条带、近处条纹"两套公式踩过一次）。
 * 这里把同一支纯函数喂给同一份 `PlanetAppearance`，只是采样坐标从"顶点法向"
 * 换成"正交投影可见半球的法向"：
 *
 * ```
 * east  =  quadX / DISC_EDGE_RATIO
 * north = -quadY / DISC_EDGE_RATIO
 * nz    =  sqrt(1 − east² − north²)      // 正交投影：可见半球朝向观察者的一侧
 * ```
 *
 * 所以大尺度色板 / 条带频率 / 湍流强度与 T1 完全同源；差异只剩"用哪颗天体的 seed"
 * （槽位在进程内固定，只烘一次，见 `docs/plans/` B1 的取舍）。
 *
 * ## 为什么不做超采样
 *
 * 反照率是连续量（没有通用槽那种硬边界），圆面边界的抗锯齿由 alpha 的
 * [DISC_AA_BAND_SHARE] 过渡带承担；逐纹素单点采样在 256 纹素下已经看不出台阶。
 * 省下的 CPU 用来覆盖四个槽，首次建图仍在百毫秒级。
 *
 * @param pixels 图集像素（ARGB，行优先，行宽 [BODY_DISC_ATLAS_WIDTH_PX]）
 * @param width 图集行宽（纹素）
 * @param skin 槽位（必须带 [BodyDiscSkin.discPreset]，否则直接返回）
 * @param xOffsetPx 槽的起始列
 */
private fun fillPlanetDiscSlot(
    pixels: IntArray,
    width: Int,
    skin: BodyDiscSkin,
    xOffsetPx: Int,
) {
    val preset = skin.discPreset ?: return
    val sizePx = BODY_DISC_TEXTURE_SIZE_PX
    val center = (sizePx - 1) * 0.5
    val edge = DISC_EDGE_RATIO.toDouble()
    // 固定种子：槽位在进程内是"类型代表"，不随具体天体变化。
    // 用槽序号参与派生，避免四类槽的噪声相位完全相同（否则荒漠 / 冰质会像同一张图）。
    val appearance = PlanetAppearance.of(preset, seed = DISC_SLOT_BAKE_SEED + skin.slotIndex)
    val noise = ValueNoise3(appearance.seed)
    for (y in 0 until sizePx) {
        // 四边形归一化坐标（+1 = 槽边界）：dy 向下为正 ⇒ 北向分量取负
        val quadY = (y - center) / center
        for (x in 0 until sizePx) {
            val quadX = (x - center) / center
            val east = quadX / edge
            val north = -quadY / edge
            val squared = east * east + north * north
            // 圆面之外（四边形角落）也要写成有效颜色，避免 alpha 过渡带采到黑边：
            // 正交投影在 |q| ≥ 1 处没有可见点，取临边方向（nz = 0）并归一化即可。
            val nz = sqrt((1.0 - squared).coerceAtLeast(0.0))
            val length = sqrt(squared + nz * nz).coerceAtLeast(1e-9)
            val sample =
                PlanetSurfaceShader.sample(
                    appearance = appearance,
                    noise = noise,
                    normal = DoubleVec3(east / length, north / length, nz / length),
                )
            val quadRadius = kotlin.math.hypot(quadX, quadY).toFloat()
            val coverage = bodyDiscCoverageAt(quadRadius)
            val alpha = (coverage * 255f).toInt().coerceIn(0, 255)
            val red = EarthDiscBake.srgbByteOf(sample.color.r.toFloat())
            val green = EarthDiscBake.srgbByteOf(sample.color.g.toFloat())
            val blue = EarthDiscBake.srgbByteOf(sample.color.b.toFloat())
            pixels[y * width + xOffsetPx + x] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }
}

/**
 * 行星槽烘焙用的固定种子基值。
 *
 * 槽位内容是"类型代表"：同类型的所有天体在 T0 共用同一张圆面。
 * 取一个与生成器无关的常量，保证同一次构建的图集逐像素可复现（JVM 测试可断言）。
 */
private const val DISC_SLOT_BAKE_SEED = 0x5ACE_7A11L

/**
 * 往图集的右槽写"真实地球圆面"：正交投影的真实反照率 + 大气边缘 + **云层**。
 *
 * 颜色全部来自 [`EarthDiscBake`]（纯函数，JVM 可测），这里只做
 * 「纹素 → 圆面坐标 → 线性格 → sRGB 字节」的换算与 alpha 打包。
 *
 * ## 云为什么在这里叠、而不是烘进 `EarthDiscBake`
 *
 * 烘焙本身（反照率）在 `skin` 包，云场在 `surface` 包，而 `surface` 已经 import `skin`
 * （`SphereProxy` 读 `EarthSkin`）。让 `skin` 反过来 import `surface` 会形成包级环，
 * 所以"叠云"这一步放在 `universe`（本层，两侧都允许依赖）。
 *
 * ## 采样口径与 T1 完全一致
 *
 * 用同一个 [DiscCloudInput.seed] 构造 `CloudField.Sampler`，再用同一支
 * [CloudField.Sampler.proxyDensity]（**顶点足迹内的面积平均**）与同一个
 * [CloudField.LOW_RES_CLOUD_ALPHA] 混入 —— 12° 交接处的云量因此连续（BUG-0156 复现 #4）。
 * 足迹取 `EarthDiscBake.FOOTPRINT_RAD`（80 km）：它本来就是这张贴图假定的采样尺度
 * （256 纹素、圆面直径约 550 屏幕像素时的每像素尺度），比 290 km 的包络格还细 3.6 倍，
 * 所以 T0 上看到的是"云系的分布"，不是云块内部的细节 —— 与 12° 处 T1 能表达的量一致。
 *
 * @param pixels 图集像素（ARGB，行优先，行宽 [BODY_DISC_ATLAS_WIDTH_PX]）
 * @param width 图集行宽（纹素）
 * @param xOffsetPx 槽的起始列
 * @param skin 真实地球皮肤
 * @param view 半球中心与切向轴（**决定看到哪半球**，见 `EarthDiscBake` 类注释）
 * @param cloud 云层输入；`null` = 不画云
 */
private fun fillEarthDiscSlot(
    pixels: IntArray,
    width: Int,
    xOffsetPx: Int,
    skin: EarthSkin,
    view: PhaseBasis,
    cloud: DiscCloudInput?,
) {
    val sizePx = BODY_DISC_TEXTURE_SIZE_PX
    val center = (sizePx - 1) * 0.5
    val edge = DISC_EDGE_RATIO.toDouble()
    // 复用一个容器：65 536 个纹素各建一个 `LinearRgb` 是纯垃圾（BUG-0149 方案 A）
    val color = MutableLinearRgb()
    // 采样器只建一次（每个纹素新建一个会多 65 536 个对象，且每次都要重算种子派生）
    val cloudSampler = cloud?.let { CloudField.Sampler(it.seed) }
    // 云色：与 T1 顶点色同一条口径（`litCloudColor`：白往该天体的大气散射色拉一截）
    val cloudColor = DoubleArray(3)
    if (cloud != null) {
        CloudField.litCloudColor(
            EarthDiscBake.ATMOSPHERE_LINEAR.red.toDouble(),
            EarthDiscBake.ATMOSPHERE_LINEAR.green.toDouble(),
            EarthDiscBake.ATMOSPHERE_LINEAR.blue.toDouble(),
            cloudColor,
        )
    }
    for (y in 0 until sizePx) {
        // 四边形归一化坐标（+1 = 槽边界）：dy 向下为正 ⇒ 北向分量取负
        val quadY = (y - center) / center
        for (x in 0 until sizePx) {
            val quadX = (x - center) / center
            // 圆面坐标：|(east, north)| = 1 正好落在**物理半径**上（与通用槽同一口径）
            val east = quadX / edge
            val north = -quadY / edge
            val quadRadius = kotlin.math.hypot(quadX, quadY).toFloat()
            val coverage = bodyDiscCoverageAt(quadRadius)
            earthDiscLinearInto(
                east = east,
                north = north,
                view = view,
                skin = skin,
                cloudSampler = cloudSampler,
                cloudCoverage = cloud?.coverage ?: 0.0,
                cloudColor = cloudColor,
                out = color,
            )
            val red = EarthDiscBake.srgbByteOf(color.red)
            val green = EarthDiscBake.srgbByteOf(color.green)
            val blue = EarthDiscBake.srgbByteOf(color.blue)
            val alpha = (coverage * 255f).toInt().coerceIn(0, 255)
            pixels[y * width + xOffsetPx + x] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }
}

/**
 * 地球槽**一个纹素**的线性色：真实反照率（含大气边）→ 叠云，写进 [out]。
 *
 * ## 为什么单独一个函数（而不是写在循环里）
 *
 * 云的叠法有三条判据只能在这里锁：**用哪个足迹**（`EarthDiscBake.FOOTPRINT_RAD`）、
 * **混入比例**（`CloudField.LOW_RES_CLOUD_ALPHA`，与 T1 同值）、**边缘退场**
 * （`DISC_CLOUD_RIM_FADE_*`）。它们错了的症状都是"云量不对 / 圆盘发白"，
 * 在模拟器截图上无法区分原因（空间层截图不可靠，KB C20），所以做成纯函数给 JVM 测。
 *
 * @param east 圆面横向偏移（占圆面半径的比例，`+` = 东）
 * @param north 圆面纵向偏移（占圆面半径的比例，`+` = 北）
 * @param view 观察基（半球中心 + 切向轴）
 * @param skin 真实地球皮肤
 * @param cloudSampler 云采样器；`null` = 不画云
 * @param cloudCoverage 云量（0–1）
 * @param cloudColor 云色（线性，长度 ≥ 3；由 `CloudField.litCloudColor` 算出）
 * @param out 输出（线性反照率 + 云）
 */
internal fun earthDiscLinearInto(
    east: Double,
    north: Double,
    view: PhaseBasis,
    skin: EarthSkin,
    cloudSampler: CloudField.Sampler?,
    cloudCoverage: Double,
    cloudColor: DoubleArray,
    out: MutableLinearRgb,
) {
    EarthDiscBake.surfaceLinearInto(east, north, view, skin, out)
    if (cloudSampler == null || cloudCoverage <= 0.0) return
    val qSquared = east * east + north * north
    // 圆面之外是大气色（不是地表），云在那里没有意义
    if (qSquared >= 1.0) return
    // 可见半球的球面法线：与 `EarthDiscBake.surfaceLinearInto` 同一条正交投影反推
    val direction = view.directionAt(east, north, sqrt(1.0 - qSquared))
    val density =
        cloudSampler.proxyDensity(
            direction.x,
            direction.y,
            direction.z,
            EarthDiscBake.FOOTPRINT_RAD,
            cloudCoverage,
        )
    if (density <= 0.0) return
    // 圆盘边缘（q > 0.94）是大气蓝边：云在那里必须退场，
    // 否则 T0 的地球会变成"白色圆片"（大气色被云盖掉）
    val rimFade = 1.0 - smoothstep(DISC_CLOUD_RIM_FADE_START, DISC_CLOUD_RIM_FADE_END, sqrt(qSquared))
    val weight = (density * CloudField.LOW_RES_CLOUD_ALPHA * rimFade).toFloat()
    if (weight <= 0f) return
    out.set(
        out.red + (cloudColor[0].toFloat() - out.red) * weight,
        out.green + (cloudColor[1].toFloat() - out.green) * weight,
        out.blue + (cloudColor[2].toFloat() - out.blue) * weight,
    )
}

/**
 * 圆面云开始向大气蓝边退场的归一化半径：**0.94**（与 `EarthDiscBake.RIM_BLEND_START` 同值）。
 *
 * 从 0.94 起线性退场：圆盘最后 6% 半径是大气边（`EarthDiscBake` 在那里混入大气蓝），
 * 云盖在那里会让边缘发白、看起来像"圆片套了白环"。
 */
private const val DISC_CLOUD_RIM_FADE_START = 0.94

/**
 * 圆面云完全退场的归一化半径：**0.97**。
 *
 * 退场带（0.94 → 0.97）**必须窄于**大气边（0.94 → 1.0）：
 * 云在物理半径上必须已经归零，否则 `bodyDiscCoverageAt` 的 alpha 过渡带里
 * 会出现"云还满、覆盖度已经在降"的半透明白边。
 */
private const val DISC_CLOUD_RIM_FADE_END = 0.97

/**
 * **除地球槽外所有槽**的像素缓存（`BODY_DISC_ATLAS_WIDTH_PX × BODY_DISC_TEXTURE_SIZE_PX`，约 1.5 MB）。
 *
 * 为什么值得缓存：这些槽的内容只由预设色板与固定种子决定，与皮肤、观察者**都无关**；
 * 其中通用槽的 4×4 超采样就占 150 ms，四张行星圆面还要各跑 65 536 次表面着色。
 * 观察者一变就要重烘地球槽（BUG-0149 方案 A），此时静态槽只要整段搬运。
 *
 * 线程：首次填可能在后台烘焙线程，之后只读；用 [staticSlotLock] 保护首建。
 *
 * @return 缓存数组（**调用方不得修改**）
 */
internal fun staticDiscSlotPixels(): IntArray =
    synchronized(staticSlotLock) {
        cachedStaticDiscSlotPixels?.let { return it }
        val width = BODY_DISC_ATLAS_WIDTH_PX
        val slot = BODY_DISC_TEXTURE_SIZE_PX
        val pixels = IntArray(width * slot)
        fillStaticDiscSlots(pixels, width)
        cachedStaticDiscSlotPixels = pixels
        pixels
    }

/** [staticDiscSlotPixels] 缓存；`null` = 还没算过。 */
private var cachedStaticDiscSlotPixels: IntArray? = null

/**
 * 把刚算好的整张图集的静态槽拷进 [cachedStaticDiscSlotPixels]（已有就跳过）。
 *
 * 只在"主图集首建"时命中：那一次的静态槽像素与缓存内容逐位相同，
 * 所以这一次拷贝（约 1.5 MB）换掉的是后续每次重烘的全部静态烘焙。
 *
 * @param atlasPixels 整张图集的像素（行宽 [BODY_DISC_ATLAS_WIDTH_PX]）
 * @param width 图集行宽
 * @param slot 槽宽 / 槽高（纹素）
 */
private fun rememberStaticDiscSlots(atlasPixels: IntArray, width: Int, slot: Int) {
    synchronized(staticSlotLock) {
        if (cachedStaticDiscSlotPixels != null) return
        val copy = atlasPixels.copyOf(width * slot)
        // 地球槽不属于静态内容：清零，避免下一次重烘把上一次的地球半球当成"静态来源"
        for (y in 0 until slot) {
            java.util.Arrays.fill(
                copy,
                y * width + BodyDiscSkin.EARTH.slotIndex * slot,
                y * width + (BodyDiscSkin.EARTH.slotIndex + 1) * slot,
                0,
            )
        }
        cachedStaticDiscSlotPixels = copy
    }
}

/** [staticDiscSlotPixels] 的互斥锁（后台烘焙线程与主线程都会取）。 */
private val staticSlotLock = Any()

/**
 * 全局共享的**实体圆面图集**（1536×256，约 1.5 MB）。
 *
 * 理由同 [sharedBodyImpostorTexture]：内容永远相同，每调一次就多占一份显存。
 * **首次取用必须在同一个线程完成**（`?:` 缓存非线程安全，并发会各建一份）。
 *
 * ## 为什么只有一个入参、且不设"换皮肤就重建"的分支
 *
 * 建一次要 `TextureResource.create`（模拟器实测 800–919 ms，KB C50），
 * 而换贴图意味着把每个窗的天体实体拆了重挂 —— 那是天体层最容易丢层的地方
 * （BUG-0064 / BUG-0112 / BUG-0115）。
 *
 * 所以口径改成：**第一次取用时决定一切**。组合根（`PortholeSpace`）在所有路径上都传同一份
 * `earthSkin`（由 `DEBUG_EARTH_REAL_SKIN` 决定），所以"先建了没有地球的图集、后来才拿到皮肤"
 * 这种顺序在结构上不会出现；真出现了也只是地球圆面画成通用灰面（旧观感），不会崩、不会丢层。
 *
 * ## 主线程只允许建[占位图集][createPlaceholderBodyDiscAtlas]
 *
 * 四张行星圆面要走 `PlanetSurfaceShader`（每纹素数次 `ValueNoise3.ridged`），真机实测
 * **5020 ms**（2026-12-10，`PB3110MGLB140225B`）。这一段落在主线程就会越过 5 s 输入派发超时
 * ⇒ ANR（[BUG-0342](../../../../../../docs/bugs/BUG-0342-disc-atlas-baked-on-main-thread-anr.md)）。
 * 所以**这里的同步建图只给冷启动兜底**，`PortholeSpace` 走的是
 * [cachedBodyDiscAtlasOrNull] + [createPlaceholderBodyDiscAtlas] + [primeBodyDiscAtlasAsync]：
 * 主线程拿占位图集（几十毫秒），四张行星圆面在后台线程补完再换绑一次贴图。
 */
fun sharedBodyDiscTexture(
    earthSkin: EarthSkin? = null,
    earthCloud: DiscCloudInput? = null,
): TextureResource =
    cachedBodyDiscTexture?.takeIf { it.valid }
        ?: createBodyDiscAtlas(earthSkin, earthCloud = earthCloud).also { texture ->
            // 同 [sharedBodyImpostorTexture]：进程级共用贴图必须钉成全局（BUG-0115）
            runCatching { texture.toGlobal() }
                .onFailure { Log.w(TAG_BODY_IMPOSTOR, "实体圆面图集转全局资源失败 -> ${it.message}") }
            cachedBodyDiscTexture = texture
        }

/**
 * 已建好的图集（**不触发建图**）：`null` = 现在还只有占位图集 / 后台还没补完。
 *
 * 给 `PortholeSpace` 的"先占位、后台补"路径用；与 [sharedBodyDiscTexture] 的分工是
 * "查缓存"与"要一张图"——前者永远不会在主线程跑 5 s 级的行星圆面烘焙。
 */
internal fun cachedBodyDiscAtlasOrNull(): TextureResource? = cachedBodyDiscTexture?.takeIf { it.valid }

/**
 * 已缓存的实体圆面图集；取用后常驻到进程结束。
 *
 * `@Volatile`：占位图集 → 真实图集的替换在后台烘焙结果回到主线程时发生，
 * 而读它的地方（`PortholeSpace` 的挂载路径）也在主线程，两者只需可见性，不需要加锁。
 */
@Volatile
private var cachedBodyDiscTexture: TextureResource? = null

/** 后台补全是否已经排过队（`AtomicBoolean`：只允许一次，重复排队就是重复 5 s 烘焙）。 */
private val discAtlasPrimeScheduled = java.util.concurrent.atomic.AtomicBoolean(false)

/**
 * 往图集里写一份**占位内容**：所有槽都画成通用灰圆面。
 *
 * 为什么占位也必须"每槽都填满"：UV 是按槽位平移的（[atlasU]），空槽会让那颗行星
 * 在补全完成前整个消失 —— 而"天体层里少一颗"比"颜色偏灰两秒"严重得多。
 * 槽位顺序与真实图集一致，所以补全时只换贴图、**不改任何 UV 或几何**。
 *
 * @param pixels 图集像素（ARGB，行宽 [BODY_DISC_ATLAS_WIDTH_PX]）
 * @param width 图集行宽（纹素）
 */
internal fun fillPlaceholderDiscSlots(pixels: IntArray, width: Int) {
    val slot = BODY_DISC_TEXTURE_SIZE_PX
    val genericOffset = BodyDiscSkin.GENERIC.slotIndex * slot
    fillGenericDiscSlotFlat(pixels, width, xOffsetPx = genericOffset)
    for (skin in BodyDiscSkin.entries) {
        if (skin === BodyDiscSkin.GENERIC) continue
        val offset = skin.slotIndex * slot
        for (y in 0 until slot) {
            System.arraycopy(pixels, y * width + genericOffset, pixels, y * width + offset, slot)
        }
    }
}

/**
 * 通用圆面的**单样本**版本：每纹素只求一次覆盖度 / 亮度，不做 4×4 超采样。
 *
 * 省下的 15/16 采样量是占位图集"能在主线程做完"的全部前提（真机估 20–40 ms 对
 * 4×4 版本的 150 ms 级）；圆面边界在一个会消失的过渡态里出现锯齿，观感代价为零。
 *
 * @param pixels 图集像素（ARGB，行宽 [BODY_DISC_ATLAS_WIDTH_PX]）
 * @param width 图集行宽（纹素）
 * @param xOffsetPx 槽的起始列
 */
private fun fillGenericDiscSlotFlat(pixels: IntArray, width: Int, xOffsetPx: Int) {
    val sizePx = BODY_DISC_TEXTURE_SIZE_PX
    val center = (sizePx - 1) * 0.5f
    val invCenter = 1f / center
    for (y in 0 until sizePx) {
        val dy = (y - center) * invCenter
        for (x in 0 until sizePx) {
            val dx = (x - center) * invCenter
            val radius = sqrt(dx * dx + dy * dy)
            val alpha = (bodyDiscCoverageAt(radius) * 255f).toInt().coerceIn(0, 255)
            val level = (bodyDiscBrightnessAt(radius) * 255f).toInt().coerceIn(0, 255)
            pixels[y * width + xOffsetPx + x] = (alpha shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
}

/**
 * 主线程可用的**占位图集**（完整尺寸 1536×256，但每槽都是通用灰圆面）。
 *
 * 真机实测这条路径是毫秒级（单样本 + 一次 `TextureResource.create` ≈30 ms），
 * 远低于 5 s 输入派发超时；内容随后由 [primeBodyDiscAtlasAsync] 补齐。
 *
 * @return GPU 贴图资源；调用方把它当"当前图集"用，补全时会被换掉
 */
internal fun createPlaceholderBodyDiscAtlas(): TextureResource {
    val slot = BODY_DISC_TEXTURE_SIZE_PX
    val width = BODY_DISC_ATLAS_WIDTH_PX
    val startNanos = System.nanoTime()
    val pixels = IntArray(width * slot)
    fillPlaceholderDiscSlots(pixels, width)
    val fillNanos = System.nanoTime() - startNanos
    val bitmap = Bitmap.createBitmap(width, slot, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, slot)
    val createStart = System.nanoTime()
    val texture = TextureResource.create(bitmap)
    val createNanos = System.nanoTime() - createStart
    bitmap.recycle()
    Log.i(
        TAG_BODY_IMPOSTOR,
        "圆面图集: 占位图集已建 填充=${fillNanos / 1_000_000}ms 上传=${createNanos / 1_000_000}ms" +
            " 尺寸=${width}x$slot 行星槽=待后台补全",
    )
    return texture
}

/**
 * 后台补全四张行星圆面（+ 地球槽），补完后把缓存换成真实图集并回调主线程换绑。
 *
 * ## 为什么单独一条路径，而不是让 [EarthDiscRefresher] 顺手补
 *
 * `EarthDiscRefresher.request` 只在"观察方向偏 10° 或云层变了"时才烘；冷启动时
 * 观察者正好落在默认半球、云层也还没到 ⇒ 一次都不会烘 ⇒ 占位灰面会一直留着。
 * 所以"首次补全"必须由独立任务保证**一定会发生**。
 *
 * ## 为什么用同一个单线程 executor
 *
 * 与地球重烘共用 `ST-T0-EarthDisc`：两条链都会 `createBodyDiscAtlas`，并发跑会
 * 各烘一份 5 s 的静态槽（白烧 CPU / 显存），而且贴图生效顺序会乱。
 *
 * ## 失败与竞争
 *
 * - 补全失败：记一行日志，**保留占位图集**（天体层不消失），允许下次取用再排一次；
 * - 缓存已被别人换掉（例如地球重烘先完成）：关掉这次的结果，不改缓存 ——
 *   那条链烘出来的图更新（带真实观察半球），不能被这份旧的默认半球覆盖。
 *
 * @param earthSkin 地球皮肤；`null` = 地球槽与通用槽同色（与首建图集一致）
 * @param earthCloud 起播时要叠的云层；`null` = 不画云（之后由重烘补）
 * @param executor 后台单线程执行器（必须与地球重烘同一条）
 * @param postToMain 结果回投主线程
 * @param onReady 真实图集已进缓存时回调（主线程）：参数是**新图集**与**被它顶掉的占位图集**
 */
internal fun primeBodyDiscAtlasAsync(
    earthSkin: EarthSkin?,
    earthCloud: DiscCloudInput?,
    executor: java.util.concurrent.Executor,
    postToMain: (Runnable) -> Unit,
    onReady: (TextureResource, TextureResource?) -> Unit,
) {
    if (!discAtlasPrimeScheduled.compareAndSet(false, true)) return
    executor.execute {
        val placeholder = cachedBodyDiscTexture
        // `runCatching` 收所有 Throwable：烘焙线程上漏出去会让 executor 静默死掉
        val result = runCatching { createBodyDiscAtlas(earthSkin, earthCloud = earthCloud) }
        postToMain {
            val texture = result.getOrNull()
            if (texture == null) {
                discAtlasPrimeScheduled.set(false)
                Log.w(
                    TAG_BODY_IMPOSTOR,
                    "圆面图集: 后台补全失败（沿用占位图集）-> ${result.exceptionOrNull()?.message}",
                )
                return@postToMain
            }
            if (cachedBodyDiscTexture !== placeholder) {
                // 缓存已经换成了更新的图（地球重烘先完成）：这份默认半球的结果作废
                runCatching { texture.close() }
                Log.i(TAG_BODY_IMPOSTOR, "圆面图集: 后台补全结果作废（缓存已被更新的图替换）")
                return@postToMain
            }
            // 同 [sharedBodyImpostorTexture]：进程级共用贴图必须钉成全局（BUG-0115）
            runCatching { texture.toGlobal() }
                .onFailure { Log.w(TAG_BODY_IMPOSTOR, "实体圆面图集转全局资源失败 -> ${it.message}") }
            cachedBodyDiscTexture = texture
            onReady(texture, placeholder)
        }
    }
}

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

/** 每个纹素的超采样网格边长（4×4 = 16 次求值），理由见 [fillGenericDiscSlot]。 */
private const val DISC_SUPERSAMPLE_GRID = 4

/** 本文件日志标签；只在"转全局资源失败"这一条降级路径上用。 */
private const val TAG_BODY_IMPOSTOR = "SpaceTraveler"
