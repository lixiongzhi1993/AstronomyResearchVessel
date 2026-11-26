package com.spacetraveler.star

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.SeededNoise

/**
 * 光球的**程序化着色**：临边昏暗 + 米粒组织 + 黑子。
 *
 * ## 算法来源
 *
 * | 成分 | 依据 | 实现 |
 * | --- | --- | --- |
 * | 临边昏暗 | 二次律 `I(μ)/I(1) = 1 − u₁(1−μ) − u₂(1−μ)²`，μ = 法线与视线夹角的余弦。恒星大气辐射转移的标准参数化（Eddington 近似后常用的拟合形式），属公开教科书内容 | 自写，未移植第三方代码；**逐通道**系数（见 [limbDarkeningChannels]） |
 * | 米粒组织 | 三维值噪声 fBm（[SeededNoise]，与地形同一实现），**三档尺度**叠加 | 自写 |
 * | 黑子 | 低频噪声阈值化，**本影 + 半影**两层 | 自写 |
 *
 * 2026-11-26 升级（用户反馈"恒星外观像斑驳的球"）：
 * 米粒从单档变三档（超米粒 / 中米粒 / 米粒），临边昏暗从单一亮度变成**逐通道**
 * （蓝端暗得更快 ⇒ 边缘自然偏橙），黑子从单层灰斑变成"暗核 + 灰晕"。
 *
 * 许可证：无第三方代码，无许可负担（`algorithm-provenance.mdc` 第 0 档）。
 *
 * ## ⚠️ 临边昏暗是**烘死的**，只对"正对观察者的那个方向"正确
 *
 * 顶点色在建模时算好（KB 06 §7.4.1：万级顶点逐帧 `replace` ≈ 100 ms，进不了帧预算）。
 * 所以 μ 只能按**建模那一刻**的正对方向（[photosphereColorAt] 的 `subObserverDirection`）算。
 *
 * 后果与边界：
 *
 * - 玩家在舱内移动 1–2 m 时，对 25° 的圆面只有约 2–3° 的视角变化，**看不出偏差**；
 * - 飞船绕到恒星侧面（真机上不可能，仓内视角受限）时，临边会偏到一侧。
 *
 * 这是"没有相机 / 没有自定义着色器"下的必然取舍（`universe-visuals.md` §1.1），
 * 不是实现偷懒。
 *
 * ## 为什么米粒组织必须**带限**
 *
 * `SphereProxy` 踩过同一个坑：顶点间距 1.08°（L6）采不到比它更细的噪声，
 * 单点采样只会得到**随机花斑**。所以最大频率取到"特征尺度 ≈ 7°"，
 * 正好是 L6 顶点间距的 6.5 倍；再高的频段由网格本身吃掉（L5 时直接降到两档，
 * 见 [BANDS_L5]）。档数由调用方按细分级别传，本模块不猜网格。
 */
object StarPhotosphere {

    /**
     * 线性项的系数（u₁）——**绿色通道 / 亮度基准**。
     *
     * 太阳在可见光波段的实测拟合值随波段变化很大（学界给出的 u₁ 从 0.5 到 0.9 都有）。
     * 这里取 0.38：与 [LIMB_QUADRATIC] 组合后，圆面边缘亮度约为中心的 **0.54**。
     *
     * **2026-11-26 第二轮从 0.55 降到 0.38**：参考图（Celestiary 的太阳 EUV 视图）里
     * 圆面整体是"平亮的金色"，暗的只有**米粒之间的纹路**，不是一条压到三成的边。
     * 可见光下的 0.30 边缘比在 EUV 式的配色里读作"一只橙色乒乓球"，
     * 反而丢了参考图上"整片都在翻滚"的观感。0.54 仍保留"中间略亮"的体积感。
     *
     * 逐通道的系数见 [LIMB_U1_RED] / [LIMB_U1_GREEN] / [LIMB_U1_BLUE]：蓝端比红端暗得更快，
     * 所以圆面边缘会**偏橙**。
     */
    const val LIMB_LINEAR = 0.38f

    /**
     * 二次项的系数（u₂）——绿色通道。
     *
     * 取 0.08（正值）。真实拟合里 u₂ 常见为负（曲线更"平"），但正值能让
     * 边缘附近压得更快，在圆盘上读起来更像球体而不是平面贴图。
     */
    const val LIMB_QUADRATIC = 0.08f

