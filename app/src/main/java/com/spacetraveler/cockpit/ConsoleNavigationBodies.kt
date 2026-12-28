package com.spacetraveler.cockpit

import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.centerDesignationOf
import kotlin.math.atan2

/** 驾驶台定位图。生产 id 用于选中和临时目标，玩家看到的是飞行会话中的显示名。 */
fun consoleNavigationBodiesOf(
    system: PlanetarySystem,
    bodyTargets: List<WarpTarget>,
    selectedId: String?,
): List<ConsoleNavBody> {
    val targets = bodyTargets.associateBy { it.id }
    val centers = SystemSkyFromCruise.planetCentersLocalAuDouble(system)
    val outermost = system.planets.maxOfOrNull { it.semiMajorAxisAu } ?: 0.0
    val layout = system.orbitDiagram
    val planets = system.planets.mapIndexed { index, planet ->
        val center = centers[index]
        ConsoleNavBody(
            id = planet.name,
            name = targets[planet.name]?.name ?: planet.name,
            kindLabel = planet.kind.label,
            orbitFraction = layout?.fraction(planet.name) ?: consoleNavOrbitFraction(planet.semiMajorAxisAu, outermost),
            bodyFraction = layout?.bodyFraction ?: 1f,
            angleRadians = atan2(center.z, center.x).toFloat(),
            selected = planet.name == selectedId,
        )
    }
    val moons = system.moons.mapNotNull { moon ->
        val host = planets.firstOrNull { it.id == moon.parentName } ?: return@mapNotNull null
        host.copy(
            id = moon.name, name = targets[moon.name]?.name ?: moon.name,
            kindLabel = "卫星 · ${host.name}", selected = moon.name == selectedId,
            moon = system.moonDiagrams.getValue(moon.name),
        )
    }
    val central = targets[centerDesignationOf(system.id)]
    return planets + moons + listOfNotNull(central?.let {
        ConsoleNavBody(it.id, it.name, it.kind.label, 0f, 0f, it.id == selectedId, isCenter = true)
    })
}
