package com.spacetraveler.atmosphere

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 气巨 / 冰巨的**表面外观配方**（2026-11-23 用户口径重做）：
 * 「光谱海 + 全云天空 + 贴身云团」。
 *
 * ## 为什么改成这一套（推翻 2026-11-23 上半天的超临界剖面）
 *
 * 旧口径按天文事实画「超临界流体、没有液面、软边界」——物理上是对的，但**画面不成立**：
 * 实测（模拟器、木星 5 m / 100 m）整窗是一片灰蓝霾，没有可辨认的液面、没有云块，
 * 用户判定"效果很差"。新的口径优先保证**看得见的因果**（P2）：脚下是液体、头顶是云、
 * 身边有云团，颜色与天体绑定。
 *
 * | 要求（用户原话） | 本类的落点 |
 * | --- | --- |
 * | 表面全是液态水面，颜色用天体光谱色 | [spectralColor]（海面深色）+ [spectralHighlight]（涟漪亮部） |
 * | 天空完全被体积云遮盖 | [cloudWall]：地平线以上**没有一秒**透出星空，`skyColorInto` 永远返回不透明 |
 * | 附近随处可见同色体积云、任何高度都有 | [CloudBlob] 云团场：格子锚在**眼位**上，所以玩家飞到任何高度，身边都有云 |
 *
 * ## 为什么"光谱色"不取色板
 *
 * 色板（`PlanetAppearance.palette`）是**云顶反照率**——那是大气顶被照亮的云带颜色，
 * 与深层的流体／液面颜色不是一回事。真实气巨的色调由吸收物决定（Tholin、氨、甲烷、
 * 碱金属……），所以这里用**天体种子**确定性选一种深色，同种子同宇宙、不同天体不同色族：
 * 深红 / 深琥珀 / 深绿 / 深青 / 深蓝 / 深紫。
 *
 * 代价（写清楚，别当成没发生）：从外面看（T0/T1）仍然是色板的条带色，
 * 进入大气后换成光谱色 —— 这是一次**有意**的换色族，不是"同一片地表换脸"，
 * 因为外面看到的是云顶、里面看到的是液面。
 *
 * ## 与 GPU 窗面的一致性
 *
 * 本类是**纯函数 + 常量**的唯一来源：CPU 光栅（`GasGiantSurfacePainter`）直接调它，
 * `planetSurface.glsl` / `planetSurfaceLite.glsl` 用手写镜像（`PS_GAS_*` 常量与
 * `psGasSea` / `psGasSky` / `psGasCloudAlpha`）。两边的色板通过
 * [palette] 传进着色器的 `p0..p4` 端口，所以**颜色只有一份**，镜像的只是公式。
 *
 * @param seed 天体种子（云团格子与"选哪一种光谱色"都由它决定）
 * @param spectralColor 海面深色（线性光，p0）
 * @param spectralHighlight 海面涟漪亮部（线性光，p1）
 * @param cloudLit 云团受光色（线性光，p2）
 * @param cloudShadow 云团暗部（线性光，p3；当前只给 CPU 的云团底部做读数，着色器留给后续）
 * @param cloudWall 天空云墙色（线性光，p4）
 */