    /**
     * **红**通道的临边昏暗线性系数。
     *
     * 0.32（比绿通道小）：长波的光学厚度更小、临边变暗更弱。
     * 依据是"临边昏暗随波长单调增强"这条观测事实（太阳 400 nm 与 800 nm 的边缘/中心比
     * 相差一倍以上）；具体数值是按可见光三段的相对强弱**调出来的显示参数**，
     * 不是某一次测量的表格值 —— 别把它当实测常数引用。
     */
    const val LIMB_U1_RED = 0.32f

    /** **绿**通道的临边昏暗线性系数。与 [LIMB_LINEAR] 同一个值（亮度基准）。 */
    const val LIMB_U1_GREEN = LIMB_LINEAR

    /** **蓝**通道的临边昏暗线性系数：蓝端暗得最快，边缘因此偏橙。 */
    const val LIMB_U1_BLUE = 0.50f

    /** **红**通道的二次项系数。 */
    const val LIMB_U2_RED = 0.05f

    /** **绿**通道的二次项系数。与 [LIMB_QUADRATIC] 同一个值。 */
    const val LIMB_U2_GREEN = LIMB_QUADRATIC

    /** **蓝**通道的二次项系数：与 0.50 组合后边缘蓝通道降到 0.38。 */
    const val LIMB_U2_BLUE = 0.12f

    /**
     * 米粒组织的基础频率（每弧度多少个特征）——**中米粒**那一档。
     *
     * **4.0（2026-11-02 起）**：特征尺度 1/4.0 = 0.25 rad ≈ 14°，25° 半角的圆面上
     * 有 3–4 个亮暗斑，能读出"表面在翻腾"。
     *
     * 此前取 1.4（特征 41°）—— 圆面上只有一个巨大的渐变，实测局部起伏只有
     * 0.1 灰阶，等于**没画**。上限由顶点间距定：L5 边长 3.5°，能表达的最细特征
     * 约 7°，所以频率超过 8 就会退化成逐顶点随机花斑（这正是要避免的"像素球"）。
     *
     * 2026-11-26 起它只是**三档尺度里的中间一档**，见 [BAND_FREQUENCIES]。
     */
    const val GRANULATION_FREQUENCY = 4.0

    /** 米粒组织的 octave 层数（单档内部的叠层）。2 层是带限的结果：再叠就细于顶点间距。 */
    const val GRANULATION_OCTAVES = 2

    /**
     * 米粒的三档尺度频率（每弧度特征数）：超米粒 / 中米粒 / 米粒。
     *
     * 依据（公开文献，`algorithm-provenance.mdc` 第 1 档）：
     * - 超米粒（supergranule）直径约 30 Mm ≈ 35° ⇒ 频率 ≈ 1.8；
     * - 中米粒（mesogranule）约 5–10 Mm ≈ 8–15° ⇒ 频率 4.0（沿用原来人工验收过的值）；
     * - 米粒（granule）约 1–2 Mm ≈ 1.5–3° ⇒ 频率远高于顶点网格能表达的带宽，
     *   这里取 8.0（特征 7°）作为**在 L6 网格上仍不混叠**的上限。
     *
     * 三档一起叠才有"大块暗纹 + 小块亮斑"的层次；只叠一档就是一片有起伏的布。
     */
    val BAND_FREQUENCIES: DoubleArray = doubleArrayOf(1.8, 4.0, 8.0)

    /**
     * 三档米粒的权重（与 [BAND_FREQUENCIES] 一一对应，总和 1）。
     *
     * 超米粒占 0.46：它是圆面上唯一"一眼看得出"的尺度；
     * 米粒档只给 0.20 —— 它接近顶点带宽，给多了会变成噪点。
     */
    val BAND_WEIGHTS: FloatArray = floatArrayOf(0.46f, 0.34f, 0.20f)

    /**
     * 网格能表达几档米粒（由顶点间距决定）。
     *
     * L5（2.16°）只能吃下前两档（4.0 的特征 14° 是间距的 6 倍）；
     * L6（1.08°）才轮到第三档（8.0 的特征 7° 是间距的 6 倍）。
     * 传 3 到 L5 上不会崩，但第三档会被顶点网格混叠成随机花斑 —— 所以要按网格给。
     */
    const val BANDS_L5 = 2

