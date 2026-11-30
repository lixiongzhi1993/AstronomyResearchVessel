package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import java.util.Locale

/**
 * **具名致密天体目录**：把天文学里有专名的黑洞 / 中子星 / 白矮星登记成可搜索、可跃迁的目标。
 *
 * ## 为什么需要它（2026-11-30 需求 3）
 *
 * 需求原文："查找宇宙星图中中子星 / 矮星 / 黑洞等特殊天体，跃迁并测试降落"。
 * 本项目随包的天文资料里**没有**任何一颗具名致密天体（复核见
 * [`docs/astronomy/compact-remnants.md`](../../../../../../docs/astronomy/compact-remnants.md)）：
 *
 * | 数据 | 内容 | 有没有具名致密天体 |
 * | --- | --- | --- |
 * | `stars/star_catalog.bin`（HYG v4.1，≤6.5 等） | 8 920 颗**主序 / 巨星** | 没有（最暗只到 6.5 等） |
 * | `deepsky/deep_sky_catalog.bin`（OpenNGC） | 星系 / 星云 / 星团 | 没有（7 个超新星遗迹是遗迹，不是天体本身） |
 * | `starmap/cosmicflows4-groups.tsv` | 星系**群** | 没有 |
 *
 * 所以这里维护一份**极小的手写目录**（10 条）：每条都取真实天体的
 * **赤经 / 赤纬 / 距离 / 质量**，只用来做三件事：
 *
 * 1. 给这个方向造一个**具名行星系**（系统 id = `remnant:<key>`，中心天体类型与真实一致）；
 * 2. 在星图目标表里登记一条**可搜索、可锁定、可跃迁**的行星系目标；
 * 3. 跃迁抵达后用 [PlanetarySystem] 的同一套渲染 / 降落链（与程序化系统没有第二套代码）。
 *
 * ## 说清楚"真实"到哪一层
 *
 * - **真实**：名字、类别（黑洞 / 中子星 / 白矮星）、天球方向、距离、残留天体质量；
 * - **生成**：这个系统里有什么（本项目不产行星时就是"只有中心天体"）、外观、地形。
 *
 * 这和太阳系的处理是同一套口径（`AuthoredPlanetarySystemSource`：天体测量手写、
 * 外观由种子生成）。**不要**把这里说成"观测了该系统的行星"——目录里没有行星。
 *
 * ## 坐标与单位
 *
 * - 赤经 [Remnant.rightAscensionHours]：小时（0–24），J2000；
 * - 赤纬 [Remnant.declinationDegrees]：度（−90–+90），J2000；
 * - 方向由 [celestialUnitDirection] 转成 Stage 坐标，与星点、深空天体**同一条公式**
 *   （赤经 0h → +X，赤纬 +90° → +Y，赤经 6h → −Z）；
 * - 距离：光年（`1 pc = 3.2615638 ly`）。
 *
 * ## 为什么黑洞质量要反推"母星质量"
 *
 * [PlanetarySystem.centerMassSolar] 的既有口径是"黑洞 = 母星质量 × 0.3（下限 3）"。
 * 要让中心天体真的是观测到的 21.2 M☉（天鹅座 X-1），只能把母星质量写成
 * `21.2 / 0.3 = 70.7 M☉` —— 这也正是该类黑洞的合理前身星量级（O 型星）。
 * 中子星 / 白矮星的质量是常量（1.4 / 0.6 M☉），与目录里的观测值一致，不需要反推。
 *
 * ## 数据出处
 *
 * 名称与坐标取 SIMBAD / NASA 天体物理数据页的公开数值；距离取近年综述的中值。
 * 类目表与逐条出处见 [`docs/astronomy/compact-remnants.md`](../../../../../../docs/astronomy/compact-remnants.md)。
 * 这些是**观测事实**（不受版权保护），没有随包第三方数据文件。
 */
object CompactRemnantCatalog {

