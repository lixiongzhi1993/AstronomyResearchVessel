package com.spacetraveler.universe

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 恒星的光谱分类，**只作为显示标签**。
 *
 * ## 为什么它不是生成输入了
 *
 * 旧实现是"按权重抽 7 档之一，每档一个固定质量"，于是"雪线随光度缩放"
 * （`2.7 AU · √(L/L☉)`）根本算不出来 —— 这正是"O 型星旁边长着岩石行星"的根源。
 * 现在质量由 [StellarModel.sampleMassSolar] 连续抽出，本枚举由
 * [StellarModel.spectralClassOfTemperatureK] 反查得到，**权重字段已删除**。
 *
 * 保留的四个量是该型的**典型值**（公开的主序星量级，不是观测数据），
 * 只给 HUD 与"不需要真实抽样的场合"用；生成流程不要读它们。
 *
 * @param label 中文名（HUD 用）
 * @param temperatureK 该型的典型有效温度（K）
 * @param massSolar 该型的典型质量（太阳质量）
 * @param radiusSolar 该型的典型半径（太阳半径）
 */
enum class StarClass(
    val label: String,
    val temperatureK: Int,
    val massSolar: Float,
    val radiusSolar: Float,
) {
    /** O 型：蓝白，极稀有。 */
    O("O 型蓝巨星", 35_000, 20.0f, 8.0f),

    /** B 型：蓝白。 */
    B("B 型蓝白星", 18_000, 6.0f, 3.5f),

    /** A 型：白色。 */
    A("A 型白星", 9_000, 2.1f, 1.8f),

    /** F 型：黄白。 */
    F("F 型黄白星", 6_800, 1.3f, 1.25f),

    /** G 型：黄色（太阳就在这一档）。 */
    G("G 型黄星", 5_700, 1.0f, 1.0f),

    /** K 型：橙色。 */
    K("K 型橙星", 4_500, 0.75f, 0.8f),

    /** M 型：红色，最常见。 */
    M("M 型红星", 3_200, 0.35f, 0.45f),
}

/**
 * 行星类型（按半径划分，边界见 [PlanetOccurrence.kindOfRadiusEarth]）。
 *
 * 分档**不含温度**：`Teq > 500 K` 的岩石行星是"熔岩行星"，
 * 那是表面状态而不是新类型，用 [Planet.equilibriumTemperatureK] 现场判定。
 */
enum class PlanetKind(val label: String) {

    /** 岩石行星：< 1.5 地球半径。 */
    TERRESTRIAL("岩石行星"),

    /** 超级地球：1.5–2.5 地球半径。 */
    SUPER_EARTH("超级地球"),

    /** 冰巨星 / 海王星类：2.5–6.0 地球半径。 */
    ICE_GIANT("冰巨星"),

    /** 气态巨行星：≥ 6.0 地球半径。 */
    GAS_GIANT("气态巨行星"),
}

/**
 * 一颗行星。
 *
 * 半径是输入的源头，其余全是派生量（见 `celestial-generation-params.md` §2）：
 * 半径 → 类型、质量、反照率；质量 → 表面重力；轨道 + 恒星 → 平衡温度。
 *
 * @param name 显示名（例如 `A1656-G3-S2 b`）。**只由生成参数决定**，不进随机流
 * @param kind 类型（由半径判定）
 * @param semiMajorAxisAu 轨道半长轴（天文单位），由周期经开普勒第三定律算出
 * @param radiusEarth 半径（地球半径）
 * @param massEarth 质量（地球质量）；气巨为独立抽样，其余由 Chen & Kipping 反查
 * @param surfaceGravityG 表面重力（地球重力 g）；落地手感与 HUD 读
 * @param equilibriumTemperatureK 平衡温度（K）；**不是**表面温度（无温室效应）
 * @param albedo 反照率（0–1），由半径档给出，不再单独随机
 * @param orbitalPeriodYears 公转周期（地球年）
 */
