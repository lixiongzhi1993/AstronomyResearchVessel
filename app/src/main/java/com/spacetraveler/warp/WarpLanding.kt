package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SplitMix64
import com.spacetraveler.universe.VirtualDesignation
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.centerDesignationOf
import com.spacetraveler.universe.fnv1a64
import kotlin.math.abs

/**
 * 退出跃迁时的**落点**：落在哪个行星系、离那颗中心天体多远、属于哪一层。
 *
 * ## 为什么"落点"要独立成一层
 *
 * 原来的落点等于"锁定目标"：锁星系团就落在团中心，锁星系就落在星系核。
 * 负责人 2026-11-01 澄清了这套物理图像不成立：
 *
 * > 速度太快不可能在靠近超大型天文结构中心位置再跳出跃迁，需要提前减速、逐级跳出，
 * > 最终被边缘行星系的引力捕获。就像高速物体扎进巨大的引力海绵，逐级降档减速后
 * > 停在近边缘地带。
 *
 * 所以**抵达**某一层时，飞船落在**某个行星系的中心天体旁**，而"哪个行星系"由
 * "跃迁路径与结构边缘的交汇点"近似决定（见 [WarpLanding.edgeMemberOf]）。
 * 星系 / 星系团不再是落点，只是一个"在哪片引力海绵里"的决定因素。
 *
 * ## 但只有"抵达"才会被捕获（负责人 2026-11-01 补充）
 *
 * > 速度太快，不可能在靠近超大型结构中心的位置跳出跃迁；需要提前减速、逐级跳出。
 * > **未到达导航目标**（半路降档 / 拉杆取消）时，当前跃迁速度不足以抵达下一个
 * > 行星系，飞船就停在**虚空**里；星系跃迁同理（星系与星系之间是大片虚空）。
 *
 * 于是退出跃迁分成两种，**不能混为一谈**：
 *
 * | 退出时机 | 结果 | 入口 |
 * | --- | --- | --- |
 * | **抵达**导航目标 | 被捕获：落点行星系中心天体旁 `0.05–0.3 AU`，停靠（零速、船头朝它） | [siteForArrival] |
 * | **没到目标**（半路取消） | 停在虚空：只把层级截到"当前档位能跨到的那一级" | [voidLocationFor] |
 *
 * 这条分界是整个落点规则的骨架：把"半路取消"也算成捕获，等于让飞船在
 * 星际 / 星系际虚空里凭空瞬移到一个行星系旁边。
 *
 * ## 单位
 *
 * - [distanceFromCenterAu]：到中心天体的距离（**天文单位**）。真实值是 0.05–0.3 AU，
 *   在恒星旁就是"太阳张角 2° 左右"的近距离，远小于行星系尺度。
 * - 方向用 [centerDirection]（天球单位方向，Stage 坐标系），与 `WarpTarget.direction`
 *   同一套 —— 落点后船头就朝它。
 *
 * @param system 落到的行星系（[WarpTargetKind.PLANETARY_SYSTEM]）
 * @param centerDirection 中心天体的天球方向（= `system.direction` 归一化；落点后船头朝它）
 * @param distanceFromCenterAu 到中心天体的距离（AU），见 [WarpLanding.landingDistanceAu]
 * @param location 落点之后飞船所处的层级（供 [WarpLocation] 的四级链条使用）
 * @param capturedBy 由哪一层结构捕获（星系 / 星系团）；直接跃迁到行星系时为 `null`
 */
data class LandingSite(
    val system: WarpTarget,
    val centerDirection: Vec3,
    val distanceFromCenterAu: Double,
    val location: WarpLocation,
    val capturedBy: WarpTarget? = null,
) {
    /**
     * 中心天体的名字，HUD 的"停靠在 XX 旁"用它。
     *
     * 生成的行星系（`system.name` 是虚拟命名）必须显示为虚拟恒星名，
     * 否则 HUD 会写出一串内部 id（`chart:group/12345/g0/s0 A`）——
     * 那是键，不是天体的名字。真实系统（太阳系）仍显示"太阳"。
     */
    val centerName: String
        get() = if (VirtualDesignation.isVirtual(system.name)) {
            // 坐标段用落点方向（= `system.direction` 归一化）：与星图目标、
            // 窗外天体列表同源，否则 HUD 的名字与窗外那颗星的名字会差一段坐标。
            VirtualDesignation.star(centerDirection, system.id)
        } else {
            centerDesignationOf(system.id)
        }
}

