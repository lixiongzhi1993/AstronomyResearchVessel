package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64

/**
 * **按名称查出来的不是类型时，按中心天体类型查**。
 *
 * ## 为什么需要它（2026-11-30 需求 3）
 *
 * 负责人要求"查找宇宙星图中的黑洞 / 中子星 / 白矮星，跳过去测降落"。
 * 先查了本项目实际携带的天文资料，结论必须写清楚：
 *
 * | 数据 | 内容 | 有没有黑洞 / 中子星 |
 * | --- | --- | --- |
 * | `app/assets/stars/star_catalog.bin`（HYG v4.1） | 8 920 颗 ≤6.5 等**恒星** | 没有（这些天体太暗，HYG 不收） |
 * | `app/assets/deepsky/deep_sky_catalog.bin`（OpenNGC + Abell） | 2 068 个深空天体（星系 / 星云 / 星团） | 没有（只有 7 个超新星遗迹，它们是遗迹不是天体） |
 * | `app/assets/starmap/cosmicflows4-groups.tsv`（CosmicFlows-4） | 星系**群**，跃迁目标的最小单位是"群" | 没有 |
 *
 * 也就是说：**项目里没有"真实名字的黑洞 / 中子星"这份星表**，`target find <名字>` 不可能
 * 直接找到天鹅座 X-1 或蟹状星云脉冲星。真实数据只能到"星系群"，再往下的行星系是程序生成的，
 * 中心天体类型由 [SystemCenterKind] 按 6% 的比例抽样。
 *
 * 所以这里提供的是**按类型检索生成宇宙**：给定行星系 id，用**与生成器完全相同**的
 * 随机流算出它的中心天体类型，再让 `target find 黑洞` 只列这一类。
 * 名称与编号是生成的（例如 `chart:group/1234/g0/s3`），但"是黑洞"这件事与真正跃迁过去
 * 看到的中心天体**同源**：两边都走 [SystemCenterKind.sample]，不存在"搜到 A、飞到 B"。
 *
 * ## 确定性
 *
 * 生成器在 [PlanetarySystemGenerator.generate] 里用
 * `SplitMix64(fnv1a64("<系统 id>/center") xor seed)` 播一条**独立**随机流
 * （见 `SystemCenterKind` 的注释：独立流是为了不给既有系统换行星）。
 * 本对象逐字复制那一行。生成器改播种方式时这里必须同步 ——
 * 单测 `SystemCenterProbeTest` 会拿真实生成器交叉校验，改漏了会直接红。
 */
object SystemCenterProbe {

    /**
     * 这个行星系的中心天体类型。
     *
     * @param systemId 行星系 id（与 `PlanetarySystemSources.systemOf` 的入参同一份）
     * @param seed 平行宇宙种子（与生成器的 `seed` 同一份；产品路径恒为 0）
     * @return 中心天体类型（恒星 / 中子星 / 黑洞）
     */
    fun kindOf(systemId: String, seed: Long = 0L): SystemCenterKind =
        SystemCenterKind.sample(SplitMix64(fnv1a64("$systemId/center") xor seed))

