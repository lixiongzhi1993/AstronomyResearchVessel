package com.spacetraveler.universe

import kotlin.math.exp

/**
 * 星云的**显示色**：按发射线的波长与相对强度积分出 CIE 色度，而不是按类型手挑一个 tint。
 *
 * ## 为什么必须按谱线算
 *
 * 星云的颜色不是"选一个好看的颜色"能对上的：它是几条**固定波长**的谱线叠加的结果。
 * Hα（656 nm）在深红、[O III]（501 nm）在青绿、[S II]（672 nm）在暗红 ——
 * 两者的比例决定"这是电离氢区还是行星状星云"。手挑 tint 会把这条信息糊掉：
 * 现在的 `DeepSkyType` tint 里，电离氢区 (0.98, 0.55, 0.62) 与超新星遗迹 (0.92, 0.66, 0.60)
 * 几乎一样，而真实的它们一个偏粉（复合辐射）、一个偏血红（激波谱线）。
 *
 * 谱线波长是**物理常数**，不需要素材许可，也不会随版本漂移
 * （依据：`docs/design/sky-generation-research.md` §5.3）。
 *
 * ## 链路
 *
 * ```
 * 谱线表（波长 + 相对强度）
 *   ↓ 每条线展宽成 σ = 1.2 nm 的高斯（观测上的速度展宽 + 仪器宽度）
 *   ↓ 加一条连续谱（未分辨弱线 + 尘埃散射的星光），占最强线积分通量的 [CONTINUUM_SHARE]
 * 380–780 nm 按 1 nm 采样
 *   ↓ × CIE 1931 配色函数（与恒星色共用 [cieXBar] 等）
 * XYZ → 归一化 sRGB（[xyzToEncodedSrgb]，最亮通道 = 1）
 * ```
 *
 * **归一化到最亮通道 = 1** 与恒星色同一条约定：颜色只表色度，
 * 亮度由星等 / `SurfBr` 承担（`DeepSkyMesh` 里乘 `brightness`）。
 *
 * ## 相对强度从哪来（不是从星表读的）
 *
 * 星表里没有谱线强度，所以这些比例是**文献里典型值**，不是逐天体测量：
 *
 * | 天体 | 主导谱线 | 依据 |
 * | --- | --- | --- |
 * | 电离氢区 / 发射星云 | Hα；Hα/Hβ ≈ 2.86（10⁴ K 复合，Case B） | Hummer & Storey 1987 |
 * | 行星状星云 | [O III] 500.7 + 495.9（光学厚薄混合常以它主导） | Osterbrock & Ferland, *Astrophysics of Gaseous Nebulae* |
 * | 超新星遗迹 | Hα + [S II] 671.6/673.1（激波谱线，[S II]/Hα ≈ 0.4–0.6） | Raymond 1979 激波模型 |
 * | 反射星云 | 没有发射线，只有散射星光 → O/B 型星的连续谱（取 12 000 K） | 尘埃散射蓝光更强 |
 *
 * **不覆盖的**：暗星云没有发射线，但它在加法混合层里画成纯黑等于"消失"。
 * 它应该**遮挡后面的星**（那是另一件事，需要遮挡而不是自发光），所以这里仍返回一个
 * 显示用的暗色 tint，并在文档里记为待办。
 */
internal object NebulaSpectrum {

    /**
     * 一个深空类型在画面上的颜色（显示编码的 sRGB，最亮通道 = 1）。
     *
     * 非发射类天体（星系 / 星团 / 暗星云）直接返回 `DeepSkyType` 上的观测 tint：
     * 它们的颜色来自恒星族或尘埃，不是谱线，没有"按谱线重算"的依据。
     *
     * @param type 深空类型
     * @return 三个 0–1 的分量；同一类型永远同一组值（结果缓存）
     */
    fun displayColorOf(type: DeepSkyType): Triple<Float, Float, Float> =
        synchronized(colorCache) { colorCache.getOrPut(type) { computeColorOf(type) } }

    /**
     * 一行配色摘要（日志用）。
     *
     * 为什么要有：模拟器的空间层截图不可信（KB C20），"颜色对不对"只能靠日志里的数值
     * 与修改报告里的期望值对照。只打**谱线类**的四种，星系 / 星团沿用 tint 没有重算。
     */
    fun describePalette(): String =
        PALETTE_TYPES.joinToString(" ") { type ->
            val (red, green, blue) = displayColorOf(type)
            "${type.label}=(${"%.2f".format(red)},${"%.2f".format(green)},${"%.2f".format(blue)})"
        }