class GasGiantSeaSkin private constructor(
    val seed: Long,
    val spectralColor: LinearColor,
    val spectralHighlight: LinearColor,
    val cloudLit: LinearColor,
    val cloudShadow: LinearColor,
    val cloudWall: LinearColor,
) {

    /**
     * 交给着色器 `p0..p4` 的**唯一色板**（顺序即端口顺序）。
     *
     * 顺序不能改：`planetSurface*.glsl` 的气巨分支按 `p0` 海面 / `p1` 亮部 /
     * `p2` 云受光 / `p3` 云暗部 / `p4` 云墙读取。
     */
    val palette: List<LinearColor> =
        listOf(spectralColor, spectralHighlight, cloudLit, cloudShadow, cloudWall)

    /** 云团格子的哈希源：与云墙噪声分开一个域，避免"云团正好落在噪声极值上"。 */
    private val cloudNoise = ValueNoise3(seed xor CLOUD_SEED_SALT)

    /**
     * 光谱海的颜色（**零分配**，热循环用）。
     *
     * 组成：涟漪（两层解析正弦，波长 [RIPPLE_WAVELENGTH_M]）→ 海面与亮部插值 →
     * 按距离混进云墙色（雾）→ 叠上眼与海面之间的云团。
     *
     * @param rayEast 单位视线在局部 ENU 的东分量
     * @param rayNorth 同上，北分量
     * @param rayUp 同上，天顶分量（+1 = 抬头）
     * @param distanceM 眼到命中点的距离（米）
     * @param eyeAltitudeM 眼相对流体层顶的高程（米，≥ 0）
     * @param out 写入线性 RGB（0–1）
     */
    fun seaColorInto(
        rayEast: Double,
        rayNorth: Double,
        rayUp: Double,
        distanceM: Double,
        eyeAltitudeM: Double,
        out: MutableLinearRgb,
    ) {
        // ── 涟漪：两层低频正弦。用"命中点相对眼的米数"而不是天体坐标，
        //    避免 direction × R/λ 的大数相减值（贴地时 R/λ 到 1e6，float32 没有小数位）。
        val hitEastM = rayEast * distanceM
        val hitNorthM = rayNorth * distanceM
        val u = hitEastM / RIPPLE_WAVELENGTH_M
        val v = hitNorthM / RIPPLE_WAVELENGTH_M
        val waveA = sin(u * 3.1 + v * 1.7) * sin(v * 2.9 - u * 1.3)
        val waveB = sin(u * 7.3 - v * 5.1) * sin(v * 6.1 + u * 4.3)
        val ripple = 0.5 + 0.5 * (0.65 * waveA + 0.35 * waveB)
        val mix = RIPPLE_MIX * ripple
        var red = spectralColor.r + (spectralHighlight.r - spectralColor.r) * mix
        var green = spectralColor.g + (spectralHighlight.g - spectralColor.g) * mix
        var blue = spectralColor.b + (spectralHighlight.b - spectralColor.b) * mix

        // ── 距离雾：液面越远越接近云墙色。这不是"装饰"：它同时承担
        //    「液面与气体之间界限模糊」这一条 —— 远处没有一条硬地平线。
        val fog = (1.0 - exp(-distanceM / SEA_FOG_DISTANCE_M)) * SEA_FOG_MAX
        red += (cloudWall.r - red) * fog
        green += (cloudWall.g - green) * fog
        blue += (cloudWall.b - blue) * fog

        // ── 眼与海面之间的云团：云在任何高度都有，所以低头也要能看见。
        val alpha = cloudAlpha(rayEast, rayNorth, rayUp, eyeAltitudeM) * SEA_BLOB_SHARE
        val litRed = cloudLit.r * SEA_BLOB_LIT_LEVEL
        val litGreen = cloudLit.g * SEA_BLOB_LIT_LEVEL
        val litBlue = cloudLit.b * SEA_BLOB_LIT_LEVEL
        red += (litRed - red) * alpha
        green += (litGreen - green) * alpha
        blue += (litBlue - blue) * alpha

        out.set(red.toFloat(), green.toFloat(), blue.toFloat())
    }

    /**
     * 天空（地平线以上）的颜色：**完全不透明的云墙** + 贴身云团。
     *
     * 云墙本身带两层噪声起伏（不至于是一块死色），云团再叠上去形成"附近随处可见的云块"。
     * 返回的颜色一定不透明，所以气巨的天空里**没有星空、没有太阳**。
     *
     * @param directionBodyX 视线在天体坐标系的单位方向 X（噪声采样用）
     * @param directionBodyY 同上，Y
     * @param directionBodyZ 同上，Z
     * @param rayEast 单位视线在局部 ENU 的东分量
     * @param rayNorth 同上，北分量
     * @param rayUp 同上，天顶分量
     * @param eyeAltitudeM 眼相对流体层顶的高程（米）
     * @param noise 与天体种子绑定的噪声（调用方复用实例）
     * @param out 写入线性 RGB（0–1）
     */
    fun skyColorInto(
        directionBodyX: Double,
        directionBodyY: Double,
        directionBodyZ: Double,
        rayEast: Double,
        rayNorth: Double,
        rayUp: Double,
        eyeAltitudeM: Double,
        noise: ValueNoise3,
        out: MutableLinearRgb,
    ) {
        val variation =
            noise.fbm(
                directionBodyX * SKY_NOISE_CELLS,
                directionBodyY * SKY_NOISE_CELLS,
                directionBodyZ * SKY_NOISE_CELLS,
                octaves = 2,
            )
        val level = SKY_LEVEL_BASE + SKY_LEVEL_RANGE * variation
        var red = cloudWall.r * level
        var green = cloudWall.g * level
        var blue = cloudWall.b * level

        val alpha = cloudAlpha(rayEast, rayNorth, rayUp, eyeAltitudeM)
        val lit = BLOB_LIT_BASE + BLOB_LIT_RANGE * variation
        red += (cloudLit.r * lit - red) * alpha
        green += (cloudLit.g * lit - green) * alpha
        blue += (cloudLit.b * lit - blue) * alpha

        out.set(red.toFloat(), green.toFloat(), blue.toFloat())
    }

    /**
     * 贴身云团的累积不透明度（0–1）。
     *
     * ## 几何
     *
     * 云团落在边长 [CLOUD_CELL_M] 的立方格子里，格子**锚在眼位**上（x / y 以眼为原点，
     * z 用绝对高程）——所以玩家飞到任何高度，身边都有云团（用户要求的"任何高度都有"）。
     * 每格一片，取眼所在格与相邻的 2×2×2 共 8 片。
     *
     * ## 为什么用解析球体而不是 3D 噪声步进
     *
     * 光栅是 CPU 逐纹素跑的（一扇窗 8,992 纹素），每像素 27 次噪声采样会把
     * 单片成本从 17–34 ms 推到 60 ms+。球心 / 半径是**每次绘制算一次**的常量，
     * 每像素只做 8 次射线-球最近距离判定（每次约 10 次浮点运算）。
     *
     * ## 与着色器的镜像
     *
     * `planetSurface.glsl` 的 `psGasCloudAlpha` 是同一套格子 / 抖动 / 衰减；
     * 哈希用 `psHash3`（与 CPU 的 `ValueNoise3.hash` 逐位一致）。
     *
     * @param rayEast 单位视线东分量
     * @param rayNorth 单位视线北分量
     * @param rayUp 单位视线天顶分量
     * @param eyeAltitudeM 眼相对流体层顶的高程（米）
     * @return 该视线上累积的云团不透明度（0 = 没有云，1 = 完全挡住）
     */
    fun cloudAlpha(rayEast: Double, rayNorth: Double, rayUp: Double, eyeAltitudeM: Double): Double {
        var accumulated = 0.0
        val baseCellZ = kotlin.math.floor(eyeAltitudeM / CLOUD_CELL_M).toInt()
        for (cellX in -1..0) {
            for (cellY in -1..0) {
                for (cellZOffset in -1..0) {
                    val cellZ = baseCellZ + cellZOffset
                    // 抖动：每片在自己的格子里偏 0.15–0.85 格，避免所有云心都落在格点上
                    val jitterEast = 0.15 + 0.70 * cellHash(cellX, cellY, cellZ, SALT_EAST)
                    val jitterNorth = 0.15 + 0.70 * cellHash(cellX, cellY, cellZ, SALT_NORTH)
                    val jitterUp = 0.15 + 0.70 * cellHash(cellX, cellY, cellZ, SALT_UP)
                    val centerEast = (cellX + jitterEast) * CLOUD_CELL_M
                    val centerNorth = (cellY + jitterNorth) * CLOUD_CELL_M
                    // 格心用**绝对高程**再减眼高：云团不跟着玩家升降，而是玩家穿过它们
                    val centerUp = ((cellZ + jitterUp) * CLOUD_CELL_M) - eyeAltitudeM
                    val radius =
                        CLOUD_RADIUS_MIN_M +
                            (CLOUD_RADIUS_MAX_M - CLOUD_RADIUS_MIN_M) *
                            cellHash(cellX, cellY, cellZ, SALT_RADIUS)

                    // 射线与球心最近点的参数：t ≤ 0 表示整团在眼睛背后
                    val alongM = centerEast * rayEast + centerNorth * rayNorth + centerUp * rayUp
                    if (alongM <= 0.0) continue
                    val perpendicularSquared =
                        centerEast * centerEast + centerNorth * centerNorth + centerUp * centerUp -
                            alongM * alongM
                    val radiusSquared = radius * radius
                    if (perpendicularSquared >= radiusSquared) continue
                    val normalized = sqrt(max(perpendicularSquared, 0.0) / radiusSquared)
                    // (1 − q²)²：中心实、边缘归零，软边没有一圈硬轮廓
                    val core = 1.0 - normalized * normalized
                    val visibility = exp(-alongM / CLOUD_VISIBILITY_M)
                    val opacity = cellHash(cellX, cellY, cellZ, SALT_OPACITY)
                    val alpha = core * core * (CLOUD_OPACITY * (0.7 + 0.6 * opacity)) * visibility
                    accumulated += alpha * (1.0 - accumulated)
                }
            }
        }
        return accumulated.coerceIn(0.0, 1.0)
    }

    /** 诊断读数：这颗天体按哪一套光谱海画（模拟器截不到空间层时靠日志取证）。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "光谱色=(%.2f,%.2f,%.2f) 云受光=(%.2f,%.2f,%.2f) 云墙=(%.2f,%.2f,%.2f) 格子=%.0fm",
            spectralColor.r,
            spectralColor.g,
            spectralColor.b,
            cloudLit.r,
            cloudLit.g,
            cloudLit.b,
            cloudWall.r,
            cloudWall.g,
            cloudWall.b,
            CLOUD_CELL_M,
        )

    /**
     * 一片云团格子的确定性抖动值（0–1）。
     *
     * 每个用途（东 / 北 / 高 / 半径 / 不透明度）用一个独立的整数偏移，
     * 而不是"一个哈希拆成五段"：拆位会让五个量互相相关（云心一密集，
     * 同一格里的云也一定更大更实），看起来像"一串串云葫芦"。
     *
     * @param salt 用途偏移（见 `SALT_*` 常量）
     */
    private fun cellHash(cellX: Int, cellY: Int, cellZ: Int, salt: Int): Double =
        cloudNoise.cellUnitHash(cellX + salt * SALT_STRIDE, cellY - salt * (SALT_STRIDE * 2), cellZ + salt * SALT_STRIDE * 3)

    companion object {

        /** 海面到云墙的雾特征距离（米）：900 m 之外液面基本看不出颜色。 */
        const val SEA_FOG_DISTANCE_M: Double = 900.0

        /** 雾的最强混合比例：1.0 会把远处液面完全刷成云墙色，硬边界感会回来。 */
        const val SEA_FOG_MAX: Double = 0.94

        /** 海面涟漪的波长（米）：45 m 在 100 m 视距内能看出 2 个波，再细就是噪点。 */
        const val RIPPLE_WAVELENGTH_M: Double = 45.0

        /** 海面深色 → 亮部的最大混合比（涟漪的对比度）。 */
        const val RIPPLE_MIX: Double = 0.34

        /** 云团格的边长（米）：84 m ≈ 视距内能分辨"一团一团"的最小尺度。 */
        const val CLOUD_CELL_M: Double = 84.0

        /** 云团半径下限（米）。 */
        const val CLOUD_RADIUS_MIN_M: Double = 26.0

        /** 云团半径上限（米）：与格边长同量级，相邻云团才会互相咬合成云墙。 */
        const val CLOUD_RADIUS_MAX_M: Double = 62.0

        /** 单团云的不透明度基准（再乘 0.7–1.3 的逐团抖动）。 */
        const val CLOUD_OPACITY: Double = 0.62

        /** 云团的距离衰减长度（米）：520 m 之外交给云墙，边界不硬切。 */
        const val CLOUD_VISIBILITY_M: Double = 520.0

        /** 云墙噪声的采样频率（单位球方向 × 该值）：约 3.5 个斑占满天球。 */
        const val SKY_NOISE_CELLS: Double = 3.5

        /** 云墙的亮度基准（乘噪声前的系数）。 */
        const val SKY_LEVEL_BASE: Double = 0.82

        /** 云墙随噪声起伏的幅度。 */
        const val SKY_LEVEL_RANGE: Double = 0.34

        /** 云团受光亮度基准。 */
        const val BLOB_LIT_BASE: Double = 0.92

        /** 云团受光亮度随噪声起伏的幅度。 */
        const val BLOB_LIT_RANGE: Double = 0.16

        /** 海面上叠加的云团透明度份额：海面要仍然看得见，所以不按天空的 100% 叠。 */
        const val SEA_BLOB_SHARE: Double = 0.85

        /** 海面云团的受光系数（比天空里的云略暗：它们挡住了向上的光）。 */
        const val SEA_BLOB_LIT_LEVEL: Double = 0.86

        /** 云团格的哈希域（与云墙噪声分开）。 */
        const val CLOUD_SEED_SALT: Long = 0x2F0B_9A31_5C7D_4E63L

        /** 抖动用途：东偏移。 */
        private const val SALT_EAST = 1

        /** 抖动用途：北偏移。 */
        private const val SALT_NORTH = 2

        /** 抖动用途：天顶偏移。 */
        private const val SALT_UP = 3

        /** 抖动用途：半径。 */
        private const val SALT_RADIUS = 4

        /** 抖动用途：不透明度。 */
        private const val SALT_OPACITY = 5

        /** 抖动用途之间的整数步长（与 GLSL 的 `PS_GAS_SALT_STRIDE` 同值）。 */
        const val SALT_STRIDE: Int = 131

        /**
         * 6 种深色光谱色（线性光）。顺序即种子取模后的编号。
         *
         * 数值取"深但显示得出来"：sRGB 编码后落在 45–110 级，在头盔里是明显的深色，
         * 不会糊成黑。系数 1.0 = 本表，不再乘任何天体的反照率 —— 色族只由种子决定。
         */
        private val SPECTRAL_HUES: List<LinearColor> =
            listOf(
                LinearColor(0.28, 0.045, 0.045), // 深红
                LinearColor(0.30, 0.14, 0.03), // 深琥珀
                LinearColor(0.05, 0.26, 0.09), // 深绿
                LinearColor(0.03, 0.22, 0.24), // 深青
                LinearColor(0.04, 0.09, 0.32), // 深蓝
                LinearColor(0.16, 0.05, 0.28), // 深紫
            )

        /** 云受光色 = 光谱色 × 该系数 + [CLOUD_LIFT]（同色相、更亮，仍是深色云）。 */
        const val CLOUD_LIT_GAIN: Double = 2.6

        /** 云受光色的抬升量：让最暗的深蓝也能看出"云比海亮"。 */
        const val CLOUD_LIFT: Double = 0.06

        /** 云暗部相对受光色的比例。 */
        const val CLOUD_SHADOW_SHARE: Double = 0.42

        /** 云墙相对受光色的比例（整体略暗：它是最远的散射层）。 */
        const val CLOUD_WALL_SHARE: Double = 0.70

        /** 海面涟漪亮部相对深色的比例。 */
        const val SEA_HIGHLIGHT_GAIN: Double = 1.45

        /**
         * 由天体种子构造一份配方。
         *
         * @param seed 天体种子（`BodyScale.seed`）
         * @return 该天体的光谱海配方；同种子恒等
         */
        fun of(seed: Long): GasGiantSeaSkin {
            val index =
                (ValueNoise3(seed xor SPECTRAL_SEED_SALT).cellUnitHash(0, 0, 0) * SPECTRAL_HUES.size)
                    .toInt()
                    .coerceIn(0, SPECTRAL_HUES.size - 1)
            val spectral = SPECTRAL_HUES[index]
            val highlight = spectral * SEA_HIGHLIGHT_GAIN
            val cloudLit =
                LinearColor(
                    spectral.r * CLOUD_LIT_GAIN + CLOUD_LIFT,
                    spectral.g * CLOUD_LIT_GAIN + CLOUD_LIFT,
                    spectral.b * CLOUD_LIT_GAIN + CLOUD_LIFT,
                )
            return GasGiantSeaSkin(
                seed = seed,
                spectralColor = spectral,
                spectralHighlight = highlight,
                cloudLit = cloudLit,
                cloudShadow = cloudLit * CLOUD_SHADOW_SHARE,
                cloudWall = cloudLit * CLOUD_WALL_SHARE,
            )
        }

        /** 光谱色选择的哈希域（与云团格子分开）。 */
        private const val SPECTRAL_SEED_SALT: Long = 0x6A09_E667_F3BC_C908L
    }
}

