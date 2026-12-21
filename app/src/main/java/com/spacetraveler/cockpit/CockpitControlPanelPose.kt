package com.spacetraveler.cockpit

import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.cockpit.CockpitControlLayout.Panel
import com.spacetraveler.interaction.SurfacePoint
import com.spacetraveler.interaction.TapPanelPlane
import com.spacetraveler.interaction.panelUvOf
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 一块座舱按钮面板的**世界姿态**（纯值，米，Stage 坐标）。
 *
 * ## 为什么需要它
 *
 * 面板实体是底座根的子实体：它跟着底座被自锁定抓握搬走 / 转圈。
 * 命中判据不能只在建件时算一次世界姿态（那样搬完底座就点不中），
 * 必须每帧用底座**当前**的位置与姿态把局部常量换算到 Stage。
 *
 * 绘制侧写的是同一组常量（[CockpitControlLayout]），命中侧读的是同一组常量再乘底座变换，
 * 于是"画在哪"与"判在哪"只有一份来源（`interactive-affordance.mdc` §二）。
 *
 * @param panel 这块面板（决定按钮集合与宽高）
 * @param centerM 面板中心（Stage 米）
 * @param toEye 面板正面朝向（单位向量，指向玩家一侧 + 上）
 * @param upAxis 面板上方向（单位向量）
 * @param widthM 面板宽（米）
 * @param heightM 面板高（米）
 */
data class CockpitControlPanelPose(
    val panel: Panel,
    val centerM: Vec3,
    val toEye: Vec3,
    val upAxis: Vec3,
    val widthM: Float,
    val heightM: Float,
) {

    /** 面板右方向（与 [upAxis] × [toEye] 同向；实体局部 +X）。 */
    val rightAxis: Vec3 get() = Vec3.cross(upAxis, toEye).normalized()

    /** 交给通用落点解析的平面几何（与 HUD / 播放条同一套口径）。 */
    fun plane(): TapPanelPlane =
        TapPanelPlane(
            centerM = centerM,
            toEye = toEye,
            upAxis = upAxis,
            widthM = widthM,
            heightM = heightM,
        )

    /**
     * Stage 落点 → 面板归一化坐标。
     *
     * @param pointM 落点（Stage 米）
     * @return `u` 左→右、`v` 上→下；不在面板上时 `null`
     */
    fun uvOf(pointM: Vec3): SurfacePoint? = panelUvOf(plane(), pointM)

    /**
     * Stage 落点 → 面板上的按钮。
     *
     * @param pointM 落点（Stage 米）
     * @return 落在某枚芯片上时返回它；缝隙 / 面板外返回 `null`
     */
    fun buttonAt(pointM: Vec3): Button? {
        val uv = uvOf(pointM) ?: return null
        return CockpitControlLayout.buttonAt(panel, uv.u, uv.v)
    }

    /**
     * 一条射线与面板的交点（指针悬停用）。
     *
     * **只认正面**：`toEye` 指向玩家一侧，所以合法射线必须从玩家一侧射来
     * （方向与法线相反）。从面板背面穿过去的射线不命中 —— 那一面没有画，
     * 打中它却亮起按钮会变成"看不见的地方也能点"（`interactive-affordance.mdc`）。
     *
     * @param originM 射线起点（Stage 米）
     * @param direction 射线方向（不必归一化；零向量返回 `null`）
     * @param maxDistanceM 最大距离（米）
     * @return 交点（Stage 米）；平行 / 反向 / 超距 / 落在面板矩形外时 `null`
     */
    fun rayHitM(originM: Vec3, direction: Vec3, maxDistanceM: Float): Vec3? {
        val normal = toEye.normalized()
        if (normal == Vec3.ZERO) return null
        val unit = direction.normalized()
        if (unit == Vec3.ZERO) return null
        val denominator = Vec3.dot(unit, normal)
        // 分母为正 = 射线顺着法线走 = 从背面来（法线朝玩家，正面射线的点积必为负）
        if (denominator >= -RAY_PARALLEL_EPSILON) return null
        val t = Vec3.dot(centerM - originM, normal) / denominator
        if (t <= 0f || t > maxDistanceM) return null
        val point = originM + unit * t
        return point.takeIf { uvOf(it) != null }
    }

    companion object {

        /** 射线与面板近乎平行时的判据（方向点积绝对值）。1e-4 ≈ 89.99°。 */
        const val RAY_PARALLEL_EPSILON: Float = 1e-4f

        /**
         * 由底座根的**当前**位姿算出面板的世界姿态。
         *
         * 局部常量（中心偏移 / 正面向 / 上方向）全部来自 [CockpitControlLayout]：
         * 实体建件时用同一组常量写 Transform，命中时用同一组常量算世界姿态。
         *
         * @param panel 面板
         * @param basePositionM 底座根位置（Stage 米）
         * @param baseRotation 底座根姿态（局部 → 世界）；`null` = 按单位阵
         * @return 世界姿态；底座根没有变换时由调用方传 `null` 位置，这里不处理
         */
        fun of(
            panel: Panel,
            basePositionM: Vec3,
            baseRotation: FlightQuat?,
        ): CockpitControlPanelPose {
            val rotation = baseRotation ?: FlightQuat.IDENTITY
            val localCenter =
                Vec3(
                    x = 0f,
                    y = CockpitControlLayout.PANEL_CENTER_Y_M,
                    z = CockpitControlLayout.panelCenterZ(panel),
                )
            val (widthM, heightM) =
                when (panel) {
                    Panel.THROTTLE ->
                        CockpitControlLayout.THROTTLE_PANEL_WIDTH_M to
                            CockpitControlLayout.THROTTLE_PANEL_HEIGHT_M
                    Panel.STICK ->
                        CockpitControlLayout.STICK_PANEL_WIDTH_M to
                            CockpitControlLayout.STICK_PANEL_HEIGHT_M
                }
            return CockpitControlPanelPose(
                panel = panel,
                centerM = basePositionM + rotation.rotate(localCenter),
                toEye = rotation.rotate(CockpitControlLayout.PANEL_TO_EYE_LOCAL).normalized(),
                upAxis = rotation.rotate(CockpitControlLayout.PANEL_UP_LOCAL).normalized(),
                widthM = widthM,
                heightM = heightM,
            )
        }
    }
}
