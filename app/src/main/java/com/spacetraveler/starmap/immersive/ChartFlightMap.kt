package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartDirection
import com.spacetraveler.starmap.ChartStarField
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.universe.PlanetarySystemSources
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.systemBodyTargetsOf
import kotlin.math.ln1p

/** 星图 ID 保留完整父链。g0 与桌面星图共用，其他星系按需补进同一导航表。 */
object ChartFlightMap {
    fun flightId(id: String): String? {
        if ("/body/" in id || id.startsWith("ic:body:")) return null
        val pgc = ImmersiveStructureSource.pgcOf(id) ?: return null
        val cluster = StarMapTargets.clusterIdOf(pgc)
        val galaxy = ImmersiveStructureSource.galaxyIndexOf(id) ?: return cluster
        val system = ImmersiveStructureSource.systemIndexOf(id) ?: return "$cluster/g$galaxy"
        return "$cluster/g$galaxy/s$system"
    }

    /** 仅展开选中路径，避免把每个星系里的虚拟行星系全放进飞控。 */
    fun path(id: String, catalog: ChartCatalog?, virtual: Boolean): List<WarpTarget> {
        val pgc = StarMapTargets.pgcOf(id) ?: return emptyList()
        val group = catalog?.groupOf(pgc) ?: return emptyList()
        val cluster = StarMapTargets.clusterTargetOf(group) ?: return emptyList()
        if (id == cluster.id || !virtual) return listOf(cluster)
        val parts = id.removePrefix(StarMapTargets.ID_PREFIX).split('/')
        val g = parts.getOrNull(1)?.removePrefix("g")?.toIntOrNull() ?: return emptyList()
        if (g !in 0 until ImmersiveStructureSource.MAX_GALAXIES) return emptyList()
        val offset = StarMapTargets.galaxyOffset(pgc, g)
        val world = group.positionMpc + offset
        val galaxy = StarMapTargets.galaxyTargetOf(group)?.let {
            if (g == 0) it else it.copy(
                id = "${cluster.id}/g$g", name = "PGC $pgc · 星系 $g",
                direction = ChartDirection.stageDirection(world),
                distanceLightYears = world.length() * StarMapScale.LY_PER_MPC,
            )
        } ?: return emptyList()
        if (parts.size == 2) return listOf(cluster, galaxy)
        val n = parts.getOrNull(2)?.removePrefix("s")?.toIntOrNull() ?: return emptyList()
        if (n !in 0 until ImmersiveStructureSource.MAX_SYSTEMS) return emptyList()
        val star = ChartStarField.headStars(pgc, n + 1)[n]
        val system = StarMapTargets.systemTargetOf(group, star)?.let {
            if (g == 0) it else it.copy(
                id = "${galaxy.id}/s$n", parentId = galaxy.id, name = "PGC $pgc · G$g · S${n + 1}",
                direction = ChartDirection.stageDirection(world + star.offsetMpc),
                distanceLightYears = (world + star.offsetMpc).length() * StarMapScale.LY_PER_MPC,
            )
        } ?: return emptyList()
        return listOf(cluster, galaxy, system)
    }

    /** 虚拟天体名称中的坐标取行星系的天球方向，预览与进系后的驾驶读数共用同一生成逻辑。 */
    fun bodies(systemId: String, starDirection: Vec3): List<WarpTarget> {
        val system = PlanetarySystemSources.systemOf(systemId)
        val distance = SystemSkyLayout.observerDistanceAu(system)
        val bodies = SystemSkyFromCruise.bodiesOf(system, SystemCruiseState.dockedAt(distance), starDirection)
        return systemBodyTargetsOf(system, bodies, distance)
    }

    /** 行星、卫星和飞船共用飞行坐标轴与径向对数缩尺，避免内行星挤在恒星上。 */
    fun mapPosition(localAu: Vec3, outerAu: Double, halfEdge: Double): Vec3 {
        val radius = localAu.length().toDouble()
        if (radius < 1e-9) return Vec3.ZERO
        val ratio = ln1p(radius * 10) / ln1p(outerAu.coerceAtLeast(1.0) * 10)
        return localAu * (ratio * halfEdge * 0.86 / radius).toFloat()
    }

    fun bodyItems(parent: ImmersiveStructure, targets: List<WarpTarget>, halfEdge: Double): List<ImmersiveStructure> {
        val systemId = targets.firstOrNull()?.parentId ?: return emptyList()
        val system = PlanetarySystemSources.systemOf(systemId)
        val centers = system.planets.map { it.name }.zip(SystemSkyFromCruise.planetCentersLocalAu(system)).toMap()
        val companions = system.companions.map { it.name }.zip(SystemSkyFromCruise.companionCentersLocalAuDouble(system))
            .associate { (name, v) -> name to Vec3(v.x.toFloat(), v.y.toFloat(), v.z.toFloat()) }
        val outer = targets.maxOfOrNull { it.orbitalRadiusAu ?: 0.0 } ?: 0.0
        val moons = SystemSkyFromCruise.moonsWithCentersLocalAu(system).associate { (moon, v) ->
            val host = centers[moon.parentName] ?: Vec3.ZERO
            val d = Vec3(v.x.toFloat(), v.y.toFloat(), v.z.toFloat()) - host
            // 卫星单独拉开到可选距离，避免被母星遮住。
            moon.name to (mapPosition(host, outer, halfEdge) + d.normalized() * 0.036f)
        }
        return targets.mapIndexed { i, body ->
            val local = centers[body.id] ?: companions[body.id] ?: Vec3.ZERO
            val position = moons[body.id] ?: mapPosition(local, outer, halfEdge)
            val ratio = local.length() / outer.coerceAtLeast(1e-9)
            val id = "${parent.id}/body/${body.id}"
            val stellar = body.kind.isSystemCenter
            val tint = if (stellar) ImmersiveFogColor(1f, 0.86f, 0.55f)
                else ImmersiveFogColor(0.47f + 0.1f * (i % 4), 0.68f, 0.92f - 0.12f * (i % 4))
            ImmersiveStructure(
                id, ImmersiveTier.CELESTIAL_BODY, body.name,
                position,
                if (stellar) 0.020 else 0.012,
                spectrumKelvin = if (stellar) 5800f else 4500f, expandable = false,
                coordinatesLabel = "${parent.name} · ${body.kind.label}", orbitFraction = ratio,
                parentId = parent.id, body = ImmersiveBody(ImmersivePreviewFactory.seedOf(id), tint, stellar, Vec3.UP),
                flightTarget = body,
            )
        }
    }
}
