package com.spacetraveler.placement

import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.math.Vec3

/**
 * 一件可召唤物品**怎么被放进房间**（放置方式）。
 *
 * 与 [PlacementForm]（能落在什么面上）是两个正交的问题：方式决定"落点怎么算"，
 * 形态决定"这个落点合不合法"。混成一个枚举就会出现"凌空的东西也去求地板交点"。
 */
enum class PlacementMode {

    /**
     * 跟手：虚影中心 = 右手掌心 + 手前方向 × 0.20 m，手抬多高就在多高。
     *
     * 走 `cockpit/CockpitGearFollow`，**不求解任何承载面**（用户 2026-12-08 R14：
     * 「驾驶组件可以凌空放置」）。降级（手不可用）时才退回射线抛物线。
     */
    HAND_FOLLOW,

    /** 抛物线：沿射线找最早的地板 / 墙面交点（星图、望远镜、飞行器的通用求解）。 */
    PARABOLA,

    /**
     * 直接出现在玩家眼前：不画虚影、不走布置模式（平板电脑）。
     *
     * 用户 2026-12-08 R14：「平板电脑直接出现在玩家眼前即可」。
     */
    IN_FRONT,

    /**
     * 动作入口：点一下开系统窗口，房间里不产生任何实体（多媒体浏览器）。
     */
    ACTION_ONLY,

    /**
     * hud-4 布置模式不支持任意落点：这件物品有自己的安装 / 召唤通道。
     *
     * 望远镜走球冠窗安装（`telescope` 包），飞行器走 `surface vehicle on|off`。
     * 它们的 [PlacementRule.surfaces] 仍然登记，供 `hud place probe` 单独解算落点。
     */
    NOT_PLACEABLE,
}

/**
 * 一件物品的**放置权威条目**（用户 2026-12-08 R14 的分工表，落成数据）。
 *
 * ## 为什么要有这张表
 *
 * 同一件事曾经存在三份互不相同的说法：
 *
 * | 说法的位置 | 驾驶组件的说法 |
 * | --- | --- |
 * | `placementFormOf`（hud-4 布置） | `FLOOR`（只能落地） |
 * | `CabinPlacementCatalog`（舱内放置规则） | `VOID_ALLOWED`（可凌空） |
 * | 产品路径（`CockpitGearFollow`） | 跟手凌空 —— **实际行为** |
 *
 * 三份都不算错，但对"这件东西能不能凌空"给出了不同答案，于是 `hud place probe`
 * 的读数与真实放置行为相反。R14 的口径是**约束表，不是建议**，所以它必须只有一处。
 *
 * ## 增改规则
 *
 * 新增一件物品：先在这里加一行，再改对应 rig；**不要**在 rig 或宿主里写
 * `if (item == X)` —— 那正是这张表要消灭的形态。
 *
 * @param item hud-4 清单里的物品
 * @param mode 落点怎么算（见 [PlacementMode]）
 * @param surfaces 允许落在什么面上；`null` = 不落地（不走抛物线、或根本没有实体）
 * @param halfExtentsM 虚影盒的半尺寸（米）：必须**刚好包裹实物**（BUG-0310 的不变式）
 * @param envelopeSource 这个半尺寸的来源（资产文档 / 装配并集推导），进日志与单测报错用
 */
data class PlacementRule(
    val item: HudInventoryItem,
    val mode: PlacementMode,
    val surfaces: PlacementForm?,
    val halfExtentsM: Vec3,
    val envelopeSource: String,
) {

    /** 落点是否由右手给（跟手凌空）：宿主据此分支，不必再判物品身份。 */
    val followsHand: Boolean
        get() = mode == PlacementMode.HAND_FOLLOW

    /**
     * hud-4 布置模式能否为它解任意落点。
     *
     * [PlacementMode.PARABOLA] 与 [PlacementMode.HAND_FOLLOW] 可以；
     * 望远镜 / 飞行器有自己的安装通道，平板直接出现在眼前，浏览器只是动作入口。
     */
    val placeableByPointer: Boolean
        get() = mode == PlacementMode.PARABOLA || mode == PlacementMode.HAND_FOLLOW
}

/**
 * 放置权威表（**唯一**数据源）。
 *
 * 半尺寸的推导写在每个条目上方：每个值都要能指到一份实测（资产 `SOURCE.md`
 * 或装配几何），不许按手感填 —— 这正是 BUG-0310 的教训。
 */
object PlacementRules {

