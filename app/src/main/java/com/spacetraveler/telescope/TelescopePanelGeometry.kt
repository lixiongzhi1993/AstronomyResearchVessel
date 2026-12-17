package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * 控制屏上的一块**触摸 / 显示分区**。
 *
 * 三个刻度条各管一个自由度；中央的 `RETICLE` 是准星命中区（点一下 = 锁定 / 解除锁定）；
 * 其余 `PREVIEW` 只显示不响应；`OUTSIDE` 是射线没打中面板（或打在面板外）。
 *
 * 画面本身（星场）**铺满整块显示区**，三条刻度是画在画面**之上**的叠层：
 * 分区只决定"点这里做什么"，不再决定"画面画在哪里"。
 */
enum class TelescopePanelZone {

    /** 左边缘竖条：滑动改**俯仰**（上滑抬头）。 */
    LEFT_PITCH,

    /** 下边缘横条：滑动改**方位**（右滑向右转）。 */
    BOTTOM_YAW,

    /** 右边缘竖条：滑动改**倍率**（上滑放大）。 */
    RIGHT_ZOOM,

    /** 中央准星命中区：点一下 = 锁定最近的光点 / 已锁定时解除锁定。 */
    RETICLE,

    /** 星空画面（非准星、非刻度）：只显示，不接受拖动。 */
    PREVIEW,

    /** 射线没落在面板内。 */
    OUTSIDE,
}

/**
 * 一条世界射线（Stage 坐标，米）。
 *
 * @param originM 起点（手柄 / 眼睛位置）
 * @param directionM 方向（不必单位化；求交内部会归一）
 */
data class TelescopePanelRay(
    val originM: DoubleVec3,
    val directionM: DoubleVec3,
)

/**
 * 控制屏面板在世界里的**平面坐标系**（Stage 坐标，米）。
 *
 * `rightAxis` / `upAxis` 是**观测者看到的**屏幕右 / 上方向（单位向量），`normal` 是屏面朝外
 * （本地 −Z）。注意 `rightAxis` 是屏幕自身的 **−X**：屏面正面朝 −Z 时，本地 +X 落在
 * 观测者的**左手边**（右手系），所以"观测者的右"只能是 −X。面板的 `u = 0` 因此对应
 * 本地 +X，与屏幕网格里的刻度位置一致（见 `TelescopePanelRig` 的 `mirrorX`）。
 * `widthM` / `heightM` 是**已经乘过整机缩放**的实际尺寸，所以 `u = 0.5 + du / widthM`
 * 不需要再除缩放。
 *
 * @param centerM 显示区中心（Stage 米；不是屏体外框中心）
 * @param rightAxis 观测者的右方向（单位向量；= 屏幕局部 −X）
 * @param upAxis 屏幕上方向（单位向量）
 * @param normal 屏面法线（朝观测者，单位向量）
 * @param widthM 显示区宽（米，已缩放）
 * @param heightM 显示区高（米，已缩放）
 */
data class TelescopePanelFrame(
    val centerM: DoubleVec3,
    val rightAxis: DoubleVec3,
    val upAxis: DoubleVec3,
    val normal: DoubleVec3,
    val widthM: Double,
    val heightM: Double,
) {

    /**
     * 面板上的归一化坐标 → 世界点。
     *
     * @param u 横向归一化坐标（0 = 左，1 = 右）
     * @param v 纵向归一化坐标（0 = 下，1 = 上）
     * @param offsetM 沿法线的偏移（米；正 = 朝观测者）
     */
    fun pointAt(u: Double, v: Double, offsetM: Double = 0.0): DoubleVec3 =
        centerM +
            rightAxis * ((u - 0.5) * widthM) +
            upAxis * ((v - 0.5) * heightM) +
            normal * offsetM
}

/**
 * 射线与面板的交点（归一化坐标 + 命中距离）。
 *
 * @param u 横向归一化坐标（可能落在 `[0,1]` 外，表示打在面板外）
 * @param v 纵向归一化坐标（可能落在 `[0,1]` 外）
 * @param distanceM 从射线起点到交点的距离（米，恒为正）
 */
data class TelescopePanelHit(
    val u: Double,
    val v: Double,
    val distanceM: Double,
) {

    /** 交点是否落在显示区内。 */
    val inside: Boolean
        get() = u in 0.0..1.0 && v in 0.0..1.0

    /** 交点所在分区。 */
    val zone: TelescopePanelZone
        get() = TelescopePanelLayout.zoneOf(u, v)
}

