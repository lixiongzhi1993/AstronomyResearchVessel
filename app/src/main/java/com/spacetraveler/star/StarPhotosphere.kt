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
 * | 临边昏暗 | 二次律 `I(μ)/I(1) = 1 − u₁(1−μ) − u₂(1−μ)²`，μ = 法线与视线夹角的余弦。恒星大气辐射转移的标准参数化（Eddington 近似后常用的拟合形式），属公开教科书内容 | 自写，未移植第三方代码 |
 * | 米粒组织 | 三维值噪声 fBm（[SeededNoise]，与地形同一实现） | 自写 |
 * | 黑子 | 低频噪声阈值化 | 自写 |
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
 * `SphereProxy` 踩过同一个坑：顶点间距 2.2°（L5）采不到比它更细的噪声，
 * 单点采样只会得到**随机花斑**。所以这里的基础频率取"特征尺度 ≈ 8°"，
 * 正好是顶点间距的 3–4 倍；再高的 octave 会被顶点网格混叠成噪点，因此只叠两层。
 */
object StarPhotosphere {

    /**
     * 线性项的系数（u₁）。
     *
     * 太阳在可见光波段的实测拟合值随波段变化很大（学界给出的 u₁ 从 0.5 到 0.9 都有）。
     * 这里取 0.55：与 [LIMB_QUADRATIC] 组合后，圆面边缘亮度约为中心的 **0.30**，
     * 与太阳在 500 nm 附近的实测比值（约 0.3）同量级，观感上"中间亮、边上暗"。
     */
    const val LIMB_LINEAR = 0.55f

    /**
     * 二次项的系数（u₂）。
     *
     * 取 0.15（正值）。真实拟合里 u₂ 常见为负（曲线更"平"），但正值能让
     * 边缘附近压得更快，在低模球上读起来更像球体而不是平面圆盘。
     */
    const val LIMB_QUADRATIC = 0.15f

    /**
     * 米粒组织的基础频率（每弧度多少个特征）。
     *
     * **4.0（2026-11-02 起）**：特征尺度 1/4.0 = 0.25 rad ≈ 14°，25° 半角的圆面上
     * 有 3–4 个亮暗斑，能读出"表面在翻腾"。
     *
     * 此前取 1.4（特征 41°）—— 圆面上只有一个巨大的渐变，实测局部起伏只有
     * 0.1 灰阶，等于**没画**。上限由顶点间距定：L5 边长 3.5°，能表达的最细特征
     * 约 7°，所以频率超过 8 就会退化成逐顶点随机花斑（这正是要避免的"像素球"）。
     */
    const val GRANULATION_FREQUENCY = 4.0

    /** 米粒组织的 octave 层数。2 层是带限的结果：再叠就细于顶点间距。 */
    const val GRANULATION_OCTAVES = 2

    /** 黑子噪声的基础频率（每弧度）。比米粒更低 ⇒ 黑子是"大块"的。 */
    const val SPOT_FREQUENCY = 1.1

    /**
     * 黑子判定的噪声阈值。
     *
     * `fbm > 0.35` 才算黑子区。与 [StarAppearance.spotCoverage] 一起决定覆盖率：
     * 阈值越高黑子越少。0.35 让"随机一次"大约落在 5–10% 的面片上。
     */
    const val SPOT_THRESHOLD = 0.35f

    /**
     * 黑子中心的最大压暗幅度：最深处亮度降到 `1 − 0.55 = 0.45`。
     *
     * 真实本影约为光球的 0.2–0.3，但压到那么黑在小圆面上像"破洞"，
     * 取 0.45 才读作"表面暗斑"。
     */
    const val SPOT_DARKENING = 0.55f

