package com.spacetraveler.hud

import java.util.Locale
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.WarpTargetKind

/**
 * 天体表面 Stage 的四屏内容装配（纯函数，零 SDK）。
 *
 * ## 为什么要有这一份，而不是直接复用舱内那条装配路径
 *
 * 舱内的 `hudDeckPagesOf` 现场读 `FlightSession` / `WarpTargeting` / `routeDraft`（都是舱内状态）。
 * 地表 Stage 里那些对象一个都不存在：有的是"我站在哪颗天体的哪个经纬度"，
 * 没有"船在瞄谁"，也没有航线。
 *
 * 于是地表这条路只保留**输入契约**（[HudSurfaceContext]）与**页面映射**这两件事，
 * 由地表自己的宿主去填上下文；两边共用同一批页面类型、同一个光栅化器、同一个 hud-4 清单，
 * 差异只落在"填什么数"上。
 *
 * ## 层级链怎么来
 *
 * 舱内在出舱那一刻把 hud-1 正在显示的四级链（`星系团/星系/行星系/天体`）写进交接单。
 * 地表侧不再自己从星表反推 —— 反推要重建"我是从哪个星系跳过来的"，而交接单里就有真值。
 * 交接单没带（或那一级是空的）时，第 4 级用天体名兜底：站在哪颗天体上是确定的，
 * 退化成 `-` 反而丢掉了唯一确定的那一级。
 *
 * @param bodyName 天体显示名（hud-2 的名称、层级链第 4 级的兜底）
 * @param bodyKind 天体类型（决定 hud-2 的底色与条带）
 * @param planetKind 本系行星的细分类型（气巨 / 冰巨要画条带）；非本系天体为 `null`
 * @param hierarchyChainText 出舱那一刻舱内 hud-1 的四级链文本；`null` = 未知
 * @param latitudeDegrees 纬度（度，北正）；`null` = 不可得（极区经度无定义时两个都可空）
 * @param longitudeDegrees 经度（度，0..360）；`null` = 不可得
 * @param vehicleLabel 当前载具名；`null` = 步行
 * @param speedMetersPerSecond 载具（或步行）速度（米/秒）；非有限值按 `-` 显示
 * @param deployedItems 已放出的物品（hud-4 的按钮状态）
 */
data class HudSurfaceContext(
    val bodyName: String,
    val bodyKind: WarpTargetKind,
    val planetKind: PlanetKind?,
    val hierarchyChainText: String?,
    val latitudeDegrees: Double?,
    val longitudeDegrees: Double?,
    val vehicleLabel: String? = null,
    val speedMetersPerSecond: Double = 0.0,
    val deployedItems: Set<HudInventoryItem> = emptySet(),
)

/** 地表没有载具时的载具名（用户需求第 6 条：第 1 行显示"玩家当前在什么载具上"）。 */
const val HUD_SURFACE_ON_FOOT_LABEL = "步行"

/** 地表速度读数的单位：米/秒。舱内是 km/s，两者不能共用同一个格式（差 1000 倍）。 */
const val HUD_SURFACE_SPEED_UNIT = "m/s"

/**
 * 地表层级链文本（纯函数）。
 *
 * @param hierarchyChainText 出舱那一刻的四级链；可以是 `null`、可以缺级
 * @param bodyName 天体名（第 4 级兜底）
 * @return 已用 `-` 补齐四级的文本
 */
fun hudSurfaceChainText(hierarchyChainText: String?, bodyName: String): String {
    val levels =
        hierarchyChainText
            ?.split(HUD_CHAIN_SEPARATOR)
            ?.map { it.trim() }
            ?: emptyList()
    val body = bodyName.trim().ifEmpty { HUD_CHAIN_MISSING }
    return (0 until HUD_CHAIN_LEVEL_COUNT).joinToString(HUD_CHAIN_SEPARATOR) { index ->
        if (index == HUD_CHAIN_LEVEL_COUNT - 1) {
            // 第 4 级恒为"脚下这颗天体"：交接单带的那一级可能是出舱前的船位（行星系），
            // 照抄会显示成"站在行星系上"，所以这一级一律以 bodyName 为准。
            body
        } else {
            levels.getOrNull(index)?.takeIf { it.isNotEmpty() && it != HUD_CHAIN_MISSING }
                ?: HUD_CHAIN_MISSING
        }
    }
}

/**
 * 地表速度文本。
 *
 * 两位小数在 0.0–5 m/s 的步行速度上全是 `0.00`，所以这里保留一位小数；
 * 非有限值（尚未测速 / 除零）显示 `-`，不要显示 `NaN m/s`。
 *
 * @param metersPerSecond 速度（米/秒）
 * @return `"3.4 m/s"`；非有限值 → `"-"`
 */
