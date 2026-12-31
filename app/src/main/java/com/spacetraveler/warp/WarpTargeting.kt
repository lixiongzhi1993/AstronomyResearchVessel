package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees

/**
 * 飞船**当前所处的宇宙层级**。
 *
 * ## 它为什么必须是显式状态
 *
 * 捕获优先级不是"看哪个目标更近"，而是"看飞船在哪一层"（方案 §6.2）：
 * 在星系里就先找恒星系，在团里就先找星系，在团外就只能找团。
 * 这个层级无法从"船到目标的距离"反推出来 —— 必须由**落点**写进来。
 *
 * 三层与三次跃迁正好对应：团外 → 团 → 星系 → 恒星系。
 * 所以跃迁不是一个动作，是**逐层深入**的过程。
 *
 * @param clusterId 当前所在星系团的 id；`null` = 不在任何星系团影响域内
 * @param galaxyId 当前所在星系的 id；`null` = 不在任何星系内（团内的虚空）
 * @param systemId 当前所在恒星系的 id；`null` = 不在任何恒星系旁（星系内飞行中）
 */
data class WarpLocation(
    val clusterId: String? = null,
    val galaxyId: String? = null,
    val systemId: String? = null,
) {
    /** 是否在某个恒星系旁（到站了，同一颗恒星不该再当跃迁目标）。 */
    val isAtSystem: Boolean get() = systemId != null

    /** 是否在某个星系内部（决定了能否捕获恒星系）。 */
    val isInsideGalaxy: Boolean get() = galaxyId != null

    /** 是否在某个星系团内部（决定了能否捕获星系）。 */
    val isInsideCluster: Boolean get() = clusterId != null

    /**
     * 三级都为空 = **团外深空**（真·星际空间）。
     *
     * 这一档星图解析不出坐标（`StarMapTargets.positionOfLocation` 返回 `null`），
     * 所以存档 / 返航目标要靠"越界锚点 + 位移"补一份位置（BUG-0198）。
     * 不要用 `galaxyId == null` 判：团内虚空的 `galaxyId` 也是 `null`，但它有 `clusterId`、
     * 星图能解析 —— 两档混同会让团内虚空也被写成团外坐标。
     */
    val isIntergalacticVoid: Boolean
        get() = !isAtSystem && !isInsideGalaxy && !isInsideCluster

    /** 一行说明：`恒星系旁` / `星系内` / `团内虚空` / `团外深空`。 */
    fun describe(): String =
        when {
            isAtSystem -> "恒星系旁"
            isInsideGalaxy -> "星系内"
            isInsideCluster -> "团内虚空"
            else -> "团外深空"
        }
}

/**
 * 一次捕获的结果。
 *
 * @param target 命中的目标
 * @param angularDistanceDegrees 目标偏离船头的角距（度）
 * @param viaFallback 是否来自**兜底检索**（不在窄瞄准锥内，而是"当前层级里最近的可捕获目标"）。
 *   为 true 时界面要提示"目标在 XX° 方向"，否则玩家会以为锁错了东西
 */
data class WarpAim(
    val target: WarpTarget,
    val angularDistanceDegrees: Float,
    val viaFallback: Boolean = false,
) {
    /** 是否在 60° 确认锥内（在锥内才允许自动转向对准）。 */
    val withinConfirmCone: Boolean
        get() = angularDistanceDegrees <= WarpTargeting.CONFIRM_CONE_HALF_ANGLE_DEGREES
}

/**
 * 跃迁目标检索：**8° 瞄准锥 + 60° 兜底锥 + 60° 确认锥 + 层级优先级**。
 *
 * ## 判据用角距而不是线距
 *
 * 玩家能看见的是方向，不是距离。用线距会出现"锁定了背后 1 kly 的星系，
 * 而不是正前方 50 kly 的星系"这种反直觉结果（方案 §6.2）。
 * 所以排序是：**层级优先级 → 角距 → 线距**，线距只在角距相同时用来打破平局。
 * 兜底检索例外（玩家没有在瞄），排序改为：**层级优先级 → 线距 → 角距**。
 *
 * ## 为什么不缓存"当前目标"
 *
 * 目标锁定是**驾驶会话**的状态（谁锁定、什么时候清），不是检索器的。
 * 检索器保持无状态，就能被单测用任意朝向直接驱动，
 * 也不会出现"两个模块都认为自己持有目标"的双写问题（`modular-decoupling.mdc`）。
 *
 * ## 复杂度
 *
 * 每个目标一次点积。全量约 9 千个目标时，单次检索约 0.1 ms ——
 * 但**不要在每帧都做**：会话只在"没有目标"时才检索，锁定后不再扫描。
 *
 * @param targets 所有可跃迁目标（平铺，见 `ProceduralUniverse.expand`）
 */
