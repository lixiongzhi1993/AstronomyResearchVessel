package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.PoleGuard
import com.spacetraveler.navigation.SurfaceEnu
import com.spacetraveler.navigation.SurfaceGeo

/**
 * **锚点系**：T3 真几何地形在双精度天体坐标与单精度渲染坐标之间的唯一桥梁
 * （`design/landing-and-terrain.md` §4.2）。
 *
 * ## 为什么必须有它
 *
 * 地球半径 6 371 km，单精度在该量级的最小可分辨位移约 **0.76 m**
 * （`ADR-0003`）：直接把天体坐标当顶点坐标，脚下会抖成"沙砾"。
 * 所以顶点一律存**块内相对坐标**（[TerrainChunkMeshBuilder] 已经这么做），
 * 再由本类把"体坐标（米）"投到锚点的 ENU 基上，只把几公里以内的量交给渲染。
 *
 * ## 坐标约定
 *
 * 局部系是标准右手 ENU，**分量顺序 `(x = 东, y = 北, z = 上)`**：
 * `east × north = up`，行列式为 +1。渲染层要的是 Stage 坐标，那是**适配层**的事
 * （`terrainRoot` 的 Transform），本类不出 Stage 值 —— 领域层不 import 平台 SDK
 * （`modular-decoupling.mdc`）。
 *
 * ## 锚点重定
 *
 * 锚点不跟着每一帧走：当某点在本系里超过 [REBASE_DISTANCE_M] 才重定，
 * 否则每次位移都要重写全部顶点（§4.2 的"分摊到多帧"之前提）。
 *
 * @param anchorDirection 锚点方向（天体坐标，单位向量）
 * @param bodyRadiusM 天体平均半径（米）——只用于把方向换算成体坐标位置
 * @param anchorAltitudeM 锚点离**平均球面**的高度（米），不是离地形
 * @param referenceAxis 定"东"的参考轴（天体坐标）。默认取天体坐标系 +Y（近似自转轴）；
 *   它与 [up] 的夹角小于约 1.8°（极区）时自动退到 +X、再退到 +Z
 */
