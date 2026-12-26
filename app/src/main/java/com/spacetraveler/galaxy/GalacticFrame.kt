package com.spacetraveler.galaxy

import com.spacetraveler.math.DoubleVec3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天球方向 ↔ **银道坐标**之间的旋转。
 *
 * ## 为什么需要这一层
 *
 * 星系内部的天不再是在 UV 图上画一条带，而是**站在盘里**对同一个三维模型
 * （[GalaxyModel]）做视线积分。所以必须先回答"这颗星系的盘面摆在天球的哪个平面上"。
 *
 * 这里把三件事钉死：
 *
 * 1. 模型坐标（[GalaxyModel] 的约定）：中心在原点、盘面 = XZ 平面、+Y = 北银极；
 * 2. 观察者在模型坐标的 `+X` 轴上，所以 **`l = 0, b = 0`（中心方向）= 模型的 `-X`**；
 * 3. 盘整体在天球里的姿态由 `tilt`（盘法线相对天球 +Y 的倾角）与 `roll`（绕 +Y 滚转）
 *    决定：`R = Ry(roll) · Rx(tilt)`。
 *
 * 于是"中心在天球的哪个方位"是**算出来**的，不是手工摆的；从外面看到
 * "盘面法线指向哪"，进去之后天球里的带就必须躺在同一个平面上。
 *
 * ## 单位
 *
 * 全部是**方向**（无量纲单位向量）；角度以度传入。天球坐标沿用 Stage 约定
 * （`+Y` 向上、`-Z` 为正前方），但这些向量只用于天图采样，不参与实体摆位。
 *
 * ## 来源
 *
 * 移植自子项目 `pre_dev_sky_lab`：`sky/GalacticFrame.kt`（自研）。
 * 移植日期 2026-11-15；`Vec3`（双精度）换成父项目的 [DoubleVec3]。
 *
 * @param tiltDegrees 盘面法线相对天球 +Y 的倾角（度）；0 = 带正好躺在水平面上
 * @param rollDegrees 绕天球 +Y 的滚转（度）：决定带在天空里的走向
 */