/**
 * 眼位的**局部 ENU 基**（天体坐标系）。
 *
 * 云团格子、涟漪、云墙的采样都要在"当地水平 / 天顶"里做：
 * 天体坐标系（Y 是自转轴）在同一个纬度上是同一个朝向，但玩家会在球面任何位置降落，
 * 所以每个视点都要现造一套 ENU。
 *
 * 构造规则：天顶 = 眼 → 球心的反向；东 = `up × 天体 +Y`；北 = `up × 东`。
 * 在极区附近 `up` 与 +Y 几乎平行时退到 +X（否则叉积退化，整片云会变成 NaN）。
 *
 * @param east 东向单位向量（天体坐标系）
 * @param north 北向单位向量（天体坐标系）
 * @param up 天顶单位向量（天体坐标系，背离球心）
 */
class LocalEnu(
    val east: DoubleVec3,
    val north: DoubleVec3,
    val up: DoubleVec3,
) {
    companion object {

        /** `up` 与天体 +Y 的夹角余弦超过它就用 +X 兜底（≈ 8.1°）。 */
        private const val POLE_PARALLEL_COS = 0.99

        /**
         * 由"当地天顶方向"构造 ENU。
         *
         * @param upX 天顶单位向量 X（天体坐标系）
         * @param upY 同上，Y
         * @param upZ 同上，Z
         * @return 正交归一基（east × north = up）
         */
        fun of(upX: Double, upY: Double, upZ: Double): LocalEnu {
            val length = sqrt(upX * upX + upY * upY + upZ * upZ)
            val ux = if (length > 1e-12) upX / length else 0.0
            val uy = if (length > 1e-12) upY / length else 1.0
            val uz = if (length > 1e-12) upZ / length else 0.0
            // 参考轴：天体 +Y 一般可用；极区附近换成 +X
            val axisX = if (abs(uy) > POLE_PARALLEL_COS) 1.0 else 0.0
            val axisY = if (abs(uy) > POLE_PARALLEL_COS) 0.0 else 1.0
            // east = normalize(up × axis)
            var eastX = uy * 0.0 - uz * axisY
            var eastY = uz * axisX - ux * 0.0
            var eastZ = ux * axisY - uy * axisX
            val eastLength = sqrt(eastX * eastX + eastY * eastY + eastZ * eastZ)
            if (eastLength > 1e-12) {
                eastX /= eastLength
                eastY /= eastLength
                eastZ /= eastLength
            } else {
                // 理论上到不了这里（up 是单位向量、axis 与它不同向），留个可解释的兜底
                eastX = 1.0
                eastY = 0.0
                eastZ = 0.0
            }
            // north = up × east
            val northX = uy * eastZ - uz * eastY
            val northY = uz * eastX - ux * eastZ
            val northZ = ux * eastY - uy * eastX
            return LocalEnu(
                east = DoubleVec3(eastX, eastY, eastZ),
                north = DoubleVec3(northX, northY, northZ),
                up = DoubleVec3(ux, uy, uz),
            )
        }
    }
}