    /**
     * 平板电脑：直接出现在玩家眼前（R14），**不走抛物线**，所以没有承载面。
     *
     * 半尺寸 = 资产实测包络 `0.6240 × 0.4320 × 0.0120 m` 的一半
     * （`assets/tablet/SOURCE.md` §尺寸，原点在几何中心）。
     */
    val tablet =
        PlacementRule(
            item = HudInventoryItem.TABLET,
            mode = PlacementMode.IN_FRONT,
            surfaces = null,
            halfExtentsM = Vec3(0.312f, 0.216f, 0.006f),
            envelopeSource = "assets/tablet/SOURCE.md：0.6240 × 0.4320 × 0.0120 m",
        )

    /**
     * 多媒体浏览器：hud-4 上的动作入口，房间里没有实体。
     *
     * 半尺寸给全零：这个值不会被画出来，给零能保证"将来误画"立刻是一个点，
     * 而不是一个看起来正常的 1 m 盒（那会把"没分支"伪装成"有尺寸"）。
     */
    val mediaBrowser =
        PlacementRule(
            item = HudInventoryItem.MEDIA_BROWSER,
            mode = PlacementMode.ACTION_ONLY,
            surfaces = null,
            halfExtentsM = Vec3.ZERO,
            envelopeSource = "无实体（动作入口），不画虚影",
        )

    /**
     * 三维星图：贴墙或贴地（R14），走抛物线。
     *
     * 半尺寸 = 桌面沙盘资产实测包络 `0.822 × 1.000 × 0.818 m` 的一半
     * （`assets/starmap/SOURCE.md`：桌面半径 0.411 m、整机高 1.000 m）。
     * **沉浸形态**时半长 = 显示范围立方体的半边长，由调用方传入
     * （本层不许 import 沉浸星图装配层），见 [PlacementRules.halfExtentsOf]。
     */
    val starMap =
        PlacementRule(
            item = HudInventoryItem.STAR_MAP,
            mode = PlacementMode.PARABOLA,
            surfaces = PlacementForm.EITHER,
            halfExtentsM = Vec3(0.411f, 0.50f, 0.409f),
            envelopeSource = "assets/starmap/SOURCE.md：0.822 × 1.000 × 0.818 m（桌面沙盘）",
        )

    /**
     * 驾驶组件三件套：**跟手凌空**（R14「驾驶组件可以凌空放置」），不吸附任何承载面。
     *
     * 半尺寸 = 三件套装配后**并集包络**，推导如下（Stage 米，`y = 0` = 地板）：
     *
     * | 件 | 位置 | 资产包络 | 落在哪 |
     * | --- | --- | --- | --- |
     * | 仪表台 | `(0, 0, −0.98)`，绕 Y 转 −90° | 局地 `0.552 × 0.320 × 1.000` × 缩放 1.0944 ⇒ 世界 `0.604 × 0.350 × 1.094` | X ±0.547、Z −0.98±0.302、Y 0…0.35 |
     * | 推杆 | `(+0.60, 0, −0.84)` | `0.327 × 0.200 × 0.268` | X 0.437…0.764、Z −0.974…−0.706 |
     * | 摇杆 | `(−0.60, 0, −0.84)` | `0.204 × 0.290 × 0.196` | X −0.702…−0.498、Z −0.938…−0.742 |
     *
     * 并集：X −0.702…0.764（宽 1.47 m）、Y 0…0.35（高 0.35 m）、Z −1.282…−0.678（深 0.60 m）。
     * 取半尺寸时 X 上探到 0.77（盖住推杆那侧多出的 3.7 cm），Y 0.18、Z 0.45
     * （2026-12-09 两杆后移 0.30 m 后纵向并集变成 0.438，旧值 0.31 盖不住）。
     * **形状是"宽而扁"**：宽是高的 4 倍 —— 这正是用户说它应该扁平的原因（BUG-0310）。
     *
     * 来源：`CockpitLayout`（位置 / 缩放 / 抬升）+ `cockpit/SOURCE.md`（三件资产包络）。
     * 这份推导由 `PlacementRuleTest` 用座舱常量重算一遍并逐轴比对（±4 cm 取整带）。
     */
    val cockpitGear =
        PlacementRule(
            item = HudInventoryItem.COCKPIT_GEAR,
            mode = PlacementMode.HAND_FOLLOW,
            surfaces = PlacementForm.FREE,
            halfExtentsM = Vec3(0.77f, 0.18f, 0.45f),
            envelopeSource = "CockpitLayout 装配位置 + cockpit/SOURCE.md 三件资产包络的并集",
        )

