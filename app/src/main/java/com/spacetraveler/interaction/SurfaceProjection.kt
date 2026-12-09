package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/**
 * 面内归一化落点。
 *
 * 与 HUD / 控制条的贴图坐标同一套约定（[com.spacetraveler.hud.HudPanelPoint] 同义）：
 * `u` 从左边缘 0 到右边缘 1，`v` 从上边缘 0 到下边缘 1。
 *
 * @param u 横向归一化位置 0..1
 * @param v 纵向归一化位置 0..1
 */
data class SurfacePoint(val u: Float, val v: Float)

/**
 * 落点相对面平面的**离面容差**（米）。
 *
 * 为什么需要它：平台给的落点在正面、指尖有 1–2 cm 的手部追踪抖动，
 * 面板自己还有几毫米厚度；只判平面内矩形会把"明明贴在面板上"的点判掉。
 *
 * 为什么不能给大：本项目里 HUD 四屏、出舱弹窗、控制条全在 0.5–1.4 m 的一小团空间里，
 * 相邻两块面常常只差 5–20 cm。容差一大，**前面那块会把后面那块的点抢走**（点穿）。
 * 0.05 m 是"吸收抖动"与"不跨面"的折中，改动前先看 [SurfaceProjectionTest]。
 */
const val SURFACE_OFF_PLANE_TOLERANCE_M: Float = 0.05f

/**
 * 把一个**三维落点**投到一块矩形面上（纯函数，零 SDK）。
 *
 * ## 为什么是"点 → 面内坐标"而不是"射线 → 面内坐标"
 *
 * 平台的空间手势（`SpatialTapValue.position`）与手柄射线命中都给的是**表面上的点**。
 * 此前各模块各写一遍"射线与平面求交"，踩过两类坑（未归一化的方向把落点推过面、
 * 命中用的是上一帧姿态）。统一成"点投影"之后：
 *
 * - 不再有归一化问题（没有除法按 `|d|` 放大）；
 * - 调用方传进来的点已经由平台/射线在**本帧**算好，姿态就是本帧画出来的那一份。
 *
 * @param centerM 面中心（Stage 坐标，米）
 * @param toEye 面的**正面朝向**（指向观察者一侧，不必归一化）
 * @param upAxis 面的上方向（不必归一化；与 [toEye] 不平行）
 * @param widthM 面宽（米），必须 > 0
 * @param heightM 面高（米），必须 > 0
 * @param pointM 三维落点（Stage 坐标，米）
 * @param tolerance 命中容差（半宽 / 半高的放大倍数，只许 ≥ 1）
 * @param offPlaneToleranceM 离面距离上限（米），见 [SURFACE_OFF_PLANE_TOLERANCE_M]
 * @return 面内归一化落点；点不在面内 / 离面太远 / 几何退化时返回 `null`
 */
fun projectOnSurface(
    centerM: Vec3,
    toEye: Vec3,
    upAxis: Vec3,
    widthM: Float,
    heightM: Float,
    pointM: Vec3,
    tolerance: Float = 1f,
    offPlaneToleranceM: Float = SURFACE_OFF_PLANE_TOLERANCE_M,
): SurfacePoint? {
    if (!(widthM > 0f) || !(heightM > 0f)) return null
    val normal = toEye.normalized()
    if (normal == Vec3.ZERO) return null
    val right = Vec3.cross(upAxis.normalized(), normal).normalized()
    if (right == Vec3.ZERO) return null
    // 上方向用叉乘回算（而不是直接用传入的）：保证与 right / normal 正交，
    // 侧看或 up 带一点倾斜时归一化后的 v 不会偏
    val up = Vec3.cross(normal, right).normalized()
    if (up == Vec3.ZERO) return null

    val offset = pointM - centerM
    // 离面距离：超过厚度带就是"另一块面的点"，不能投影到本面
    if (abs(Vec3.dot(offset, normal)) > offPlaneToleranceM) return null

    val halfWidth = widthM * 0.5f * tolerance.coerceAtLeast(1f)
    val halfHeight = heightM * 0.5f * tolerance.coerceAtLeast(1f)
    val dx = Vec3.dot(offset, right)
    val dy = Vec3.dot(offset, up)
    if (abs(dx) > halfWidth || abs(dy) > halfHeight) return null
    // 归一化到**绘制尺寸**（不是容差后的尺寸）：容差只放宽"算不算点中"，
    // 落点在图上的位置必须仍按真实矩形算，否则条边缘的按钮会算到条外
    val u = dx / widthM + 0.5f
    // 图像第 0 行在顶部，与世界 +Y 相反
    val v = 0.5f - dy / heightM
    return SurfacePoint(u = u.coerceIn(0f, 1f), v = v.coerceIn(0f, 1f))
}

/**
 * 射线与平面求交，返回平面上的点（纯函数）。
 *
 * 只用于"手柄 / 调试注入的射线"这一类**没有现成落点**的生产者：它们同样把结果
 * 归一化成 [SpatialClick] 再进路由，所以下游只有一条路径。
 *
 * @param centerM 面中心（米）
 * @param toEye 面的正面朝向（不必归一化）
 * @param originM 射线起点（米）
 * @param direction 射线方向（**不必归一化**；本函数内部会归一化）
 * @return 交点（米）；射线与面平行、或交点在起点后方时返回 `null`
 */
fun rayPointOnPlane(centerM: Vec3, toEye: Vec3, originM: Vec3, direction: Vec3): Vec3? {
    val normal = toEye.normalized()
    if (normal == Vec3.ZERO) return null
    val unit = direction.normalized()
    if (unit == Vec3.ZERO) return null
    val denominator = Vec3.dot(unit, normal)
    // 与平面平行（含背面极浅角）：判不到，避免除以 0
    if (abs(denominator) < 1e-5f) return null
    val distance = Vec3.dot(centerM - originM, normal) / denominator
    if (distance <= 0f) return null
    return originM + unit * distance
}
