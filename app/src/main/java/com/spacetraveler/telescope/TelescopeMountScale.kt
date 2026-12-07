package com.spacetraveler.telescope

import java.util.Locale

/**
 * 望远镜的**安装组合**：整机、俯仰轴高、舷窗窗心高与窗半径**共用一个缩放因子** [scale]。
 *
 * ## 为什么必须原子重算
 *
 * 竖直目镜要求眼睛比眼杯顶高 10–15 cm；玩家的眼高在 1.36–1.73 m 之间变化。
 * 整机要缩，**舷窗也必须跟着缩**：球冠的球心在望远镜转轴上，只缩望远镜不缩窗，
 * "球心在转轴上"立刻失效，最高身高那档的光锥会压到窗框
 * （`plans/2026-11-30-telescope-development-plan.md` §5.2 第 2 条）。
 *
 * 所以本类把四样绑在一个不可变对象里：调用方拿到一份 [TelescopeMountScale] 就同时拿到
 * 全部几何量，不存在"缩了望远镜、没缩窗"的中间态。
 *
 * @param scale 整机缩放因子 `s`（无量纲，夹在 `[MIN_SCALE, MAX_SCALE]`）
 * @param eyeHeightM 实际采用的站姿眼高（米）
 * @param usedDefaultEyeHeight 是否因为读数缺失 / 非法而用了默认眼高
 * @param eyecupTopM 目镜眼杯顶高度（米，相对地面）
 * @param axisHeightM 俯仰轴高度（米，相对地面）
 * @param windowCenterHeightM 舷窗窗心高度（米，相对地面；恒等于 [axisHeightM]）
 * @param apertureDistanceM 转轴到墙面的距离 `d`（米）
 * @param apertureRadiusM 物镜半径 `ρ`（米，已乘 [scale]）
 */
data class TelescopeMountScale(
    val scale: Double,
    val eyeHeightM: Double,
    val usedDefaultEyeHeight: Boolean,
    val eyecupTopM: Double,
    val axisHeightM: Double,
    val windowCenterHeightM: Double,
    val apertureDistanceM: Double,
    val apertureRadiusM: Double,
) {
    /** 一行装配日志（`TELESCOPE-MOUNT:`）。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "s=%.4f 眼高=%.3fm%s 眼杯顶=%.3fm 转轴=窗心=%.3fm d=%.3fm ρ=%.4fm",
            scale,
            eyeHeightM,
            if (usedDefaultEyeHeight) "（默认）" else "",
            eyecupTopM,
            axisHeightM,
            apertureDistanceM,
            apertureRadiusM,
        )

    companion object {

        /** 眼杯顶高度（米，`s = 1`）：v4 资产事实（关节 1.455 + 目镜高出轴 0.147）。 */
        const val EYECUP_TOP_AT_UNIT_M: Double = 1.602

        /** 眼睛必须比眼杯顶高出的净空（米）：低于它看到的是目镜边沿而不是孔。 */
        const val EYE_CLEARANCE_M: Double = 0.100

        /**
         * 眼高读数缺失时的**显式默认值**（米）。
         *
         * 与 `tablet/TabletPlacement.DEFAULT_EYE_HEIGHT_M`、`window/demo/MultiPortholeLayout.PLAYER_EYE_HEIGHT_M`
         * 同值。**不许**把 0 当眼高 —— `HmdPoseSource` 首个 1–2 帧会返回 `(0,0,0)`。
         */
        const val DEFAULT_EYE_HEIGHT_M: Double = 1.600

        /** 缩放下限：再小目镜就低于站姿眼位，俯仰叉架也会碰地。 */
        const val MIN_SCALE: Double = 0.79

        /** 缩放上限：再大整机高过 1.73 m 眼高的净空，眼杯顶会顶到眼睛。 */
        const val MAX_SCALE: Double = 1.02

        /** 镜筒前伸（米，`s = 1`）：俯仰轴到遮光罩前端。 */
        const val TUBE_REACH_AT_UNIT_M: Double = 0.700

        /** 镜筒前端到墙面的净空（米，**不随 `s` 缩放**）。 */
        const val WALL_CLEARANCE_M: Double = 0.030

        /** 物镜半径（米，`s = 1`）：遮光罩外径 0.190 的一半。 */
        const val APERTURE_RADIUS_AT_UNIT_M: Double = 0.095

        /** 俯仰轴高度（米，`s = 1`）：窗心与转轴同高。 */
        const val PITCH_AXIS_HEIGHT_AT_UNIT_M: Double = 1.455

        /**
         * 按眼高算装配。
         *
         * ```
         * s = (eyeHeight − 0.100) / 1.602   夹在 [0.79, 1.02]
         * d = 0.700·s + 0.030
         * ```
         *
         * @param eyeHeightM 站姿眼高（米）；`null` / 非有限 / `<= 0` 走 [DEFAULT_EYE_HEIGHT_M]
         */
        fun forEyeHeight(eyeHeightM: Double?): TelescopeMountScale {
            val usable = eyeHeightM != null && eyeHeightM.isFinite() && eyeHeightM > 0.0
            val eyeHeight = if (usable) eyeHeightM!! else DEFAULT_EYE_HEIGHT_M
            val rawScale = (eyeHeight - EYE_CLEARANCE_M) / EYECUP_TOP_AT_UNIT_M
            val scale = rawScale.coerceIn(MIN_SCALE, MAX_SCALE)
            val axisHeight = PITCH_AXIS_HEIGHT_AT_UNIT_M * scale
            return TelescopeMountScale(
                scale = scale,
                eyeHeightM = eyeHeight,
                usedDefaultEyeHeight = !usable,
                eyecupTopM = EYECUP_TOP_AT_UNIT_M * scale,
                axisHeightM = axisHeight,
                windowCenterHeightM = axisHeight,
                apertureDistanceM = TUBE_REACH_AT_UNIT_M * scale + WALL_CLEARANCE_M,
                apertureRadiusM = APERTURE_RADIUS_AT_UNIT_M * scale,
            )
        }
    }
}
