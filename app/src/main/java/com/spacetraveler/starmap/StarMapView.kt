package com.spacetraveler.starmap

import kotlin.math.pow

/**
 * 全息星图的视角状态。**只有这一份**，谁都不能另存一份"当前放大倍数"。
 *
 * ## 瞄准圈钉在中心
 *
 * 圆圈固定在沙盘画面中心，[focusMpc] 就是它在宇宙里的位置。
 * 转动只改朝向；缩放只改 [viewRadiusMpc]（绕这个点放大）；平移才移动焦点。
 * 所以"圈里是什么"完全由 `(焦点, 视半径)` 两个量决定，锁定逻辑因此是纯函数
 * （见 [StarMapLock]），不需要知道相机、屏幕或玩家站在桌边哪个位置。
 *
 * ## 单位
 *
 * 所有长度都是 **Mpc**，与 Cosmicflows-4 星表同一套；需要 AU 时乘 [StarMapScale.AU_PER_MPC]。
 *
 * @param focusMpc 瞄准圈的世界位置（超星系坐标，Mpc）
 * @param viewRadiusMpc 视半径（Mpc）：焦点到画面边缘的距离
 * @param yawRadians 方位角（弧度）
 * @param pitchRadians 仰角（弧度），限制在 ±66°
 * @param anchorFocusMpc 开局时瞄准圈的位置。沙盘模型的边界球相对它固定，复位就是把焦点放回这里
 */
