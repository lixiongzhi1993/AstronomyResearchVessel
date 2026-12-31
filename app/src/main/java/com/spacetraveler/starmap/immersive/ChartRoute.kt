package com.spacetraveler.starmap.immersive

import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteDraft
import com.spacetraveler.autopilot.RouteRunInfo
import com.spacetraveler.autopilot.RouteTarget
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.starmap.StarMapStructureRef
import com.spacetraveler.universe.WarpTarget
import java.util.Locale

/** 组合根提供只读快照和编辑意图，星图不持有可独立演进的航线。 */
class ChartRoutePort(
    val read: () -> ChartRouteSnapshot,
    val append: (RouteTarget) -> ChartAppendResult,
    val remove: (Int) -> String,
    val clear: () -> String,
    val edit: (Int, Int) -> String,
)

data class ChartAppendResult(val accepted: Boolean, val message: String)

data class ChartRouteSnapshot(
    val draft: RouteDraft = RouteDraft.EMPTY,
    val run: RouteRunInfo = RouteRunInfo(),
    val systemId: String? = null,
    val bodies: List<WarpTarget> = emptyList(),
    val landedBody: String? = null,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val warp: Boolean = false,
    val shipAu: Vec3? = null,
    val galaxyId: String? = null,
    val clusterId: String? = null,
    val voidPosition: UniversalPosition? = null,
) {
    val locationId: String? get() = systemId ?: galaxyId ?: clusterId
        ?: voidPosition?.let { ImmersiveStructure.OBSERVABLE_UNIVERSE_ID }

    fun location(params: ImmersiveChartParams, catalog: ChartCatalog?, virtual: Boolean): ImmersiveSearch.Hit? {
        val id = locationId ?: return if (voidPosition != null && catalog != null)
            ImmersiveSearch.resolve(ImmersiveStructure.OBSERVABLE_UNIVERSE_ID, params, catalog, virtual)
        else null
        return ImmersiveSearch.resolve(id, params, catalog, virtual)
            ?: localSystem()?.let { ImmersiveSearch.Hit(it, null) }
            ?: listOfNotNull(galaxyId, clusterId).firstNotNullOfOrNull {
                ImmersiveSearch.resolve(it, params, catalog, virtual)
            }
    }

    fun localSystem(): ImmersiveStructure? = systemId?.takeIf { bodies.isNotEmpty() }?.let {
        ImmersiveStructure("local/$it", ImmersiveTier.PLANETARY_SYSTEM,
            "当前行星系 · ${bodies.first().name}", Vec3.ZERO, 0.01, coordinatesLabel = it)
    }

    fun project(state: ImmersiveChartState, items: List<ImmersiveStructure>, catalog: ChartCatalog? = null): ImmersiveRoute {
        val stops = draft.waypoints.mapIndexed { i, stop ->
            val id = stop.systemId ?: stop.targetId
            val item = state.selection?.takeIf { it.id == stop.chartId }
                ?: items.firstOrNull { it.id == stop.chartId } ?: items.firstOrNull { body ->
                body.flightTarget?.let {
                    if (stop.targetId == null) it.name == stop.bodyLabel || it.id == stop.bodyLabel
                    else it.id == stop.targetId && it.parentId == stop.systemId
                } ?: ChartFlightMap.flightId(body.id)?.let { it == id || id?.startsWith("$it/") == true } ?: false
            }
            val kind = id?.let { catalog?.positions?.get(it)?.kind }
            val tier = when {
                kind == com.spacetraveler.universe.WarpTargetKind.GALAXY_CLUSTER -> ImmersiveTier.GALAXY_CLUSTER
                kind == com.spacetraveler.universe.WarpTargetKind.GALAXY || id == ImmersiveSearch.home.id -> ImmersiveTier.GALAXY
                stop.systemId != null || stop.targetId == null -> ImmersiveTier.CELESTIAL_BODY
                stop.chartId?.startsWith("ic:cluster:") == true || StarMapTargets.isClusterId(id) -> ImmersiveTier.GALAXY_CLUSTER
                stop.chartId?.startsWith("ic:galaxy:") == true || StarMapTargets.structureOf(id)?.kind == StarMapStructureRef.Kind.GALAXY -> ImmersiveTier.GALAXY
                else -> ImmersiveTier.PLANETARY_SYSTEM
            }
            val at = item?.let { frameOf(it, state) }
            val point = when {
                at == null -> Vec3.ZERO
                at.tier != tier -> at.centerM
                stop.offset != null -> at.centerM + stop.offset * state.effectivePose.layerZoom(state.params)
                stop.action == RouteAction.LAND || ImmersiveWaypointPlacement.requiresStructureSurface(tier) ->
                    ImmersiveGeometry.surfacePoint(at.centerM, at.radiusM, Math.toRadians(stop.latitudeDegrees),
                        Math.toRadians(stop.longitudeDegrees))
                else -> at.centerM
            }
            val action = if (stop.action == RouteAction.LAND) "降落" else "飞越"
            val coords = if (stop.action == RouteAction.LAND || ImmersiveWaypointPlacement.requiresStructureSurface(tier))
                String.format(Locale.US, " · %.1f° / %.1f°", stop.latitudeDegrees, stop.longitudeDegrees) else ""
            ImmersiveRouteStop(
                "$i:${stop.encodeLine()}", tier, stop.bodyLabel, "$action$coords", point,
                visible = at != null, canLand = tier == ImmersiveTier.CELESTIAL_BODY,
            )
        }
        return ImmersiveRoute(stops, if (run.running) run.currentIndex - 1 else -1, run.running || warp)
    }

    fun ship(
        state: ImmersiveChartState,
        items: List<ImmersiveStructure>,
        catalog: ChartCatalog? = null,
    ): ImmersiveShipInput? {
        val container = state.container
        val zoom = state.effectivePose.layerZoom(state.params)
        if (voidPosition != null && container?.tier == ImmersiveTier.OBSERVABLE_UNIVERSE) {
            val radiusLy = (catalog?.maxDistanceMpc ?: return null) * StarMapScale.LY_PER_MPC
            val k = state.params.cubeHalfEdgeM * ImmersiveStructureSource.FILL_FRACTION * zoom /
                maxOf(radiusLy, voidPosition.lengthLy, 1.0)
            return ImmersiveShipInput(with(voidPosition) {
                Vec3((xLy * k).toFloat(), (yLy * k).toFloat(), (zLy * k).toFloat())
            })
        }
        val system = locationId ?: return null
        val body = items.firstOrNull { it.flightTarget?.let { b ->
            b.parentId == system && (b.name == landedBody || b.id == landedBody)
        } == true }
        if (body != null) {
            return ImmersiveShipInput(frameOf(body, state).centerM, body.id, Math.toRadians(latitude), Math.toRadians(longitude))
        }
        val item = items.firstOrNull { item -> ChartFlightMap.flightId(item.id)?.let {
            system == it || system.startsWith("$it/")
        } == true }
        if (item != null) return ImmersiveShipInput(frameOf(item, state).centerM)
        val parent = container?.id?.let(ChartFlightMap::flightId)
        if (shipAu != null && systemId != null && (parent == system || items.any { it.flightTarget?.parentId == system })) {
            val outer = bodies.maxOfOrNull { it.orbitalRadiusAu ?: 0.0 } ?: 0.0
            val position = DiagramProjection.ship(shipAu, items)
                ?: ChartFlightMap.mapPosition(shipAu, outer, state.params.cubeHalfEdgeM)
            return ImmersiveShipInput(position * zoom)
        }
        // 团内 / 星系内没有下一级地址时，飞控只提供该结构的锚点。
        return if (parent != null && (parent == system || parent == galaxyId || parent == clusterId))
            ImmersiveShipInput(Vec3.ZERO) else null
    }
}

