package com.spacetraveler.galaxy

import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3

/**
 * **团外深空锚点**：把"在星系盘内沿径向飞出去的那段距离"折算成星图全局坐标。
 *
 * ## 为什么需要它
 *
 * 飞出星系盘的那一刻，层级三级全空，星图解析不出坐标（[BUG-0198]）。但飞船并没有消失：
 * 它在"母星系位置 + 沿径向飞出去的距离"上。盘内径向位移由 `GalacticOdometry` 精确给出
 * （`rawRadiusKpc`），星图位置由 `StarMapTargets` 给出 —— 两者原点都是星系中心，
 * 所以把前者的半径套到后者的方向上，就是越界点。
 *
 * ## 为什么是"缩放到目标半径"而不是"加一个位移向量"
 *
 * `GalacticOdometry` 追踪的是**半径**（`rawRadiusKpc`），它判越界用的也是半径。
 * 若改成一版"位移向量相加"，就得另外定义"天球方向 → 星图方向"的旋转；
 * 那套旋转目前只存在于星系模型系（[GalacticFrame]），与星图坐标轴是否同一套没有依据。
 * 用半径缩放只需要一个前提：**星图原点 = 星系中心**（已经是事实）。
 *
 * ## 已知偏差（写在这里，别当它精确）
 *
 * 玩家若切向飞出（不是沿径向），锚点会被放在"同半径、同方向"的位置上，
 * 与真实位置差一个切向分量。误差量级 = 越界前的切向移动距离，最大约一个盘半径。
 * 这不影响"回家"（返航方向仍是从母星系指向外），也不影响重启后的"还在同一片深空"；
 * 精确到切向的锚点要等"天球→星图"方向契约定下来再做。
 *
 * [BUG-0198]: ../../../../../../docs/bugs/BUG-0198-out-of-galaxy-deep-space-no-chart-coordinate.md
 */
object IntergalacticAnchor {

    /**
     * 由"飞出盘时的星图位置"与"越界半径"算出锚点。
     *
     * @param basePositionLy 越界前最后一次可解析的星图位置（光年，原点 = 星系中心）
     * @param targetRadiusKpc 越界那一刻的半径（kpc，来自 `GalacticOdometry.rawRadiusKpc`）
     * @param fallbackDirection 基线落在星系中心（母星系：星图坐标就是原点）时用来定方向的
     *   单位向量（天球系的船头方向）。母星系**没有**可缩放的径向分量，只能靠船头补一个
     *   "从盘心沿航向走了边界半径"的位置；不给方向时保持原样（调用方按无锚点处理）
     * @return 锚点（光年）；输入不可用时原样返回 [basePositionLy]（宁可不缩，也不要返回 NaN）
     */
    fun of(
        basePositionLy: UniversalPosition,
        targetRadiusKpc: Double,
        fallbackDirection: Vec3 = Vec3.ZERO,
    ): UniversalPosition {
        if (!basePositionLy.isFinite) return basePositionLy
        if (!targetRadiusKpc.isFinite() || targetRadiusKpc <= 0.0) return basePositionLy
        val targetRadiusLy = targetRadiusKpc * GalacticOdometry.LIGHT_YEARS_PER_KPC
        val baseRadiusLy = basePositionLy.lengthLy
        if (!baseRadiusLy.isFinite() || baseRadiusLy <= MINIMUM_RADIUS_LY) {
            // 位置正好在原点（母星系，或在盘心越界）：没有径向分量可缩放，改用航向补半径。
            // 不补的结果是锚点 = 0 —— 越界后写成"在银心"，重启会被当坏数据丢掉（2026-12-05 实测）。
            val length = fallbackDirection.length()
            if (!length.isFinite() || length <= MIN_DIRECTION_LENGTH) return basePositionLy
            val unitX = fallbackDirection.x / length
            val unitY = fallbackDirection.y / length
            val unitZ = fallbackDirection.z / length
            return UniversalPosition(
                unitX * targetRadiusLy,
                unitY * targetRadiusLy,
                unitZ * targetRadiusLy,
            )
        }
        val scale = targetRadiusLy / baseRadiusLy
        if (!scale.isFinite() || scale <= 0.0) return basePositionLy
        return UniversalPosition(
            basePositionLy.xLy * scale,
            basePositionLy.yLy * scale,
            basePositionLy.zLy * scale,
        )
    }

    /**
     * 判定"这个位置能不能当锚点"的下限（光年）。
     *
     * 取 1 ly：[UniversalPosition.ORIGIN_TOLERANCE_LY] 的同一个量级 —— 低于它就是"在星系中心"，
     * 没有可用的方向。用同一个数值避免两处判据漂移。
     */
    private const val MINIMUM_RADIUS_LY: Double = UniversalPosition.ORIGIN_TOLERANCE_LY

    /**
     * 方向向量的最小长度（无量纲）。
     *
     * 与 [MINIMUM_RADIUS_LY] 不是一回事：那个是"位置落在星系中心"的**光年**判据，
     * 这个是"方向能否归一化"的**向量长度**判据。曾经混用一次，单位向量长度 1.0
     * 小于等于 1 ly 容差 ⇒ 母星系永远补不上边界半径（2026-12-05 单测抓到）。
     */
    private const val MIN_DIRECTION_LENGTH: Float = 1e-6f
}
