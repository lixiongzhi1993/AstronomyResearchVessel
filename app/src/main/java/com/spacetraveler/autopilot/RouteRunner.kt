package com.spacetraveler.autopilot

/**
 * 航线执行的**阶段**（组合根据此决定本帧发什么意图、什么时候开始降落 / 起飞）。
 *
 * 阶段名只描述"航线执行器在等什么"，不复制 [SurfacePhase]：
 * 地表接近的细阶段仍由 [SurfaceApproach] 唯一持有，这里只关心它什么时候停靠 / 起飞到位。
 *
 * | 阶段 | 由谁推进到下一阶段 |
 * | --- | --- |
 * | [SEEKING] | 遥测报"已到航点上空"（[RouteRunner.noteArrived]）；超时则跳过该航点 |
 * | [WAITING_SITE] | 落点判定变 `READY` 且产品受理降落（[RouteRunner.noteLandingStarted]） |
 * | [DESCENDING] | 遥测报 `docked`（[RouteRunner.noteDocked]）；接近被取消则跳过 |
 * | [TAKING_OFF] | 地表阶段回到 `IDLE`（[RouteRunner.noteTakeoffFinished]） |
 * | [FINISHED] | 航线结束（最后一个 `LAND` 停靠即结束，不再起飞） |
 *
 * ## 2026-11-22 的语义变更
 *
 * 旧口径的 `NEED_PLACE` 表示"等组合根把船摆到航点上空"——那是**跳变**，违反
 * [`first-principles.mdc`](../../../../../../../.cursor/rules/first-principles.mdc) §四。
 * 现在改名为 [SEEKING]：航线只发导航意图、只读遥测，位置由飞控自己推进。
 */
enum class RouteRunPhase {

    /** 没有在跑航线。 */
    IDLE,

    /** 正在请求把船开到当前航点；**不摆位**，等遥测报"已到航点上空"。 */
    SEEKING,

    /** 已到航点上空，等脚下判定变成可降落。 */
    WAITING_SITE,

    /** 产品地表接近流程正在进行（APPROACH … DESCENT）。 */
    DESCENDING,

    /** 本航点已停靠，正在起飞去下一点。 */
    TAKING_OFF,

    /** 航线走完（或空航线）。 */
    FINISHED,
}

/**
 * 航线执行的**游标 + 阶段机**（纯逻辑，JVM 可测）。
 *
 * ## 它负责什么
 *
 * 只回答四个问题：当前是哪个航点、现在该等什么、停靠后要不要起飞、走完没有。
 * 它**不做**导航、不调 `SurfaceApproach`、不读 SDK —— 发意图与采集遥测都在
 * [RouteDirector]（组合根只负责把两者接起来）。
 *
 * ## 与 [RouteProgress] 的分工
 *
 * [RouteProgress] 是游标（第几个、跳过哪些）；本类在它之上加**执行阶段**。
 * 跳过只走 [RouteProgress.skip]，不在这里另存一份原因。
 *
 * ## 不实现的部分（2026-11-22 A1 范围）
 *
 * 航线**不再**通过摆位到达（调试摆位已从本路径移除）。
 * 真实系内 / 跨系巡航控制器属于 A2，未实现；在那之前 [SEEKING] 会因为
 * 没有推进者而超时，按拍板口径**跳过该航点**并记录原因——这是正确结果，不是缺陷。
 *
 * @param plan 初始航线；空航线一启动就 [RouteRunPhase.FINISHED]
 */
class RouteRunner(plan: RoutePlan = RoutePlan()) {

    /** 航点游标（第几个 / 跳过记录）。外部只读它，写权限在本类。 */
    private val progress = RouteProgress(plan)

    /** 当前执行阶段。 */
    var phase: RouteRunPhase = RouteRunPhase.IDLE
        private set

    /**
     * 在 [RouteRunPhase.WAITING_SITE] 里已经等了多少秒。
     *
     * 包括"脚下仍不可落"与"可落但产品拒绝了降落"两种等待：后者如果不计时，
     * 产品持续拒绝时航线永远不会超时（审查 #14 的形态）。
     */
    var siteWaitSeconds: Double = 0.0
        private set

    /** 当前航点；走完 / 未启动时为 `null`。 */
    val plan: RoutePlan get() = progress.plan
    internal fun removeOther(index: Int): Boolean = progress.removeOther(index)
    val current: RouteTarget? get() = progress.current

    /** 当前航点序号（0 起）；走完时等于航点总数。 */
    val currentIndex: Int get() = progress.currentIndex

    /** 航线总航点数。 */
    val waypointCount: Int get() = progress.plan.waypointCount