class WarpTargeting(val targets: List<WarpTarget>) {
    // 与 byId 一样，缓存只属于这一份不可变星表。视点投影或星表变化会创建新的 WarpTargeting。
    private data class LastAim(val axis: Vec3, val location: WarpLocation, val cone: Float, val aim: WarpAim?)
    @Volatile private var lastAim: LastAim? = null


    /** `id → 目标`：落点后要顺着 `parentId` 找回上级。 */
    private val byId: Map<String, WarpTarget> by lazy { targets.associateBy { it.id } }

    /**
     * `parentId → 子目标`（保持目标表原来的顺序）。
     *
     * 为什么要放在这里而不是让调用方自己过滤：**"这个结构下面有什么"只有一个答案**，
     * 而它必须与目标表一致。星图（`ChartUniverse`）下每个星系群只有一个星系 `g0`，
     * 程序化宇宙（`ProceduralUniverse`）下每个团有 6 个，两套 id 规则完全不同 ——
     * 如果调用方（虚空档的天图、未来的远景层）各自去问 `ProceduralUniverse`，
     * 就会出现"窗外看到 6 个成员、星图上只有 1 个点、目标表里 6 个都查不到"。
     *
     * `lazy` 只在第一次问的时候建一次表（8 千条目标约 1 ms），不进入每帧路径。
     */
    private val childrenByParent: Map<String, List<WarpTarget>> by lazy {
        targets.filter { it.parentId != null }.groupBy { it.parentId!! }
    }

    /**
     * 取某个结构**下一级**的目标（目标表口径）。
     *
     * @param parentId 上级目标 id（团 / 星系）
     * @return 子目标；没有子目标（行星系、星体、或这个 id 不在表里）时为空列表
     */
    fun childrenOf(parentId: String): List<WarpTarget> = childrenByParent[parentId].orEmpty()

    /** 只投影本位置有资格进入候选锥的结构，原表的上下级和绝对几何保持不变。 */
    internal fun seenFrom(location: WarpLocation, leg: (WarpTarget) -> WarpTarget): WarpTargeting =
        WarpTargeting(targets.mapNotNull { target -> priorityOf(target, location)?.let { leg(target) } })

    /** 目标总数（日志用）。 */
    val size: Int get() = targets.size

    /**
     * 在**单一瞄准锥**里找目标，**不做兜底**（望远镜十字准星用）。
     *
     * ## 为什么不能直接复用 [acquire]
     *
     * [acquire] 的第二级是 60° 兜底锥（给"手推杆瞄不准"的玩家），而望远镜的准星
     * 是像面中心那一个十字：3° 档下准星锥只有 ±1.5°，若还退到 60°，
     * 玩家就会"对着织女星按锁定，结果锁到了 59° 外的天鹅座 X-1" ——
     * 这与 §5.8"取角距最小的可锁定结构"直接矛盾。
     * 所以望远镜要的是**只有一级**的检索：锥内没有就是没有。
     *
     * @param heading 准星方向（天球坐标）
     * @param location 飞船所在层级（决定层级优先级）
     * @param maxAngleDegrees 锥半角（度）
     * @return 命中的目标；锥内没有合格目标时 `null`
     */
    fun acquireWithin(heading: Vec3, location: WarpLocation, maxAngleDegrees: Float): WarpAim? {
        if (targets.isEmpty()) return null
        val unit = heading.normalized()
        if (unit.lengthSquared() < 0.5f) return null
        return select(unit, location, maxAngleDegrees, nearestFirst = false, viaFallback = false)
    }

