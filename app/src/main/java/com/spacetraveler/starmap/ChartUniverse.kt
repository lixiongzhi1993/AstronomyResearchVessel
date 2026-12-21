package com.spacetraveler.starmap

import com.spacetraveler.universe.WarpTarget

/**
 * 以**星表**为唯一锚点的宇宙结构（取代原来的 265 个 Abell 团）。
 *
 * ## 结构只有三层，与星图一一对应
 *
 * | 层 | id | 星图里是什么 |
 * | --- | --- | --- |
 * | 星系团区域 | `chart:group/<PGC>` | 可观测宇宙里那颗光点 |
 * | 星系 | `chart:group/<PGC>/g0` | 该群中心那颗星系（星表一群只给一个位置） |
 * | 行星系 | `chart:group/<PGC>/g0/s<n>` | 星系盘上的第 n 颗光点 |
 *
 * 这条链条**与 `StarMapTargets` 完全一致**，所以"星图上锁了谁 → 飞过去落在哪"
 * 不需要任何翻译：同一串 id 既是星图的锁定键，也是跃迁目标的键，
 * 还是星图上反查位置的键（`StarMapTargets.positionOf`）。
 *
 * ## 为什么每个群只取 [SYSTEMS_PER_GROUP] 个行星系
 *
 * 星图上每个星系画 6500 颗光点，而每颗光点都是一个**可以锁定的行星系**。
 * 6500 × 38 053 群 = 2.5 亿个目标，任何设备都装不下。
 *
 * 所以跃迁目标表只收每个群的**前 8 颗光点**（序号 0–7）：
 * 放在星图上就是星系中心附近那一圈最亮的光点，玩家放大了能点到，
 * 也不会因为"目标表里有 2.5 亿条"而把内存吃光。
 * 锁到第 8 颗以外的光点仍然能跃迁（`setTarget` 不看表），
 * 只是落点解析不到上级星系，层级链会缺点东西 —— 见 [targetsOf] 的注释。
 *
 * ## 为什么要有预算（[CLUSTER_BUDGET]）
 *
 * 星表 38 053 群 × 10 条目标 = 38 万个 `WarpTarget`（约 50 MB）＋ 同样规模的
 * `byId` 表。一体机的堆撑不住，检索也会从 0.1 ms 退到数十毫秒。
 * 所以按距离**分层抽样**取 [CLUSTER_BUDGET] 个群：近处密、远处疏，
 * 让"家门口"有足够多的目标，同时也让宇宙尺度上处处有落点。
 */
object ChartUniverse {

    /** 每个星系收进目标表的行星系个数（星场下标 0..7）。 */
    const val SYSTEMS_PER_GROUP: Int = 8

    /** 收进目标表的星系群个数。10 条目标 × 800 群 = 8 000 条，与原来的 9 千条同量级。 */
    const val CLUSTER_BUDGET: Int = 800

    /**
     * 预算里"取最近的"那一半。
     *
     * 飞船开局在银河系（星图原点），玩家最先锁的必然是附近的群，
     * 所以一半预算留给最近的这些群；另一半按距离等间隔铺满全天区。
     */
    private const val NEAREST_SHARE: Int = CLUSTER_BUDGET / 2

    /**
     * 抽样出来的星系群（按距离从近到远）。
     *
     * @param chart 星表
     * @param budget 最多取多少个群
     * @return 抽样结果；星表为空时为空表
     */
    fun sampleGroups(chart: ChartCatalog, budget: Int = CLUSTER_BUDGET): List<GalaxyGroupRecord> {
        val groups = chart.groups
        if (groups.size <= budget) return groups.sortedBy { it.positionMpc.length() }
        val sorted = groups.sortedBy { it.positionMpc.length() }
        val nearest = minOf(NEAREST_SHARE, budget)
        val restBudget = budget - nearest
        val result = ArrayList<GalaxyGroupRecord>(budget)
        result.addAll(sorted.subList(0, nearest))
        if (restBudget > 0) {
            val rest = sorted.subList(nearest, sorted.size)
            // 等间隔取样：步长取整会让末尾多出一段空隙，所以按"浮点步长 + 取整下标"走
            val step = rest.size.toDouble() / restBudget
            for (index in 0 until restBudget) {
                val source = (index * step).toInt().coerceIn(0, rest.size - 1)
                result.add(rest[source])
            }
        }
        return result.sortedBy { it.positionMpc.length() }
    }

    /**
     * 一个星系群展开成"它自己 + 中心星系 + 前 8 个行星系"。
     *
     * 群正好在原点（距离为 0）时整组都取不出来：距离 0 算不出跃迁时间。
     *
     * @param group 星系群
     * @param virtualBodies `false` = 关闭「开启虚拟天体」：只给群本身，
     *   不生成中心星系与行星系（那些层级没有真实数据，见 `docs/design/virtual-body-mode.md` §1）
     * @return 目标（2 + [SYSTEMS_PER_GROUP] 条）；群在原点时为空表
     */
    fun targetsOf(group: GalaxyGroupRecord, virtualBodies: Boolean = true): List<WarpTarget> {
        val cluster = StarMapTargets.clusterTargetOf(group) ?: return emptyList()
        if (!virtualBodies) return listOf(cluster)
        val galaxy = StarMapTargets.galaxyTargetOf(group) ?: return emptyList()
        // 只取前 SYSTEMS_PER_GROUP 颗（盘面前缀）：整张星场 6 500 颗，目标表 800 个群
        // 全建一遍等于在主线程造 520 万颗光点，实测触发 ANR（BUG-0111）
        val headStars = ChartStarField.headStars(group.pgc, SYSTEMS_PER_GROUP)
        val systems = ArrayList<WarpTarget>(SYSTEMS_PER_GROUP)
        for (index in 0 until SYSTEMS_PER_GROUP) {
            val star = headStars.getOrNull(index) ?: break
            systems += StarMapTargets.systemTargetOf(group, star) ?: continue
        }
        return listOf(cluster, galaxy) + systems
    }

    /**
     * 抽样出来的全部目标（平铺）。
     *
     * @param chart 星表
     * @param budget 群预算
     * @param virtualBodies `false` = 关闭「开启虚拟天体」：每群只出它自己
     *   （目标表因此是"群"的平铺表，抵达即终点）
     */
    fun expand(
        chart: ChartCatalog,
        budget: Int = CLUSTER_BUDGET,
        virtualBodies: Boolean = true,
    ): List<WarpTarget> {
        val groups = sampleGroups(chart, budget)
        val perGroup = if (virtualBodies) 2 + SYSTEMS_PER_GROUP else 1
        val result = ArrayList<WarpTarget>(groups.size * perGroup)
        for (group in groups) result += targetsOf(group, virtualBodies)
        return result
    }
}
