package com.spacetraveler.universe

import com.spacetraveler.universe.adapter.glareIntensityAt
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 深空天体的**外观规则**：用星表里的形态 / 表面亮度决定"它画成什么样"。
 *
 * ## 为什么要有这一层（数据已经有了，画面还没用上）
 *
 * `DSC3` 星表里每个星系都带 `Hubble` 形态与 `SurfBr` 表面亮度，但渲染层此前把
 * 2068 个天体一律画成"按类型上色的椭圆光斑"。结果是：
 *
 * | 天体 | 星表事实 | 旧画面 |
 * | --- | --- | --- |
 * | M31 | `SBb`，长轴 190′ | 一个椭圆光斑（和 2′ 的小星系一个样） |
 * | M87 | `E0` 椭圆 | 同上 |
 * | M51 | `Sbc` 有旋臂 | 同上 |
 *
 * 这一层把形态翻成一个**贴图图集里的格子**（[deepSkyTileOf]），并把表面亮度翻成
 * 强度修正（[surfaceBrightnessFactor]）。图集由 `DeepSkyAtlas.kt` 在 CPU 上一次性画好。
 *
 * ## 为什么是"图集 + 每格 UV"，而不是每个天体一张贴图
 *
 * 每个天体一张贴图 = 每个天体一次 draw call（2000+ 次），一体机直接掉帧。
 * 图集让 2068 个天体仍在一个 mesh、一次 draw call 里画完，
 * 代价只是多花 2048×64×4 B ≈ 0.5 MB 显存（与星点晕圈同一张图相比可以忽略）。
 *
 * ## 为什么图集是**一行 32 格**，而不是 8×4
 *
 * 平台的 UV 方向约定没有文档（`v=0` 是位图第 0 行还是最后一行，glTF 与 GL 两种写法都存在）。
 * 若排成 8×4，v 方向一旦相反，**整行错位**：椭圆星系会被采到"行星状星云环"那一格，
 * 出现"所有椭圆星系都是环"的穿帮，而且很难从截图上判断。
 *
 * 排成一行之后，`v` 翻转只把**格内图案上下镜像**：椭圆、环、星团核、旋臂（镜像后
 * 是反向旋臂，仍是合法形态）都不会变成别的天体类型。换成宽高 2048×64 只是多花
 * 0.5 MB，换来一整类设备差异免疫。
 *
 * ## 单位与坐标
 *
 * 所有强度函数的入参是**贴图格内的归一化坐标** `nx, ny ∈ [−1, 1]`
 * （−1 = 格的左 / 下边缘，0 = 格心），返回 0–1 的**线性强度**。
 * 格内实际映射的椭圆形状由网格的四边形（`MajAx / MinAx`）负责，
 * 所以这些函数画的是**正面（face-on）圆盘**，倾斜由几何提供 —— 两者相乘才是观测到的样子。
 */

/** 图集格数：椭圆 8 + 旋涡 8 + 棒旋 8 + 其他 8。 */
const val DEEP_SKY_ATLAS_TILE_COUNT = 32

/**
 * 每格边长（纹素）。
 *
 * 64 的依据：舷窗里最大的深空天体（M31，190′）在 26 px/° 视场下约占 82 屏幕像素，
 * 64 纹素放大到 82 像素只有 1.3 倍拉伸，看不出模糊；而 32 纹素时旋臂会糊成一片。
 * 再大（128）会把图集推到 4096×128，对"只占几十像素的天体"没有收益。
 */
const val DEEP_SKY_TILE_PX = 64

/** 图集宽度（纹素）：32 × 64 = 2048。 */
const val DEEP_SKY_ATLAS_WIDTH_PX = DEEP_SKY_ATLAS_TILE_COUNT * DEEP_SKY_TILE_PX

/** 图集高度（纹素）：一行，等于一格的边长。 */
const val DEEP_SKY_ATLAS_HEIGHT_PX = DEEP_SKY_TILE_PX

/** 椭圆星系的第一次格（`E0`）；格号 = 8 个阶段连续排列。 */
internal const val TILE_ELLIPTICAL_BASE = 0

/** 无棒旋涡星系的第一次格（`Sa`）。 */
internal const val TILE_SPIRAL_BASE = 8

/** 棒旋星系的第一次格（`SBa`）。 */
internal const val TILE_BARRED_SPIRAL_BASE = 16

/** 透鏡星系（`S0`）。 */
internal const val TILE_LENTICULAR = 24

/** 不规则星系。 */
internal const val TILE_IRREGULAR = 25

/** 弥散辉光（形态未知的星系、普通星云、暗星云）。 */
internal const val TILE_SOFT_GLOW = 26

/** 星团颗粒（球状 / 疏散 / 星协 / 星系群）。 */
internal const val TILE_STAR_GRAINS = 27

/** 行星状星云的壳层。 */
internal const val TILE_PLANETARY_RING = 28

/** 电离氢区（Hα 团块）。 */
internal const val TILE_HII_PATCHES = 29

/** 超新星遗迹的壳层。 */
internal const val TILE_SUPERNOVA_SHELL = 30

/** 反射星云的平滑晕。 */
internal const val TILE_REFLECTION_HAZE = 31

/**
 * 天体应该用图集里的哪一格。
 *
 * 判据**只看星表**（形态优先，其次类型），不看名字、不看星等 ——
 * 后者会让"同一个类型的天体画得不一样"，且无法从数据复现。
 *
 * @param deepSky 星表里的一个天体
 * @return 图集格号（`行 × 8 + 列`）
 */
