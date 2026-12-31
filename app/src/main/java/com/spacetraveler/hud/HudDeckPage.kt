package com.spacetraveler.hud

/**
 * 一屏 HUD 的**内容页**（不可变、可比较）。
 *
 * ## 为什么是 sealed 接口而不是"标题 + 若干行"
 *
 * 2026-12-03 起四屏的内容形态完全不同：hud-1 是"文字行 + 航线点阵"、
 * hud-2 是"图形页（星系 / 轨道图 / 天体）"、hud-3 是两行读数、hud-4 是按钮清单。
 * 用统一的"行列表"表达，就要在光栅化里写一串 `if (slot == ...)` ——
 * 那是本项目的禁用写法（扩展点在类型上，不在分支上）。
 *
 * `equals` 即"这块面板要不要重传贴图"的判据（贴图注册是全链路最贵的操作）。
 */
sealed interface HudPage {

    /** 标题（面板顶部那一行小字，含屏幕编号便于对照需求）。 */
    val title: String
}

/** hud-1 的一行文字的强调方式（瞄准目标锁定时转绿）。 */
enum class HudEmphasis {

    /** 常规：主色黄。 */
    NORMAL,

    /** 已锁定：绿色（用户 2026-12-03："锁定时则变为绿色字体"）。 */
    LOCKED,
}

/**
 * hud-1：位置 / 瞄准目标 / 航线链（用户需求第 4 条）。
 *
 * 行序（0 起）与需求原文一一对应：
 * | 行 | 内容 |
 * | --- | --- |
 * | 0 | 当前位置层级链 `"星系团/星系/行星系/天体"`（缺级 `-`） |
 * | 1 | 当前位置的经纬度坐标（不可得时 `-`） |
 * | 2 | 瞄准目标的层级链（格式同上） |
 * | 3 | 瞄准目标的经纬度（不可得时 `-`） |
 * | 4–6 | 航线链（蛇形，每行最多 5 点） |
 * | 7 | 指着某个航点时显示它的层级信息 |
 *
 * @param title 标题
 * @param currentChain 当前位置层级链（已用 `-` 补齐四级）
 * @param currentCoordinates 当前位置经纬度文本
 * @param targetChain 瞄准目标层级链（没有目标时四级都是 `-`）
 * @param targetCoordinates 瞄准目标经纬度文本（不可得时 `-`）
 * @param targetEmphasis 目标文字的强调方式（锁定 = 绿）
 * @param targetState 目标那一行的状态词（`锁定` / `瞄准` / `无目标`）
 * @param route 航线链；`null` = 没有航线（第 5–7 行留空）
 * @param waypointInfo 第 8 行：指着某个航点时的"星系团/星系/…"；`null` = 不显示
 */
data class HudLocationPage(
    override val title: String,
    val currentChain: String,
    val currentCoordinates: String,
    val targetChain: String,
    val targetCoordinates: String,
    val targetEmphasis: HudEmphasis,
    val targetState: String,
    val route: HudRouteChain? = null,
    val waypointInfo: String? = null,
) : HudPage

/**
 * hud-3 最下面一行显示的**驾驶模式**（用户 2026-12-04 补充需求 2）。
 *
 * @param label 行内文案（三个点是有意的省略号，读作"正在……"）
 * @param isAutopilot 是否处于自动驾驶（决定字体颜色：绿 / 默认黄）
 */
enum class HudDrivingMode(val label: String, val isAutopilot: Boolean) {
    /** 玩家手动驾驶：默认黄色。 */
    MANUAL("手动驾驶中...", false),

    /** 自动驾驶执行中：绿色。 */
    AUTOPILOT("自动驾驶中...", true),
}

/**
 * hud-3：载具状态（用户需求第 6 条）。
 *
 * @param title 标题
 * @param vehicleLabel 载具名（目前恒为飞船）
 * @param speedText 当前速度读数（含单位）
 * @param distanceText 距目标剩余距离（每秒刷新；无目标 `-`）
 * @param drivingMode 驾驶模式（第 8 行；自动驾驶绿 / 手动黄）
 */
data class HudFlightPage(
    override val title: String,
    val vehicleLabel: String,
    val speedText: String,
    val distanceText: String,
    val drivingMode: HudDrivingMode = HudDrivingMode.MANUAL,
) : HudPage

/**
 * hud-4：物品召唤 / 收起清单（用户需求第 7 条）。
 *
 * @param title 标题
 * @param contextLabel 语境（`舱内` / `天体表面`；也写进标题副行）
 * @param entries 物品行（顺序即面板行序）
 * @param footerHint 底部提示；`null` = 「语境：<语境> · 点按召唤 / 再点收起」。
 *   地表的清单里有一次性动作（多媒体浏览器），提示语不能只说召唤 / 收起。
 */
data class HudInventoryPage(
    override val title: String,
    val contextLabel: String,
    val entries: List<HudInventoryEntry>,
    val footerHint: String? = null,
    val exitWindowsLabel: String? = null,
    val minimized: HudWindowList = HudWindowList(),
) : HudPage {
    val windowButtons = exitWindowsLabel?.let { minimized.buttons(it) }.orEmpty()
}

/**
 * 一块面板的本帧内容。
 *
 * @param slot 槽位（决定物理位置与开合动画，不影响画什么）
 * @param page 内容页
 */
