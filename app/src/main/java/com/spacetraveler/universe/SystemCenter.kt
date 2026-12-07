package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64
import kotlin.math.pow

/**
 * 行星系**中心天体**的类型。
 *
 * ## 为什么需要这个枚举
 *
 * 需求原文把"飞船停在哪"的关键对象写成"恒星**或者其他大型天体**（黑洞、中子星之类的，
 * 可以作为行星系中心的大型天体）"。原来的 `PlanetarySystem.star: StarClass` 只覆盖
 * 0.08–40 M☉ 的**主序星**，抽不出致密天体，于是"落点在一个黑洞旁"这件事在数据上
 * 根本无法表达。
 *
 * 这里把"中心天体的类型"独立成一层，`StarClass` 继续只表示**主序星的谱型**。
 * 两者不合并的理由：`StarClass` 由有效温度反查（[StellarModel.spectralClassOfTemperatureK]），
 * 而黑洞没有光球、中子星的表面温度比任何主序星都高 2 个数量级 ——
 * 往那个枚举里塞特殊项会让"温度 → 谱型"这条单向映射失效。
 *
 * ## 比例与质量的取舍
 *
 * - 致密中心占 **6%**（中子星 60% / 黑洞 40%）：稀有但不至于"永远见不到"；
 * - 剩余质量与**母星质量**成比例（黑洞取 30%，中子星固定 1.4 M☉）：
 *   这不是恒星演化计算，只是"大质量母星留下更重的残留天体"的量级近似；
 * - 行星轨道仍按**质量链抽到的母星质量**算（见 `PlanetarySystem.centerMassSolar` 的注释），
 *   不重算 —— 重算会让既有系统的行星全部移位。
 *
 * @param label 中文名（HUD / 日志 / 第 4 级层级链）
 */
enum class SystemCenterKind(val label: String) {

    /** 主序星：绝大多数系统，参数由质量链给出。 */
    STAR("恒星"),

    /** 中子星：半径约 12 km，表面温度 10⁶ K 量级。 */
    NEUTRON_STAR("中子星"),

    /** 黑洞：没有光球，可见的"盘"是吸积盘内缘。 */
    BLACK_HOLE("黑洞"),

    /**
     * 白矮星：恒星演化末期的致密残骸（≈0.6 M☉、≈0.01 R☉）。
     *
     * 与中子星 / 黑洞不同：它不在 [sample] 的抽样表里（程序化系统不产白矮星中心），
     * 只供**手写的测试系统**使用 —— 既可以是行星系中心，也可以是黑洞行星系里的
     * **绕转体**（[CompanionBody]），见 `docs/glossary.md` §13「白矮星」。
     */
    WHITE_DWARF("白矮星"),
    ;

    /** 是否为致密天体（中子星 / 黑洞）。界面据此换渲染与文案。 */
    val isCompact: Boolean get() = this != STAR

    /**
     * 中心天体的**显示半径**（太阳半径）。
     *
     * - 主序星：质量链 `R = m^0.8`；
     * - 中子星：固定 [NEUTRON_STAR_RADIUS_KM]（观测集中在 11–13 km）；
     * - 黑洞：取吸积盘内缘 `3 R_s`（ISCO），**不是**视界 —— 视界是纯黑的一小块，
     *   舷窗里要有东西可看，所以按发光区域的尺寸画。
     *
     * @param massSolar 中心天体质量（太阳质量）；主序星用母星质量，致密天体用残留质量
     * @return 半径（太阳半径）；非正质量返回 0
     */
    fun radiusSolar(massSolar: Double): Double {
        if (massSolar <= 0.0) return 0.0
        return when (this) {
            STAR -> StellarModel.radiusSolar(massSolar)
            NEUTRON_STAR -> NEUTRON_STAR_RADIUS_KM / KILOMETERS_PER_SUN_RADIUS
            BLACK_HOLE ->
                BLACK_HOLE_DISK_INNER_RADII * SCHWARZSCHILD_KM_PER_SOLAR_MASS * massSolar /
                    KILOMETERS_PER_SUN_RADIUS
            WHITE_DWARF -> WHITE_DWARF_RADIUS_KM / KILOMETERS_PER_SUN_RADIUS
        }
    }