internal fun frameOf(item: ImmersiveStructure, state: ImmersiveChartState): ImmersiveStructure {
    val pose = state.effectivePose
    if (item.id == pose.selection?.id) {
        val lock = pose.lock
        val growth = lock?.growth ?: 1f
        val center = if (lock?.animating == true) {
            lock.cell.center + (pose.selectionCenterM - lock.cell.center) * growth
        } else pose.selectionCenterM
        return item.copy(centerM = center, radiusM = pose.selectionRadiusM * growth)
    }
    val zoom = pose.layerZoom(state.params)
    return item.copy(centerM = item.centerM * zoom, radiusM = item.radiusM * zoom)
}

/** 扳机射线沿草稿的抓取深度移动，接近球面后由投影规则吸附。 */
internal fun dragPoint(ray: ImmersivePickRay, center: Vec3, radius: Double): Vec3? {
    val direction = ray.direction.normalized()
    val depth = Vec3.dot(center - ray.originM, direction)
    if (depth <= 0f) return null
    val foot = ray.originM + direction * depth
    val discriminant = radius * radius - (foot - center).lengthSquared()
    return if (discriminant < 0.0) foot else foot - direction * kotlin.math.sqrt(discriminant).toFloat()
}

internal fun waypointOf(
    draft: ImmersiveWaypointDraft, selected: ImmersiveStructure, state: ImmersiveChartState,
    localId: String?,
    frame: ImmersiveStructure = frameOf(selected, state),
): RouteTarget? {
    val body = selected.flightTarget
    val id = body?.id ?: ChartFlightMap.flightId(selected.id)
        ?: localId?.takeIf { selected.id == "local/$it" } ?: return null
    // FREE 草稿初始离开球面，方便抓取。只有实际拖过的自由点才带偏移。
    val free = draft.attachment == ImmersiveWaypointAttachment.FREE
    val moved = free && draft.hostId == null
    val coord = if (free && !moved) null else ImmersiveGeometry.latitudeLongitudeOf(draft.positionM, frame.centerM)
    val land = body != null && draft.attachment == ImmersiveWaypointAttachment.BODY_SURFACE
    return RouteTarget(
        selected.name, Math.toDegrees(coord?.latitudeRad ?: 0.0),
        (Math.toDegrees(coord?.longitudeRad ?: 0.0) + 360.0) % 360.0,
        if (land) RouteAction.LAND else RouteAction.FLYBY,
        id, body?.parentId, selected.id,
        if (moved) (draft.positionM - frame.centerM) / state.effectivePose.layerZoom(state.params) else null,
    )
}