    /**
     * 一条具名致密天体。
     *
     * @param key 系统 id 的 ASCII 段（`remnant:<key>`）。**稳定**：它决定天体种子，
     *   改名会让该系统的地形"换一张脸"
     * @param name 中文显示名（HUD / 搜索结果的正文）
     * @param kind 中心天体类型（与真实类别一致）
     * @param rightAscensionHours 赤经（小时，J2000）
     * @param declinationDegrees 赤纬（度，J2000）
     * @param distanceLightYears 距离（光年）
     * @param massSolar 残留天体质量（太阳质量）—— 观测值，不是生成值
     * @param aliases 检索别名（**小写**；中文名本身不必重复列）
     * @param note 一行说明（类型 + 质量来源），只用于文档与日志
     */
    data class Remnant(
        val key: String,
        val name: String,
        val kind: SystemCenterKind,
        val rightAscensionHours: Double,
        val declinationDegrees: Double,
        val distanceLightYears: Double,
        val massSolar: Double,
        val aliases: List<String>,
        val note: String,
    ) {

        /** 行星系 id。前缀 `remnant:` 不与星表的 `chart:` / `galaxy:` 撞车。 */
        val systemId: String get() = "$SYSTEM_ID_PREFIX$key"

        /** 天球单位方向（Stage 坐标，见 [celestialUnitDirection] 的约定）。 */
        val direction: Vec3
            get() = celestialUnitDirection(rightAscensionHours.toFloat(), declinationDegrees.toFloat())

        /**
         * 跃迁目标。
         *
         * `parentId` 写母星系：这些天体都在银河系内，而且 [WarpTargeting] 捕获行星系
         * 的条件就是"上级 == 当前所在星系"。若不写，玩家在银河系里根本瞄不到它们。
         */
        val warpTarget: WarpTarget
            get() =
                WarpTarget(
                    id = systemId,
                    name = name,
                    kind = WarpTargetKind.PLANETARY_SYSTEM,
                    direction = direction,
                    distanceLightYears = distanceLightYears,
                    parentId = HomeGalaxy.ID,
                )
    }

    /** 系统 id 前缀。改它等于改所有具名天体的种子与已存书签。 */
    const val SYSTEM_ID_PREFIX: String = "remnant:"

    /**
     * 目录本体（10 条）。
     *
     * 顺序按"距离由近到远"排，搜索同强度命中时读起来自然。
     */
    val entries: List<Remnant> =
        listOf(
            Remnant(
                key = "van-maanen-2",
                name = "范玛南星",
                kind = SystemCenterKind.WHITE_DWARF,
                rightAscensionHours = 0.81731,
                declinationDegrees = 5.38806,
                distanceLightYears = 14.06,
                massSolar = 0.68,
                aliases = listOf("van maanen's star", "van maanen", "wd 0046+051", "范玛南"),
                note = "白矮星（DA4），距 4.31 pc；质量 0.68 M☉",
            ),
            Remnant(
                key = "40-eridani-b",
                name = "波江座40B",
                kind = SystemCenterKind.WHITE_DWARF,
                rightAscensionHours = 3.32528,
                declinationDegrees = -7.61139,
                distanceLightYears = 16.45,
                massSolar = 0.573,
                aliases = listOf("40 eridani b", "40 eri b", "omicron2 eridani b"),
                note = "白矮星（DA4），距 5.04 pc；质量 0.573 M☉",
            ),
            Remnant(
                key = "vela-pulsar",
                name = "船帆座脉冲星",
                kind = SystemCenterKind.NEUTRON_STAR,
                rightAscensionHours = 8.58906,
                declinationDegrees = -45.17639,
                distanceLightYears = 936.0,
                massSolar = 1.4,
                aliases = listOf("vela pulsar", "psr b0833-45", "psr j0835-4510", "船帆座"),
                note = "中子星（脉冲星），距 287 pc；质量 1.4 M☉",
            ),
            Remnant(
                key = "crab-pulsar",
                name = "蟹状星云脉冲星",
                kind = SystemCenterKind.NEUTRON_STAR,
                rightAscensionHours = 5.57553,
                declinationDegrees = 22.01444,
                distanceLightYears = 6_500.0,
                massSolar = 1.4,
                aliases = listOf("crab pulsar", "psr b0531+21", "psr j0534+2200", "crab"),
                note = "中子星（脉冲星），距 2.0 kpc；质量 1.4 M☉",
            ),
            Remnant(
                key = "cygnus-x-1",
                name = "天鹅座X-1",
                kind = SystemCenterKind.BLACK_HOLE,
                rightAscensionHours = 19.97269,
                declinationDegrees = 35.20167,
                distanceLightYears = 7_240.0,
                massSolar = 21.2,
                aliases = listOf("cygnus x-1", "cygnus x1", "cyg x-1", "cyg x1", "cygx1", "cygx-1"),
                note = "恒星级黑洞，距 2.22 kpc；质量 21.2 M☉",
            ),
            Remnant(
                key = "v404-cygni",
                name = "天鹅座V404",
                kind = SystemCenterKind.BLACK_HOLE,
                rightAscensionHours = 20.40106,
                declinationDegrees = 33.86722,
                distanceLightYears = 7_800.0,
                massSolar = 9.1,
                aliases = listOf("v404 cygni", "v404 cyg", "gs 2023+338"),
                note = "恒星级黑洞，距 2.39 kpc；质量 9.1 M☉",
            ),
            Remnant(
                key = "aquila-x-1",
                name = "天鹰座X-1",
                kind = SystemCenterKind.NEUTRON_STAR,
                rightAscensionHours = 19.18778,
                declinationDegrees = 0.58500,
                distanceLightYears = 16_300.0,
                massSolar = 1.4,
                aliases = listOf("aquila x-1", "aquila x1", "aql x-1", "aql x1"),
                note = "中子星（低质量 X 射线双星），距 5 kpc；质量 1.4 M☉",
            ),
            Remnant(
                key = "centaurus-x-3",
                name = "半人马座X-3",
                kind = SystemCenterKind.NEUTRON_STAR,
                rightAscensionHours = 11.35439,
                declinationDegrees = -60.63139,
                distanceLightYears = 17_000.0,
                massSolar = 1.4,
                aliases = listOf("centaurus x-3", "cen x-3", "cen x3"),
                note = "中子星（X 射线脉冲双星），距 5.2 kpc；质量 1.4 M☉",
            ),
            Remnant(
                key = "ss-433",
                name = "SS 433",
                kind = SystemCenterKind.BLACK_HOLE,
                rightAscensionHours = 19.19711,
                declinationDegrees = 4.98278,
                distanceLightYears = 17_900.0,
                massSolar = 4.3,
                aliases = listOf("ss433", "ss 433", "天鹰座ss433"),
                note = "恒星级黑洞（微类星体），距 5.5 kpc；致密星质量 4.3 M☉",
            ),
            Remnant(
                key = "grs-1915-105",
                name = "GRS 1915+105",
                kind = SystemCenterKind.BLACK_HOLE,
                rightAscensionHours = 19.25322,
                declinationDegrees = 10.94583,
                distanceLightYears = 28_000.0,
                massSolar = 12.4,
                aliases = listOf("grs 1915+105", "grs1915", "grs 1915"),
                note = "恒星级黑洞（微类星体），距 8.6 kpc；质量 12.4 M☉",
            ),
        )