/**
 * 控制屏面板的**几何常量与求交**（纯函数，零 SDK）。
 *
 * ## 面板事实（`tools/asset/build_telescope.py`）
 *
 * | 量 | 值 |
 * | --- | --- |
 * | 显示区 | **0.186 × 0.112 m**（屏体 0.215 × 0.140，四周各内缩 1.4 cm） |
 * | 显示区在 `Screen` 节点里的中心 | `(0, +0.130, −0.0086)` 米 |
 * | 屏面法线（节点本地） | **−Z** |
 * | 静止姿态 `R0` | `RotY(+168°) · RotX(+23°)`，挂在 `Screen` 网格节点上 |
 *
 * ## 为什么这里要独立算世界平面
 *
 * 平台没有"世界变换查询"（KB 06 §7.5）：`Screen` 节点的世界位姿只能沿
 * `Base → ScreenArmJoint → ScreenWristJoint → Screen` 自己乘。本对象用当前两个关节
 * 旋转 `qA / qW` 直接算出平面 —— 与 `TelescopeScreenGrab` 的反解同源，
 * 不会出现"屏幕画在那里、射线打在这里"的分叉。
 */
object TelescopePanelLayout {

    /** 显示区宽（米，`s = 1`）。 */
    const val WIDTH_M: Double = 0.186

    /** 显示区高（米，`s = 1`）。 */
    const val HEIGHT_M: Double = 0.112

    /** 显示区中心在 `Screen` 节点里的局部 Y（米）：屏心到腕球心。 */
    const val SURFACE_LOCAL_Y_M: Double = 0.130

    /** 显示区中心在 `Screen` 节点里的局部 Z（米）：屏面比屏体中面低 8.6 mm。 */
    const val SURFACE_LOCAL_Z_M: Double = -0.0086

    /** 屏幕静止姿态的偏航（度，资产事实）。 */
    const val REST_YAW_DEGREES: Double = 168.0

    /** 屏幕静止姿态的俯仰（度，资产事实）。 */
    const val REST_TILT_DEGREES: Double = 23.0

    /** 屏幕上刻度之间的物理间距（米）：**两种刻度的每格角度差由这个常量与面板长宽比决定**。 */
    const val TICK_SPACING_M: Double = 0.008

    /** 左竖条与面板左边缘的归一化宽度：`u ≤ 0.14` 算左条。 */
    const val LEFT_ZONE_MAX_U: Double = 0.14

    /** 右竖条的归一化起点：`u ≥ 0.86` 算右条。 */
    const val RIGHT_ZONE_MIN_U: Double = 0.86

    /** 下横条的归一化高度：`v ≤ 0.18` 算下条。 */
    const val BOTTOM_ZONE_MAX_V: Double = 0.18

    /**
     * 中央准星的**命中区**半宽（米，`s = 1`）。
     *
     * 18 mm 是画出来的准星（臂长 15 mm）的 1.2 倍：射线打屏时有几毫米抖动，
     * 命中区取"准星 + 一圈余量"。整块预览区（`PREVIEW`）**不再**兼作点击区，
     * 否则"点准星"与"点星空"就没有区别了。
     *
     * 2026-12-02 由 12 mm 放大到 18 mm，与准星本体（30 mm 见方）同步：命中区比
     * 画出来的十字还小的话，玩家会看到"点在准星臂上却没锁定"。
     */
    const val RETICLE_HALF_WIDTH_M: Double = 0.018

    /** 中央准星的命中区半高（米，`s = 1`）。 */
    const val RETICLE_HALF_HEIGHT_M: Double = 0.018

    /**
     * 画出来的准星线条**半宽**（米，`s = 1`）：**0.43 mm**（线宽 0.87 mm）。
     *
     * 2026-12-02 第三次改（用户「准心线条太粗」）：取上一版 2.6 mm 的 **1/3**。
     * 面板在观测距离上约 **1.2 px/mm**（实测：上一版 30 mm 十字在 2064 px 宽的截图上占 36 px），
     * ⇒ 线宽约 1.0 px，靠描边把总视觉宽补到约 2 px。**这是"更细"的下限，不要再往下调。**
     */
    const val RETICLE_LINE_HALF_WIDTH_M: Double = 0.00043

    /**
     * 画出来的准星**臂长**（米，`s = 1`）：**7.5 mm**，整块十字 15 mm 见方。
     *
     * 2026-12-02 第三次改（用户「准心太大」）：取上一版 15 mm 的 **1/2**。
     * 必须小于 [RETICLE_HALF_WIDTH_M]（命中区），否则"点在准星臂上却没锁定"。
     */
    const val RETICLE_ARM_HALF_M: Double = 0.0075

