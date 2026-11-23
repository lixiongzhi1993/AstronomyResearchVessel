package com.spacetraveler.starmap

import kotlin.math.max

/**
 * 星图的尺度阶梯与**沙盘坐标变换**。
 *
 * ## 两个必须分清的边界（负责人 2026-11-13 明确要求）
 *
 * | 边界 | 半径 | 是什么 |
 * | --- | --- | --- |
 * | 可观测宇宙边界 | [StarMapView.SHELL_RADIUS_MPC] ≈ 13930 Mpc | 物理的最后散射面（CMB 壳）。**不是**画出来的最大范围 |
 * | 星图模型边界 | 壳 × [MODEL_BOUNDARY_FRACTION] ≈ 15323 Mpc | 沙盘这颗模型的几何边界。超出的点不画 |
 *
 * 两者相差 10%，混用会让"壳装不下"被读成"宇宙边界缩小了"。
 *
 * ## 沙盘变换
 *
 * 世界点 → 沙盘点：
 * `P_sandbox = (P_world − focus) × mapZoom + anchorFocus`
 *
 * 即：**瞄准圈钉在沙盘中心**，地图相对它平移、绕它放大，而边界球留在开局位置。
 * 所以放大到一个星系时，整个可观测宇宙都退到边界外——
 * 这正是"不该在放大后的星图上还画着 14000 Mpc 外的点"的实现方式。
 */
object StarMapScale {

    /**
     * 1 Mpc 对应多少光年。
     *
     * 真值 3 261 563.776 944（见 [com.spacetraveler.math.AstronomicalScale.LY_PER_MPC]）；
     * 这里只做别名，**不要**改回 `3.261563777e6`（第 10 位有效数字，1 Mpc 差 0.2 ly）。
     */
    const val LY_PER_MPC: Double = com.spacetraveler.math.AstronomicalScale.LY_PER_MPC

    /** 1 光年对应多少 Mpc。 */
    const val MPC_PER_LY: Double = com.spacetraveler.math.AstronomicalScale.MPC_PER_LY

    /**
     * 1 光年里的天文单位数。
     *
     * **旧值是 `63241.0`（5 位有效数字）**：1 ly 处就差 1.1×10⁵ km。
     * 星图把 ly 级位置换成 AU 再换回来（沙盘 → 世界点）时，这个误差会直接落到落点坐标上。
     */
    const val AU_PER_LY: Double = com.spacetraveler.math.AstronomicalScale.AU_PER_LY

    /** 1 Mpc 里的天文单位数。 */
    const val AU_PER_MPC: Double = com.spacetraveler.math.AstronomicalScale.AU_PER_MPC

    /** 1 天文单位对应多少 Mpc（≈ 4.848×10⁻¹²）。 */
    const val MPC_PER_AU: Double = com.spacetraveler.math.AstronomicalScale.MPC_PER_AU

    /** 1 天文单位的千米数（IAU 2012 定义；只别名，真值在 [com.spacetraveler.math.AstronomicalUnit]）。 */
    const val KM_PER_AU: Double = com.spacetraveler.math.AstronomicalUnit.KM_PER_AU

    /**
     * 星系尺度的分界（Mpc）。0.40 Mpc ≈ 1.3 Mly。
     *
     * 大于它：按可观测宇宙看待（光点 = 星系团区域）。
     * 小于等于它：进入某颗星系（光点 = 行星系）。
     */
    const val GALAXY_VIEW_MPC: Double = 0.40

    /**
     * 行星系的固定分界（Mpc）。80 AU。
     *
     * 比它更小的视半径一律按行星系读锁定；比 80 AU 更大的系统，
     * 在自己的取景半径上就已经算进入行星系了（见 [systemFramingRadiusMpc]）。
     */
    const val SYSTEM_VIEW_MPC: Double = 80.0 * MPC_PER_AU

    /** 虚空缩放下限（km）。只作兜底：正常进入行星系后停在取景半径上。 */
    const val VOID_MIN_VIEW_KM: Double = 9999.99