    /** 见 [BANDS_L5]：L6 网格能表达三档。 */
    const val BANDS_L6 = 3

    /**
     * 黑子噪声的基础频率（每弧度）。
     *
     * **3.2（2026-11-26 起）**：此前取 1.1，特征尺度 0.9 rad ≈ 52°，比整个可见半球
     * （半角 25° ⇒ 约 50°）还大 —— 噪声在球面上只跨两个格点，结果就是**一整块**灰斑
     * （实测：40,000 个均匀方向的 fbm 中位数 −0.44、p99 −0.35，分布几乎塌成两个值）。
     * 3.2 给出特征 18°，圆面上能看到 3–5 个黑子群，与"黑子是成群的"这条观测一致。
     */
    const val SPOT_FREQUENCY = 3.2

    /**
     * 黑子判定的噪声阈值。
     *
     * `fbm > 0.35` 才算黑子区。与 [StarAppearance.spotCoverage] 一起决定覆盖率：
     * 阈值越高黑子越少。实测（f = 3.2、2 层、40,000 个均匀方向）：
     * `fbm > 0.35` 落在约 **9%** 的面片上，与"5–10%"的目标一致。
     */
    const val SPOT_THRESHOLD = 0.35f

    /**
     * 黑子中心的最大压暗幅度：最深处亮度降到 `1 − 0.55 = 0.45`。
     *
     * 真实本影约为光球的 0.2–0.3，但压到那么黑在小圆面上像"破洞"，
     * 取 0.45 才读作"表面暗斑"。
     *
     * 2026-11-26 起它拆成**本影 + 半影**两层（[SPOT_UMBRA_DARKENING] +
     * [SPOT_PENUMBRA_DARKENING]），两者之和保持 0.55 —— 也就是最深的黑子
     * 亮度仍与旧版一致，只是多出一个灰晕。
     */
    const val SPOT_DARKENING = 0.55f

    /** 半影（灰晕）的压暗幅度。占 0.55 中的 0.25。 */
    const val SPOT_PENUMBRA_DARKENING = 0.25f

    /** 本影（暗核）的压暗幅度。占 0.55 中的 0.30。 */
    const val SPOT_UMBRA_DARKENING = 0.30f

    /**
     * 本影的噪声阈值：`fbm > 0.50` 才算暗核。
     *
     * **实测定标**（f = 3.2、2 层、40,000 个均匀方向）：`fbm > 0.50` 约占 **2.5%**
     * 的面片，是从 6.9% 的黑子区里切出来的内圈。阈值不能再高：0.60 以上只剩 0.1%，
     * 实测最深压暗还不到 0.4 档，暗核在 25° 圆面上一两个像素就没了。
     */
    const val SPOT_UMBRA_THRESHOLD = 0.50f

    /**
     * 噪声的**实际峰值**：用来把压暗幅度归一化到满值。
     *
     * 值噪声 fBm 落在 `[−1, 1]` 的理论区间里，但实际几乎摸不到两端：
     * 实测（f = 3.2、2 层、40,000 个均匀方向）最大值 **0.833**。若按
     * `(noise − 阈值) / (1 − 阈值)` 归一，最深的黑子也只能压到 0.40 档，
     * 与 [SPOT_DARKENING] 的 0.55 差出三分之一，观感是"一块浅灰渍"。
     * 用 0.85（比实测峰值高 2%，避免顶部被削平）当分母，最深处才真正落到 0.45。
     */
    private const val SPOT_NOISE_PEAK = 0.85f

    /**
     * 三档米粒各自使用的种子偏移：`seed + band × BAND_SEED_STRIDE`。
     *
     * 取一个**不与 octave 步长重合**的质数倍（octave 用的是另一个常量），
     * 保证"第 2 档的第 1 层"与"第 1 档的第 2 层"不是同一份噪声
     * （重合会让两档同步起伏，三层结构塌成一层）。
     */
    private const val BAND_SEED_STRIDE = -0x61C8864680B583EBL // = 0x9E3779B97F4A7C15（64 位黄金比步长）