    /** `systemId → 条目`（只在首次访问时建一次）。 */
    private val bySystemId: Map<String, Remnant> by lazy {
        entries.associateBy { it.systemId }
    }

    /** `systemId → 已经造好的行星系`。手写目录是常量，可以永久缓存。 */
    private val systems: Map<String, PlanetarySystem> by lazy {
        entries.associate { it.systemId to buildSystem(it) }
    }

    /** 全部具名目标（按目录顺序）。建跃迁目标表时直接接在星图目标之后。 */
    fun warpTargets(): List<WarpTarget> = entries.map { it.warpTarget }

    /**
     * 系统 id → 具名条目；不是本目录的天体返回 `null`。
     *
     * @param systemId 行星系 id（例如 `remnant:cyg-x-1`）
     */
    fun remnantOf(systemId: String): Remnant? = bySystemId[systemId]

    /**
     * 系统 id → 行星系；不是本目录的天体返回 `null`。
     *
     * 与 [PlanetarySystemGenerator] 一样是**确定性**的：同一条目永远同一个系统。
     * 与程序化系统的差别只在数据来源（手写观测值 vs 抽样）。
     */
    fun systemOfOrNull(systemId: String): PlanetarySystem? = systems[systemId]

    /**
     * 系统 id → 中心天体类型；不是本目录的天体返回 `null`。
     *
     * 供 `target find <类型>` 使用：程序化系统靠 [SystemCenterProbe] 反算，
     * 具名天体直接读目录 —— 两边必须给出**同一个答案**，否则"搜到黑洞、
     * 飞过去却是中子星"。
     */
    fun centerKindOf(systemId: String): SystemCenterKind? = bySystemId[systemId]?.kind

    /**
     * 中心天体的显示名；不是本目录的天体返回 `null`。
     *
     * 用途：[centerDesignationOf] 对具名天体返回"天鹅座X-1"，而不是内部 id
     * `remnant:cygnus-x-1 A`（那是键，不是天体名）。
     */
    fun centerNameOf(systemId: String): String? = bySystemId[systemId]?.name

    /**
     * 某个跃迁目标可用的检索别名（**小写**）；不是具名天体时返回空表。
     *
     * 中文名不在这里重复：它就在 [WarpTarget.name] 里，调用方已经比对过。
     *
     * @param targetId 跃迁目标 id
     */
    fun aliasesOf(targetId: String): List<String> = bySystemId[targetId]?.aliases ?: emptyList()

