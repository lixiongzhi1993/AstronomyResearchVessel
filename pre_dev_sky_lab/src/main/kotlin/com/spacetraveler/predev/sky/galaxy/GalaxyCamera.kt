package com.spacetraveler.predev.sky.galaxy

import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 星系外部视角的相机（针孔 + 无镜头畸变）。
 *
 * ## 坐标
 *
 * 与 [GalaxyModel] 一致：银心在原点，盘面为 XZ 平面，+Y 是盘面法线。
 * 相机朝 [targetKpc] 看，`forward/right/up` 构成右手系（`right × up = -forward`，
 * 即屏幕 x 向右、y 向上）。
 *
 * ## 视场
 *
 * [verticalFovDegrees] 是**垂直**视场；水平视场由宽高比推出。
 * 银河系盘直径约 30 kpc，相机放在 60 kpc：垂直视场 30° 时盘面占画面高度约 80%。
 *
 * @param positionKpc 相机位置（kpc）
 * @param targetKpc 视线目标点（kpc）
 * @param widthPixels 输出宽（像素）
 * @param heightPixels 输出高（像素）
 * @param verticalFovDegrees 垂直视场（度）
 * @param rollDegrees 画面滚转（度）；正值 = 画面逆时针
 */
class GalaxyCamera(
    val positionKpc: Vec3,
    val targetKpc: Vec3,
    val widthPixels: Int,
    val heightPixels: Int,
    val verticalFovDegrees: Double,
    rollDegrees: Double = 0.0,
) {
    init {
        require(widthPixels > 8 && heightPixels > 8) { "分辨率太小：${widthPixels}x$heightPixels" }
        require(verticalFovDegrees in 1.0..150.0) { "verticalFovDegrees 超出范围：$verticalFovDegrees" }
    }

    /** 视线方向（单位向量）。 */
    val forward: Vec3 = (targetKpc - positionKpc).normalized()

    /** 未滚转的屏幕右方向。 */
    private val rightBase: Vec3

    /** 未滚转的屏幕上方向。 */
    private val upBase: Vec3

    /** 滚转后的屏幕右方向。 */
    val right: Vec3

    /** 滚转后的屏幕上方向。 */
    val up: Vec3

    /** `tan(垂直视场 / 2)`，投影的中心量。 */
    val tanHalfVerticalFov: Double = tan(Math.toRadians(verticalFovDegrees) * 0.5)

    /** 宽高比。 */
    val aspectRatio: Double = widthPixels.toDouble() / heightPixels

    /** 一像素对应的切平面高度（`2*tan(fov/2)/height`），用于把物理尺寸换成像素。 */
    private val tangentPerPixel: Double = 2.0 * tanHalfVerticalFov / heightPixels

    init {
        val upHint = Vec3(0.0, 1.0, 0.0)
        val rightRaw = forward.cross(upHint)
        val rightSafe = if (rightRaw.length() < 1e-6) {
            // 正对天顶时 forward 与 upHint 平行，改用 +X 作退化方向。
            forward.cross(Vec3(1.0, 0.0, 0.0))
        } else {
            rightRaw
        }
        rightBase = rightSafe.normalized()
        upBase = rightBase.cross(forward).normalized()

        val rollRadians = Math.toRadians(rollDegrees)
        val rollCos = cos(rollRadians)
        val rollSin = sin(rollRadians)
        right = (rightBase * rollCos + upBase * rollSin).normalized()
        up = (upBase * rollCos - rightBase * rollSin).normalized()
    }

    /**
     * 像素中心的视线方向（单位向量）。
     *
     * @param xPixels 列（像素，可为小数以实现抖动）
     * @param yPixels 行（像素，可为小数）
     */
    fun rayDirection(xPixels: Double, yPixels: Double): Vec3 {
        val tangentX = (2.0 * xPixels / widthPixels - 1.0) * tanHalfVerticalFov * aspectRatio
        val tangentY = (1.0 - 2.0 * yPixels / heightPixels) * tanHalfVerticalFov
        return (forward + right * tangentX + up * tangentY).normalized()
    }

    /**
     * 把 kpc 坐标投影到屏幕；在相机后方时返回 `null`。
     *
     * 投影是严格透视：同样的物理长度，近处占的像素更多。星系视直径 30° 量级时
     * 这份透视差异（近端 / 远端约 1.3 倍）本身就是"它在近处"的线索，不要抹平。
     */
    fun project(xKpc: Double, yKpc: Double, zKpc: Double): ScreenPoint? {
        val relativeX = xKpc - positionKpc.x
        val relativeY = yKpc - positionKpc.y
        val relativeZ = zKpc - positionKpc.z
        val depth = relativeX * forward.x + relativeY * forward.y + relativeZ * forward.z
        if (depth <= 1e-6) return null
        val horizontal = relativeX * right.x + relativeY * right.y + relativeZ * right.z
        val vertical = relativeX * up.x + relativeY * up.y + relativeZ * up.z
        val tangentScale = 1.0 / (depth * tangentPerPixel)
        return ScreenPoint(
            xPixels = widthPixels * 0.5 + horizontal * tangentScale,
            yPixels = heightPixels * 0.5 - vertical * tangentScale,
            depthKpc = depth,
        )
    }

    /**
     * 给定深度处，1 kpc 对应多少像素。
     *
     * 用途：把 HII 区、尘埃团块的物理半径换算成屏幕上的高斯 σ。
     */
    fun pixelsPerKpc(depthKpc: Double): Double {
        if (depthKpc <= 1e-6) return 0.0
        return 1.0 / (depthKpc * tangentPerPixel)
    }
}

