package com.spacetraveler.starmap

import com.spacetraveler.universe.VirtualDesignation
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind

/**
 * 星图目标 → `WarpTarget` 的映射（**唯一**一处做这件事）。
 *
 * ## 为什么 id 要写成三层路径
 *
 * 现行 `WarpTargeting.priorityOf` 与 `locationAfterArrival` 都靠 `parentId` 走链条：
 * 团 → 星系 → 行星系。星图里的实际结构是"星系群 → 群中心那颗星系 → 它的行星系"，
 * 所以 id 直接编码这条路径，任何一层都能从字符串反查（见 [positionOf]）：
 *
 * | id | 层级 | 名称 |
 * | --- | --- | --- |
 * | `chart:group/<PGC>` | 星系团区域 | `星系群 PGC 12345` |
 * | `chart:group/<PGC>/g0` | 星系 | `PGC 12345` |
 * | `chart:group/<PGC>/g0/s<序号>` | 行星系 | `PGC 12345 星 #序号` |
 *
 * 用 PGC 而不是下标：星表重新导出后行序会变，下标会让"已探索的群"变成另一个。
 * `g0` 恒表示群中心那颗星系 —— Cosmicflows 一群给一个位置，没有逐成员几何。
 *
 * ## 距离
 *
 * 用**表上的光度距离**（Mpc）换成光年，与窗外星空、导航球共用同一套方位
 * （[ChartDirection.stageDirection]）。星表没有红移 → 速度的换算，所以这里不编造"到达耗时"，
 * 耗时由跃迁档的速度区间决定（`WarpTransit` 的既有机制）。
 */
object StarMapTargets {

    /** id 前缀。与 `cluster:` / `galaxy:` 并列，一眼能看出这条目标来自星图。 */
    const val ID_PREFIX: String = "chart:group/"

    /** 群中心那颗星系的固定子路径。 */
    const val MAX_MEMBER_GALAXIES = 36
    private const val CENTER_GALAXY_PATH: String = "g0"

    /** 行星系子路径前缀。 */
    private const val SYSTEM_PATH_PREFIX: String = "s"

    /** 程序化星系团的 id 前缀（`ProceduralUniverse.clusterIdOf` 的产物，不带星图路径）。 */
    private const val CLUSTER_ID_PREFIX: String = "cluster:"

    /**
     * 可跃迁的最大距离（光年）= 可观测宇宙共动半径，**由壳半径直接推出**（不是另写一个常数）。
     *
     * 壳半径 13930 Mpc ≈ 454 亿 ly。星表里最远的群只有约 300 Mpc，
     * 所以**不会**出现"看得见却跃迁不到"的目标 ——
     * 这也是 2026-11-13 把最高档从"团间 1.8 Gly"放宽到"可观测宇宙"的直接后果。
     */
    const val MAX_JUMP_LIGHT_YEARS: Double = StarMapView.SHELL_RADIUS_MPC * StarMapScale.LY_PER_MPC

    /**
     * 一个星系群 → 星系团区域目标。
     *
     * @param group 星表里的星系群
     * @return 目标；群正好在原点（距离为 0）时返回 `null` —— 距离 0 算不出跃迁时间
     */
    fun clusterTargetOf(group: GalaxyGroupRecord): WarpTarget? {
        val distanceLy = group.positionMpc.length() * StarMapScale.LY_PER_MPC
        if (distanceLy < 1.0) return null
        return WarpTarget(
            id = clusterIdOf(group.pgc),
            name = "星系群 PGC ${group.pgc}",
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = ChartDirection.stageDirection(group.positionMpc),
            distanceLightYears = distanceLy,
            // 星表 `Ngal`：稀疏散群几个到十几，Coma 这类富团上千。
            // 带上去是为了让停靠构图的光点数跟着真实密度走（此前恒为 0 ⇒ 富团也只画下限档）
            memberCount = group.memberCount,
        )
    }

