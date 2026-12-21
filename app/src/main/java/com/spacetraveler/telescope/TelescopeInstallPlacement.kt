package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * 一台望远镜在房间里的**摆放结果**（位置 + 朝向 + 球冠舷窗参数）。
 *
 * ## 为什么整机、舷窗、光孔必须在同一个对象里出结果
 *
 * 三样东西互相咬合：窗心高 = 俯仰轴高、球心落在转轴上、窗缘半径由 `d` 与 `ρ` 决定。
 * 任何一个单独算都会出现"缩了望远镜没缩窗"的中间态（施工图 §5.2）。
 * 所以本类是**一次求解、四样同时给出**。
 *
 * @param assemblyPositionM 装配根（整机原点 = 底座底面中心）的世界位置（米，Stage 坐标）
 * @param assemblyRotation 装配根的世界旋转：`−Z` 指向墙面、`+Y` 向上
 * @param portholePositionM 舷窗窗心（窗缘圆心）的世界位置（米）
 * @param portholeRotation 舷窗局部系的旋转：`+Z` 指向房间内侧、`+Y` 向上
 * @param facingYawRadians 让整机朝向墙面的偏航角（弧度）：装配根与舷窗**共用同一个值**
 * @param aperture 球冠几何（`R` / `r` / `sag` 与受理判据）
 * @param scale 整机缩放因子（= [TelescopeMountScale.scale]；屏幕 / 镜筒在世界里的真实尺寸要乘它）
 */
data class TelescopeInstallation(
    val assemblyPositionM: DoubleVec3,
    val assemblyRotation: DoubleQuat,
    val portholePositionM: DoubleVec3,
    val portholeRotation: DoubleQuat,
    val facingYawRadians: Double,
    val aperture: TelescopeAperture,
    val scale: Double = 1.0,
) {
    /** 一行装配日志。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "装配=(%.3f, %.3f, %.3f) 偏航=%+.2f° 窗心=(%.3f, %.3f, %.3f) %s",
            assemblyPositionM.x,
            assemblyPositionM.y,
            assemblyPositionM.z,
            Math.toDegrees(facingYawRadians),
            portholePositionM.x,
            portholePositionM.y,
            portholePositionM.z,
            aperture.describe(assemblyDistanceM()),
        )

    /**
     * 转轴到墙面的距离 `d`（米）：装配根到窗心的水平距离。
     *
     * 由求解结果反算（而不是从 [TelescopeMountScale] 再取一次），
     * 保证日志里打印的 `d` 与真正用来解球冠的那个 `d` 是同一个数。
     */
    fun assemblyDistanceM(): Double {
        val delta = portholePositionM - assemblyPositionM
        return hypot(delta.x, delta.z)
    }
}

/**
 * 由"墙上锚点 + 墙面法线 + 眼高"求整套摆放（施工图 §5.1 / §5.2 / §8）。
 *
 * ## 输入口径
 *
 * - **墙锚点**是墙面上的一个点，取其水平位置；竖直位置不影响结果
 *   （窗心高由 [TelescopeMountScale.windowCenterHeightM] 决定，不看锚点高度）。
 *   实际传"目标位置正下方的墙脚点"即可。
 * - **墙面法线朝房间内侧**（指向玩家），必须是水平单位向量；地板 / 天花板一律拒绝
 *   （望远镜是落地式，球冠也只在竖直墙面上成立）。
 *
 * ## 两处同名角度
 *
 * 整机的 `−Z` 指墙、舷窗的 `+Z` 指房间，正好相差 180°，而两者都绕 `+Y` 转，
 * 所以 `atan2(n.x, n.z)` 一个角同时满足两边 —— 这不是巧合，是两套局部系约定互补的结果。
 */
object TelescopeInstallPlacement {