    /** 日志摘要里要列的类型：四种按谱线算色的星云。 */
    private val PALETTE_TYPES =
        listOf(
            DeepSkyType.HII_REGION,
            DeepSkyType.PLANETARY_NEBULA,
            DeepSkyType.SUPERNOVA_REMNANT,
            DeepSkyType.REFLECTION_NEBULA,
        )

    /**
     * 某个类型的一条发射线（波长 + 相对强度）。
     *
     * @param wavelengthNm 波长（纳米，真空/空气差 < 0.2 nm，这里不分）
     * @param intensity 相对强度（同一张表内可比，跨表不可比 —— 色度只看表内比例）
     */
    data class EmissionLine(val wavelengthNm: Float, val intensity: Float)

    /** 电离氢区 / 发射星云：Hα 主导，Hβ 与 [O III] 给出粉紫的那一路。 */
    private val HII_LINES = listOf(
        EmissionLine(656.28f, 1.00f), // Hα
        EmissionLine(658.34f, 0.30f), // [N II] 658.4 与 Hα 实测常混在一起
        EmissionLine(671.64f, 0.10f), // [S II]
        EmissionLine(673.08f, 0.08f), // [S II]
        EmissionLine(486.13f, 0.35f), // Hβ（Hα/Hβ = 2.86）
        EmissionLine(500.68f, 0.15f), // [O III]（HII 区里偏弱）
        EmissionLine(495.89f, 0.05f), // [O III]
        EmissionLine(434.05f, 0.08f), // Hγ：真实存在但比 Case B 更弱（尘埃吸收）
    )

    /** 行星状星云：[O III] 主导 → 青绿（观测照片里最典型的那一类）。 */
    private val PLANETARY_LINES = listOf(
        EmissionLine(500.68f, 1.00f), // [O III]
        EmissionLine(495.89f, 0.34f), // [O III]
        EmissionLine(486.13f, 0.25f), // Hβ
        EmissionLine(656.28f, 0.30f), // Hα：中心常有一圈红
        EmissionLine(658.34f, 0.20f), // [N II]
        EmissionLine(468.57f, 0.08f), // He II（高温中心星）
        EmissionLine(386.94f, 0.15f), // [Ne III]（紫外，人眼几乎看不见，只影响色度尾巴）
        EmissionLine(671.64f, 0.05f), // [S II]
    )

    /** 超新星遗迹：激波谱线 —— Hα + [S II] 占主导，[O III] 只做点缀。 */
    private val SUPERNOVA_LINES = listOf(
        EmissionLine(656.28f, 1.00f), // Hα
        EmissionLine(658.34f, 0.35f), // [N II]
        EmissionLine(671.64f, 0.45f), // [S II]（激波标志）
        EmissionLine(673.08f, 0.35f), // [S II]
        EmissionLine(500.68f, 0.18f), // [O III]（只在部分遗迹里明显）
        EmissionLine(495.89f, 0.06f), // [O III]
        EmissionLine(486.13f, 0.22f), // Hβ
        EmissionLine(630.03f, 0.12f), // [O I]（复合/激波前沿）
    )

    /** 采样起点（纳米）：与恒星色同一条可见光区间。 */
    private const val SPECTRUM_START_NM = 380f

    /** 采样终点（纳米）。 */
    private const val SPECTRUM_END_NM = 780f

    /**
     * 采样步长（纳米）。
     *
     * 谱线展宽 σ = 1.2 nm 比步长小一个量级，用 1 nm 才积得准；401 个采样点 × 8 条线
     * 只在**每种类型第一次**用到时算一次（结果缓存），可以忽略。
     */
    private const val SAMPLE_STEP_NM = 1f

    /** 谱线的高斯展宽 σ（纳米）：观测上的速度展宽 + 仪器宽度，约等于 550 km/s。 */
    private const val LINE_SIGMA_NM = 1.2f

    /** 高斯在 ±6σ 之外视为 0（此时强度已 < 1e-8，省掉无意义的 exp）。 */
    private const val LINE_CUTOFF_SIGMA = 6f