    /**
     * 黑洞的**事件视界**半径（太阳半径倍数）：`2GM/c²`。
     *
     * 与 [radiusSolar] 分开的理由：`radiusSolar` 是**画出来的发光区**（吸积盘内缘 `3 R_s`），
     * 而"船停在哪、人站在哪"必须落在视界 `1 R_s` 上（`landing-and-terrain.md` §11 #10、
     * `P2-B11`）。两者相差 3 倍，混用会让船悬在离视界 2 R_s 的虚空里。
     *
     * @param massSolar 黑洞质量（太阳质量）
     * @return 视界半径（太阳半径）；非黑洞或非正质量返回 0
     */
    fun horizonRadiusSolar(massSolar: Double): Double {
        if (this != BLACK_HOLE || massSolar <= 0.0) return 0.0
        return SCHWARZSCHILD_KM_PER_SOLAR_MASS * massSolar / KILOMETERS_PER_SUN_RADIUS
    }

    /**
     * 中心天体的**有效温度**（K）。
     *
     * - 主序星：由质量链的光度与半径反解（与 [StellarModel.effectiveTemperatureK] 同式，
     *   所以对主序星而言它恒等于 `PlanetarySystem.starTemperatureK`）；
     * - 中子星：表面温度取 10⁶ K 量级（年轻脉冲星）；
     * - 黑洞：没有光球，这里返回的是**吸积盘内缘亮温**，只用于颜色与行星温度，
     *   不代表"黑洞表面有多热"。
     *
     * @param massSolar 中心天体质量（太阳质量）
     * @return 有效温度（K）；非正质量返回 0
     */
    fun temperatureK(massSolar: Double): Double {
        if (massSolar <= 0.0) return 0.0
        return when (this) {
            STAR ->
                StellarModel.effectiveTemperatureK(
                    StellarModel.luminositySolar(massSolar),
                    StellarModel.radiusSolar(massSolar),
                )
            NEUTRON_STAR -> NEUTRON_STAR_TEMPERATURE_K
            BLACK_HOLE -> BLACK_HOLE_DISK_TEMPERATURE_K
            WHITE_DWARF -> WHITE_DWARF_TEMPERATURE_K
        }
    }

    /**
     * 中心天体的**光度**（太阳光度）。雪线、宜居带、行星平衡温度都按它缩放。
     *
     * 主序星走质量–光度经验关系（`L ∝ m^3.5`），致密天体走斯特藩–玻尔兹曼
     * （由 [temperatureK] 与 [radiusSolar] 反推）。两条路不能互换：
     * 质量–光度关系对残留天体没有意义（它们的质量与光度完全脱钩）。
     *
     * @param massSolar 中心天体质量（太阳质量）
     * @return 光度（太阳光度）；非正质量或零温返回 0
     */
    fun luminositySolar(massSolar: Double): Double {
        if (massSolar <= 0.0) return 0.0
        if (this == STAR) return StellarModel.luminositySolar(massSolar)
        val radiusRatio = radiusSolar(massSolar)
        val temperatureRatio = temperatureK(massSolar) / StellarModel.SUN_TEMPERATURE_K
        return temperatureRatio.pow(4.0) * radiusRatio * radiusRatio
    }