    /**
     * 设计点指向半角（度）：2026-12-02 口径从 25° 提到 **46°**（用户要求"舷窗半径扩大约 1 倍"）。
     *
     * 数值依据（默认眼高 `s≈0.9363`、`d≈0.685`、`ρ≈0.089`）：
     *
     * | θ | a | r | 直径 | R | sag |
     * | --- | --- | --- | --- | --- | --- |
     * | 25° | 31.4° | 0.418 | 0.84 m | 0.803 | 0.117 |
     * | **46°** | **50.7°** | **0.838** | **1.68 m** | **1.082** | **0.397** |
     *
     * 上限余量：`r` 最大出现在 `s=1.02`（眼高 1.73）时 ≈0.906 m，仍在
     * [TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M] = 1.10 m 以内；
     * 软限位 `θ_max` 由同一个 `d`/`ρ`/上限反解 ≈54.2°，比设计点多 8°。
     *
     * ## 已知代价（不进代码，但必须知道）
     *
     * 物镜到球面的间隙随 `r` 增大：0.147 m（25°）→ **0.427 m（46°）**。
     * "物镜贴球面"要求 `R = 镜筒前伸 = 0.655 m`，而球面必然 `R > r`，
     * 所以 `r > 0.655` 之后两者互斥（见修改报告 §2）。
     */
    const val POINTING_HALF_ANGLE_DEGREES: Double = 46.0

    /** 法线水平分量的容差：`|n.y|` 超过它就不是"竖直墙"。 */
    private const val MAX_NORMAL_VERTICAL_COMPONENT: Double = 0.02

    /** 法线长度容差：调用方给的应该是单位向量；偏离太多说明上游算错了。 */
    private const val NORMAL_LENGTH_TOLERANCE: Double = 0.02

    /**
     * 墙面锚点沿墙的横向位置（米，墙面平面坐标：原点在墙心、`x` 向右）。
     *
     * ## 为什么要夹、留多少
     *
     * 球冠窗的窗缘会铺到锚点两侧各 `rimRadius + 窗框宽`，贴墙角装就会切进相邻墙面。
     * 调用方传的 `marginM` 必须是**这一档装配真正解出的窗缘半径**加窗框与安全余量，
     * 不能拿上限值：上限留边会让 2 m 宽的墙把锚点无条件夹到中间。
     *
     * ## 小墙退化（"兜底选墙"的观感来源）
     *
     * 墙面比两倍留边还窄时 `limit` 退化成 0，返回墙心。这时**没有合法落点**：
     * 望远镜会被摆到墙中间而不是玩家正前方。它只在 `noseWall()` 为 null、退回
     * `bestWall()` 挑到一面小墙时出现；`TELESCOPE-INSTALL: 锚点x=` 读数可直接核对。
     *
     * @param eyePlaneX 玩家眼位投到墙面平面坐标后的横向位置（米）
     * @param wallHalfWidthM 墙面半宽（米，本次房间扫描给出）
     * @param marginM 留边（米）= 实际窗缘半径 + 窗框宽 + 安全余量
     * @return 夹取后的横向位置（米），范围 `[-limit, limit]`；墙太窄时为 0
     */
    fun clampWallAnchorX(eyePlaneX: Float, wallHalfWidthM: Float, marginM: Float): Float {
        val limit = (wallHalfWidthM - marginM).coerceAtLeast(0f)
        return eyePlaneX.coerceIn(-limit, limit)
    }

    /**
     * 在墙面上挑一个**不与已占区重叠**的横向位置（米，墙面平面坐标）。
     *
     * ## 为什么需要
     *
     * 望远镜的球冠舷窗半径接近 1 m，默认又装在玩家正前方；如果那面墙上已经有真实舷窗，
     * 两扇窗会直接叠在一起（用户 2026-12-06 报的问题）。望远镜不能虚空、不能贴地，
     * 只能沿墙挪开。
     *
     * ## 判据
     *
     * 每个已占区间按"圆盘半径 + 窗框宽 + 安全余量"向外扩，再与候选 `x` 比。
     * 只判 `x` 不判 `y`：球冠窗高约 2 m，在常见墙面上与任何高度的窗都分不开，
     * 用一维区间已经足够，且不会因为窗略高就误判为"可以叠"。
     *
     * @param desiredX 玩家眼睛投影夹完之后的期望位置（米）
     * @param wallHalfWidthM 墙面半宽（米）
     * @param marginM 球冠窗缘 + 窗框 + 安全余量（米）
     * @param occupiedSpansX 已被真实舷窗占用的 x 区间（米，已含窗自身半径）
     * @return 第一个合法位置；整面墙都放不下时返回 `null`（调用方应换一面墙）
     */
    fun chooseWallAnchorX(
        desiredX: Float,
        wallHalfWidthM: Float,
        marginM: Float,
        occupiedSpansX: List<ClosedFloatingPointRange<Float>>,
    ): Float? {
        val limit = (wallHalfWidthM - marginM).coerceAtLeast(0f)
        val clamped = desiredX.coerceIn(-limit, limit)
        if (!isBlocked(clamped, occupiedSpansX)) return clamped
        // 从期望位置向两侧交替试探：先近后远，避免把望远镜甩到墙角
        val stepM = 0.05f
        var offset = stepM
        while (offset <= limit * 2f + stepM) {
            val right = clamped + offset
            if (right <= limit && !isBlocked(right, occupiedSpansX)) return right
            val left = clamped - offset
            if (left >= -limit && !isBlocked(left, occupiedSpansX)) return left
            offset += stepM
        }
        return null
    }

