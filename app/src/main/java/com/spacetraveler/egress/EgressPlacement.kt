package com.spacetraveler.egress

import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 水平面上的一点（**米**）。
 *
 * 用在两处，两处都是 Stage 坐标的水平分量（X 向右、Z 向后，Y 向上）：
 * - 玩家脚下 / 传送门中心 / 光柱落点：都是"脚下那一块地板"的位置；
 * - 世界平移量 `Δ`：纯水平，垂直由地形接触面决定。
 *
 * 不叫 `Vec2`：本项目已有 `Vec3` / `DoubleVec3`，再造一个通用向量类型会让
 * "这是米还是模型单位"重新变得看不出来。
 */
data class HorizontalPoint(val xM: Double, val zM: Double) {

    /** 到另一点的水平距离（米）。 */
    fun distanceTo(other: HorizontalPoint): Double = hypot(xM - other.xM, zM - other.zM)

    /** 两点相加（用于"落点 + 外移量"）。 */
    operator fun plus(other: HorizontalPoint): HorizontalPoint =
        HorizontalPoint(xM + other.xM, zM + other.zM)

    /** 两点相减（`a - b` = 从 b 指向 a 的位移）。 */
    operator fun minus(other: HorizontalPoint): HorizontalPoint =
        HorizontalPoint(xM - other.xM, zM - other.zM)

    /** 乘以标量（用于沿单位方向外移）。 */
    operator fun times(scale: Double): HorizontalPoint = HorizontalPoint(xM * scale, zM * scale)

    /**
     * 单位化；长度接近 0 时返回 `null`。
     *
     * 返回 `null` 而不是零向量：零向量当方向用会让外移逻辑原地打转，
     * 调用方必须显式处理"没有方向"这个退化情况。
     */
    fun normalizedOrNull(): HorizontalPoint? {
        val length = hypot(xM, zM)
        if (length < DEGENERATE_LENGTH_M) return null
        return HorizontalPoint(xM / length, zM / length)
    }

    private companion object {
        /** 判零长度（米）：远小于任何有意义的外移步长（0.1 m）。 */
        const val DEGENERATE_LENGTH_M = 1e-6
    }
}

/** 出舱落点的地形可站立性。 */
enum class TerrainStandability {
    /** 坡度在门槛内，可以站。 */
    STANDABLE,

    /** 坡度超过 35°：拒绝出舱，提示换个位置降落。 */
    TOO_STEEP,

    /** 没有解析高度场（不应发生在有地表的降落后，留作防御）。 */
    NO_TERRAIN,
}

/** 外移原因：日志要能说清是哪条判据没满足。 */
enum class OutwardShiftReason {
    /** 不需要外移（净空够 / 或本来就在船体 0.6 m 外）。 */
    NONE,

    /** 机腹净空 < 2.2 m，沿机身纵向往外挪。 */
    BELLY_CLEARANCE,

    /** 净空够但脚下离船体太近（< 0.6 m）。 */
    HULL_DISTANCE,
}

/**
 * 外移结果。
 *
 * @param point 外移后的落点（米，Stage 水平坐标）
 * @param shiftM 实际外移量（米，0…[EgressPlacement.MAX_OUTWARD_SHIFT_M]）
 * @param reason 为什么要外移
 * @param satisfied 是否真的满足了"离船体 ≥ 0.6 m"；`false` 表示 1 m 用尽仍不满足，
 *   适配层必须把这件事写进日志（不许静默）
 */
data class OutwardShift(
    val point: HorizontalPoint,
    val shiftM: Double,
    val reason: OutwardShiftReason,
    val satisfied: Boolean,
)

/**
 * 出舱落点与回舱判定的**纯函数**集合（不 import SDK，JVM 可测）。
 *
 * 这里只做几何：站在门里没有、光柱落点在哪、要不要外移、世界该平移多少、能不能回舱。
 * 实体摆放与 Stage 切换在适配层，不在本文件。
 */
object EgressPlacement {

    /** 传送门外径（米）：负责人 2026-11-24 定 1.20 m。 */
    const val PORTAL_OUTER_RADIUS_M: Double = 0.60

    /** 传送门内盘半径（米）：外径 1.20 − 边框。 */
    const val PORTAL_INNER_RADIUS_M: Double = 0.475

    /**
     * 站立判定的头心水平半径（米）＝ **0.45**。
     *
     * 内盘 0.475 m 留 2.5 cm 容差（设计文档写"5 cm"但给的阈值是 0.45，
     * 这里以可执行的 0.45 为准，并在 §3.3 一并改口径）。
     */
    const val PORTAL_STAND_RADIUS_M: Double = 0.45

