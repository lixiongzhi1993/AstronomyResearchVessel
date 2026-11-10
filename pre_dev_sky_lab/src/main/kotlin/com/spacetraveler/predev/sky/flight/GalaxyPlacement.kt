package com.spacetraveler.predev.sky.flight

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 一颗世界星系在屏幕上的**摆放几何**。
 *
 * 拆成纯函数 + 数据类，是为了让"贴片摆得对不对"可以脱离渲染循环被单测锁住：
 * 朝向错 90°、长短轴反了，这类 bug 在整帧里肉眼很难发现，但用几何断言一目了然。
 *
 * ## 坐标系与单位
 *
 * - 中心、半轴：屏幕像素（原点在左上，y 向下）
 * - [rotationRadians]：贴片要绕中心旋转的角度，正 = 顺时针（屏幕坐标 y 向下）
 *
 * @param center 星系中心的投影
 * @param diskRadiusPixels 盘半径在屏幕上的像素长度（不是贴片半宽）
 * @param majorHalfPixels 贴片沿长轴的半宽（含盘外余量）
 * @param minorHalfPixels 贴片沿短轴的半宽（已按当前视线压扁）
 * @param rotationRadians 贴片旋转角：把烘焙时长轴的方向转到当前屏幕长轴方向
 */
data class GalaxyPlacement(
    val center: ScreenPoint,
    val diskRadiusPixels: Double,
    val majorHalfPixels: Double,
    val minorHalfPixels: Double,
    val rotationRadians: Double,
) {

    /** 贴片在屏幕上的外接半径（像素），用于快速剔除与包围盒。 */
    val extentPixels: Double get() = maxOf(majorHalfPixels, minorHalfPixels)

    /** 旋转角的余弦（逐像素循环里反复用，先算好）。 */
    val cosRotation: Double get() = cos(rotationRadians)

    /** 旋转角的正弦。 */
    val sinRotation: Double get() = sin(rotationRadians)
}

/**
 * 解出星系贴片该怎么摆。
 *
 * ## 长轴怎么定
 *
 * 投影后的盘面是一个椭圆，它的**长轴 = 盘面法线与视线的叉积**（"交点线"）：
 * 这条线既在盘面内、又垂直于视线，所以它在屏幕上的方向就是椭圆的长轴方向。
 * 把这条线投影到屏幕上量出角度，再减去贴片烘焙时自己的长轴角度，就是旋转量。
 *
 * ## 短轴怎么定
 *
 * 椭圆短轴 = `盘半径 × 张开度`，张开度 = `|视线 · 盘面法线|`。
 * 贴片烘焙时有一个固定的张开度，所以短轴要按 `当前张开度 / 烘焙张开度` 缩放。
 * 这是**平行投影下的精确关系**（不含透视近大远小，见 [GalaxyImpostor] 的说明）。
 *
 * @return 在相机背后、或投影退化（正好沿盘面法线看）时返回 `null`
 */
fun galaxyPlacementOf(
    galaxy: WorldGalaxy,
    impostor: GalaxyImpostor,
    camera: FlightCamera,
    widthPixels: Int,
    heightPixels: Int,
    verticalFovDegrees: Double,
): GalaxyPlacement? {
    val relative = galaxy.positionLightYears - camera.positionLightYears
    val depth = relative.dot(camera.forward)
    if (depth <= FlightCamera.MIN_DEPTH_LIGHT_YEARS) return null
    val distance = relative.length()
    if (distance <= 0.0) return null

    val focalPixels = FlightCamera.focalLengthPixels(heightPixels, verticalFovDegrees)
    val diskRadiusPixels = focalPixels * galaxy.diskRadiusLightYears / depth
    if (!diskRadiusPixels.isFinite() || diskRadiusPixels <= 0.0) return null

    val center = camera.project(
        galaxy.positionLightYears,
        widthPixels,
        heightPixels,
        verticalFovDegrees,
    ) ?: return null

    val viewDirection = relative * (1.0 / distance)
    val opennessNow = galaxy.opennessFor(viewDirection).coerceIn(MIN_OPENNESS, 1.0)
    val minorScale = (opennessNow / impostor.openness)
        .coerceIn(MIN_MINOR_SCALE, MAX_MINOR_SCALE)

    val lineOfNodes = galaxy.normal.cross(viewDirection)
    val screenMajorAxisRadians = if (lineOfNodes.length() < 1e-6) {
        // 正好沿盘面法线看：投影是个圆，长轴无定义，取 0 不会错。
        0.0
    } else {
        val probePoint = galaxy.positionLightYears +
            lineOfNodes.normalized() * galaxy.diskRadiusLightYears
        val probe = camera.project(probePoint, widthPixels, heightPixels, verticalFovDegrees)
        if (probe == null) {
            0.0
        } else {
            atan2(probe.yPixels - center.yPixels, probe.xPixels - center.xPixels)
        }
    }

    val majorHalf = diskRadiusPixels * PATCH_HALF_WIDTH_IN_RADII
    return GalaxyPlacement(
        center = center,
        diskRadiusPixels = diskRadiusPixels,
        majorHalfPixels = majorHalf,
        minorHalfPixels = majorHalf * minorScale,
        rotationRadians = screenMajorAxisRadians - Math.toRadians(impostor.majorAxisDegrees),
    )
}

/** 贴片半宽 / 盘半径。必须与 [GalaxyImpostor] 烘焙时的 `PATCH_MARGIN` 一致。 */
const val PATCH_HALF_WIDTH_IN_RADII: Double = 1.18

/** 短轴压扁的下限：完全侧视时也别压成一条不能采样的线。 */
const val MIN_MINOR_SCALE: Double = 0.10

/** 短轴压扁的上限：超过它就会采到贴片外（贴片只有烘焙角度的信息）。 */
const val MAX_MINOR_SCALE: Double = 1.15

/** 张开度下限：正侧视时 `openness → 0`，除零要拦住。 */
const val MIN_OPENNESS: Double = 0.03
