package com.spacetraveler.tablet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.autopilot.RouteDraft
import com.spacetraveler.autopilot.RoutePlanStore
import com.spacetraveler.autopilot.RouteRunner
import com.spacetraveler.autopilot.RouteTarget
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.starmap.immersive.ChartAppendResult
import com.spacetraveler.universe.WarpTarget

/** 只保存尚未完成的计划。调试命令显式传入的航线只运行，不替换玩家存档。 */
internal class RouteBook(
    private val store: RoutePlanStore,
    private val resolve: (String) -> WarpTarget?,
) {
    private var saved by mutableStateOf<RouteDraft?>(null)
    val draft: RouteDraft
        get() = saved ?: (store.read() ?: RouteDraft.EMPTY).also { saved = it }

    var temporaryRun = false
    var candidate by mutableStateOf<WarpTarget?>(null)

    fun save(next: RouteDraft) {
        saved = next
        if (next.isEmpty) store.clear() else store.write(next.plan())
    }

    fun saveRemaining(runner: RouteRunner) {
        if (!temporaryRun && !runner.isFinished) {
            save(RouteDraft(runner.plan.waypoints.drop(runner.currentIndex)))
        }
    }

    fun appendFromChart(
        session: FlightSession?, running: Boolean, current: RouteDraft, stop: RouteTarget,
        publish: (RouteDraft) -> Unit, notify: (String) -> String,
    ): ChartAppendResult {
        if (running || session?.warp?.phase != com.spacetraveler.warp.WarpPhase.IDLE) {
            return ChartAppendResult(false, "请先停止自动驾驶或跃迁")
        }
        if (resolveStop(session, stop) == null) return ChartAppendResult(false, "该目标尚不可导航")
        val last = current.waypoints.lastOrNull()
        val replace = last != null && last.targetId == stop.targetId && last.systemId == stop.systemId
        val next = if (replace) current.without(current.waypointCount - 1) else current
        publish(next.append(stop))
        return ChartAppendResult(true, notify("航点已确认 · ${stop.bodyLabel} · 共 ${draft.waypointCount} 站"))
    }

    fun resolveStop(session: FlightSession?, stop: RouteTarget): WarpTarget? {
        session ?: return null
        session.systemBodyList().firstOrNull(stop::matches)?.let { return it }
        val id = stop.systemId ?: stop.targetId ?: return null
        if (id == session.location.systemId && stop.systemId != null) return null
        return session.navigationTarget()?.takeIf { it.id == id } ?: resolve(id)
    }
}