    /** 候选 `x` 是否落在任一已占区间内。 */
    private fun isBlocked(x: Float, occupiedSpansX: List<ClosedFloatingPointRange<Float>>): Boolean =
        occupiedSpansX.any { x in it }

    /**
     * 求解一次摆放。
     *
     * @param wallAnchorM 墙面上的锚点（米，Stage 坐标）；只取它的水平位置
     * @param wallNormalIntoRoom 墙面法线（指向房间内侧；水平、近似单位长度）
     * @param mountScale 眼高算出的装配组合（缩放 / 窗心高 / d / ρ 的唯一来源）
     * @param halfAngleDegrees 指向半角 θ（度，默认 [POINTING_HALF_ANGLE_DEGREES]）
     * @return 摆放结果；窗缘超上限时 [TelescopeInstallation.aperture] 里 `accepted = false`
     * @throws IllegalArgumentException 法线不是水平单位向量（调用方口径错误）
     */
    fun solve(
        wallAnchorM: DoubleVec3,
        wallNormalIntoRoom: DoubleVec3,
        mountScale: TelescopeMountScale,
        halfAngleDegrees: Double = POINTING_HALF_ANGLE_DEGREES,
    ): TelescopeInstallation {
        val normalLength = hypot(wallNormalIntoRoom.x, wallNormalIntoRoom.z)
        require(wallNormalIntoRoom.x.isFinite() && wallNormalIntoRoom.y.isFinite() && wallNormalIntoRoom.z.isFinite()) {
            "墙面法线必须是有限数，收到 $wallNormalIntoRoom"
        }
        require(abs(normalLength - 1.0) <= NORMAL_LENGTH_TOLERANCE) {
            "墙面法线必须是水平单位向量，水平长度收到 $normalLength"
        }
        require(abs(wallNormalIntoRoom.y) <= MAX_NORMAL_VERTICAL_COMPONENT) {
            "墙面法线必须竖直分量为 0（地板 / 天花板不能装望远镜），收到 y=${wallNormalIntoRoom.y}"
        }

        val normalX = wallNormalIntoRoom.x / normalLength
        val normalZ = wallNormalIntoRoom.z / normalLength
        val facingYaw = atan2(normalX, normalZ)

        // 装配根 = 墙面锚点沿房间法线退 d；y 取锚点的 y（通常就是地面 0）
        val distance = mountScale.apertureDistanceM
        val assemblyPosition =
            DoubleVec3(
                wallAnchorM.x + normalX * distance,
                wallAnchorM.y,
                wallAnchorM.z + normalZ * distance,
            )

        // 窗心 = 装配根沿法线回到墙上、再抬到转轴高度
        val portholePosition =
            DoubleVec3(
                wallAnchorM.x,
                wallAnchorM.y + mountScale.windowCenterHeightM,
                wallAnchorM.z,
            )

        val aperture =
            TelescopeApertureGeometry.solve(
                distanceM = distance,
                objectiveRadiusM = mountScale.apertureRadiusM,
                thetaDegrees = halfAngleDegrees,
                // 望远镜专用窗按物理上限判（1.10 m），不是编辑器的图元上限 0.60 m。
                maxRimRadiusM = TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M,
            )

        return TelescopeInstallation(
            assemblyPositionM = assemblyPosition,
            assemblyRotation = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, facingYaw),
            portholePositionM = portholePosition,
            portholeRotation = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, facingYaw),
            facingYawRadians = facingYaw,
            aperture = aperture,
            scale = mountScale.scale,
        )
    }
}