    /**
     * 把一批目标**并进**这张表，返回新表（2026-11-16，按需补表）。
     *
     * ## 为什么需要
     *
     * 星图有 3.8 万个星系群，目标表只展开抽样出来的 800 个（[com.spacetraveler.starmap.ChartUniverse.CLUSTER_BUDGET]）。
     * 玩家在星图上锁一个抽样外的群时，目标表里**只有它自己**（锁的是星图给出的对象），
     * `childrenOf` 查不到成员，下潜就断了。补表的时机只能是"锁定那一刻" ——
     * 那时才知道要哪一群，一次只加 10 条。
     *
     * ## 为什么返回新实例而不是就地改
     *
     * `byId` / `childrenByParent` 都是 `lazy` 建的不可变索引，就地改 `targets` 会让
     * 两张索引与列表不一致（查得到 id、查不到子结构）。重建一次约 1 ms，
     * 而这条路径一次跃迁只走一次（锁定时），不在每帧路径上。
     *
     * @param extra 要并入的目标（可以含已在表里的 id）
     * @return 合并后的新表；没有新增时返回 `this`（调用方可以据此跳过换表）
     */
    fun mergedWith(extra: Collection<WarpTarget>): WarpTargeting {
        if (extra.isEmpty()) return this
        val known = byId
        val added = extra.filter { it.id !in known }
        if (added.isEmpty()) return this
        return WarpTargeting(targets + added)
    }

    /**
     * 按 id 查一个目标；查不到返回 `null`。
     *
     * 用途：`WarpLocation` 里只存了 id，驾驶台要把"所在层级"显示成名字
     * （`navigation/LocationChain`），需要顺着 id 反查。
     * 查不到是正常情况（目标表可能来自另一份星表 / 调试注入），调用方要按"那一级显示 `-`"处理。
     *
     * @param id 目标 id
     */
    fun targetById(id: String): WarpTarget? = byId[id]

    /**
     * 在瞄准锥里找最该锁定的目标；锥内没有时退到**兜底检索**。
     *
     * ## 两级检索（负责人 2026-11-01 明确要求）
     *
     * | 级 | 锥半角 | 排序 | 为什么需要 |
     * | --- | --- | --- | --- |
     * | ① 瞄准锥 | [ACQUIRE_CONE_HALF_ANGLE_DEGREES]（8°） | 层级 → 角距 → 线距 | 正常的"指着谁锁谁" |
     * | ② 兜底 | [FALLBACK_CONE_HALF_ANGLE_DEGREES]（60°） | 层级 → **线距** → 角距 | 实测：手推杆瞄 2° 成功率极低，玩家以为"自动捕获坏了" |
     *
     * 兜底**不再往外扩**：60° 就是设计文档里的确认锥（"前方 120° 视角空域"），
     * 锥外的东西玩家根本看不见，锁一个在背后的目标会让 HUD 出现
     * "目标在后方 132°" 这种无法理解的提示。
     *
     * @param heading 船头方向（世界 / Stage 坐标，不必单位化）
     * @param location 飞船当前所处层级（决定优先级，见 [WarpLocation]）
     * @param maxAngleDegrees 瞄准锥半角（度），默认 [ACQUIRE_CONE_HALF_ANGLE_DEGREES]
     * @return 命中的目标；连兜底锥里都没有合格目标时返回 `null`
     */
    fun acquire(
        heading: Vec3,
        location: WarpLocation,
        maxAngleDegrees: Float = ACQUIRE_CONE_HALF_ANGLE_DEGREES,
    ): WarpAim? {
        if (targets.isEmpty()) return null
        val unit = heading.normalized()
        if (unit.lengthSquared() < 0.5f) return null

        // ① 瞄准锥：层级优先，同层级里按"越正对越优先"
        lastAim?.let { if (it.axis == unit && it.location == location && it.cone == maxAngleDegrees) return it.aim }
        val aim = select(unit, location, maxAngleDegrees, nearestFirst = false, viaFallback = false)
            ?: select(unit, location, FALLBACK_CONE_HALF_ANGLE_DEGREES, nearestFirst = true, viaFallback = true)
        lastAim = LastAim(unit, location, maxAngleDegrees, aim)
        return aim
    }