fun deepSkyTileOf(deepSky: DeepSkyObject): Int {
    when (val morphology = deepSky.morphology) {
        // 有形态就按形态画：这是星表里最"值钱"的一列，也是本次改动的目的
        null ->
            return when (deepSky.type) {
                DeepSkyType.GLOBULAR_CLUSTER,
                DeepSkyType.OPEN_CLUSTER,
                DeepSkyType.STELLAR_ASSOCIATION,
                DeepSkyType.CLUSTER_WITH_NEBULA,
                DeepSkyType.GALAXY_PAIR,
                DeepSkyType.GALAXY_TRIPLE,
                DeepSkyType.GALAXY_GROUP,
                -> TILE_STAR_GRAINS
                DeepSkyType.PLANETARY_NEBULA -> TILE_PLANETARY_RING
                DeepSkyType.HII_REGION, DeepSkyType.EMISSION_NEBULA -> TILE_HII_PATCHES
                DeepSkyType.SUPERNOVA_REMNANT -> TILE_SUPERNOVA_SHELL
                DeepSkyType.REFLECTION_NEBULA -> TILE_REFLECTION_HAZE
                else -> TILE_SOFT_GLOW
            }
        else ->
            return tileOfGalaxyMorphology(morphology)
    }
}

/**
 * 一个**星系形态**（星表里的 `Hubble` 形态，或程序化星系的显示形态）该用图集里的哪一格。
 *
 * ## 为什么抽成函数
 *
 * 星表天体（`DSC3` 里的 `SBb` / `E4` …）与虚空档的程序化星系都要"按形态取格"。
 * 两处各写一遍 `when (galaxyClass)` 必然在某次调阶段码时漂开，
 * 表现是"同一个形态在星表天体上画成旋涡、在团成员上画成椭圆核"——
 * 而这种分歧只看画面很难归因。
 *
 * @param morphology 形态（`GalaxyClass` + 阶段码）
 * @return 图集格号（与 [deepSkyTileOf] 同一套编号）
 */
fun tileOfGalaxyMorphology(morphology: GalaxyMorphology): Int =
    when (morphology.galaxyClass) {
        GalaxyClass.ELLIPTICAL -> TILE_ELLIPTICAL_BASE + stageSlot(morphology.stage)
        GalaxyClass.SPIRAL -> TILE_SPIRAL_BASE + stageSlot(morphology.stage)
        GalaxyClass.BARRED_SPIRAL -> TILE_BARRED_SPIRAL_BASE + stageSlot(morphology.stage)
        GalaxyClass.LENTICULAR -> TILE_LENTICULAR
        GalaxyClass.IRREGULAR -> TILE_IRREGULAR
        // 形态码解析失败（`S?` / `E?` 之类）时不要假装知道形状
        GalaxyClass.UNKNOWN -> TILE_SOFT_GLOW
    }

/** 阶段码夹到 `0..7`（生成脚本已经夹过，这里是防御）。 */
private fun stageSlot(stage: Int): Int = stage.coerceIn(0, 7)

/**
 * **程序化星系**该用图集里的哪一格。
 *
 * ## 为什么复用星表天体的图集
 *
 * 虚空档里要画的是 `ProceduralUniverse` 生成的成员星系（没有 OpenNGC 形态码），
 * 但它们和 M31 / M87 应该**看起来是同一类东西**：都是"远处的星系"。
 * 所以直接走 [tileOfGalaxyMorphology]，而不是另画一套贴图 ——
 * 多一套就多一份显存与一次 draw call，而形状规则完全一样。
 *
 * @param morphology 程序化星系的显示形态（`GalacticSkyLayout.morphologyOfGalaxy` 的输出）
 * @return 图集格号；与 [deepSkyTileOf] 的输出同一套编号
 */
fun galaxyTileOf(morphology: GalaxyMorphology): Int = tileOfGalaxyMorphology(morphology)

/**
 * 图集某一格在归一化坐标处的强度。
 *
 * 这是**唯一的形状真值**：贴图生成（`DeepSkyAtlas.kt`）与单测都调它，
 * 所以"画出来的样子"和"断言的样子"不可能漂移。
 *
 * @param tileIndex 图集格号（[deepSkyTileOf] 的输出）；越界返回 0
 * @param nx 格内横坐标，`−1`（左边缘）…`0`（中心）…`+1`（右边缘）
 * @param ny 格内纵坐标，`−1`（下边缘）…`+1`（上边缘）
 * @return 线性强度 0–1；格边缘严格归零（否则四边形会露出硬边方块）
 */
