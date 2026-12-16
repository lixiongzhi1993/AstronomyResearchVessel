package com.spacetraveler.star

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.surface.SurfaceSample
import com.spacetraveler.surface.SurfaceViewPainter
import kotlin.math.ln

/**
 * T2 曲壳带的**恒星光球**着色器：贴近恒星时，窗外看到的是一整片光球。
 *
 * ## 与 T1（[StarPhotosphere] 烘死的顶点色）的关系
 *
 * T1 把临边昏暗**烘在顶点色里**，只能对"建模那一刻正对观察者的方向"正确
 * （见 [StarPhotosphere] 文件头的 ⚠️）。T2 不一样：每个纹素都有一条真实射线，
 * 所以 `μ = dot(法线, 指向眼睛的方向)` 是**逐纹素精确**的 —— 走到恒星侧面、
 * 靠得很近、光球边缘从画面里切过去，临边昏暗都自动跟着对。
 *
 * 这是"CPU 光栅化 + 贴图"相对"顶点色"唯一但决定性的优势：**片元级的光照**。
 *
 * ## 米粒组织为什么必须按纹素地距带限
 *
 * 真实太阳米粒约 1,000 km，`μ` 在圆面边缘被压缩后更细。T2 的纹素地距从
 * 200 km（刚进曲壳带）一直变到几公里（贴地），跨度两个数量级：
 *
 * - 用**固定**频率：远处（纹素 200 km）采 1,000 km 的特征还算勉强；再叠 octave 就是花斑。
 * - 用**固定低**频率：贴地时整片光球是一块平滑渐变，等于没画（`StarPhotosphere` 从
 *   频率 1.4 改到 4.0 时踩过同一件事，实测局部起伏只有 0.1 灰阶）。
 *
 * 所以这里两个旋钮都跟着纹素地距动：
 *
 * 1. [granulationWeightForTexel]：没被分辨出来的那部分细节**连续淡出**振幅；
 * 2. [octavesForTexel]：够分辨才叠更高层，永远不超过 `纹素 × 4` 能表达的上限。
 *
 * 依据与 `TerrainSurfacePainter` / `GasGiantSurfacePainter` 同一套
 * （Cook & DeRose, *Wavelet Noise*, SIGGRAPH 2005 的带限思想）。
 *
 * @param appearance 光球外观（基色 / 种子 / 米粒幅度 / 黑子覆盖率）
 * @param radiusM 光球半径（米）。**必须与实际画出来的那颗球一致**
 * @param toBodyX 投影坐标 → 天体坐标的行向量（投影坐标 = **天球坐标**；默认单位基，
 *   所以天体坐标目前与天球坐标重合）
 * @param toBodyY 同上，天体 Y
 * @param toBodyZ 同上，天体 Z
 * @param centerDirectionUnit 眼睛 → 恒星中心的单位方向（**天球坐标**）
 * @param eyeDistanceM 眼睛到恒星中心的距离（米）
 * @param exposureGain 表面曝光增益（见 [StarExposure]）。**必须与 T1 圆面用同一个策略**：
 *   同一颗星在 25° 以上会被压到 0.55；T1 的圆面是靠材质基色压的（平台把它乘在
 *   编码后的显示值上），所以这里必须经 [StarExposure.applyDisplayGain] 而不是直接乘，
 *   否则接管那一刻整块亮 1.4 倍（2026-12-06 实测：T1 `118` vs T2 `166`，增益 1 时两边 `211/215`）。
 */