    /** 已跳过的航点（只读快照）。 */
    val skippedWaypoints: List<SkippedWaypoint> get() = progress.skippedWaypoints

    /**
     * 航线**提前结束**的原因；`null` = 正常走完 / 还在跑。
     *
     * 与 [skippedWaypoints] 分开记：起飞超时时那一站是**成功停靠**的，
     * 把它标成"跳过"会让复盘时分不清"没去成"与"到了但离不开"（A4 / 审查 #13）。
     */
    var abortReason: RouteSkipReason? = null
        private set

    /** 是否已经走完。 */
    val isFinished: Boolean get() = phase == RouteRunPhase.FINISHED

    /**
     * 启动航线。
     *
     * @return `true` = 有航点可飞并进入 [RouteRunPhase.SEEKING]；`false` = 空航线（直接结束）
     */
    fun start(): Boolean {
        siteWaitSeconds = 0.0
        abortReason = null
        if (progress.isFinished) {
            phase = RouteRunPhase.FINISHED
            return false
        }
        phase = RouteRunPhase.SEEKING
        return true
    }

    /**
     * 遥测确认"船已经在当前航点的天体上空、落点判定已生效"。
     *
     * 只接受从 [RouteRunPhase.SEEKING] 进入；其它阶段调用视为重复派发，直接忽略。
     */
    fun noteArrived() {
        if (phase != RouteRunPhase.SEEKING) return
        phase = RouteRunPhase.WAITING_SITE
        siteWaitSeconds = 0.0
    }

    /**
     * `FLYBY` 航点已到观测距离：**不进落点等待**，直接前进到下一个航点。
     *
     * 为什么不复用 [noteArrived] 再跳过落点：那会让状态机先进入
     * [RouteRunPhase.WAITING_SITE]，而这一段的含义是"脚下找可落点"——
     * 飞越航点根本不降落，多等 30 s 超时只会白烧时间并记一条假的 `NOT_LANDABLE`。
     *
     * 最后一个航点是 `FLYBY` 时航线直接结束（没有"再飞一段"的意图）。
     */
    fun noteFlybyPassed() {
        if (phase != RouteRunPhase.SEEKING) return
        progress.advance()
        phase = if (progress.isFinished) RouteRunPhase.FINISHED else RouteRunPhase.SEEKING
        siteWaitSeconds = 0.0
    }

    /**
     * 本帧的脚下条件是否已允许**请求**产品开始接近，并累计等待时间。
     *
     * **只表达"该不该请求"，不改阶段**：阶段要等产品真的受理之后才前进
     * （[noteLandingStarted]）。旧实现先改阶段再问产品，产品拒绝后既不重试也
     * 不改回来（审查 #14），所以这里把两件事拆开。
     *
     * 注意传入的是"能不能请求"，**不是"落点是否 READY"**：`SCAN` 段就是用来
     * 横向找可落点的，要求 READY 才能进会让 `SCAN` 永远不可达（审查 #12）。
     *
     * @param deltaSeconds 本帧时长（秒）；非有限或 ≤ 0 不推进计时
     * @param canRequestApproach 本帧是否具备请求前提（天体匹配 + 高度已知且在 200 m 内）
     * @return `true` = 本帧应请求产品入口开始降落（受理后调用 [noteLandingStarted]）
     */
    fun noteSiteAssessment(deltaSeconds: Double, canRequestApproach: Boolean): Boolean {
        if (phase != RouteRunPhase.WAITING_SITE) return false
        if (deltaSeconds.isFinite() && deltaSeconds > 0.0) siteWaitSeconds += deltaSeconds
        return canRequestApproach
    }

    /**
     * 产品已受理降落请求：进入 [RouteRunPhase.DESCENDING]。
     *
     * 只接受从 [RouteRunPhase.WAITING_SITE] 进入；其它阶段调用无副作用。
     */
    fun noteLandingStarted() {
        if (phase != RouteRunPhase.WAITING_SITE) return
        phase = RouteRunPhase.DESCENDING
        siteWaitSeconds = 0.0
    }

    /**
     * 等落点超时：跳过当前航点，按航线设计继续下一点。
     *
     * 已在别的阶段调用无副作用（避免"取消接近时又跳过一格"）。
     *
     * @param reason 跳过原因（枚举自带人读 label）
     */
    fun noteSiteTimeout(reason: RouteSkipReason) {
        if (phase != RouteRunPhase.WAITING_SITE) return
        progress.skip(reason)
        phase = if (progress.isFinished) RouteRunPhase.FINISHED else RouteRunPhase.SEEKING
        siteWaitSeconds = 0.0
    }