/** 一个点的屏幕坐标与视线深度。 */
data class ScreenPoint(
    /** 像素列（可为小数，splat 时按小数处理）。 */
    val xPixels: Double,
    /** 像素行。 */
    val yPixels: Double,
    /** 视线方向的深度（kpc）。 */
    val depthKpc: Double,
)

/**
 * 相机机位：围绕银心的球坐标 + 视场。
 *
 * @param distanceKpc 到银心的距离（kpc）。60 kpc 时盘面占画面约 80%，且透视不过分夸张
 * @param inclinationDegrees 盘面仰角：0 = 贴盘面看（侧向），90 = 正对盘面（俯视）
 * @param azimuthDegrees 相机在盘面上的方位角（度）：决定棒在画面里朝哪边
 * @param verticalFovDegrees 垂直视场（度）
 * @param rollDegrees 画面滚转（度）
 */
data class GalaxyCameraSettings(
    val distanceKpc: Double = 45.0,
    val inclinationDegrees: Double = 32.0,
    val azimuthDegrees: Double = 205.0,
    val verticalFovDegrees: Double = 32.0,
    val rollDegrees: Double = -7.0,
) {
    init {
        require(distanceKpc > 1.0) { "distanceKpc 太小：$distanceKpc" }
        require(inclinationDegrees in -89.0..89.0) { "inclinationDegrees 必须在 -89..89" }
        require(verticalFovDegrees in 1.0..150.0) { "verticalFovDegrees 超出范围" }
    }

    /** 按机位构造相机；目标点固定为银心。 */
    fun buildCamera(widthPixels: Int, heightPixels: Int): GalaxyCamera {
        val inclination = Math.toRadians(inclinationDegrees)
        val azimuth = Math.toRadians(azimuthDegrees)
        val inPlane = distanceKpc * cos(inclination)
        val position = Vec3(
            inPlane * cos(azimuth),
            distanceKpc * sin(inclination),
            inPlane * sin(azimuth),
        )
        return GalaxyCamera(
            positionKpc = position,
            targetKpc = Vec3.ZERO,
            widthPixels = widthPixels,
            heightPixels = heightPixels,
            verticalFovDegrees = verticalFovDegrees,
            rollDegrees = rollDegrees,
        )
    }
}
