package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64
import com.spacetraveler.planet.SurfaceIdentity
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

    /**
     * **矮行星**（谷神星 / 冥王星 / 妊神星 / 鸟神星 / 阋神星）。
     *
     * ⚠️ 这一档**不由半径判定**：`PlanetOccurrence.kindOfRadiusEarth` 永远不返回它
     * （谷神星 0.074 R⊕ 按半径会被判成岩石行星）。只有**手写 / 真实数据来源**
     * （`SolarSystem`）会显式标成矮行星 —— 这是天文学分类，不是尺寸分类。
     *
     * 表面按岩质处理（`PlanetLanding.surfaceKindOf`），所以矮行星**可着陆**。
     */
    DWARF_PLANET("矮行星"),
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
    /** 星表或原始轨道槽位确定的外观。手工构造的旧天体允许缺省。 */
    val surface: SurfaceIdentity? = null,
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
 * **卫星**：绕 [parentName] 那颗行星转的固体天体。
 *
 * ## 为什么要单独的类，而不是塞进 `Planet`
 *
 * `Planet` 的 [Planet.semiMajorAxisAu] 是"绕**中心天体**的半长轴"，
 * 位置由 `SystemSkyFromCruise.planetCentersLocalAu` 按这个值摆。卫星绕的是**行星**，
 * 如果把它伪装成 `Planet`，它会被摆到主星旁边 —— 位置错、轨道线错、近域判据错。
 *
 * ## 与行星的相同之处（这就是"复用"的部分）
 *
 * 半径 / 质量 / 反照率 / 重力 / 平衡温度的表达方式完全一样，所以：
 * 表面类别、天体尺度、地形种子、降落视觉档全部走 `PlanetLanding` 的同一套函数；
 * 地形是纯种子的（`TerrainChunkKey` 只认 `bodySeed` + 半径），不需要任何新资产。
 *
 * ## 种子的派生
 *
 * 地形沿用 `celestialBodySeedOf("<系统>/moon/<卫星名>")`，卫星分布另用母行星路径（见 [MoonModel]）。
 * **不复用** `name.hashCode()`：新天体一律走可跨语言复算的路径派生。
 *
 * @param name 原始名，兼作 `WarpTarget.id`。显示名由 [VirtualDesignation] 派生。
 * @param parentName 母行星名（必须是同系统里某颗 `Planet.name`）
 * @param orbitRadiusAu 绕母行星的轨道半长轴（AU）。月球 = 384 400 km = 0.00257 AU
 * @param radiusEarth 平均半径（地球半径）
 * @param massEarth 质量（地球质量）
 * @param albedo 几何反照率（0–1）
 * @param orbitalPeriodDays 绕母行星的公转周期（天）
 * @param surfaceGravityG 表面重力（g），由 [PlanetModel.surfaceGravityG] 派生
 * @param equilibriumTemperatureK 平衡温度（K），由 [PlanetModel.equilibriumTemperatureK] 派生
 */