data class StarMapView(
    val focusMpc: ChartVector,
    val viewRadiusMpc: Double,
    val yawRadians: Double,
    val pitchRadians: Double,
    val anchorFocusMpc: ChartVector = ChartVector.ZERO,
) {

    /** 当前视半径所属的层级（可观测宇宙 / 星系 / 行星系）。 */
    val level: StarMapLevel get() = StarMapScale.level(viewRadiusMpc)

    /** 微波背景壳的不透明度（0 = 不画）。 */
    fun cmbOpacity(): Double = StarMapScale.cmbOpacity(this)

    /**
     * 缩放一格。
     *
     * 焦点不动 ⇒ 绕瞄准圈放大。上限是开局视半径，下限由 [floorMpc] 给：
     * 进入了某个行星系时是"刚好包住该系"的半径，否则是虚空兜底（约 1 万 km）。
     *
     * @param wheelRotation 滚轮格数。正 = 往外（视半径变大），与子项目一致
     * @param floorMpc 允许的最小视半径（Mpc），由 `StarMapScale.zoomFloorMpc` 算
     */
    fun zoomedBy(wheelRotation: Int, floorMpc: Double = StarMapScale.MIN_VIEW_MPC): StarMapView {
        if (wheelRotation == 0) return this
        val steps = wheelRotation.coerceIn(-6, 6)
        val factor = ZOOM_PER_NOTCH.pow(steps.toDouble())
        val next = (viewRadiusMpc * factor).coerceIn(floorMpc, HOME_VIEW_RADIUS_MPC)
        return copy(viewRadiusMpc = next)
    }

    /**
     * 沿画面的右、上、前平移焦点。
     *
     * 注意"前"是**视线方向**（往画面深处走），不是世界 +Z：
     * 转动星图之后，往画面里推和往世界 +Z 推是两件事。
     *
     * @param rightMpc 右方向位移（Mpc）
     * @param upMpc 上方向位移（Mpc）
     * @param forwardMpc 视线方向位移（Mpc），正 = 远离观察者
     */
    fun panned(rightMpc: Double, upMpc: Double, forwardMpc: Double): StarMapView {
        val basis = ChartCamera.basis(yawRadians, pitchRadians)
        val delta =
            basis.right * rightMpc + basis.up * upMpc + basis.forward * forwardMpc
        return copy(focusMpc = focusMpc + delta)
    }

    /**
     * 按**倍率**缩放（连续量，供手柄捏合与联动使用）。
     *
     * 与 [zoomedBy] 的区别：[zoomedBy] 是滚轮格数（离散步进、每格 ×2.05），
     * 这个接受任意倍率 —— 双手拉开 10% 就是 ×1.10，不需要为了连续而把格数写成分数。
     * **焦点不动**（绕瞄准圈放大），超过开局视半径的一律夹回开局。
     *
     * @param radiusFactor 视半径倍率：`> 1` = 放远（缩小画面），`< 1` = 拉近（放大画面）
     * @param floorMpc 允许的最小视半径（Mpc）
     */
    fun zoomedByFactor(
        radiusFactor: Double,
        floorMpc: Double = StarMapScale.MIN_VIEW_MPC,
    ): StarMapView {
        if (!radiusFactor.isFinite() || radiusFactor <= 0.0) return this
        val next = (viewRadiusMpc * radiusFactor).coerceIn(floorMpc, HOME_VIEW_RADIUS_MPC)
        return if (next == viewRadiusMpc) this else copy(viewRadiusMpc = next)
    }

    /**
     * 绕瞄准圈转。
     *
     * 仰角夹在 ±66°：再往下/往上转，超星系平面会退化成一条线，
     * 圈里什么都看不出来（玩家会以为星图坏了）。
     *
     * @param deltaYawRadians 方位角增量（弧度），向右拖为正
     * @param deltaPitchRadians 仰角增量（弧度），向上拖为正
     */
    fun orbited(deltaYawRadians: Double, deltaPitchRadians: Double): StarMapView = copy(
        yawRadians = yawRadians + deltaYawRadians,
        pitchRadians = (pitchRadians + deltaPitchRadians).coerceIn(-1.15, 1.15),
    )

    /**
     * 平移焦点到指定世界点，**视半径不变**（"定位飞船"用）。
     *
     * @param targetMpc 新的瞄准圈位置（Mpc）
     */
    fun centeredOn(targetMpc: ChartVector): StarMapView = copy(focusMpc = targetMpc)

    /** 眼睛位置（Mpc）。在焦点后方 `1.65 × 视半径`。 */
    fun eyeMpc(): ChartVector {
        val basis = ChartCamera.basis(yawRadians, pitchRadians)
        return focusMpc + basis.forward * (-viewRadiusMpc * ChartCamera.EYE_DISTANCE_IN_RADII)
    }

    companion object {
        /**
         * 微波背景壳半径（Mpc）。
         *
         * Planck 2018 平坦 ΛCDM（H0 = 67.4，Ωm = 0.315），z* = 1089.92，
         * 到最后散射面的共动距离 ≈ 13933 Mpc，取 13930。
         * **这不是模型边界**：模型边界是它的 1.10 倍（[StarMapScale.modelBoundaryRadiusMpc]）。
         */
        const val SHELL_RADIUS_MPC: Double = 13930.0

        /**
         * 开局视半径（Mpc）。
         *
         * 眼睛在 1.65 倍视半径处、垂直半视场 32°，壳的高度约占画面的 89%。
         * 调小这个数会让开局"壳被裁掉"，调大则四周黑边过多。
         */
        const val HOME_VIEW_RADIUS_MPC: Double = 17370.0

        /** 滚轮一格的视半径倍数。2.05 让"开局 → 行星系"大约是几十格，不是几百格。 */
        private const val ZOOM_PER_NOTCH: Double = 2.05

        /** 复位状态：焦点在银河系，缩到最小，略俯视超星系平面。 */
        val HOME = StarMapView(
            focusMpc = ChartVector.ZERO,
            viewRadiusMpc = HOME_VIEW_RADIUS_MPC,
            yawRadians = 0.55,
            pitchRadians = 0.42,
        )

        /**
         * 距离文字（Mpc）。
         *
         * @param valueMpc 长度（Mpc）
         */
        fun formatMegaparsecs(valueMpc: Double): String = when {
            valueMpc >= 10.0 -> "%,.0f Mpc".format(valueMpc)
            valueMpc >= 1.0 -> "%.1f Mpc".format(valueMpc)
            else -> "%.2f Mpc".format(valueMpc)
        }
    }
}

/**
 * 星图当前展示的层级（词汇表口径：可观测宇宙 / 星系 / 行星系）。
 *
 * 与锁定对象**差一档分辨率**：看的是星系团区域，锁的是它中心那颗星系
 * （[StarMapLock.groupCaptureMpc] 的捕获范围决定）。
 */
enum class StarMapLevel {

    /** 可观测宇宙：微波背景壳以内的宇宙网，光点是星系团区域。 */
    CLUSTER_REGION,

    /** 星系尺度：一颗星系盘上的光点，一个光点是一个行星系。 */
    GALAXY,

    /** 行星系尺度：恒星、行星与轨道环。 */
    PLANETARY_SYSTEM,
}
