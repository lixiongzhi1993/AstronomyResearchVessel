package com.spacetraveler.autopilot

import com.spacetraveler.drive.ThrottleTier

/**
 * 给 [ShipOperations] 套上**停靠闸**的装饰器。
 *
 * ## 为什么需要它
 *
 * 停靠态"输入全锁"过去是一句日志，产品里没有任何一处真的把意图挡下来
 * （审查 `module-gap-audit-2026-11-22` #6）。把闸做在**契约层**之后，
 * 任何生产者（自动驾驶、手柄、未来的虚拟操纵杆）都走同一条路，
 * 不会出现"某个新入口忘了判停靠"的分叉。
 *
 * ## 单一权威
 *
 * 停靠状态的唯一来源是构造时传入的 [phaseSource]（组合根传 `surfaceApproach.phase`）。
 * **不接受**调用方再传一个 `docked` 布尔：两份状态一定会漂移，
 * 而漂移的表现就是"日志说锁了、船还在动"。
 *
 * ## 它不做什么
 *
 * - 不改船位、不改档位内部：只回答"这条意图受不受理"。
 * - 不处理玩家杆位：那条链路由 `FlightSession` 的输入过滤负责，两者判据同源
 *   （[DockedInputGate]），但入口不同。
 *
 * @param delegate 真正把意图落成动作的实现（组合根）
 * @param phaseSource 地表接近阶段的唯一权威来源
 */
class DockedShipOperations(
    private val delegate: ShipOperations,
    private val phaseSource: () -> SurfacePhase,
) : ShipOperations {

    /** 是否停在 5 m。每次读都重新问权威来源，不缓存——缓存就会慢一帧，而慢一帧足够把船推走。 */
    private val docked: Boolean get() = phaseSource() == SurfacePhase.DOCKED

    override fun requestAttitude(yaw: Float, pitch: Float, roll: Float): Boolean {
        if (!DockedInputGate.allowsAttitudeChange(docked)) return false
        return delegate.requestAttitude(yaw, pitch, roll)
    }

    override fun requestThrustLever(position: Float): Boolean {
        // 推力杆与姿态同属"船体能被推动"的入口，停靠时一并锁死（§2.4 的拍板口径）。
        if (!DockedInputGate.allowsAttitudeChange(docked)) return false
        return delegate.requestThrustLever(position)
    }

    override fun requestTier(tier: ThrottleTier): Boolean {
        if (!DockedInputGate.allowsTierChange(docked)) return false
        return delegate.requestTier(tier)
    }

    override fun requestWaypointApproach(waypoint: ShipWaypoint): Boolean {
        // 停靠时船被钉在 5 m，唯一合法的离开方式是起飞（§2.4）。
        // 受理"去哪"只会让航线以为自己在飞，实际一步没动 —— 拒绝比假装受理更安全。
        if (docked) return false
        return delegate.requestWaypointApproach(waypoint)
    }

    override fun cancelWaypointApproach(): Boolean = delegate.cancelWaypointApproach()

    override fun requestLanding(): LandingAttempt {
        if (!DockedInputGate.allowsLandingRequest(docked)) {
            return LandingAttempt.Rejected(LandingRejectReason.ALREADY_DOCKED)
        }
        return delegate.requestLanding()
    }

    override fun requestTakeoff(): Boolean {
        if (!DockedInputGate.allowsTakeoffRequest(docked)) return false
        return delegate.requestTakeoff()
    }

    override fun abortLanding(): Boolean {
        // 停靠时中止接近会留下"阶段 DOCKED + 模式 FLIGHT"的矛盾状态（审查 #15）。
        // 拒绝比"清一半状态"安全：离开停靠只有起飞。
        if (!DockedInputGate.allowsLandingCancel(docked)) return false
        return delegate.abortLanding()
    }

    /**
     * 遥测透传，但**阶段与停靠标志以权威来源为准**。
     *
     * 这样即使某个宿主的采集代码把 `docked` 写错，航线看到的仍是控制器实际阶段，
     * "接线写错"不会退化成"静默地跑到错的分支"。
     */
    override fun readTelemetry(): ShipTelemetry {
        val phase = phaseSource()
        return delegate.readTelemetry().copy(
            surfacePhase = phase,
            docked = phase == SurfacePhase.DOCKED,
        )
    }
}
