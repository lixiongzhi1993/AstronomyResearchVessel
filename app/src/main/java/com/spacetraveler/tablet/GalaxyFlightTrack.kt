package com.spacetraveler.tablet

import com.spacetraveler.universe.GalaxySkyBakeOrder
import com.spacetraveler.universe.GalaxySkyPlacement
import com.spacetraveler.universe.SkyFollow

import com.spacetraveler.flight.FlightSave
import com.spacetraveler.galaxy.GalacticObserver
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.warp.WarpLocation

/** 边界判断和天空共用这一个积分器。窗口期提前展示目的地不能改变实际位置。 */
internal class GalaxyFlightTrack {
    private var previewPlacement: GalaxySkyPlacement? = null
    private var previewOrder: GalaxySkyBakeOrder? = null

    fun preview(id: String): GalaxySkyPlacement =
        previewPlacement?.takeIf { it.id == id } ?: GalaxySkyPlacement(id).also { previewPlacement = it }

    /** 预览只用于跃迁窗口与调试。在实际入盘之前不改里程。 */
    fun orderForGalaxy(id: String): GalaxySkyBakeOrder {
        follow.pendingOrder?.takeIf { it.galaxyId == id }?.let { return it }
        previewOrder?.takeIf { it.galaxyId == id }?.let { return it }
        return GalaxySkyBakeOrder.entry(id).also { previewOrder = it }
    }

    val follow = SkyFollow()
    var placement: GalaxySkyPlacement? = null
        private set
    private var system: String? = null
    private var crossing = false

    /** 仅在星系或有坐标的落点改变时产生初始订单。 */
    fun advance(
        location: WarpLocation,
        distanceLy: Double,
        heading: DoubleVec3,
        inTransit: Boolean,
        destinationGalaxyId: String?,
        save: FlightSave? = null,
    ): GalaxySkyBakeOrder? {
        val id = location.galaxyId
        if (id == null) {
            if (follow.isTracking) follow.leave()
            placement = null
            system = null
            crossing = false
            return null
        }
        val changed = id != follow.galaxyId
        val disk = placement?.takeIf { it.id == id } ?: preview(id).also { placement = it }
        val entering = location.systemId != null && system != location.systemId
        system = location.systemId
        val wasCrossing = crossing
        crossing = inTransit && destinationGalaxyId != id
        val restored = save?.galacticObserver?.takeIf { it.galaxyId == id && save.address.systemId == system }
        val landing = restored ?: if (entering || changed) disk.landing(system) else null
        if (changed || landing != null) {
            return follow.enter(
                id, disk.diskRadiusKpc, disk.frame, distanceLy,
                start = landing ?: GalacticObserver(id, SkyFollow.ENTRY_OBSERVER_RADIUS_KPC, 0.0, 0.0),
                spiral = disk.spiral,
                boundaryKpc = if (restored == null) null else save.galaxyBoundaryKpc,
            )
        }
        follow.advance(distanceLy, heading, integrate = !crossing && !wasCrossing)
        return null
    }
}