    /**
     * 只在这一类结构里取最近的目标（**越过目标后重锁更大一级**用）。
     *
     * ## 与 [acquire] 的区别
     *
     * [acquire] 由**层级**决定该锁什么（在星系内就先锁行星系）；本函数由**调用方指定类别**，
     * 因为"我要升到星系跃迁"这个意图只能从档位读出来，`WarpLocation` 里没有它。
     *
     * 仍然走同一套优先级：类别之外的候选一律不参与比较，
     * 所以不会出现"想锁星系却锁了个行星系"。层级不足时（例如不在任何团里却想锁星系）
     * `priorityOf` 返回 `null`，结果也是 `null` —— 不跨级这条硬条件不变。
     *
     * ## 默认锥半角为什么是 8° 而不是 60°（2026-11-18 改）
     *
     * 这个函数唯一的调用方是「无目标跃迁时自动补锁下一个目标」
     * （`FlightSession.adoptTargetWhileTargetless`）。原先用 60° 兜底锥，实测后果是
     * **玩家只是推满杆想离开地表，15 s 后系统就自己锁了船头 40° 外一个 3 亿 ly 的星系团
     * 并开始充能** —— 玩家从没看过那个方向。60° 兜底锥仍然保留在 [acquire] 里，
     * 那是给"手动锁定按钮"用的：玩家按下按钮时界面会显示"目标在 XX° 方向"。
     *
     * @param heading 船头方向（世界 / Stage 坐标，不必单位化）
     * @param location 飞船当前所处层级
     * @param kind 只考虑这一级结构
     * @param maxAngleDegrees 锥半角（度）
     * @return 命中的目标；这一类里没有合格目标时返回 `null`
     */
    fun acquireKind(
        heading: Vec3,
        location: WarpLocation,
        kind: WarpTargetKind,
        maxAngleDegrees: Float = ACQUIRE_CONE_HALF_ANGLE_DEGREES,
    ): WarpAim? {
        if (targets.isEmpty()) return null
        val unit = heading.normalized()
        if (unit.lengthSquared() < 0.5f) return null
        return select(
            headingUnit = unit,
            location = location,
            maxAngleDegrees = maxAngleDegrees,
            nearestFirst = false,
            viaFallback = false,
            kindFilter = kind,
        )
    }

    /**
     * 在一个锥里挑最优目标。
     *
     * @param headingUnit 船头单位方向
     * @param location 飞船所在层级
     * @param maxAngleDegrees 锥半角（度）
     * @param nearestFirst 同优先级时先比线距（兜底用）还是先比角距（瞄准用）
     * @param viaFallback 结果是否标记为兜底捕获
     * @param kindFilter 只考虑这一级结构（`null` = 不限，按层级优先级判）
     */
    private fun select(
        headingUnit: Vec3,
        location: WarpLocation,
        maxAngleDegrees: Float,
        nearestFirst: Boolean,
        viaFallback: Boolean,
        kindFilter: WarpTargetKind? = null,
    ): WarpAim? {
        var bestPriority = Int.MAX_VALUE
        var bestAngle = Float.MAX_VALUE
        var bestDistance = Double.MAX_VALUE
        var best: WarpTarget? = null
        // 保留 angularDistanceDegrees 的归一化顺序和 Float 舍入。余弦只用于粗筛，
        // 边界附近仍用原角度判定，最近优先和同角时的距离裁决也保持不变。
        val axis = headingUnit.normalized()
        val cutoff = if (maxAngleDegrees in 0f..180f) {
            kotlin.math.cos(Math.toRadians(maxAngleDegrees.toDouble())).toFloat() - 1e-6f
        } else -1f

        targets.forEach { target ->
            if (kindFilter != null && target.kind != kindFilter) return@forEach
            val priority = priorityOf(target, location) ?: return@forEach
            if (priority > bestPriority) return@forEach
            val dot = Vec3.dot(axis, target.direction.normalized()).coerceIn(-1f, 1f)
            if (dot < cutoff) return@forEach
            val angle = Math.toDegrees(kotlin.math.acos(dot).toDouble()).toFloat()
            if (angle > maxAngleDegrees) return@forEach
            val better =
                when {
                    priority != bestPriority -> priority < bestPriority
                    // 兜底时不看"正对程度"：玩家没有在瞄，最近的才是最有用的
                    nearestFirst && target.distanceLightYears != bestDistance ->
                        target.distanceLightYears < bestDistance
                    angle != bestAngle -> angle < bestAngle
                    else -> target.distanceLightYears < bestDistance
                }
            if (better) {
                bestPriority = priority
                bestAngle = angle
                bestDistance = target.distanceLightYears
                best = target
            }
        }
        return best?.let {
            WarpAim(target = it, angularDistanceDegrees = bestAngle, viaFallback = viaFallback)
        }
    }

