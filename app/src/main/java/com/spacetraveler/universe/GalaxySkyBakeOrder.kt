package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalacticOdometry
import com.spacetraveler.galaxy.InteriorSkyParameters

/** 每个缓存键唯一对应一份量化后的观察点，CPU 和 GPU 命中使用相同基线。 */
data class GalaxySkyBakeOrder private constructor(
    val key: String,
    val observer: com.spacetraveler.galaxy.GalacticObserver,
    val parameters: InteriorSkyParameters,
) {
    val galaxyId get() = observer.galaxyId

    companion object {
        fun entry(galaxyId: String) =
            following(galaxyId, InteriorSkyParameters.DEFAULT_OBSERVER_RADIUS_KPC, 0.0)

        fun following(
            galaxyId: String,
            radiusKpc: Double,
            heightKpc: Double,
            azimuthDegrees: Double = 0.0,
        ): GalaxySkyBakeOrder {
            val point = GalacticOdometry.samplePoint(galaxyId, radiusKpc, heightKpc, azimuthDegrees)
            return GalaxySkyBakeOrder(
                GalacticOdometry.keyOf(point), point,
                InteriorSkyParameters(
                    observerRadiusKpc = point.radiusKpc,
                    observerHeightKpc = point.heightKpc,
                    observerAzimuthDegrees = point.azimuthDegrees,
                    marchSteps = InteriorSkyParameters.BAKE_MARCH_STEPS,
                ),
            )
        }
    }
}
