package com.spacetraveler.autopilot

/**
 * 航点被跳过的原因（2026-11-20 拍板：失败一律「跳过下一点」，不原地等待）。
 *
 * 记录原因只为两件事：HUD / 日志能说清为什么没去，以及复盘时能区分"设计如此"与"真出故障"。
 *
 * @param label 人读原因（中文短语），直接进 HUD / 日志，不在界面层再翻译一次
 */
enum class RouteSkipReason(val label: String) {

    /** 目标按规定不可降落（例如本轮之外的致密天体口径未定）。 */
    NOT_LANDABLE("目标不可降落"),

    /** 气巨的云顶挡住了下降（云顶接触面还没做出来时的兜底）。 */
    CLOUD_DECK_BLOCKED("被云顶拦住"),

    /** 落点落在逃逸锥 / 干扰范围内，无法稳定停靠。 */
    ESCAPE_CONE("逃逸锥干扰"),

    /** 200 m 扫描段超时仍没找到合格落点（§2.2 的 N 秒）。 */
    SCAN_TIMEOUT("扫描超时"),

    /**
     * 到不了该航点：导航意图被拒，或等待"已到航点上空"超时。
     *
     * 2026-11-22 起存在，是因为航线不再摆位：没有系内巡航控制器时（A2 未做）
     * 航点必然超时。**这个原因出现不代表实现坏了**，它说明"这一段还没接上推进者"。
     */
    UNREACHABLE("航点不可达"),

    /**
     * 产品的地表接近流程被取消，且没有上报具体原因。
     *
     * A4 之前的临时口径：产品 `cancel` 只给"取消了"，不给"为什么"。
     * 不许把它记成 [SCAN_TIMEOUT]——那是编造原因（审查 #14 的同一类错误）。
     */
    APPROACH_ABORTED("接近已取消"),

    /** 玩家手动跳过。 */
    MANUAL("玩家跳过"),

    /**
     * 下降段超时：产品的地表接近一直没报到停靠（A4）。
     *
     * 与 [SCAN_TIMEOUT] 分开：那个是产品自己扫了 60 s 没找到点、并给出了原因；
     * 这个是**航线这一侧**等不起了（产品可能卡在某个阶段没自报），由路线主动中止接近。
     * 把两者混成一个原因会让复盘时分不清"地形真的不能落"与"接近流程卡住"。
     */
    DESCENT_TIMEOUT("下降超时"),

    /**
     * 航线因为起飞超时而提前结束（A4）。
     *
     * 它**不是**航点被跳过：那一站已经成功停靠，只是离不开。记在
     * `RouteRunner.abortReason` 上，航线到此为止，不把已落地的航点标成"跳过"。
     */
    TAKEOFF_TIMEOUT("起飞超时"),

    /**
     * 产品明确拒绝了"开始地表接近"，且拒绝原因不可重试（A4）。
     *
     * 具体是哪一条（没有地形 / 没有飞行会话 / 已停靠）放在
     * `RouteEvent.detail` 里，这里只给"是产品拒的"这一层，**不许**改记成
     * [SCAN_TIMEOUT]（那是编造原因，审查 #14）。
     */
    LANDING_REJECTED("产品拒绝降落"),
}

/**
 * 一条"这个航点没停 / 没去"的记录。
 *
 * @param waypointIndex 航点序号（从 0 开始，与 [RoutePlan.waypoints] 对应）
 * @param bodyLabel 该航点的天体标签（复制一份，方便只带记录去打日志）
 * @param reason 跳过原因
 */
data class SkippedWaypoint(
    val waypointIndex: Int,
    val bodyLabel: String,
    val reason: RouteSkipReason,
)

/**
 * 航线执行的**游标**：现在飞到第几个航点、哪些航点被跳过、是否已经走完。
 *
 * 只有自动驾驶持有它的写权限（单一所有者，见 `modular-decoupling.mdc`）；
 * HUD / 平板只读 [currentIndex] / [isFinished] / [skippedWaypoints] 来显示。
 *
 * 它不知道飞船在哪、也不知道天体长什么样——位姿判定在适配层，
 * 所以这个类可以纯 JVM 单测。
 *
 * @param plan 初始航线（只读；[reset] 可以换成另一条）
 */
class RouteProgress(plan: RoutePlan = RoutePlan()) {

    /** 当前生效的航线。[reset] 会整体换掉它，外部只读。 */
    var plan: RoutePlan = plan
        private set

    /** 当前航点序号；等于 [RoutePlan.waypointCount] 表示航线已走完。 */
    var currentIndex: Int = 0
        private set

    /** 本次执行里被跳过的航点（按发生顺序）。 */
    private val skipped = ArrayList<SkippedWaypoint>()

    /** 只读快照，界面可直接遍历。 */
    val skippedWaypoints: List<SkippedWaypoint> get() = skipped.toList()

    /** 航线是否已经走完（没有航点也算走完：空航线一进来就是结束态）。 */
    val isFinished: Boolean get() = currentIndex >= plan.waypointCount

    /** 当前航点；走完时为 `null`。 */
    val current: RouteTarget? get() = plan.waypointAt(currentIndex)

    /**
     * 当前航点是不是**最后一个**。
     *
     * 用来判"在这个点降落 = 航线结束"（§2.5.1）：最后一个航点若是 [RouteAction.LAND]，
     * 落地即停，**不触发起飞**。
     */
    val isAtLastWaypoint: Boolean
        get() = !isFinished && currentIndex == plan.waypointCount - 1

    /**
     * 换一条航线（例如从路线记忆里读了另一条），游标与跳过记录清零。
     *
     * @param newPlan 新航线；默认沿用当前这条，等价于"从头再飞一遍"
     */
    /** 删除执行目标以外的站，保持游标指向同一航点，同步跳过记录的下标。 */
    internal fun removeOther(index: Int): Boolean {
        if (index !in plan.waypoints.indices || index == currentIndex || isFinished) return false
        plan = RouteDraft.of(plan).without(index).plan()
        if (index < currentIndex) currentIndex--
        skipped.removeAll { it.waypointIndex == index }
        skipped.indices.forEach { i ->
            val old = skipped[i]
            if (old.waypointIndex > index) skipped[i] = old.copy(waypointIndex = old.waypointIndex - 1)
        }
        return true
    }

    fun reset(newPlan: RoutePlan = plan) {
        plan = newPlan
        currentIndex = 0
        skipped.clear()
    }

    /**
     * 正常到达一个航点（落地停靠完成 / 不降落的航点已飞过）：前进一格。
     *
     * 已走完时调用无副作用（幂等），便于"到达事件重复派发"时不跳航点。
     */
    fun advance() {
        if (isFinished) return
        currentIndex += 1
    }

    /**
     * 跳过当前航点并前进一格，同时记下原因。
     *
     * 走完时调用无副作用（不写记录、不越界）。
     *
     * @param reason 跳过原因（枚举自带人读 label，不需要额外文案）
     */
    fun skip(reason: RouteSkipReason) {
        if (isFinished) return
        val target = current ?: return
        skipped += SkippedWaypoint(currentIndex, target.bodyLabel, reason)
        currentIndex += 1
    }
}