    /**
     * 准星正中**什么都不画**的净半径（米，`s = 1`）：**2.05 mm**（中心 4.1 mm 见方）。
     *
     * 2026-12-02 用户要求「准心中心位置为空白，便于让瞄准的目标光点在中心处不被准心遮挡」。
     * 判据：它必须大于瞄准光点的可见半径（核心 + 光晕，
     * `TelescopeImageStyle.HALO_RADIUS_SCALE = 2.8×` 核心半径），否则光晕仍会被四条臂压住。
     * 渲染层把"描边外扩量"加在它外面（`gap = 净空白 + 描边`），所以描边不会吃掉这块空白。
     */
    const val RETICLE_CENTER_HOLE_HALF_M: Double = 0.00205

    /** 判平行的阈值：`|n·d|` 小于它说明射线几乎与屏面平行，不产生交点。 */
    private const val PARALLEL_EPSILON: Double = 1e-9

    /** 交点距离的判零阈值（米）。 */
    private const val MIN_DISTANCE_M: Double = 1e-6

    /** 屏幕静止姿态 `R0 = RotY(168°) · RotX(23°)`（局部 → `Screen` 节点父系）。 */
    val REST_ROTATION: DoubleQuat =
        DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, Math.toRadians(REST_YAW_DEGREES)) *
            DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, Math.toRadians(REST_TILT_DEGREES))

    /**
     * 由当前两个球关节旋转与整机摆放，算出显示区平面的世界位姿。
     *
     * @param armRotation 连杆根部球关节旋转 `qA`（装配根坐标）
     * @param wristRotation 腕关节旋转 `qW`（相对连杆）
     * @param assemblyPositionM 装配根的世界位置（米，Stage）
     * @param assemblyRotation 装配根的世界旋转（装配根 → Stage）
     * @param scale 整机缩放因子（[TelescopeMountScale.scale]）
     */
    fun frameOf(
        armRotation: DoubleQuat,
        wristRotation: DoubleQuat,
        assemblyPositionM: DoubleVec3,
        assemblyRotation: DoubleQuat,
        scale: Double,
    ): TelescopePanelFrame {
        val safeScale = if (scale.isFinite() && scale > 0.0) scale else 1.0
        val wristLocal =
            TelescopeScreenGrab.ARM_ROOT_M + armRotation.rotate(TelescopeScreenGrab.WRIST_REST_OFFSET_M)
        val screenRotation = (armRotation * wristRotation * REST_ROTATION).normalized()
        val centerLocal =
            wristLocal + screenRotation.rotate(DoubleVec3(0.0, SURFACE_LOCAL_Y_M, SURFACE_LOCAL_Z_M))

        val centerStage = assemblyPositionM + assemblyRotation.rotate(centerLocal * safeScale)
        return TelescopePanelFrame(
            centerM = centerStage,
            // 观测者的右 = 屏幕局部 −X：屏面正面朝 −Z，本地 +X 在观测者左手边（右手系）。
            // 2026-12-02 之前这里取 +X，于是"右滑"在屏幕上其实是往左滑 ⇒ 方位转向整体反向
            // （用户反馈「标尺互动时望远镜转向方向不符合需求」）。网格侧同步镜像，见 TelescopePanelRig。
            rightAxis = assemblyRotation.rotate(screenRotation.rotate(DoubleVec3(-1.0, 0.0, 0.0))).normalized(),
            upAxis = assemblyRotation.rotate(screenRotation.rotate(DoubleVec3.AXIS_Y)).normalized(),
            normal = assemblyRotation.rotate(screenRotation.rotate(DoubleVec3(0.0, 0.0, -1.0))).normalized(),
            widthM = WIDTH_M * safeScale,
            heightM = HEIGHT_M * safeScale,
        )
    }

    /**
     * 射线与面板求交。
     *
     * 交点允许落在面板外（`u` / `v` 会超出 `[0,1]`）：拖动滑条时射线划出边缘仍然要跟手，
     * 否则手指一离开面板刻度就"卡住"。是否算有效拖动由调用方按 [TelescopePanelHit.zone] 判。
     *
     * @return 交点；射线与屏面平行、交点在射线背后、或输入非有限时返回 `null`
     */
    fun hit(frame: TelescopePanelFrame, ray: TelescopePanelRay): TelescopePanelHit? {
        val direction = ray.directionM.normalized()
        if (!direction.hasFinite() || direction.lengthSquared() < PARALLEL_EPSILON) return null
        val denominator = DoubleVec3.dot(frame.normal, direction)
        if (abs(denominator) < PARALLEL_EPSILON) return null

        val distance = DoubleVec3.dot(frame.centerM - ray.originM, frame.normal) / denominator
        if (!distance.isFinite() || distance <= MIN_DISTANCE_M) return null

        return project(frame, ray.originM + direction * distance, distance)
    }

    /** 捏住刻度后用同一只手的相对位移，忽略垂直屏面的分量，允许拖出屏幕。 */
    fun dragHit(frame: TelescopePanelFrame, start: TelescopePanelHit, deltaM: DoubleVec3): TelescopePanelHit? {
        val u = start.u + deltaM.dot(frame.rightAxis) / frame.widthM
        val v = start.v + deltaM.dot(frame.upAxis) / frame.heightM
        if (!u.isFinite() || !v.isFinite()) return null
        return start.copy(u = u, v = v)
    }

    /** 将落点转换为支架屏坐标。平台点击只接受屏面附近的落点。 */
    fun project(frame: TelescopePanelFrame, point: DoubleVec3, distance: Double = 0.0): TelescopePanelHit? {
        val delta = point - frame.centerM
        if (distance == 0.0 && abs(DoubleVec3.dot(delta, frame.normal)) > 0.008) return null
        val u = 0.5 + DoubleVec3.dot(delta, frame.rightAxis) / frame.widthM
        val v = 0.5 + DoubleVec3.dot(delta, frame.upAxis) / frame.heightM
        if (!u.isFinite() || !v.isFinite()) return null
        return TelescopePanelHit(u = u, v = v, distanceM = distance)
    }

    /**
     * 归一化坐标 → 分区。
     *
     * 左下角同时属于左条与下条时**下条优先**：横向手势更常被用来扫过整段方位角，
     * 在角上被竖条抢走会让"从左划到右"断掉。
     *
     * 中央 [RETICLE_HALF_WIDTH_M] × [RETICLE_HALF_HEIGHT_M] 的方块是 [TelescopePanelZone.RETICLE]：
     * 点它 = 点准星（锁定 / 解除锁定）。剩下的中间区域才是只显示不响应的 `PREVIEW`。
     */
    fun zoneOf(u: Double, v: Double): TelescopePanelZone {
        if (!u.isFinite() || !v.isFinite()) return TelescopePanelZone.OUTSIDE
        if (u < 0.0 || u > 1.0 || v < 0.0 || v > 1.0) return TelescopePanelZone.OUTSIDE
        if (v <= BOTTOM_ZONE_MAX_V) return TelescopePanelZone.BOTTOM_YAW
        if (u <= LEFT_ZONE_MAX_U) return TelescopePanelZone.LEFT_PITCH
        if (u >= RIGHT_ZONE_MIN_U) return TelescopePanelZone.RIGHT_ZOOM
        if (kotlin.math.abs(u - 0.5) <= reticleHalfU() && kotlin.math.abs(v - 0.5) <= reticleHalfV()) {
            return TelescopePanelZone.RETICLE
        }
        return TelescopePanelZone.PREVIEW
    }

    /** 准星命中区的归一化半宽（`RETICLE_HALF_WIDTH_M / WIDTH_M`）。 */
    fun reticleHalfU(): Double = RETICLE_HALF_WIDTH_M / WIDTH_M

    /** 准星命中区的归一化半高（`RETICLE_HALF_HEIGHT_M / HEIGHT_M`）。 */
    fun reticleHalfV(): Double = RETICLE_HALF_HEIGHT_M / HEIGHT_M

    /** 左 / 右竖条的刻度数量（按 [TICK_SPACING_M] 与面板高度算；当前 14 格）。 */
    fun verticalTickCount(): Int = floor(HEIGHT_M / TICK_SPACING_M).toInt().coerceAtLeast(1)

    /** 下横条的刻度数量（按 [TICK_SPACING_M] 与面板宽度算；当前 23 格）。 */
    fun horizontalTickCount(): Int = floor(WIDTH_M / TICK_SPACING_M).toInt().coerceAtLeast(1)

    /**
     * 左竖条**每一格**对应的俯仰角（弧度）。
     *
     * `每格 = (TICK_SPACING / 面板高) × 满行程 / M`，满行程 = `2θ_max`。
     * 因为面板高 0.112 m、宽 0.186 m，同样的 8 mm 物理格在横向只占 1/23，
     * 所以两条刻度的"每格角度"相差 `宽 / 高 ≈ 1.66` 倍。
     */
    fun pitchPerTickRadians(thetaMaxRadians: Double, magnification: Double): Double =
        fullStrokeRadians(thetaMaxRadians, magnification) * (TICK_SPACING_M / HEIGHT_M)

    /**
     * 下横条**每一格**对应的方位角（弧度）。
     *
     * @see pitchPerTickRadians
     */
    fun yawPerTickRadians(thetaMaxRadians: Double, magnification: Double): Double =
        fullStrokeRadians(thetaMaxRadians, magnification) * (TICK_SPACING_M / WIDTH_M)

    /**
     * 一次满行程（从条的一端划到另一端）对应的转角（弧度）。
     *
     * 用户口径：无放大时满行程 = 整个最大转角，放大 `M` 倍时除以 `M`。
     */
    fun fullStrokeRadians(thetaMaxRadians: Double, magnification: Double): Double {
        val m = if (magnification.isFinite() && magnification >= 1.0) magnification else 1.0
        return 2.0 * thetaMaxRadians.coerceAtLeast(0.0) / m
    }

    /**
     * 把归一化拖动量换算成角度增量（不带俯仰 / 指向锥夹紧，夹紧由
     * [TelescopeAim.anglesFromAim] 完成）。
     *
     * @param deltaV `v` 的增量（上滑为正）
     * @param thetaMaxRadians 指向锥半角（弧度）
     * @param magnification 抓取那一刻的倍率
     */
    fun pitchDeltaRadians(deltaV: Double, thetaMaxRadians: Double, magnification: Double): Double =
        fullStrokeRadians(thetaMaxRadians, magnification) * deltaV

    /**
     * 把归一化拖动量换算成方位角增量（右滑 = 向右转 = 方位角减小）。
     *
     * @param deltaU `u` 的增量（右滑为正）
     * @param thetaMaxRadians 指向锥半角（弧度）
     * @param magnification 抓取那一刻的倍率
     */
    fun yawDeltaRadians(deltaU: Double, thetaMaxRadians: Double, magnification: Double): Double =
        -fullStrokeRadians(thetaMaxRadians, magnification) * deltaU

    /**
     * 星空画面在面板上的**视场半径**（米，`s = 1`）：面板对角线的一半。
     *
     * ## 口径（2026-12-03 由用户确认）
     *
     * **支架屏画幅 = 目镜圆形画面的内接矩形。** 采样结果是一块圆形视场
     * （`TelescopeSkySpot` 的归一化坐标里圆盘边缘 = 半径 1），
     * 目镜像面按 `DISK_RADIUS_M`（18 mm）铺开，支架屏按本值铺开；
     * 本值取半对角线 ⇒ 矩形**四角正好落在视场圆上**，正是"从圆里扣出来的内接矩形"。
     *
     * | 方向 | 面板保留的视场半径比例 | 含义 |
     * | --- | --- | --- |
     * | 左右 | `93 / R = 85.7%` | 左右各裁掉 14.3% |
     * | 上下 | `56 / R = 51.6%` | 上下各裁掉 48.4% |
     *
     * 判据：`halfW² + halfH² = R²` 且四角 `|(x, y)| = 1`。改成半宽或半高都会让
     * 面板与目镜的星点位置对不上（"点在准星上的星，目镜里不在那"）。
     * 也不要为了"看到更多"改成拉伸 —— 那会让星点位置与目镜对不上。
     */
    fun fieldRadiusM(): Double = kotlin.math.hypot(WIDTH_M * 0.5, HEIGHT_M * 0.5)

    /** 面板左右方向保留的视场半径比例（`halfW / fieldRadius`，≈0.857）。 */
    fun fieldInsetHalfU(): Double = (WIDTH_M * 0.5) / fieldRadiusM()

    /** 面板上下方向保留的视场半径比例（`halfH / fieldRadius`，≈0.516）。 */
    fun fieldInsetHalfV(): Double = (HEIGHT_M * 0.5) / fieldRadiusM()

    /** 一行读数（`telescope status` 用）。 */
    fun describe(thetaMaxRadians: Double, magnification: Double): String =
        String.format(
            Locale.US,
            "面板=%.0f×%.0fmm 刻度=%d竖/%d横 满行程=%.3°（M=%.1f×） 每格=%.4°/%.4°",
            WIDTH_M * 1000.0,
            HEIGHT_M * 1000.0,
            verticalTickCount(),
            horizontalTickCount(),
            Math.toDegrees(fullStrokeRadians(thetaMaxRadians, magnification)),
            magnification,
            Math.toDegrees(pitchPerTickRadians(thetaMaxRadians, magnification)),
            Math.toDegrees(yawPerTickRadians(thetaMaxRadians, magnification)),
        )
}

/** 三个分量是否都是有限数。 */
private fun DoubleVec3.hasFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