    /**
     * 星系群 → 它的中心星系目标。
     *
     * @param group 星表里的星系群
     * @return 星系目标；群在原点时返回 `null`（与 [clusterTargetOf] 同一判据）
     */
    fun galaxyTargetOf(group: GalaxyGroupRecord): WarpTarget? {
        val distanceLy = group.positionMpc.length() * StarMapScale.LY_PER_MPC
        if (distanceLy < 1.0) return null
        val direction = ChartDirection.stageDirection(group.positionMpc)
        return WarpTarget(
            id = galaxyIdOf(group.pgc),
            // 星表只有群的位置：这个"中心星系"是生成物，没有成员表与观测数据。
            // 名字必须标成虚拟（见 `VirtualDesignation`），否则玩家会以为这是编目里的实体。
            // 坐标段用**目标自己的方向**：星图列表、星图沙盘、抵达后的窗外必须是同一段。
            name = VirtualDesignation.galaxy(direction, galaxyIdOf(group.pgc)),
            kind = WarpTargetKind.GALAXY,
            direction = direction,
            distanceLightYears = distanceLy,
            parentId = clusterIdOf(group.pgc),
        )
    }

    /**
     * 星系群里的一个行星系 → 行星系目标。
     *
     * ## 距离为什么取"群距离 × (1 + 光点相对偏移 / 群距离)"
     *
     * 光点相对群中心的偏移只有几十 kpc，而群到我们几十 Mpc ——
     * 直接用群距离会让"同一群里的两个行星系"在导航球上完全重合，
     * 用"方向 + 群距离"则方向已经区分开了，距离只差 0.1%。
     * 这里保留这个 0.1%：它让"跃迁到同一群的另一个行星系"的耗时略有区别，
     * 读起来不像"瞬移到了同一个点"。
     *
     * @param group 宿主星系群
     * @param star 星场里的光点（序号 = 行星系序号）
     */
    fun systemTargetOf(group: GalaxyGroupRecord, star: ChartGalaxyStar): WarpTarget? {
        val starWorld = group.positionMpc + star.offsetMpc
        val distanceLy = starWorld.length() * StarMapScale.LY_PER_MPC
        if (distanceLy < 1.0) return null
        val direction = ChartDirection.stageDirection(starWorld)
        return WarpTarget(
            id = systemIdOf(group.pgc, star.index),
            // 行星系同样是生成物（星表没有逐星系的行星数据）。
            name = VirtualDesignation.system(direction, systemIdOf(group.pgc, star.index)),
            kind = WarpTargetKind.PLANETARY_SYSTEM,
            direction = direction,
            distanceLightYears = distanceLy,
            parentId = galaxyIdOf(group.pgc),
        )
    }

    /**
     * 由星图锁定生成"点下去能锁的那个目标"。
     *
     * 锁的层级按 `reading` 决定：行星系档锁行星系，其余锁星系团区域。
     * **不在这里判断"锁得够不够近"** —— 那是 [StarMapLockReader] 的判断。
     *
     * @param catalog 星系群表
     * @param reading 当前瞄准圈的锁定
     * @param virtualBodies `false` = 关闭「开启虚拟天体」：只锁群这一级
     *   （成员星系 / 行星系没有真实数据，真实数据模式下它们不存在）
     * @return 目标；圈里没有对象、或群在原点时返回 `null`
     */
    fun targetOf(
        catalog: ChartCatalog,
        reading: StarMapLock,
        virtualBodies: Boolean = true,
    ): WarpTarget? {
        val pgc = reading.clusterPgc ?: return null
        val group = catalog.groupOf(pgc) ?: return null
        if (!virtualBodies) return clusterTargetOf(group)
        val ordinal = reading.planetarySystemOrdinal
            ?: return clusterTargetOf(group) ?: return null
        val star = ChartStarField.headStars(pgc, ordinal + 1).getOrNull(ordinal)
            ?: return clusterTargetOf(group) ?: return null
        return systemTargetOf(group, star)
    }

    /** 星系团区域的 id。 */
    fun clusterIdOf(pgc: Int): String = "$ID_PREFIX$pgc"

