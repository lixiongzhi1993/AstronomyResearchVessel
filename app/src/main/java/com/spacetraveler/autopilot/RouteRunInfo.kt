package com.spacetraveler.autopilot

/**
 * 航线执行状态的**只读快照**，给平板导航页订阅。
 *
 * ## 为什么不是把 [RouteRunner] 直接交给界面
 *
 * `RouteRunner` 是可变的阶段机（写权限只在自动驾驶侧），界面若直接读它的字段，
 * 既不能触发重组，也容易顺手写出"界面改阶段"的反向依赖。这里在每帧末尾抽一份
 * 不可变快照发布出去：相等就不触发重组，界面只消费数值与已格式化文本。
 *
 * ## 字段口径
 *
 * - [running] 与 [finished] 互斥：`running = false, finished = false` 表示"没有航线"；
 * - [waypointNumber] 是**人读的序号**（从 1 开始），走完时等于总数；
 * - [currentIndex] 是**草稿下标**（从 0 开始），没有在跑时是 `-1`；
 * - [skippedWaypointIndices] 与 [currentIndex] 同一套下标，界面用它标「已跳过」。
 *
 * @param running 是否正在执行（已结束 / 从未启动都是 `false`）
 * @param finished 是否已经走到终点（空航线的启动也算结束）
 * @param phaseLabel 执行阶段名（直接用 [RouteRunPhase] 的枚举名，与日志同源）
 * @param waypointNumber 当前人读序号（1 起）；结束 / 未启动时按 [waypointCount] 或 0
 * @param waypointCount 本航线航点总数
 * @param skippedCount 已跳过的航点数
 * @param lastSkipBodyLabel 最近一次跳过的天体标签；没有跳过时 `null`
 * @param lastSkipReason 最近一次跳过的原因（与 [lastSkipBodyLabel] 成对出现）
 * @param abortReason 提前结束原因（如 [RouteSkipReason.TAKEOFF_TIMEOUT]）；正常走完或还在跑时 `null`
 * @param currentIndex 当前航点下标（0 起）；没有在跑时 `-1`
 * @param skippedWaypointIndices 已跳过航点的下标集合
 *
 * ## 为什么不再是拼好的 `lastSkipText` / `abortText`
 *
 * 「天体:原因」这句话有两个用途：界面显示（随界面语言）与日志（恒中文）。
 * 若快照里存成中文串，英文界面就只能显示中文，或者让界面去拆字符串 —— 两者都不行。
 * 这里只留**结构化字段**，措辞由 `ReadoutTexts.routeSkipReason` 渲染。
 */
data class RouteRunInfo(
    val running: Boolean = false,
    val finished: Boolean = false,
    val phaseLabel: String = RouteRunPhase.IDLE.name,
    val waypointNumber: Int = 0,
    val waypointCount: Int = 0,
    val skippedCount: Int = 0,
    val lastSkipBodyLabel: String? = null,
    val lastSkipReason: RouteSkipReason? = null,
    val abortReason: RouteSkipReason? = null,
    val currentIndex: Int = -1,
    val skippedWaypointIndices: Set<Int> = emptySet(),
) {

    /**
     * 某个草稿下标在界面上要标什么状态。
     *
     * 判定只写一次：平板行与 HUD 各自用 `when (index == currentIndex)` 重写，
     * 就会出现"平板说当前、HUD 说已跳过"这类不一致。
     *
     * @param waypointIndex 草稿下标（0 起）
     * @return [RouteRowState.CURRENT] / [RouteRowState.SKIPPED]；没有特殊状态时 `null`
     */
    fun stateOf(waypointIndex: Int): RouteRowState? =
        when {
            waypointIndex in skippedWaypointIndices -> RouteRowState.SKIPPED
            running && waypointIndex == currentIndex -> RouteRowState.CURRENT
            else -> null
        }
}

/**
 * 航线区一行的状态（语义，不是措辞）。
 *
 * 为什么不是字符串：界面要按状态选颜色（当前 = 强调色、已跳过 = 警告色），
 * 用 `stateText == "当前"` 判断会让英文界面永远判不中。
 */
enum class RouteRowState {

    /** 正在飞的那一站。 */
    CURRENT,

    /** 该站被跳过（原因见 [RouteRunInfo.lastSkipReason]）。 */
    SKIPPED,
}

/**
 * 从执行器抽一份快照；`null` = 没有航线在跑。
 *
 * @param director 当前航线执行器；`null` = 玩家还没启动过 / 已经停止
 * @return 不可变快照（相等即可跳过重组）
 */
fun routeRunInfoOf(director: RouteDirector?): RouteRunInfo = routeRunInfoOf(director?.runner)

/**
 * 从阶段机抽一份快照（`routeRunInfoOf(director)` 的底层实现，也供 JVM 单测直接喂假 runners）。
 *
 * 只读 [RouteRunner] 的公开只读属性，不推进任何状态 —— 因此可以在帧循环里每帧调用。
 *
 * @param runner 航线阶段机；`null` = 没有航线
 * @return 不可变快照
 */
fun routeRunInfoOf(runner: RouteRunner?): RouteRunInfo {
    if (runner == null) return RouteRunInfo()
    val finished = runner.isFinished
    val skipped = runner.skippedWaypoints
    val lastSkip = skipped.lastOrNull()
    return RouteRunInfo(
        running = !finished,
        finished = finished,
        phaseLabel = runner.phase.name,
        waypointNumber = if (finished) runner.waypointCount else runner.currentIndex + 1,
        waypointCount = runner.waypointCount,
        skippedCount = skipped.size,
        lastSkipBodyLabel = lastSkip?.bodyLabel,
        lastSkipReason = lastSkip?.reason,
        abortReason = runner.abortReason,
        currentIndex = if (finished) -1 else runner.currentIndex,
        skippedWaypointIndices = skipped.mapTo(LinkedHashSet()) { it.waypointIndex },
    )
}