    /** 回舱半径（米）：回到光柱落点 0.6 m 内即可，不要求对准传送门。 */
    const val RETURN_RADIUS_M: Double = 0.6

    /** 机腹净空达到这个值就不需要外移（米）：1.7 m 的人能站直。 */
    const val MIN_BELLY_CLEARANCE_M: Double = 2.2

    /** 落点离最近船体顶点的水平距离下限（米）。 */
    const val MIN_HULL_DISTANCE_M: Double = 0.6

    /** 允许的最大外移量（米，负责人 2026-11-24 拍板 ≤ 1 m）。 */
    const val MAX_OUTWARD_SHIFT_M: Double = 1.0

    /** 外移搜索步长（米）：0.1 m 小于一个人肩宽，不会跳过可行位置。 */
    const val OUTWARD_STEP_M: Double = 0.1

    /** 可站立的最大坡度（度）：与 `LandingSite.MAX_SLOPE_DEGREES` 同口径。 */
    const val MAX_STANDABLE_SLOPE_DEGREES: Double = 35.0

    /**
     * 玩家是否站在传送门里（用于 `EgressAvailability.ARMED`）。
     *
     * 用**平面内距离**，不做物理碰撞：更便宜，也不受 Stage 坐标漂移影响
     * （与旧设计同一条理由，见 `design/egress.md` §3.3）。
     *
     * @param headFloor 头部在脚下的水平投影；`null` 表示拿不到头显位姿（按"不在门里"处理）
     * @param portalCenter 传送门中心（当前摆放位，不是写死的默认位）
     * @param insideFloorBand 脚底是否落在该地板带内（`HostSurfaceRules.FLOOR_LEVEL_BAND_M`）
     */
    fun isStandingInPortal(
        headFloor: HorizontalPoint?,
        portalCenter: HorizontalPoint,
        insideFloorBand: Boolean,
    ): Boolean {
        if (headFloor == null || !insideFloorBand) return false
        return headFloor.distanceTo(portalCenter) <= PORTAL_STAND_RADIUS_M
    }

    /**
     * 出舱口在水平面上的**竖直投影**（米，Stage 坐标）。
     *
     * 光柱沿飞船本地 +Y 打下去，所以落点就是"出舱口局部 XZ 经船体偏航旋转 + 飞船位置"。
     * 这里不处理坡度 / 净空 —— 那是 [outwardShift] 与 [standability] 的事。
     *
     * @param anchor 出舱口（飞船局部，米）
     * @param shipWorld 飞船原点在 Stage 水平坐标里的位置（米）
     * @param yawRadians 船体偏航（弧度，绕 +Y；0 表示机头朝 Stage −Z）
     */
    fun landingPoint(
        anchor: HatchAnchor,
        shipWorld: HorizontalPoint,
        yawRadians: Float,
    ): HorizontalPoint {
        val yaw = yawRadians.toDouble()
        val cosYaw = cos(yaw)
        val sinYaw = sin(yaw)
        return HorizontalPoint(
            xM = shipWorld.xM + anchor.xM * cosYaw + anchor.zM * sinYaw,
            zM = shipWorld.zM - anchor.xM * sinYaw + anchor.zM * cosYaw,
        )
    }

    /**
     * 船尾方向（水平单位向量，Stage 坐标）。
     *
     * "沿机身纵向外移"在方案里指往机尾外侧推（`design/egress.md` §2.3）。
     * 飞船本地 +Z 是机尾，偏航 `yaw` 后：`x = sin(yaw)`、`z = cos(yaw)`。
     */
    fun tailDirection(yawRadians: Float): HorizontalPoint {
        val yaw = yawRadians.toDouble()
        return HorizontalPoint(xM = sin(yaw), zM = cos(yaw))
    }