data class Planet(
    val name: String,
    val kind: PlanetKind,
    val semiMajorAxisAu: Double,
    val radiusEarth: Double,
    val massEarth: Double,
    val surfaceGravityG: Double,
    val equilibriumTemperatureK: Double,
    val albedo: Double,
    val orbitalPeriodYears: Double,
) {
    /** 一行说明，例如 `岩石行星 1.1 R⊕ · 0.42 AU · 96 d`。 */
    fun describe(): String {
        val days = orbitalPeriodYears * 365.25
        val period =
            if (days < 100.0) {
                String.format(java.util.Locale.US, "%.0f d", days)
            } else {
                String.format(java.util.Locale.US, "%.1f a", orbitalPeriodYears)
            }
        return String.format(
            java.util.Locale.US,
            "%s %.1f R⊕ · %.2f AU · %s · %.0f K",
            kind.label,
            radiusEarth,
            semiMajorAxisAu,
            period,
            equilibriumTemperatureK,
        )
    }
}

/**
 * 行星系**中心天体**的显示名：`<系统 id> A`，例如 `A1656-G3-S3 A`。
 *
 * ## 为什么要造这个名字
 *
 * 中心天体本身没有独立命名（生成器只存了类型标签，见 [PlanetarySystem.centerKind]），
 * 但驾驶台的"所在层级"要显示到**星体**一级，而这一级必须能与行星区分开。
 * 行星已经是 `<系统 id> b / c / d …`（见生成器里的 `name`），
 * 中心天体沿用同一套"系统 id + 字母"的写法就是 `A` —— 这也符合双星系统里
 * "主星 A、伴星 B"的公开惯例。
 *
 * 名字里**不带类型**（不写"黑洞"）：同一套命名要在恒星 / 中子星 / 黑洞上通用，
 * 类型由 [LocationChain] 的下一格或面板上的类型标签给出。
 *
 * **这是一个显示约定，不是观测数据**：只由 id 决定，换设备也一致。
 *
 * **唯一例外**是样本系统（`SolarSystem`）：它的中心天体是真正的太阳，
 * 显示成 [SolarSystem.CENTER_NAME]，而不是 `Sol A`。这个例外放在这里而不是
 * 每处调用点：调用点有 5 个（HUD 层级链、窗外标签、锁定目标表、天体摘要、
 * 天体层布局），任何一处漏改就会同屏出现"太阳"和"Sol A"两个名字。
 *
 * @param systemId 行星系 id
 * @return 中心天体显示名
 */
fun centerDesignationOf(systemId: String): String =
    if (systemId == SolarSystem.ID) SolarSystem.CENTER_NAME else "$systemId A"

/**
 * 一个**程序化生成**的行星系。
 *
 * ## 两组"中心天体"字段，不要混用
 *
 * | 字段 | 含义 | 用在哪 |
 * | --- | --- | --- |
 * | `star*` | **母星**的质量链结果（质量 / 半径 / 温度 / 谱型） | 行星轨道的引力中心、谱型标签 |
 * | `center*` | **中心天体**（可能是恒星 / 中子星 / 黑洞）的派生量 | 窗外渲染、落点距离、HUD、层级链 |
 *
 * 对 94% 的系统（[SystemCenterKind.STAR]）两组完全相等；只有致密天体中心时
 * 半径与温度换成残留天体的值。行星的**轨道半长轴不重算**：它由生成时抽到的
 * 母星质量算出（`a ∝ M^(1/3)`），换成残留质量会让既有系统的行星全部移位。
 * 这是一条已知的近似，写在 [centerMassSolar] 上。
 *
 * @param id 系统标识（生成时的种子来源）
 * @param star 母星谱型标签（由 [starTemperatureK] 反查，只用于显示）
 * @param starMassSolar 母星质量（太阳质量）
 * @param starRadiusSolar 母星半径（太阳半径）
 * @param starTemperatureK 母星有效温度（K）
 * @param planets 行星，按半长轴**严格递增**排列；至少 1 颗（见 [PlanetOccurrence.MIN_PLANETS]）
 * @param centerKind 中心天体类型（默认主序星；致密天体只占 6%，见 [SystemCenterKind]）
 */