data class HudPanelContent(
    val slot: HudPanelSlot,
    val page: HudPage,
) {

    /**
     * 一行式读数（logcat / `hud status` 判读用）。
     *
     * 模拟器截图拿不到空间层（KB C20），"这块面板到底写了什么"必须有**不依赖截图**的证据。
     */
    fun readout(): String = "${slot.hudId} ${page.describe()}"
}

/** 每个页面类型的一行式读法（日志 / 调试回执）。 */
fun HudPage.describe(): String =
    when (this) {
        is HudLocationPage ->
            buildString {
                append(title)
                append(" | 位置=")
                append(currentChain)
                append(" @ ")
                append(currentCoordinates)
                append(" | 目标[")
                append(targetState)
                append("]=")
                append(targetChain)
                append(" @ ")
                append(targetCoordinates)
                append(" | 航线=")
                append(route?.readout() ?: "—")
                append(" | 航点信息=")
                append(waypointInfo ?: "—")
            }
        is HudFlightPage ->
            "$title | 载具=$vehicleLabel 速度=$speedText 距目标=$distanceText 驾驶=${drivingMode.label}"
        is HudInventoryPage ->
            buildString {
                append(title)
                append(" | 语境=")
                append(contextLabel)
                exitWindowsLabel?.let {
                    append(" | ").append(it)
                    append(" | minimized=").append(minimized.entries.size)
                }
                // 日志读数（`hud status`）仍要能看出状态：按钮上不写文字，但读数必须可诊断。
                // 一次性动作入口（多媒体浏览器）写「入口」，它不是"已放出 / 已收起"的实体。
                entries.forEach { entry ->
                    append(" | ")
                    append(entry.label)
                    append("=")
                    append(
                        when {
                            !entry.item.deployable -> "入口"
                            entry.deployed -> "已放出"
                            else -> "已收起"
                        },
                    )
                }
            }
        is HudCelestialPage -> describeCelestial()
    }

/**
 * 面板落点上命中的**可交互元素**（hud-1 航点 / hud-2 天体与锁定按钮 / hud-4 物品行）。
 *
 * 为什么不让光栅化各自判：三个页面的坐标几何都在纯函数里（[HudRouteChainLayout] /
 * [HudSystemDiagramLayout] / [HudInventoryLayout]），判定必须复用同一份，
 * 否则会出现"画在 A、点在 B"（这类错在画面上完全看不出来）。
 */
sealed interface HudPageHit {
    data object ExitWindows : HudPageHit
    data class RestoreWindow(val token: String) : HudPageHit
    data class WindowPage(val delta: Int) : HudPageHit

    /**
     * 指着 hud-1 航线链上的某个格位。
     *
     * @param stop 格位（含飞船标志；飞船标志没有航点信息）
     */
    data class RouteStop(val stop: HudRouteStop) : HudPageHit

    /**
     * 指着 hud-2 轨道图上的某颗天体。
     *
     * @param index 天体在页面 `bodies` 里的下标
     */
    data class CelestialBody(val index: Int) : HudPageHit


    /**
     * 指着 hud-4 的某一格物品。
     *
     * @param item 物品
     * @param insideFraction 落点在该格**纵向**的相对位置：`0` = 格顶、`1` = 格底。
     *   只是量化证据（BUG-0307：眼追落点到底低了多少），**不参与任何判定**；
     *   不给（例如单测只关心是谁）时是 `NaN`，打印时按「无读数」处理。
     */
    data class InventoryRow(val item: HudInventoryItem, val insideFraction: Float = Float.NaN) :
        HudPageHit
}

/**
 * 面板落点 → 可交互元素（按页面类型分派；没有就返回 `null`）。
 *
 * @param point 面板内归一化落点
 * @param targetEntityRow 平台 `targetEntity` 解析出的行下标（只有 hud-4 的行实体给得出）；
 *   `null` = 平台没给（模拟器 / 尚未拆行实体）→ 退回 `uv` 反推
 */
fun HudPage.hitAt(point: HudPanelPoint, targetEntityRow: Int? = null): HudPageHit? =
    when (this) {
        is HudLocationPage ->
            route?.let { chain ->
                HudRouteChainLayout.slotAt(point, chain.stops.size)?.let { slot ->
                    chain.stops.getOrNull(slot)?.let { HudPageHit.RouteStop(it) }
                }
            }
        is HudCelestialPage ->
            HudSystemDiagramLayout.bodyAt(point, bodies)?.let { HudPageHit.CelestialBody(it) }
        is HudInventoryPage ->
            if (exitWindowsLabel != null) {
                windowButtons.firstOrNull { it.bounds.contains(point) }?.hit
            } else HudInventoryLayout.cellAt(point, entries.size, targetEntityRow)?.let { index ->
                val rect = HudInventoryLayout.cellRect(index)
                val span = rect.v1 - rect.v0
                // 格内纵向相对位置：只给 BUG-0307 的落点读数用，不改变命中语义
                val inside = if (span > 0f) (point.v - rect.v0) / span else Float.NaN
                entries.getOrNull(index)?.let { HudPageHit.InventoryRow(it.item, inside) }
            }
        is HudFlightPage -> null
    }
