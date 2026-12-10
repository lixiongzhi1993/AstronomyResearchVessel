package com.spacetraveler.cockpit

import com.spacetraveler.room.occlusion.SupportSlab

/**
 * **座舱三件套该站在什么高度上**（纯函数，JVM 可测）。
 *
 * ## 为什么不是"地板高度"
 *
 * 平台给的 Stage 原点不在地板上（本机模拟器房间地板基准 `y = +0.39 m`，见 BUG-0253），
 * 所以"地板基准"本身就要从扫描结果里取。但**只抬到地板还不够**：
 * 用户 2026-12-03 的取舍是"像放在床上一样" —— 三件套的足迹压在床的矩形里，
 * 玩家期望它们站在**床面**上（床面 `y = 1.18 m`），只让下沿被床遮一点。
 *
 * 所以这里取"足迹下方**最高的**那块可承载面"：
 *
 * 1. 只认俯视重叠面积 ≥ 足迹一半的面（蹭到一点边角的柜子不算）；
 * 2. 顶面必须低于眼睛 [EYE_CLEARANCE_M]（否则等于把仪表台摆到脸前）；
 * 3. 结果不低于扫描地板（地板是兜底承载面）。
 *
 * ## 为什么加 [SURFACE_CLEARANCE_M]
 *
 * 底面与承载面共面会 z-fighting（遮挡材质写深度之后更明显），所以抬 4 mm。
 *
 * 注意这**不是**托盘显示件的那个抬升量：托盘显示件要"浮起来"是**观感要求**
 * （`CockpitLayout.TRAY_DISPLAY_LIFT_M` = 30 mm，读者要看出它悬在盘面上方）；
 * 这里只是**防共面闪烁**的净空，抬多了仪表台会明显离地/离桌，反而穿帮。
 */
object CockpitSupportSurface {

    /** 底面离承载面的净空（米）：4 mm，防共面闪烁。 */
    const val SURFACE_CLEARANCE_M: Float = 0.004f

    /** 顶面至少要比眼睛低这么多（米）：0.55 m ≈ 站/坐姿的胸前，避免"仪表台贴脸"。 */
    const val EYE_CLEARANCE_M: Float = 0.55f

    /** 承载面与足迹的最小重叠比例：低于这个不算"站在它上面"。 */
    const val MIN_OVERLAP_FRACTION: Float = 0.5f

    /** 座舱三件套的俯视足迹（米，**与调用方传入的承载面同一坐标系**）。 */
    data class Footprint(
        val minXM: Float,
        val maxXM: Float,
        val minZM: Float,
        val maxZM: Float,
    ) {
        /** 足迹俯视面积（平方米）。 */
        val areaM2: Float
            get() = (maxXM - minXM).coerceAtLeast(0f) * (maxZM - minZM).coerceAtLeast(0f)

        /**
         * 俯视平移一份足迹（纯平移，米）。
         *
         * 为什么需要：足迹是按 `CockpitLayout` 的**装配根常量**写的（Stage 口径），
         * 而承载面来自房间扫描，可能已经换到**内容空间**。两边不同域时重叠判据
         * 会整体偏一个房间向量 —— 于是仪表台可能"站在床旁边却按站在床上摆"。
         * 组合根用与装配根同一个平移量换一次，两边就同域了。
         *
         * @param dx X 方向平移（米）
         * @param dz Z 方向平移（米）
         */
        fun shiftedBy(dx: Float, dz: Float): Footprint =
            if (dx == 0f && dz == 0f) {
                this
            } else {
                Footprint(
                    minXM = minXM + dx,
                    maxXM = maxXM + dx,
                    minZM = minZM + dz,
                    maxZM = maxZM + dz,
                )
            }
    }

    /**
     * 三件套的固定足迹：包围仪表台 / 推杆 / 摇杆三个装配根（各留半尺寸余量）。
     *
     * 数值来自 `CockpitLayout`：仪表台 `z = −0.98`、推杆/摇杆 `x = ±0.60, z = −0.54`（2026-12-09 后移 0.30 m）；
     * 仪表台外观半尺寸约 0.50×0.40 m，推杆/摇杆半尺寸约 0.16×0.14 m。
     */
    fun footprintM(): Footprint =
        Footprint(
            minXM = -0.78f,
            maxXM = 0.78f,
            minZM = -1.28f,
            maxZM = -0.40f,
        )

    /**
     * 三件套的放置高度（米，Stage 坐标）。
     *
     * @param footprint 三件套足迹
     * @param slabs 房间里的可承载面（家具顶面 + 地板）
     * @param floorYM 扫描到的地板基准（米）；`null` = 没扫到地板
     * @param eyeYM 眼位高度（米）
     * @return 放置高度 = `max(地板基准, 足迹下最高的合格承载面) + 净空`；
     *   没有任何候选时退回"地板基准 + 净空"，地板也没有时退回 0
     */
    fun supportYM(
        footprint: Footprint,
        slabs: List<SupportSlab>,
        floorYM: Float?,
        eyeYM: Float,
    ): Float {
        val floor = floorYM ?: 0f
        val best = supportingSlab(footprint, slabs, eyeYM)?.topYM ?: floor
        return maxOf(floor, best) + SURFACE_CLEARANCE_M
    }

    /**
     * 被采用的那块面（日志用）：与 [supportYM] 同一套判据，返回足迹下**最高**的合格面。
     *
     * 分开返回是为了让读数能写出"站在床面上（1.18 m）"而不是只有一个数字。
     *
     * @param footprint 三件套足迹
     * @param slabs 房间里的可承载面
     * @param eyeYM 眼位高度（米）
     * @return 最高的合格面；没有时 `null`（此时用扫描地板兜底）
     */
    fun supportingSlab(
        footprint: Footprint,
        slabs: List<SupportSlab>,
        eyeYM: Float,
    ): SupportSlab? {
        val ceilingLimit = eyeYM - EYE_CLEARANCE_M
        val neededOverlap = footprint.areaM2 * MIN_OVERLAP_FRACTION
        return slabs
            .filter { it.topYM <= ceilingLimit }
            .filter {
                it.overlapAreaM2(footprint.minXM, footprint.maxXM, footprint.minZM, footprint.maxZM) >=
                    neededOverlap
            }
            .maxByOrNull { it.topYM }
    }
}
