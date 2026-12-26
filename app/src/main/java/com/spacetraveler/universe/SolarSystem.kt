package com.spacetraveler.universe

import com.spacetraveler.planet.SurfaceStyle

/**
 * **太阳系预设**：手写的 [`PlanetarySystem`]，作为行星系内导航系统的样本。
 *
 * ## 为什么不用生成器
 *
 * `PlanetarySystemGenerator` 是"给定 id 与种子得到同一个系统"的随机生成器，
 * 它抽出来的行星数与半长轴都不是太阳系。样本系统要求**可被玩家核对**：
 * 地球必须真的在 1 AU、木星必须真的在 5.2 AU，否则"以太阳系为样本"这句话不成立。
 * 所以这里直接写出 8 大行星与 5 颗矮行星的公开观测值（半径 / 质量 / 半长轴 / 反照率），
 * 其余派生量（表面重力、平衡温度、公转周期）一律走 `PlanetModel` 的同一套公式 ——
 * 不能手写，否则样本系统与生成系统的读数会来自两条不同的公式。
 *
 * ## 与生成系统的差异
 *
 * | 项 | 生成系统 | 本系统 |
 * | --- | --- | --- |
 * | id | `<星系>-S<n>` | [ID] = `Sol` |
 * | 中心天体名 | `<系统 id> A` | [CENTER_NAME] = `太阳` |
 * | 行星名 | `<系统 id> b/c/…` | 中文行星名（水星 … 阋神星） |
 * | 天体数 | 生成器抽（保底 1 颗） | 13：8 行星 + 5 矮行星 |
 *
 * 矮行星（谷神星 / 冥王星 / 妊神星 / 鸟神星 / 阋神星）**也是本系统的一部分**：
 * 它们有真实半长轴、可锁定、可着陆（走岩质地表链），
 * 类型记作 `PlanetKind.DWARF_PLANET` / `WarpTargetKind.DWARF_PLANET`，
 * 但**生成器永远不会产出这一档**（见 `PlanetOccurrence.kindOfRadiusEarth` 的注释）。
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
            moons = MOON_SEEDS.map { seed -> seed.toMoon() },
        )

    /**
     * 卫星的观测值（目前只有月球）。
     *
     * | 项 | 值 | 说明 |
     * | --- | --- | --- |
     * | 轨道半长轴 | 384 400 km = 0.00257 AU | 地月平均距离 |
     * | 平均半径 | 1737.4 km = 0.2727 R⊕ | |
     * | 质量 | 7.342×10²² kg = 0.01230 M⊕ | 地月质量比 1:81.3 |
     * | 几何反照率 | 0.136 | 满月的"亮"是相位效应，不是高反照率 |
     * | 公转周期 | 27.32 d | 恒星月（不是 29.53 d 的朔望月） |
     *
     * 反照率取几何反照率而非邦德反照率（0.11），与 [PLANET_SEEDS] 同一口径。
     */
    private val MOON_SEEDS: List<MoonSeed> =
        listOf(
            MoonSeed(
                catalogKey = "earth/luna",
                style = SurfaceStyle.R2,
                name = "月球",
                parentName = "地球",
                orbitRadiusAu = 384_400.0 / 149_597_870.7,
                radiusEarth = 1737.4 / 6371.0,
                massEarth = 0.01230,
                albedo = 0.136,
                orbitalPeriodDays = 27.32,
            ),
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
        val catalogKey: String,
        val style: SurfaceStyle,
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
                surface = PlanetSurfaceRules.catalog("$ID/planet/$catalogKey", style, name.hashCode().toLong()),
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

    /**
     * 一颗卫星的**输入量**（只写观测值，派生量不写在这里）。
     *
     * @param name 中文名，同时是 `WarpTarget.id`（必须全局唯一）
     * @param parentName 母行星名（必须是 [PLANET_SEEDS] 里的一颗）
     * @param orbitRadiusAu 绕母行星的轨道半长轴（AU）
     * @param radiusEarth 平均半径（地球半径）
     * @param massEarth 质量（地球质量）
     * @param albedo 几何反照率（0–1）
     * @param orbitalPeriodDays 绕母行星的公转周期（天）
     */
    private data class MoonSeed(
        val catalogKey: String,
        val style: SurfaceStyle,
        val name: String,
        val parentName: String,
        val orbitRadiusAu: Double,
        val radiusEarth: Double,
        val massEarth: Double,
        val albedo: Double,
        val orbitalPeriodDays: Double,
    ) {
        /**
         * 摊成 [Moon]：重力与平衡温度走与行星**同一套** `PlanetModel` 公式。
         *
         * 平衡温度按"卫星看不出母行星遮挡"的简化算（把母行星当不存在、只按日距）：
         * 月球算出来约 270 K，与"月球白天 390 K / 夜间 100 K 的平均量级"一致；
         * 真实地月系统里卫星的一半时间在被母行星遮挡的阴影里，本项目没有时间演化。
         */
        fun toMoon(): Moon =
            Moon(
                surface = PlanetSurfaceRules.catalog("$ID/moon/$catalogKey", style, celestialBodySeedOf("$ID/moon/$name")),
                name = name,
                parentName = parentName,
                orbitRadiusAu = orbitRadiusAu,
                radiusEarth = radiusEarth,
                massEarth = massEarth,
                albedo = albedo,
                orbitalPeriodDays = orbitalPeriodDays,
                surfaceGravityG = PlanetModel.surfaceGravityG(massEarth, radiusEarth),
                equilibriumTemperatureK =
                    PlanetModel.equilibriumTemperatureK(
                        starTemperatureK = SUN_EFFECTIVE_TEMPERATURE_K,
                        starRadiusSolar = 1.0,
                        semiMajorAxisAu = parentSemiMajorAxisAu,
                        albedo = albedo,
                    ),
            )

        /** 母行星的半长轴（AU）：卫星的日距等于它（近似，忽略卫星自身偏移）。 */
        private val parentSemiMajorAxisAu: Double
            get() =
                PLANET_SEEDS.firstOrNull { it.name == parentName }
                    ?.semiMajorAxisAu
                    ?: error("卫星 $name 的母行星 $parentName 不在 PLANET_SEEDS 里")
    }

    /** 太阳有效温度（K）。G2V 的公开值，`StarClass.G` 的典型值也是 5700 K。 */
    private const val SUN_EFFECTIVE_TEMPERATURE_K = 5772.0

    /**
     * 8 大行星 + 5 颗矮行星的观测值（半径 / 质量以地球为单位，半长轴以 AU 为单位）。
     *
     * **必须按半长轴严格递增**（见 [SYSTEM] 的注释）：所以谷神星排在火星与木星之间，
     * 冥王星 / 妊神星 / 鸟神星 / 阋神星排在海王星之后。
     *
     * 行星名用中文：样本系统是给玩家看的，`Sol b` 这种代号对"以太阳系为样本"没有帮助。
     *
     * ## 矮行星的数值来源
     *
     * | 天体 | 半长轴 (AU) | 平均半径 | 质量 | 说明 |
     * | --- | --- | --- | --- | --- |
     * | 谷神星 | 2.767 | 473 km = 0.074 R⊕ | 1.6×10⁻⁴ M⊕ | 小行星带最大天体 |
     * | 冥王星 | 39.482 | 1188 km = 0.187 R⊕ | 2.18×10⁻³ M⊕ | 2026-08 前仍是"第九大行星" |
     * | 妊神星 | 43.13 | 780 km = 0.122 R⊕ | 6.7×10⁻⁴ M⊕ | 三轴椭球，这里取平均半径 |
     * | 鸟神星 | 45.79 | 715 km = 0.112 R⊕ | 5.2×10⁻⁴ M⊕ | 反照率 0.81，柯伊伯带最亮之一 |
     * | 阋神星 | 67.78 | 1163 km = 0.183 R⊕ | 2.76×10⁻³ M⊕ | 质量比冥王星大 27% |
     *
     * 反照率用**几何反照率**（可观测、公开值）：谷神星 0.09、冥王星 0.52、
     * 妊神星 0.51、鸟神星 0.81、阋神星 0.96。邦德反照率与几何反照率不同，
     * 但样本系统只用它算平衡温度的量级，取哪一个不会改变"冥王星 40 K"这个结论。
     */
    private val PLANET_SEEDS: List<PlanetSeed> =
        listOf(
            PlanetSeed("mercury", SurfaceStyle.R1, "水星", PlanetKind.TERRESTRIAL, 0.3871, 0.3829, 0.0553, 0.088),
            PlanetSeed("venus", SurfaceStyle.C1, "金星", PlanetKind.TERRESTRIAL, 0.7233, 0.9499, 0.8150, 0.760),
            PlanetSeed("earth", SurfaceStyle.O1, "地球", PlanetKind.TERRESTRIAL, EARTH_SEMI_MAJOR_AXIS_AU, 1.0, 1.0, 0.306),
            PlanetSeed("mars", SurfaceStyle.R3, "火星", PlanetKind.TERRESTRIAL, 1.5237, 0.5320, 0.1070, 0.250),
            // ── 小行星带（谷神星在最外侧，1 AU 处的小行星带在 2.2–3.2 AU） ──
            PlanetSeed("ceres", SurfaceStyle.S1, "谷神星", PlanetKind.DWARF_PLANET, 2.7665, 0.0738, 1.6e-4, 0.090),
            PlanetSeed("jupiter", SurfaceStyle.G4, "木星", PlanetKind.GAS_GIANT, 5.2044, 11.209, 317.80, 0.503),
            PlanetSeed("saturn", SurfaceStyle.G3, "土星", PlanetKind.GAS_GIANT, 9.5826, 9.4490, 95.160, 0.342),
            PlanetSeed("uranus", SurfaceStyle.G1, "天王星", PlanetKind.ICE_GIANT, 19.201, 4.0070, 14.540, 0.300),
            PlanetSeed("neptune", SurfaceStyle.G2, "海王星", PlanetKind.ICE_GIANT, 30.070, 3.8830, 17.150, 0.290),
            // ── 柯伊伯带（矮行星，按半长轴升序） ──
            PlanetSeed("pluto", SurfaceStyle.I6, "冥王星", PlanetKind.DWARF_PLANET, 39.482, 0.1865, 2.18e-3, 0.520),
            PlanetSeed("haumea", SurfaceStyle.I1, "妊神星", PlanetKind.DWARF_PLANET, 43.13, 0.1224, 6.7e-4, 0.510),
            PlanetSeed("makemake", SurfaceStyle.I3, "鸟神星", PlanetKind.DWARF_PLANET, 45.79, 0.1122, 5.2e-4, 0.810),
            PlanetSeed("eris", SurfaceStyle.I3, "阋神星", PlanetKind.DWARF_PLANET, 67.78, 0.1825, 2.76e-3, 0.960),
        )
}
