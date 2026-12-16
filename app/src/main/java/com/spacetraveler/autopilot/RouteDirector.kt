package com.spacetraveler.autopilot

/**
 * 航线一帧里发生的事（结构化，不拼字符串）。
 *
 * 为什么不让执行器直接打日志：日志是宿主的事，而"发生了什么"要能在 JVM 里断言。
 * 宿主拿到事件列表后按 [kind] 决定日志级别与文案，测试只断言 [kind] / [reason]。
 *
 * @param waypointIndex 事件对应的航点序号（0 起）
 * @param waypointCount 航线总航点数（日志要打 `n/N`）
 * @param bodyLabel 该航点的天体标签
 * @param reason 只有 [RouteEventKind.SKIPPED] / [RouteEventKind.ROUTE_ABORTED] 有值
 * @param altitudeM 相关离地高度（米）；`NaN` = 与本事件无关或未知
 * @param detail 产品给的**具体**原因（人读，例如"脚下没有解析地形"）；没有就 `null`
 */
data class RouteEvent(
    val kind: RouteEventKind,
    val waypointIndex: Int,
    val waypointCount: Int,
    val bodyLabel: String,
    val reason: RouteSkipReason? = null,
    val altitudeM: Double = Double.NaN,
    val detail: String? = null,
) {

    /** 给人看的航点序号（1 起，与 `route status` 的 `n/N` 一致）。 */
    val waypointNumber: Int get() = waypointIndex + 1
}

/** [RouteEvent] 的种类。 */
enum class RouteEventKind {

    /** 已向导航接口发出"去这个航点"的意图（每个航点只发一次）。 */
    SEEKING,

    /** 导航接口拒绝了"去这个航点"的意图 → 该航点不可达。 */
    NAVIGATION_REJECTED,

    /** 遥测确认船已到航点上空，开始等落点判定。 */
    ARRIVED,

    /**
     * `FLYBY` 航点已到观测距离（不降落）。
     *
     * 与 [ARRIVED] 分开：后者后面跟着"找落点 → 下降"，而飞越航点到此为止，
     * 复盘时必须能一眼分清"到了但只是路过"与"到了要落"。
     */
    FLYBY_PASSED,

    /** 已请求产品开始地表接近，且产品受理。 */
    LANDING_REQUESTED,

    /** 产品拒绝了降落请求（同一航点只报一次，避免每帧刷屏）。 */
    LANDING_REJECTED,

    /** 已停靠，且航线还有下一点 → 已请求起飞。 */
    TAKE_OFF_REQUESTED,

    /** 起飞请求被产品拒绝。 */
    TAKE_OFF_REJECTED,

    /** 起飞到位，航线前进到下一点。 */
    TAKE_OFF_FINISHED,

    /** 当前航点被跳过（[RouteEvent.reason] 给出原因）。 */
    SKIPPED,

    /**
     * 航线**提前结束**，但当前航点没有失败（目前唯一来源：起飞超时）。
     *
     * 与 [SKIPPED] 分开：那一站已经停靠成功，只是离不开；把它记成"跳过"会与事实相反。
     */
    ROUTE_ABORTED,

    /** 航线结束（最后一点已停靠，或所有航点都被跳过）。 */
    FINISHED,
}