data class PlanetarySystem(
    val id: String,
    val star: StarClass,
    val starMassSolar: Double,
    val starRadiusSolar: Double,
    val starTemperatureK: Double,
    val planets: List<Planet>,
    val centerKind: SystemCenterKind = SystemCenterKind.STAR,
) {
    /** 母星光度（太阳光度），由质量–光度关系派生。 */
    val starLuminositySolar: Double get() = StellarModel.luminositySolar(starMassSolar)

    /**
     * 中心天体的质量（太阳质量）。
     *
     * 中子星固定 1.4；黑洞取母星质量的 30%（下限 3）。**行星轨道不用它重算** ——
     * 重算会让"同一个 id 的行星"在引入致密天体后移位，破坏既有系统的可复算性。
     * 代价是致密系统里轨道的引力中心比真实略重（母星质量 > 残留质量），
     * 这一项对观感与读数都没有可分辨的影响。
     */
    val centerMassSolar: Double get() = SystemCenterKind.massSolar(centerKind, starMassSolar)

    /** 中心天体半径（太阳半径）：恒星走质量链，中子星 12 km，黑洞取吸积盘内缘。 */
    val centerRadiusSolar: Double get() = centerKind.radiusSolar(centerMassSolar)

    /** 中心天体有效温度（K）：恒星走质量链，中子星 10⁶，黑洞取吸积盘亮温。 */
    val centerTemperatureK: Double get() = centerKind.temperatureK(centerMassSolar)

    /** 中心天体光度（太阳光度）。雪线、宜居带、行星平衡温度都按它缩放。 */
    val centerLuminositySolar: Double get() = centerKind.luminositySolar(centerMassSolar)

    /** 中心天体的类型标签（`G 型黄星` / `中子星` / `黑洞`），直接用给 HUD。 */
    val centerLabel: String get() = if (centerKind == SystemCenterKind.STAR) star.label else centerKind.label

    /** 雪线（AU）：`2.7 AU · √(L/L☉)`。气巨只能形成在这条线之外。 */
    val snowLineAu: Double get() = PlanetModel.snowLineAu(centerLuminositySolar)

    /** 宜居带（AU），`[0.95, 1.37] · √(L/L☉)`。 */
    val habitableZoneAu: ClosedFloatingPointRange<Double>
        get() =
            PlanetModel.habitableZoneInnerAu(centerLuminositySolar)..
                PlanetModel.habitableZoneOuterAu(centerLuminositySolar)

    /** 该行星是否落在宜居带内（按半长轴判，不看温度）。 */
    fun isInHabitableZone(planet: Planet): Boolean = planet.semiMajorAxisAu in habitableZoneAu

    /** HUD 一行：`G 型黄星 · 4 颗行星` / `黑洞 · 2 颗行星`。 */
    fun summary(): String = "$centerLabel · ${planets.size} 颗行星"

    /** 最近的一颗行星；空系统返回 `null`（生成器保证不会为空，手写系统可能）。 */
    val innermost: Planet? get() = planets.firstOrNull()
}

