package com.spacetraveler.egress

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.portal.PairedPortalModel
import java.util.Locale
import kotlin.math.abs

/**
 * 传送门在地板上的**摆放位**（米，Stage 坐标）。
 *
 * ## 为什么单独一个类型
 *
 * "门在哪"同时被三处读：实体摆放（适配层）、站立判定（`EgressPlacement.isStandingInPortal`）、
 * 持久化（将来的空间锚点 + 局部偏移）。写成 `Pair<Float, Float>` 或两个裸参数，
 * 三处迟早有一处把 X / Z 传反 —— 而症状是"门画在这儿、站那儿才算进来"，很难一眼看出。
 *
 * @param centerM 门框中心（水平，米）
 * @param floorYM 脚下这块地板的高度（米，Stage 的 Y）；实体自己再加贴地偏移
 * @param fitted 这块地板放得下门（可走距离 ≥ `MIN_DISTANCE_FROM_PLAYER_M`，且门中心落在内缩矩形内）；false 时调用方**不许**摆门
 * @param clampedIntoFloor 是否因为太靠边而比默认距离更近（日志要写出来：玩家会看到门不在正前方）
 * @param distanceFromPlayerM 夹完之后离玩家脚下多远（米）；正常情况 = 1.2
 */
data class PortalSpot(
    val centerM: HorizontalPoint,
    val floorYM: Double,
    val fitted: Boolean,
    val clampedIntoFloor: Boolean,
    val distanceFromPlayerM: Double,
    /** 这块地板的中心（水平，米）：抓起后把台子夹回地板内时用。 */
    val floorCenterM: HorizontalPoint = HorizontalPoint(0.0, 0.0),
    /** 地板沿 Stage X 的半宽（米）。 */
    val floorHalfWidthM: Double = 0.0,
    /** 地板沿 Stage Z 的半深（米）。 */
    val floorHalfDepthM: Double = 0.0,
)