/**
 * 落点解算：**跃迁路径与超大型结构边缘的交汇点附近**的那个行星系。
 *
 * ## 为什么只按角度算，不按三维位置算
 *
 * 目标表里只有"天球方向 + 标量距离"（见 [WarpTarget]），没有三维坐标 ——
 * 宇宙尺度上坐标会溢出 `Float`（ADR-0003 §4）。所以"路径与球面边界的交点"
 * 在这里退化成一条**角度判据**：
 *
 * 1. 成员（星系 / 行星系）相对结构中心有一个角半径（`CLUSTER_MEMBER_ANGULAR_RADIUS_DEG`
 *    / `GALAXY_MEMBER_ANGULAR_RADIUS_DEG`），这就是"结构的边缘"；
 * 2. 飞船沿船头方向进入结构，最先扫到的是**外圈里与航向夹角最小**的那个成员；
 * 3. 于是落点 = 那个成员所在的行星系（团 → 先到边缘星系，再按同一条规则取它的边缘行星系）。
 *
 * 第 2 条就是"路径与边缘交汇"的可计算形式：航向正对结构中心时，外圈成员与航向的
 * 夹角由它的方位决定，取最小者即为"正前方那道边缘上的一员"。这是**近似**，
 * 不是轨道积分 —— 但它满足负责人的两条硬要求：**一定在边缘**、**一定贴天体**。
 *
 * ## 为什么"团外真虚空"没有落点
 *
 * 抵达团时飞船被**团边缘星系的行星系**捕获（不是团中心，见 [siteForArrival]）。
 * 目标表里没有成员（星表缺失 / 只有团锚点）时无从取"边缘那一个"，
 * 那时返回 `null`，调用方原地退出 —— 硬造一个落点等于把飞船瞬移到不存在的地方。
 */
object WarpLanding {

    /** 落点距离下限（AU）。0.05 AU ≈ 7.5×10⁶ km，远在恒星与吸积盘之外。 */
    const val MIN_DISTANCE_AU = 0.05

    /** 落点距离上限（AU）。0.3 AU 仍在"恒星张角明显变大"的范围内。 */
    const val MAX_DISTANCE_AU = 0.30

    /**
     * "外圈"的起点：成员角距 ≥ 最外侧角距的这个比例。
     *
     * 0.70 = 取最外 30% 的那一圈成员。取太小的比例会把内侧成员也算进来，
     * "边缘捕获"就退化成"随便挑一个"；取 1.0 又只剩一个成员，航向几乎必然偏它。
     */
    const val EDGE_RING_START_SHARE = 0.70

    /**
     * **抵达**某个结构目标（行星系 / 星系 / 星系团）时的落点：某个行星系的中心天体旁。
     *
     * 只在"抵达"时调用。半路退出不走这里 —— 那时飞船停在虚空里，见 [voidLocationFor]。
     *
     * @param target 锁定的目标（星系团 / 星系 / 行星系）
     * @param heading 船头方向（天球坐标，不必归一）
     * @param targets 全量目标表（用来找成员与上级）
     * @return 落点；目标不是行星系且找不到成员时返回 `null`（那时原地退出，不移动）
     */
    fun siteForArrival(target: WarpTarget, heading: Vec3, targets: List<WarpTarget>): LandingSite? =
        when (target.kind) {
            // 直接跃迁到行星系：它本来就是落点，距离取 0.05–0.3 AU
            WarpTargetKind.PLANETARY_SYSTEM -> siteIn(target, targets)
            // 星系捕获：落在它边缘的那个行星系
            WarpTargetKind.GALAXY ->
                edgeSystemOf(target, heading, targets)?.let { siteIn(it, targets, capturedBy = target) }
            // 团捕获：先取团边缘的星系，再取那个星系边缘的行星系
            WarpTargetKind.GALAXY_CLUSTER ->
                edgeGalaxyOf(target, heading, targets)
                    ?.let { edgeSystemOf(it, heading, targets) }
                    ?.let { siteIn(it, targets, capturedBy = target) }
            // 星体不参与跃迁（`WarpTargetKind.isCelestialBody`），万一传进来按"没有落点"处理
            WarpTargetKind.STAR,
            WarpTargetKind.BLACK_HOLE,
            WarpTargetKind.NEUTRON_STAR,
            WarpTargetKind.WHITE_DWARF,
            WarpTargetKind.PLANET,
            WarpTargetKind.DWARF_PLANET,
            WarpTargetKind.MOON,
            -> null
        }

