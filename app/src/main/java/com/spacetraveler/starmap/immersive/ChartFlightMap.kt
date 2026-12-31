package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartDirection
import com.spacetraveler.starmap.ChartStarField
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.MoonDiagram
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.PlanetarySystemSources
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.blackbodySrgb
import com.spacetraveler.universe.systemBodyTargetsOf
import kotlin.math.ln1p

/** 星图 ID 保留完整父链。g0 与桌面星图共用，其他星系按需补进同一导航表。 */
object ChartFlightMap {
    fun flightId(id: String): String? {
        if ("/body/" in id || id.startsWith("ic:body:")) return null
        if (id.startsWith(com.spacetraveler.starmap.SkyPositions.PREFIX)) return id
        if (id.startsWith("local/")) return id.removePrefix("local/")
        if (id == com.spacetraveler.universe.HomeGalaxy.ID) return id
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
        val projection = system.orbitDiagram?.let { DiagramProjection(it, halfEdge) }
        val planetRadius = projection?.planetRadius ?: 0.012f
        val moonSources = SystemSkyFromCruise.moonsWithCentersLocalAu(system).associate { (moon, v) ->
            moon.name to Vec3(v.x.toFloat(), v.y.toFloat(), v.z.toFloat())
        }
        fun project(id: String, center: Vec3) = projection?.primary(id, center) ?: mapPosition(center, outer, halfEdge)
        return targets.mapNotNull { body ->
            val local = centers[body.id] ?: companions[body.id] ?: Vec3.ZERO
            val slot = system.moonDiagrams[body.id]
            val host = slot?.let { centers[it.parentId]?.let { center -> project(it.parentId, center) } }
            if (body.kind == WarpTargetKind.MOON && host == null) return@mapNotNull null
            val position = if (slot != null && host != null) {
                host + DiagramProjection.tilt(Vec3(slot.x, 0f, -slot.y)) * slot.distance(planetRadius)
            } else project(body.id, local)
            val ratio = local.length() / outer.coerceAtLeast(1e-9)
            val id = "${parent.id}/body/${body.id}"
            val stellar = body.kind.isSystemCenter
            val kelvin = if (stellar) {
                (system.companions.firstOrNull { it.name == body.id }?.temperatureK ?: system.centerTemperatureK).toFloat()
            } else null
            val surface = appearance(system, body, ImmersivePreviewFactory.seedOf(id), kelvin)
            val size = when {
                stellar && (projection == null || local == Vec3.ZERO) -> 0.020f
                stellar -> planetRadius * 1.65f
                slot != null -> planetRadius * MoonDiagram.RADIUS_RATIO
                else -> planetRadius
            }
            ImmersiveStructure(
                id, ImmersiveTier.CELESTIAL_BODY, body.name,
                position,
                size.toDouble(),
                spectrumKelvin = kelvin, expandable = false,
                coordinatesLabel = if (slot == null) "${parent.name} · ${body.kind.label}" else {
                    val planetName = targets.firstOrNull { it.id == slot.parentId }?.name ?: slot.parentId
                    "$planetName · 卫星"
                }, orbitFraction = ratio,
                parentId = parent.id,
                body = if (projection == null) surface else surface.copy(orbitNormal = DiagramProjection.NORMAL),
                orbitSourceAu = if (projection == null) null else moonSources[body.id] ?: local,
                flightTarget = body, moonOrbitCenterM = host,
            )
        }
    }

    /** 飞行目标的 id 才是原始天体名。显示名可能带坐标，列表也可能只含部分目标。 */
    private fun appearance(system: PlanetarySystem, target: WarpTarget, seed: Long, kelvin: Float?): ImmersiveBody {
        if (kelvin != null) {
            val (r, g, b) = blackbodySrgb(kelvin)
            val kind = when (target.kind) {
                WarpTargetKind.BLACK_HOLE -> ImmersiveSurfaceKind.BLACK_HOLE
                WarpTargetKind.NEUTRON_STAR, WarpTargetKind.WHITE_DWARF -> ImmersiveSurfaceKind.COMPACT_STAR
                else -> ImmersiveSurfaceKind.STAR
            }
            val tint = if (kind == ImmersiveSurfaceKind.BLACK_HOLE) ImmersiveFogColor(0.1f, 0.08f, 0.13f)
                else ImmersiveFogColor(r, g, b)
            return ImmersiveBody(seed, tint, kind, Vec3.UP)
        }
        val planet = system.planets.firstOrNull { it.name == target.id }
        if (planet == null) {
            val moon = system.moons.firstOrNull { it.name == target.id }
            val tint = moon?.let { SystemSkyLayout.tintOf(it) } ?: com.spacetraveler.universe.SkyTint(0.5f, 0.5f, 0.5f)
            val scale = moon?.let { PlanetLanding.bodyScaleOf(system.id, it) }
            return ImmersiveBody(
                scale?.appearanceSeed ?: seed, ImmersiveFogColor(tint.red, tint.green, tint.blue),
                ImmersiveSurfaceKind.ROCK, Vec3.UP, scale = scale,
            )
        }
        val scale = PlanetLanding.bodyScaleOf(planet)
        val tint = SystemSkyLayout.tintOf(planet)
        return ImmersiveBody(
            scale.appearanceSeed, ImmersiveFogColor(tint.red, tint.green, tint.blue), surfaceOf(planet, scale.climate), Vec3.UP,
            planetSeed = scale.seed.takeIf { system.id == SolarSystem.ID },
            scale = scale,
        )
    }

    private fun surfaceOf(planet: Planet, climate: SurfaceClimate): ImmersiveSurfaceKind =
        when (PlanetLanding.surfaceKindOf(planet)) {
            PlanetSurfaceKind.GAS_GIANT -> ImmersiveSurfaceKind.GAS_GIANT
            PlanetSurfaceKind.ICE_GIANT -> ImmersiveSurfaceKind.ICE_GIANT
            PlanetSurfaceKind.ROCKY -> when (climate) {
                SurfaceClimate.TEMPERATE -> ImmersiveSurfaceKind.OCEAN
                SurfaceClimate.CLOUDED -> ImmersiveSurfaceKind.CLOUD
                SurfaceClimate.ARID -> ImmersiveSurfaceKind.ARID
                SurfaceClimate.AIRLESS -> ImmersiveSurfaceKind.ROCK
            }
        }
}