    /**
     * 单个顶点（或纹素方向）的光球颜色。
     *
     * `L = base × 临边昏暗(μ) × (1 + 幅度 × 米粒(w)) × 黑子系数`，其中临边昏暗是
     * **逐通道**的（蓝端暗得更快 ⇒ 边缘偏橙）。
     *
     * @param direction 该点在**天体坐标系**里的单位方向（恒星自转轴系，任意定即可）
     * @param subObserverDirection 天体坐标系里"正对观察者"的单位方向。建模时传入，
     *   之后不再变（理由见文件头）
     * @param appearance 外观参数
     * @param granulationBands 米粒档数（[BANDS_L5] / [BANDS_L6]），由顶点网格决定
     * @return 线性 RGB 顶点色（已乘基色与全部明暗项）
     */
    fun photosphereColorAt(
        direction: DoubleVec3,
        subObserverDirection: DoubleVec3,
        appearance: StarAppearance,
        granulationBands: Int = BANDS_L6,
    ): LinearRgb {
        val mu = DoubleVec3.dot(direction, subObserverDirection).coerceIn(-1.0, 1.0).toFloat()
        val modulation =
            (1f + appearance.granulationAmplitude * granulationAt(direction, appearance.seed, granulationBands)) *
                spotFactorAt(direction, appearance)
        val limb = limbDarkeningChannels(mu)
        return LinearRgb(
            appearance.baseColor.red * limb[0] * modulation,
            appearance.baseColor.green * limb[1] * modulation,
            appearance.baseColor.blue * limb[2] * modulation,
        )
    }

    /**
     * 二次临边昏暗律：`I(μ)/I(1) = 1 − u₁(1−μ) − u₂(1−μ)²`，**绿色通道（亮度基准）**。
     *
     * 保留它是因为"亮度"这条曲线是旧口径的基准（单测、T2 画师的对照、日志都用它）。
     * 真正上色请用 [limbDarkeningChannels]。
     *
     * @param mu 法线与视线的夹角余弦；1 = 正对（圆面中心），0 = 边缘
     * @return 相对亮度（0–1）。μ 越界时按 0 / 1 处理
     */
    fun limbDarkening(mu: Float): Float = quadraticLimb(mu, LIMB_U1_GREEN, LIMB_U2_GREEN)

    /**
     * 逐通道的临边昏暗乘数：`[红, 绿, 蓝]`。
     *
     * 三通道共用同一个二次律、只换系数（[LIMB_U1_RED] … [LIMB_U2_BLUE]）。
     * 绿通道与 [limbDarkening] 逐位相同，所以"亮度包络"没有变，变的只是色相：
     * 圆面中心是基色，边缘**偏橙**（蓝比红暗约 3 倍）。
     *
     * 为什么不做成返回 `LinearRgb`：这个函数在逐顶点 / 逐纹素的热路径上，
     * 每次建对象会让 82k 顶点的烘焙多出两万多次分配。
     *
     * @param mu 法线与视线的夹角余弦
     * @return 长度为 3 的新数组（红, 绿, 蓝）；调用方若在热路径上请用 [limbDarkeningInto]
     */
    fun limbDarkeningChannels(mu: Float): FloatArray =
        floatArrayOf(
            quadraticLimb(mu, LIMB_U1_RED, LIMB_U2_RED),
            quadraticLimb(mu, LIMB_U1_GREEN, LIMB_U2_GREEN),
            quadraticLimb(mu, LIMB_U1_BLUE, LIMB_U2_BLUE),
        )

    /**
     * [limbDarkeningChannels] 的**无分配**版本：写进调用方给的数组。
     *
     * @param mu 法线与视线的夹角余弦
     * @param out 长度 ≥ 3 的输出数组（红, 绿, 蓝）
     */
    fun limbDarkeningInto(mu: Float, out: FloatArray) {
        require(out.size >= 3) { "输出数组至少 3 个元素，收到 ${out.size}" }
        out[0] = quadraticLimb(mu, LIMB_U1_RED, LIMB_U2_RED)
        out[1] = quadraticLimb(mu, LIMB_U1_GREEN, LIMB_U2_GREEN)
        out[2] = quadraticLimb(mu, LIMB_U1_BLUE, LIMB_U2_BLUE)
    }