    /**
     * 按名称 / 别名 / id 检索这条目录（大小写不敏感）。
     *
     * 命中规则（从强到弱）：
     * 1. 系统 id 或中文名**精确**；
     * 2. 别名精确；
     * 3. 中文名 / 别名 / id 前缀；
     * 4. 中文名 / 别名子串。
     *
     * 类型词（"黑洞" / "中子星"）**不在这里处理**：那是
     * [SystemCenterProbe.filterOfQuery] 的职责，两处各管一半，避免"搜 黑洞
     * 只搜到具名的那几个、漏掉程序化系统"。
     *
     * @param query 玩家输入
     * @param limit 最多返回几条（`<= 0` 返回空表）
     * @return 命中（按强度、再按距离排序）
     */
    fun search(query: String, limit: Int = 4): List<Remnant> {
        if (limit <= 0) return emptyList()
        val needle = query.trim().lowercase(Locale.US)
        if (needle.isEmpty()) return emptyList()
        // 纯数字是星图 PGC 查询（`StarMapSearch` 的半边职责），不属于本目录：
        // 别名里带数字的 `SS 433` 必须带字母才命中，否则"搜 433 号群"会被它抢走。
        if (needle.all { it.isDigit() }) return emptyList()
        if (SystemCenterProbe.filterOfQuery(query) != null) return emptyList()
        return entries
            .mapNotNull { entry ->
                val name = entry.name.lowercase(Locale.US)
                val id = entry.systemId.lowercase(Locale.US)
                val aliases = entry.aliases
                val rank =
                    when {
                        id == needle || name == needle -> 0
                        needle in aliases -> 1
                        name.startsWith(needle) || id.startsWith(needle) -> 2
                        aliases.any { it.startsWith(needle) } -> 3
                        name.contains(needle) || aliases.any { it.contains(needle) } -> 4
                        else -> return@mapNotNull null
                    }
                entry to rank
            }
            .sortedWith(compareBy({ it.second }, { it.first.distanceLightYears }))
            .take(limit)
            .map { it.first }
    }

    /**
     * 把一条具名条目造成 [PlanetarySystem]。
     *
     * ## 为什么按"母星质量"反推
     *
     * 中心天体质量的既有口径写在 [PlanetarySystem.centerMassSolar]：
     * 黑洞 = 母星质量 × [SystemCenterKind.BLACK_HOLE_MASS_SHARE_OF_PROGENITOR]。
     * 目录里存的是**残留天体**的观测质量，所以黑洞必须先折回前身星质量，
     * 否则 `centerMassSolar` 会把 21.2 M☉ 再乘一次 0.3。
     *
     * 中子星 / 白矮星的质量在 [SystemCenterKind.massSolar] 里是常量
     * （1.4 / 0.6 M☉），与目录观测值一致，无需反推；母星质量只用来给
     * `star*` 字段一个合理的谱型（中心天体标签由 `centerKind` 覆盖）。
     *
     * 行星：**空**。目录里没有任何一颗的伴生行星是观测到的，造出来就是编数据；
     * 空系统在既有链路里是合法状态（见 `SystemCruiseBand` 的 0 直径兜底）。
     */
    private fun buildSystem(entry: Remnant): PlanetarySystem {
        val progenitorMassSolar =
            when (entry.kind) {
                SystemCenterKind.BLACK_HOLE ->
                    entry.massSolar / SystemCenterKind.BLACK_HOLE_MASS_SHARE_OF_PROGENITOR
                SystemCenterKind.NEUTRON_STAR ->
                    // 中子星前身星是 8–25 M☉ 的大质量星，取 10 只影响谱型标签
                    10.0
                SystemCenterKind.WHITE_DWARF ->
                    // 白矮星前身星上限约 8 M☉；取 3 给出 B/A 型的合理前身
                    3.0
                SystemCenterKind.STAR -> error("具名致密天体不允许中心类型为恒星：${entry.systemId}")
            }
        val radiusSolar = StellarModel.radiusSolar(progenitorMassSolar)
        val temperatureK =
            StellarModel.effectiveTemperatureK(
                StellarModel.luminositySolar(progenitorMassSolar),
                radiusSolar,
            )
        return PlanetarySystem(
            id = entry.systemId,
            star = StellarModel.spectralClassOfTemperatureK(temperatureK),
            starMassSolar = progenitorMassSolar,
            starRadiusSolar = radiusSolar,
            starTemperatureK = temperatureK,
            planets = emptyList(),
            centerKind = entry.kind,
            virtual = false,
        )
    }
}