    /**
     * 查询词是否是"中心天体类型"关键字（中文 / 英文 / 常用缩写）。
     *
     * 判据用**整词（整句）比较**而不是子串：`target find star` 不该把 "Starburst" 这种
     * 名字里的 star 当类型；中文同理 —— 具名天体的名字里就带类型词
     * （`蟹状星云脉冲星` 含"脉冲星"），按包含匹配会把一次精确的名字搜索变成
     * "距离最近的同类天体"（2026-11-30 实测：`target lock 蟹状星云脉冲星` 锁到了船帆座脉冲星）。
     * 调用方（`PortholeEditorHost`）先按名字查，名字查不到再走本函数，所以
     * "查某种类型"仍然只需输入类型词本身（`黑洞` / `中子星` / `致密`）。
     *
     * @param query 用户输入（大小写不敏感）
     * @return 命中的类型过滤；不是类型查询时 `null`
     */
    fun filterOfQuery(query: String): CenterKindFilter? {
        val word = query.trim().lowercase(java.util.Locale.US)
        if (word.isEmpty()) return null
        return when {
            word in BLACK_HOLE_WORDS || word == "黑洞" -> CenterKindFilter.Exact(SystemCenterKind.BLACK_HOLE)
            word in NEUTRON_STAR_WORDS || word == "中子星" || word == "脉冲星" ->
                CenterKindFilter.Exact(SystemCenterKind.NEUTRON_STAR)
            word in WHITE_DWARF_WORDS || word == "白矮星" ->
                CenterKindFilter.Exact(SystemCenterKind.WHITE_DWARF)
            word in COMPACT_WORDS || word == "致密" || word == "致密天体" -> CenterKindFilter.Compact
            word in STAR_WORDS || word == "恒星" -> CenterKindFilter.Exact(SystemCenterKind.STAR)
            else -> null
        }
    }

    /** 中文类型名（日志与 `target find` 的读数用）。 */
    fun labelOf(kind: SystemCenterKind): String =
        when (kind) {
            SystemCenterKind.STAR -> "恒星"
            SystemCenterKind.NEUTRON_STAR -> "中子星"
            SystemCenterKind.BLACK_HOLE -> "黑洞"
            SystemCenterKind.WHITE_DWARF -> "白矮星"
        }

    /** 英文类型名（`blackhole` 这类查询词的反向；只用于读数）。 */
    fun englishNameOf(kind: SystemCenterKind): String =
        when (kind) {
            SystemCenterKind.STAR -> "star"
            SystemCenterKind.NEUTRON_STAR -> "neutron-star"
            SystemCenterKind.BLACK_HOLE -> "black-hole"
            SystemCenterKind.WHITE_DWARF -> "white-dwarf"
        }

    /** 英文关键字（整词匹配）。 */
    private val BLACK_HOLE_WORDS = setOf("blackhole", "black-hole", "black hole", "bh")
    private val NEUTRON_STAR_WORDS =
        setOf("neutronstar", "neutron-star", "neutron star", "pulsar", "ns")
    private val WHITE_DWARF_WORDS = setOf("whitedwarf", "white-dwarf", "white dwarf", "wd")
    private val COMPACT_WORDS = setOf("compact", "compactobject", "compact-object", "remnant")
    private val STAR_WORDS = setOf("star", "mainsequence", "main-sequence")

    /**
     * 中心天体类型的过滤条件。
     *
     * 为什么不用 `SystemCenterKind?` 一个值：`致密` 对应三种类型，
     * 用枚举会丢信息。`sealed` 也让调用方的 `when` 必须写全（新增类型时不会静默漏）。
     */
    sealed interface CenterKindFilter {

        /** 只认某一种中心天体。 */
        data class Exact(val kind: SystemCenterKind) : CenterKindFilter

        /** 认全部致密天体（中子星 / 黑洞 / 白矮星）。 */
        data object Compact : CenterKindFilter
    }

    /**
     * 某个类型是否满足过滤条件。
     *
     * @param filter 过滤条件
     * @param kind 候选系统的中心天体类型
     */
    fun accepts(filter: CenterKindFilter, kind: SystemCenterKind): Boolean =
        when (filter) {
            is CenterKindFilter.Exact -> kind == filter.kind
            CenterKindFilter.Compact ->
                kind == SystemCenterKind.NEUTRON_STAR ||
                    kind == SystemCenterKind.BLACK_HOLE ||
                    kind == SystemCenterKind.WHITE_DWARF
        }

    /** 过滤条件的人读名称（日志用）。 */
    fun labelOf(filter: CenterKindFilter): String =
        when (filter) {
            is CenterKindFilter.Exact -> labelOf(filter.kind)
            CenterKindFilter.Compact -> "致密天体"
        }
}
