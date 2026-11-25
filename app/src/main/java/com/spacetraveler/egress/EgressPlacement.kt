package com.spacetraveler.egress

import com.spacetraveler.landing.ShipLandingGear
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.surface.GroundStandability
import com.spacetraveler.surface.TerrainStandability
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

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

    /**
     * 机腹净空达到这个值就不需要外移（米）：1.7 m 的人能站直。
     *
     * 判据读的是**出舱口正下方**的局部净空（`ShipLandingGear.HATCH_LOCAL_CLEARANCE_M`），
     * 不是全船最低点。两者相差 1.76 m，用错就会把"站得下"判成"站不下"（BUG-0186）。
     */
    const val MIN_BELLY_CLEARANCE_M: Double = 2.2

    /** 落点离最近船体顶点的水平距离下限（米）。 */
    const val MIN_HULL_DISTANCE_M: Double = 0.6

    /**
     * 允许的最大外移量（米）。
     *
     * ## 2026-11-24 实测改口径：1.0 → 6.0
     *
     * 原口径「≤ 1 m」是负责人按"出舱口离机尾约 1 m"的假设拍的。实测不是这样：
     * 中间出舱口在局部 `z = +5.0 m`，而机尾在 `+8.7207 m`（`ShipLandingGear.HULL_HALF_LENGTH_M`），
     * 也就是说**机尾比出舱口再往后 3.72 m**。要在机尾外侧留出 0.6 m，最少需要
     * `8.7207 + 0.6 − 5.0 = 4.32 m` —— 1 m 的上限永远不够，只会走到"用尽仍不满足"。
     *
     * 6.0 m 的余量留给"锚点视觉校准后位置有偏差"的情况（`HatchAnchors.VISUALLY_CALIBRATED = false`）。
     * 上限仍然存在，是为了让"模型改坏了"表现为一条 `满足=false` 的日志，而不是无限外移。
     */
    const val MAX_OUTWARD_SHIFT_M: Double = 6.0

    /** 外移搜索步长（米）：0.1 m 小于一个人肩宽，不会跳过可行位置。 */
    const val OUTWARD_STEP_M: Double = 0.1

    /** 可站立的最大坡度（度）：唯一来源是 `surface/GroundStandability.MAX_SLOPE_DEGREES`（降落的 30° 是另一条门槛）。 */
    const val MAX_STANDABLE_SLOPE_DEGREES: Double = GroundStandability.MAX_SLOPE_DEGREES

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
     * [landingPoint] 的**反解**：给定出舱口落点，求飞船原点应放在哪里。
     *
     * ## 为什么需要反解
     *
     * 地表世界不移动世界根，而是"锚在玩家脚下、船对光柱"（`docs/design/surface-world.md` §4）：
     * 玩家脚下是已知的（Stage 坐标），光柱落点必须与它重合，于是飞船位置 = 脚下 − 旋转后的出舱口偏移。
     * 这与"把世界根加 Δ"逐项等价，但只对船做一次减法，不引入第二套绝对坐标。
     *
     * ```
     * landing = ship + R(yaw) · anchor.xz      （[landingPoint]）
     * ship    = landing − R(yaw) · anchor.xz   （本函数）
     * ```
     *
     * @param anchor 出舱口（飞船局部，米）
     * @param landing 期望的光柱落点（米，Stage 水平坐标；通常就是玩家脚下）
     * @param yawRadians 船体偏航（弧度，绕 +Y；0 表示机头朝 Stage −Z）
     * @return 飞船原点的 Stage 水平坐标（米）
     */
    fun shipWorldForLandingPoint(
        anchor: HatchAnchor,
        landing: HorizontalPoint,
        yawRadians: Float,
    ): HorizontalPoint {
        val yaw = yawRadians.toDouble()
        val cosYaw = cos(yaw)
        val sinYaw = sin(yaw)
        return HorizontalPoint(
            xM = landing.xM - (anchor.xM * cosYaw + anchor.zM * sinYaw),
            zM = landing.zM - (-anchor.xM * sinYaw + anchor.zM * cosYaw),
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
     * 水平面内一点到**船体包围盒**的距离（米，飞船局部坐标）。
     *
     * 盒子是 `x ∈ [−halfX, +halfX]`、`z ∈ [−halfZ, +halfZ]`（模型原点在 X / Z 居中）。
     * 点在盒内时返回 0；否则返回点到盒子的最近距离。
     *
     * ## 为什么用包围盒而不是真实三角面
     *
     * 真实几何在适配层（GLB 里 9 296 个顶点），而"人站不站得下"只需要一个**保守下界**：
     * 包围盒永远不小于船体，所以按它算出来的外移量只会偏大，不会把人塞进船体。
     * 偏大的代价是落点离船略远；偏小的代价是出舱后卡在船体里（2026-11-24 的实际现象）。
     *
     * @param point 待测点（米，飞船局部 XZ）
     * @param halfX 盒子在 X 方向的半尺寸（米，`ShipLandingGear.HULL_HALF_WIDTH_M`）
     * @param halfZ 盒子在 Z 方向的半尺寸（米，`ShipLandingGear.HULL_HALF_LENGTH_M`）
     */
    fun hullBoxDistance(point: HorizontalPoint, halfX: Double, halfZ: Double): Double {
        val dx = max(abs(point.xM) - halfX, 0.0)
        val dz = max(abs(point.zM) - halfZ, 0.0)
        return hypot(dx, dz)
    }

    /**
     * 出舱口的落点**在飞船局部坐标里**该沿机身纵向（+Z = 机尾）外移多少。
     *
     * 这是 [outwardShift] 的地表专用入口：把"出舱口局部 XZ"当成落点、把 [hullBoxDistance]
     * 当成离船体的距离，整个搜索都在**局部坐标**里做 —— 因此不需要先摆好飞船再回头测距离
     * （那是循环依赖：飞船位置取决于落点，落点又取决于离船距离）。
     *
     * ## 2026-11-24 二次实测：默认应当**不外移**
     *
     * 净空默认取 [ShipLandingGear.HATCH_LOCAL_CLEARANCE_M]（出舱口正下方 2.4283 m），
     * 它 ≥ 2.2 m ⇒ 人能站在出舱口圆形正下方，**不触发外移**。
     *
     * 之前这里取的是 `BELLY_CLEARANCE_M`（全船最低 0.6646 m），那个最低点在机头侧龙骨
     * （`x=+0.294 / z=−6.539`），离出舱口 11 m 以上，与"出舱口能不能站人"无关。
     * 用错导致每次出舱都被无谓外移到机尾外侧 4.4 m（现象：出舱第一帧正对机尾）。
     * 外移分支**保留**：真实地形上若有起落架陷进地面、或将来换更高的飞船模型，
     * 局部净空仍可能不足，那时才需要往机尾外侧退。
     *
     * @param anchor 出舱口（飞船局部坐标，米）
     * @param bellyClearanceM 出舱口正下方的局部净空（米，默认取 `HATCH_LOCAL_CLEARANCE_M`）
     * @param hullHalfXM 船体包围盒 X 半尺寸（米）
     * @param hullHalfZM 船体包围盒 Z 半尺寸（米）
     * @return 外移结果；[OutwardShift.point] 是**局部**坐标下外移后的落点（XZ）
     */
    fun hatchLandingShift(
        anchor: HatchAnchor,
        bellyClearanceM: Double = ShipLandingGear.HATCH_LOCAL_CLEARANCE_M,
        hullHalfXM: Double = ShipLandingGear.HULL_HALF_WIDTH_M,
        hullHalfZM: Double = ShipLandingGear.HULL_HALF_LENGTH_M,
        tail: HorizontalPoint = HorizontalPoint(0.0, 1.0),
    ): OutwardShift =
        outwardShift(
            landing = HorizontalPoint(xM = anchor.xM, zM = anchor.zM),
            bellyClearanceM = bellyClearanceM,
            hullDistanceM = { candidate -> hullBoxDistance(candidate, hullHalfXM, hullHalfZM) },
            tail = tail,
        )

    /**
     * 出舱口局部净空不足时，沿机身纵向外移落点。
     *
     * 规则（负责人 2026-11-24 拍板，口径 2026-11-24 二次澄清）：
     * - **首选：不外移**，人就站在出舱口圆形正下方 —— 只要该口正下方的局部净空
     *   ≥ [MIN_BELLY_CLEARANCE_M]，这一条就是当前模型（2.4283 m）的实际情况；
     * - 净空 < 2.2 m（局部真的站不下）⇒ 沿 [tailDirection] 每次 0.1 m 往外试，直到脚下离船体
     *   ≥ [MIN_HULL_DISTANCE_M] 或 [MAX_OUTWARD_SHIFT_M] 用尽；用尽仍不满足时 `satisfied = false`，
     *   调用方**必须**把外移量与"未满足"写进日志（模型没长好的证据，不许静默）。
     *
     * 也就是说：外移是**兜底**，不是默认路径（BUG-0186）。
     *
     * @param landing 光柱落点（未外移，米）
     * @param bellyClearanceM 出舱口**正下方的局部**净空（米，通常来自
     *   `ShipLandingGear.HATCH_LOCAL_CLEARANCE_M`；**不是**全船最低点 `BELLY_CLEARANCE_M`）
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
     * 判据本体搬到 `surface/GroundStandability`（`locomotion` 也要用同一个门槛，
     * 不能让"出舱"和"行走"各判一次）。这里只做转发，调用方与日志口径不变。
     *
     * @param slopeDegrees 落点坡度（度，0 = 水平）
     * @param hasTerrain 该天体是否有解析高度场
     */
    fun standability(slopeDegrees: Double, hasTerrain: Boolean): TerrainStandability =
        GroundStandability.of(slopeDegrees, hasTerrain)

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