class SurfaceFrame(
    anchorDirection: DoubleVec3,
    val bodyRadiusM: Double,
    val anchorAltitudeM: Double = 0.0,
    referenceAxis: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0),
) {
    /** 锚点方向（天体坐标，单位向量）。 */
    val anchorDirection: DoubleVec3 = anchorDirection.normalized()

    /** 锚点的体坐标位置（米）。 */
    val anchorPositionM: DoubleVec3 =
        this.anchorDirection * (bodyRadiusM + anchorAltitudeM)

    /**
     * 当地 ENU 基（`x = 东, y = 北, z = 上`）。
     *
     * 方向与极区退化保护**只有一份实现**（[SurfaceGeo.enuOf]）；本类不自己叉乘，
     * 否则"用哪个北"会在这两处漂成两套（`SurfaceAttitude` 也要读同一份）。
     * 输入方向退化（零向量）时退回一组固定正交基：宁可原地不动，也不要 NaN 扩散。
     */
    private val enu: SurfaceEnu =
        SurfaceGeo.enuOf(anchorDirection, referenceAxis)
            ?: SurfaceEnu(
                up = DoubleVec3(0.0, 0.0, 1.0),
                east = DoubleVec3(1.0, 0.0, 0.0),
                north = DoubleVec3(0.0, 1.0, 0.0),
            )

    /** 上方向 = 锚点处的地表法线（球面近似）。 */
    val up: DoubleVec3 = enu.up

    /**
     * 东方向：`参考轴 × up` 归一化。
     *
     * 退化保护：参考轴与 [up] 夹角小于约 1.8°（极区）时换用 +X，仍退化再用 +Z。
     * 极区没有绝对意义上的东，这里只要求"存在一组稳定正交基"。
     */
    val east: DoubleVec3 = enu.east

    /** 北方向：`up × east`（右手 ENU，已归一化）。 */
    val north: DoubleVec3 = enu.north

    /**
     * 当地 ENU 的一个方向 → **天体坐标系**单位向量。
     *
     * 云场、地形高度场等"固定在天体上"的程序化场都只认天体坐标系，
     * 而天空穹顶 / 云穹顶的顶点在**当地 ENU**（x 东、y 北、z 上）。这里是二者唯一的换基入口：
     * 换基错了会让"贴地那一刻天上的云整体换一片"（`CloudField` 的云系在 290 km 尺度上有结构）。
     *
     * @param elevationRad 仰角（弧度，地平线以上为正）
     * @param azimuthRad 方位角（弧度，0 = 北、+π/2 = 东）
     * @return 天体坐标系单位向量（`east·cosE·sinA + north·cosE·cosA + up·sinE`）
     */
    fun directionOf(elevationRad: Double, azimuthRad: Double): DoubleVec3 {
        val cosElevation = kotlin.math.cos(elevationRad)
        val localEast = cosElevation * kotlin.math.sin(azimuthRad)
        val localNorth = cosElevation * kotlin.math.cos(azimuthRad)
        val localUp = kotlin.math.sin(elevationRad)
        return DoubleVec3(
            east.x * localEast + north.x * localNorth + up.x * localUp,
            east.y * localEast + north.y * localNorth + up.y * localUp,
            east.z * localEast + north.z * localNorth + up.z * localUp,
        )
    }

    /**
     * 体坐标（米）→ 锚点系（米）。
     *
     * @param bodyPointM 天体坐标系下的点（米），典型量级 6.4e6
     * @return `(x = 东, y = 北, z = 上)`；量级由到锚点的距离决定，几公里以内才该交给渲染
     */
    fun toAnchorFrame(bodyPointM: DoubleVec3): DoubleVec3 {
        val offset = bodyPointM - anchorPositionM
        return DoubleVec3(
            DoubleVec3.dot(offset, east),
            DoubleVec3.dot(offset, north),
            DoubleVec3.dot(offset, up),
        )
    }

    /**
     * 体坐标（米）→ **锚点为原点的体固定系**（米）：只做平移，不旋转。
     *
     * ## 为什么渲染层要用这个、而不是 [toAnchorFrame]
     *
     * 地形块的网格顶点是在**体固定系**里算的（`TerrainChunkMeshBuilder`：
     * `direction × (R + h) − anchorPosition`，方向与锚点都是体坐标）。所以挂到
     * `terrainRoot` 下时，块内偏移必须与顶点用**同一个系**，`terrainRoot` 的旋转
     * 只能是"体固定系 → Stage"（`skyRotation`）。
     *
     * 2026-11-17 踩到的坑：这里曾用 [toAnchorFrame]（ENU 投影）给块偏移，而旋转是按
     * ENU 基（`quatFromBasis(east, north, up)`）装的 —— 两处对同一个顶点做了**两次**
     * 不同的旋转，锚向 `(0,0,−1)` 时等价于绕 Y 转 180°（`diag(−1,1,−1)`），
     * 地面被翻到眼睛**上方**、法线也翻过来，画面里是一堵黑墙填满整扇窗。
     * 这个偏移量还必须是体固定系：片元着色器（切片 F2）用 object 坐标重建噪声格号，
     * 每块各用一套 ENU 会让相邻块的噪声坐标不是同一个全局系，接缝会重新出现。
     *
     * 量级与 [toAnchorFrame] 相同（到锚点的距离），几公里以内才该交给渲染。
     *
     * @param bodyPointM 天体坐标系下的点（米），典型量级 6.4e6
     * @return 以锚点为原点的体固定系偏移（米）
     */
    fun toBodyOffset(bodyPointM: DoubleVec3): DoubleVec3 = bodyPointM - anchorPositionM

    /**
     * 这一点是否需要重定锚点。
     *
     * 判据用局部系的**模长**而不是到锚点的斜距：`|scene| > 10 km` 在 `ADR-0003` §2.2
     * 第 3 条里就是缺陷，所以 [REBASE_DISTANCE_M] 必须显著小于它（留出块半径的余量）。
     */
    fun needsRebase(bodyPointM: DoubleVec3): Boolean =
        toAnchorFrame(bodyPointM).length() > REBASE_DISTANCE_M

    /** 一行读数，用于 `T3-` 日志与排查。 */
    fun describe(): String =
        "锚点方向=${"%.4f,%.4f,%.4f".format(anchorDirection.x, anchorDirection.y, anchorDirection.z)} " +
            "高度=${"%.1f".format(anchorAltitudeM)}m 半径=${"%.0f".format(bodyRadiusM)}m"

    companion object {
        /**
         * 锚点重定距离（米）。
         *
         * 取 4 km：块边长最大 40 km 时块内坐标 ≤ 20 km（单精度误差 1.2 cm，远带可接受），
         * 而 4 km 的锚点偏移让顶点分量稳定在"几公里"这一档，近带误差 < 1 mm。
         * 上限还有 `ADR-0003` 的 10 km：4 km 留了 2.5 倍余量。
         */
        const val REBASE_DISTANCE_M = 4_000.0

        /**
         * 参考轴与上方向的余弦下限：低于它才算"可用参考轴"。
         *
         * **唯一真值在 [PoleGuard.PARALLEL_DOT]**；真正的退化保护在
         * [SurfaceGeo.enuOf]，这里保留常量只为既有测试与调用方仍能读到。
         */
        const val POLE_GUARD_DOT: Double = PoleGuard.PARALLEL_DOT
    }
}