/** 与 ImmersiveSystem.of(preview = true) 的球心及比例一致，命中时返回实际天体。 */
internal fun previewBodies(frame: ImmersiveStructure, children: List<ImmersiveStructure>): List<ImmersiveStructure> {
    if (frame.tier != ImmersiveTier.PLANETARY_SYSTEM) return emptyList()
    val outer = children.maxOfOrNull { it.centerM.length() } ?: return emptyList()
    val scale = frame.radiusM.toFloat() * if (outer > 0f) 0.86f / outer else 1f
    return children.map { child ->
        child.copy(
            centerM = frame.centerM + child.centerM * scale,
            radiusM = child.radiusM * scale,
            moonOrbitCenterM = child.moonOrbitCenterM?.let { frame.centerM + it * scale },
        )
    }
}

internal fun pickAttachment(ray: ImmersivePickRay, bodies: List<ImmersiveStructure>): Pair<ImmersiveStructure, Vec3>? =
    bodies.mapNotNull { body ->
        val point = dragPoint(ray, body.centerM, body.radiusM) ?: return@mapNotNull null
        val gap = ImmersiveGeometry.distanceToSphereSurface(point, body.centerM, body.radiusM)
        if (gap <= ImmersiveWaypointPlacement.ATTACH_DISTANCE_M) body to point else null
    }.minByOrNull { (body, p) -> ImmersiveGeometry.distanceToSphereSurface(p, body.centerM, body.radiusM) }
