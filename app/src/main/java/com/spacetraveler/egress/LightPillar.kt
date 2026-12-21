package com.spacetraveler.egress

import java.util.Locale

/**
 * 接引光柱在**飞船局部坐标**里的竖直跨度（米）。
 *
 * ## 为什么要单独算这一小段
 *
 * 光柱是从出舱口外表面竖直打到地形接触面的一根圆柱，长度**随落点地形起伏变化**。
 * 如果把它写成常数，飞船落在斜坡上时光柱会插进地里或悬在半空 ——
 * 而这两件事在 `ON_SURFACE` 的近距离画面里非常明显。
 *
 * 计算本身是纯几何，所以放在领域层（不 import SDK），由 JVM 单测锁住；
 * 适配层只负责把 [lengthM] 写进圆柱的 Y 缩放、把 [centerLocalYM] 写进局部位置。
 *
 * ## 坐标系
 *
 * 全部是**飞船局部坐标**：原点在飞船模型原点、Y 向上、−Z 为机头方向。
 * 光柱沿飞船本地 +Y，所以船体偏航 / 未来的斜坡姿态都不需要在这里处理
 * （父实体已经带着那些旋转）。
 *
 * @param lengthM 光柱长度（米，恒 > 0）
 * @param centerLocalYM 圆柱中心在飞船局部的 Y（米）；圆柱网格的几何中心在自身原点
 * @param topWorldYM 光柱顶端（出舱口外表面）在世界里的 Y（米）
 * @param bottomWorldYM 光柱底端在世界里的 Y（米）＝ 落点地形接触面
 */
data class LightPillarSpan(
    val lengthM: Double,
    val centerLocalYM: Double,
    val topWorldYM: Double,
    val bottomWorldYM: Double,
)

/**
 * 接引光柱的几何口径（设计见 `docs/design/egress.md` §2.2）。
 *
 * 三条硬口径都写在这里，避免适配层与文档各说一套：
 *
 * | 项 | 值 | 理由 |
 * | --- | --- | --- |
 * | 半径 | [RADIUS_M] = 0.35 m | 与出舱口圆同量级；5 m 外仍看得见 |
 * | 方向 | 飞船本地 +Y | 负责人原话"竖直（相对飞船本身平面）" |
 * | 底端 | 落点地形接触面 | 与降落判定同一口径，不另算一套高度 |
 */
object LightPillar {

    /** 光柱半径（米）。0.35 m ≈ 出舱口半径，5 m 视距下约 8°，肉眼可辨。 */
    const val RADIUS_M: Double = 0.35

    /**
     * 最小可见长度（米）。
     *
     * 低于这个值就认为"出舱口贴着地面"（极端地形），不画光柱：
     * 长度为 0 的圆柱在平台上是退化几何，缩放 0 还会在矩阵求逆时变成 NaN。
     */
    const val MIN_VISIBLE_LENGTH_M: Double = 0.05

    /**
     * 「站在光柱里」的内圈半径（米）：水平距离小于它时**完全不画**光柱。
     *
     * 为什么必须是 0 而不是"变暗一点"：光柱是加法混合、且不剔除背面
     * （`MaterialCullingMode.NONE`）。相机**进到圆柱里面**时，四面内壁把整屏都加上
     * 一次 `(0.55, 0.78, 1.0)` —— 2026-11-24 实测均值 184.84（关掉飞船同一帧是 69.40），
     * 画面一片浅蓝白，地形与天空全被淹没。0.45 m = 半径 0.35 m + 0.10 m 余量，
     * 眼位在轴心 0.45 m 内时内壁必在视野里，只能整根不画。
     */
    const val BEACON_INSIDE_RADIUS_M: Double = 0.45

    /**
     * 光柱完全强度的水平距离（米）：超过它按原色 100% 画。
     *
     * 1.20 m ≈ 3.4 倍半径：绕到 1.2 m 外时圆柱的立体角已经很小，
     * 加法叠加不会把远处的天空顶亮（实测 5 m 外均值与关闭光柱差 < 2）。
     */
    const val BEACON_FULL_RADIUS_M: Double = 1.20