data class Moon(
    val name: String,
    val parentName: String,
    val orbitRadiusAu: Double,
    val radiusEarth: Double,
    val massEarth: Double,
    val albedo: Double,
    val orbitalPeriodDays: Double,
    val surfaceGravityG: Double,
    val equilibriumTemperatureK: Double,
    val surface: SurfaceIdentity? = null,
    /** 原始目录字段，纯程序生成时为空。 */
    val catalog: MoonData? = null,
) {
    /** 一行说明，例如 `卫星 0.27 R⊕ · 0.0026 AU · 27 d`。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "卫星 %.2f R⊕ · %.4f AU · %.0f d · %.0f K",
            radiusEarth,
            orbitRadiusAu,
            orbitalPeriodDays,
            equilibriumTemperatureK,
        )
}

/**
 * **绕转致密天体**（伴生天体）：绕行星系中心转的致密残骸（中子星 / 白矮星）。
 *
 * ## 为什么不是 `Planet` / `Moon` / 中心天体
 *
 * 中子星与白矮星**自身发光**、不可着陆、半径以 km 计，三件事都与 `Planet`（靠反照率
 * 反射光、可着陆、半径以 R⊕ 计）不同；它们绕的是**中心天体**而不是行星，所以也不是
 * `Moon`（卫星绕母行星转）；它们又不在中心（黑洞才是中心），所以更不是 `centerKind`。
 *
 * 于是单开一个概念：物理量复用 [SystemCenterKind] 的同一套函数（半径 / 有效温度 / 光度），
 * 位置与行星一样由半长轴 + 确定性方位角摆到黄道面。它们只出现在**手写的测试系统**里
 * （例如 `BlackHoleTestSystem`），程序化生成器**不产**伴生天体。
 *
 * @param name 显示名，同时是 `WarpTarget.id`（必须全局唯一，与中心天体的 `<系统 id> A`
 *   同一套约定：伴生天体用 `B` / `C` …，即双星 / 三星系统的"伴星"惯例）
 * @param kind 致密残骸类型。**只允许** [SystemCenterKind.NEUTRON_STAR] / [WHITE_DWARF]
 *   （中心天体已在 `centerKind` 里，伴生天体不可能再是恒星 / 黑洞中心）
 * @param semiMajorAxisAu 绕中心天体的轨道半长轴（AU）
 * @param massSolar 质量（太阳质量）。半径 / 有效温度 / 光度都由 [kind] 派生
 */
data class CompanionBody(
    val name: String,
    val kind: SystemCenterKind,
    val semiMajorAxisAu: Double,
    val massSolar: Double,
) {
    /** 半径（太阳半径），由 [kind] 的物理函数派生。 */
    val radiusSolar: Double get() = kind.radiusSolar(massSolar)

    /** 有效温度（K），由 [kind] 的物理函数派生。 */
    val temperatureK: Double get() = kind.temperatureK(massSolar)

    /** 光度（太阳光度），由 [kind] 的物理函数派生。 */
    val luminositySolar: Double get() = kind.luminositySolar(massSolar)

    /** 一行说明，例如 `中子星 1.4 M☉ · 0.50 AU`。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "%s %.1f M☉ · %.2f AU",
            kind.label,
            massSolar,
            semiMajorAxisAu,
        )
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
 * **具名致密天体**（[CompactRemnantCatalog]）同理：显示真实名称（"天鹅座X-1"），
 * 不能把内部 id（`remnant:cygnus-x-1 A`）摆到界面上。
 *
 * @param systemId 行星系 id
 * @return 中心天体显示名
 */
fun centerDesignationOf(systemId: String): String =
    when {
        systemId == SolarSystem.ID -> SolarSystem.CENTER_NAME
        else -> CompactRemnantCatalog.centerNameOf(systemId) ?: "$systemId A"
    }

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
 * @param virtual 是否生成物（无观测数据）；决定中心天体与行星的**显示名**走
 *   [VirtualDesignation] 还是正式名
 */
data class PlanetarySystem(
    val id: String,
    val star: StarClass,
    val starMassSolar: Double,
    val starRadiusSolar: Double,
    val starTemperatureK: Double,
    val planets: List<Planet>,
    val centerKind: SystemCenterKind = SystemCenterKind.STAR,
    /**
     * 卫星（绕 [planets] 里某颗行星转）。
     *
     * 目录与程序生成都由 MoonModel 补全，默认空也合法。
     *
     * 顺序约定：**按 [Moon.parentName] 在 [planets] 里的位置、再按轨道半径升序**。
     * 消费方（`SystemSkyFromCruise.moonCentersLocalAu` / `SystemBodyTargets`）
     * 依赖"同一份顺序"，否则窗外那颗与锁定那颗会不是同一颗（同 BUG-0057 的形态）。
     */
    val moons: List<Moon> = emptyList(),
    /**
     * 绕中心天体转的**伴生致密天体**（中子星 / 白矮星）。
     *
     * 默认空：程序化生成器不产伴生天体（与 [CompanionBody] 的类注释同口径）。
     * 目前只有手写的测试系统会填（`BlackHoleTestSystem`）。顺序约定：按半长轴升序。
     */
    val companions: List<CompanionBody> = emptyList(),
    /**
     * 这个行星系是否是**生成**的（没有观测数据）。
     *
     * `true`（生成器产出）：显示名走 [VirtualDesignation]（`(虚拟)未知恒星-…`），
     * 界面不得展示任何天文资料文字。
     * `false`（手写 / 真实数据来源，如太阳系）：保留正式名（"太阳""地球"）。
     *
     * **只影响显示**：`id`、行星名（作为 id）、种子与轨道都不因它改变，
     * 所以打开 / 关闭它不会让既有系统的天体"换一个位置"。
     */
    val virtual: Boolean = false,
) {
    /** 同一系统所有缩略图共用，未展开星图的航行帧无需建立。 */
    val moonDiagrams: Map<String, MoonDiagram> by lazy { MoonDiagram.of(this) }

    /** 仅供行星系示意图。每个行星系在第一次显示时分配一次。 */
    val orbitDiagram: OrbitDiagram? by lazy { OrbitDiagram.of(this) }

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

    /**
     * 这个行星系里**最外侧绕转天体**的轨道半长轴（AU）；没有任何绕转天体时返回 0。
     *
     * ## 为什么要连伴生天体一起算
     *
     * 黑洞测试系（`BlackHoleTestSystem`）**没有行星**，只有 0.5 / 2.0 AU 的中子星与白矮星。
     * 只看 `planets` 会得到 0，于是"这个系有多大"被读成"零"，超巡定标会退到底限。
     *
     * ## 它是什么、不是什么
     *
     * 是**显示 / 定标用的尺度**，不是物理边界：轨道之外还有雪线、日球层、奥尔特云，
     * 但玩家真正会飞到的"最远一颗天体"就是这一圈。
     * 消费方：[`SystemCruiseBand`](../../../../../app/src/main/java/com/spacetraveler/flight/SystemCruiseBand.kt)
     * 用它算"横穿直径要多久"。
     *
     * @return 半长轴（AU，`>= 0`）；行星与伴生天体取最大者
     */
    val outermostSemiMajorAxisAu: Double
        get() {
            val planetMax = planets.maxOfOrNull { it.semiMajorAxisAu } ?: 0.0
            val companionMax = companions.maxOfOrNull { it.semiMajorAxisAu } ?: 0.0
            return maxOf(planetMax, companionMax)
        }

    /**
     * HUD 一行：`G 型黄星 · 4 颗行星` / `黑洞 · 2 颗行星` / `黑洞 · 中子星 · 白矮星`。
     *
     * 有伴生天体时（黑洞测试系统）改用伴生天体描述：它们不是行星，
     * 写"0 颗行星"反而读不出这个系统里有什么。
     */
    fun summary(): String =
        if (companions.isEmpty()) {
            "$centerLabel · ${planets.size} 颗行星"
        } else {
            "$centerLabel · " + companions.joinToString(" · ") { it.kind.label }
        }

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
            val planet =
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
            generated += planet.copy(
                surface = PlanetSurfaceRules.resolve(systemId, index, star, centerKind, planet),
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
            // 生成器产出的一律没有观测数据（见 VirtualDesignation 的类注释）。
            virtual = true,
        ).let { system ->
            system.copy(moons = MoonModel.forSystem(system, seed))
        }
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

/*
 * `fnv1a64` 与它的两个常数已于 2026-12-05 迁到 `com.spacetraveler.math.Fnv1aHash`：
 * 它被 6 个领域包共用，留在 `universe` 会让其余包反向依赖本包（ADR-0025 环回潮）。
 */

