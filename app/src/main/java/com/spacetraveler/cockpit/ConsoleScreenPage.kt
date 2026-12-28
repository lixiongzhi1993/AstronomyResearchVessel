package com.spacetraveler.cockpit

import com.spacetraveler.universe.MoonDiagram
import kotlin.math.sqrt

/**
 * 中央仪表台**中间显示屏附着屏**的三个标签页（用户 2026-12-04 需求）。
 *
 * @param label 标签文字（与用户给的原话一致）
 */
enum class ConsoleScreenTab(val label: String) {
    /** 信息：位置、所在天文结构资料、速度。 */
    INFO("信息"),

    /** 定位：所在天文结构示意图；行星系层级画轨道与星球，可点选临时目标。 */
    NAVIGATION("定位"),

    /** 自动驾驶：航线站点图 + 开始 / 停止按钮。 */
    AUTOPILOT("驾驶"),
}

/**
 * 「信息」页的一屏内容（不可变；相等即“贴图不用重画”）。
 *
 * @param positionChain 当前位置层级链（与 HUD-1 同一份文字口径）
 * @param coordinates 当前位置经纬度（不在地表时是 `-`）
 * @param speedText 速度读数（含单位）
 * @param structureTitle 当前天文结构的名字
 * @param structureLines 当前天文结构的资料行（类型 / 距离 / 规模……最多几行）
 * @param driveStatus 驾驶状态（手动 / 自动 / 自动降落 / 已降落 / 自动起飞，与屏底同一份）
 */
data class ConsoleInfoPage(
    val positionChain: String,
    val coordinates: String,
    val speedText: String,
    val structureTitle: String,
    val structureLines: List<String>,
    val driveStatus: ConsoleDriveStatus,
)

/**
 * 「定位」页里的**一颗可点星球**。
 *
 * @param id 稳定标识（选中的就是它；行星用 `Planet.name`）
 * @param name 显示名（点中后写在绿圈旁边）
 * @param kindLabel 类型标签（岩石行星 / 气巨 / 冰巨……）
 * @param orbitFraction 轨道半径的**显示比例**（0..1，已做压缩；见 [consoleNavOrbitFraction]）
 * @param angleRadians 当前方位角（弧度；俯视示意图里从右方逆时针量）
 * @param selected 是否被点选（绿色圆圈 + 名字）
 */
data class ConsoleNavBody(
    val id: String,
    val name: String,
    val kindLabel: String,
    val orbitFraction: Float,
    val angleRadians: Float,
    val selected: Boolean,
    val isCenter: Boolean = false,
    /** 母行星图标旁的卫星槽位。 */
    val moon: MoonDiagram? = null,
    /** 行星半径占可用径向区间的上限，卫星继承母行星的尺寸基准。 */
    val bodyFraction: Float = 1f,
)

/**
 * 「定位」页的一屏内容。
 *
 * @param structureName 当前天文结构名（行星系名）
 * @param tierLabel 层级标签（行星系 / 星系 / 星系团）
 * @param bodies 可点星球（行星系层级才有；其它层级为空）
 * @param emptyHint 画不出示意图时的说明（不是行星系 / 本帧没有几何）
 * @param selectedName 当前选中的星球名（`null` = 没有）
 */
data class ConsoleNavigationPage(
    val structureName: String,
    val tierLabel: String,
    val bodies: List<ConsoleNavBody>,
    val emptyHint: String?,
    val selectedName: String?,
)

/**
 * 屏底「当前状态」一行的语义状态（用户 2026-12-05 要求补齐起降相关的三态）。
 *
 * **没有「已起飞」**：起飞流程一结束，飞船就回到"飞行中"，那一格由
 * [AUTOPILOT] / [MANUAL] 两个状态填 —— 这正是需求原文点名的一条。
 *
 * @param label 屏上文案（三个点是有意的省略号，读作"正在……"）
 */
enum class ConsoleDriveStatus(val label: String) {
    /** 玩家手动驾驶。 */
    MANUAL("手动驾驶中…"),

    /** 航线自动驾驶执行中。 */
    AUTOPILOT("自动驾驶中…"),

    /** 自动降落流程进行中（摆平 / 扫描 / 下降）。 */
    AUTOPILOT_LANDING("自动降落中…"),

    /** 已停在 5 m 地表停靠（离开停靠的唯一入口是起飞）。 */
    LANDED("已降落"),

    /** 起飞流程进行中（5 m → 100 m）。 */
    AUTOPILOT_TAKEOFF("自动起飞中…"),
}

/**
 * 「驾驶」页右下角那个**唯一**的起降按钮的语义动作（天体世界里才存在，二者互斥）。
 *
 * @param label 按钮文案
 */