    /** 最近视半径（Mpc），等于 [VOID_MIN_VIEW_KM]。 */
    const val MIN_VIEW_MPC: Double = VOID_MIN_VIEW_KM / KM_PER_AU * MPC_PER_AU

    /** 取景再留一圈边，让最外层轨道不要正好卡在画面边缘。 */
    const val SYSTEM_FRAME_MARGIN: Double = 1.15

    /** 模型边界相对初始壳半径的倍数。1.10 = 壳外再留 10% 的同心球。 */
    const val MODEL_BOUNDARY_FRACTION: Double = 1.10

    /**
     * 移动或放大之后、壳还在边界里时的不透明度。
     *
     * 0.50 与子项目 ADR-0024 一致：壳还在，内部絮状结构和星系光点能透出来。
     * 再低（曾经用过 0.15）壳几乎消失，内部却又直接叠在亮房间上。
     */
    private const val SHELL_MOVED_OPACITY: Double = 0.50

    /**
     * 开局姿势下的壳不透明度。
     *
     * 必须是 1：贴图已经绑上时，这是一颗微波背景球，不是没贴图的奶白实心球。
     * 不透明时内部光点与絮状结构不显示（见 [interiorVisible]）。
     * 2026-11-13 曾降到 0.30，是因为当时贴图没绑上，不透明壳会糊成纯白。
     */
    private const val SHELL_HOME_OPACITY: Double = 1.0

    /**
     * 视半径所属的层级。
     *
     * @param viewRadiusMpc 视半径（Mpc）
     */
    fun level(viewRadiusMpc: Double): StarMapLevel = when {
        viewRadiusMpc > GALAXY_VIEW_MPC -> StarMapLevel.CLUSTER_REGION
        viewRadiusMpc > SYSTEM_VIEW_MPC -> StarMapLevel.GALAXY
        else -> StarMapLevel.PLANETARY_SYSTEM
    }

    /**
     * 这一颗行星系刚好被画面包住时的视半径（Mpc）。
     *
     * 用最外层轨道 × [SYSTEM_FRAME_MARGIN]；不再抬到一颗巨星的固定尺度，
     * 所以小系统会停在自己的大小上。空系统退回 [MIN_VIEW_MPC]。
     */
    fun systemFramingRadiusMpc(system: ChartPlanetarySystem): Double {
        val framed = system.outerRadiusAu() * SYSTEM_FRAME_MARGIN * MPC_PER_AU
        return max(framed, MIN_VIEW_MPC)
    }

    /**
     * 焦点附近那颗"能取景"的行星系。
     *
     * 0.5 Mpc 以内没有星系团时返回 `null`（调用方用虚空下限兜底）。
     *
     * @param catalog 星系群表
     * @param focusMpc 瞄准圈位置（Mpc）
     */
    fun framedSystem(catalog: ChartCatalog, focusMpc: ChartVector): FramedSystem? {
        val group = StarMapLockReader.nearestGroup(catalog.groups, focusMpc, 0.5) ?: return null
        val star = ChartStarField.of(group.pgc).nearest(focusMpc - group.positionMpc) ?: return null
        val system = ChartPlanetarySystem.of(group.pgc, star.index)
        val starWorld = group.positionMpc + star.offsetMpc
        return FramedSystem(
            starWorldMpc = starWorld,
            framingRadiusMpc = systemFramingRadiusMpc(system),
            distanceMpc = (focusMpc - starWorld).length(),
            pgc = group.pgc,
            starIndex = star.index,
        )
    }

    /**
     * 还能往里缩到多小（Mpc）。
     *
     * 焦点已经在某颗行星系的取景范围里时，停在"正好包住该系统"的半径；
     * 还在星系盘的空隙上时，停在 [MIN_VIEW_MPC]，不假装那里有一个系统。
     *
     * @param catalog 星系群表
     * @param focusMpc 瞄准圈位置（Mpc）
     */
    fun zoomFloorMpc(catalog: ChartCatalog, focusMpc: ChartVector): Double {
        val framed = framedSystem(catalog, focusMpc) ?: return MIN_VIEW_MPC
        val entering = framed.distanceMpc <= framed.framingRadiusMpc * 1.5
        return if (entering) framed.framingRadiusMpc else MIN_VIEW_MPC
    }

