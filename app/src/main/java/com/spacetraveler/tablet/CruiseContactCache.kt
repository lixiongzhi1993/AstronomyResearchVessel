package com.spacetraveler.tablet

import com.spacetraveler.horizon.WorldHorizon
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.adapter.NearbyBodyRef
import com.spacetraveler.planet.LandingBodyClass
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.VirtualDesignation

/**
 * 星系内逐帧接近判定的只读输入。与星系几何共用中心点，不缓存船位、距离或接触结果。
 * 仅在驾驶舱更新线程使用。切换地形方案或释放当前星系时与高度场一起清空。
 */
internal class CruiseContactCache(
    private val planetTerrain: (Planet) -> TerrainHeightField?,
    private val moonTerrain: (String, Moon) -> TerrainHeightField,
) {
    class Body(
        val center: DoubleVec3,
        val radiusAu: Double,
        val terrain: TerrainHeightField?,
        val surfaceRadiusM: Double,
        val horizon: WorldHorizon.Envelope,
        val label: String,
        val landingClass: LandingBodyClass,
        val ref: NearbyBodyRef,
    )

    private class Entry(
        val system: PlanetarySystem,
        val direction: Vec3,
        val planets: List<DoubleVec3>,
        val moons: List<Pair<Moon, DoubleVec3>>,
        val bodies: List<Body>,
    )

    private var previous: Entry? = null

    fun clear() {
        previous = null
    }

    fun bodies(
        system: PlanetarySystem,
        direction: Vec3,
        planets: List<DoubleVec3>,
        moons: List<Pair<Moon, DoubleVec3>>,
    ): List<Body> {
        val last = previous
        if (last != null && last.system === system && last.direction == direction &&
            last.planets === planets && last.moons === moons
        ) return last.bodies

        // 守住原有接近判定顺序。只有具有中心坐标的天体参与，月球使用其自身高度场。
        val result = ArrayList<Body>(planets.size + moons.size)
        system.planets.forEachIndexed { index, planet ->
            val center = planets.getOrNull(index) ?: return@forEachIndexed
            result += Body(
                center, PlanetLanding.surfaceRadiusAuOf(planet), planetTerrain(planet),
                PlanetLanding.profileOf(planet).surfaceRadiusM,
                PlanetLanding.horizonEnvelopeOf(planet),
                VirtualDesignation.planetNameOf(system, planet, index, direction),
                PlanetLanding.landingClassOf(planet), NearbyBodyRef.Planet(index),
            )
        }
        moons.forEach { (moon, center) ->
            result += Body(
                center, PlanetLanding.surfaceRadiusAuOf(system.id, moon), moonTerrain(system.id, moon),
                PlanetLanding.profileOf(system.id, moon).surfaceRadiusM,
                PlanetLanding.horizonEnvelopeOf(system.id, moon),
                VirtualDesignation.moonNameOf(system, moon, direction),
                PlanetLanding.landingClassOf(system.id, moon), NearbyBodyRef.Moon(moon.name),
            )
        }
        previous = Entry(system, direction, planets, moons, result)
        return result
    }
}