    /**
     * 目标是否在 60° 确认锥内（需求原文"前方 120 度视角空域"）。
     *
     * @param heading 船头方向
     * @param target 已锁定的目标
     */
    fun isWithinConfirmCone(heading: Vec3, target: WarpTarget): Boolean =
        angularDistanceDegrees(heading, target.direction) <= CONFIRM_CONE_HALF_ANGLE_DEGREES

    /** 目标偏离船头的角距（度），HUD 显示"目标在后方 XX°"用。 */
    fun angleTo(heading: Vec3, target: WarpTarget): Float =
        angularDistanceDegrees(heading, target.direction)

    /**
     * 抵达 [target] 之后飞船处于哪一层。
     *
     * - 抵达星系团 → 在团内（可捕获它的成员星系）
     * - 抵达星系 → 在星系内（可捕获它的恒星系），同时继承所在团
     * - 抵达恒星系 → 仍在它所属的星系内，并记住**就在这个恒星系旁**
     *
     * `systemId` 是必须记的：不记的话，到站后同一颗恒星仍是合格目标，
     * 顶着油门就会以约 7 s 的周期反复"抵达同一颗星"（实测日志里就是这样刷屏的），
     * 每次还会重新生成一整层天体。
     *
     * 上级用 `parentId` 在目标表里查，**不假设调用方知道链条**。
     *
     * @param target 刚抵达的目标
     */
    fun locationAfterArrival(target: WarpTarget): WarpLocation =
        when (target.kind) {
            WarpTargetKind.GALAXY_CLUSTER -> WarpLocation(clusterId = target.id)
            WarpTargetKind.GALAXY -> WarpLocation(clusterId = target.parentId, galaxyId = target.id)
            WarpTargetKind.PLANETARY_SYSTEM -> {
                val galaxy = target.parentId?.let { byId[it] }
                WarpLocation(
                    clusterId = galaxy?.parentId,
                    // 上级星系不在表里时仍用 `parentId` 保住"在某星系内"这一层：
                    // 具名致密天体（`CompactRemnantCatalog`，parentId = 母星系）与返航的
                    // `Sol` 都属于这种情形。写成 `galaxy?.id` 会让飞船到站后层级变成
                    // "团外深空" —— 回程目标与同星系目标全部锁不到（`priorityOf` 要求
                    // `isInsideGalaxy`），是导航上的死路。
                    galaxyId = galaxy?.id ?: target.parentId,
                    systemId = target.id,
                )
            }
            // 星体不改变所在层级（"我在哪个行星系"由恒星系那一层决定），
            // 而且它本来就不参与跃迁（`WarpTargetKind.isCelestialBody`）。
            // 万一有人绕过跃迁档的守卫走到这里，就按"仍然停在它所属的行星系里"处理 ——
            // 这比返回一个空层级（会被读成"团外深空"、把飞船瞬移出去）安全得多。
            WarpTargetKind.STAR,
            WarpTargetKind.BLACK_HOLE,
            WarpTargetKind.NEUTRON_STAR,
            WarpTargetKind.WHITE_DWARF,
            WarpTargetKind.PLANET,
            WarpTargetKind.DWARF_PLANET,
            WarpTargetKind.MOON,
            ->
                target.parentId
                    ?.let { byId[it] }
                    ?.takeIf { it.kind == WarpTargetKind.PLANETARY_SYSTEM }
                    ?.let { locationAfterArrival(it) }
                    ?: WarpLocation()
        }