    /**
     * 缩放之后黄圈该落在哪（Mpc）。
     *
     * 大于星系尺度时焦点不动。收到星系尺度及更近、又还没进入某一颗系时，
     * 落到最近一颗星系里离焦点最近的那颗恒星上。否则缩到最小只会停在空隙里，
     * 行星系画在画面外面。已经在取景半径里时保持原焦点，空隙上可以停留。
     *
     * @param catalog 星系群表
     * @param focusMpc 缩放前的焦点（Mpc）
     * @param viewRadiusMpc 缩放后的视半径（Mpc）
     */
    fun presentedFocus(
        catalog: ChartCatalog,
        focusMpc: ChartVector,
        viewRadiusMpc: Double,
    ): ChartVector {
        if (showsWholeSystem(catalog, focusMpc, viewRadiusMpc)) return focusMpc
        if (viewRadiusMpc > GALAXY_VIEW_MPC) return focusMpc
        val group = StarMapLockReader.nearestGroup(
            catalog.groups,
            focusMpc,
            Double.POSITIVE_INFINITY,
        ) ?: return focusMpc
        val star = ChartStarField.of(group.pgc).nearest(focusMpc - group.positionMpc)
            ?: return group.positionMpc
        return group.positionMpc + star.offsetMpc
    }

    /** 视半径已经收到取景半径、并且焦点还在这颗系里：这时画整个行星系（恒星 + 轨道）。 */
    fun showsWholeSystem(
        catalog: ChartCatalog,
        focusMpc: ChartVector,
        viewRadiusMpc: Double,
    ): Boolean {
        val framed = framedSystem(catalog, focusMpc) ?: return false
        return viewRadiusMpc <= framed.framingRadiusMpc * 1.02 &&
            framed.distanceMpc <= framed.framingRadiusMpc * 1.15
    }

    /**
     * 微波背景壳的不透明度。
     *
     * 开局姿势 = [SHELL_HOME_OPACITY]（不透明，挡住内部）；只要移动或放大、
     * 且壳还装得进模型边界，就是 [SHELL_MOVED_OPACITY]；壳不再整个落在边界球里时返回 0（不画）。
     */
    fun cmbOpacity(view: StarMapView): Double {
        if (!shellFitsModel(view)) return 0.0
        val shifted = (view.focusMpc - view.anchorFocusMpc).length() > 1.0
        val zoomed = view.viewRadiusMpc < StarMapView.HOME_VIEW_RADIUS_MPC * 0.999
        return if (shifted || zoomed) SHELL_MOVED_OPACITY else SHELL_HOME_OPACITY
    }

    /**
     * 壳里面的光点与絮状结构现在能不能看见。
     *
     * 壳不透明时必须是 false：眼睛在壳外，不透明的微波背景把内部挡住。
     * 壳半透明或已经隐藏时为 true。
     *
     * @param view 当前视角
     */
    fun interiorVisible(view: StarMapView): Boolean = cmbOpacity(view) < 0.99

    /**
     * 体积雾还剩多少。
     *
     * 星系级以上是 1，星系级及更近是 0。密度场要盖住整个可观测宇宙的形状，
     * 不再按 2200 / 700 Mpc 淡出（那条曲线是为了让一颗颗软团在放大后消失）。
     *
     * @param viewRadiusMpc 视半径（Mpc）
     * @return 0 或 1
     */
    fun fogStrength(viewRadiusMpc: Double): Double =
        if (viewRadiusMpc > GALAXY_VIEW_MPC) 1.0 else 0.0

    /**
     * 沙盘模型的几何边界半径（Mpc）。
     *
     * 初始微波背景壳在这里的半径**就是**模型的几何半径，不是另一个天文半径；
     * 边界是它的 1.10 倍同心球。
     */
    fun modelBoundaryRadiusMpc(): Double = StarMapView.SHELL_RADIUS_MPC * MODEL_BOUNDARY_FRACTION