    /**
     * 机腹净空不足时，沿机身纵向外移落点。
     *
     * 规则（负责人 2026-11-24 拍板）：
     * - 净空 ≥ [MIN_BELLY_CLEARANCE_M] ⇒ **不外移**（人能站在机腹下）；
     * - 净空 < 2.2 m ⇒ 沿 [tailDirection] 每次 0.1 m 往外试，直到脚下离船体
     *   ≥ [MIN_HULL_DISTANCE_M] 或 1 m 用尽；用尽仍不满足时 `satisfied = false`，
     *   调用方**必须**把外移量与"未满足"写进日志（模型没长好的证据，不许静默）。
     *
     * @param landing 光柱落点（未外移，米）
     * @param bellyClearanceM 机腹净空（米，来自 `ShipLandingGear.BELLY_CLEARANCE_M`）
     * @param hullDistanceM 给定落点，到最近船体顶点的水平距离（米）；由适配层提供真实几何，
     *   纯函数本身不持有模型（这样 JVM 用假几何就能验门槛）
     * @param tail 外移方向（单位向量，见 [tailDirection]）
     */
    fun outwardShift(
        landing: HorizontalPoint,
        bellyClearanceM: Double,
        hullDistanceM: (HorizontalPoint) -> Double,
        tail: HorizontalPoint = HorizontalPoint(0.0, 1.0),
    ): OutwardShift {
        if (bellyClearanceM >= MIN_BELLY_CLEARANCE_M) {
            return OutwardShift(landing, 0.0, OutwardShiftReason.NONE, satisfied = true)
        }
        if (hullDistanceM(landing) >= MIN_HULL_DISTANCE_M) {
            return OutwardShift(landing, 0.0, OutwardShiftReason.BELLY_CLEARANCE, satisfied = true)
        }
        val direction = tail.normalizedOrNull()
            ?: return OutwardShift(landing, 0.0, OutwardShiftReason.BELLY_CLEARANCE, satisfied = false)

        var shiftM = 0.0
        while (shiftM + OUTWARD_STEP_M <= MAX_OUTWARD_SHIFT_M + 1e-9) {
            shiftM += OUTWARD_STEP_M
            val candidate = landing + direction * shiftM
            if (hullDistanceM(candidate) >= MIN_HULL_DISTANCE_M) {
                return OutwardShift(candidate, shiftM, OutwardShiftReason.BELLY_CLEARANCE, satisfied = true)
            }
        }
        val exhausted = landing + direction * MAX_OUTWARD_SHIFT_M
        return OutwardShift(
            exhausted,
            MAX_OUTWARD_SHIFT_M,
            OutwardShiftReason.BELLY_CLEARANCE,
            satisfied = hullDistanceM(exhausted) >= MIN_HULL_DISTANCE_M,
        )
    }

    /**
     * 世界平移量（米）：把地表世界根平移到"光柱落点正好在玩家脚下"。
     *
     * `Δ = 玩家脚下 − 光柱落点`。把世界根加上 `Δ` 之后，落点的世界位置就等于玩家脚下；
     * **玩家自己一步都没动**。这正是平台没有相机控制权时的等价做法（`design/egress.md` §5）。
     *
     * @param playerGround 切换完成后重算的玩家脚下位置（米，Stage 水平坐标）
     * @param spawn 光柱落点（米，同一坐标系）
     */
    fun worldShift(playerGround: HorizontalPoint, spawn: HorizontalPoint): HorizontalPoint =
        playerGround - spawn

    /**
     * 玩家是否在回舱范围内（光柱落点 0.6 m 内）。
     *
     * 回舱**不要求**回到舱内传送门的投影位置（负责人 2026-11-24）。
     */
    fun isAtReturnPoint(
        playerGround: HorizontalPoint,
        spawn: HorizontalPoint,
        radiusM: Double = RETURN_RADIUS_M,
    ): Boolean = playerGround.distanceTo(spawn) <= radiusM

    /**
     * 落点能不能站：坡度 ≤ 35° 且有地形。
     *
     * 与降落判定同口径（`LandingSite.MAX_SLOPE_DEGREES = 30°` 是**降落**门槛，
     * 出舱允许 35° 是设计 §6 的独立门槛），避免"能落不能站"的倒挂。
     *
     * @param slopeDegrees 落点坡度（度，0 = 水平）
     * @param hasTerrain 该天体是否有解析高度场
     */
    fun standability(slopeDegrees: Double, hasTerrain: Boolean): TerrainStandability {
        if (!hasTerrain) return TerrainStandability.NO_TERRAIN
        if (!slopeDegrees.isFinite()) return TerrainStandability.NO_TERRAIN
        return if (slopeDegrees > MAX_STANDABLE_SLOPE_DEGREES) {
            TerrainStandability.TOO_STEEP
        } else {
            TerrainStandability.STANDABLE
        }
    }

    /**
     * 外移的日志行：**必须**可读，能追到"模型没长好"。
     *
     * 形如 `出舱落点外移=0.40m 原因=BELLY_CLEARANCE 满足=true`。
     */
    fun outwardShiftLogLine(shift: OutwardShift): String =
        String.format(
            Locale.US,
            "出舱落点外移=%.2fm 原因=%s 满足=%s",
            shift.shiftM,
            shift.reason.name,
            shift.satisfied,
        )
}