    /**
     * **没到目标就退出**（半路降档 / 拉杆取消）时，飞船所在的**虚空层级**。
     *
     * ## 规则：退出时的跃迁档决定"层级被截到哪一级"
     *
     * 负责人的物理图像是：当前速度只够跨到某一级，跨不过下一级的虚空。
     * 所以"我在哪一片虚空"由**正在跨越的层级**决定，与船头朝向无关：
     *
     * | 正在跨越 | 退出后在虚空里？ | 返回的层级 |
     * | --- | --- | --- |
     * | 行星系之间（行星系跃迁） | 在出发时那个**星系**内，但不在任何行星系旁 | `团 / 星系` |
     * | 星系之间（星系跃迁） | 在出发时那个**星系团**内 | `团` |
     * | 星系团之间（团跃迁） | 两头都不在，真正的星系际深空 | 空 |
     *
     * ## 为什么保留**出发时**的上级，而不是目标那边的
     *
     * 剩余时间 > 0 才有"中途退出"（剩余归零就是抵达），也就是说飞船还没走到目标那一侧，
     * 它仍在出发结构的引力域里。真正越界的情况只有团跃迁（跨越结构之间），
     * 所以那一档返回空层级。
     *
     * 这是**近似**：真正的边界是结构的影响域球面，宇宙尺度上没有三维坐标可判
     * （ADR-0003 §4），所以只用"档位 = 能跨到哪一级"这一条可判定的规则。
     *
     * @param origin 出发（退出前）所在层级
     * @param crossing 正在跨越的层级；用 [WarpTargetKind] 表达"行星系 / 星系 / 星系团"三级
     * @return 虚空退出后的层级（**一定没有** `systemId`：虚空里不在任何行星系旁）
     */
    fun voidLocationFor(origin: WarpLocation, crossing: WarpTargetKind): WarpLocation =
        when (crossing) {
            WarpTargetKind.PLANETARY_SYSTEM -> WarpLocation(clusterId = origin.clusterId, galaxyId = origin.galaxyId)
            WarpTargetKind.GALAXY -> WarpLocation(clusterId = origin.clusterId)
            WarpTargetKind.GALAXY_CLUSTER -> WarpLocation()
            // 星体不是"跨越层级"（它们不参与跃迁）；真走到这里说明层级未知，保持原样最安全
            WarpTargetKind.STAR,
            WarpTargetKind.BLACK_HOLE,
            WarpTargetKind.NEUTRON_STAR,
            WarpTargetKind.WHITE_DWARF,
            WarpTargetKind.PLANET,
            WarpTargetKind.DWARF_PLANET,
            WarpTargetKind.MOON,
            -> origin
        }

    /**
     * 落点到中心天体的距离（AU），**由系统 id 决定，0.05–0.3 AU**。
     *
     * 确定性来自 `fnv1a64("<系统 id>/landing")`：同一个系统永远是同一个落点距离，
     * 存档 / 回访 / 第二次跃迁到同处都是一致的。不用 `Random` 的理由与
     * `PlanetarySystemGenerator` 相同（见 `algorithm-provenance.mdc`）。
     *
     * @param systemId 行星系 id
     * @return 距离（AU），落在 `[MIN_DISTANCE_AU, MAX_DISTANCE_AU)`
     */
    fun landingDistanceAu(systemId: String): Double {
        val random = SplitMix64(fnv1a64("$systemId/landing"))
        return MIN_DISTANCE_AU + (MAX_DISTANCE_AU - MIN_DISTANCE_AU) * random.nextDouble()
    }

