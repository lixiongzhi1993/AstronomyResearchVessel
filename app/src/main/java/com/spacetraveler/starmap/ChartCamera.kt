package com.spacetraveler.starmap

import kotlin.math.cos
import kotlin.math.sin

/**
 * 星图相机的三个轴（单位向量，超星系坐标）。
 *
 * 三个轴构成**右手基**：`right × up = −forward`（即 `right × up` 指向观察者身后）。
 * 这条关系是平移方向正确的前提 —— 建反了会让"往右拖"变成"往左移"。
 *
 * @param forward 从眼睛指向焦点。焦点就是瞄准圈钉住的那个世界点
 * @param right 画面右方向
 * @param up 画面上方向
 */
data class ChartCameraBasis(
    val forward: ChartVector,
    val right: ChartVector,
    val up: ChartVector,
)

/**
 * 星图的相机基。
 *
 * 与子项目 `ChartCamera` 同一套参数：眼睛在焦点后方 `1.65 × 视半径`，
 * 垂直半视场 32°。这样"视半径"就真的是画面边缘到焦点的距离 ——
 * 旋转/缩放不用另算矩阵，直接用 [basis] + 视半径就够了。
 */
object ChartCamera {

    /** 眼睛到焦点的距离 = 视半径 × 这个倍数。 */
    const val EYE_DISTANCE_IN_RADII: Double = 1.65

    /** 垂直半视场（弧度）。tan(32°) ≈ 0.62。 */
    const val HALF_FOV_RADIANS: Double = 0.5585

    /**
     * 由方位角与仰角算出相机基。
     *
     * ## 2026-11-13 修正两处符号
     *
     * 1. **正仰角 = 从上往下看**（与本节 KDoc 一直以来的约定一致）。旧实现的
     *    `forward.y = +sin(pitch)` 让正仰角变成"从下往上看"，与它自己的注释相反。
     * 2. `right = forward × 北`（旧实现是 `北 × forward`），于是 `right` 真的是画面右方。
     *    旧实现给的是镜像基，`panned(rightMpc = +1)` 实际把焦点推到画面左侧 ——
     *    星图移动方向与手指相反，只是此前没有触屏控件，一直没被发现。
     *
     * 两条都只影响**方向的正负**，不影响任何长度判据（视半径、捕获半径、壳半径）。
     *
     * @param yawRadians 方位角（弧度），0 = 从 +Z 方向看向 −Z
     * @param pitchRadians 仰角（弧度），正 = 从上往下看
     * @return forward / right / up
     */
    fun basis(yawRadians: Double, pitchRadians: Double): ChartCameraBasis {
        val cosPitch = cos(pitchRadians)
        val forward = ChartVector(
            cosPitch * sin(yawRadians),
            -sin(pitchRadians),
            -cosPitch * cos(yawRadians),
        ).normalized()
        // 世界上方向固定是超星系北，所以 right 永远水平 —— 星图不会侧倾
        val right = forward.cross(ChartVector.NORTH).normalized()
        val up = right.cross(forward).normalized()
        return ChartCameraBasis(forward = forward, right = right, up = up)
    }
}
