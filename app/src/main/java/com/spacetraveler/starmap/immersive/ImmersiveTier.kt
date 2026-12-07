package com.spacetraveler.starmap.immersive

/**
 * 沉浸星图的**层级阶梯**（2026-12-03 负责人需求第 2–6 条）。
 *
 * ## 为什么单独一个枚举
 *
 * 星图的每一次"展开"都是"从某一层结构进入它的内部"，下一层是什么必须只有一个口径：
 *
 * | 当前层（被展开的结构） | 展开后看到的内容层 | 可点选的结构 |
 * | --- | --- | --- |
 * | 微波背景辐射（壳） | 可观测宇宙 | 星系团区域 |
 * | 可观测宇宙 | 星系团 | 星系团 |
 * | 星系团 | 星系 | 星系 |
 * | 星系 | 行星系 | 行星系 |
 * | 行星系 | 天体 | 天体（终点，不再展开） |
 *
 * 这里的 `child` 是**当前层内部的下一层**，因此"点一个光点再展开"永远是
 * `结构.tier.child`，不需要在各处写 `when` 列表。
 *
 * ## 与旧星图的关系
 *
 * 旧星图（桌面沙盘）的层级是 `StarMapLevel`（可观测宇宙 / 星系 / 行星系三档），
 * 它是"按视半径判档"的**取景**概念，与本枚举不是一套东西：
 * 本枚举是**可展开结构的父子关系**，不随视半径变化。两套名字不许互相替代。
 *
 * @param parent 上一层结构层级；`null` = 最外层（微波背景辐射）
 * @param displayName 玩家可见名（中文口径见 `docs/glossary.md`）
 */
enum class ImmersiveTier(
    val parent: ImmersiveTier?,
    val displayName: String,
) {

    /** 可观测宇宙微波背景辐射：初始状态的那颗球壳，半径 = 展开边界 − 1 cm。 */
    COSMIC_MICROWAVE_BACKGROUND(
        parent = null,
        displayName = "可观测宇宙微波背景辐射",
    ),

    /** 可观测宇宙：微波背景壳内部的宇宙网，光点是星系团区域。 */
    OBSERVABLE_UNIVERSE(
        parent = COSMIC_MICROWAVE_BACKGROUND,
        displayName = "可观测宇宙",
    ),

    /** 星系团：一个星系团内部的成员星系。 */
    GALAXY_CLUSTER(
        parent = OBSERVABLE_UNIVERSE,
        displayName = "星系团",
    ),

    /** 星系：一颗星系内部的恒星 / 行星系。 */
    GALAXY(
        parent = GALAXY_CLUSTER,
        displayName = "星系",
    ),

    /** 行星系：一颗恒星与它的行星。 */
    PLANETARY_SYSTEM(
        parent = GALAXY,
        displayName = "行星系",
    ),

    /** 天体：行星 / 恒星本体；**终点层**，没有可展开的内部。 */
    CELESTIAL_BODY(
        parent = PLANETARY_SYSTEM,
        displayName = "天体",
    ),
    ;

    /**
     * 展开这一层之后看到的内容层；`null` = 不能再展开（天体是终点）。
     *
     * 用序号加一而不是各写一遍 `when`：层级顺序改一次（例如将来插入"超星系团"），
     * 只动枚举声明，所有调用方自动跟上。
     */
    val child: ImmersiveTier? get() = entries.getOrNull(ordinal + 1)

    /** 是否是终点层（没有内部）。 */
    val isTerminal: Boolean get() = child == null

    /** 这一层是否还有可展开的内部。 */
    val hasInterior: Boolean get() = !isTerminal

    /** 层级深度：微波背景 = 0，天体 = 5。调试读数与日志用。 */
    val depth: Int get() = ordinal
}
