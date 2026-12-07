package com.spacetraveler.universe

/**
 * **黑洞测试行星系**：手写的 [`PlanetarySystem`]，作为阶段 3 的验证床。
 *
 * ## 它验什么（需求原文第 4 条）
 *
 * > 黑洞 / 中子星，在太阳系不远的位置构建一个以黑洞为中心，中子星、矮星为轨道天体的
 * > 测试小"行星系"。
 *
 * 三件事分三种天体类型，全部是既有中心天体物理的复用：
 *
 * | 天体 | 类型 | 为什么难 | 这里怎么表达 |
 * | --- | --- | --- | --- |
 * | 中心 | [SystemCenterKind.BLACK_HOLE] | 没有光球，可见光只有吸积盘阴影 | 复用 `centerKind` 的吸积盘半径 / 亮温 |
 * | 绕转体 1 | [SystemCenterKind.NEUTRON_STAR] | 半径 12 km、表面 10⁶ K，可锁定不可着陆 | [CompanionBody] 的 `NEUTRON_STAR` |
 * | 绕转体 2 | [SystemCenterKind.WHITE_DWARF] | 半径 ≈ R⊕、表面 12 000 K，可锁定不可着陆 | [CompanionBody] 的 `WHITE_DWARF` |
 *
 * 伴生天体（[CompanionBody]）是新增概念：中子星与白矮星**自身发光、不可着陆、半径以 km 计**，
 * 既不是 `Planet`（反照率 / 可着陆 / R⊕ 尺度），也不是中心天体（中心是黑洞）。它们绕中心转，
 * 位置与行星一样用"半长轴 + 确定性方位角"摆到黄道面，渲染走温度拟合的**自发光光点**。
 *
 * ## 为什么不是生成器产出的系统
 *
 * 生成器的 `SystemCenterKind.sample` 只抽 `STAR / NEUTRON_STAR / BLACK_HOLE` 中心，
 * 从不产**绕转**的致密天体（`PlanetarySystemGenerator` 不填 [PlanetarySystem.companions]），
 * 白矮星也不在抽样表里。要让"黑洞 + 绕转中子星 + 绕转白矮星"这个组合可复现，
 * 只能手写一份 —— 与 [SolarSystem] 手写 8 大行星是同一理由：**可被核对**。
 *
 * ## 位置：调试直达，不进星图
 *
 * 本系统**不注册进星图 / 导航目标表**（负责人选定的 `debug_near` 方案），只由调试指令
 * `bh` 直达。它的 id `BH-Test` 不匹配星表 id 的 `cluster:` / `galaxy:` 前缀，也不以
 * `-S<n>` 结尾，所以不会污染真实导航。"太阳系附近"是给测试人员的一个**语义**：
 * 代表一个离太阳系几光年内的假想致密三星系统（类比比邻星 ~4 ly），
 * 但窗口内容与太阳系互不干扰。
 */
object BlackHoleTestSystem {

    /** 系统 id。取 `BH-Test`：短、日志好读，且不撞星表 id 的命名规则。 */
    const val ID = "BH-Test"

    /** 伴生中子星在 [SYSTEM].companions 里的下标（0 起）。 */
    const val NEUTRON_STAR_INDEX = 0

    /** 伴生白矮星在 [SYSTEM].companions 里的下标（0 起）。 */
    const val WHITE_DWARF_INDEX = 1

    /** 黑洞母星（前身星）质量（太阳质量）：`centerMassSolar = max(0.3 × 母星, 3) = 3 M☉`。 */
    private const val PROGENITOR_MASS_SOLAR = 10.0

    /** 伴生中子星的轨道半长轴（AU）。 */
    const val NEUTRON_STAR_SEMI_MAJOR_AXIS_AU = 0.5

    /** 伴生白矮星的轨道半长轴（AU）。 */
    const val WHITE_DWARF_SEMI_MAJOR_AXIS_AU = 2.0

    /** 黑洞测试行星系本体（惰性构造一次）。 */
    val SYSTEM: PlanetarySystem by lazy { build() }

    private fun build(): PlanetarySystem =
        PlanetarySystem(
            id = ID,
            // 前身星是 B 型大质量星（谱型只用于显示；中心天体标签是 `centerLabel = "黑洞"`）
            star = StarClass.B,
            starMassSolar = PROGENITOR_MASS_SOLAR,
            starRadiusSolar = StellarModel.radiusSolar(PROGENITOR_MASS_SOLAR),
            starTemperatureK = StellarModel.temperatureKOf(PROGENITOR_MASS_SOLAR),
            planets = emptyList(),
            centerKind = SystemCenterKind.BLACK_HOLE,
            companions =
                listOf(
                    CompanionBody(
                        name = "$ID B",
                        kind = SystemCenterKind.NEUTRON_STAR,
                        semiMajorAxisAu = NEUTRON_STAR_SEMI_MAJOR_AXIS_AU,
                        massSolar = SystemCenterKind.NEUTRON_STAR_MASS_SOLAR,
                    ),
                    CompanionBody(
                        name = "$ID C",
                        kind = SystemCenterKind.WHITE_DWARF,
                        semiMajorAxisAu = WHITE_DWARF_SEMI_MAJOR_AXIS_AU,
                        massSolar = SystemCenterKind.WHITE_DWARF_MASS_SOLAR,
                    ),
                ),
        )
}
