package com.spacetraveler.tablet

import com.spacetraveler.autopilot.ApproachSteering
import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteDraft
import com.spacetraveler.autopilot.RouteRunInfo
import com.spacetraveler.autopilot.RouteRunner
import com.spacetraveler.autopilot.RouteRunPhase
import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.autopilot.RouteTarget
import com.spacetraveler.cockpit.ConsoleAutopilotPage
import com.spacetraveler.cockpit.ConsoleDriveStatus
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightAxisSource
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.warp.WarpPhase

internal fun WarpTarget.flyby() = RouteTarget(
    bodyLabel = name, action = RouteAction.FLYBY, targetId = id,
    systemId = parentId.takeIf { kind.isCelestialBody },
)

internal fun RouteTarget.matches(body: WarpTarget): Boolean =
    if (targetId == null) bodyLabel == body.name || bodyLabel == body.id
    else targetId == body.id && (systemId == null || systemId == body.parentId)

/** 明确锁定时替换首站，保留后续站。未锁定的准星候选只在没有已编航线时生效。 */
internal fun routeWithAim(draft: RouteDraft, locked: WarpTarget?, candidate: WarpTarget?): RouteDraft {
    val aim = locked ?: candidate?.takeIf { draft.isEmpty } ?: return draft
    if (draft.waypointAt(0)?.let { it.matches(aim) || it.systemId == aim.id } == true) return draft
    // 已在下一站时直接晋升，保留该站设置的落点和动作，避免出现两个连续的同名目标。
    if (draft.waypointAt(1)?.matches(aim) == true) return draft.without(0)
    return RouteDraft(listOf(aim.flyby()) + draft.waypoints.drop(1))
}

/**
 * 重启恢复锁定的来源（BUG-0412）。
 *
 * 航线草稿随编辑同步写盘（`RoutePlanStore`），飞行存档里的 `lockedTargetId` 每 60 s
 * 才定时写一次，因此重启时磁盘上的锁定可能还是旧目标。草稿非空时首站就是玩家当前计划
 * 要去的目标，按 [docs/design/autopilot.md]「航线由当前目标和零个或多个后续目标组成」
 * 应当以草稿首站恢复锁定；只有草稿为空时才用飞行存档记录的锁定兜底。
 */
internal sealed interface RestoredLockSource {
    /** 航线草稿非空：按首站恢复锁定（优先于可能过期的飞行存档锁定）。 */
    data class DraftFirstStop(val target: RouteTarget) : RestoredLockSource

    /** 航线草稿为空：按飞行存档记录的锁定目标 id 恢复。 */
    data class SavedLock(val targetId: String) : RestoredLockSource

    /** 草稿为空且存档没有锁定：不恢复任何目标。 */
    data object None : RestoredLockSource
}

/**
 * 决定重启时按哪个来源恢复锁定。
 *
 * @param draft 从 `route_plan` 读回的航线草稿
 * @param savedLockedTargetId 飞行存档里记的锁定目标 id（可能早于最近一次航线编辑）
 * @return 锁定来源；草稿首站优先，其次存档锁定，二者都没有则 [RestoredLockSource.None]
 */
internal fun restoredLockSource(draft: RouteDraft, savedLockedTargetId: String?): RestoredLockSource {
    draft.waypointAt(0)?.let { return RestoredLockSource.DraftFirstStop(it) }
    return savedLockedTargetId?.let(RestoredLockSource::SavedLock) ?: RestoredLockSource.None
}

/** 驾驶页与航线编辑器共用站点。船头候选只做预览，按下开始时才转成飞越航点。 */
internal fun consoleAutopilotPageOf(
    displayedRoute: RouteDraft,
    candidate: WarpTarget?,
    run: RouteRunInfo,
    startAllowed: Boolean,
    driveStatus: ConsoleDriveStatus,
    notice: String?,
    remaining: String?,
    travelPhase: String?,
): ConsoleAutopilotPage {
    val preview = if (displayedRoute.isEmpty && !run.running) candidate?.name else null
    return ConsoleAutopilotPage(
        stops = displayedRoute.waypoints.map { it.bodyLabel },
        actions = displayedRoute.waypoints.map { if (it.action == RouteAction.LAND) "降落" else "飞越" },
        previewTarget = preview,
        currentIndex = run.currentIndex,
        running = run.running,
        canStart = startAllowed && !run.running && (!displayedRoute.isEmpty || preview != null),
        canStop = run.running,
        skipped = run.skippedWaypointIndices,
        phase = run.phaseLabel,
        driveStatus = driveStatus,
        notice = notice,
        remaining = remaining,
        travelPhase = travelPhase,
    )
}

