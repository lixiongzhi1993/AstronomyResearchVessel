package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 飞行相机：位置用**光年**，姿态用 yaw / pitch / roll。
 *
 * ## 坐标与朝向约定
 *
 * - 右手系，Y 向上。
 * - `yaw = 0, pitch = 0, roll = 0` 时**朝 +Z**；`right = +X`、`up = +Y`。
 * - `yaw` 绕 +Y 正转（先 +Z 转向 +X）；`pitch` 抬头为正；`roll` 绕视线正转。
 * - 位置是**世界绝对坐标（光年，Double）**。渲染时只在最后一步减去相机位置，
 *   与行业里的 floating origin 同一条纪律：绝对量用双精度，进入像素计算前才变成小数值。
 *
 * ## 为什么不存矩阵
 *
 * 相机每帧只由三个角决定，矩阵随时可由角度重算。存角度让"上一帧相机"可以原样保留，
 * 流星条要用它算同一颗星的上一帧屏幕位置；存矩阵则必须每帧复制 9 个数，容易漏更新。
 *
 * @param positionLightYears 相机在世界坐标里的位置（光年）
 * @param yawDegrees 偏航（度）
 * @param pitchDegrees 俯仰（度，向上为正）
 * @param rollDegrees 滚转（度，绕视线）
 */
data class FlightCamera(
    val positionLightYears: Vec3,
    val yawDegrees: Double,
    val pitchDegrees: Double,
    val rollDegrees: Double,
) {

    /** 视线方向（世界坐标，单位向量）。 */
    val forward: Vec3 = run {
        val yaw = Math.toRadians(yawDegrees)
        val pitch = Math.toRadians(pitchDegrees)
        val cosPitch = cos(pitch)
        Vec3(cosPitch * sin(yaw), sin(pitch), cosPitch * cos(yaw)).normalized()
    }

    /** 屏幕向右（世界坐标，单位向量）。yaw=0 时是 +X。 */
    val right: Vec3 = run {
        val base = worldUpCross(forward)
        val baseUp = forward.cross(base).normalized()
        val roll = Math.toRadians(rollDegrees)
        (base * cos(roll) + baseUp * sin(roll)).normalized()
    }

    /** 屏幕向上（世界坐标，单位向量）。yaw=0 时是 +Y。 */
    val up: Vec3 = forward.cross(right).normalized()

    /**
     * 把世界坐标点投到屏幕上。
     *
     * @param worldPointLightYears 世界坐标（光年）
     * @param widthPixels 画面宽
     * @param heightPixels 画面高
     * @param verticalFovDegrees 垂直视场（度）
     * @return 投影结果；点落在相机后方（深度 ≤ [MIN_DEPTH_LIGHT_YEARS]）时返回 `null`
     */
    fun project(
        worldPointLightYears: Vec3,
        widthPixels: Int,
        heightPixels: Int,
        verticalFovDegrees: Double,
    ): ScreenPoint? {
        val relative = worldPointLightYears - positionLightYears
        val depth = relative.dot(forward)
        if (depth <= MIN_DEPTH_LIGHT_YEARS) return null
        val focalPixels = focalLengthPixels(heightPixels, verticalFovDegrees)
        val horizontal = relative.dot(right)
        val vertical = relative.dot(up)
        return ScreenPoint(
            xPixels = widthPixels * 0.5 + focalPixels * horizontal / depth,
            yPixels = heightPixels * 0.5 - focalPixels * vertical / depth,
            depthLightYears = depth,
            angularOffsetRadians = sqrt(horizontal * horizontal + vertical * vertical) / depth,
        )
    }

    /** 只换角度的便捷拷贝。 */
    fun withAttitude(yaw: Double, pitch: Double, roll: Double): FlightCamera =
        copy(yawDegrees = yaw, pitchDegrees = pitch, rollDegrees = roll)

    /** 只换位置的便捷拷贝。 */
    fun withPosition(position: Vec3): FlightCamera = copy(positionLightYears = position)

    companion object {
        /**
         * 小于这个深度就当"在相机后面"。
         *
         * 取 1e-6 光年（约 9.5 km）：比任何会被画成星点的尺度都小，
         * 同时避免 `focal / depth` 在深度趋近 0 时把坐标炸成 Infinity。
         */
        const val MIN_DEPTH_LIGHT_YEARS: Double = 1e-6

        /** 焦距（像素）：`(高/2) / tan(垂直视场/2)`。 */
        fun focalLengthPixels(heightPixels: Int, verticalFovDegrees: Double): Double =
            (heightPixels * 0.5) / tan(Math.toRadians(verticalFovDegrees) * 0.5)

        /**
         * 由方向构造"朝它看"的姿态（roll = 0）。
         *
         * 用于交互 demo 的"看向目标"与单测。方向为零向量时退回 +Z。
         */
        fun facing(positionLightYears: Vec3, direction: Vec3, rollDegrees: Double = 0.0): FlightCamera {
            val unit = direction.normalized().let { if (it.length() < 1e-9) Vec3(0.0, 0.0, 1.0) else it }
            val yaw = Math.toDegrees(atan2(unit.x, unit.z))
            val pitch = Math.toDegrees(asin(unit.y.coerceIn(-1.0, 1.0)))
            return FlightCamera(positionLightYears, yaw, pitch, rollDegrees)
        }

        /** 世界向上（+Y）与视线的叉积；视线贴近 ±Y 时换参考轴，避免零向量。 */
        private fun worldUpCross(forward: Vec3): Vec3 {
            val reference = if (abs(forward.y) < 0.999) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
            return reference.cross(forward).normalized()
        }
    }
}

/**
 * 一个世界点在屏幕上的投影结果。
 *
 * @param xPixels 屏幕列（可以是负数 / 超过画面宽：这样流星条能从画面外连进来）
 * @param yPixels 屏幕行
 * @param depthLightYears 沿视线的深度（光年）
 * @param angularOffsetRadians 与视线中心的角距（弧度），用于星点大小 / 光晕
 */
data class ScreenPoint(
    val xPixels: Double,
    val yPixels: Double,
    val depthLightYears: Double,
    val angularOffsetRadians: Double,
)