    /**
     * 光柱 / 光环按"相机与光柱轴心的水平距离"算出的加法强度（0…1）。
     *
     * 口径（纯函数，JVM 单测锁住）：
     *
     * ```
     * d ≤ 0.45 m            → 0        （站在光柱里：整屏会被加亮，必须不画）
     * 0.45 m < d < 1.20 m   → smoothstep 过渡
     * d ≥ 1.20 m            → 1        （看着它走，原色）
     * ```
     *
     * @param horizontalDistanceM 相机投影到水平面后与光柱轴心的距离（米）；
     *   非有限值按 1 处理（宁可亮一点，也不要因为坏数据把光柱整根吞掉）
     * @return 加法混合的强度系数，直接乘到基色 RGB 上
     */
    fun beaconIntensity(horizontalDistanceM: Double): Float {
        if (!horizontalDistanceM.isFinite()) return 1f
        if (horizontalDistanceM <= BEACON_INSIDE_RADIUS_M) return 0f
        if (horizontalDistanceM >= BEACON_FULL_RADIUS_M) return 1f
        val t =
            (horizontalDistanceM - BEACON_INSIDE_RADIUS_M) /
                (BEACON_FULL_RADIUS_M - BEACON_INSIDE_RADIUS_M)
        val smooth = t * t * (3.0 - 2.0 * t)
        return smooth.toFloat()
    }

    /**
     * 算一根光柱的跨度。
     *
     * ```
     * top    = 飞船原点世界 Y + 出舱口 Y（世界米，已乘显示缩放）
     * bottom = 落点处的地形接触面 Y
     * length = top − bottom
     * center = 出舱口 Y − length / 2      ← 世界米；光柱挂在**未缩放**的容器下
     * ```
     *
     * @param hatchLocalYM 出舱口相对飞船原点的 Y（米）。注意是**世界米**：
     *   值为 `HatchAnchor.yM × ShipLandingGear.DISPLAY_SCALE`（整机放大了，出舱口也跟着抬高）
     * @param shipOriginWorldYM 飞船原点在世界里的 Y（米，来自 [ShipPose.originHeightM]）
     * @param bottomWorldYM 光柱落点处的地形接触面高度（米）
     * @return `null` 表示长度不足 [MIN_VISIBLE_LENGTH_M]（或输入非有限），适配层应隐藏光柱
     */
    fun span(
        hatchLocalYM: Double,
        shipOriginWorldYM: Double,
        bottomWorldYM: Double,
    ): LightPillarSpan? {
        if (!hatchLocalYM.isFinite() || !shipOriginWorldYM.isFinite() || !bottomWorldYM.isFinite()) {
            return null
        }
        val topWorldYM = shipOriginWorldYM + hatchLocalYM
        val lengthM = topWorldYM - bottomWorldYM
        if (lengthM < MIN_VISIBLE_LENGTH_M) return null
        return LightPillarSpan(
            lengthM = lengthM,
            // 父实体（容器）不带缩放，因此中心直接用世界米；length 也是世界米
            centerLocalYM = hatchLocalYM - lengthM / 2.0,
            topWorldYM = topWorldYM,
            bottomWorldYM = bottomWorldYM,
        )
    }

    /**
     * 光柱跨度的日志行（调试口令 `egress status` 用）。
     *
     * 形如 `光柱槽位=1 长度=4.69m 顶=+4.686 底=-0.223`（世界 Y，米）。
     */
    fun spanLogLine(slot: Int, span: LightPillarSpan): String =
        String.format(
            Locale.US,
            "光柱槽位=%d 长度=%.2fm 顶=%+.3f 底=%+.3f",
            slot,
            span.lengthM,
            span.topWorldYM,
            span.bottomWorldYM,
        )
}