    /**
     * 当前航点已停靠（遥测 `docked`）。
     *
     * @return `true` = 还有下一个航点，应发起起飞；`false` = 这是最后一个航点，航线结束
     */
    fun noteDocked(): Boolean {
        if (phase != RouteRunPhase.DESCENDING) return false
        if (progress.isAtLastWaypoint) {
            phase = RouteRunPhase.FINISHED
            return false
        }
        phase = RouteRunPhase.TAKING_OFF
        return true
    }

    /**
     * 起飞到位（地表阶段回到 `IDLE`）：前进一个航点。
     *
     * 走完后进入 [RouteRunPhase.FINISHED]；否则回到 [RouteRunPhase.SEEKING]。
     */
    fun noteTakeoffFinished() {
        if (phase != RouteRunPhase.TAKING_OFF) return
        progress.advance()
        phase = if (progress.isFinished) RouteRunPhase.FINISHED else RouteRunPhase.SEEKING
    }

    /**
     * 到不了当前航点（导航意图被拒 / 等待到达超时）时跳过它。
     *
     * 与 [noteSiteTimeout] 分开是因为阶段不同：这里还没有"已到航点"，
     * 不能让状态机误以为可以开始落点判定。
     *
     * @param reason 跳过原因（默认用 [RouteSkipReason.UNREACHABLE]）
     */
    fun noteNavigationFailed(reason: RouteSkipReason) {
        if (phase != RouteRunPhase.SEEKING) return
        progress.skip(reason)
        phase = if (progress.isFinished) RouteRunPhase.FINISHED else RouteRunPhase.SEEKING
    }

    /**
     * 地表接近在中途被取消（扫描超时 / 目标地形丢失 / 玩家取消）。
     *
     * 产品 [SurfaceApproach] 的扫描超时会在命令里给 `skipReason`，组合根取消接近后
     * 阶段回到 `IDLE`；航线不能一直停在 [RouteRunPhase.DESCENDING]，所以由 [RouteDirector] 转告这里。
     * 按拍板口径**跳过当前航点**继续下一点，而不是整条航线作废。
     *
     * @param reason 跳过原因（产品给的原因直接转交，不另造一条）
     */
    fun noteDescentAborted(reason: RouteSkipReason) {
        if (phase != RouteRunPhase.DESCENDING) return
        progress.skip(reason)
        phase = if (progress.isFinished) RouteRunPhase.FINISHED else RouteRunPhase.SEEKING
    }

    /**
     * 下降段超时（**没有进展**，不是"总共太久"）：航线到此为止，不把该航点记成"跳过"。
     *
     * ## 为什么不像以前那样跳过继续下一点（BUG-0197）
     *
     * 跳过会把"这一站没落到"记成一次成功处理，航线报 `FINISHED`，而船还悬在空中 ——
     * 一份 `FINISHED + 跳过=1` 的读数与事实相反。航线是玩家"去这些点上落一下"的意图，
     * 其中一站落不下去就是整条意图失败：结束 + 记 [abortReason] 是唯一与事实一致的写法
     * （与 [noteTakeoffTimeout] 同一套口径）。
     *
     * 接近本身由 [RouteDirector] 在调用本方法**之前**中止（`abortLanding`），
     * 所以船会回到正常飞行，不是被丢在下降剖面里。
     *
     * @param reason 结束原因（通常是 [RouteSkipReason.DESCENT_TIMEOUT]）
     */
    fun noteDescentTimeout(reason: RouteSkipReason) {
        if (phase != RouteRunPhase.DESCENDING) return
        abortReason = reason
        phase = RouteRunPhase.FINISHED
        siteWaitSeconds = 0.0
    }

    /** 外部停止（`route stop`）：不再推进任何阶段。 */
    fun stop() {
        phase = RouteRunPhase.IDLE
        siteWaitSeconds = 0.0
    }

    /**
     * 起飞超时：航线到此为止，船仍停在该航点的 5 m。
     *
     * 为什么不跳过该航点：这一站已经成功停靠，跳过会把它记成"没去成"，
     * 与事实相反；而航线也不能继续（停靠态下导航意图会被闸拒绝）。
     * 结束 + 记录 [abortReason] 是唯一与事实一致的写法（A4 / 审查 #13）。
     *
     * @param reason 结束原因（通常是 [RouteSkipReason.TAKEOFF_TIMEOUT]）
     */
    fun noteTakeoffTimeout(reason: RouteSkipReason) {
        if (phase != RouteRunPhase.TAKING_OFF) return
        abortReason = reason
        phase = RouteRunPhase.FINISHED
        siteWaitSeconds = 0.0
    }
}