/**
 * 行星系生成器：**给定 id 与种子，永远得到同一个系统**。
 *
 * ## 为什么必须是确定性的
 *
 * 跃迁落点、存档、回到某个系统看到的天体，三者必须一致（`algorithm-provenance.mdc`
 * 要求"随机生成必须有显式种子，同一种子必须给出同一宇宙"）。
 * 这里不用 `kotlin.random.Random`，而是自己写一个 **SplitMix64**：
 *
 * - `Random` 的实现细节属于标准库，换 Kotlin 版本不保证序列相同；
 * - SplitMix64 只有三步位运算，抄在代码里就能保证十年后还是同一串数。
 *
 * 种子来源是 **FNV-1a 64 哈希**，输入是 `系统 id + 调用方种子`。
 * 所以"加一个系统"不会扰乱已有系统的生成结果。
 *
 * ## 抽样顺序（改顺序 = 改所有已有系统）
 *
 * 0. 中心天体类型 `centerKind`（[SystemCenterKind.sample]，**独立随机流**，见下）
 * 1. 恒星质量 `m`（[StellarModel.sampleMassSolar]，1 次）
 * 2. 行星数 `N`（[PlanetOccurrence.samplePlanetCount]，次数随结果变）
 * 3. `N` 个周期（[PlanetOccurrence.samplePeriodDays]，`N` 次）→ 排序 → 按间隔筛掉挤在一起的
 * 4. 每颗**保留下来的**行星：半径（2 次）→ 若为气巨再加 1 次质量
 *
 * 第 0 步用的是**另一条随机流**（`fnv1a64("<系统 id>/center")`），与 1–4 完全隔离：
 * 所以"引入致密天体中心"不会让任何既有系统的行星变样 —— 这条隔离是刻意的，
 * 改这里之前先想清楚"要不要把所有已生成系统全部改掉"。
 *
 * 第 4 步是"条件取数"：气巨才抽质量。这是有意的 —— 只要顺序固定，结果就确定；
 * 但**不要在中间插入新的抽样**，否则所有系统的行星都会变。
 *
 * 注意第 3 步是"先抽满 `N` 个再筛"，不是"边抽边筛"：否则被筛掉的行星会让
 * 后面的随机流整体错位，调间隔参数时所有系统的行星都会变。
 *
 * ## 公转周期与轨道半径的关系
 *
 * 周期是抽出来的（观测分布本来就按周期分箱），半长轴由开普勒第三定律算出：
 * `a(AU) = (P/365.25)^(2/3) · (M/M☉)^(1/3)`。
 * 反过来"抽 a 再推 P"会让近处的行星挤成一团。
 */
object PlanetarySystemGenerator {

    /** 行星数量下限，与 [PlanetOccurrence.MIN_PLANETS] 同源（保底 1 颗）。 */
    const val MIN_PLANETS = PlanetOccurrence.MIN_PLANETS

    /** 行星数量上限，与 [PlanetOccurrence.MAX_PLANETS] 同源。 */
    const val MAX_PLANETS = PlanetOccurrence.MAX_PLANETS