class GalacticFrame(
    tiltDegrees: Double, rollDegrees: Double, pole: DoubleVec3? = null, center: DoubleVec3? = null,
) {

    init {
        require((pole == null) == (center == null)) { "自定义银极与银心必须同时提供" }
    }

    private val tiltRadians: Double = Math.toRadians(tiltDegrees)
    private val rollRadians: Double = Math.toRadians(rollDegrees)

    /** 北银极在天球里的方向（单位向量）。 */
    val poleSky: DoubleVec3 = pole?.normalized() ?: rotate(DoubleVec3(0.0, 1.0, 0.0))

    /** `l = 0, b = 0`（中心）在天球里的方向：模型 `-X` 的像。 */
    val centerSky: DoubleVec3 = center?.let { (it - poleSky * it.dot(poleSky)).normalized() }
        ?: rotate(DoubleVec3(-1.0, 0.0, 0.0))

    /** `l = 90°, b = 0` 在天球里的方向：模型 `+Z` 的像。 */
    private val eastSky: DoubleVec3 = if (center == null && pole == null) rotate(DoubleVec3(0.0, 0.0, 1.0))
        else poleSky.cross(centerSky).normalized()

    /**
     * 天球方向 → 模型方向。
     *
     * 三个基向量单位正交，所以这就是转置旋转：不建矩阵、不积累误差。
     */
    fun toModelDirection(skyDirection: DoubleVec3): DoubleVec3 {
        val normalized = skyDirection.normalized()
        return DoubleVec3(
            -DoubleVec3.dot(normalized, centerSky),
            DoubleVec3.dot(normalized, poleSky),
            DoubleVec3.dot(normalized, eastSky),
        )
    }

    /** 模型方向 → 天球方向（[toModelDirection] 的逆）。 */
    fun toSkyDirection(modelDirection: DoubleVec3): DoubleVec3 =
        centerSky * -modelDirection.x + poleSky * modelDirection.y + eastSky * modelDirection.z

    /**
     * 世界向量 → 模型向量。**不归一化**。
     *
     * [toModelDirection] 会归一化，只适用于方向；位置（kpc、光年）必须走这里，
     * 否则长度被吃掉，星系体积会缩到单位球上。
     */
    fun toModelVector(worldVector: DoubleVec3): DoubleVec3 = DoubleVec3(
        -DoubleVec3.dot(worldVector, centerSky),
        DoubleVec3.dot(worldVector, poleSky),
        DoubleVec3.dot(worldVector, eastSky),
    )

    /** 模型向量 → 世界向量。[toModelVector] 的逆，不归一化。 */
    fun toWorldVector(modelVector: DoubleVec3): DoubleVec3 = toSkyDirection(modelVector)

    /**
     * 银道坐标 → 天球方向。
     *
     * @param longitudeDegrees 银经 l（度），0 = 指向中心
     * @param latitudeDegrees 银纬 b（度），+90 = 北银极
     */
    fun directionForGalactic(longitudeDegrees: Double, latitudeDegrees: Double): DoubleVec3 {
        val longitude = Math.toRadians(longitudeDegrees)
        val latitude = Math.toRadians(latitudeDegrees)
        val cosLatitude = cos(latitude)
        return (centerSky * (cosLatitude * cos(longitude)) +
            eastSky * (cosLatitude * sin(longitude)) +
            poleSky * sin(latitude)).normalized()
    }

    /**
     * 天球方向 → 银道坐标 `(l, b)`（度，`l` 归一到 `[0, 360)`）。
     *
     * 用于日志、指标与"这个方向在天球的哪一侧"。
     */
    fun galacticCoordinates(skyDirection: DoubleVec3): Pair<Double, Double> {
        val normalized = skyDirection.normalized()
        val latitude = asin(DoubleVec3.dot(normalized, poleSky).coerceIn(-1.0, 1.0))
        val alongCenter = DoubleVec3.dot(normalized, centerSky)
        val alongEast = DoubleVec3.dot(normalized, eastSky)
        val longitude = atan2(alongEast, alongCenter)
        return Pair(
            (longitude * 180.0 / PI + 360.0) % 360.0,
            latitude * 180.0 / PI,
        )
    }

    companion object {
        /**
         * 由**期望的极轴方向**反解 `(tiltDegrees, rollDegrees)`。
         *
         * 用途：每颗世界星系在外面看到的盘面法线各不相同，它内部的天空带就必须躺在
         * 那颗星系的盘面上；沿用固定的 tilt/roll 会让"外面看到的盘"与"进去后看到的带"
         * 差一个角度，玩家一眼就能看出是两张无关的图。
         *
         * 反解依据（见 `rotate`）：`pole = (sin r · sin t, cos t, cos r · sin t)`，
         * 因此 `cos t = pole.y`、`r = atan2(pole.x, pole.z)`。
         *
         * @param poleSky 期望的极轴方向（任意非零向量，内部归一化）
         * @return `(tiltDegrees, rollDegrees)`；极轴贴近 ±Y 时 roll 取 0（此时 roll 无意义）
         */
        fun anglesForPole(poleSky: DoubleVec3): Pair<Double, Double> {
            val pole = poleSky.normalized()
            if (pole.length() < 1e-9) return Pair(0.0, 0.0)
            val tilt = acos(pole.y.coerceIn(-1.0, 1.0))
            // sin t → 0 时（极轴几乎就是 ±Y）绕 Y 的滚转不影响极轴，取 0 避免 0/0。
            val sinTilt = sin(tilt)
            if (sinTilt < 1e-6) return Pair(Math.toDegrees(tilt), 0.0)
            val roll = atan2(pole.x / sinTilt, pole.z / sinTilt)
            return Pair(Math.toDegrees(tilt), Math.toDegrees(roll))
        }
    }

    /** 先绕 X 轴倾斜、再绕 Y 轴滚转；两步都是单位正交变换。 */
    private fun rotate(v: DoubleVec3): DoubleVec3 {
        val cosTilt = cos(tiltRadians)
        val sinTilt = sin(tiltRadians)
        val x1 = v.x
        val y1 = v.y * cosTilt - v.z * sinTilt
        val z1 = v.y * sinTilt + v.z * cosTilt

        val cosRoll = cos(rollRadians)
        val sinRoll = sin(rollRadians)
        return DoubleVec3(
            x1 * cosRoll + z1 * sinRoll,
            y1,
            -x1 * sinRoll + z1 * cosRoll,
        ).normalized()
    }
}
