package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天球方向与**银道坐标**之间的旋转。
 *
 * ## 为什么要这一层
 *
 * 新天球不再是"在 UV 图上画一条带"，而是**站在银河系里**对同一个三维星系模型
 * 做视线积分。所以必须先回答"这颗星系的盘面在天球的哪个平面上"。
 *
 * 这里把三件事钉死：
 *
 * 1. 模型坐标（[GalaxyModel] 的约定）：银心在原点，盘面 = XZ 平面，+Y = 北银极；
 * 2. 观察者在模型坐标的 `+X` 轴上（太阳到银心 8.15 kpc），所以
 *    **`l = 0, b = 0`（银心方向）= 模型的 `-X`**；
 * 3. 银盘整体在天球里的姿态由 `tilt`（盘面法线相对天球 +Y 的倾角）与
 *    `roll`（绕 +Y 的滚转）决定：`R = Ry(roll) · Rx(tilt)`。
 *
 * 于是"银心在天球的哪个方位""大麦哲伦云在银纬 -33°"这些事都是**算出来**的，
 * 不是手工摆的。
 *
 * @param tiltDegrees 银道面法线相对天球 +Y 的倾角（度）；0 = 银河带正好躺在水平赤道
 * @param rollDegrees 绕天球 +Y 的滚转（度）：决定带在天空里的走向
 */
class GalacticFrame(tiltDegrees: Double, rollDegrees: Double) {

    private val tiltRadians: Double = Math.toRadians(tiltDegrees)
    private val rollRadians: Double = Math.toRadians(rollDegrees)

    /** 北银极在天球里的方向（单位向量）。 */
    val poleSky: Vec3 = rotate(Vec3(0.0, 1.0, 0.0))

    /** `l = 0, b = 0`（银心）在天球里的方向：模型 `-X` 的像。 */
    val centerSky: Vec3 = rotate(Vec3(-1.0, 0.0, 0.0))

    /** `l = 90°, b = 0` 在天球里的方向：模型 `+Z` 的像。 */
    private val eastSky: Vec3 = rotate(Vec3(0.0, 0.0, 1.0))

    /**
     * 天球方向 → 模型方向。
     *
     * 因为三个基向量都是单位正交的，这就是转置旋转：不需要建矩阵、也不会积累误差。
     */
    fun toModelDirection(skyDirection: Vec3): Vec3 {
        val normalized = skyDirection.normalized()
        return Vec3(
            -normalized.dot(centerSky),
            normalized.dot(poleSky),
            normalized.dot(eastSky),
        )
    }

    /** 模型方向 → 天球方向（[toModelDirection] 的逆）。 */
    fun toSkyDirection(modelDirection: Vec3): Vec3 =
        centerSky * -modelDirection.x + poleSky * modelDirection.y + eastSky * modelDirection.z

    /**
     * 银道坐标 → 天球方向。
     *
     * @param longitudeDegrees 银经 l（度），0 = 指向银心
     * @param latitudeDegrees 银纬 b（度），+90 = 北银极
     */
    fun directionForGalactic(longitudeDegrees: Double, latitudeDegrees: Double): Vec3 {
        val longitude = Math.toRadians(longitudeDegrees)
        val latitude = Math.toRadians(latitudeDegrees)
        val cosLatitude = cos(latitude)
        return (centerSky * (cosLatitude * cos(longitude)) +
            eastSky * (cosLatitude * sin(longitude)) +
            poleSky * sin(latitude)).normalized()
    }

    /** 天球方向 → 银道坐标 `(l, b)`（度）。用于日志、指标与"这个方向在银河哪一侧"。 */
    fun galacticCoordinates(skyDirection: Vec3): Pair<Double, Double> {
        val normalized = skyDirection.normalized()
        val latitude = kotlin.math.asin(normalized.dot(poleSky).coerceIn(-1.0, 1.0))
        val alongCenter = normalized.dot(centerSky)
        val alongEast = normalized.dot(eastSky)
        val longitude = kotlin.math.atan2(alongEast, alongCenter)
        return Pair(
            (longitude * 180.0 / PI + 360.0) % 360.0,
            latitude * 180.0 / PI,
        )
    }

    companion object {
        /**
         * 由**期望的银极方向**反解 `(tiltDegrees, rollDegrees)`。
         *
         * 用途：飞越式演示里每颗世界星系都有自己的盘面法线，它内部的天空带必须
         * 躺在那颗星系的盘面上；若沿用固定的 tilt/roll，"外面看到的盘"与
         * "进去后看到的带"会差一个角度，玩家立刻能看出是两张无关的图。
         *
         * 反解依据（见 [rotate]）：`pole = (sin r · sin t, cos t, cos r · sin t)`。
         * 因此 `cos t = pole.y`，`r = atan2(pole.x, pole.z)`。
         *
         * @param poleSky 期望的银极方向（任意非零向量，内部归一化）
         * @return `(tiltDegrees, rollDegrees)`；极轴贴近 ±Y 时 roll 取 0（此时 roll 无意义）
         */
        fun anglesForPole(poleSky: Vec3): Pair<Double, Double> {
            val pole = poleSky.normalized()
            if (pole.length() < 1e-9) return Pair(0.0, 0.0)
            val tilt = Math.acos(pole.y.coerceIn(-1.0, 1.0))
            // sin t → 0 时（极轴几乎就是 ±Y）绕 Y 的滚转不影响银极，取 0 避免 0/0。
            val sinTilt = kotlin.math.sin(tilt)
            if (sinTilt < 1e-6) return Pair(Math.toDegrees(tilt), 0.0)
            val roll = kotlin.math.atan2(pole.x / sinTilt, pole.z / sinTilt)
            return Pair(Math.toDegrees(tilt), Math.toDegrees(roll))
        }
    }

    /** 先绕 X 轴倾斜、再绕 Y 轴滚转；两步都是单位正交变换。 */
    private fun rotate(v: Vec3): Vec3 {
        val cosTilt = cos(tiltRadians)
        val sinTilt = sin(tiltRadians)
        val x1 = v.x
        val y1 = v.y * cosTilt - v.z * sinTilt
        val z1 = v.y * sinTilt + v.z * cosTilt

        val cosRoll = cos(rollRadians)
        val sinRoll = sin(rollRadians)
        return Vec3(
            x1 * cosRoll + z1 * sinRoll,
            y1,
            -x1 * sinRoll + z1 * cosRoll,
        ).normalized()
    }
}