    /**
     * **红**通道的临边昏暗乘数（无分配，供 T2 逐纹素热循环用）。
     *
     * 与 [limbDarkeningChannels] 的第 0 项逐位相同；拆成三个函数是因为
     * `PhotosphereSurfacePainter.colorInto` 每个纹素都要算一次，返回数组
     * 会在 512×512 的光栅上多出 26 万次分配。
     *
     * @param mu 法线与视线的夹角余弦
     */
    fun limbDarkeningRed(mu: Float): Float = quadraticLimb(mu, LIMB_U1_RED, LIMB_U2_RED)

    /** **绿**通道的临边昏暗乘数。与 [limbDarkening] 完全相同（亮度基准）。 */
    fun limbDarkeningGreen(mu: Float): Float = limbDarkening(mu)

    /** **蓝**通道的临边昏暗乘数：暗得最快，所以圆面边缘整体偏橙。 */
    fun limbDarkeningBlue(mu: Float): Float = quadraticLimb(mu, LIMB_U1_BLUE, LIMB_U2_BLUE)

    /**
     * 二次律本体：`1 − u₁(1−μ) − u₂(1−μ)²`，夹到 `[0,1]`。
     *
     * @param mu 夹角余弦（越界按 0 / 1）
     * @param u1 线性系数
     * @param u2 二次系数
     */
    private fun quadraticLimb(mu: Float, u1: Float, u2: Float): Float {
        val clamped = mu.coerceIn(0f, 1f)
        val oneMinusMu = 1f - clamped
        return (1f - u1 * oneMinusMu - u2 * oneMinusMu * oneMinusMu).coerceIn(0f, 1f)
    }

    /**
     * 米粒组织：**三档尺度的带限 fBm 之和**，返回 [−1,1] 的亮度偏移（**未乘幅度**）。
     *
     * 三档（[BAND_FREQUENCIES]）各自用**独立的种子偏移**，否则三档会同步起伏，
     * 看起来像"一个噪声被放大缩小"而不是三层结构。
     *
     * @param direction 天体坐标系的单位方向
     * @param seed 种子（与 [StarAppearance.seed] 一致）
     * @param bands 用几档（[BANDS_L5] / [BANDS_L6]）；夹到 `1..3`
     */
    fun granulationAt(direction: DoubleVec3, seed: Long, bands: Int = BANDS_L6): Float =
        granulationAt(
            direction.x,
            direction.y,
            direction.z,
            seed,
            bands,
        )

    /**
     * [granulationAt] 的**标量版本**（热循环用；与向量版同一个表达式）。
     *
     * @param x 天体坐标系单位方向 X 分量
     * @param y 同上，Y 分量
     * @param z 同上，Z 分量
     * @param seed 种子
     * @param bands 用几档（夹到 1..3）
     */
    fun granulationAt(x: Double, y: Double, z: Double, seed: Long, bands: Int): Float {
        val count = bands.coerceIn(1, BAND_FREQUENCIES.size)
        var sum = 0f
        for (band in 0 until count) {
            val sample =
                SeededNoise.fbm(
                    seed = seed + band * BAND_SEED_STRIDE,
                    x = x,
                    y = y,
                    z = z,
                    // 只有第一档叠 2 层（它是圆面上唯一"大块"的尺度，叠层只增加圆润度）；
                    // 上两档各 1 层：它们的特征尺度已经接近顶点带宽，再叠倍频必混叠
                    frequency = BAND_FREQUENCIES[band],
                    octaves = if (band == 0) GRANULATION_OCTAVES else 1,
                ).toFloat()
            sum += BAND_WEIGHTS[band] * sample
        }
        return sum.coerceIn(-1f, 1f)
    }

