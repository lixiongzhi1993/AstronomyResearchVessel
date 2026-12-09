package com.spacetraveler.hud

import com.spacetraveler.navigation.LocationChain
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import java.util.Locale

/**
 * hud-1 的层级链文本：`"星系团/星系/行星系/天体"`（缺级写 `-`）。
 *
 * ## 为什么固定四级
 *
 * 用户 2026-12-03："对于缺失的层级或者数据适用 '-' 补位，比如当前在星系尺度下，
 * 行星系/天体以及天体经纬度坐标分别使用 '-' 占位"。固定四级才能让"当前在哪一级"
 * 通过**位置**读出来（第几段不是 `-`），不需要额外文字。
 *
 * @param levels 从粗到细的名称（`null` = 该级缺失）
 */
fun hudChainText(levels: List<String?>): String =
    (0 until HUD_CHAIN_LEVEL_COUNT).joinToString(HUD_CHAIN_SEPARATOR) { index ->
        levels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: HUD_CHAIN_MISSING
    }

/** 层级链文本（[LocationChain] 版本）。 */
fun hudChainText(chain: LocationChain): String =
    hudChainText(
        listOf(chain.clusterName, chain.galaxyName, chain.planetarySystemName, chain.bodyName),
    )

/** 没有目标时的层级链文本（四级全是 `-`）。 */
fun hudEmptyChainText(): String = hudChainText(emptyList())

/**
 * 一个跃迁目标的**四级层级链**（纯函数）。
 *
 * 用户 2026-12-03："第 3/4 行显示当前飞船瞄准的目标（格式与当前位置相同），
 * 未瞄准的层级同样使用 `-` 占位"。目标只带 `parentId`，所以沿 `parentId`
 * 往上走、按 `kind` 落格：团 → 第 1 级、星系 → 第 2 级、行星系 → 第 3 级、
 * 其余（恒星 / 行星 / 矮行星 / 卫星）→ 第 4 级。
 *
 * @param target 瞄准 / 锁定的目标；`null` = 没有目标
 * @param lookup 按 id 取目标（`WarpTargeting.targetById`）；查不到时停在那级
 * @return 已用 `-` 补齐四级的文本
 */
fun hudTargetChainText(target: WarpTarget?, lookup: (String) -> WarpTarget?): String {
    if (target == null) return hudEmptyChainText()
    val levels = arrayOfNulls<String>(HUD_CHAIN_LEVEL_COUNT)
    var current: WarpTarget? = target
    // 防御性上限：坏数据的 parentId 可能成环，逐级上限 8 足够走完四级
    var guard = 0
    while (current != null && guard < MAX_PARENT_WALK) {
        val index =
            when (current.kind) {
                WarpTargetKind.GALAXY_CLUSTER -> 0
                WarpTargetKind.GALAXY -> 1
                WarpTargetKind.PLANETARY_SYSTEM -> 2
                else -> 3
            }
        levels[index] = current.name
        current = current.parentId?.let(lookup)
        guard++
    }
    return hudChainText(levels.toList())
}

/**
 * 航点的层级链：当前位置的前三级 + 航点天体名（第 4 级）。
 *
 * 航点只存天体名（`RouteTarget.bodyLabel`），不带自己的父链 —— 而航线只在
 * 当前行星系内跑，所以父链就是当前位置那三级。
 *
 * @param chain 当前所在层级链
 * @param bodyLabel 航点天体名；`null` = 飞船格位（没有航点信息）
 */
fun hudWaypointChainText(chain: LocationChain, bodyLabel: String?): String =
    hudChainText(
        listOf(chain.clusterName, chain.galaxyName, chain.planetarySystemName, bodyLabel),
    )

/** 沿 `parentId` 往上追的最大层数（坏数据防环）。 */
private const val MAX_PARENT_WALK = 8

/**
 * 经纬度文本（度，北正 / 东正）。
 *
 * @param latitudeDegrees 纬度（度）；`null` = 不可得
 * @param longitudeDegrees 经度（度，0..360）；`null` = 不可得
 * @return `"纬度 +12.3° 经度 245.6°"`；两个都不可得时 `"-"`
 */
fun hudCoordinatesText(latitudeDegrees: Double?, longitudeDegrees: Double?): String {
    if (latitudeDegrees == null || longitudeDegrees == null) return HUD_CHAIN_MISSING
    return String.format(
        Locale.US,
        "纬度 %+.1f°  经度 %.1f°",
        latitudeDegrees,
        longitudeDegrees,
    )
}

/**
 * 组装 hud-1 页面（纯函数）。
 *
 * @param title 标题
 * @param currentChain 当前位置层级链文本
 * @param currentCoordinates 当前位置经纬度文本
 * @param targetChain 瞄准目标层级链文本（`null` 时用四级 `-`）
 * @param targetCoordinates 瞄准目标经纬度文本（`null` 时用 `-`）
 * @param targetLocked 是否已锁定（`true` ⇒ 绿色）
 * @param hasTarget 是否有瞄准目标（未锁定也可能有"船头候选"）
 * @param route 航线链
 * @param waypointInfo 第 8 行航点信息
 */