    /**
     * 目标在当前层级下的捕获优先级；`null` = 该目标在这一层不该被自动捕获。
     *
     * ## 规则（严格按层级，不跨级）
     *
     * | 飞船在哪 | 最优先 | 其次 | 最后 |
     * | --- | --- | --- | --- |
     * | 某星系内 | 同星系的恒星系 | 同团内的星系 | 任意星系团 |
     * | 团内虚空 | 同团的星系 | 任意星系团 | — |
     * | 团外深空 | 任意星系团 | — | — |
     *
     * "不在本层"的目标一律不参与比较（返回 `null`），而不是给一个很差的优先级：
     * 那样在锥内没有合格目标时，会锁到一个明显不该锁的东西上。
     *
     * @param target 候选目标
     * @param location 飞船所在层级
     */
    private fun priorityOf(target: WarpTarget, location: WarpLocation): Int? {
        // 已经身在其中，不能再当目标（距离会退化成 0，倒计时没法算）；
        // 恒星系这条尤其重要：到站后不排除它，玩家顶住油门就会每 7 s 反复"抵达同一颗星"
        if (target.id == location.clusterId || target.id == location.galaxyId || target.id == location.systemId) {
            return null
        }

        return when (target.kind) {
            WarpTargetKind.PLANETARY_SYSTEM ->
                if (location.isInsideGalaxy && target.parentId == location.galaxyId) 0 else null
            WarpTargetKind.GALAXY ->
                when {
                    // 返航（缺口 #8）：母星系在任何星系 / 团里都要能在瞄准锥里锁到。
                    // 它不在星表目标表里（原点，距离恒为 0），由组合根按飞船全局位置动态登记；
                    // 已经在母星系里时上面第一条守卫已把它排除（id == location.galaxyId）。
                    target.id == com.spacetraveler.universe.HomeGalaxy.ID -> 0
                    location.isInsideGalaxy && target.parentId == location.clusterId -> 1
                    !location.isInsideGalaxy && location.isInsideCluster && target.parentId == location.clusterId -> 0
                    else -> null
                }
            WarpTargetKind.GALAXY_CLUSTER ->
                when {
                    !location.isInsideCluster -> 0
                    location.isInsideGalaxy -> 2
                    else -> 1
                }
            // 星体不走这里：它们不在目标表里，由 `SystemBodyTargeting` 单独检索
            // （见 `SystemBodyTargets.kt` 与 `FlightSession.acquireTargetIfNeeded`）。
            // 万一被塞进目标表，也绝不能参与结构目标的比较 —— 距离只有 AU 量级，
            // 参与比较会永远胜出。
            WarpTargetKind.STAR,
            WarpTargetKind.BLACK_HOLE,
            WarpTargetKind.NEUTRON_STAR,
            WarpTargetKind.WHITE_DWARF,
            WarpTargetKind.PLANET,
            WarpTargetKind.DWARF_PLANET,
            WarpTargetKind.MOON,
            -> null
        }
    }

    companion object {

        /**
         * 瞄准锥半角（度）。
         *
         * ## 为什么从 2° 放宽到 8°
         *
         * 2° 是需求原文"前方视线 2 度左右"，但**手推滑块瞄 2° 在实际操作里做不到**：
         * 2026-11-01 实测缺陷是「跃迁状态在未设置目标状态下没有自动捕获目标」——
         * 玩家以为自己对着某个星系，实际偏了 3°–6°，于是永远锁不上，
         * 界面一直停在"未锁定目标"，看起来像自动捕获功能不存在。
         *
         * 8° 取负责人给出的 5°–10° 区间中值：足以吸收手抖与头部微动，
         * 又不至于"随便一推就把前面一大片都锁上"（窗外十几度视野里通常只有 1–2 个目标）。
         * 真正的"锁错"由兜底锥（[FALLBACK_CONE_HALF_ANGLE_DEGREES]）+ HUD 的方向提示兜住。
         */
        const val ACQUIRE_CONE_HALF_ANGLE_DEGREES = 8f

        /**
         * 兜底检索锥半角（度）。
         *
         * 瞄准锥里找不到目标时，在**这个锥内**取"当前层级里最近的可捕获目标"。
         * 取值与确认锥相同（60°）：锥外的东西玩家看不见，锁一个背后的目标只会得到
         * "目标在后方 132°"这种无法理解的提示。
         */
        const val FALLBACK_CONE_HALF_ANGLE_DEGREES = 60f

        /**
         * 确认锥半角（度）：需求原文"前方 120 度视角空域"的一半。
         *
         * 已锁定目标在这个锥外时**不自动转向**（转 180° 会晕），
         * 只提示"目标在后方 XX°"，要玩家自己转过去（方案 §6.3）。
         */
        const val CONFIRM_CONE_HALF_ANGLE_DEGREES = 60f
    }
}