/**
 * **航线执行器的一帧驱动**：读遥测 → 推 [RouteRunner] 阶段 → 经 [ShipOperations] 发意图。
 *
 * ## 为什么单独一个类
 *
 * 这段逻辑原来写在 1.4 万行的组合根里（`advanceRoute`），任何分支都没有测试，
 * 接错也不会变红（审查 §3.2 的"测试缺口"）。搬出来之后：
 *
 * - 它只认识 [ShipOperations] 与 [RouteRunner]，**不认识**宿主、SDK、船位；
 * - 用一个假实现就能在 JVM 里跑完整条航线的失败路径；
 * - 组合根只剩"构造遥测 + 构造消费者"两件事。
 *
 * ## 它绝对不做什么
 *
 * - **不摆位**：没有调试摆位入口、没有 `setPosition`。位置只能由飞控自己推进。
 * - **不猜时序**：不用 `delay()`；等待一律以遥测为准，超时只用来结束等待。
 * - **不伪造成功**：产品拒绝降落 / 起飞就如实上报，不把阶段改回去假装没发生。
 *
 * @param runner 阶段机（游标与跳过记录的唯一所有者）
 * @param ship 飞船操作接口（唯一通道；通常外面还套着 [DockedShipOperations]）
 * @param seekTimeoutSeconds 等"已到航点上空"的上限（秒）
 * @param siteTimeoutSeconds 等"脚下可请求 + 产品受理"的上限（秒）
 * @param descentTimeoutSeconds 等"产品报停靠"的**无进展**上限（秒）；超时即中止接近并结束航线
 * @param takeoffTimeoutSeconds 等"起飞到位"的上限（秒）；超时即结束航线（那一站已停靠成功）
 */
