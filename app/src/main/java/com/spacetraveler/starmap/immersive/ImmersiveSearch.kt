package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.AuthoredSystemPositions
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.StarMapStructureRef
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.CompactRemnantCatalog
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem

/** 搜索与定位共用的反查。只展开命中路径，不为全文检索预生成全部星系和轨道。 */
object ImmersiveSearch {
    data class Hit(val structure: ImmersiveStructure, val parent: ImmersiveStructure?)

    fun resolve(id: String, params: ImmersiveChartParams, catalog: ChartCatalog?, virtual: Boolean): Hit? {
        val cmb = ImmersiveStructure.microwaveBackground(params)
        val universe = ImmersiveStructure.observableUniverse(params, cmb)
        when (id) {
            cmb.id -> return Hit(cmb, null)
            universe.id -> return Hit(universe, cmb)
            HomeGalaxy.ID -> return Hit(home, universe)
        }
        if (id == SolarSystem.ID || CompactRemnantCatalog.remnantOf(id) != null) {
            return homeSystems(params).firstOrNull { it.id == "local/$id" }?.let { Hit(it, home) }
        }
        catalog?.positions?.get(id)?.let { entry ->
            val tier = when (entry.kind) {
                WarpTargetKind.GALAXY_CLUSTER -> ImmersiveTier.GALAXY_CLUSTER
                WarpTargetKind.GALAXY -> ImmersiveTier.GALAXY
                else -> ImmersiveTier.PLANETARY_SYSTEM
            }
            val isSystem = tier == ImmersiveTier.PLANETARY_SYSTEM
            val parent = if (isSystem) home else universe
            val world = entry.world()
            val extent = if (isSystem) 100000.0 / StarMapScale.LY_PER_MPC else catalog.maxDistanceMpc
            val point = world * (params.cubeHalfEdgeM * ImmersiveStructureSource.FILL_FRACTION /
                maxOf(extent, world.length(), 1e-9))
            val structure = ImmersiveStructure(entry.id, tier, entry.name,
                Vec3(point.x.toFloat(), point.y.toFloat(), point.z.toFloat()), 0.01,
                expandable = isSystem && virtual, parentId = parent.id,
                coordinatesLabel = (if (entry.estimated) "估算 " else "") + "%.3g ly".format(entry.distanceLy))
            return Hit(structure, parent)
        }
        val ref = StarMapTargets.structureOf(id) ?: return null
        val group = catalog?.groupOf(ref.pgc) ?: return null
        val cluster = ImmersiveStructureSource.cluster(group, catalog.maxDistanceMpc,
            params.cubeHalfEdgeM * ImmersiveStructureSource.FILL_FRACTION, universe.id).copy(expandable = virtual)
        if (ref.kind == StarMapStructureRef.Kind.GALAXY_CLUSTER) return Hit(cluster, universe)
        if (!virtual) return null
        val galaxy = ImmersiveStructureSource.structuresOf(cluster, params, catalog)
            .getOrNull(ref.galaxyIndex) ?: return null
        val n = ref.starIndex ?: return Hit(galaxy, cluster)
        val system = ImmersiveStructureSource.structuresOf(galaxy, params, catalog).getOrNull(n) ?: return null
        return Hit(system, galaxy)
    }

    val home = ImmersiveStructure(HomeGalaxy.ID, ImmersiveTier.GALAXY, "银河系", Vec3.ZERO, 0.01)

    fun homeSystems(params: ImmersiveChartParams): List<ImmersiveStructure> {
        val stars = CompactRemnantCatalog.entries
        val scale = params.cubeHalfEdgeM * ImmersiveStructureSource.FILL_FRACTION / stars.maxOf { it.distanceLightYears }
        return (listOf(SolarSystem.ID to "太阳系") + stars.map { it.systemId to it.name }).map { (id, name) ->
            val p = checkNotNull(AuthoredSystemPositions.of(id))
            ImmersiveStructure("local/$id", ImmersiveTier.PLANETARY_SYSTEM, name,
                Vec3((p.xLy * scale).toFloat(), (p.yLy * scale).toFloat(), (p.zLy * scale).toFloat()),
                0.01, parentId = home.id, coordinatesLabel = "银河系 · $name")
        }
    }
}