    /**
     * 生成一个行星系。
     *
     * @param systemId 系统标识（同一个 id + 同一个 [seed] 永远同一个系统）
     * @param seed 调用方种子（默认 0；换种子 = 换一个平行宇宙，用于做 A/B 对比）
     */
    fun generate(systemId: String, seed: Long = 0L): PlanetarySystem {
        // xor 而不是加：id 相近时（S2 / S3）哈希也相近，xor 才把种子真正打散
        val random = SplitMix64(fnv1a64(systemId) xor seed)

        // ── 1. 中心天体：质量是唯一输入，剩下全派生 ──
        val starMassSolar = StellarModel.sampleMassSolar(random)
        val starLuminositySolar = StellarModel.luminositySolar(starMassSolar)
        val starRadiusSolar = StellarModel.radiusSolar(starMassSolar)
        val starTemperatureK = StellarModel.effectiveTemperatureK(starLuminositySolar, starRadiusSolar)
        val star = StellarModel.spectralClassOfTemperatureK(starTemperatureK)

        // ── 1.5 中心天体类型：**独立随机流**，不消耗上面那条（见 SystemCenterKind）
        val centerKind =
            SystemCenterKind.sample(SplitMix64(fnv1a64("$systemId/center") xor seed))
        // 行星温度按**中心天体**的有效温度与半径算：致密天体系统里换成残留天体的值。
        // 主序星这两项与上面的质量链结果完全相等，所以既有系统一位数都不会变。
        val centerMassSolar = SystemCenterKind.massSolar(centerKind, starMassSolar)
        val centerTemperatureK = centerKind.temperatureK(centerMassSolar)
        val centerRadiusSolar = centerKind.radiusSolar(centerMassSolar)

        // ── 2. 行星数 ──
        val targetCount = PlanetOccurrence.samplePlanetCount(random)

        // ── 3. 周期：先抽满再排序筛选（见类注释"抽样顺序"） ──
        val sampledPeriods = DoubleArray(targetCount) { PlanetOccurrence.samplePeriodDays(random) }
        val periods = acceptSpacedPeriods(sampledPeriods.sorted())

        // ── 4. 每颗行星的半径 / 质量 / 温度 ──
        val generated = ArrayList<Planet>(periods.size)
        periods.forEachIndexed { index, periodDays ->
            val radiusEarth = PlanetOccurrence.sampleRadiusEarth(random)
            val kind = PlanetOccurrence.kindOfRadiusEarth(radiusEarth)
            // 气巨半径对质量几乎不敏感（Chen & Kipping 第三段斜率为负），质量必须单独抽。
            // 半径 < 6 R⊕ 一律落在可反查段，`?:` 分支是改半径档时的兜底，正常不会走到。
            val massEarth =
                if (radiusEarth >= PlanetOccurrence.GIANT_MIN_RADIUS_EARTH) {
                    PlanetModel.sampleGiantMassEarth(random)
                } else {
                    PlanetModel.massEarthFromRadiusOrNull(radiusEarth)
                        ?: PlanetModel.sampleGiantMassEarth(random)
                }
            val albedo = PlanetOccurrence.albedoOfRadiusEarth(radiusEarth)
            val semiMajorAxisAu = semiMajorAxisAu(periodDays, starMassSolar)
            generated +=
                Planet(
                    name = "$systemId ${'b' + index}",
                    kind = kind,
                    semiMajorAxisAu = semiMajorAxisAu,
                    radiusEarth = radiusEarth,
                    massEarth = massEarth,
                    surfaceGravityG = PlanetModel.surfaceGravityG(massEarth, radiusEarth),
                    equilibriumTemperatureK =
                        PlanetModel.equilibriumTemperatureK(
                            starTemperatureK = centerTemperatureK,
                            starRadiusSolar = centerRadiusSolar,
                            semiMajorAxisAu = semiMajorAxisAu,
                            albedo = albedo,
                        ),
                    albedo = albedo,
                    orbitalPeriodYears = periodDays / DAYS_PER_YEAR,
                )
        }

        // 致密天体系统的行星数上限：脉冲星行星的观测情形就是"一两颗"。
        // 这里只做**截断**（抽满之后丢外侧），所以随机流没有变，其他系统不受影响。
        val planets =
            if (centerKind.isCompact) generated.take(SystemCenterKind.COMPACT_MAX_PLANETS) else generated

        return PlanetarySystem(
            id = systemId,
            star = star,
            starMassSolar = starMassSolar,
            starRadiusSolar = starRadiusSolar,
            starTemperatureK = starTemperatureK,
            planets = planets,
            centerKind = centerKind,
        )
    }

    /**
     * 开普勒第三定律，**周期 → 半长轴**：`a = (P/365.25)^(2/3) · M^(1/3)`。
     *
     * @param periodDays 公转周期（日），必须 > 0
     * @param starMassSolar 主星质量（太阳质量），必须 > 0
     * @return 半长轴（AU）；入参非法时返回 0
     */
    fun semiMajorAxisAu(periodDays: Double, starMassSolar: Double): Double {
        if (periodDays <= 0.0 || starMassSolar <= 0.0) return 0.0
        val periodYears = periodDays / DAYS_PER_YEAR
        return periodYears.pow(2.0 / 3.0) * starMassSolar.pow(1.0 / 3.0)
    }

    /**
     * 开普勒第三定律，**半长轴 → 周期**：`P(年) = √(a³ / M)`。
     *
     * 生成流程走的是反方向（[semiMajorAxisAu]），这个函数留给测试与将来手写的系统。
     *
     * @param semiMajorAxisAu 半长轴（AU），必须 > 0
     * @param starMassSolar 主星质量（太阳质量），必须 > 0
     * @return 公转周期（年）；入参非法时返回 0
     */
    fun orbitalPeriodYears(semiMajorAxisAu: Double, starMassSolar: Float): Double {
        if (semiMajorAxisAu <= 0.0 || starMassSolar <= 0f) return 0.0
        return sqrt(semiMajorAxisAu * semiMajorAxisAu * semiMajorAxisAu / starMassSolar)
    }