    /**
     * 连续谱占"最强谱线积分通量"的比例。
     *
     * 星云不是只有几条线：还有大量未分辨的弱线、以及尘埃散射进来的星光。
     * 取 0.10 是**显示用的下限**：再低颜色会变成激光般的纯红 / 纯青（模拟照片里从未出现），
     * 再高就把谱线特征洗成灰白。
     */
    private const val CONTINUUM_SHARE = 0.10f

    /** 高斯线的等效宽度（纳米）：σ√(2π)，用来把"线通量占比"换算成每纳米的连续谱强度。 */
    private const val LINE_EQUIVALENT_WIDTH_NM = LINE_SIGMA_NM * 2.5066283f

    /** 反射星云照明星的色温（K）：反射星云多由 O/B 型星照亮，取 B 型中段。 */
    private const val REFLECTION_ILLUMINATOR_KELVIN = 12000f

    /** 结果缓存：每个类型只算一次（建深空网格时每个天体都要取色）。 */
    private val colorCache = HashMap<DeepSkyType, Triple<Float, Float, Float>>()

    /**
     * 某个类型实际怎么算色。
     *
     * @param type 深空类型
     * @return 显示编码的 sRGB
     */
    private fun computeColorOf(type: DeepSkyType): Triple<Float, Float, Float> =
        when (type) {
            DeepSkyType.HII_REGION,
            DeepSkyType.EMISSION_NEBULA,
            DeepSkyType.NEBULA,
            DeepSkyType.CLUSTER_WITH_NEBULA,
            -> spectrumColor(HII_LINES)
            DeepSkyType.PLANETARY_NEBULA -> spectrumColor(PLANETARY_LINES)
            DeepSkyType.SUPERNOVA_REMNANT -> spectrumColor(SUPERNOVA_LINES)
            // 反射星云没有发射线：颜色是被照亮尘埃的散射光谱，等于照明星的连续谱
            DeepSkyType.REFLECTION_NEBULA -> blackbodySrgb(REFLECTION_ILLUMINATOR_KELVIN)
            else -> Triple(type.red, type.green, type.blue)
        }

    /**
     * 谱线表 → 显示色。
     *
     * @param lines 该类型的谱线（相对强度只看表内比例）
     * @return 显示编码的 sRGB
     */
    private fun spectrumColor(lines: List<EmissionLine>): Triple<Float, Float, Float> {
        val encoded = xyzToEncodedSrgb(spectrumXyz(lines))
        return Triple(encoded[0], encoded[1], encoded[2])
    }

    /**
     * 电离氢区的**线性 XYZ**（不是编码后的色）。
     *
     * 给"星系里的 HII 结"用：它要和恒星族的黑体谱**在线性空间相加**，
     * 直接混编码后的 sRGB 会得到偏灰的结果（编码空间不是线性可加的）。
     *
     * @return `[X, Y, Z]`，任意单位
     */
    internal fun hiiRegionXyz(): FloatArray = hiiXyz

    /**
     * 谱线表 → 线性 XYZ。
     *
     * @param lines 该类型的谱线（相对强度只看表内比例）
     * @return `[X, Y, Z]`，任意单位
     */
    private fun spectrumXyz(lines: List<EmissionLine>): FloatArray {
        val strongest = lines.maxOf { it.intensity }
        // 连续谱：每纳米的强度，使它跨整段可见光的积分等于最强线通量的 CONTINUUM_SHARE
        val continuumPerNm =
            CONTINUUM_SHARE * strongest * LINE_EQUIVALENT_WIDTH_NM /
                (SPECTRUM_END_NM - SPECTRUM_START_NM)
        var x = 0f
        var y = 0f
        var z = 0f
        var wavelength = SPECTRUM_START_NM
        while (wavelength <= SPECTRUM_END_NM) {
            var radiance = continuumPerNm
            for (line in lines) {
                val offset = (wavelength - line.wavelengthNm) / LINE_SIGMA_NM
                if (offset > -LINE_CUTOFF_SIGMA && offset < LINE_CUTOFF_SIGMA) {
                    radiance += line.intensity * exp(-0.5f * offset * offset)
                }
            }
            x += radiance * cieXBar(wavelength)
            y += radiance * cieYBar(wavelength)
            z += radiance * cieZBar(wavelength)
            wavelength += SAMPLE_STEP_NM
        }
        return floatArrayOf(x, y, z)
    }

    /** 电离氢区的 XYZ，惰性算一次（星系里的 HII 结要反复取）。 */
    private val hiiXyz: FloatArray by lazy { spectrumXyz(HII_LINES) }
}