    /**
     * 相对开局姿势的放大倍数。开局 = 1.0。
     *
     * 比开局更远的视半径不再继续缩小（钳到 1.0），否则"壳缩进边界里"会被误判成没放大。
     */
    fun mapZoom(view: StarMapView): Double {
        val home = StarMapView.HOME_VIEW_RADIUS_MPC
        return if (view.viewRadiusMpc >= home) 1.0 else home / view.viewRadiusMpc
    }

    /**
     * 世界点 → 沙盘点（Mpc）。
     *
     * @param worldMpc 世界坐标（超星系坐标，Mpc）
     * @param view 当前视角
     */
    fun sandboxPoint(worldMpc: ChartVector, view: StarMapView): ChartVector =
        (worldMpc - view.focusMpc) * mapZoom(view) + view.anchorFocusMpc

    /**
     * 这个世界点在沙盘上是否还落在模型边界球里。
     *
     * 边界上算"在里面"。**所有**画进沙盘的实体都必须先过这一条，
     * 否则平移之后会在球外留下孤零零的点（负责人明确禁止的现象）。
     */
    fun insideModel(worldMpc: ChartVector, view: StarMapView): Boolean =
        sandboxPoint(worldMpc, view).length() <= modelBoundaryRadiusMpc()

    /**
     * 整颗微波背景壳是否还装得进边界球。
     *
     * 壳按当前放大倍数变大、并跟着地图平移：
     * 球心到边界球心的距离 + 壳半径 > 边界半径 ⇒ 装不下。
     */
    fun shellFitsModel(view: StarMapView): Boolean {
        val scale = mapZoom(view)
        val center = sandboxPoint(ChartVector.ZERO, view).length()
        val radius = StarMapView.SHELL_RADIUS_MPC * scale
        return center + radius <= modelBoundaryRadiusMpc()
    }

    /**
     * 星系立体星图里"外盘光点"的不透明度。
     *
     * 视半径大于盘半径的 1/3 时整团光点都在；往里放大到盘半径的 1/9 时，
     * 外盘完全让位给盘心的恒星。
     *
     * @param viewRadiusMpc 视半径（Mpc）
     * @param diskRadiusMpc 这颗星系的盘半径（Mpc）
     */
    fun galaxyMapOpacity(viewRadiusMpc: Double, diskRadiusMpc: Double): Double {
        if (diskRadiusMpc <= 0.0) return 1.0
        val fadeStart = diskRadiusMpc / 3.0
        val fadeEnd = diskRadiusMpc / 9.0
        if (viewRadiusMpc >= fadeStart) return 1.0
        if (viewRadiusMpc <= fadeEnd) return 0.0
        return (viewRadiusMpc - fadeEnd) / (fadeStart - fadeEnd)
    }

    /**
     * 视半径写成玩家读得懂的长度（沙盘边的刻度字）。
     *
     * @param viewRadiusMpc 视半径（Mpc）
     */
    fun formatRadius(viewRadiusMpc: Double): String {
        val lightYears = viewRadiusMpc * LY_PER_MPC
        return when {
            lightYears >= 1.0e9 -> "%.2f Gly".format(lightYears / 1.0e9)
            lightYears >= 1.0e6 -> "%.1f Mly".format(lightYears / 1.0e6)
            lightYears >= 1.0e3 -> "%.0f kly".format(lightYears / 1.0e3)
            lightYears >= 0.05 -> "%.2f ly".format(lightYears)
            else -> {
                val au = viewRadiusMpc * AU_PER_MPC
                if (au >= 10.0) "%.0f AU".format(au) else "%.1f AU".format(au)
            }
        }
    }
}

/**
 * 焦点附近、已经能取景的那颗行星系。
 *
 * @param starWorldMpc 中央恒星的世界位置（Mpc）
 * @param framingRadiusMpc 画面刚好包住整个行星系时的视半径（Mpc）
 * @param distanceMpc 焦点到这颗恒星的距离（Mpc）
 * @param pgc 宿主星系
 * @param starIndex 这颗恒星在星场里的序号（= 行星系序号）
 */
data class FramedSystem(
    val starWorldMpc: ChartVector,
    val framingRadiusMpc: Double,
    val distanceMpc: Double,
    val pgc: Int,
    val starIndex: Int,
)