    /** 群中心星系的 id。 */
    fun galaxyIdOf(pgc: Int): String = "$ID_PREFIX$pgc/$CENTER_GALAXY_PATH"

    /** 行星系的 id。 */
    fun systemIdOf(pgc: Int, ordinal: Int): String =
        "$ID_PREFIX$pgc/$CENTER_GALAXY_PATH/$SYSTEM_PATH_PREFIX$ordinal"

    /**
     * 星图目标 id → 它所属的星系群 PGC（2026-11-16，按需补表用）。
     *
     * 认三种 id（与 [positionOf] 同一套格式）：`chart:group/<PGC>`、
     * `chart:group/<PGC>/g0`、`chart:group/<PGC>/g0/s<序号>`。
     *
     * 严格解析：前缀不对、PGC 不是纯数字、或数字后面不是 `/` 时返回 `null`。
     * 宽松解析会让 `chart:group/123abc` 这类脏 id 悄悄指到 123 号群上 ——
     * 那会补进一整群无关目标，且"锁定了一个查不到的目标"这个错误再也暴露不出来。
     *
     * @param id 目标 id
     * @return 群 PGC；不是星图目标时返回 `null`
     */
    fun pgcOf(id: String?): Int? {
        if (id == null || !id.startsWith(ID_PREFIX)) return null
        val rest = id.removePrefix(ID_PREFIX)
        val digits = rest.takeWhile { it.isDigit() }
        if (digits.isEmpty()) return null
        if (rest.length > digits.length && rest[digits.length] != '/') return null
        return digits.toIntOrNull()
    }

    /**
     * id → 星图位置（Mpc）。**"定位飞船"与沙盘上的飞船标记靠它**。
     *
     * 认三种 id：
     * - `chart:group/<PGC>`、`chart:group/<PGC>/g0` → 群中心
     * - `chart:group/<PGC>/g0/s<序号>` → 群中心 + 该光点偏移
     * - `galaxy:Milky Way`（母星系）→ 原点
     *
     * 其余 id（Abell 目标、星体目标）返回 `null`：它们在星图上没有位置，
     * 飞船标记应当**隐藏**而不是画在一个编出来的点上。
     *
     * @param id 目标 / 层级 id
     * @param catalog 星系群表
     */
    fun positionOf(id: String?, catalog: ChartCatalog): ChartVector? {
        if (id == null) return null
        if (id == com.spacetraveler.universe.HomeGalaxy.ID) return ChartVector.ZERO
        if (id.startsWith(SkyPositions.PREFIX)) return catalog.positions[id]?.world()
        if (!id.startsWith(ID_PREFIX)) return null
        val parts = id.removePrefix(ID_PREFIX).split('/')
        val pgc = parts.firstOrNull()?.toIntOrNull() ?: return null
        val group = catalog.groupOf(pgc) ?: return null
        val structure = structureOf(id) ?: return null
        val world = group.positionMpc + galaxyOffset(pgc, structure.galaxyIndex)
        val ordinal = structure.starIndex ?: return world
        val star = ChartStarField.headStars(pgc, ordinal + 1).getOrNull(ordinal) ?: return world
        return world + star.offsetMpc
    }

    /** g0 保持旧存档的群中心，沉浸式星图中其它成员共享确定性位置。 */
    internal fun galaxyOffset(pgc: Int, index: Int): ChartVector =
        if (index == 0) ChartVector.ZERO else ChartStarField.headStars(pgc, index + 1)[index].offsetMpc