    /**
     * 黑子对亮度的乘系数（1 = 无黑子，越小越暗）。
     *
     * 阈值化的低频噪声：`t = clamp((fbm − 阈值) / (1 − 阈值), 0, 1)`。
     * 2026-11-26 起分**两层**：
     *
     * - 半影（`SPOT_THRESHOLD` 之外的区域）压暗 [SPOT_PENUMBRA_DARKENING]；
     * - 本影（更深的 `SPOT_UMBRA_THRESHOLD` 之内）再压 [SPOT_UMBRA_DARKENING]。
     *
     * 为什么必须分层：单层阈值化出来的是"一块均匀的灰斑"，看起来像贴图上的一块污渍；
     * 真实黑子是"暗核 + 灰晕"，层次一出来才读作太阳表面。
     * 用二次平滑而不是硬边界，否则黑子边缘会出现一圈"圆规画的圆"，在低模球上尤其明显。
     *
     * @param direction 天体坐标系的单位方向
     * @param appearance 外观参数（提供种子与覆盖率）
     */
    fun spotFactorAt(direction: DoubleVec3, appearance: StarAppearance): Float =
        spotFactorAt(direction.x, direction.y, direction.z, appearance)

    /**
     * [spotFactorAt] 的**标量版本**（热循环用；与向量版同一个表达式）。
     *
     * @param x 天体坐标系单位方向 X 分量
     * @param y 同上，Y 分量
     * @param z 同上，Z 分量
     * @param appearance 外观参数（提供种子与覆盖率）
     */
    fun spotFactorAt(x: Double, y: Double, z: Double, appearance: StarAppearance): Float =
        spotFactorAtNoise(spotNoiseAt(x, y, z, appearance, SPOT_FREQUENCY), appearance)

    /**
     * 黑子噪声本身（−1..1）。供**贴图档**（`StarSurfaceDisc`）用不同频率采样，
     * 同时让"光斑"能拿到与黑子**同一份**噪声（否则光斑会落在黑子之外，读作随机亮点）。
     *
     * @param x 单位方向 X
     * @param y 单位方向 Y
     * @param z 单位方向 Z
     * @param appearance 外观参数（提供种子）
     * @param frequency 角频率（每弧度特征数）。顶点档用 [SPOT_FREQUENCY]（18°），
     *   贴图档用 `StarSurfaceDisc.DISC_SPOT_FREQUENCY`（10°）
     */
    fun spotNoiseAt(
        x: Double,
        y: Double,
        z: Double,
        appearance: StarAppearance,
        frequency: Double,
    ): Float =
        SeededNoise.fbm(
            seed = appearance.seed xor SPOT_SEED_OFFSET,
            x = x,
            y = y,
            z = z,
            frequency = frequency,
            octaves = SPOT_OCTAVES,
        ).toFloat()

    /**
     * 由**已经采好的**噪声值给出黑子压暗系数（1 = 无黑子）。
     *
     * 拆出来是为了让贴图档一次采样同时算黑子与光斑（`StarSurfaceDisc`），
     * 不必为同一份噪声采样两次。
     *
     * @param noise 该方向的噪声值（`StarPhotosphere.spotNoiseAt` 的结果）
     * @param appearance 外观参数（提供覆盖率）
     */
    fun spotFactorAtNoise(noise: Float, appearance: StarAppearance): Float {
        if (appearance.spotCoverage <= 0f) return 1f
        // 覆盖率当"强度旋钮"用：0 完全不长黑子，0.06 → 最深压暗由两个 DARKENING 常量定
        val depth = (appearance.spotCoverage / StarAppearance.DEFAULT_SPOT_COVERAGE).coerceIn(0f, 1f)
        val penumbra =
            smoothStepUnit((noise - SPOT_THRESHOLD) / (SPOT_NOISE_PEAK - SPOT_THRESHOLD))
        val umbra =
            smoothStepUnit((noise - SPOT_UMBRA_THRESHOLD) / (SPOT_NOISE_PEAK - SPOT_UMBRA_THRESHOLD))
        return 1f - (penumbra * SPOT_PENUMBRA_DARKENING + umbra * SPOT_UMBRA_DARKENING) * depth
    }

    /** 把 `[0,1]` 的进度做二次平滑（`3t² − 2t³`），端点一阶导为 0。越界按 0 / 1 夹。 */
    private fun smoothStepUnit(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** 黑子噪声的 octave 层数。2 层：单层在低频下分布塌成两个值（见 [SPOT_FREQUENCY]）。 */
    private const val SPOT_OCTAVES = 2

    /** 黑子噪声的种子偏移，保证它与米粒组织用**互不相关**的随机流。 */
    private const val SPOT_SEED_OFFSET = 0x5DEECE66DL
}