/** 远程航段通过飞控锁定、转向和推杆。进系后由 RouteDirector 接管接近与起降。 */
internal class RouteTravel {
    var active = false
        private set
    var phaseText: String? = null
        private set
    private var elapsed = 0f
    private var previousLeg: String? = null
    private var remaining = Double.POSITIVE_INFINITY

    fun reset() {
        active = false
        phaseText = null
        elapsed = 0f
        previousLeg = null
        remaining = Double.POSITIVE_INFINITY
    }

    fun stop(session: FlightSession?, keepThrottle: Boolean = false) {
        if (active && session != null) {
            session.releaseSource(FlightAxisSource.AUTOPILOT)
            if (session.warp.phase != WarpPhase.IDLE) session.abortWarp()
            if (!keepThrottle) session.setThrottleLever(ThrottleLever.ZERO_SPEED_POSITION)
        }
        reset()
    }

    fun advance(
        session: FlightSession, runner: RouteRunner, dt: Float,
        departureAim: Vec3? = null, skyAttitude: FlightQuat = session.state.value.shipAttitude,
        resolve: (String) -> WarpTarget?,
    ): Boolean {
        if (runner.phase != RouteRunPhase.SEEKING) return false
        val waypoint = runner.current ?: return false
        val id = waypoint.systemId ?: waypoint.targetId ?: return false
        val here = session.location
        val arrived = id == here.systemId || id == here.galaxyId || id == here.clusterId ||
            id == session.dockedStructureId
        if (arrived && session.warp.phase == WarpPhase.IDLE) {
            if (active) stop(session)
            if (waypoint.systemId == null) {
                runner.noteFlybyPassed()
                // 与系内飞越相同，终点必须能静止。中间航点和进系后继续找行星仍交给下一段。
                if (runner.isFinished) {
                    session.setThrottleLever(ThrottleLever.ZERO_SPEED_POSITION)
                    session.setTier(ThrottleTier.SUBLIGHT)
                    session.haltForwardSpeed()
                }
                return true
            }
            if (session.systemBodyList().any(waypoint::matches)) {
                reset()
                return false
            }
            // 进系后天体表由渲染侧异步发布。不能把第一帧的旧表当作导航失败。
            phaseText = "等候进系"
            elapsed += dt
            if (elapsed > 15f) fail(session, runner)
            return true
        }
        if (!active) {
            val target = session.navigationTarget()?.takeIf { it.id == id } ?: resolve(id)
            if (target == null || target.kind.isCelestialBody ||
                (session.navigationTarget()?.id != id && !session.lockTarget(target))
            ) {
                fail(session, runner)
                return true
            }
            active = true
        }
        val leg = session.warpTarget()
        if (leg == null || session.warp.overshot) {
            fail(session, runner)
            return true
        }
        val distance = leg.distanceLightYears - session.warpTravelledLightYears
        if (previousLeg != leg.id || distance < remaining * 0.99) {
            previousLeg = leg.id
            remaining = distance
            elapsed = 0f
        }
        elapsed += dt
        if (elapsed > 180f) {
            fail(session, runner)
        } else if (session.warp.phase == WarpPhase.IDLE) {
            // 刚抵达时船头通常朝向主星。先对准离场方向，再加速，不能沿旧航向冲向恒星。
            // 绕行时普通驾驶只负责转向，自动驾驶还须主动推杆，否则大恒星附近会以最低速爬行到超时。
            val bearing = skyAttitude.conjugate().rotate((departureAim ?: leg.direction).normalized())
            val steering = ApproachSteering.steeringCommandFor(bearing)
            session.setAxis(FlightAxisSource.AUTOPILOT, FlightAxis.YAW, steering.yawAxis)
            session.setAxis(FlightAxisSource.AUTOPILOT, FlightAxis.PITCH, steering.pitchAxis)
            val turning = bearing.z > -0.995f // 偏差超过约 6°
            phaseText = when {
                departureAim != null -> "绕行中"
                turning -> "对准中"
                else -> "加速中"
            }
            session.setThrottleLever(when {
                turning -> ThrottleLever.ZERO_SPEED_POSITION
                departureAim != null -> 0.85f
                else -> 1f
            })
        } else {
            session.releaseSource(FlightAxisSource.AUTOPILOT)
            phaseText = when {
                session.warp.phase == WarpPhase.ALIGNING -> "对准中"
                session.warp.phase == WarpPhase.CHARGING -> "充能中"
                session.warp.isWithinCaptureWindow -> "即将抵达"
                else -> "跃迁中"
            }
            // 远程段须保留升档能力。速度和逐级降档由 FlightSession 的航段调度控制。
            session.setThrottleLever(1f)
        }
        return true
    }

    private fun fail(session: FlightSession, runner: RouteRunner) {
        stop(session)
        runner.noteNavigationFailed(RouteSkipReason.UNREACHABLE)
    }
}