internal fun deepSkyTileIntensity(tileIndex: Int, nx: Float, ny: Float): Float {
    if (tileIndex < 0 || tileIndex >= DEEP_SKY_ATLAS_TILE_COUNT) return 0f
    val radius = hypot(nx, ny)
    if (radius >= 1f) return 0f
    val fade = discEdgeFade(radius)
    val value =
        when {
            tileIndex < TILE_SPIRAL_BASE ->
                ellipticalIntensity(radius, tileIndex - TILE_ELLIPTICAL_BASE)
            tileIndex < TILE_BARRED_SPIRAL_BASE ->
                spiralIntensity(nx, ny, radius, tileIndex - TILE_SPIRAL_BASE, barred = false)
            tileIndex < TILE_LENTICULAR ->
                spiralIntensity(nx, ny, radius, tileIndex - TILE_BARRED_SPIRAL_BASE, barred = true)
            tileIndex == TILE_LENTICULAR -> lenticularIntensity(radius)
            tileIndex == TILE_IRREGULAR -> irregularIntensity(nx, ny, radius)
            tileIndex == TILE_STAR_GRAINS -> starGrainIntensity(nx, ny, radius)
            tileIndex == TILE_PLANETARY_RING -> shellIntensity(nx, ny, radius)
            tileIndex == TILE_HII_PATCHES -> hiiPatchIntensity(nx, ny, radius)
            tileIndex == TILE_SUPERNOVA_SHELL -> supernovaShellIntensity(nx, ny, radius)
            tileIndex == TILE_REFLECTION_HAZE -> reflectionHazeIntensity(nx, ny, radius)
            else -> glareIntensityAt(radius)
        }
    return (value * fade).coerceIn(0f, 1f)
}

/**
 * 图集一格在某坐标处的**恒星族结构分解**：只服务"配色"，不影响形状真值。
 *
 * ## 为什么需要分解
 *
 * 星系不是"一种颜色"：核球由年老恒星组成（偏黄红），旋臂里有年轻恒星与电离氢区
 * （偏蓝、局部粉）。要有这个颜色差，就得先知道**同一像素里老星族与年轻星族各占多少**。
 * 形状函数（[deepSkyTileIntensity]）把两者加成一个强度，信息已经丢了，
 * 所以这里单独给出分项；两者**共用同一批参数**，不会出现"形状是旋臂、配色当核球"。
 *
 * ## 各字段的量纲
 *
 * 都是 0–1 的**相对强度**（与 [deepSkyTileIntensity] 同一套归一化，形状函数的输出）：
 * 只有彼此的比例有意义，绝对值不参与物理计算。
 *
 * @property bulge 老星族主导的部分：椭圆星系本体、旋涡核球、棒
 * @property disc 盘面"臂间"区域：以老星族为主、混少量年轻星
 * @property arm 旋臂 / 不规则星系的团块：以年轻星族为主
 * @property knot HII 团块（粉）：旋臂上噪声取高值的那些小块，比例上远小于 [arm]
 */
internal data class GalaxyStructure(
    val bulge: Float,
    val disc: Float,
    val arm: Float,
    val knot: Float,
) {
    /** 是否完全没有光（格边缘之外）：配色可以跳过。 */
    val isEmpty: Boolean
        get() = bulge <= 0f && disc <= 0f && arm <= 0f && knot <= 0f
}

/**
 * 图集一格的**恒星族结构**；不是星系格的返回 `null`。
 *
 * 返回 `null` 的格（弥散辉光 26、星团颗粒 27、星云 28–31）颜色由顶点色承担，
 * 图集里保持灰阶 —— 它们的颜色来自"类型"，不是内部结构。
 *
 * @param tileIndex 图集格号
 * @param nx 格内横坐标 `−1..1`
 * @param ny 格内纵坐标 `−1..1`
 * @return 结构分解；格号越界或不是星系时返回 `null`
 */
internal fun deepSkyGalaxyStructure(tileIndex: Int, nx: Float, ny: Float): GalaxyStructure? {
    if (tileIndex < 0 || tileIndex > TILE_IRREGULAR) return null
    val radius = hypot(nx, ny)
    if (radius >= 1f) return GalaxyStructure(0f, 0f, 0f, 0f)
    val fade = discEdgeFade(radius)
    return when {
        tileIndex < TILE_SPIRAL_BASE -> {
            val body = ellipticalIntensity(radius, tileIndex - TILE_ELLIPTICAL_BASE) * fade
            GalaxyStructure(bulge = body, disc = 0f, arm = 0f, knot = 0f)
        }
        tileIndex < TILE_BARRED_SPIRAL_BASE -> {
            val parts = spiralParts(nx, ny, radius, tileIndex - TILE_SPIRAL_BASE, barred = false)
            galaxyStructureOf(parts, fade, nx, ny)
        }
        tileIndex < TILE_LENTICULAR -> {
            val parts = spiralParts(nx, ny, radius, tileIndex - TILE_BARRED_SPIRAL_BASE, barred = true)
            galaxyStructureOf(parts, fade, nx, ny)
        }
        tileIndex == TILE_LENTICULAR -> {
            val disc = exp(-radius / LENTICULAR_DISC_SCALE) * LENTICULAR_DISC_WEIGHT
            val bulge = exp(-(radius / LENTICULAR_BULGE_SIZE).pow(2f)) * LENTICULAR_BULGE_WEIGHT
            GalaxyStructure(bulge = bulge * fade, disc = disc * fade, arm = 0f, knot = 0f)
        }
        else -> {
            // 不规则星系：没有核球，整块都是年轻星族 + 团块
            val body = irregularIntensity(nx, ny, radius) * fade
            GalaxyStructure(bulge = 0f, disc = 0f, arm = body, knot = body * armKnotMask(nx, ny))
        }
    }
}

/** 把旋涡的分项乘上边缘淡出，并补上 HII 团块权重。 */
private fun galaxyStructureOf(parts: SpiralParts, fade: Float, nx: Float, ny: Float): GalaxyStructure {
    val arm = parts.arm * fade
    return GalaxyStructure(
        bulge = parts.bulge * fade,
        disc = parts.disc * fade,
        arm = arm,
        // 团块只出现在臂上，且只有噪声取到高值的那几处
        knot = arm * armKnotMask(nx, ny),
    )
}