enum class ConsoleSurfaceAction(val label: String) {
    /** 降落：飞船在天体世界里、还没停靠。 */
    LAND("降落"),

    /** 起飞：飞船已停靠在地表（或在起飞流程里）。 */
    TAKEOFF("起飞"),
}

/**
 * 起降按钮这一帧的状态。
 *
 * @param action 显示哪个按钮（互斥，永远只有一个）
 * @param enabled 是否满足条件（`true` = 绿色，`false` = 置灰）
 * @param guide 是否需要**慢闪**引导（= [enabled] 且玩家在平板设置里没关掉「开启操作引导」）
 */
data class ConsoleSurfaceButton(
    val action: ConsoleSurfaceAction,
    val enabled: Boolean,
    val guide: Boolean,
)

/**
 * 「驾驶」页的一屏内容。
 *
 * @param stops 航线站点标签（顺序即航线顺序）
 * @param currentIndex 当前站下标（0 起；`-1` = 还没开始）
 * @param running 是否正在自动驾驶
 * @param notice 上一操作的回执（没有时 `null`）
 * @param previewTarget 仅瞄准的目标名，不占用航点和动作列表
 * @param canStart 开始按钮是否可点（有航线或瞄准目标，且飞行状态允许）
 * @param canStop 停止按钮是否可点（正在跑）
 * @param driveStatus 屏底「当前状态」一行（含自动起降三态）
 */
data class ConsoleAutopilotPage(
    val stops: List<String>,
    val currentIndex: Int,
    val running: Boolean,
    val notice: String?,
    val canStart: Boolean,
    val canStop: Boolean,
    val driveStatus: ConsoleDriveStatus = ConsoleDriveStatus.MANUAL,
    val actions: List<String> = emptyList(),
    val skipped: Set<Int> = emptySet(),
    val remaining: String? = null,
    val phase: String = "",
    val previewTarget: String? = null,
    val travelPhase: String? = null,
) {
    val focus: Int get() = currentIndex.coerceIn(0, stops.lastIndex.coerceAtLeast(0))
    val visibleStops: IntRange get() {
        val start = (focus - 1).coerceIn(0, (stops.size - 4).coerceAtLeast(0))
        return start until minOf(stops.size, start + 4)
    }

    val phaseText: String get() = when {
        previewTarget != null -> "瞄准"
        !running -> "航线"
        travelPhase != null -> travelPhase
        phase == "DESCENDING" -> "降落中"
        phase == "TAKING_OFF" -> "起飞中"
        phase == "WAITING_SITE" -> "检查落点"
        else -> "前往"
    }
}

/**
 * 附着屏这一帧要画的内容。
 *
 * @param tab 当前标签页
 * @param info 信息页
 * @param navigation 定位页
 * @param autopilot 自动驾驶页
 * @param surfaceButton 右下角起降按钮；`null` = 飞船不在天体世界（按钮整个不画）
 */
data class ConsoleScreenPage(
    val tab: ConsoleScreenTab = ConsoleScreenTab.INFO,
    val info: ConsoleInfoPage,
    val navigation: ConsoleNavigationPage,
    val autopilot: ConsoleAutopilotPage,
    val surfaceButton: ConsoleSurfaceButton? = null,
)

/**
 * 屏底状态行的**判定**（纯函数，JVM 可测）。
 *
 * 优先级就是"越具体越靠前"：起飞流程 > 自动降落 > 已停靠 > 航线自动驾驶 > 手动。
 * 停靠与航线同时成立时写「已降落」—— 玩家此刻最需要知道的是"我落下来了"，
 * 而不是"航线还在跑"（航线的下一段是起飞，按了才会发生）。
 *
 * @param autopilotRunning 航线是否在跑
 * @param approaching 是否正在自动降落（摆平 / 扫描 / 下降；**不含**停靠与起飞）
 * @param docked 是否已停靠
 * @param takingOff 是否正在起飞爬升
 */
fun consoleDriveStatusOf(
    autopilotRunning: Boolean,
    approaching: Boolean,
    docked: Boolean,
    takingOff: Boolean,
): ConsoleDriveStatus =
    when {
        takingOff -> ConsoleDriveStatus.AUTOPILOT_TAKEOFF
        approaching -> ConsoleDriveStatus.AUTOPILOT_LANDING
        docked -> ConsoleDriveStatus.LANDED
        autopilotRunning -> ConsoleDriveStatus.AUTOPILOT
        else -> ConsoleDriveStatus.MANUAL
    }