    /**
     * 从内向外筛掉"挤在一起"的行星：相邻周期比必须 ≥ [PlanetOccurrence.MIN_PERIOD_RATIO]。
     *
     * 输入必须已升序。最内侧那颗永远保留 —— 行星数下限是 1 颗，
     * 若把第一颗也筛掉就会得到空系统。
     *
     * @param ascendingPeriods 升序周期（日）
     * @return 保留下来的周期（升序，非空 —— 只要输入非空）
     */
    private fun acceptSpacedPeriods(ascendingPeriods: List<Double>): List<Double> {
        val accepted = ArrayList<Double>(ascendingPeriods.size)
        ascendingPeriods.forEach { periodDays ->
            val previous = accepted.lastOrNull()
            if (previous == null || periodDays >= previous * PlanetOccurrence.MIN_PERIOD_RATIO) {
                accepted += periodDays
            }
        }
        return accepted
    }

    /** 一年折合多少日（儒略年）。周期抽样单位是日，存储单位是年。 */
    private const val DAYS_PER_YEAR = 365.25
}

/**
 * 确定性伪随机源（SplitMix64）。
 *
 * 选它而不是 Kotlin 的 `Random`：实现只有三行位运算，写进仓库就能保证
 * 跨 Kotlin / JVM 版本给出**完全相同**的序列（`Random` 的实现属于标准库细节）。
 *
 * 质量足够：SplitMix64 能通过 BigCrush，用在"生成行星参数"上远超需要。
 *
 * @param seed 初始种子
 */
internal class SplitMix64(seed: Long) {

    /** 当前状态。每取一个数就前进一个黄金分割常数。 */
    private var state: Long = seed

    /** 下一位 64 位无符号随机数。 */
    fun nextLong(): Long {
        state += GOLDEN_GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_MULTIPLIER_1
        z = (z xor (z ushr 27)) * MIX_MULTIPLIER_2
        return z xor (z ushr 31)
    }

    /** `[0, 1)` 的双精度随机数（取高 53 位，与 `Double` 的尾数同宽）。 */
    fun nextDouble(): Double = (nextLong() ushr 11) * DOUBLE_UNIT

    /**
     * `[boundMin, boundMaxExclusive)` 的整数。
     *
     * @param boundMin 下界（含）
     * @param boundMaxExclusive 上界（不含）；`<= boundMin` 时直接返回下界
     */
    fun nextInt(boundMin: Int, boundMaxExclusive: Int): Int {
        val span = boundMaxExclusive - boundMin
        if (span <= 0) return boundMin
        // 用 31 位无符号余数：模 bias 在 span ≤ 2^31 时可忽略（这里最大 8）
        return boundMin + ((nextLong() ushr 33) % span).toInt()
    }

    private companion object {
        /** SplitMix64 的黄金分割增量，固定值。 */
        const val GOLDEN_GAMMA = -0x61c8864680b583ebL

        const val MIX_MULTIPLIER_1 = -0x40a7b892e31b1a47L

        const val MIX_MULTIPLIER_2 = -0x6b2fb644ecceee15L

        /** `2^-53`：把 53 位整数映射到 `[0, 1)`。 */
        const val DOUBLE_UNIT = 1.0 / (1L shl 53)
    }
}

/**
 * FNV-1a 64 位哈希：把字符串变成稳定的种子。
 *
 * 为什么不用 `String.hashCode()`：它是 32 位且历史上有实现差异，
 * 且对短字符串的分布很差（"S1" / "S2" 只差最后一位）。
 *
 * @param text 输入
 * @return 64 位哈希
 */
internal fun fnv1a64(text: String): Long {
    var hash = FNV_OFFSET_BASIS
    text.forEach { char ->
        hash = hash xor char.code.toLong()
        hash *= FNV_PRIME
    }
    return hash
}

/** FNV-1a 的 64 位初始值（固定常数）。 */
private const val FNV_OFFSET_BASIS = -0x340d631b7bdddcdbL

/** FNV-1a 的 64 位乘数（固定常数）。 */
private const val FNV_PRIME = 0x100000001b3L