class PhotosphereSurfacePainter(
    private val appearance: StarAppearance,
    override val radiusM: Double,
    private val toBodyX: DoubleVec3,
    private val toBodyY: DoubleVec3,
    private val toBodyZ: DoubleVec3,
    override val centerDirectionUnit: DoubleVec3,
    override val eyeDistanceM: Double,
    private val exposureGain: Float = 1f,
    private val photosphereGlow: Boolean = false,
) : SurfaceViewPainter {

    /**
     * 该纹素的光球颜色。
     *
     * `L = base × 临边昏暗(μ) × (1 + 幅度 × 米粒(w)) × 黑子系数 × 曝光增益`。
     * 前三项乘在一起：临边昏暗是"几何决定的亮度包络"，米粒与黑子是"包络内的调制"；
     * 曝光增益是**视半角**决定的整体压暗（[StarExposure]），与 T1 圆面同一档。
     *
     * @param hit 射线与光球球面的交点
     * @param rayUnit 从眼睛出发的单位射线（Stage）
     * @param texelGroundM 该纹素覆盖的光球表面米数（已按入射角拉伸）
     */
    private val scatterColor = StarCorona.glowTint(appearance.baseColor)

    override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) {
        // μ 逐纹素精确：指向观察者的方向就是 −射线（与烘死版本的关键差别）
        val mu =
            (-(sample.normalX * sample.rayX + sample.normalY * sample.rayY + sample.normalZ * sample.rayZ))
                .coerceIn(0.0, 1.0)
                .toFloat()
        // 逐通道临边昏暗（2026-11-26）：蓝端暗得更快 ⇒ 圆面边缘偏橙。
        // 三通道分开算而不是拿一个亮度乘基色 —— 否则 T2 边缘与 T1 边缘色调对不上，
        // 玩家在接管门附近会看到"颜色跳一下"。
        val limbRed = StarPhotosphere.limbDarkeningRed(mu)
        val limbGreen = StarPhotosphere.limbDarkeningGreen(mu)
        val limbBlue = StarPhotosphere.limbDarkeningBlue(mu)

        // Stage → 天体坐标：三行点积（与 toBodyDirection 同一个表达式，只是不收向量）
        val directionX =
            sample.normalX * toBodyX.x + sample.normalY * toBodyX.y + sample.normalZ * toBodyX.z
        val directionY =
            sample.normalX * toBodyY.x + sample.normalY * toBodyY.y + sample.normalZ * toBodyY.z
        val directionZ =
            sample.normalX * toBodyZ.x + sample.normalY * toBodyZ.y + sample.normalZ * toBodyZ.z
        val granulationWeight = granulationWeightForTexel(sample.texelGroundM)
        val granulation =
            if (granulationWeight <= 0.0) {
                0.0
            } else {
                appearance.turbulence(
                    x = directionX,
                    y = directionY,
                    z = directionZ,
                    frequency = granulationFrequency(),
                    octaves = octavesForTexel(sample.texelGroundM),
                ) * granulationWeight
            }

        val modulation =
            (1f + appearance.granulationAmplitude * granulation.toFloat()) *
                StarPhotosphere.spotFactorAt(directionX, directionY, directionZ, appearance)
        // 曝光增益走**显示域**（先 sRGB 编码、乘增益、再解码回线性）：星层 T1 的压暗是
        // 平台把基色乘在编码后的显示值上，这里直写线性值就只能照同一口径算，
        // 否则接管那一刻整块亮 1.4 倍（见 `StarExposure.applyDisplayGain` 的实测表）。
        // 曲面接管后日冕板被收起。按同一视角的 r² = 1 − μ² 补回光球内侧散射。
        val scatter = if (photosphereGlow) {
            StarCorona.surfaceScatter(1f - mu * mu) * 0.85f * exposureGain * exposureGain
        } else 0f
        val color = appearance.baseColor
        out.set(
            StarExposure.applyDisplayGain(color.red * limbRed * modulation, exposureGain) + scatterColor.red * scatter,
            StarExposure.applyDisplayGain(color.green * limbGreen * modulation, exposureGain) + scatterColor.green * scatter,
            StarExposure.applyDisplayGain(color.blue * limbBlue * modulation, exposureGain) + scatterColor.blue * scatter,
        )
        out.clamp()
    }

    /**
     * 米粒组织的**角频率**（每弧度多少个特征）。
     *
     * `频率 = 半径 / 米粒宽度`：米粒宽度是米，除以半径换算成弧度，再取倒数。
     * 太阳（696,000 km）上 1,000 km 的米粒 ⇒ 约 696 每弧度；0.4 R⊕ 的矮星上
     * 同样的**角**频率对应更小的绝对米粒，这正是"同一张表对各类恒星成立"的写法。
     *
     * 上下限保护：`SeededNoise` 的格点坐标是 `方向 × 频率`，频率超过 1e5 时
     * 双精度在格点内插的有效位数会被吃掉；低于 1.0 则整颗星上连一个完整特征都放不下。
     */
    internal fun granulationFrequency(): Double =
        (radiusM / GRANULE_WIDTH_M).coerceIn(MIN_GRANULATION_FREQUENCY, MAX_GRANULATION_FREQUENCY)

    /**
     * 米粒细节的权重（0 = 只剩临边昏暗，1 = 全部米粒）。
     *
     * 门槛用**绝对米粒宽度**（[GRANULE_WIDTH_M]）而不是角频率：
     * 判断"能不能分辨一个特征"必须比米与米，而不是比弧度与米。
     *
     * - `texel ≤ 米粒宽度 / 8` → 1
     * - `texel ≥ 米粒宽度 × 1.2` → 0
     * - 之间按对数平滑（与 [com.spacetraveler.surface.TerrainHeightField.detailWeightForTexel] 同一条曲线）
     *
     * @param texelGroundM 一个纹素覆盖的光球表面米数
     */
    fun granulationWeightForTexel(texelGroundM: Double): Double {
        if (texelGroundM <= 0.0 || !texelGroundM.isFinite()) return 1.0
        val fullDetailM = GRANULE_WIDTH_M / DETAIL_FULL_RATIO
        val noDetailM = GRANULE_WIDTH_M * DETAIL_FADE_RATIO
        if (texelGroundM <= fullDetailM) return 1.0
        if (texelGroundM >= noDetailM) return 0.0
        val t = (ln(texelGroundM) - ln(fullDetailM)) / (ln(noDetailM) - ln(fullDetailM))
        val smooth = t * t * (3.0 - 2.0 * t)
        return 1.0 - smooth
    }

    /**
     * 该纹素能表达的 octave 数。
     *
     * 基准是最细的米粒结构宽度 `GRANULE_WIDTH_M / 2^(MAX-1)`（fBm 每层频率翻倍）。
     * 一个可分辨特征至少要跨 [TEXELS_PER_FEATURE] 个纹素，所以
     * `octaves = floor(log2(米粒宽度 / (4 × 纹素地距))) + 1`，夹到 `1..MAX_OCTAVES`。
     *
     * 从 1 开始而不是 0：即使米粒整体被淡到 0，也留一层让 [granulationWeightForTexel]
     * 在过渡区里给出连续而非零的起伏（否则过渡区会出现"有振幅但无噪声"的常数偏移）。
     *
     * @param texelGroundM 一个纹素覆盖的光球表面米数
     */
    internal fun octavesForTexel(texelGroundM: Double): Int {
        if (texelGroundM <= 0.0 || !texelGroundM.isFinite()) return MAX_OCTAVES
        val ratio = GRANULE_WIDTH_M / (TEXELS_PER_FEATURE * texelGroundM)
        if (ratio <= 1.0) return 1
        val octaves = (ln(ratio) / ln(2.0)).toInt() + 1
        return octaves.coerceIn(1, MAX_OCTAVES)
    }

    /** Stage 方向 → 天体坐标方向（三行点积 = 转置矩阵乘向量）。 */
    private fun toBodyDirection(stageDirection: DoubleVec3): DoubleVec3 =
        DoubleVec3(
            DoubleVec3.dot(stageDirection, toBodyX),
            DoubleVec3.dot(stageDirection, toBodyY),
            DoubleVec3.dot(stageDirection, toBodyZ),
        )

    companion object {

        /**
         * 米粒宽度（米）：**1,000 km**。
         *
         * 太阳光球米粒的实测典型直径约 1,000 km（教科书级常见值，1–2 Mm 区间内）。
         * 取它而不是"角秒级"的细节，是因为 T2 最细的纹素地距也只有几公里 ——
         * 比米粒再细的结构在这个预算里画不出来（平台每帧顶点预算 ~700，见
         * `landing-and-terrain.md` §6.1；贴图路径能到公里级，但不是角秒级）。
         */
        const val GRANULE_WIDTH_M = 1_000_000.0

        /** 米粒最多叠几层。6 层 ⇒ 最细结构约 15 km，已到"几千公里纹素"能表达的下限。 */
        const val MAX_OCTAVES = 6

        /**
         * 频率下限（每弧度）。低于 1 时整颗星上放不下一个完整米粒特征，
         * 噪声会退化成"半个球的单调渐变"，看起来像打光错误而不是表面起伏。
         */
        private const val MIN_GRANULATION_FREQUENCY = 1.0

        /**
         * 频率上限（每弧度）。1e5 时格点坐标约 1e5，双精度仍有约 11 位有效小数，
         * 内插不会出现台阶；再高就需要改成"整数格点 + 余数"的写法（当前没这个必要）。
         */
        private const val MAX_GRANULATION_FREQUENCY = 1e5

        /** 细节满权重比：`texel ≤ 米粒 / 8` 时全开（Nyquist 的 4 倍，混叠可忽略）。 */
        private const val DETAIL_FULL_RATIO = 8.0

        /** 细节归零比：`texel ≥ 米粒 × 1.2` 时全关（留 20% 余量避免"一纹素一个亮斑"）。 */
        private const val DETAIL_FADE_RATIO = 1.2

        /** 一个可分辨特征至少要跨几个纹素（Nyquist 的工程余量）。 */
        private const val TEXELS_PER_FEATURE = 4.0
    }
}
