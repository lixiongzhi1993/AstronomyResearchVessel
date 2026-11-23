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
     * 算一根光柱的跨度。
     *
     * ```
     * top    = 飞船原点世界 Y + 出舱口局部 Y
     * bottom = 落点处的地形接触面 Y
     * length = top − bottom
     * center = 出舱口局部 Y − length / 2      ← 局部坐标，父实体已带飞船姿态
     * ```
     *
     * @param hatchLocalYM 出舱口在飞船局部的 Y（米，来自 [HatchAnchor.yM]）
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
            // 父实体带飞船姿态，因此中心用局部 Y；length 是世界单位（飞船无缩放，1:1）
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
