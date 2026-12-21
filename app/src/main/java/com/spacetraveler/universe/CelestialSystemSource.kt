package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64

/**
 * **行星系的来源**：给定系统 id 与种子，产出一个 [PlanetarySystem]。
 *
 * ## 为什么要有这层接口
 *
 * 2026-11-10 负责人定下"天体尽量程序生成，生成方式封装好、后续可整体替换"：
 * 预研工程（`pre_dev_celestial_lab` / `pre_dev_sky_lab`）会不断试出更好的算法，
 * 而正式工程的调用方（落点、预加载、调试摆位、HUD、锁定）不应该跟着改。
 *
 * 之前 `ProceduralUniverse.planetarySystemOf` 直接调 [PlanetarySystemGenerator] 与
 * [SolarSystem]，是**具体单例直连**：换算法或加"真实数据来源"都要改调用方。
 * 现在调用方只认本接口，实现由 [PlanetarySystemSources] 按优先级挑。
 *
 * 参照 [`.cursor/rules/modular-decoupling.mdc`](../../../../../../.cursor/rules/modular-decoupling.mdc)：
 * "扩展点要显式 —— 接口 + 注册表，新实现自己注册"。这里的第二个实现**已经存在**
 * （手写太阳系 vs 程序生成），所以不是"为将来提前抽象"。
 *
 * ## 一个来源只回答两件事
 *
 * 1. **认不认领**这个 id（[systemOfOrNull] 返回 `null` = 不认领，交给下一个来源）；
 * 2. 认领的话，**同一个 id + 同一个种子**必须永远给出同一个系统（确定性）。
 *
 * 第 2 条是硬要求：地形种子、锁定目标、HUD 读数全都建立在这个前提上，
 * 一旦某次生成结果不同，"同一个星球下次进去就变了"。
 */
interface PlanetarySystemSource {

    /**
     * 这个来源的名字（日志与单测断言用，不参与业务判断）。
     *
     * 取英文短横线式（`procedural` / `authored`），日志里好 grep。
     */
    val name: String

    /**
     * 取行星系。
     *
     * @param systemId 行星系目标 id（例如 `Sol`、`A1656-G3-S2`）
     * @param seed 平行宇宙种子。**只有程序化来源读它**；手写 / 真实数据来源忽略它
     *   （真实天体的观测值不该随种子变，否则"按真实天文数据生成"就不成立了）
     * @return 认领并且生成成功时返回系统；不认领（或数据缺失）返回 `null`
     */
    fun systemOfOrNull(systemId: String, seed: Long): PlanetarySystem?
}

/**
 * **程序化来源**：任何 id 都能生成（当前是 [PlanetarySystemGenerator]）。
 *
 * 它是注册表里的**兜底**：总是最后一个，永远认领。所以注册表一定能拿到系统，
 * 调用方不需要处理"没有任何来源认领"的分支。
 */
object ProceduralPlanetarySystemSource : PlanetarySystemSource {

    override val name: String = "procedural"

    /** 永远认领：id 只作为哈希输入，任何字符串都有确定的系统。 */
    override fun systemOfOrNull(systemId: String, seed: Long): PlanetarySystem =
        PlanetarySystemGenerator.generate(systemId, seed)
}

/**
 * **手写来源**：用真实观测值写死的系统（太阳系 + [`CompactRemnantCatalog`] 的具名致密天体）。
 *
 * ## 为什么真实天体不走"反向解算成种子"
 *
 * 负责人的设想是"已有天文数据的天体也可以根据天文信息反向解算成对应的 seed"。
 * 这条路对**当前**生成器不可行：种子 → 参数是伪随机哈希（`SplitMix64`），
 * 不是可逆的连续映射。要让"太阳 + 8 颗行星 × 5 个物理量"同时落到观测值上，
 * 等于在 2⁶⁴ 个种子里找同时命中几十个实数区间的那一个 —— 概率上等于零。
 *
 * 所以真实天体采用**两层分工**（见 ADR-0018）：
 *
 * | 层 | 真实天体（太阳系） | 程序化天体 |
 * | --- | --- | --- |
 * | 天体测量（半长轴 / 半径 / 质量 / 反照率） | **手写观测值**（本来源） | 生成器抽样 |
 * | 外观（地形 / 云 / 贴图） | **种子生成**（`PlanetLanding.bodyScaleOf` 的 `bodySeed`） | 同一套 |
 * | 派生量（重力 / 平衡温度 / 周期） | **同一套公式**（`PlanetModel`） | 同一套 |
 *
 * 存储代价很小：真实天体的观测值每颗只有 6 个数（约 48 字节），
 * 外观完全由种子派生，不需要任何贴图 / 网格资产。
 *
 * 忽略 [seed] 是**有意的**：真实天体的观测值不能随平行宇宙变。
 */
