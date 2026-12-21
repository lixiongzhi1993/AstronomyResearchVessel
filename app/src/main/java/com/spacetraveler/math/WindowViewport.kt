package com.spacetraveler.math

/**
 * 一扇舷窗在 **Stage 坐标**里的平面位姿（米）。
 *
 * ## 为什么需要它
 *
 * 眼到窗的距离不足以决定"窗面在哪个方向"：窗可能开在任意一面墙、任意朝向，
 * 而 T2 的投影必须知道 **窗面内的两轴** 才能把纹素变成一条射线。
 * 只给窗心坐标的话，"窗面朝哪、多宽多高"全部缺失，投影会整体错位。
 *
 * ## 为什么放在 `math`（ADR-0025）
 *
 * 它是**两轴正交的窗面坐标系**：纯几何值对象，不认行星、不认渲染、不碰 SDK。
 * `universe`（天空投影）、`surface`（窗面光栅）、`porthole`（舷窗世界）、
 * `window`（窗面记录）都要用它；留在 `surface` 会让 `universe → surface`
 * 为一个几何量付一条包间依赖。与 `Vec3` / `DoubleVec3` 同级放在 `math`。
 *
 * ## 坐标与单位
 *
 * - 一律 **Stage 坐标**（原点在玩家脚下、Y 向上、−Z 为正前方），单位米；
 * - [rightAxis] / [upAxis] / [normalAxis] 都是**单位向量**且互相正交；
 * - [normalAxis] 指向**房间内侧**（朝玩家），所以"窗外的世界"在 `−normalAxis` 一侧。
 *
 * @param centerM 窗面中心（米）
 * @param rightAxis 窗面内水平轴（单位）
 * @param upAxis 窗面内竖直轴（单位）
 * @param normalAxis 窗面法线，指向房间内（单位）
 * @param halfWidthM 沿 [rightAxis] 的半宽（米，> 0）
 * @param halfHeightM 沿 [upAxis] 的半高（米，> 0）
 */
data class WindowViewport(
    val centerM: DoubleVec3,
    val rightAxis: DoubleVec3,
    val upAxis: DoubleVec3,
    val normalAxis: DoubleVec3,
    val halfWidthM: Double,
    val halfHeightM: Double,
) {
    /**
     * 窗面上的归一化坐标 `(u, v)` 对应的世界点。
     *
     * `u = 0` 取左边缘、`u = 1` 取右边缘；`v = 0` 取**下**边缘、`v = 1` 取上边缘。
     * 这与贴图的 `uv0` 约定一致（`v` 向上增长），而**图像行**的 0 行是顶部，
     * 两者的翻转在 `SurfaceViewRasterizer` 里一次性处理。
     */
    fun planePointAt(u: Double, v: Double): DoubleVec3 =
        centerM +
            rightAxis * ((2.0 * u - 1.0) * halfWidthM) +
            upAxis * ((2.0 * v - 1.0) * halfHeightM)
}
