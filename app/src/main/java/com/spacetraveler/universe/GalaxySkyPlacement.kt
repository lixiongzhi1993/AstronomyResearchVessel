package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalacticFrame
import com.spacetraveler.galaxy.GalacticObserver
import com.spacetraveler.galaxy.GalaxyShape
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.ChartDirection
import com.spacetraveler.starmap.ChartStarField
import com.spacetraveler.starmap.StarMapTargets
import kotlin.math.atan2
import kotlin.math.hypot

/** 只在换星系或抵达新的恒星系时计算。位移与落点均以真实 kpc 表示。 */
class GalaxySkyPlacement(val id: String) {
    val diskRadiusKpc = GalaxyModelRecipe.of(id).diskRadiusKpc
    val spiral = GalaxyModelRecipe.shapeOf(id) == GalaxyShape.MULTI_ARM_SPIRAL
    private val galaxy = StarMapTargets.structureOf(id)
    val frame = when {
        id == HomeGalaxy.ID -> homeFrame
        galaxy != null -> {
            val pole = ChartDirection.stageDirection(ChartStarField.diskOf(galaxy.pgc).normal).double()
            val (tilt, roll) = GalacticFrame.anglesForPole(pole)
            GalacticFrame(tilt, roll)
        }
        else -> GalacticFrame(32.0, 18.0)
    }
    val orientation = frame.rotation()
    val pole = frame.poleSky.float()

    fun landing(systemId: String?): GalacticObserver? {
        if (id == HomeGalaxy.ID && systemId != null) {
            if (systemId == SolarSystem.ID) return GalacticObserver(id, SkyFollow.ENTRY_OBSERVER_RADIUS_KPC, 0.0, 0.0)
            val star = CompactRemnantCatalog.remnantOf(systemId) ?: return null
            val delta = frame.toModelDirection(star.direction.double()) *
                (star.distanceLightYears / com.spacetraveler.galaxy.GalacticOdometry.LIGHT_YEARS_PER_KPC)
            val x = SkyFollow.ENTRY_OBSERVER_RADIUS_KPC + delta.x
            return GalacticObserver(id, hypot(x, delta.z), delta.y, Math.toDegrees(atan2(delta.z, x)))
        }
        val disk = galaxy ?: return null
        val target = StarMapTargets.structureOf(systemId) ?: return null
        if (target.pgc != disk.pgc || target.galaxyIndex != disk.galaxyIndex) return null
        val index = target.starIndex?.takeIf { it >= 0 && it < Int.MAX_VALUE } ?: return null
        val offset = ChartStarField.headStars(disk.pgc, index + 1).getOrNull(index)?.offsetMpc ?: return null
        val direction = ChartDirection.stageDirection(offset).double()
        val model = frame.toModelDirection(direction) * (kotlin.math.sqrt(offset.lengthSquared()) * 1000.0)
        return GalacticObserver(id, hypot(model.x, model.z), model.y, Math.toDegrees(atan2(model.z, model.x)))
    }

    companion object {
        private val homeFrame = GalacticFrame(
            0.0, 0.0, galacticToEquatorialDirection(0f, 90f).double(), galacticToEquatorialDirection(0f, 0f).double(),
        )

        // LATLON 的 u=.5 指向 -X，u=.75 指向 +Z，v=0 指向 +Y。
        private fun GalacticFrame.rotation() = FlightQuat.quatFromBasis(
            (-centerSky).float(), poleSky.float(), poleSky.cross(centerSky).float(),
        )

        /** 几何星点的顶点已从银道转入赤道系，挂到其它盘面之前先撤销这次旋转。 */
        val equatorialToLocal = homeFrame.rotation().conjugate()

        private fun Vec3.double() = DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble())
        private fun DoubleVec3.float() = Vec3(x.toFloat(), y.toFloat(), z.toFloat())
    }
}