object AuthoredPlanetarySystemSource : PlanetarySystemSource {

    override val name: String = "authored"

    /**
     * 认领 [SolarSystem.ID] 与 [CompactRemnantCatalog] 里的 `remnant:<key>`；
     * 其余 id 返回 `null` 交给下一个来源。
     *
     * 具名致密天体的系统是**空行星系统**（只有中心天体），所以必须由本来源认领：
     * 交给程序化生成器会按 id 哈希抽中心类型，抽到的可能是恒星 —— 那就成了
     * "搜天鹅座 X-1、飞过去是颗黄星"。
     */
    override fun systemOfOrNull(systemId: String, seed: Long): PlanetarySystem? =
        if (systemId == SolarSystem.ID) {
            SolarSystem.SYSTEM
        } else {
            CompactRemnantCatalog.systemOfOrNull(systemId)
        }
}

/**
 * **行星系来源注册表**：按顺序问每个来源，第一个认领的胜出。
 *
 * ## 顺序就是优先级
 *
 * 1. 手写 / 真实数据（`authored`）—— 真实天体必须用它，不能被生成器覆盖；
 * 2. 程序化（`procedural`）—— 兜底，永远认领。
 *
 * 新增来源（例如把预研算法接进正式工程）只需要在这里插一行，
 * 调用方（`ProceduralUniverse` 及其上游）一行都不用改。
 */
object PlanetarySystemSources {

    /**
     * 按优先级排列的来源。
     *
     * 列表里**必须有一个永远认领的来源**（当前是 [ProceduralPlanetarySystemSource]），
     * 否则 [systemOf] 会无系统可返 —— 单测 `行星系来源注册表永远能给出系统` 守着这条。
     */
    val ordered: List<PlanetarySystemSource> =
        listOf(
            AuthoredPlanetarySystemSource,
            ProceduralPlanetarySystemSource,
        )

    /**
     * 取行星系（注册表版本）。
     *
     * @param systemId 行星系目标 id
     * @param seed 平行宇宙种子（只影响程序化来源）
     * @return 首个认领该 id 的来源给出的系统
     * @throws IllegalStateException 所有来源都不认领（说明注册表缺兜底，属编码错误）
     */
    fun systemOf(systemId: String, seed: Long = 0L): PlanetarySystem =
        systemOfOrNull(systemId, seed)
            ?: error("没有行星系来源认领 id=$systemId（注册表缺兜底来源，见 PlanetarySystemSources）")

    /**
     * 取行星系，未认领时返回 `null`。
     *
     * @return 首个认领该 id 的系统；都不认领时为 `null`
     */
    fun systemOfOrNull(systemId: String, seed: Long = 0L): PlanetarySystem? {
        for (source in ordered) {
            source.systemOfOrNull(systemId, seed)?.let { return it }
        }
        return null
    }

    /**
     * 哪个来源会认领这个 id（调试 / 日志用，不影响生成）。
     *
     * @return 认领者；都不认领时返回 `null`
     */
    fun sourceNameOf(systemId: String): String? =
        ordered.firstOrNull { it.systemOfOrNull(systemId, seed = 0L) != null }?.name
}

/**
 * **天体种子的派生规则**（"天体数据只存一串 seed"的落点）。
 *
 * ## 唯一输入是天体路径，不存任何种子
 *
 * 路径 = 系统 id + 天体在系统内的位置（行星序号 / 卫星序号）。
 * 于是"这颗星的地形长什么样"完全由路径决定，存档里不需要字段，
 * 跨会话 / 跨设备 / 换机重装都还原成同一颗星球（实测依据见 `TerrainChunkKey` 的注释）。
 *
 * ## 为什么复用 `fnv1a64` 而不是 `hashCode()`
 *
 * `String.hashCode()` 是 JVM 契约（稳定），但**跨语言**不稳定：
 * 预研工程或工具链一旦用 Python 复算同一颗星球（生成效果对比、离线烘图），
 * 结果就会对不上。`fnv1a64` 在同一份实现里只有一个定义
 * （`PlanetarySystem.kt`，`PlanetarySystemGenerator` 也在用），
 * 几行就能照抄到任何语言，所以两边算出来的种子必然一致。
 *
 * @param bodyPath 天体路径，例如 `Sol/planet/2`（地球）、`Sol/moon/2/0`（月球）
 * @return 64 位种子（可为负；使用方按位用，不做正数假设）
 */
fun celestialBodySeedOf(bodyPath: String): Long = fnv1a64(bodyPath)