    /**
     * 天体唱片机：出现在玩家眼前（`MusicBoxSystem.summon` 按眼位向前 1.6 m、高 1.2 m），
     * **不进抛物线布置**。
     *
     * 半尺寸 = 逻辑边界球半径 1.52 m（`OrbitSlots.BOUNDARY_RADIUS_M`，最外轨 + 一个步长）。
     * 虚影不会画出来（`placeableByPointer = false`），这个尺寸只给探针与占用对账。
     */
    val recordPlayer =
        PlacementRule(
            item = HudInventoryItem.RECORD_PLAYER,
            mode = PlacementMode.IN_FRONT,
            surfaces = null,
            halfExtentsM = Vec3(1.52f, 1.52f, 1.52f),
            envelopeSource = "musicbox/orbit/OrbitSlots.BOUNDARY_RADIUS_M = 1.52 m",
        )

    /**
     * 天文望远镜：必须贴墙（R14），但**不进玩家 hud-4**（2026-12-09 起换成天体唱片机）。
     * 安装通道仍在，调试指令可以装。不进布置模式 —— 它走球冠窗安装，
     * 必须连舷窗挖孔一起重建（`telescope/adapter/TelescopeInstallationRig`）。
     *
     * 半尺寸 = 整机 5 件（含关节变换）资产实测包络 `0.846 × 1.602 × 1.391 m` 的一半
     * （`assets/telescope/SOURCE.md` §尺寸表末行，高到目镜眼杯顶）。
     */
    val telescope =
        PlacementRule(
            item = HudInventoryItem.TELESCOPE,
            mode = PlacementMode.NOT_PLACEABLE,
            surfaces = PlacementForm.WALL,
            halfExtentsM = Vec3(0.423f, 0.801f, 0.696f),
            envelopeSource = "assets/telescope/SOURCE.md：0.846 × 1.602 × 1.391 m（整机）",
        )

    /**
     * 低空飞行器：舱内 hud-4 已不出现（2026-12-07 起隐藏），仅在**天体表面** Stage 使用，
     * 由 `surface vehicle on|off` 召唤，所以同样不可在 hud-4 布置。
     *
     * 半尺寸 = 资产实测 机长 4.6 m、翼展 4.6 m、含天线高 2.564 m（`assets/vehicle/SOURCE.md`
     * §尺度），包围盒底面在 `y = 0` ⇒ 半尺寸 `2.30 × 1.282 × 2.30`。
     * 保留这一行是为了"每件资产都有一份可对账的包络"，而不是为了给它开布置入口。
     */
    val hoverVehicle =
        PlacementRule(
            item = HudInventoryItem.HOVER_VEHICLE,
            mode = PlacementMode.NOT_PLACEABLE,
            surfaces = PlacementForm.FLOOR,
            halfExtentsM = Vec3(2.30f, 1.282f, 2.30f),
            envelopeSource = "assets/vehicle/SOURCE.md：4.6 × 2.564 × 4.6 m",
        )

    /** 全部条目（舱内可见项在前，已隐藏项与地表项在后）。 */
    val all: List<PlacementRule> =
        listOf(tablet, starMap, cockpitGear, recordPlayer, telescope, mediaBrowser, hoverVehicle)

    /**
     * 按物品查条目。
     *
     * @return `null` = 这件物品没有登记（新增物品忘了加行）；调用方按"不可放置"处理，
     *   不要抛异常 —— 清单与表短暂不同步不该让整帧崩掉
     */
    fun find(item: HudInventoryItem): PlacementRule? = all.firstOrNull { it.item == item }

    /**
     * 虚影盒半尺寸（米）。
     *
     * ## 为什么星图要允许覆盖
     *
     * 沉浸式星图放出的是"显示范围立方体"，半长必须与 `confirmHudPlacement` 里
     * `params.cubeEdgeM * 0.5` 同一个来源；而沉浸星图的参数在装配层。
     * 本层不许 import 装配层（领域层不反向依赖），所以由调用方把半边长传进来。
     *
     * @param item 物品
     * @param immersiveCubeHalfM 沉浸式星图显示立方体的半边长（米）；`null` / 非正 = 桌面沙盘
     * @return 半尺寸；未登记的物品返回 [Vec3.ZERO]（画不出盒子，但不会凭空给一个 1 m 盒）
     */
    fun halfExtentsOf(item: HudInventoryItem, immersiveCubeHalfM: Float? = null): Vec3 {
        val rule = find(item) ?: return Vec3.ZERO
        if (item == HudInventoryItem.STAR_MAP) {
            val cube = immersiveCubeHalfM?.takeIf { it > 0f && it.isFinite() }
            if (cube != null) return Vec3(cube, cube, cube)
        }
        return rule.halfExtentsM
    }
}

/**
 * 按物品取放置权威条目；未登记返回 `null`。
 *
 * 宿主的入口函数：**只读这一份**，不要再各自 `when (item)`。
 *
 * @param item hud-4 物品
 */
fun placementRuleOf(item: HudInventoryItem): PlacementRule? = PlacementRules.find(item)