fun hudLocationPageOf(
    title: String,
    currentChain: String,
    currentCoordinates: String,
    targetChain: String?,
    targetCoordinates: String?,
    targetLocked: Boolean,
    hasTarget: Boolean,
    route: HudRouteChain? = null,
    waypointInfo: String? = null,
): HudLocationPage {
    val state =
        when {
            targetLocked -> "锁定"
            hasTarget -> "瞄准"
            else -> "无目标"
        }
    return HudLocationPage(
        title = title,
        currentChain = currentChain,
        currentCoordinates = currentCoordinates,
        targetChain = targetChain ?: hudEmptyChainText(),
        targetCoordinates = targetCoordinates ?: HUD_CHAIN_MISSING,
        targetEmphasis = if (targetLocked) HudEmphasis.LOCKED else HudEmphasis.NORMAL,
        targetState = state,
        route = route,
        waypointInfo = waypointInfo,
    )
}

/**
 * 组装 hud-3 页面（纯函数）。
 *
 * @param title 标题
 * @param vehicleLabel 载具名
 * @param speedText 速度读数（含单位）
 * @param distanceText 距目标距离；没有目标时 `null` ⇒ `-`
 * @param drivingMode 驾驶模式（第 8 行；默认手动）
 */
fun hudFlightPageOf(
    title: String,
    vehicleLabel: String,
    speedText: String,
    distanceText: String?,
    drivingMode: HudDrivingMode = HudDrivingMode.MANUAL,
): HudFlightPage =
    HudFlightPage(
        title = title,
        vehicleLabel = vehicleLabel,
        speedText = speedText,
        distanceText = distanceText ?: HUD_CHAIN_MISSING,
        drivingMode = drivingMode,
    )

/**
 * 从航线执行状态折算驾驶模式（纯函数）。
 *
 * 判据只有一条：**航线在跑就是自动驾驶**。玩家手动操作触发的自动退出会把
 * `routeRunInfo.running` 置 false，于是下一次构建内容时自然回到 [HudDrivingMode.MANUAL]，
 * 不需要另存一份模式状态（两份状态必然漂）。
 *
 * @param routeRunning 航线执行器是否在跑
 */
fun hudDrivingModeOf(routeRunning: Boolean): HudDrivingMode =
    if (routeRunning) HudDrivingMode.AUTOPILOT else HudDrivingMode.MANUAL

/**
 * 组装 hud-4 页面（纯函数）。
 *
 * @param title 标题
 * @param context 场景语境
 * @param deployed 已放出的物品
 * @param footerHint 页脚提示；`null` = 平台默认的「语境：xxx · 点按召唤 / 再点收起」。
 *   用来把"点不动的原因"讲清楚（例：望远镜装不上时说明墙太窄，见
 *   `telescope/telescopeBlockedReason`），而不是让玩家对着一个没反应的条目发呆。
 */
fun hudInventoryPageOf(
    title: String,
    context: HudSceneContext,
    deployed: Set<HudInventoryItem>,
    footerHint: String? = null,
): HudInventoryPage =
    HudInventoryPage(
        title = title,
        contextLabel = context.label,
        entries = hudInventoryEntriesOf(context, deployed),
        footerHint = footerHint,
    )

/**
 * 四屏内容按槽位打包（唯一一处槽位 ↔ 内容角色的对应）。
 *
 * 槽位顺序即用户给的编号：hud-1 位置/目标/航线、hud-2 天体、hud-3 载具、hud-4 物品。
 *
 * @param locationPage hud-1
 * @param celestialPage hud-2
 * @param flightPage hud-3
 * @param inventoryPage hud-4
 */
fun hudDeckPagesOf(
    locationPage: HudLocationPage,
    celestialPage: HudCelestialPage,
    flightPage: HudFlightPage,
    inventoryPage: HudInventoryPage,
): Map<HudPanelSlot, HudPanelContent> =
    mapOf(
        HudPanelSlot.HUD_1 to HudPanelContent(HudPanelSlot.HUD_1, locationPage),
        HudPanelSlot.HUD_2 to HudPanelContent(HudPanelSlot.HUD_2, celestialPage),
        HudPanelSlot.HUD_3 to HudPanelContent(HudPanelSlot.HUD_3, flightPage),
        HudPanelSlot.HUD_4 to HudPanelContent(HudPanelSlot.HUD_4, inventoryPage),
    )

/** 层级链的级数（星系团 / 星系 / 行星系 / 天体）。 */
const val HUD_CHAIN_LEVEL_COUNT = 4

/** 层级链分隔符。 */
const val HUD_CHAIN_SEPARATOR = "/"

/** 缺失级 / 缺失数据的占位符。 */
const val HUD_CHAIN_MISSING = "-"