    companion object {

        /**
         * 致密中心占全部系统的比例。
         *
         * 6% 是**玩法值**：再低（<2%）在几十个系统里几乎抽不到，"黑洞旁停靠"就成不了
         * 可验证的情形；再高（>15%）舷窗里到处是黑洞，反而失去稀缺感。
         */
        const val COMPACT_CENTER_SHARE = 0.06

        /** 致密中心里中子星所占比例，其余是黑洞。 */
        const val NEUTRON_STAR_SHARE_OF_COMPACT = 0.6

        /** 中子星质量（太阳质量）。观测区间 1.1–2.1，取中值 1.4。 */
        const val NEUTRON_STAR_MASS_SOLAR = 1.4

        /** 黑洞残留质量占母星质量的比例。0.3 是"大质量母星只留下一小部分"的量级近似。 */
        const val BLACK_HOLE_MASS_SHARE_OF_PROGENITOR = 0.3

        /** 恒星级黑洞质量下限（太阳质量）。低于 3 M☉ 的中子星/黑洞分界是观测惯例。 */
        const val MIN_STELLAR_BLACK_HOLE_SOLAR = 3.0

        /** 太阳半径（km）。IAU 2015 名义值，用来把 km 折成太阳半径。 */
        const val KILOMETERS_PER_SUN_RADIUS = 695_700.0

        /** 一个太阳质量的史瓦西半径（km）：`2GM☉/c² ≈ 2.953 km`。 */
        const val SCHWARZSCHILD_KM_PER_SOLAR_MASS = 2.953

        /** 中子星半径（km）。 */
        const val NEUTRON_STAR_RADIUS_KM = 12.0

        /** 中子星表面温度（K）。取 10⁶：年轻脉冲星的量级。 */
        const val NEUTRON_STAR_TEMPERATURE_K = 1.0e6

        /** 白矮星质量（太阳质量）。观测集中在 0.5–0.7，取中值 0.6。 */
        const val WHITE_DWARF_MASS_SOLAR = 0.6

        /** 白矮星半径（km）。约 0.01 R☉，与地球同量级（≈ R⊕）。 */
        const val WHITE_DWARF_RADIUS_KM = 7_000.0

        /** 白矮星表面温度（K）。取 12 000：年轻 DA 型白矮星的典型值。 */
        const val WHITE_DWARF_TEMPERATURE_K = 12_000.0

        /** 黑洞"发光区域"的半径，以史瓦西半径计：吸积盘内缘（ISCO）= 3 R_s。 */
        const val BLACK_HOLE_DISK_INNER_RADII = 3.0

        /**
         * 黑洞吸积盘内缘亮温（K）。
         *
         * 3×10⁵ K 加上 `3 R_s` 的半径，对本项目抽到的质量（1–40 M☉）给出
         * `10⁻²–10⁰ L☉` 的光度 —— 宜居带落在 0.1–1 AU，与主序星系统同一量级。
         * 这不是吸积物理计算，只是让"黑洞系统里也有温度可读的行星"。
         */
        const val BLACK_HOLE_DISK_TEMPERATURE_K = 3.0e5

        /** 致密天体系统的行星数上限。脉冲星行星的观测情形就是"一两颗"。 */
        const val COMPACT_MAX_PLANETS = 2

        /**
         * 抽一个中心天体类型。
         *
         * 用**独立的随机流**（调用方用 `fnv1a64("<系统 id>/center")` 播种），
         * 与行星抽样完全分离：行星数 / 周期 / 半径的随机流一位都不动，
         * 所以引入这个枚举不会让既有系统的行星变样。
         *
         * @param random 独立播种的随机源；主序星消耗 1 次，致密天体消耗 2 次
         */
        internal fun sample(random: SplitMix64): SystemCenterKind {
            if (random.nextDouble() >= COMPACT_CENTER_SHARE) return STAR
            return if (random.nextDouble() < NEUTRON_STAR_SHARE_OF_COMPACT) NEUTRON_STAR else BLACK_HOLE
        }

        /**
         * 中心天体的质量（太阳质量）。
         *
         * 主序星沿用母星质量；中子星固定 1.4；黑洞取母星质量的 30% 且不低于 3。
         *
         * @param kind 中心类型
         * @param progenitorMassSolar 质量链抽到的母星质量（太阳质量）
         */
        fun massSolar(kind: SystemCenterKind, progenitorMassSolar: Double): Double =
            when (kind) {
                STAR -> progenitorMassSolar
                NEUTRON_STAR -> NEUTRON_STAR_MASS_SOLAR
                BLACK_HOLE -> (progenitorMassSolar * BLACK_HOLE_MASS_SHARE_OF_PROGENITOR)
                    .coerceAtLeast(MIN_STELLAR_BLACK_HOLE_SOLAR)
                WHITE_DWARF -> WHITE_DWARF_MASS_SOLAR
            }
    }
}