    /**
     * 结构**边缘**里最该落/最该下潜的那一个成员。
     *
     * 三步：
     * ① 取所有成员，按"相对结构中心的角距"排序，只留最外的那一圈
     *  （≥ [EDGE_RING_START_SHARE] × 最大角距）—— "一定在边缘"这条硬要求；
     * ② 在这一圈里只考虑船头 **60° 锥内**的成员（锥外的玩家根本看不见，也不该为此掉头）；
     * ③ 取**径向距离差最小**的那个（2026-11-15 决定）：它是"沿航线几乎不额外绕路"的成员，
     *  航段行程 = 这个差值（见 [com.spacetraveler.warp.WarpDescent.legDistanceLightYears]）。
     *
     * ## 为什么不再只按夹角取
     *
     * 只按夹角取会让航段行程变成"从太阳算的距离差"，同一片结构里可能是几十 kly ——
     * 行星系跃迁最快 4 ly/s，那是几小时。夹角是**转向代价**，径向差是**行程代价**，
     * 两者都要小；先按锥过滤掉"要掉头"的，再按径向差取"不绕路"的，正好同时成立。
     * 同差值再按夹角、最后按 id 排，保证确定性（同一场景两次运行选中的一定是同一颗）。
     *
     * @param center 结构中心目标（只用它的方向与距离）
     * @param members 成员（星系 / 行星系）
     * @param heading 船头方向
     * @return 边缘成员；没有成员时返回 `null`
     */
    fun edgeMemberOf(center: WarpTarget, members: List<WarpTarget>, heading: Vec3): WarpTarget? {
        if (members.isEmpty()) return null
        val offsets = members.map { angularDistanceDegrees(center.direction, it.direction) }
        val outermost = offsets.max()
        // 全部成员都挤在同一个方向上（角距≈0）时没有"边缘"可言，整组参与比较
        val threshold = outermost * EDGE_RING_START_SHARE
        val ring = members.filterIndexed { index, _ -> offsets[index] >= threshold }
        val candidates = ring.ifEmpty { members }
        // 锥内没有成员时（结构极近、成员散到四周）退回整圈比较，不返回 null
        val inCone =
            candidates
                .filter { angularDistanceDegrees(heading, it.direction) <= WarpTargeting.FALLBACK_CONE_HALF_ANGLE_DEGREES }
                .ifEmpty { candidates }
        return inCone.minWithOrNull(
            compareBy(
                { abs(it.distanceLightYears - center.distanceLightYears) },
                { angularDistanceDegrees(heading, it.direction) },
                { it.id },
            ),
        )
    }

    /**
     * 星系团边缘的成员星系。
     *
     * @param cluster 星系团
     * @param heading 船头方向
     * @param targets 全量目标表
     */
    fun edgeGalaxyOf(cluster: WarpTarget, heading: Vec3, targets: List<WarpTarget>): WarpTarget? =
        edgeMemberOf(cluster, galaxiesOf(cluster, targets), heading)

    /**
     * 星系边缘的成员行星系。
     *
     * @param galaxy 星系
     * @param heading 船头方向
     * @param targets 全量目标表
     */
    fun edgeSystemOf(galaxy: WarpTarget, heading: Vec3, targets: List<WarpTarget>): WarpTarget? =
        edgeMemberOf(galaxy, systemsOf(galaxy, targets), heading)

    /** 某个团的成员星系（从平铺目标表里筛）。 */
    private fun galaxiesOf(cluster: WarpTarget, targets: List<WarpTarget>): List<WarpTarget> =
        targets.filter { it.kind == WarpTargetKind.GALAXY && it.parentId == cluster.id }

    /** 某个星系的成员行星系（从平铺目标表里筛）。 */
    private fun systemsOf(galaxy: WarpTarget, targets: List<WarpTarget>): List<WarpTarget> =
        targets.filter { it.kind == WarpTargetKind.PLANETARY_SYSTEM && it.parentId == galaxy.id }

    /**
     * 组装一个落点。
     *
     * 层级一律顺着 `parentId` 反查（行星系 → 星系 → 星系团），**不假设调用方知道链条**：
     * 落点写的是"我在哪"，写错一层 HUD 的四级链条就会漏掉一级。
     *
     * @param system 落到的行星系
     * @param targets 全量目标表（反查星系与团）
     * @param capturedBy 捕获飞船的结构（星系 / 星系团）；直接跃迁到行星系时为 `null`
     */
    private fun siteIn(
        system: WarpTarget,
        targets: List<WarpTarget>,
        capturedBy: WarpTarget? = null,
    ): LandingSite {
        val galaxy = system.parentId?.let { id -> targets.firstOrNull { it.id == id } }
        return LandingSite(
            system = system,
            centerDirection = unitOrForward(system.direction),
            distanceFromCenterAu = landingDistanceAu(system.id),
            location = WarpLocation(
                clusterId = galaxy?.parentId,
                galaxyId = galaxy?.id ?: system.parentId,
                systemId = system.id,
            ),
            capturedBy = capturedBy,
        )
    }

    /** 方向归一化；退化时退回 [Vec3.FORWARD]（与 `SystemSkyLayout` 同一约定）。 */
    private fun unitOrForward(direction: Vec3): Vec3 =
        direction.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it }
}
