package com.spacetraveler.egress

import com.spacetraveler.math.HorizontalPoint
import java.util.Locale

/**
 * 传送门在地板上的**摆放位**（米，Stage 坐标）。
 *
 * ## 为什么单独一个类型
 *
 * "门在哪"同时被三处读：实体摆放（适配层）、站立判定（`EgressPlacement.isStandingInPortal`）、
 * 持久化（将来的空间锚点 + 局部偏移）。写成 `Pair<Float, Float>` 或两个裸参数，
 * 三处迟早有一处把 X / Z 传反 —— 而症状是"门画在这儿、站那儿才算进来"，很难一眼看出。
 *
 * @param centerM 圆盘中心（水平，米）
 * @param floorYM 脚下这块地板的高度（米，Stage 的 Y）；实体自己再加贴地偏移
 * @param clampedIntoFloor 是否因为太靠边被夹进了地板内（日志要写出来：玩家会看到门不在正前方）
 * @param distanceFromPlayerM 夹完之后离玩家脚下多远（米）；正常情况 = 1.2
 */
data class PortalSpot(
    val centerM: HorizontalPoint,
    val floorYM: Double,
    val clampedIntoFloor: Boolean,
    val distanceFromPlayerM: Double,
)

/**
 * 传送门**默认摆放位**的纯函数（`design/egress.md` §3.2）。
 *
 * 口径（负责人 2026-11-24 拍板）：
 * - 默认位是**玩家正前方 1.2 m 的地板上**（脚前方，不挡动线）；
 * - 只允许落在地板带内：外沿留 [FLOOR_EDGE_MARGIN_M]，不许半个圆盘悬在地板外；
 * - 玩家可摆放是**后续交互**，本轮只给默认位；所以这里也不存锚点（见 `EgressPortalRig` 的类注释）。
 *
 * 本对象零 SDK、零状态：同一个输入永远给同一个位，JVM 单测直接钉住。
 */
object PortalPlacement {

    /**
     * 默认位离玩家的水平距离（米）。
     *
     * 1.2 m：抬手就够得着（不必迈步），又不至于踩在脚背上挡住视线；
     * 与旧「1.2 × 1.2 m 出舱区」同量级，玩家的直觉不用改。
     */
    const val DEFAULT_DISTANCE_FROM_PLAYER_M: Double = 1.2

    /**
     * 圆盘外沿离地板边缘的最小余量（米）。
     *
     * 0.05 m：小于它时"门"看起来像要掉下去；再大就会把门从玩家脚前挤到房间中间。
     */
    const val FLOOR_EDGE_MARGIN_M: Double = 0.05

    /**
     * 方向退化（玩家朝向与地板法线平行 / 头姿没到）时的兜底前向：Stage 的 −Z。
     *
     * Stage 约定 −Z 是玩家初始正前方（`RoomScan` 的坐标系注释），也是平板默认位用的同一个方向。
     */
    val DEFAULT_FORWARD: HorizontalPoint = HorizontalPoint(xM = 0.0, zM = -1.0)

    /** 判定"夹进去了没有"的容差（米）：浮点误差不该让日志每帧都喊"夹了"。 */
    private const val CLAMP_TOLERANCE_M: Double = 1e-3

    /**
     * 求默认摆放位。
     *
     * @param playerFloor 玩家脚下（头部在水平面的投影，米）
     * @param forward 玩家朝向的水平分量（无需单位化；退化时用 [DEFAULT_FORWARD]）
     * @param floorCenter 这块地板的中心（米）
     * @param floorHalfWidthM 地板沿 Stage X 的半宽（米，`HorizontalSurface.halfWidth`）
     * @param floorHalfDepthM 地板沿 Stage Z 的半深（米，`HorizontalSurface.halfHeight`）
     * @param floorYM 地板高度（米，Stage 的 Y）
     */
    fun defaultSpot(
        playerFloor: HorizontalPoint,
        forward: HorizontalPoint,
        floorCenter: HorizontalPoint,
        floorHalfWidthM: Double,
        floorHalfDepthM: Double,
        floorYM: Double,
    ): PortalSpot {
        val unit = forward.normalizedOrNull() ?: DEFAULT_FORWARD
        val desired = playerFloor + unit * DEFAULT_DISTANCE_FROM_PLAYER_M

        // 圆盘必须整个落在地板内：半宽先扣掉外径余量；地板比圆盘还窄时退化为"夹到中心"
        val usableHalfWidthM =
            (floorHalfWidthM - EgressPlacement.PORTAL_OUTER_RADIUS_M - FLOOR_EDGE_MARGIN_M)
                .coerceAtLeast(0.0)
        val usableHalfDepthM =
            (floorHalfDepthM - EgressPlacement.PORTAL_OUTER_RADIUS_M - FLOOR_EDGE_MARGIN_M)
                .coerceAtLeast(0.0)
        val clamped =
            HorizontalPoint(
                xM = (desired.xM - floorCenter.xM).coerceIn(-usableHalfWidthM, usableHalfWidthM) +
                    floorCenter.xM,
                zM = (desired.zM - floorCenter.zM).coerceIn(-usableHalfDepthM, usableHalfDepthM) +
                    floorCenter.zM,
            )
        return PortalSpot(
            centerM = clamped,
            floorYM = floorYM,
            clampedIntoFloor = clamped.distanceTo(desired) > CLAMP_TOLERANCE_M,
            distanceFromPlayerM = clamped.distanceTo(playerFloor),
        )
    }

    /**
     * 水平朝向 → 绕 +Y 的偏航（弧度）。
     *
     * 圆盘本身是旋转对称的，偏航只影响"金线纹路朝哪"；取玩家朝向是为了将来换
     * 非对称纹路 / 带箭头的地贴时，"门的前方"仍然等于玩家的前方。
     *
     * 推导：绕 +Y 转 `θ` 把本地 −Z 映射到 `(−sinθ, 0, −cosθ)`，令它等于朝向 `(fx, fz)`，
     * 得 `sinθ = −fx`、`cosθ = −fz`，所以 `θ = atan2(−fx, −fz)`。
     * 朝正前方（−Z）时 `θ = atan2(0, 1) = 0`，与 Stage 默认前向一致。
     *
     * @param forward 水平朝向（无需单位化；退化时返回 0）
     */
    fun yawOfForward(forward: HorizontalPoint): Float {
        val unit = forward.normalizedOrNull() ?: return 0f
        return kotlin.math.atan2(-unit.xM, -unit.zM).toFloat()
    }

    /** 一行日志：摆放位被写进日志之后，"门为什么不在正前方"才有据可查。 */
    fun describe(spot: PortalSpot): String =
        String.format(
            Locale.US,
            "中心=(%.2f,%.2f) 地面Y=%.3f 离人=%.2fm 夹进地板=%s",
            spot.centerM.xM,
            spot.centerM.zM,
            spot.floorYM,
            spot.distanceFromPlayerM,
            spot.clampedIntoFloor,
        )
}