    /**
     * id → 它指向的**那一级结构**（2026-11-27，星图联动用）。
     *
     * 与 [pgcOf] 是同一套解析规则，区别只在"要 PGC"还是"要层级 + 序号"：
     * - `chart:group/<PGC>` → 星系团区域
     * - `chart:group/<PGC>/g0` → 星系
     * - `chart:group/<PGC>/g0/s<n>` → 行星系
     *
     * 母星系（`galaxy:Milky Way`）等非星图 id 返回 `null`：它们在星图上没有
     * "可放大的结构"（银河系就是星表原点），由调用方按空链处理。
     *
     * @param id 目标 id（可能来自星图锁定、搜索、自动锁定）
     * @return 结构引用；不是星图目标时返回 `null`
     */
    fun structureOf(id: String?): StarMapStructureRef? {
        if (id == null || !id.startsWith(ID_PREFIX)) return null
        val parts = id.removePrefix(ID_PREFIX).split('/')
        val pgc = parts.firstOrNull()?.toIntOrNull() ?: return null
        val galaxy = if (parts.size < 2) 0 else {
            if (!parts[1].startsWith("g")) return null
            parts[1].drop(1).toIntOrNull()?.takeIf { it in 0 until MAX_MEMBER_GALAXIES } ?: return null
        }
        if (parts.size <= 2) {
            return if (parts.size == 2) {
                StarMapStructureRef(StarMapStructureRef.Kind.GALAXY, pgc, galaxyIndex = galaxy)
            } else {
                StarMapStructureRef(StarMapStructureRef.Kind.GALAXY_CLUSTER, pgc)
            }
        }
        val ordinal = parts[2].removePrefix(SYSTEM_PATH_PREFIX).toIntOrNull()
            ?: return StarMapStructureRef(StarMapStructureRef.Kind.GALAXY, pgc, galaxyIndex = galaxy)
        return StarMapStructureRef(StarMapStructureRef.Kind.PLANETARY_SYSTEM, pgc, ordinal, galaxy)
    }

    /**
     * id 是否指向「星系团」这一层。
     *
     * 跃迁逼近要按它分两条路：团摊成**一整团成员贴片**（整团放大、逐层生成更多小星系），
     * 星系才烘单颗模型（2026-12-11 负责人反馈：此前团被当成一颗星系在放大）。
     *
     * 两条 id 来源都要认：
     * - 程序化团的 id 以 `cluster:` 开头（`ProceduralUniverse.clusterIdOf` 的产物，
     *   星图上没有它的结构引用，只能按前缀判）；
     * - 星图 id（`chart:group/<PGC>`）走 [structureOf] 的真解析 —— 不在这里复刻那套规则，
     *   规则一旦漂开，演示里贴的是团、画出来的是星系。
     *
     * @param id 目标 id；`null` 返回 `false`
     * @return 是星系团返回 `true`
     */
    fun isClusterId(id: String?): Boolean {
        if (id == null) return false
        if (id.startsWith(CLUSTER_ID_PREFIX) || id.startsWith(SkyPositions.PREFIX + CLUSTER_ID_PREFIX)) return true
        return structureOf(id)?.kind == StarMapStructureRef.Kind.GALAXY_CLUSTER
    }

    /**
     * 飞船所在层级 → 星图位置（Mpc）：按**行星系 → 星系 → 星系团**依次尝试，取第一个能解析的。
     *
     * ## 为什么必须降级（负责人 2026-11-15 决定）
     * 开局 `location = WarpLocation(galaxyId = "galaxy:Milky Way", systemId = "Sol")`，
     * 而 `"Sol"` 不在星图里（[positionOf] 只认 `chart:group/…` 与 `galaxy:Milky Way`）。
     * 只看最深一级会得到 `null` ⇒ 飞船标记永远不画，哪怕"我在银河系"是能解析的真话。
     *
     * **不是**"解析不到就退到原点"：每一级都走 [positionOf] 的真解析，全解析不到才返回 `null`
     * （团外深空 / 星体目标），由调用方隐藏标记。
     *
     * @param location 飞行会话的所在层级（只读）
     * @param catalog 星系群表
     */
    fun positionOfLocation(
        location: com.spacetraveler.warp.WarpLocation,
        catalog: ChartCatalog,
    ): ChartVector? = sequenceOf(location.systemId, location.galaxyId, location.clusterId)
        .firstNotNullOfOrNull { positionOf(it, catalog) }
}
