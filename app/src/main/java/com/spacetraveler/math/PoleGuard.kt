package com.spacetraveler.math

import kotlin.math.abs

/**
 * **方向与参考轴"视为平行"的唯一判据**（极区退化保护）。
 *
 * ## 为什么必须只有一份（审查 2026-11-22 §3.1「极区退化三套阈值」）
 *
 * 同一个"东"被三处算过：
 *
 * | 谁 | 用途 | 改前阈值 |
 * | --- | --- | --- |
 * | [com.spacetraveler.navigation.SurfaceGeo.enuOf] | 经纬度读数、地形锚点 ENU | `0.9995`（距极点 1.8°） |
 * | [phaseBasisOf] | 圆面 UV、云场切向基 | `0.97`（距极点 14.1°） |
 * | [SkyToBodyFrame] | 天球系 → 天体固定系的 `right` 轴 | 叉积长度平方 `< 0.5`（45°） |
 *
 * 三套阈值意味着同一纬度在不同代码里换参考轴的时刻不同：**纬度 75.9°–88.2°** 之间，
 * `SurfaceGeo` 仍用真东 `cross(+Y, d)`，而 `phaseBasisOf` 已切到 `cross(+X, d)` ——
 * 2026-11-22 实测 76.5° 两处东向夹角 **126.2°**（`SurfaceBandBodyFrameConsistencyTest`）。
 * 表现是"圆面上的纹理朝向与地形锚点的东南北不是同一套"，并且只在极区附近出现。
 *
 * ## 阈值为什么是 0.9995（而不是 0.97）
 *
 * 叉积长度 `|cross(axis, d)| = √(1 − (d·axis)²)`：只有"与参考轴平行"才退化，
 * 与"离赤道多远"无关。`0.9995 = cos 1.81°`，此时叉积长度仍有 0.032 ——
 * **双精度下归一化完全稳定**（噪声要到 1e-16 量级才出现）。
 * 用 0.97 会在距极点 14° 就把整片极区切到备用参考轴，等于人为放大"无意义区"，
 * 而经纬度读数（`SurfaceGeo` 的真东）不能跟着改 —— 那会让经度在高纬不连续。
 *
 * 所以三处统一到"最保守"的那个：**只要真东还有定义就用真东**。
 */
object PoleGuard {

    /**
     * 方向与参考轴视为平行的余弦下限：`cos 1.81° ≈ 0.9995`。
     *
     * 高于它时（`|dot| ≥ 0.9995`）切向轴不可复现，必须换参考轴。
     * 这个数就是全项目的唯一真值，**不要再在别处写 0.97 / 0.9995 / 0.5**。
     */
    const val PARALLEL_DOT: Double = 0.9995

    /**
     * 方向与参考轴是否"平行到不可用"（叉积不足以定出一根稳定的切向轴）。
     *
     * @param direction 待判方向（不必单位化；零向量视为退化）
     * @param referenceAxis 参考轴（不必单位化）
     * @return `true` = 两者夹角小于约 1.81°，切向轴必须换参考轴
     */
    fun isParallel(direction: DoubleVec3, referenceAxis: DoubleVec3): Boolean {
        val unit = direction.normalized()
        val axis = referenceAxis.normalized()
        if (unit.lengthSquared() < 0.5 || axis.lengthSquared() < 0.5) return true
        return abs(DoubleVec3.dot(unit, axis)) >= PARALLEL_DOT
    }

    /**
     * 从候选轴里挑第一根**不与 [direction] 平行**的参考轴。
     *
     * 调用方按语义排序候选（例：极轴 → `+X` → `+Z`），本函数只负责判据；
     * 全部候选都平行时返回最后一个（此时任何选择都只是"稳定即可"）。
     *
     * @param direction 待判方向（不必单位化）
     * @param candidates 候选参考轴（按优先级；不得为空）
     * @return 第一根可用参考轴；全部不可用时返回 `candidates.last()`
     */
    fun firstUsableAxis(direction: DoubleVec3, candidates: List<DoubleVec3>): DoubleVec3 {
        require(candidates.isNotEmpty()) { "候选参考轴不能为空" }
        return candidates.firstOrNull { !isParallel(direction, it) } ?: candidates.last()
    }
}