/**
 * 右下角起降按钮的**判定**（纯函数，JVM 可测）。
 *
 * | 前提 | 结果 |
 * | --- | --- |
 * | 不在天体世界 | `null`（不画按钮） |
 * | 已停靠 / 正在起飞 | 「起飞」；停靠时可点，起飞流程中置灰 |
 * | 其余（在天体世界里飞） | 「降落」；满足降落条件时可点 |
 *
 * @param inCelestialWorld 飞船是否在天体世界里（下方有**允许降落**的天体地形）
 * @param docked 是否已停靠 5 m
 * @param takingOff 是否正在起飞爬升（流程中置灰，防重复点击）
 * @param canLand 是否满足降落条件（地形判定 `READY`、且没在下降、没停靠）
 * @param guideEnabled 平板设置里的「开启操作引导」
 * @param takeoffQuiet 是否还在「起飞完成后的静默期」（见 [TAKEOFF_GUIDE_QUIET_MS]）。
 *   只压掉慢闪，**不影响**可点性与绿色 / 置灰 —— 静默期里按钮照样能按。
 */
fun consoleSurfaceButtonOf(
    inCelestialWorld: Boolean,
    docked: Boolean,
    takingOff: Boolean,
    canLand: Boolean,
    guideEnabled: Boolean,
    takeoffQuiet: Boolean = false,
): ConsoleSurfaceButton? {
    if (!inCelestialWorld) return null
    val action = if (docked || takingOff) ConsoleSurfaceAction.TAKEOFF else ConsoleSurfaceAction.LAND
    val enabled =
        when (action) {
            ConsoleSurfaceAction.TAKEOFF -> docked && !takingOff
            ConsoleSurfaceAction.LAND -> canLand
        }
    return ConsoleSurfaceButton(
        action = action,
        enabled = enabled,
        guide = enabled && guideEnabled && !takeoffQuiet,
    )
}

/**
 * 起飞完成后的引导**静默期**：这段时间里「降落」按钮已经是绿色可点，但**先不闪**
 * （用户 2026-12-05 定：否则刚起飞 100 m 就被催着降落，读起来像警告）。
 *
 * 6000 ms 的依据：起飞剖面从 5 m 爬到 100 m 约 4 s，玩家还需要 1–2 s 确认"我在飞了"；
 * 短于 4 s 会与爬升过程重叠、长于 8 s 又会让第一次真的可以降落时错过提醒。
 * 静默期结束后按普通规则慢闪；静默期内再点一次「降落」照样生效（只是不闪）。
 */
const val TAKEOFF_GUIDE_QUIET_MS: Long = 6_000L

/**
 * 静默期判定（纯函数）：起飞完成时刻起 [TAKEOFF_GUIDE_QUIET_MS] 内为 `true`。
 *
 * @param elapsedSinceTakeoffCompletionMs 距起飞完成的毫秒数；`null` = 没有刚完成的起飞
 * @return 还在静默期返回 `true`；负值（时钟回拨 / 未完成）按"不在静默期"处理
 */
fun takeoffGuideQuiet(elapsedSinceTakeoffCompletionMs: Long?): Boolean =
    elapsedSinceTakeoffCompletionMs != null &&
        elapsedSinceTakeoffCompletionMs in 0 until TAKEOFF_GUIDE_QUIET_MS

/**
 * 「驾驶」**标签**这一帧是否需要慢闪（玩家不在该页时的提醒）。
 *
 * 三个条件缺一不可：引导开着、按钮此刻可点、当前不在自动驾驶页。
 * 已经在那一页时标签保持常态 —— 提醒的目的已经达到。
 */
fun ConsoleScreenPage.autopilotTabHint(): Boolean =
    tab != ConsoleScreenTab.AUTOPILOT && surfaceButton?.guide == true

/**
 * 「驾驶」页里的**起降按钮**这一帧是否需要慢闪。
 *
 * 与 [autopilotTabHint] 互补：在页内看按钮闪，不在页内看标签闪，同一时刻只有一处闪。
 */
fun ConsoleScreenPage.surfaceButtonHint(): Boolean = surfaceButton?.guide == true

/**
 * 行星轨道在示意图里的**显示半径比例**。
 *
 * 直接按 `a / a_outer` 画会让内行星全挤在圆心几个像素里（水星 0.39 AU vs 海王星 30 AU）。
 * 取平方根是折中：近处轨道仍分得开，远处轨道也不会全叠在外圈。
 *
 * @param orbitRadiusAu 该行星的轨道半长轴（AU）
 * @param outermostAu 本系最外行星的轨道半长轴（AU）；非正时返回 0
 * @return 0..1 的显示比例
 */
fun consoleNavOrbitFraction(orbitRadiusAu: Double, outermostAu: Double): Float {
    if (!(outermostAu > 0.0) || !orbitRadiusAu.isFinite() || orbitRadiusAu <= 0.0) return 0f
    return sqrt((orbitRadiusAu / outermostAu).coerceIn(0.0, 1.0)).toFloat()
}
