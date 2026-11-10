package com.spacetraveler.universe

/**
 * **太阳系预设**：手写的 [`PlanetarySystem`]，作为行星系内导航系统的样本。
 *
 * ## 为什么不用生成器
 *
 * `PlanetarySystemGenerator` 是"给定 id 与种子得到同一个系统"的随机生成器，
 * 它抽出来的行星数与半长轴都不是太阳系。样本系统要求**可被玩家核对**：
 * 地球必须真的在 1 AU、木星必须真的在 5.2 AU，否则"以太阳系为样本"这句话不成立。
 * 所以这里直接写出 8 颗行星的公开观测值（半径 / 质量 / 半长轴 / 反照率），
 * 其余派生量（表面重力、平衡温度、公转周期）一律走 `PlanetModel` 的同一套公式 ——
 * 不能手写，否则样本系统与生成系统的读数会来自两条不同的公式。
 *
 * ## 与生成系统的差异
 *
 * | 项 | 生成系统 | 本系统 |
 * | --- | --- | --- |
 * | id | `<星系>-S<n>` | [ID] = `Sol` |
 * | 中心天体名 | `<系统 id> A` | [CENTER_NAME] = `太阳` |
 * | 行星名 | `<系统 id> b/c/…` | 中文行星名（水星 … 海王星） |
 *
 * 行星名同时是 `WarpTarget.id`（见 `universe/SystemBodyTargets.kt`），
 * 中文名不会与星表 id（`cluster:` / `galaxy:` 开头或 `-S<n>` 结尾）撞车。
 *
 * ## 轨道相位
 *
 * 生成系统用"序号均匀分布 + 哈希抖动"摆方位角（`SystemSkyFromCruise`），
 * 本系统沿用**同一套**函数，所以太阳系的行星方位也是确定性的：
 * 每次重启看到的排布完全一样，但**不是**真实历元的行星位置 —— 本项目没有时间演化。
 */
object SolarSystem {

    /**
     * 系统 id。
     *
     * 取最短的 `Sol`：它会出现在"所在层级"的第三级与日志里，
     * 用 `system:Sol` 反而会把冒号带进 HUD。星表 id 都以 `cluster:` 开头或
     * 以 `-S<n>` 结尾，不会撞车。
     */
    const val ID = "Sol"

    /**
     * 中心天体的显示名。
     *
     * ⚠️ 词汇表里「太阳」是**禁止**用来泛指"主星"的词（主星不一定是恒星时会被读错）。
     * 这里是真正的太阳（G2V、1 M☉、1 R☉），属于**专有名词**，不是"主星的别名"。
     */
    const val CENTER_NAME = "太阳"

    /** 地球在 [SYSTEM].planets 里的下标（0 起：水星 = 0）。 */
    const val EARTH_INDEX = 2

    /** 地球的半长轴（AU），`SolarSystemOpening` 与测试都读它。 */
    const val EARTH_SEMI_MAJOR_AXIS_AU = 1.0

    /**
     * 太阳系本体（惰性构造一次）。
     *
     * 行星顺序必须按半长轴**严格递增**（与生成器同一约束）：`SystemSkyLayout` 的
     * "按半长轴排序等分"、`SystemSkyFromCruise` 的方位角哈希、以及 HUD 的序号
     * 都建立在这个前提上。
     */
    val SYSTEM: PlanetarySystem by lazy { build() }

    /** 按名字找一颗行星；找不到返回 `null`（用于"锁定的是不是地球"这类判定）。 */
    fun planetNamed(name: String): Planet? = SYSTEM.planets.firstOrNull { it.name == name }

    private fun build(): PlanetarySystem =
        PlanetarySystem(
            id = ID,
            star = StarClass.G,
            starMassSolar = 1.0,
            starRadiusSolar = 1.0,
            starTemperatureK = SUN_EFFECTIVE_TEMPERATURE_K,
            planets = PLANET_SEEDS.map { seed -> seed.toPlanet() },
            centerKind = SystemCenterKind.STAR,
        )

    /**
     * 一颗行星的**输入量**（只写观测值，派生量不写在这里）。
     *
     * @param name 中文名，同时是 `WarpTarget.id`
     * @param kind 类型（必须与半径档一致，见 `PlanetOccurrence.kindOfRadiusEarth`）
     * @param semiMajorAxisAu 半长轴（AU，公开观测值）
     * @param radiusEarth 赤道半径（地球半径）
     * @param massEarth 质量（地球质量）
     * @param albedo 反照率（0–1，邦德反照率）
     */
    private data class PlanetSeed(
        val name: String,
        val kind: PlanetKind,
        val semiMajorAxisAu: Double,
        val radiusEarth: Double,
        val massEarth: Double,
        val albedo: Double,
    ) {
        /**
         * 摊成 [Planet]：派生量全部走 `PlanetModel`，与生成系统同一套公式。
         *
         * 平衡温度用**太阳有效温度 + 1 R☉**算（`equilibriumTemperatureK` 的入参是
         * 主星温度与半径，不是光度）：这样"金星按 0.76 反照率得 229 K"这类结果
         * 与生成系统完全同源，HUD 读起来不会出现两种口径。
         */
        fun toPlanet(): Planet =
            Planet(
                name = name,
                kind = kind,
                semiMajorAxisAu = semiMajorAxisAu,
                radiusEarth = radiusEarth,
                massEarth = massEarth,
                surfaceGravityG = PlanetModel.surfaceGravityG(massEarth, radiusEarth),
                equilibriumTemperatureK =
                    PlanetModel.equilibriumTemperatureK(
                        starTemperatureK = SUN_EFFECTIVE_TEMPERATURE_K,
                        starRadiusSolar = 1.0,
                        semiMajorAxisAu = semiMajorAxisAu,
                        albedo = albedo,
                    ),
                albedo = albedo,
                orbitalPeriodYears =
                    PlanetarySystemGenerator.orbitalPeriodYears(
                        semiMajorAxisAu = semiMajorAxisAu,
                        starMassSolar = 1f,
                    ),
            )
    }

    /** 太阳有效温度（K）。G2V 的公开值，`StarClass.G` 的典型值也是 5700 K。 */
    private const val SUN_EFFECTIVE_TEMPERATURE_K = 5772.0

    /**
     * 8 大行星的观测值（半径 / 质量以地球为单位，半长轴以 AU 为单位）。
     *
     * 行星名用中文：样本系统是给玩家看的，`Sol b` 这种代号对"以太阳系为样本"没有帮助。
     */
    private val PLANET_SEEDS: List<PlanetSeed> =
        listOf(
            PlanetSeed("水星", PlanetKind.TERRESTRIAL, 0.3871, 0.3829, 0.0553, 0.088),
            PlanetSeed("金星", PlanetKind.TERRESTRIAL, 0.7233, 0.9499, 0.8150, 0.760),
            PlanetSeed("地球", PlanetKind.TERRESTRIAL, EARTH_SEMI_MAJOR_AXIS_AU, 1.0, 1.0, 0.306),
            PlanetSeed("火星", PlanetKind.TERRESTRIAL, 1.5237, 0.5320, 0.1070, 0.250),
            PlanetSeed("木星", PlanetKind.GAS_GIANT, 5.2044, 11.209, 317.80, 0.503),
            PlanetSeed("土星", PlanetKind.GAS_GIANT, 9.5826, 9.4490, 95.160, 0.342),
            PlanetSeed("天王星", PlanetKind.ICE_GIANT, 19.201, 4.0070, 14.540, 0.300),
            PlanetSeed("海王星", PlanetKind.ICE_GIANT, 30.070, 3.8830, 17.150, 0.290),
        )
}