    /**
     * 单个顶点（或纹素方向）的光球颜色。
     *
     * @param direction 该点在**天体坐标系**里的单位方向（恒星自转轴系，任意定即可）
     * @param subObserverDirection 天体坐标系里"正对观察者"的单位方向。建模时传入，
     *   之后不再变（理由见文件头）
     * @param appearance 外观参数
     * @return 线性 RGB 顶点色（已乘基色与全部明暗项）
     */
    fun photosphereColorAt(
        direction: DoubleVec3,
        subObserverDirection: DoubleVec3,
        appearance: StarAppearance,
    ): LinearRgb {
        val mu = DoubleVec3.dot(direction, subObserverDirection).coerceIn(-1.0, 1.0).toFloat()
        val brightness =
            limbDarkening(mu) *
                (1f + appearance.granulationAmplitude * granulationAt(direction, appearance.seed)) *
                spotFactorAt(direction, appearance)
        return appearance.baseColor * brightness
    }

    /**
     * 二次临边昏暗律：`I(μ)/I(1) = 1 − u₁(1−μ) − u₂(1−μ)²`。
     *
     * @param mu 法线与视线的夹角余弦；1 = 正对（圆面中心），0 = 边缘
     * @return 相对亮度（0–1）。μ 越界时按 0 / 1 处理
     */
    fun limbDarkening(mu: Float): Float {
        val clamped = mu.coerceIn(0f, 1f)
        val oneMinusMu = 1f - clamped
        return (1f - LIMB_LINEAR * oneMinusMu - LIMB_QUADRATIC * oneMinusMu * oneMinusMu)
            .coerceIn(0f, 1f)
    }

    /**
     * 米粒组织：带限 fBm，返回 [−1,1] 的亮度偏移（**未乘幅度**）。
     *
     * @param direction 天体坐标系的单位方向
     * @param seed 种子（与 [StarAppearance.seed] 一致）
     */
    fun granulationAt(direction: DoubleVec3, seed: Long): Float =
        SeededNoise.fbm(
            seed = seed,
            direction = direction,
            frequency = GRANULATION_FREQUENCY,
            octaves = GRANULATION_OCTAVES,
        ).toFloat()

    /**
     * 黑子对亮度的乘系数（1 = 无黑子，越小越暗）。
     *
     * 阈值化的低频噪声：`t = clamp((fbm − 阈值) / (1 − 阈值), 0, 1)`，
     * 乘数 = `1 − t × SPOT_DARKENING × 覆盖率权重`。用二次平滑而不是硬边界，
     * 否则黑子边缘会出现一圈"圆规画的圆"，在低模球上尤其明显。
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
    fun spotFactorAt(x: Double, y: Double, z: Double, appearance: StarAppearance): Float {
        if (appearance.spotCoverage <= 0f) return 1f
        val noise =
            SeededNoise.fbm(
                seed = appearance.seed xor SPOT_SEED_OFFSET,
                x = x,
                y = y,
                z = z,
                frequency = SPOT_FREQUENCY,
                octaves = SPOT_OCTAVES,
            ).toFloat()
        val raw = ((noise - SPOT_THRESHOLD) / (1f - SPOT_THRESHOLD)).coerceIn(0f, 1f)
        // 二次平滑：raw=0/1 处一阶导为 0，边缘不会出现硬边
        val smooth = raw * raw * (3f - 2f * raw)
        // 覆盖率当"强度旋钮"用：0 完全不长黑子，0.06 → 最深压暗 0.55×… 由 SPOT_DARKENING 定
        val depth = (appearance.spotCoverage / StarAppearance.DEFAULT_SPOT_COVERAGE).coerceIn(0f, 1f)
        return 1f - smooth * SPOT_DARKENING * depth
    }

    /** 黑子噪声的 octave 层数。1 层：黑子只需要"大块"，细节会被顶点网格吃掉。 */
    private const val SPOT_OCTAVES = 1

    /** 黑子噪声的种子偏移，保证它与米粒组织用**互不相关**的随机流。 */
    private const val SPOT_SEED_OFFSET = 0x5DEECE66DL
}

