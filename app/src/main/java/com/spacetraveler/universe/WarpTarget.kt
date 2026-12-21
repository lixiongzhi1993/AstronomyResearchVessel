package com.spacetraveler.universe

import com.spacetraveler.math.Vec3

/**
 * 可跃迁目标的层级（与 `ADR-0003` 的 `BodyAddress` 同构：星系团 ⊃ 星系 ⊃ 行星系）。
 *
 * 枚举顺序即**捕获优先级的次序**：行星系优先于星系，星系优先于星系团
 * （需求原文"同一星系内的行星系优先"）。
 *
 * ## 后几个是"可锁定、但不可跃迁"的星体
 *
 * [STAR] / [BLACK_HOLE] / [NEUTRON_STAR] / [PLANET] 是 2026-11-01 新增的：低速与
 * 行星系超巡两档要求"优先锁定本星系内的天体（恒星 / 星球 / 卫星）"，
 * 而落点规则把"行星系中心"从"恒星"放宽到了"黑洞 / 中子星"（见 [SystemCenterKind]）。
 * 它们**不在跃迁目标表里**（表里只有程序化宇宙的三层结构），
 * 由已抵达的行星系现场摊出来（[com.spacetraveler.universe.systemBodyTargetsOf]），
 * 只参与**锁定与显示**：推到跃迁档时会被释放并改锁上层结构
 * （见 `FlightSession.acquireTargetIfNeeded` 与 `advanceTier` 的注释）。
 *
 * 之所以仍然放进这个枚举、而不是另建一套"锁定目标"类型：
 * HUD 的目标名 / 角距 / 详细行都按 [WarpTarget] 组织，两套类型会让
 * "面板显示的是哪个"变成一件要靠约定记住的事。
 *
 * @param label 中文名（HUD / 日志）
 */
enum class WarpTargetKind(val label: String) {

    /** 恒星系（行星系）。界面用玩家更熟的"恒星系"。 */
    PLANETARY_SYSTEM("恒星系"),

    /** 星系。 */
    GALAXY("星系"),

    /** 星系团。 */
    GALAXY_CLUSTER("星系团"),

    /** 恒星（本系主星）：低速 / 超巡可锁定，不可跃迁。 */
    STAR("恒星"),

    /** 黑洞（某些行星系的中心天体）：低速 / 超巡可锁定，不可跃迁。 */
    BLACK_HOLE("黑洞"),

    /** 中子星（某些行星系的中心天体）：低速 / 超巡可锁定，不可跃迁。 */
    NEUTRON_STAR("中子星"),

    /** 白矮星（行星系中心或黑洞行星系里的绕转体）：低速 / 超巡可锁定，不可跃迁。 */
    WHITE_DWARF("白矮星"),

    /** 行星：低速 / 超巡可锁定，不可跃迁。 */
    PLANET("行星"),

    /**
     * 矮行星（谷神星 / 冥王星 / 妊神星 / 鸟神星 / 阋神星）。
     *
     * 与 [PLANET] **行为完全一致**（可锁定、不可跃迁、不改变所在层级），单独一档只是为了
     * HUD / 导航页能写出正确的中文名 —— 把谷神星显示成"行星"是可核对的错误。
     *
     * 判"是不是小星体"请用 [isOrbitingBody]，不要写 `== PLANET`：
     * 那个比较会把矮行星与卫星漏掉（导航页少行、锁定高亮不刷新）。
     */
    DWARF_PLANET("矮行星"),

    /**
     * 卫星（绕某颗行星转的固体天体，例如月球）。
     *
     * 与 [PLANET] 同样**行为一致**：可锁定、不可跃迁、不改变所在层级。
     * 区别只在显示与"有没有轨道线"：[isPlanetLike] 为假（卫星轨道在系内视角下小到看不见，
     * 不画轨道线），但 [isOrbitingBody] 为真（HUD 的「本系行星」列表要能列出月球）。
     */
    MOON("卫星"),
    ;

    /**
     * 是否是"星体"（行星系中心天体 / 行星 / 矮行星 / 卫星）。
     *
     * 语义：**只能锁定，不能当跃迁落点**。跃迁落点必须落在三层结构之一
     * （落点决定"我在哪一层"，而星体不改变所在层级）。
     */
    val isCelestialBody: Boolean
        get() =
            this == STAR || this == BLACK_HOLE || this == NEUTRON_STAR || this == WHITE_DWARF ||
                this == PLANET || this == DWARF_PLANET || this == MOON

