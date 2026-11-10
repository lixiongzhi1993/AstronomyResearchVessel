package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.SeededNoise
import kotlin.math.asin
import kotlin.math.log10
import kotlin.math.sin

/**
 * T2 曲壳带的**气巨 / 冰巨**着色器：纬向条带 + 带限涡旋。
 *
 * ## 为什么不能直接复用岩质着色器
 *
 * 气巨没有固体地表（`landing-next-implementation-plan.md` §3.5：最低带是云顶而不是固体 R）。
 * 拿 `TerrainHeightField` 上色会画出"大陆斑"，是明确的缺陷（同文 §8 风险表）。
 *
 * ## 条带与细节
 *
 * | 成分 | 做法 | 依据 |
 * | --- | --- | --- |
 * | 纬向条带 | `0.5 + 0.5·sin(纬度 × 条带数 + 相位)` 调整明暗 | 气巨可见云带的经向拉伸形态（公开教材级描述） |
 * | 涡旋 | 三维值噪声 fBm，**octave 数按纹素地距增长** | 近处才放更细的旋涡；远处叠上去只会混叠成花斑（同 [TerrainSurfacePainter] 的带限理由） |
 * | 光照 | Lambert + 环境光，与岩质同一套 | 换带不变色 |
 *
 * `纬度` 用天体坐标系的 `Y` 分量反算。当前没有"天体自转轴"数据，这里的 Y 只是
 * `SphereProxy` 那套**天球姿态**下的参考轴 —— 条带方向稳定，但不是真实自转纬度。
 * 这一条在 T3 引入体固定坐标后要一起改。
 *
 * @param body 天体尺度（半径 / 大气）
 * @param seed 涡旋噪声种子（同一颗天体必须给同一个值）
 * @param toBodyX 投影坐标 → 天体坐标的行向量（投影坐标 = **天球坐标**；默认单位基，
 *   所以天体坐标目前与天球坐标重合）
 * @param toBodyY 同上，天体 Y
 * @param toBodyZ 同上，天体 Z
 * @param sunDirectionBody 指向主星的方向（天体坐标系，单位）
 * @param centerDirectionUnit 眼睛 → 天体中心的单位方向（**天球坐标**）
 * @param eyeDistanceM 眼睛到天体中心的距离（米）
 * @param bandCount 纬向条带数（初值 [DEFAULT_BAND_COUNT]：木星类天体的可见带量级）
 */