fun hudSurfaceSpeedText(metersPerSecond: Double): String {
    if (!metersPerSecond.isFinite()) return HUD_CHAIN_MISSING
    return String.format(Locale.US, "%.1f %s", metersPerSecond, HUD_SURFACE_SPEED_UNIT)
}

/**
 * 天体类型短标签（hud-2 天体页的辅助读数）。
 *
 * 气巨 / 冰巨按行星细分类型区分：同一颗气巨在星表里也登记成 `PLANET`，
 * 只写"行星"会让"这是气巨还是岩石行星"看不出来。
 *
 * @param context 地表上下文
 * @return 中文短标签
 */
fun hudSurfaceBodyTypeLabel(context: HudSurfaceContext): String =
    when (context.bodyKind) {
        WarpTargetKind.PLANET ->
            when (context.planetKind) {
                PlanetKind.GAS_GIANT -> "气态巨行星"
                PlanetKind.ICE_GIANT -> "冰巨行星"
                PlanetKind.DWARF_PLANET -> "矮行星"
                PlanetKind.SUPER_EARTH -> "超级地球"
                PlanetKind.TERRESTRIAL, null -> "岩石行星"
            }
        WarpTargetKind.DWARF_PLANET -> "矮行星"
        WarpTargetKind.MOON -> "卫星"
        WarpTargetKind.STAR -> "恒星"
        WarpTargetKind.BLACK_HOLE -> "黑洞"
        WarpTargetKind.NEUTRON_STAR -> "中子星"
        WarpTargetKind.WHITE_DWARF -> "白矮星"
        WarpTargetKind.PLANETARY_SYSTEM -> "行星系"
        WarpTargetKind.GALAXY -> "星系"
        WarpTargetKind.GALAXY_CLUSTER -> "星系团"
    }

/**
 * 地表四屏内容（纯函数）。
 *
 * 与舱内一致的四条口径：
 * - hud-1：位置链 / 经纬度 / 目标（地表没有瞄准目标 ⇒ 四级 `-`）/ 航线（地表没有航线 ⇒ 空）
 * - hud-2：**已登陆天体页**（用户需求第 5 条的最后一段）
 * - hud-3：载具名 + 速度；距目标恒 `-`
 * - hud-4：天体表面清单（多媒体浏览器 / 行星飞行器）
 *
 * @param context 地表上下文
 * @return 四个槽位 → 内容页
 */
fun hudSurfacePagesOf(context: HudSurfaceContext): Map<HudPanelSlot, HudPanelContent> {
    val locationPage =
        hudLocationPageOf(
            title = "hud-1 · 位置 / 目标 / 航线",
            currentChain = hudSurfaceChainText(context.hierarchyChainText, context.bodyName),
            currentCoordinates =
                hudCoordinatesText(
                    latitudeDegrees = context.latitudeDegrees,
                    longitudeDegrees = context.longitudeDegrees,
                ),
            targetChain = null,
            targetCoordinates = null,
            targetLocked = false,
            hasTarget = false,
            route = null,
            waypointInfo = null,
        )
    val celestialPage =
        HudCelestialPage(
            title = "hud-2 · 天体",
            mode = HudCelestialMode.BODY,
            name = context.bodyName,
            // 只有一行辅助读数：需求要的是"名称 + 3D 建模"，其余字越少，球面越大
            lines = listOf(hudSurfaceBodyTypeLabel(context)),
            visual = hudBodyVisualOf(context.bodyKind, context.planetKind),
        )
    val flightPage =
        hudFlightPageOf(
            title = "hud-3 · 载具状态",
            vehicleLabel = context.vehicleLabel ?: HUD_SURFACE_ON_FOOT_LABEL,
            speedText = hudSurfaceSpeedText(context.speedMetersPerSecond),
            // 地表还没有"锁定目标"这条链路：恒 `-`，不要拿脚下天体的坐标冒充目标
            distanceText = null,
        )
    val inventoryPage =
        HudInventoryPage(
            title = "hud-4 · 物品",
            contextLabel = HudSceneContext.BODY_SURFACE.label,
            entries = hudInventoryEntriesOf(HudSceneContext.BODY_SURFACE, context.deployedItems),
            // 地表清单里「多媒体浏览器」是一次性动作（不是召唤 / 收起），提示语必须改口径
            footerHint = "语境：天体表面 · 点按打开浏览器 / 召唤飞行器",
        )
    return hudDeckPagesOf(
        locationPage = locationPage,
        celestialPage = celestialPage,
        flightPage = flightPage,
        inventoryPage = inventoryPage,
    )
}
