package com.spacetraveler.math

import kotlin.math.pow
import kotlin.math.tan

/** 星系和团共用的投影标尺。网格用参考米建一次，摆位时按每层眼距等比换算。 */
object StructureApproachGeometry {
    const val DEFAULT_SKY_RADIUS_M = 10f
    const val REFERENCE_DISTANCE_M = 9.2f
    const val REFERENCE_RADIUS_M = 3f
    const val FULL_ANGLE_DEG = 150f
    val terminalRadiusM = (REFERENCE_DISTANCE_M * tan(Math.toRadians(FULL_ANGLE_DEG / 2.0))).toFloat()

    // 每层沿原视线放置，保持投影连续。最后一层仍留在舷窗外数十米处。
    const val LAYER_COUNT = 4
    private const val NEAR_LAYER_M = 32f

    /**
     * 天球半径只提供角度基准。平面若与球相切，除中心外的像素全在球外，换天后会被裁掉。
     * 半角 75°、盘面留边 1.02 时，四角距眼约为中心距离的 5.48 倍。将整套几何等比内移，
     * 为角点和纵深留裕量。小半径场景沿用参考眼距下限，防止模型进入近舱。
     */
    fun approachPlaneM(skyRadiusM: Float): Float =
        (skyRadiusM * 0.16f).coerceAtLeast(REFERENCE_DISTANCE_M).coerceAtMost(skyRadiusM)

    /** 第 0 层在远平面，后续补点的深度按等比数列向船靠近。 */
    fun layerDistanceM(skyRadiusM: Float, layer: Int): Float {
        if (layer <= 0 || layer >= LAYER_COUNT || skyRadiusM <= NEAR_LAYER_M) return skyRadiusM
        return skyRadiusM * (NEAR_LAYER_M / skyRadiusM).pow(layer.toFloat() / (LAYER_COUNT - 1))
    }

    /** 远层保留整幅轮廓，越晚出现的点越集中在航向中心。半径已包含透镜投影。 */
    fun detailLayer(radius: Float, ordinal: Int): Int {
        // 随半径逐渐降低各层的入选比例，避免整圈星点同时亮起。
        val sample = (ordinal * 0.61803398875 % 1.0).toFloat()
        val near = 0.25f * (1f - radius / 0.12f).coerceIn(0f, 1f)
        val middle = near + 0.25f * (1f - radius / 0.24f).coerceIn(0f, 1f)
        val far = middle + 0.25f * (1f - radius / 0.42f).coerceIn(0f, 1f)
        return when {
            sample >= far || ordinal == 0 -> 0
            sample >= middle -> 1
            sample >= near -> 2
            else -> 3
        }
    }

    /** 外圈把点核连续展宽为低亮度光晕。终态约 46° 起过渡，64° 以外只剩柔光。 */
    fun haloWeight(radius: Float): Float {
        val t = ((radius - 0.28f) / 0.28f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