/**
 * 旋臂上 HII 团块的掩膜（0–1）。
 *
 * 用确定性噪声取高值区，而不是随机撒点：图集只建一次，但"每次启动同一张图"
 * 仍是硬要求（否则截图对比失效）。阈值取得高（0.62 起）是为了让团块**稀疏**——
 * 真实旋涡星系里 HII 区只占臂上很小一段面积，铺满就等于把整条臂染粉。
 */
private fun armKnotMask(nx: Float, ny: Float): Float {
    val noise = fractalNoise(nx * HII_KNOT_NOISE_SCALE + HII_KNOT_NOISE_OFFSET, ny * HII_KNOT_NOISE_SCALE)
    val t = ((noise - HII_KNOT_THRESHOLD) / HII_KNOT_RAMP).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 恒星族结构分解的旋涡分项（强度，已含盘标长 / 臂 / 棒）。 */
private data class SpiralParts(val disc: Float, val arm: Float, val bulge: Float)

/**
 * 表面亮度 → 显示强度修正（0–1）。
 *
 * ## 为什么"同样的星等、不同的面亮度"必须画得不一样
 *
 * 视星等是**总光通量**。一个 9 等的致密星系与一个 9 等的弥散星系，
 * 总光一样，但前者集中在一个小圆面、后者摊开成一片雾 —— 眼睛看到的是后者几乎消失。
 * 星表里的 `SurfBr`（mag/arcsec²，25 等/平方角秒等照度内）就是这个量。
 *
 * ## 映射为什么是线性的、且有下限
 *
 * OpenNGC 实测区间 18.4–28.5；低于约 25.5 的弥散天体在真实天空里已接近肉眼极限。
 * 直接按 `10^(−0.4·SB)` 换算会跨越 4 个数量级，只有几个亮星系可见 ——
 * 所以映射成 `0.55 … 1.0` 的**温和修正**：它只调整层次，不决定可见性
 * （可见性由总星等的映射决定，见 `DeepSkyMesh.displayBrightness`）。
 *
 * @param surfaceBrightness `SurfBr`（mag/arcsec²）；`null`（未记录）返回 1.0，不做修正
 * @return 乘到顶点色强度上的系数，`[SURFACE_BRIGHTNESS_FLOOR] … 1.0`
 */
internal fun surfaceBrightnessFactor(surfaceBrightness: Float?): Float {
    val value = surfaceBrightness ?: return 1f
    val normalized =
        ((SURFACE_BRIGHTNESS_DIMMEST - value) / (SURFACE_BRIGHTNESS_DIMMEST - SURFACE_BRIGHTNESS_BRIGHTEST))
            .coerceIn(0f, 1f)
    return SURFACE_BRIGHTNESS_FLOOR + (1f - SURFACE_BRIGHTNESS_FLOOR) * normalized
}

/**
 * 圆盘边缘的淡出（`r` 从 `1−宽度` 到 `1` 之间把强度压到 0）。
 *
 * 没有它，贴图格的**方形边缘**会露出来：四边形是按椭圆尺寸建的，
 * 而格是正方形，四角方向强度不为零时就是一个亮角。
 */
private fun discEdgeFade(radius: Float): Float {
    val t = ((1f - radius) / EDGE_FADE_WIDTH).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * 椭圆星系：de Vaucouleurs `r^(1/4)` 律。
 *
 * `I(r) = I₀ × exp(−7.669 × ((r/r_e)^(1/4) − 1))` —— 该式在 `r = r_e` 处等于 `I₀`，
 * 是椭圆星系表面亮度分布的标准经验律（de Vaucouleurs 1948）。
 *
 * ## 为什么 `r_e` 取 0.24–0.28，而不是外行直觉的 0.05
 *
 * 四边形是按星表的 `MajAx` 建的，四边形的半径 ≈ `R₂₅`（25 mag/arcsec² 等照度线）。
 * 观测统计上 `r_e ≈ R₂₅ / 4`（de Vaucouleurs 律在 `4 r_e` 处刚好落到约 24.5 等），
 * 所以归一化到"四边形半径 = 1"之后 `r_e` 必须是 0.25 量级。
 * 取 0.05 会让整个星系缩成一个中心亮点、四周全黑 —— 第一版就是这个错。
 *
 * 再乘 [ELLIPTICAL_PEAK] 让中心不长时间顶在饱和值 1（否则中心是一块平顶白盘）。
 *
 * 阶段码 `E0…E7` 在星表里表示**椭率**（不是浓度）。椭率已经由网格的短轴 / 长轴
 * 提供（`MinAx / MajAx`），所以这里只用阶段码做一点**显示约定**的浓度变化：
 * 晚型（E7）略更集中。这不冒充物理，注释写清是为了下次不被误读成"实测参数"。
 *
 * @param radius 归一化半径 `0..1`
 * @param stage 阶段码 `0..7`
 */
private fun ellipticalIntensity(radius: Float, stage: Int): Float {
    val effectiveRadius = ELLIPTICAL_EFFECTIVE_RADIUS_BASE - stage * ELLIPTICAL_EFFECTIVE_RADIUS_STEP
    val scaled = (radius / effectiveRadius).coerceAtLeast(1e-4f).pow(0.25f)
    // `r^(1/4)` 在 r→0 处发散（真实星系中心也确实极亮），这里把指数夹到 0：
    // 中心到 r_e 之间落在平坦的峰值上，不会溢出成"无穷大后整块变白"
    val exponent = (-DE_VAUCOULEURS_K * (scaled - 1f)).coerceAtMost(0f)
    return (ELLIPTICAL_PEAK * exp(exponent)).coerceIn(0f, 1f)
}

/**
 * 旋涡 / 棒旋星系：指数盘 + 对数螺旋臂 + 核球（+ 棒）。
 *
 * 模型取自密度波图像的**外观**近似（不是流体解）：
 * - 盘：`exp(−r/h)`，标长 `h` 随阶段变长（晚型盘更大更散）；
 * - 臂：对数螺线 `θ_arm = ln(r)/tan(pitch)`，螺距角随阶段从 10° 张到 27.5°；
 *   早期型缠得紧、晚期型张得开，与哈勃序列的定性特征一致；
 * - 核球：中心高斯，早期型更大；
 * - 棒：只有棒旋才画，早期型更长（`SBa` 的棒最显著）。
 *
 * @param nx 格内横坐标 `−1..1`
 * @param ny 格内纵坐标 `−1..1`
 * @param radius 归一化半径
 * @param stage 阶段码 `0..7`
 * @param barred 是否有棒
 */
private fun spiralIntensity(nx: Float, ny: Float, radius: Float, stage: Int, barred: Boolean): Float {
    val parts = spiralParts(nx, ny, radius, stage, barred)
    return (parts.disc + parts.arm + parts.bulge).coerceIn(0f, 1f)
}

/**
 * 旋涡 / 棒旋的**分项强度**（盘面臂间 / 旋臂 / 核球与棒）。
 *
 * 抽成独立函数是为了让配色（[deepSkyGalaxyStructure]）与形状（[spiralIntensity]）
 * 用同一批参数：分成两套写法，某次调参就会出现"臂在左边、蓝色在右边"。
 */
private fun spiralParts(nx: Float, ny: Float, radius: Float, stage: Int, barred: Boolean): SpiralParts {
    val safeRadius = radius.coerceAtLeast(1e-4f)
    val discScale = SPIRAL_DISC_SCALE_BASE + stage * SPIRAL_DISC_SCALE_STEP
    val disc = exp(-safeRadius / discScale)

    val pitchDegrees = SPIRAL_PITCH_BASE_DEG + stage * SPIRAL_PITCH_STEP_DEG
    val pitchRadians = Math.toRadians(pitchDegrees.toDouble()).toFloat()
    val theta = atan2(ny, nx)
    val armPhase = ln(safeRadius) / tan(pitchRadians)
    var armPeak = 0f
    repeat(SPIRAL_ARM_COUNT) { armIndex ->
        val phase = armPhase + armIndex * TWO_PI / SPIRAL_ARM_COUNT
        val delta = angularDifference(theta, phase)
        val intensity = exp(-(delta / SPIRAL_ARM_HALF_WIDTH_RAD).pow(2f))
        if (intensity > armPeak) armPeak = intensity
    }
    // 核球附近不画臂（那里由核球主导，真实星系核球里也看不到旋臂）
    val armCoverage = smoothStep(((safeRadius - ARM_INNER_RADIUS) / ARM_RAMP_WIDTH).coerceIn(0f, 1f))

    val bulgeSize = SPIRAL_BULGE_SIZE_BASE + (7 - stage) * SPIRAL_BULGE_SIZE_STEP
    val bulge = exp(-(safeRadius / bulgeSize).pow(2f)) * SPIRAL_BULGE_WEIGHT

    var central = bulge
    if (barred) {
        val barLength = BARRED_BAR_LENGTH_BASE - stage * BARRED_BAR_LENGTH_STEP
        val barThickness = BARRED_BAR_THICKNESS_BASE - stage * BARRED_BAR_THICKNESS_STEP
        val bar =
            exp(-((nx / barLength).pow(2f) + (ny / barThickness).pow(2f)))
        central += bar * BARRED_BAR_WEIGHT
    }
    return SpiralParts(
        disc = disc * SPIRAL_ARM_DISC_BASE,
        arm = disc * SPIRAL_ARM_GAIN * armPeak * armCoverage,
        bulge = central,
    )
}

/** 透鏡星系 `S0`：有盘、有核球，但**没有**旋臂（盘是平滑的指数分布）。 */
private fun lenticularIntensity(radius: Float): Float {
    val disc = exp(-radius / LENTICULAR_DISC_SCALE)
    val bulge = exp(-(radius / LENTICULAR_BULGE_SIZE).pow(2f)) * LENTICULAR_BULGE_WEIGHT
    return (disc * LENTICULAR_DISC_WEIGHT + bulge).coerceIn(0f, 1f)
}

/** 不规则星系：确定性的团块噪声，没有对称结构。 */
private fun irregularIntensity(nx: Float, ny: Float, radius: Float): Float {
    val clumps = fractalNoise(nx * IRREGULAR_NOISE_SCALE + IRREGULAR_NOISE_OFFSET, ny * IRREGULAR_NOISE_SCALE)
    val envelope = exp(-radius / IRREGULAR_ENVELOPE_SCALE)
    // 基础项保证中心不会因为噪声恰好取到 0 而整块黑掉（噪声在格点 (0,0) 处恒为 0）
    return ((IRREGULAR_BASE_WEIGHT + clumps) * envelope * IRREGULAR_GAIN).coerceIn(0f, 1f)
}

/**
 * 星团：一个亮核 + 一圈确定性的小亮点。
 *
 * 亮点**不做随机**：位置由下标做黄金角螺旋排布（`137.5°`），
 * 这样同一个格每次生成完全一致（贴图只需建一次，但可复现仍是硬要求）。
 */
private fun starGrainIntensity(nx: Float, ny: Float, radius: Float): Float {
    var value = exp(-(radius / STAR_CLUSTER_CORE_SIZE).pow(2f)) * STAR_CLUSTER_CORE_WEIGHT
    repeat(STAR_CLUSTER_GRAIN_COUNT) { index ->
        val angle = index * GOLDEN_ANGLE_RAD
        // 让亮点铺到 r≈0.75 的圆盘里（开方使面密度均匀）
        val grainRadius = sqrt((index + 0.5f) / STAR_CLUSTER_GRAIN_COUNT) * STAR_CLUSTER_GRAIN_RADIUS
        val gx = grainRadius * kotlin.math.cos(angle)
        val gy = grainRadius * sin(angle)
        val dx = nx - gx
        val dy = ny - gy
        val distanceSquared = dx * dx + dy * dy
        value += exp(-distanceSquared / (STAR_CLUSTER_GRAIN_SIZE * STAR_CLUSTER_GRAIN_SIZE)) * STAR_CLUSTER_GRAIN_WEIGHT
    }
    return value.coerceIn(0f, 1f)
}

/** 行星状星云：中心星 + 一圈明显的壳层（真实形态是环 / 蝶形，环是最常见的一类）。 */
private fun shellIntensity(nx: Float, ny: Float, radius: Float): Float {
    // 双极喷流形成两瓣，湍流改变壳面半径；壳内保留弥散光，不画等亮圆周。
    val turbulence = fractalNoise(nx * 3.8f + 4.1f, ny * 4.6f)
    val lobe = nx * nx / (radius * radius + 0.01f)
    val rim = PLANETARY_RING_RADIUS + (turbulence - 0.5f) * 0.30f - (1f - lobe) * 0.14f
    val shell = exp(-((radius - rim) / PLANETARY_RING_WIDTH).pow(2f))
    val gas = exp(-3.8f * radius * radius) * (0.18f + 0.28f * turbulence)
    val core = exp(-(radius / PLANETARY_CORE_SIZE).pow(2f)) * PLANETARY_CORE_WEIGHT
    return (gas + shell * PLANETARY_RING_WEIGHT * lobe * (0.25f + turbulence) + core).coerceIn(0f, 1f)
}

/** 电离氢区：中心亮团 + 噪声状的丝状边缘（真实 HII 区被尘埃切得很碎）。 */
private fun hiiPatchIntensity(nx: Float, ny: Float, radius: Float): Float {
    val noise = fractalNoise(nx * HII_NOISE_SCALE + HII_NOISE_OFFSET, ny * HII_NOISE_SCALE)
    val envelope = exp(-radius / HII_ENVELOPE_SCALE)
    return ((HII_CORE_WEIGHT + HII_NOISE_WEIGHT * noise) * envelope).coerceIn(0f, 1f)
}

/** 超新星遗迹：带噪声的薄壳（真实的 SNR 是丝状壳层，不是均匀圆环）。 */
private fun supernovaShellIntensity(nx: Float, ny: Float, radius: Float): Float {
    // 遗迹沿密度突变处出现断裂的激波丝，背面仅留下很淡的内辉。
    val cloud = fractalNoise(nx * 2.8f + 7f, ny * 2.8f)
    val grain = fractalNoise(nx * SUPERNOVA_NOISE_SCALE, ny * SUPERNOVA_NOISE_SCALE)
    val front = SUPERNOVA_SHELL_RADIUS + (cloud - 0.5f) * 0.48f + (grain - 0.5f) * 0.19f
    val shock = exp(-((radius - front) / SUPERNOVA_SHELL_WIDTH).pow(2f))
    val arcs = smoothStep((grain + 0.25f * ny - 0.39f) / 0.32f)
    return (shock * arcs * SUPERNOVA_SHELL_WEIGHT + 0.24f * cloud * exp(-3f * radius * radius)).coerceIn(0f, 1f)
}

/** 反射星云：平滑的宽晕（尘埃散射星光，没有发射线结构）。 */
private fun reflectionHazeIntensity(nx: Float, ny: Float, radius: Float): Float {
    val noise = 0.75f + 0.25f * fractalNoise(nx * REFLECTION_NOISE_SCALE, ny * REFLECTION_NOISE_SCALE)
    return (exp(-radius / REFLECTION_HAZE_SCALE) * noise * REFLECTION_HAZE_WEIGHT).coerceIn(0f, 1f)
}

/**
 * 两个方向角之间的**最短夹角**（弧度，`−π..π`）。
 *
 * 直接用 `theta − phase` 会在 `±π` 处出现一条假缝（螺旋臂在 180° 处断开），
 * 因为角是模 `2π` 的。
 */
private fun angularDifference(a: Float, b: Float): Float {
    var delta = a - b
    while (delta > PI_F) delta -= TWO_PI
    while (delta < -PI_F) delta += TWO_PI
    return delta
}

/** `t²(3−2t)`，输入已夹到 `0..1`。 */
private fun smoothStep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

/**
 * 确定性的二维分形噪声（4 个八度）。
 *
 * 用哈希值噪声而不是 `Random`：同一坐标必须永远得到同一个值，
 * 否则"同一张图集每次启动都不一样"会让截图对比失效。
 *
 * @param x 横向坐标（无量纲）
 * @param y 纵向坐标（无量纲）
 * @return 0–1
 */
private fun fractalNoise(x: Float, y: Float): Float {
    var amplitude = 0.5f
    var frequency = 1f
    var sum = 0f
    repeat(NOISE_OCTAVES) {
        sum += valueNoise(x * frequency, y * frequency) * amplitude
        frequency *= 2f
        amplitude *= 0.5f
    }
    // 四个八度的最大和是 0.5+0.25+0.125+0.0625 = 0.9375，归一化到 0..1
    return (sum / NOISE_NORMALIZATION).coerceIn(0f, 1f)
}

/** 双线性插值的值噪声；格点值由 [hash2] 给出。 */
private fun valueNoise(x: Float, y: Float): Float {
    val x0 = kotlin.math.floor(x)
    val y0 = kotlin.math.floor(y)
    val fx = x - x0
    val fy = y - y0
    val sx = fx * fx * (3f - 2f * fx)
    val sy = fy * fy * (3f - 2f * fy)
    val ix0 = x0.toInt()
    val iy0 = y0.toInt()
    val n00 = hash2(ix0, iy0)
    val n10 = hash2(ix0 + 1, iy0)
    val n01 = hash2(ix0, iy0 + 1)
    val n11 = hash2(ix0 + 1, iy0 + 1)
    val top = n00 + (n10 - n00) * sx
    val bottom = n01 + (n11 - n01) * sx
    return top + (bottom - top) * sy
}

/** 整数格点 → `0..1` 的确定性哈希（基于 splitmix 风格位混合）。 */
private fun hash2(x: Int, y: Int): Float {
    var h = x * 374_761_393 + y * 668_265_263
    h = (h xor (h shr 13)) * 1_274_126_177
    h = h xor (h shr 16)
    return (h and 0xFFFF) / 65_535f
}

private const val PI_F = 3.1415927f
private const val TWO_PI = 6.2831855f

/** 黄金角（弧度）：137.507°。用下标乘它得到均匀铺开的螺旋点阵。 */
private const val GOLDEN_ANGLE_RAD = 2.3999632f

/** 圆盘边缘淡出宽度（归一化半径）：最后 12% 半径内压到 0。 */
private const val EDGE_FADE_WIDTH = 0.12f

/** 椭圆星系的有效半径基准（E0），见 [ellipticalIntensity] 的推导。 */
private const val ELLIPTICAL_EFFECTIVE_RADIUS_BASE = 0.28f

/** 阶段每加 1，有效半径收缩多少（E7 ≈ 0.24）。 */
private const val ELLIPTICAL_EFFECTIVE_RADIUS_STEP = 0.0057f

/** 椭圆星系中心亮度：略低于 1，避免中心摊成一块平顶白盘。 */
private const val ELLIPTICAL_PEAK = 0.95f

/** de Vaucouleurs 律的系数（原文 7.669）。 */
private const val DE_VAUCOULEURS_K = 7.669f

/** 旋涡盘标长（Sa）。 */
private const val SPIRAL_DISC_SCALE_BASE = 0.28f

/** 阶段每加 1，盘标长增加多少。 */
private const val SPIRAL_DISC_SCALE_STEP = 0.022f

/** 旋臂条数。两条是绝大多数"大设计"旋涡星系的形态。 */
private const val SPIRAL_ARM_COUNT = 2

/** 螺距角基准（Sa）：10°。 */
private const val SPIRAL_PITCH_BASE_DEG = 10f

/** 阶段每加 1，螺距角增加多少度。 */
private const val SPIRAL_PITCH_STEP_DEG = 2.5f

/** 旋臂的角向半宽（弧度）：0.42 rad ≈ 24°。 */
private const val SPIRAL_ARM_HALF_WIDTH_RAD = 0.42f

/** 旋臂覆盖起始半径：核球内不画臂。 */
private const val ARM_INNER_RADIUS = 0.10f

/** 旋臂从起始半径到全强度所需的半径增量。 */
private const val ARM_RAMP_WIDTH = 0.14f

/** 盘在"臂间"区域的相对强度。 */
private const val SPIRAL_ARM_DISC_BASE = 0.34f

/** 臂上相对臂间的额外强度。 */
private const val SPIRAL_ARM_GAIN = 1.55f

/** 核球尺寸（Sa）。 */
private const val SPIRAL_BULGE_SIZE_BASE = 0.075f

/** 阶段每加 1，核球尺寸变化多少（晚型核球更小）。 */
private const val SPIRAL_BULGE_SIZE_STEP = 0.004f

/** 核球中心强度。 */
private const val SPIRAL_BULGE_WEIGHT = 0.85f

/** 棒长（SBa）。 */
private const val BARRED_BAR_LENGTH_BASE = 0.52f

/** 阶段每加 1，棒长收缩多少。 */
private const val BARRED_BAR_LENGTH_STEP = 0.03f

/** 棒厚（SBa）。 */
private const val BARRED_BAR_THICKNESS_BASE = 0.075f

/** 阶段每加 1，棒厚收缩多少。 */
private const val BARRED_BAR_THICKNESS_STEP = 0.004f

/** 棒的强度。 */
private const val BARRED_BAR_WEIGHT = 0.95f

/** 透鏡星系盘标长。 */
private const val LENTICULAR_DISC_SCALE = 0.24f

/** 透鏡星系盘强度。 */
private const val LENTICULAR_DISC_WEIGHT = 0.75f

/** 透鏡星系核球尺寸。 */
private const val LENTICULAR_BULGE_SIZE = 0.09f

/** 透鏡星系核球强度。 */
private const val LENTICULAR_BULGE_WEIGHT = 0.8f

/** 不规则星系的噪声频率。 */
private const val IRREGULAR_NOISE_SCALE = 3.2f

/** 不规则星系的外廓标长。 */
private const val IRREGULAR_ENVELOPE_SCALE = 0.42f

/** 不规则星系的整体增益。 */
private const val IRREGULAR_GAIN = 1.35f

/** 不规则星系的基础亮度（叠在噪声上，保证中心不因噪声恰好为 0 而消失）。 */
private const val IRREGULAR_BASE_WEIGHT = 0.25f

/** 不规则星系的噪声坐标偏移（与 HII 区错开，避免两格画出同一张噪声）。 */
private const val IRREGULAR_NOISE_OFFSET = 4.7f

/** 星团核的尺寸。 */
private const val STAR_CLUSTER_CORE_SIZE = 0.16f

/** 星团核的强度。 */
private const val STAR_CLUSTER_CORE_WEIGHT = 0.55f

/** 星团里"成员星"的个数。 */
private const val STAR_CLUSTER_GRAIN_COUNT = 26

/** 成员星铺开的半径。 */
private const val STAR_CLUSTER_GRAIN_RADIUS = 0.78f

/** 单个成员星的尺寸。 */
private const val STAR_CLUSTER_GRAIN_SIZE = 0.055f

/** 单个成员星的强度。 */
private const val STAR_CLUSTER_GRAIN_WEIGHT = 0.30f

/** 行星状星云壳层半径。 */
private const val PLANETARY_RING_RADIUS = 0.55f

/** 行星状星云壳层厚度。 */
private const val PLANETARY_RING_WIDTH = 0.14f

/** 行星状星云壳层强度。 */
private const val PLANETARY_RING_WEIGHT = 0.9f

/** 行星状星云中心星尺寸。 */
private const val PLANETARY_CORE_SIZE = 0.07f

/** 行星状星云中心星强度。 */
private const val PLANETARY_CORE_WEIGHT = 0.7f

/** HII 区噪声频率。 */
private const val HII_NOISE_SCALE = 3.6f

/** HII 区噪声的坐标偏移（避免与不规则星系画出同一张噪声）。 */
private const val HII_NOISE_OFFSET = 11.3f

/** HII 区外廓标长。 */
private const val HII_ENVELOPE_SCALE = 0.34f

/** HII 区的基础强度。 */
private const val HII_CORE_WEIGHT = 0.35f

/** HII 区噪声的贡献。 */
private const val HII_NOISE_WEIGHT = 1.05f

/** 超新星遗迹壳层半径。 */
private const val SUPERNOVA_SHELL_RADIUS = 0.62f

/** 超新星遗迹壳层厚度。 */
private const val SUPERNOVA_SHELL_WIDTH = 0.10f

/** 超新星遗迹噪声频率。 */
private const val SUPERNOVA_NOISE_SCALE = 5.5f

/** 超新星遗迹壳层强度。 */
private const val SUPERNOVA_SHELL_WEIGHT = 1.0f

/** 反射星云噪声频率。 */
private const val REFLECTION_NOISE_SCALE = 2.2f

/** 反射星云外廓标长。 */
private const val REFLECTION_HAZE_SCALE = 0.40f

/** 反射星云强度。 */
private const val REFLECTION_HAZE_WEIGHT = 0.95f

/** 旋臂上 HII 团块的噪声频率：比盘面结构更细，团块才是一小块一小块，而不是整条臂。 */
private const val HII_KNOT_NOISE_SCALE = 5.2f

/** HII 团块噪声的坐标偏移（与不规则星系 / 独立 HII 区格错开，避免三处画出同一张噪声）。 */
private const val HII_KNOT_NOISE_OFFSET = 17.9f

/** HII 团块的噪声阈值：噪声低于它就不算团块（让团块稀疏）。 */
private const val HII_KNOT_THRESHOLD = 0.62f

/** 阈值以上的过渡宽度：0.12 的斜坡让团块边缘不至于是一圈硬边。 */
private const val HII_KNOT_RAMP = 0.12f

/** 噪声八度数。 */
private const val NOISE_OCTAVES = 4

/** 四个八度的幅值和（见 [fractalNoise]）。 */
private const val NOISE_NORMALIZATION = 0.9375f

/** 面亮度映射的"最暗"端（mag/arcsec²）：接近肉眼极限。 */
private const val SURFACE_BRIGHTNESS_DIMMEST = 25.5f

/** 面亮度映射的"最亮"端（mag/arcsec²）：致密亮星系。 */
private const val SURFACE_BRIGHTNESS_BRIGHTEST = 18.0f

/** 面亮度修正的下限：再弥散也不压到 0（否则"看不见"与"没有这个天体"分不清）。 */
private const val SURFACE_BRIGHTNESS_FLOOR = 0.55f