class RouteDirector(
    val runner: RouteRunner,
    private val ship: ShipOperations,
    private val seekTimeoutSeconds: Double = DEFAULT_SEEK_TIMEOUT_SECONDS,
    private val siteTimeoutSeconds: Double = DEFAULT_SITE_TIMEOUT_SECONDS,
    private val descentTimeoutSeconds: Double = DEFAULT_DESCENT_TIMEOUT_SECONDS,
    private val takeoffTimeoutSeconds: Double = DEFAULT_TAKEOFF_TIMEOUT_SECONDS,
) {

    /** 当前航点已经等"到达"多少秒（只用于超时，不推进任何运动）。 */
    private var seekElapsedSeconds: Double = 0.0

    /**
     * 本航点已经见过的**最近**球心距（AU）；`+Inf` = 还没有有效读数。
     *
     * 进展判据用它：距离比它再缩 [SEEK_PROGRESS_FRACTION] 就清零等待计时。
     * 不记录"历史最好"而是记录"上一次清零时的值"，是为了让"来回晃但不靠近"
     * 也能在窗口用完后被判为没有进展。
     */
    private var seekProgressDistanceAu: Double = Double.POSITIVE_INFINITY

    /** 已为哪个航点发过"去这里"的意图；`-1` = 本段还没发。 */
    private var approachRequestedForIndex: Int = -1

    /** 已为哪个航点报过"降落被拒"；避免产品持续拒绝时每帧一行日志。 */
    private var landingRejectionReportedForIndex: Int = -1

    /** 当前航点已经重试了几次降落请求（[MAX_LANDING_REQUEST_RETRIES] 用完后不再重试）。 */
    private var landingRetriesForIndex: Int = 0

    /** 产品最近一次拒绝 / 暂不可请求的**具体**原因；超时跳过时原样记进事件。 */
    private var lastLandingRejectReason: LandingRejectReason? = null

    /** 当前航点已经在 [RouteRunPhase.DESCENDING] 里**没有进展**地等了多少秒。 */
    private var descentElapsedSeconds: Double = 0.0

    /**
     * 下降段"上一次判定为有进展"时的落点横距（米）；`+Inf` = 还没有有效读数。
     *
     * 与 [seekProgressDistanceAu] 同一套方法：横距比它再缩 [DESCENT_PROGRESS_FRACTION]
     * 就把无进展计时清零。这样超时的含义是"产品卡住了"，而不是"这段路本来就要走很久"——
     * 低空对准 2 190 km 时要 274 s，旧口径的 240 s 总时长会把正常航段判成卡住（BUG-0197）。
     */
    private var descentProgressErrorM: Double = Double.POSITIVE_INFINITY

    /** 当前航点已经在 [RouteRunPhase.TAKING_OFF] 里等了多少秒。 */
    private var takeoffElapsedSeconds: Double = 0.0

    /** 当前阶段（转发 [RouteRunner.phase]，方便宿主少读一层）。 */
    val phase: RouteRunPhase get() = runner.phase

    /**
     * 启动航线并清空本类的计时状态。
     *
     * @return `true` = 有航点可飞；`false` = 空航线（直接 [RouteRunPhase.FINISHED]）
     */
    fun start(): Boolean {
        seekElapsedSeconds = 0.0
        seekProgressDistanceAu = Double.POSITIVE_INFINITY
        approachRequestedForIndex = -1
        landingRejectionReportedForIndex = -1
        landingRetriesForIndex = 0
        lastLandingRejectReason = null
        descentElapsedSeconds = 0.0
        descentProgressErrorM = Double.POSITIVE_INFINITY
        takeoffElapsedSeconds = 0.0
        return runner.start()
    }

    /**
     * 停止航线：不再发任何意图，并取消未完成的导航请求。
     *
     * 已经停靠时不自动起飞（解锁只有产品入口），与 `route stop` 的既有口径一致。
     */
    fun removeOther(index: Int): Boolean {
        if (!runner.removeOther(index)) return false
        if (index < approachRequestedForIndex) approachRequestedForIndex--
        if (index < landingRejectionReportedForIndex) landingRejectionReportedForIndex--
        return true
    }

    fun stop() {
        runner.stop()
        ship.cancelWaypointApproach()
        seekElapsedSeconds = 0.0
        seekProgressDistanceAu = Double.POSITIVE_INFINITY
        approachRequestedForIndex = -1
        landingRejectionReportedForIndex = -1
        landingRetriesForIndex = 0
        lastLandingRejectReason = null
        descentElapsedSeconds = 0.0
        descentProgressErrorM = Double.POSITIVE_INFINITY
        takeoffElapsedSeconds = 0.0
    }

    /**
     * 推进一帧。
     *
     * @param deltaSeconds 本帧秒数（`0` / 非有限值只做状态判定，不推进计时）
     * @return 本帧发生的事件（按发生顺序；没有事件时为空列表）
     */
    fun advance(deltaSeconds: Float): List<RouteEvent> {
        val telemetry = ship.readTelemetry()
        val dt =
            if (deltaSeconds.isFinite() && deltaSeconds > 0f) deltaSeconds.toDouble() else 0.0
        val events = ArrayList<RouteEvent>(2)
        when (runner.phase) {
            RouteRunPhase.IDLE, RouteRunPhase.FINISHED -> Unit
            RouteRunPhase.SEEKING -> seek(telemetry, dt, events)
            RouteRunPhase.WAITING_SITE -> waitForLandingSite(telemetry, dt, events)
            RouteRunPhase.DESCENDING -> waitForDock(telemetry, dt, events)
            RouteRunPhase.TAKING_OFF -> waitForTakeoff(telemetry, dt, events)
        }
        return events
    }

    /**
     * 产品层在接近中途**主动放弃**并给出了原因（目前唯一来源：`SurfaceApproach` 扫描超时）。
     *
     * 与 [advance] 里的"阶段变回 `IDLE`"分支分开：那条只能记一个笼统的
     * [RouteSkipReason.APPROACH_ABORTED]，因为产品没给原因；这里把产品给的原因原样记下
     * （审查 #14：原因被错记成 `SCAN_TIMEOUT` / 被吞掉，复盘时分不清"扫不到"与"被取消"）。
     *
     * 只有在 [RouteRunPhase.DESCENDING] 调用才生效；其它阶段返回 `null`（不重复跳过）。
     *
     * @param reason 产品给的原因（枚举自带人读 label）
     * @return 生成的事件；没有生效时为 `null`
     */
    fun noteProductAbort(reason: RouteSkipReason): RouteEvent? {
        if (runner.phase != RouteRunPhase.DESCENDING) return null
        val target = runner.current ?: return null
        val index = runner.currentIndex
        runner.noteDescentAborted(reason)
        descentElapsedSeconds = 0.0
        return event(RouteEventKind.SKIPPED, target, index, reason)
    }

    /**
     * [RouteRunPhase.SEEKING]：发一次导航意图，然后只等遥测报"已到"。
     *
     * 导航意图的消费者（A2 的系内超巡控制器）负责真正把船开过去；
     * 本类不关心它怎么飞，只关心"到没到 / 拒绝没拒绝"。
     */
    private fun seek(telemetry: ShipTelemetry, deltaSeconds: Double, events: MutableList<RouteEvent>) {
        val target = runner.current ?: return
        val index = runner.currentIndex
        if (approachRequestedForIndex != index) {
            approachRequestedForIndex = index
            // 换了航点：距离基线、降落重试计数与上次拒绝原因都不再适用。
            seekElapsedSeconds = 0.0
            seekProgressDistanceAu = Double.POSITIVE_INFINITY
            landingRetriesForIndex = 0
            landingRejectionReportedForIndex = -1
            lastLandingRejectReason = null
            if (ship.requestWaypointApproach(target.toShipWaypoint())) {
                events += event(RouteEventKind.SEEKING, target, index)
            } else {
                events += event(RouteEventKind.NAVIGATION_REJECTED, target, index)
                runner.noteNavigationFailed(RouteSkipReason.UNREACHABLE)
                events += event(RouteEventKind.SKIPPED, target, index, RouteSkipReason.UNREACHABLE)
                seekElapsedSeconds = 0.0
                return
            }
        }
        if (isAtWaypoint(telemetry, target)) {
            if (target.action == RouteAction.FLYBY) {
                // 飞越航点：不找落点、不下降，记一条 `FLYBY_PASSED` 就前进。
                runner.noteFlybyPassed()
                events += event(RouteEventKind.FLYBY_PASSED, target, index, altitudeM = telemetry.altitudeM)
                seekElapsedSeconds = 0.0
                seekProgressDistanceAu = Double.POSITIVE_INFINITY
                if (runner.phase == RouteRunPhase.FINISHED) {
                    events += event(RouteEventKind.FINISHED, target, index)
                }
                return
            }
            runner.noteArrived()
            events += event(RouteEventKind.ARRIVED, target, index, altitudeM = telemetry.altitudeM)
            seekElapsedSeconds = 0.0
            seekProgressDistanceAu = Double.POSITIVE_INFINITY
            return
        }
        // 进展判据：球心距比"上次清零时的值"再缩 [SEEK_PROGRESS_FRACTION] 就清零计时。
        // 于是 [seekTimeoutSeconds] 是"多久没有进展"而不是"这一段总共允许多久"：
        // 接近走廊把闭合速度压到 `距离 ÷ 10 s`，2 AU 的航点光指数逼近就要 130 s 以上，
        // 用总时长当判据会在正常航段上误跳（A2 模拟器实测单段 159 s，余量只有 21 s）。
        val distanceAu = telemetry.targetDistanceAu
        if (distanceAu.isFinite() && distanceAu > 0.0) {
            if (!seekProgressDistanceAu.isFinite() ||
                distanceAu < seekProgressDistanceAu * (1.0 - SEEK_PROGRESS_FRACTION)
            ) {
                seekProgressDistanceAu = distanceAu
                seekElapsedSeconds = 0.0
            }
        }
        seekElapsedSeconds += deltaSeconds
        if (seekElapsedSeconds >= seekTimeoutSeconds) {
            runner.noteNavigationFailed(RouteSkipReason.UNREACHABLE)
            events += event(RouteEventKind.SKIPPED, target, index, RouteSkipReason.UNREACHABLE)
            seekElapsedSeconds = 0.0
            seekProgressDistanceAu = Double.POSITIVE_INFINITY
            approachRequestedForIndex = -1
        }
    }

    /**
     * "已到航点上空"的判据。
     *
     * 两个来源，取或：
     * 1. **导航消费者报到达**（A2 起的主路径）：[ShipTelemetry.arrivedBodyLabel] 由宿主在
     *    "目标天体已经把自己逼出超巡"（进入接近壳）那一帧写一次。它比高度判据早，
     *    因为地表接近的 `APPROACH` 段本来就从任意高度往下走
     *    （300 km 量级到 200 m 由 `ReactionSpeedLaw` 给出约 60 s 的连续下降）。
     * 2. **落点判定 + 高度**（A1 的旧判据，保留作兜底）：`siteBodyLabel` 匹配且离地 ≤ 200 m。
     *    调试摆位（`land 150 2`）与没有导航消费者的路线仍走这一条。
     *
     * @param telemetry 本帧遥测
     * @param target 当前航点
     */
    private fun isAtWaypoint(telemetry: ShipTelemetry, target: RouteTarget): Boolean {
        if (telemetry.arrivedBodyLabel == target.bodyLabel) return true
        return telemetry.siteBodyLabel == target.bodyLabel &&
            telemetry.altitudeM.isFinite() &&
            telemetry.altitudeM <= MAX_WAYPOINT_ALTITUDE_M
    }

    /**
     * [RouteRunPhase.WAITING_SITE]：请求产品开始接近，受理后进入下降。
     *
     * 判据是"能不能**请求**"，不是"落点是否 READY"（审查 #12）：`SCAN` 段就是
     * 用来横向找可落点的，要求先 READY 才能进会让它永远不可达。
     *
     * 产品给出三态回答（[LandingAttempt]）：
     * - 受理 → 前进；`Retryable` → 保持阶段继续等；`Rejected` → **重试一次**，
     *   第二次仍拒绝就记下**产品给的具体原因**并跳过（不编成 `SCAN_TIMEOUT`，审查 #14）。
     */
    private fun waitForLandingSite(
        telemetry: ShipTelemetry,
        deltaSeconds: Double,
        events: MutableList<RouteEvent>,
    ) {
        val target = runner.current ?: return
        val index = runner.currentIndex
        // 能不能开始由**产品**回答：本类只把请求送进去，用三态回答决定下一步。
        // 改前用"判定是否 READY / 高度 ≤ 200 m"当闸，结果是产品永不给原因、
        // `SCAN` 永远不可达（审查 #12 / #14）。
        val shouldRequest = runner.noteSiteAssessment(deltaSeconds, canRequestApproach = true)
        if (shouldRequest) {
            when (val attempt = ship.requestLanding()) {
                is LandingAttempt.Accepted -> {
                    runner.noteLandingStarted()
                    landingRejectionReportedForIndex = -1
                    landingRetriesForIndex = 0
                    lastLandingRejectReason = null
                    descentElapsedSeconds = 0.0
                    descentProgressErrorM = Double.POSITIVE_INFINITY
                    events +=
                        event(
                            RouteEventKind.LANDING_REQUESTED,
                            target,
                            index,
                            altitudeM = telemetry.altitudeM,
                        )
                    return
                }
                is LandingAttempt.Retryable -> {
                    lastLandingRejectReason = attempt.reason
                    if (landingRejectionReportedForIndex != index) {
                        landingRejectionReportedForIndex = index
                        events +=
                            event(
                                RouteEventKind.LANDING_REJECTED,
                                target,
                                index,
                                detail = attempt.reason.label,
                            )
                    }
                }
                is LandingAttempt.Rejected -> {
                    lastLandingRejectReason = attempt.reason
                    if (landingRejectionReportedForIndex != index) {
                        landingRejectionReportedForIndex = index
                        events +=
                            event(
                                RouteEventKind.LANDING_REJECTED,
                                target,
                                index,
                                detail = attempt.reason.label,
                            )
                    }
                    // 重试一次：产品有时第一帧还没备好（例如评估刚过期）。
                    if (landingRetriesForIndex < MAX_LANDING_REQUEST_RETRIES) {
                        landingRetriesForIndex++
                        return
                    }
                    runner.noteSiteTimeout(RouteSkipReason.LANDING_REJECTED)
                    events +=
                        event(
                            RouteEventKind.SKIPPED,
                            target,
                            index,
                            RouteSkipReason.LANDING_REJECTED,
                            detail = attempt.reason.label,
                        )
                    return
                }
            }
        }
        // 走到这里说明还在等（产品回可重试 / 本帧不请求）：超时判断必须放在这里，
        // 否则"产品一直回下一帧再试"会让 30 s 上限永远不触发（那正是审查 #14 的形态）。
        if (runner.siteWaitSeconds >= siteTimeoutSeconds) {
            // 产品给过的原因一并记下，复盘时能区分"没地形"与"没评估"。
            runner.noteSiteTimeout(RouteSkipReason.NOT_LANDABLE)
            events +=
                event(
                    RouteEventKind.SKIPPED,
                    target,
                    index,
                    RouteSkipReason.NOT_LANDABLE,
                    detail = lastLandingRejectReason?.label,
                )
        }
    }

    /**
     * [RouteRunPhase.DESCENDING]：等产品报停靠；接近被取消或超时则跳过该航点。
     *
     * 超时是 A4 补的（审查 #13）：改前这一阶段没有任何上限，产品卡住时航线永久挂起。
     * 超时后要**先中止接近**再跳过，否则船会停在半途而航线已经去下一个航点。
     */
    private fun waitForDock(
        telemetry: ShipTelemetry,
        deltaSeconds: Double,
        events: MutableList<RouteEvent>,
    ) {
        val target = runner.current ?: return
        val index = runner.currentIndex
        if (telemetry.docked) {
            if (runner.noteDocked()) {
                takeoffElapsedSeconds = 0.0
                if (ship.requestTakeoff()) {
                    events += event(RouteEventKind.TAKE_OFF_REQUESTED, target, index)
                } else {
                    events += event(RouteEventKind.TAKE_OFF_REJECTED, target, index)
                }
            } else {
                events += event(RouteEventKind.FINISHED, target, index)
            }
            return
        }
        if (telemetry.surfacePhase == SurfacePhase.IDLE) {
            // 产品把接近取消了，但不给原因（A4 之前）。不许编成 SCAN_TIMEOUT。
            runner.noteDescentAborted(RouteSkipReason.APPROACH_ABORTED)
            events += event(RouteEventKind.SKIPPED, target, index, RouteSkipReason.APPROACH_ABORTED)
            return
        }
        // 进展判据（BUG-0197）：横距再缩 [DESCENT_PROGRESS_FRACTION] 就清零无进展计时。
        // 低空对准的绝对时长由"横距 ÷ 扫掠上限"决定，可以远超一个固定总时长；
        // 但**卡住**（产品停在某一段不动）仍然必须能被这个上限抓到。
        val alignErrorM = telemetry.alignErrorM
        if (alignErrorM.isFinite() && alignErrorM > 0.0) {
            if (!descentProgressErrorM.isFinite() ||
                alignErrorM < descentProgressErrorM * (1.0 - DESCENT_PROGRESS_FRACTION)
            ) {
                descentProgressErrorM = alignErrorM
                descentElapsedSeconds = 0.0
            }
        }
        descentElapsedSeconds += deltaSeconds
        if (descentElapsedSeconds >= descentTimeoutSeconds) {
            // 先中止接近再结束航线：否则船会停在下降剖面里，而航线已经报"结束"。
            ship.abortLanding()
            // **不跳过**：这一站确实没落到，航线也不该假装还有下一步可走（BUG-0197）。
            runner.noteDescentTimeout(RouteSkipReason.DESCENT_TIMEOUT)
            events +=
                event(
                    RouteEventKind.ROUTE_ABORTED,
                    target,
                    index,
                    RouteSkipReason.DESCENT_TIMEOUT,
                    altitudeM = telemetry.altitudeM,
                )
            descentElapsedSeconds = 0.0
            descentProgressErrorM = Double.POSITIVE_INFINITY
        }
    }

    /**
     * [RouteRunPhase.TAKING_OFF]：等起飞到位后前进一个航点；超时则结束航线。
     *
     * 这里**不跳过**航点：那一站已经成功停靠，跳过会把它记成"没去成"。
     * 超时只说明离不开，航线到此为止，原因记在 `runner.abortReason`（A4 / 审查 #13）。
     */
    private fun waitForTakeoff(
        telemetry: ShipTelemetry,
        deltaSeconds: Double,
        events: MutableList<RouteEvent>,
    ) {
        val target = runner.current ?: return
        val index = runner.currentIndex
        if (telemetry.surfacePhase != SurfacePhase.IDLE) {
            takeoffElapsedSeconds += deltaSeconds
            if (takeoffElapsedSeconds >= takeoffTimeoutSeconds) {
                runner.noteTakeoffTimeout(RouteSkipReason.TAKEOFF_TIMEOUT)
                events +=
                    event(
                        RouteEventKind.ROUTE_ABORTED,
                        target,
                        index,
                        RouteSkipReason.TAKEOFF_TIMEOUT,
                    )
            }
            return
        }
        runner.noteTakeoffFinished()
        if (runner.phase == RouteRunPhase.FINISHED) {
            events += event(RouteEventKind.FINISHED, target, index)
        } else {
            events += event(RouteEventKind.TAKE_OFF_FINISHED, target, index)
        }
    }

    /** 组一条事件。航点序号必须由调用方给：跳过之后游标已经前进，不能读"当前"再反推。 */
    private fun event(
        kind: RouteEventKind,
        target: RouteTarget,
        waypointIndex: Int,
        reason: RouteSkipReason? = null,
        altitudeM: Double = Double.NaN,
        detail: String? = null,
    ): RouteEvent =
        RouteEvent(
            kind = kind,
            waypointIndex = waypointIndex,
            waypointCount = runner.waypointCount,
            bodyLabel = target.bodyLabel,
            reason = reason,
            altitudeM = altitudeM,
            detail = detail,
        )

    companion object {

        /**
         * 等"已到航点上空"的**无进展**上限（秒）。
         *
         * A2（2026-11-22）起它不再是"一段总共允许多久"：每帧比较
         * [ShipTelemetry.targetDistanceAu]，球心距再缩 [SEEK_PROGRESS_FRACTION] 就清零计时。
         * 所以它兜的是"控制器没有进展"（卡住 / 目标几何丢了 / 一直飞远），
         * 正常航段可以飞任意久。
         *
         * 为什么必须改成这样：模拟器实测 `谷神星 → 地球` 单段用了 **159 s**
         * （`SEEKING` 16:46:25 → `NAV-ARRIVE` 16:49:04），而旧值是总时长 180 s；
         * 更远的航点（海王星 30 AU、阋神星 97 AU）按接近走廊的
         * `距离 ÷ 10 s` 指数逼近要 130–170 s 再加巡航，必然假超时。
         *
         * 取 180 s：物理上限是"转向 + 加速到巡航"的十几秒，加一次判定的抖动余量。
         * 不在本系的航点由导航接口**当场拒绝**（`NAVIGATION_REJECTED`），不会等到这个超时。
         */
        const val DEFAULT_SEEK_TIMEOUT_SECONDS: Double = 180.0

        /**
         * 算作"有进展"的最小距离改善比例：球心距缩 1% 即清零无进展计时。
         *
         * 1% 的依据：接近走廊下距离按 `e^(-t/10 s)` 衰减，正常一帧（16 ms）只缩 0.16%，
         * 1 s 缩 9.5%；取 1% 相当于"约 0.1 s 的正常进展就够续期"，不会被单帧抖动刷屏，
         * 也不会让"每秒只挪一丁点"的卡死状态无限续命。
         */
        private const val SEEK_PROGRESS_FRACTION: Double = 0.01

        /**
         * 等"脚下可落 + 产品受理"的上限（秒）。
         *
         * 与产品 `SurfaceApproach` 自己的 60 s 扫描上限分开：这里等的是**进入下降之前**
         * 的条件（落点判定变 READY），30 s 覆盖"评估刷新 + 横向漂移几个足迹"。
         */
        const val DEFAULT_SITE_TIMEOUT_SECONDS: Double = 30.0

        /**
         * 下降段算作"有进展"的最小横距改善比例：横距缩 5% 即清零无进展计时。
         *
         * 取 5%（比 [SEEK_PROGRESS_FRACTION] 的 1% 宽）：横距的收敛在低空是**匀速**
         * （扫掠上限是常数），1% 在 2 190 km 上是 21.9 km、在 36 km/s 下每 0.6 s 就触发一次，
         * 计时器几乎没有机会累加；5% 给"每 3 s 一次"的量级，既不漏卡死、也不至于把
         * 一次正常的帧抖动当成进展。
         */
        private const val DESCENT_PROGRESS_FRACTION: Double = 0.05

        /**
         * 等"产品报停靠"的**无进展**上限（秒）。
         *
         * 2026-11-25（BUG-0197）起它不再表示"这一段总共允许多久"：每帧比较
         * [ShipTelemetry.alignErrorM]，横距缩 [DESCENT_PROGRESS_FRACTION] 就清零计时。
         * 原因是横移的时长由"横距 ÷ 扫掠上限"决定，而扫掠上限**随高度变**：500 m 高度上
         * 2 190 km 要 274 s，比旧的 240 s 总时长还长，于是正常航段被判成卡住。
         *
         * 取值仍为 240 s：它现在只兜"产品停在某一段不动"（卡住 / 目标地形丢了），
         * 而正常最坏路径（300 km → 200 m 约 60 s + 扫描 60 s + 下降 23 s ≈ 143 s）有 1.7 倍余量。
         *
         * 超时的后果也改了：**中止接近 + 结束航线**（`ROUTE_ABORTED` + `abortReason`），
         * 不再"跳过该航点继续下一点"—— 后者会报 `FINISHED + 跳过=1`，与"船还在空中"的事实相反。
         */
        const val DEFAULT_DESCENT_TIMEOUT_SECONDS: Double = 240.0

        /**
         * 等"起飞到位"的上限（秒）。
         *
         * 取 45 s：产品起飞是运动学剖面（`ReactionSpeedLaw`，5 m → 100 m），
         * **模拟器实测约 17 s**（2026-11-22：`landing takeoff` 后在 t+16 s 时 97.2 m，
         * t+18 s 已回 `IDLE`）。改前写 20 s，只比实测多 3 s，低帧率 / 真机上必然误判；
         * 留约 2.5 倍余量。超时说明起飞被打断 / 解锁失败，继续等只会让整条航线永久停在 TAKING_OFF。
         */
        const val DEFAULT_TAKEOFF_TIMEOUT_SECONDS: Double = 45.0

        /**
         * 产品明确拒绝降落（[LandingAttempt.Rejected]）后允许的重试次数。
         *
         * 只重试 1 次：拒绝通常是确定性原因（已停靠 / 没地形），多试只会拖长航线；
         * 留一次是为了跨过"评估刚好过期的单帧"。
         */
        private const val MAX_LANDING_REQUEST_RETRIES: Int = 1

        /**
         * "已到航点上空"的高度上限（米，离接触面）。
         *
         * 与产品落点判定的上限同源（`LandingSite.MAX_ALTITUDE_M` = 200 m），
         * 这里写成一个显式常量而不是去 import `landing`：`autopilot` 不依赖判定的实现包。
         */
        private const val MAX_WAYPOINT_ALTITUDE_M: Double = 200.0
    }
}