    /**
     * 是否是**绕主星转的小星体**（行星 / 矮行星），即"星空层里的一颗点、**有轨道线**"。
     *
     * 卫星不算：它绕的是行星，轨道半径只有千分之几 AU，画成轨道线是一条与母行星重合的线。
     */
    val isPlanetLike: Boolean
        get() = this == PLANET || this == DWARF_PLANET

    /**
     * 是否是**可绕转的小天体**（行星 / 矮行星 / 卫星）—— HUD 列表行、锁定高亮、导航页用。
     *
     * 与 [isPlanetLike] 的差别就是卫星：它有"一圈绕转 + 一颗可着陆的球"，
     * 但没有自己的轨道线。
     */
    val isOrbitingBody: Boolean
        get() = isPlanetLike || this == MOON

    /**
     * 是否是行星系的**中心天体**（恒星 / 黑洞 / 中子星）。
     *
     * 落点、第 4 级层级链、HUD 的距离单位（AU 而不是光年）都按这一条判。
     * 行星不是中心天体：它绕中心天体转，不代表"我到了这个系统的中心"。
     */
    val isSystemCenter: Boolean
        get() = this == STAR || this == BLACK_HOLE || this == NEUTRON_STAR || this == WHITE_DWARF
}

/** 行星系中心天体的类型 → 它作为可锁定星体时的层级标签。 */
fun centerKindToTargetKind(centerKind: SystemCenterKind): WarpTargetKind =
    when (centerKind) {
        SystemCenterKind.STAR -> WarpTargetKind.STAR
        SystemCenterKind.BLACK_HOLE -> WarpTargetKind.BLACK_HOLE
        SystemCenterKind.NEUTRON_STAR -> WarpTargetKind.NEUTRON_STAR
        SystemCenterKind.WHITE_DWARF -> WarpTargetKind.WHITE_DWARF
    }

/**
 * 一个跃迁目标。
 *
 * ## 为什么用**天球方向 + 距离**，而不是世界坐标
 *
 * 宇宙尺度上世界坐标会溢出 `Float`（`ADR-0003` §4：真实天文距离不进
 * `TransformComponent`）。导航只需要两件事：**朝哪看**（方向）与**多远**（距离）。
 * 把位置表示成"方向 + 标量距离"，精度问题一次性消失，也顺便让"目标在天球上的位置"
 * 与星空渲染共用同一份方向数据。
 *
 * @param id 稳定标识（程序化生成时就是种子的一部分，必须**唯一且不随运行变化**）
 * @param name 显示名
 * @param kind 层级
 * @param direction 天球单位方向（Stage 坐标，赤经 0h → +X，赤纬 +90° → +Y）
 * @param distanceLightYears 到目标的距离（光年）；必须 > 0
 * @param parentId 所属上一级（行星系 → 星系，星系 → 星系团）；星系团为 `null`
 * @param orbitalRadiusAu 星体目标（恒星 / 行星）的**轨道半长轴**（AU）；
 *   结构目标为 `null`。它不是"到飞船的距离" —— 系统内的角位置与观测距离
 *   都是显示约定（见 `SystemSkyLayout`），把半长轴当距离会在 HUD 上给出一个假的数。
 *   HUD 因此把它显示成"轨道 0.42 AU"，而不是"距离 0.42 AU"。
 * @param memberCount 团 / 群**星表里的成员星系数**（Cosmicflows 表列 `Ngal`）。
 *   只有 `chart:group/…` 这类有真实观测数据的群才有值；程序化团、星系、行星系为 `null`
 *   （**不要**用 0 表示"没有"，0 在星表里是不可能的，混起来会让"未知"变成"空团"）。
 *   用途只有一个：停靠构图按它决定光点数量（`ClusterDockLayout.pointCountOf`）。
 */
data class WarpTarget(
    val id: String,
    val name: String,
    val kind: WarpTargetKind,
    val direction: Vec3,
    val distanceLightYears: Double,
    val parentId: String? = null,
    val orbitalRadiusAu: Double? = null,
    val memberCount: Int? = null,
) {
    init {
        require(distanceLightYears > 0.0) { "目标距离必须为正，收到 $distanceLightYears（$name）" }
    }
}
