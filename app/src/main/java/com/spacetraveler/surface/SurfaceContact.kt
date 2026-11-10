package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.sqrt

/**
 * 解析高度场的**接触判定**（`landing-and-terrain.md` §7.2「不能穿地」）。
 *
 * ## 为什么是纯函数 + 双精度
 *
 * 判定要在离地 5 m 的尺度上做，而船位与行星中心都存成 AU（1 AU ≈ 1.5×10¹¹ m）。
 * 用 `Float` 表示 AU 坐标时，1 AU 处的 ULP 约 **9 km**（`Vec3` 就是 Float）——
 * 拿它算"离地 5 m"等于在噪声里找信号。所以这里一律收 `DoubleVec3`，
 * 中间不经过任何浮点投影，并且不持有 SDK 对象，可以在 JVM 单测里逐米验证。
 *
 * ## 为什么是"扫掠"而不是"单点"
 *
 * 亚光速上限 200 km/s，一帧 16 ms 走 **3.2 km**；地球地形最细特征约 2.5 km，
 * 所以**单点采样会整座山漏过去**。沿本帧位移取 [SWEEP_SAMPLES] 个点（间隔约 200 m），
 * 取最小高度 —— 这与设计文档 §7.2 的 `K=8` 是同一件事，点数取得更多是因为
 * 这里的位移跨得更快（§7.2 写的是"沿本帧位移采样"，没有固定 K）。
 */
object SurfaceContact {

    /**
     * 一帧位移上的扫掠采样点数。
     *
     * 200 km/s × 16 ms = 3.2 km，除以 16 得 200 m —— 远小于最细地形特征（约 2.5 km），
     * 所以不会漏掉一座山脊。再少（8 点 = 400 m）在极陡地形上仍有漏采风险；
     * 再多只是线性增加高度场采样成本，收益已经饱和。
     */
    const val SWEEP_SAMPLES = 16

    /**
     * 「已接触」的离地高度（米）：与 [SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M] 同源。
     *
     * 直接把 T4 的进入门槛拿来当碰撞面，避免"落地视图的门槛"与"撞停高度"两处各写一个数
     * —— 差一层的话玩家会悬在 5 m 却看到 T3 的地形视图，或者反过来。
     */
    val HOVER_ALTITUDE_M: Double = SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M

    /**
     * 一次高度采样的结果。
     *
     * @param altitudeM 真实离地高度（米，相对 `平均球面 + 高度场`；负 = 已在地形内部）
     * @param directionUnit 从天体中心指向该采样点的单位方向（天体坐标系）
     */
    class Sample(
        val altitudeM: Double,
        val directionUnit: DoubleVec3,
    )

    /**
     * 求单点的真实离地高度。
     *
     * `h = |船位 − 天体中心| − (表面半径 + heightM(方向))`。
     *
     * @param shipAu 船位（AU，系内局部坐标）
     * @param bodyCenterAu 天体中心（AU，同一坐标）
     * @param surfaceRadiusM 天体**平均球面**半径（米，不含地形起伏）
     * @param field 高度场（米，相对平均球面）
     * @return 采样结果；船位与中心重合（退化）时方向取零向量、高度为负无穷前的保守值
     */
    fun sample(
        shipAu: DoubleVec3,
        bodyCenterAu: DoubleVec3,
        surfaceRadiusM: Double,
        field: TerrainHeightField,
    ): Sample {
        val dx = shipAu.x - bodyCenterAu.x
        val dy = shipAu.y - bodyCenterAu.y
        val dz = shipAu.z - bodyCenterAu.z
        val distanceM = sqrt(dx * dx + dy * dy + dz * dz) * SurfaceProximity.METERS_PER_AU
        val direction =
            if (distanceM <= MIN_DIRECTION_DISTANCE_M) {
                // 退化：船正好在球心。方向取零向量，高度按"中心到平均球面"算，
                // 调用方（刷回）会把它推到 −Z 方向，与 SurfaceProximity 的退化处理一致。
                DoubleVec3.ZERO
            } else {
                DoubleVec3(dx, dy, dz).normalized()
            }
        return Sample(distanceM - surfaceRadiusM - field.heightM(direction), direction)
    }

    /**
     * 沿 `fromAu → toAu` 扫掠，返回**最小**离地高度的采样。
     *
     * 起点也采样（`t = 0`），因为"上一帧就已经在地形里"（例如被别处的逻辑写进来）
     * 必须能被本帧发现；终点也采样（`t = 1`），否则最后一小段会漏。
     *
     * @param fromAu 本帧起点（AU，通常是上一帧船位）
     * @param toAu 本帧终点（AU）
     * @param bodyCenterAu 天体中心（AU）
     * @param surfaceRadiusM 平均球面半径（米）
     * @param field 高度场
     * @param samples 采样点数，至少 2（起点与终点）
     * @return 最小高度的采样；[samples] 越界时按 2 处理
     */
    @Suppress("LongParameterList")
    fun minimumAlong(
        fromAu: DoubleVec3,
        toAu: DoubleVec3,
        bodyCenterAu: DoubleVec3,
        surfaceRadiusM: Double,
        field: TerrainHeightField,
        samples: Int = SWEEP_SAMPLES,
    ): Sample {
        val count = samples.coerceAtLeast(2)
        var best = sample(fromAu, bodyCenterAu, surfaceRadiusM, field)
        for (index in 1 until count) {
            val fraction = index.toDouble() / (count - 1).toDouble()
            val probe =
                DoubleVec3(
                    fromAu.x + (toAu.x - fromAu.x) * fraction,
                    fromAu.y + (toAu.y - fromAu.y) * fraction,
                    fromAu.z + (toAu.z - fromAu.z) * fraction,
                )
            val candidate = sample(probe, bodyCenterAu, surfaceRadiusM, field)
            if (candidate.altitudeM < best.altitudeM) best = candidate
        }
        return best
    }

    /**
     * 判定"是否需要刷回并逼停"：最小离地高度已到 [HOVER_ALTITUDE_M] 或更低。
     *
     * @param minimumAltitudeM [minimumAlong] 的读数（米）
     */
    fun hasTouchedDown(minimumAltitudeM: Double): Boolean {
        if (!minimumAltitudeM.isFinite()) return false
        return minimumAltitudeM <= HOVER_ALTITUDE_M
    }

    /**
     * 从"最小采样的方向"反算刷回距离：`表面半径 + 该方向的地形高度 + 悬停高度`（米）。
     *
     * @param sample [minimumAlong] 的返回值
     * @param surfaceRadiusM 平均球面半径（米）
     * @param field 高度场
     * @return 目标球心距（米）；方向退化时返回 `表面半径 + 悬停高度`
     */
    fun holdDistanceM(
        sample: Sample,
        surfaceRadiusM: Double,
        field: TerrainHeightField,
    ): Double {
        val terrainHeightM =
            if (sample.directionUnit.lengthSquared() < MIN_DIRECTION_DISTANCE_M) 0.0
            else field.heightM(sample.directionUnit)
        return surfaceRadiusM + terrainHeightM + HOVER_ALTITUDE_M
    }

    /** 方向判零的下限（米）：低于它就当作"船在球心"，与 `DoubleVec3` 的归一化阈值同量级。 */
    private const val MIN_DIRECTION_DISTANCE_M = 1e-6
}