class GasGiantSurfacePainter(
    private val body: BodyScale,
    private val seed: Long,
    private val toBodyX: DoubleVec3,
    private val toBodyY: DoubleVec3,
    private val toBodyZ: DoubleVec3,
    private val sunDirectionBody: DoubleVec3,
    override val centerDirectionUnit: DoubleVec3,
    override val eyeDistanceM: Double,
    private val bandCount: Double = DEFAULT_BAND_COUNT,
) : SurfaceViewPainter {

    override val radiusM: Double get() = body.radiusM

    /** 底色的复用容器（逐纹素复用；本类只被光栅循环在单线程里调用）。 */
    private val biomeScratch = MutableLinearRgb()

    override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) {
        // Stage → 天体坐标：三行点积（与 toBodyDirection 同一个表达式，只是不收向量）
        val directionX =
            sample.normalX * toBodyX.x + sample.normalY * toBodyX.y + sample.normalZ * toBodyX.z
        val directionY =
            sample.normalX * toBodyY.x + sample.normalY * toBodyY.y + sample.normalZ * toBodyY.z
        val directionZ =
            sample.normalX * toBodyZ.x + sample.normalY * toBodyZ.y + sample.normalZ * toBodyZ.z
        val latitude = asin(directionY.coerceIn(-1.0, 1.0))

        // 条带明暗差压到 ±18%：再大就像斑马，真实气巨相邻带的对比只有这个量级。
        // 与 T1 代理共用同一个函数（bandBrightness），否则远近两种画法会给出不同条纹。
        val bandScale = bandBrightness(latitude, bandCount)

        val octaves = octavesForTexel(sample.texelGroundM)
        val swirl =
            if (octaves <= 0) {
                0.0
            } else {
                SeededNoise.fbm(
                    seed = seed,
                    x = directionX,
                    y = directionY,
                    z = directionZ,
                    frequency = SWIRL_FREQUENCY,
                    octaves = octaves,
                )
            }
        val swirlBrightness = (1.0 + SWIRL_AMPLITUDE * swirl).toFloat()

        biomeScratch.set(if (body.hasAtmosphere) BASE_COLOR else BASE_COLOR_AIRLESS)
        biomeScratch.scale(
            bandScale * swirlBrightness * cloudBrightness(directionX, directionY, directionZ, sample.texelGroundM),
        )
        SurfaceColorizer.shadeInto(
            biome = biomeScratch,
            normalX = directionX,
            normalY = directionY,
            normalZ = directionZ,
            sunX = sunDirectionBody.x,
            sunY = sunDirectionBody.y,
            sunZ = sunDirectionBody.z,
            distanceM = 0.0,
            viewDistanceM = 0.0,
            hasAtmosphere = body.hasAtmosphere,
            out = out,
        )
    }

    /**
     * **云层细节**的亮度调制（≈ 1 ± [CLOUD_AMPLITUDE]）。
     *
     * ## 为什么不能只用 [SWIRL_FREQUENCY]（2026-11-03 离线预览实录）
     *
     * 涡旋的基础频率是每弧度 2.2 个特征 ⇒ 木星上约 **32,000 km** 一块。可是曲壳带里
     * 舷窗的视野跨度随高度从 1,200 km 一路缩到 12 km：贴到云顶时整块画面只是
     * "一块云的内部"，条带与涡旋都退化成常数 —— 离线预览实测 R 通道范围
     * **202..202（0 级差）**，画面是一片平涂。
     *
     * 所以再叠一层**多尺度**云层，并且用 [SeededNoise.bandLimitedFbm]
     * （分辨到的每层等权）而不是普通 fBm（振幅 1/2^k，高层小到看不见）：
     * 基础特征 [CLOUD_FEATURE_WIDTH_M]（3,000 km），最多 [MAX_CLOUD_OCTAVES] 层，
     * 每层按"特征跨几个纹素"连续淡入。这样任何高度下画面里都有"几十个纹素大小"的云团，
     * 而且降高度时新增的只是更细的层，粗层不动 —— 不会出现"云在游动"。
     *
     * @param direction 天体坐标系单位方向
     * @param texelGroundM 该纹素覆盖的地表米数（物理米）
     */
    private fun cloudBrightness(
        directionX: Double,
        directionY: Double,
        directionZ: Double,
        texelGroundM: Double,
    ): Float {
        if (texelGroundM <= 0.0 || !texelGroundM.isFinite()) return 1f
        val baseFrequency = cloudFrequency()
        val noise =
            SeededNoise.bandLimitedFbm(
                seed = seed xor CLOUD_SEED_OFFSET,
                x = directionX,
                y = directionY,
                z = directionZ,
                frequency = baseFrequency,
                octaves = MAX_CLOUD_OCTAVES,
                baseFeatureMeters = CLOUD_FEATURE_WIDTH_M,
                texelGroundM = texelGroundM,
            )
        return (1.0 + CLOUD_AMPLITUDE * noise).toFloat()
    }

    /**
     * 云层噪声的角频率（每弧度多少个特征）：`半径 / 云团宽度`。
     *
     * 上下限保护：低于 1 时整颗行星放不下一个完整云团（整片画面变成单调渐变），
     * 高于 1e5 时格点坐标吃掉双精度的有效小数位。
     */
    internal fun cloudFrequency(): Double =
        (body.radiusM / CLOUD_FEATURE_WIDTH_M).coerceIn(MIN_CLOUD_FREQUENCY, MAX_CLOUD_FREQUENCY)

    /**
     * 该纹素地距能分辨的 octave 数。
     *
     * 最粗特征波长 = `1 / SWIRL_FREQUENCY` 弧度 → 米数 `radiusM / SWIRL_FREQUENCY`。
     * 一个可分辨特征至少要跨 [TEXELS_PER_FEATURE] 个纹素（Nyquist + 工程余量），所以
     * `octaves = floor(log2(特征米数 / (4 × 纹素地距))) + 1`，再夹到 `0..MAX_OCTAVES`。
     *
     * @param texelGroundM 一个纹素覆盖的地表米数
     */
    internal fun octavesForTexel(texelGroundM: Double): Int {
        if (texelGroundM <= 0.0 || !texelGroundM.isFinite()) return MAX_OCTAVES
        val coarsestFeatureM = body.radiusM / SWIRL_FREQUENCY
        val ratio = coarsestFeatureM / (TEXELS_PER_FEATURE * texelGroundM)
        if (ratio < 1.0) return 0
        val octaves = (log10(ratio) / log10(2.0)).toInt() + 1
        return octaves.coerceIn(0, MAX_OCTAVES)
    }

    private fun toBodyDirection(stageDirection: DoubleVec3): DoubleVec3 =
        DoubleVec3(
            DoubleVec3.dot(stageDirection, toBodyX),
            DoubleVec3.dot(stageDirection, toBodyY),
            DoubleVec3.dot(stageDirection, toBodyZ),
        )

    companion object {

        /** 纬向条带数（初值）。按天气带量级给，真机再调。 */
        const val DEFAULT_BAND_COUNT = 9.0

        /** 条带相位（弧度）。固定的非零值，避免赤道正好落在最亮的一条上。 */
        private const val PHASE_RAD = 0.7

        /**
         * **纬向条带的亮度系数**（约 1 ± 18%）。
         *
         * 从 [colorInto] 里抽出来，是因为 T1 的球面代理（`SphereProxy.buildBandedShell`）
         * 也要用它：气巨在 12°–26° 是"一颗球"，那一段如果还用岩质顶点色就会长出大陆斑
         * （`landing-next-implementation-plan.md` §8 风险表）。两条路径共用同一个函数，
         * 才不会出现"远处条带、近处条纹方向不同"。
         *
         * @param latitudeRad 天体坐标系的纬度（弧度，`asin(direction.y)`）
         * @param bandCount 纬向条带数；默认与曲壳带同一个值
         */
        internal fun bandBrightness(latitudeRad: Double, bandCount: Double = DEFAULT_BAND_COUNT): Float =
            (0.82 + 0.36 * (0.5 + 0.5 * sin(latitudeRad * bandCount + PHASE_RAD))).toFloat()

        /**
         * 条带**基色**：有大气（暖米黄 / 褐）与无大气（冰巨偏蓝）两份。
         *
         * 与 [colorInto] 里 `biomeScratch.set(...)` 用的是同一对常量，
         * 供 T1 代理的顶点色复用。
         */
        internal fun baseColor(hasAtmosphere: Boolean): LinearRgb =
            if (hasAtmosphere) BASE_COLOR else BASE_COLOR_AIRLESS

        /** 涡旋基础频率（每弧度多少个特征）。2.2 ⇒ 最粗特征约 0.45 rad。 */
        const val SWIRL_FREQUENCY = 2.2

        /** 涡旋最多叠几层。再叠就细于 8 位色深能表达的对比度。 */
        const val MAX_OCTAVES = 7

        /** 一个可分辨特征至少要跨几个纹素（Nyquist 的工程余量）。 */
        private const val TEXELS_PER_FEATURE = 4.0

        /** 涡旋对亮度的调制幅度。0.18 ≈ ±18%，读作"云层翻卷"而不是"噪点"。 */
        const val SWIRL_AMPLITUDE = 0.18

        /**
         * 云团基准宽度（米）：**3,000 km**。
         *
         * 木星大红斑约 16,000 km，普通云带上的涡旋直径在 1,000–5,000 km 量级。
         * 取 3,000 km 作为最粗一层，下面靠 octave 叠到 1.5 km —— 这是"贴到云顶时
         * 画面里仍有云团"的关键（只有 32,000 km 的涡旋时实测 0 级差）。
         */
        const val CLOUD_FEATURE_WIDTH_M = 3_000_000.0

        /**
         * 云层最多叠几层：14 层 ⇒ 最细约 `3,000 km / 2¹³ ≈ 366 m`。
         *
         * 上限不按"色深能否表达"给，而按**采样成本**给：每层一次 8 格点三线性插值，
         * 14 层 = 每纹素 112 次格点取值。144×108 = 15,552 纹素 ⇒ 单帧约 1.7 M 次取值，
         * 实测仍在 30 ms 预算内（离线预览 29 ms/帧）。
         *
         * 层数上限不需要和"贴到云顶的高度"对齐：贴到 50 m 以上时纹素地距已小于 1 m，
         * 更高频的层也只会被 [SeededNoise.resolutionWeight] 判成可分辨——
         * 但那时 [CLOUD_FEATURE_WIDTH_M] 之外的涡旋层已经在提供结构，不再需要往细叠。
         */
        const val MAX_CLOUD_OCTAVES = 14

        /** 云层对亮度的调制幅度：±22%。近景时它是唯一的结构来源，太弱会看成平涂。 */
        const val CLOUD_AMPLITUDE = 0.22

        /** 云层噪声的种子偏移（与条带涡旋用互不相关的随机流）。 */
        private const val CLOUD_SEED_OFFSET = 0x2545F4914F6CDD1DL

        /** 云层角频率下限（每弧度）：低于 1 时整颗行星放不下一个云团。 */
        private const val MIN_CLOUD_FREQUENCY = 1.0

        /** 云层角频率上限（每弧度）：1e5 时格点仍有约 11 位有效小数。 */
        private const val MAX_CLOUD_FREQUENCY = 1e5

        /** 气巨基色（暖米黄 / 褐）。 */
        private val BASE_COLOR = LinearRgb(0.62f, 0.55f, 0.42f)

        /** 无大气时的基色（冰巨偏蓝）。 */
        private val BASE_COLOR_AIRLESS = LinearRgb(0.42f, 0.58f, 0.66f)
    }
}