/**
 * 传送门**默认摆放位**的纯函数（`design/egress.md` §3.2）。
 *
 * 口径（负责人 2026-11-24 拍板）：
 * - 默认位是**玩家正前方 1.2 m 的地板上**（脚前方，不挡动线）；
 * - 只允许落在地板带内：门框四个底角都要留 [FLOOR_EDGE_MARGIN_M]，不许门框悬在地板外；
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
     * 放得下门的最小距离（米）。
     *
     * 0.6 m：门厚 `0.3 m` ⇒ 门框近边在眼前 `0.45 m`，人还站得下；再近就是门贴在脸上，
     * 玩家会以为"门没摆出来"。小于这个距离时不摆门，由调用方给出拒绝回执（诚实失败）。
     */
    const val MIN_DISTANCE_FROM_PLAYER_M: Double = 0.6

    /**
     * 门框外沿离地板边缘的最小余量（米）。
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

    /** 方向分量的退化阈值：小于它就当该轴不受约束（`tan` 近 90° 时不能除）。 */
    private const val AXIS_DIRECTION_EPS: Double = 1e-9

    /**
     * 求默认摆放位。
     *
     * 做法是**沿玩家正前方这条射线求可走距离**，而不是把落点直接夹进矩形：
     * 门恒正面朝玩家，所以门框足迹在整条射线上的轴对齐半尺寸是常量（`PairedPortalModel.footprintHalfExtents`），
     * 射线进入"地板内缩 `半尺寸 + 余量`"的那个矩形时的参数就是最长可走距离。
     *
     * 这样得到两条不变式，旧实现（把点夹进矩形）都破坏过：
     * 1. 门框四个底角一定在地板内（旧实现按圆形门半径 `0.60 m` 夹，比门半宽 `0.85 m` 窄 `0.25 m` ⇒ 底角悬空，BUG-0241）；
     * 2. 门一定在玩家**前方**（旧实现夹过头会把门放到玩家身后，`frontFacingYaw` 随之掉头 180°）。
     *
     * 射线只约束"走的那条线"两端；**侧墙**由"中心必须落在内缩矩形内"这一条兜住 ——
     * 门宽是横向的，站着偏一侧朝纵深走时，侧墙同样会让底角越界（R1 不允许横向让位，只能拒摆）。
     *
     * 放不下（可走距离 < [MIN_DISTANCE_FROM_PLAYER_M]，或中心落在内缩矩形外）时返回 `fitted=false`，
     * 由调用方拒绝摆放 ——
     * 不硬塞一扇贴脸的门，也不假装摆好了。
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
        // 门正面朝玩家 ⇒ 正面水平分量 = −unit，与"沿射线走多远"无关
        val footprint =
            PairedPortalModel.footprintHalfExtents(
                HorizontalPoint(xM = -unit.xM, zM = -unit.zM),
            )
        val usableHalfWidthM =
            (floorHalfWidthM - footprint.halfAlongXM - FLOOR_EDGE_MARGIN_M).coerceAtLeast(0.0)
        val usableHalfDepthM =
            (floorHalfDepthM - footprint.halfAlongZM - FLOOR_EDGE_MARGIN_M).coerceAtLeast(0.0)

        // 射线与"内缩矩形"的出口参数：取两轴里更早到的那个（玩家已在内缩区外时为负）
        val exitX = axisExitDistanceM(
            offsetM = playerFloor.xM - floorCenter.xM,
            directionM = unit.xM,
            halfExtentM = usableHalfWidthM,
        )
        val exitZ = axisExitDistanceM(
            offsetM = playerFloor.zM - floorCenter.zM,
            directionM = unit.zM,
            halfExtentM = usableHalfDepthM,
        )
        val maxAdvanceM = minOf(exitX, exitZ).coerceAtLeast(0.0)
        val advanceM = minOf(DEFAULT_DISTANCE_FROM_PLAYER_M, maxAdvanceM)
        val center = playerFloor + unit * advanceM
        // 射线只约束了"走的那条线"两端的墙；门宽是**横向**的，侧墙要靠这一条：
        // 中心落在内缩矩形外 ⇒ 门框某一侧底角必然越界。R1 要求横向偏移恒 0（不许侧移让位），
        // 所以这里只能判"放不下"，不能把门推到一边。
        val insideFloorBand =
            abs(center.xM - floorCenter.xM) <= usableHalfWidthM + CLAMP_TOLERANCE_M &&
                abs(center.zM - floorCenter.zM) <= usableHalfDepthM + CLAMP_TOLERANCE_M
        return PortalSpot(
            centerM = center,
            floorYM = floorYM,
            fitted = insideFloorBand && advanceM >= MIN_DISTANCE_FROM_PLAYER_M,
            clampedIntoFloor = advanceM < DEFAULT_DISTANCE_FROM_PLAYER_M - CLAMP_TOLERANCE_M,
            distanceFromPlayerM = advanceM,
            floorCenterM = floorCenter,
            floorHalfWidthM = floorHalfWidthM,
            floorHalfDepthM = floorHalfDepthM,
        )
    }

    /**
     * 一条从 [offsetM] 出发、方向 [directionM] 的射线，走到 `±halfExtentM` 边界时的参数（米）。
     *
     * @return 正数 = 还能沿该轴走这么远；负数 = 起点已越过边界；`+∞` = 该轴方向分量为 0（不受这条边约束）
     */
    private fun axisExitDistanceM(
        offsetM: Double,
        directionM: Double,
        halfExtentM: Double,
    ): Double = when {
        directionM > AXIS_DIRECTION_EPS -> (halfExtentM - offsetM) / directionM
        directionM < -AXIS_DIRECTION_EPS -> (-halfExtentM - offsetM) / directionM
        else -> Double.POSITIVE_INFINITY
    }

    /**
     * 水平朝向 → 绕 +Y 的偏航（弧度）。
     *
     * 门框本身关于自身中面左右对称，偏航只影响"哪一面对着谁"；取玩家朝向是为了让
     * `A1` 正面（局部 −Z）落在玩家这一侧 —— 写成"前向对齐"会把 `A1` / `B1` 互换。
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

    /**
     * 地面传送出口的**默认摆放位**（纯函数）。
     *
     * 2026-12-11 起出口是 `portal/teleport_pad_v1.glb` 台子：水平 1.00 × 0.98 m、
     * 水平最大半径 0.506 m。默认位沿用旧口径「玩家正前方 1.2 m 的地板上」，
     * 收边按 [HATCH_RADIUS_M] = 0.55 m（比真实半径多 4 cm，保证台子不插进墙里）。
     *
     * @param playerFloor 玩家脚下（头部水平投影，米）
     * @param forward 玩家朝向的水平分量（无需单位化）
     * @param floorCenter 地板中心（米）
     * @param floorHalfWidthM 地板沿 Stage X 的半宽（米）
     * @param floorHalfDepthM 地板沿 Stage Z 的半深（米）
     * @param floorYM 地板高度（米，Stage 的 Y）
     * @return 摆放位；`fitted=false` 时调用方不要摆台子（说明这块地板放不下 1.1 m 见方的圆）
     */
    fun defaultHatchSpot(
        playerFloor: HorizontalPoint,
        forward: HorizontalPoint,
        floorCenter: HorizontalPoint,
        floorHalfWidthM: Double,
        floorHalfDepthM: Double,
        floorYM: Double,
    ): PortalSpot {
        val unit = forward.normalizedOrNull() ?: DEFAULT_FORWARD
        val usableHalfWidthM =
            (floorHalfWidthM - HATCH_RADIUS_M - FLOOR_EDGE_MARGIN_M).coerceAtLeast(0.0)
        val usableHalfDepthM =
            (floorHalfDepthM - HATCH_RADIUS_M - FLOOR_EDGE_MARGIN_M).coerceAtLeast(0.0)
        val exitX =
            axisExitDistanceM(
                offsetM = playerFloor.xM - floorCenter.xM,
                directionM = unit.xM,
                halfExtentM = usableHalfWidthM,
            )
        val exitZ =
            axisExitDistanceM(
                offsetM = playerFloor.zM - floorCenter.zM,
                directionM = unit.zM,
                halfExtentM = usableHalfDepthM,
            )
        val maxAdvanceM = minOf(exitX, exitZ).coerceAtLeast(0.0)
        val advanceM = minOf(HATCH_DEFAULT_DISTANCE_M, maxAdvanceM)
        val center = playerFloor + unit * advanceM
        val insideFloorBand =
            abs(center.xM - floorCenter.xM) <= usableHalfWidthM + CLAMP_TOLERANCE_M &&
                abs(center.zM - floorCenter.zM) <= usableHalfDepthM + CLAMP_TOLERANCE_M
        return PortalSpot(
            centerM = center,
            floorYM = floorYM,
            // 圆盖可以比门更靠近玩家：只要圆心在地板内缩区内，站进去就有完整的 0.95 m 内盘。
            fitted = insideFloorBand && advanceM >= HATCH_MIN_DISTANCE_FROM_PLAYER_M,
            clampedIntoFloor = advanceM < HATCH_DEFAULT_DISTANCE_M - CLAMP_TOLERANCE_M,
            distanceFromPlayerM = advanceM,
            floorCenterM = floorCenter,
            floorHalfWidthM = floorHalfWidthM,
            floorHalfDepthM = floorHalfDepthM,
        )
    }

    /** 地面传送出口的放置半径（米）：模型水平最大半径 0.506 m，取 0.55 m 留 4 cm 余量。 */
    const val HATCH_RADIUS_M: Double = 0.55

    /** 圆盖默认位离玩家的距离（米）：沿旧圆形装置口径 1.2 m。 */
    const val HATCH_DEFAULT_DISTANCE_M: Double = 1.2

    /**
     * 圆盖能被感知为"在脚前"的最小距离（米）。
     *
     * 0.35 m 比门槛 0.60 m 小：小房间里宁可把盖子放在近处，也不要完全没有出舱装置。
     * 玩家始终可以迈出内盘取消弹窗，所以"太近"不会造成误触。
     */
    const val HATCH_MIN_DISTANCE_FROM_PLAYER_M: Double = 0.35

    /**
     * 把抓握拖动后的台子中心夹回**同一块地板**（纯函数）。
     *
     * 玩家可能把台子拖向墙：提交前必须按 [HATCH_RADIUS_M] + [FLOOR_EDGE_MARGIN_M] 内缩，
     * 否则台子会一半插进墙里。只夹水平位置，高度永远回到 [PortalSpot.floorYM]
     * （用户 2026-12-11：放手后"自动落到地面水平放置"）。
     *
     * @param centerM 拖动后的目标中心（米）
     * @param spot 起始摆放位（提供地板中心 / 半宽 / 半深）
     * @return 夹进地板后的中心；地板小到放不下台子时返回 `null`（调用方写回原位）
     */
    fun clampHatchCenter(centerM: HorizontalPoint, spot: PortalSpot): HorizontalPoint? {
        val usableHalfWidthM =
            spot.floorHalfWidthM - HATCH_RADIUS_M - FLOOR_EDGE_MARGIN_M
        val usableHalfDepthM =
            spot.floorHalfDepthM - HATCH_RADIUS_M - FLOOR_EDGE_MARGIN_M
        if (usableHalfWidthM < 0.0 || usableHalfDepthM < 0.0) return null
        return HorizontalPoint(
            xM =
                (centerM.xM - spot.floorCenterM.xM)
                    .coerceIn(-usableHalfWidthM, usableHalfWidthM) + spot.floorCenterM.xM,
            zM =
                (centerM.zM - spot.floorCenterM.zM)
                    .coerceIn(-usableHalfDepthM, usableHalfDepthM) + spot.floorCenterM.zM,
        )
    }

    /** 一行日志：摆放位被写进日志之后，"门为什么不在正前方"才有据可查。 */
    fun describe(spot: PortalSpot): String =        String.format(
            Locale.US,
            "中心=(%.2f,%.2f) 地面Y=%.3f 离人=%.2fm 夹进地板=%s 放得下=%s",
            spot.centerM.xM,
            spot.centerM.zM,
            spot.floorYM,
            spot.distanceFromPlayerM,
            spot.clampedIntoFloor,
            spot.fitted,
        )
}
