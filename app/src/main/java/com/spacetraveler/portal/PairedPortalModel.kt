package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 立式矩形门的**位姿**（米，Stage 水平坐标 + 脚下高度）。
 *
 * 坐标系约定（与 `PortalPlacement.yawOfForward` 同一套，不要另立一套）：
 * - 门的**正面** = 局部 `−Z` 轴的世界方向（[frontDirection]）；
 * - 绕 `+Y` 转 `θ` 把局部 `−Z` 映射到 `(−sinθ, 0, −cosθ)` ⇒ `θ = atan2(−fx, −fz)`；
 * - 舱内门正面是 `A1`（朝玩家）、舱外门正面是 `B2`（朝出舱点），
 *   两条都由"正面朝谁"这一个公式给出 —— **不要**写成"前向对齐"，那会把 A1/B1 互换。
 *
 * `floorYM` 是**门槛下的地面高度**（不是净开口底）：模型原点在底面，
 * 所以实体 `position.y` 直接写它，不必再加 [PairedPortalModel.THRESHOLD_HEIGHT_M]。
 *
 * @param centerM 门框水平中心（米；模型原点在 X / Z 居中，不是门洞中心）
 * @param floorYM 门框底面所在地面高度（米，Stage 的 Y）
 * @param yawRadians 绕 +Y 的偏航（弧度）
 */
data class DoorPose(
    val centerM: HorizontalPoint,
    val floorYM: Double,
    val yawRadians: Float,
) {
    /**
     * 正面法线（水平单位向量，米）。
     *
     * 推导见类注释：局部 `−Z` 经偏航 `θ` 后是 `(−sinθ, 0, −cosθ)`。
     */
    val frontDirection: HorizontalPoint
        get() =
            HorizontalPoint(
                xM = -sin(yawRadians.toDouble()),
                zM = -cos(yawRadians.toDouble()),
            )

    /** 背面的水平单位向量（= 正面的反向）。`A2` / `B1` 就在这一侧。 */
    val backDirection: HorizontalPoint
        get() = frontDirection * -1.0

    /** 偏航的度数（日志 / 调试口令用）。 */
    fun yawDegrees(): Float = Math.toDegrees(yawRadians.toDouble()).toFloat()
}

/** 观察者相对门平面的**一侧**：`FRONT` = `A1` / `B2` 侧，`BACK` = `B1` / `A2` 侧。 */
enum class DoorFaceSide {
    /** 正面：舱内 = `A1`（能看见舱外），舱外 = `B2`（能看见真实房间）。 */
    FRONT,

    /** 背面：舱内 = `B1`（看见自己这侧的房间），舱外 = `A2`（看见自己这侧的地表）。 */
    BACK,
}

/**
 * `A2` 侧可达性判定结果。
 *
 * @param reachable 玩家能不能绕到门背面（`A2`）
 * @param behindPoint 判定用的站立点（门后 `0.5 m`，米）
 * @param clearanceM 该点上方量到的净空（米）；`null` = 没有几何来源
 * @param reason 一句话说明依据（日志必须能追到为什么判可达 / 不可达）
 */
data class A2Reachability(
    val reachable: Boolean,
    val behindPoint: HorizontalPoint,
    val clearanceM: Double?,
    val reason: String,
)

/**
 * 门框足迹的**轴对齐半尺寸**（米，水平投影）。
 *
 * 门是立式矩形框，地面上的足迹 = `外宽 × 厚度`（`1.700 × 0.300 m`）的矩形；
 * 偏航改变它在 Stage X / Z 上的投影，所以要按朝向算两个半尺寸，而不是用一个半径近似
 * （用半径会把门往里挤，且夹取判据与"四个底角在不在板内"对不上，BUG-0241）。
 *
 * @param halfAlongXM 沿 Stage X 的半尺寸（米）
 * @param halfAlongZM 沿 Stage Z 的半尺寸（米）
 */
data class DoorFootprint(
    val halfAlongXM: Double,
    val halfAlongZM: Double,
)

/**
 * 成对矩形传送门的**纯几何**（不 import 平台 SDK，JVM 可测）。
 *
 * ## 它负责什么、不负责什么
 *
 * 负责：由"出舱点 + 船头朝向"算舱外门位姿、由"玩家脚下 + 玩家朝向"算舱内门位姿、
 * 判断观察者在门的哪一侧（带消抖）、判断 `A2` 侧能不能绕过去、净开口与门槛的换算。
 *
 * 不负责：建实体、挂 `PortalComponent`、换材质、遮罩透明度（都在 `portal/adapter/`）。
 *
 * ## 数值从哪来
 *
 * 全部来自资产实测（`app/src/main/assets/portal/SOURCE.md`、方案 §4.1）：
 * 外廓 `1.700 × 2.200 × 0.300 m`、净开口 `1.190 × 1.911 m`、门槛 `0.124 m`。
 * **改资产必须同步改这里**，否则窗面会与门框错位（窗面是按净开口单独建的网格）。
 */
object PairedPortalModel {

    /** 门框外廓宽度（米，资产实测）：净开口 `1.190` + 两侧梁各 `0.255`。 */
    const val FRAME_OUTER_WIDTH_M: Double = 1.700

    /** 门框外廓高度（米，资产实测）：门槛 `0.124` + 净开口 `1.911` + 上梁 `0.165`。 */
    const val FRAME_OUTER_HEIGHT_M: Double = 2.200

    /** 门框厚度（米，资产实测）：立式门 `0.3 m` 厚，绕过去只要走 `0.3 m`。 */
    const val FRAME_DEPTH_M: Double = 0.300

    /**
     * 门框足迹（水平投影）在**给定朝向下**的轴对齐半尺寸（米）。
     *
     * 门框 `1.700 × 0.300 m` 的宽度轴与正面垂直：`width = (−facing.z, facing.x)`。
     * 于是沿 Stage X 的半尺寸 = `半宽·|width.x| + 半深·|facing.x|`，沿 Z 同理。
     * 用途：摆放时判断"门框四个底角是否都在这块地板内"（`PortalPlacement.defaultSpot`）。
     *
     * @param facing 门正面朝向（水平，**必须单位化**；只取绝对值，方向正反不影响结果）
     */
    fun footprintHalfExtents(facing: HorizontalPoint): DoorFootprint {
        val halfWidth = FRAME_OUTER_WIDTH_M / 2.0
        val halfDepth = FRAME_DEPTH_M / 2.0
        // 宽度轴 = 正面法线在水平面内转 90°：(−fz, fx)
        val widthX = abs(facing.zM)
        val widthZ = abs(facing.xM)
        return DoorFootprint(
            halfAlongXM = halfWidth * widthX + halfDepth * abs(facing.xM),
            halfAlongZM = halfWidth * widthZ + halfDepth * abs(facing.zM),
        )
    }

    /** 净开口宽度（米，中高处沿厚度轴无遮挡的净宽）。 */
    const val OPENING_WIDTH_M: Double = 1.190

    /** 净开口高度（米，从门槛顶面到上梁底面）。 */
    const val OPENING_HEIGHT_M: Double = 1.911

    /**
     * 门槛高度（米，资产实测）：净开口底边离地 `0.124 m`，跨进去要抬脚。
     *
     * 门框原点在**底面**，所以这个数同时是"窗面局部 Y"的起点。
     */
    const val THRESHOLD_HEIGHT_M: Double = 0.124

    /** 侧梁宽度（米）：只为让"净开口 + 两梁 = 外廓"这条恒等式在代码里可验。 */
    const val POST_WIDTH_M: Double = 0.255

    /** 上梁高度（米）。 */
    const val HEAD_HEIGHT_M: Double = 0.165

    /**
     * 资产导入缩放（无单位）：资产已是真实米制，`× 1.0`。
     *
     * **不要**乘 `ShipLandingGear.DISPLAY_SCALE`：那个缩放只作用于飞船整机，
     * 门是真实尺度的门；门之所以能站在机腹下，是因为 `P3` 证明放大后的机腹净空 `3.34 m`
     * 也远大于门高 `2.2 m`。
     */
    const val IMPORT_SCALE: Double = 1.0

    /** 舱内门离玩家的默认水平距离（米）：沿用现有圆盘口径（`egress.md` §3.2）。 */
    const val CABIN_DOOR_DISTANCE_M: Double = 1.2

    /**
     * 舱外门离出舱点的默认水平距离（米）。
     *
     * ## 为什么是 2.00（2026-12-01 用户定案，原 1.20）
     *
     * 1.20 m 正好落在平台全景安全球（约 1.5 m）的**边缘内侧**：往前走一步半就会同时
     * 逼近"跨过门平面"和"撞上护界"，两个突变挤在同一小段距离里（BUG-0215 的成因区）。
     * 推到 2.00 m 让"先跨门、再谈护界"两件事分开。
     *
     * ## 净空复核（`measure_hatch_clearance.py`，2026-12-01 实测）
     *
     * 足迹矩形（1.700 × 0.300 + 四边 0.15）内船体最低 Y − 三腿最低 Y：
     * `1.20 m → 2.6754`、`1.60 → 2.6754`、**`2.00 → 2.7777`**、`2.40 → 2.8288`，
     * 全部 ≥ 门高 2.200 + 0.05 施工余量 = `2.25 m`。**推远反而更宽松**（机腹上凹）。
     *
     * 改这个数必须重跑那份脚本并更新 `hatch_clearance.json`，否则净空会悄悄过期。
     */
    const val EXTERIOR_DOOR_DISTANCE_M: Double = 2.0

    /**
     * 分侧判定的**消抖**（米）：眼越过门平面 `0.02 m` 才换侧。
     *
     * 与舷窗 `FACE_SIDE_HYSTERESIS_M` 同一口径：不消抖时眼停在平面上，
     * 毫米级抖动会让 `A2-1` 的分侧呈现每帧来回切（画面闪）。
     */
    const val FACE_SIDE_HYSTERESIS_M: Double = 0.02

    /** 遮罩板比净开口外扩的量（米）：防边缘漏一像素的透传色。 */
    const val MASK_OVERHANG_M: Double = 0.04

    /** 遮罩板相对窗面的前移量（米，朝 `B2` 侧）：不与窗面共面，避免 z-fighting。 */
    const val MASK_OFFSET_FROM_PANE_M: Double = 0.02

    /**
     * `A2` 侧站立点探针距离（米）：判"门后有没有站人的地方"。
     *
     * 取门厚一半 + 一个人肩厚的一半（`0.15 + 0.35`）：再近就是贴着门框量，
     * 量出来的净空不代表真人能站。
     */
    const val A2_PROBE_DISTANCE_M: Double = 0.5

    /** 判"站得下"的人高（米）：`1.7 m` 的人 + 抬手空间，与 `MIN_BELLY_CLEARANCE_M` 同量级。 */
    const val A2_REQUIRED_CLEARANCE_M: Double = 1.75

    /** 净开口中心离门框底面的高度（米）＝ `0.124 + 1.911 / 2 = 1.0795`。 */
    const val OPENING_CENTER_ABOVE_FLOOR_M: Double = THRESHOLD_HEIGHT_M + OPENING_HEIGHT_M / 2.0

    /** 窗面（洞）宽度（米）：与净开口同形，不做内缩。 */
    val PANE_WIDTH_M: Float = OPENING_WIDTH_M.toFloat()

    /** 窗面（洞）高度（米）。 */
    val PANE_HEIGHT_M: Float = OPENING_HEIGHT_M.toFloat()

    /** 窗面中心离门框底面的高度（米）：实体局部 Y 直接写它。 */
    val PANE_CENTER_ABOVE_FLOOR_M: Float = OPENING_CENTER_ABOVE_FLOOR_M.toFloat()

    /** 遮罩板宽度（米）＝ 净开口 + 两侧各 `4 cm`。 */
    val MASK_WIDTH_M: Float = (OPENING_WIDTH_M + 2.0 * MASK_OVERHANG_M).toFloat()

    /** 遮罩板高度（米）＝ 净开口 + 上下各 `4 cm`。 */
    val MASK_HEIGHT_M: Float = (OPENING_HEIGHT_M + 2.0 * MASK_OVERHANG_M).toFloat()

    /**
     * 正面朝向 `toward` 的偏航（弧度）。
     *
     * `θ = atan2(−fx, −fz)`，其中 `f` 是"门 → 观察者"的水平单位向量，
     * 使局部 `−Z` 正好指向观察者。两点重合（退化）时返回 `0`（朝 Stage `−Z`），
     * 调用方不需要再判一次 —— 舱内门建在玩家正前方，退化只可能来自"头姿没到"。
     *
     * @param from 门的水平位置（米）
     * @param toward 要朝向的目标水平位置（米，通常是玩家脚下 / 出舱点）
     */
    fun frontFacingYaw(from: HorizontalPoint, toward: HorizontalPoint): Float {
        val direction = (toward - from).normalizedOrNull() ?: return 0f
        // 用 `0.0 - x` 而不是 `-x`：`-0.0` 会让 `atan2(-0.0, -1.0)` 返回 `-π`，
        // 于是"正面朝 +Z"的舱内门日志写成 `-180°`。两种写法旋转等价，但日志与断言要对齐。
        return atan2(0.0 - direction.xM, 0.0 - direction.zM).toFloat()
    }

    /**
     * 舱内门位姿：玩家正前方 `distanceM` 的**地板上**，正面（`A1`）朝玩家。
     *
     * 推导：门位置 = 玩家脚下 + 玩家前向 × 距离；正面要朝玩家 ⇒ `forward = −玩家前向`
     * ⇒ 偏航 = `玩家偏航 + 180°`（方案 §4.2 的显式公式）。
     *
     * @param playerFloor 玩家脚下（米，水平投影）
     * @param playerForward 玩家朝向的水平分量（无需单位化；退化时用 Stage `−Z`）
     * @param floorYM 玩家脚下这块地板的高度（米）
     * @param distanceM 门框中心离玩家的水平距离（米）
     */
    fun cabinDoorPose(
        playerFloor: HorizontalPoint,
        playerForward: HorizontalPoint,
        floorYM: Double,
        distanceM: Double = CABIN_DOOR_DISTANCE_M,
    ): DoorPose {
        val forward = playerForward.normalizedOrNull() ?: DEFAULT_FORWARD
        val center = playerFloor + forward * distanceM
        // 正面朝玩家 = 朝 −forward 方向
        val yaw = frontFacingYaw(from = center, toward = playerFloor)
        return DoorPose(centerM = center, floorYM = floorYM, yawRadians = yaw)
    }

    /**
     * 舱外门位姿：出舱点沿**船头水平方向**前方 `distanceM`，正面（`B2`）朝出舱点。
     *
     * 船头由锚点模型姿态（`shipYawRadians`）决定，**不是** Stage 坐标轴（glossary §15）：
     * 飞船本地 `−Z` 是机头，所以船头方向 = `(−sin yaw, 0, −cos yaw)`。
     *
     * `floorYM` 直接取地形接触面高度：模型原点在底面 ⇒ 门槛自己落地，
     * **不要**再减 `0.124`（那会把门埋进地里）。
     *
     * @param egressPoint 出舱落点（米，水平；光柱落点）
     * @param shipYawRadians 飞船偏航（弧度，绕 +Y；`0` = 机头朝 Stage `−Z`）
     * @param contactHeightM 出舱落点处的地形接触面高度（米）
     * @param distanceM 门框中心离出舱点的水平距离（米）
     */
    fun exteriorDoorPose(
        egressPoint: HorizontalPoint,
        shipYawRadians: Float,
        contactHeightM: Double,
        distanceM: Double = EXTERIOR_DOOR_DISTANCE_M,
    ): DoorPose {
        val nose = noseDirection(shipYawRadians)
        val center = egressPoint + nose * distanceM
        val yaw = frontFacingYaw(from = center, toward = egressPoint)
        return DoorPose(centerM = center, floorYM = contactHeightM, yawRadians = yaw)
    }

    /**
     * 船头水平方向（单位向量，米）：本地 `−Z` 经偏航后的世界方向。
     *
     * 与 `EgressPlacement.tailDirection`（本地 `+Z`）互为反向；两处不要各写一份公式文字。
     *
     * @param shipYawRadians 飞船偏航（弧度）
     */
    fun noseDirection(shipYawRadians: Float): HorizontalPoint {
        val yaw = shipYawRadians.toDouble()
        return HorizontalPoint(xM = -sin(yaw), zM = -cos(yaw))
    }

    /**
     * 观察者相对门平面的**带符号距离**（米）：正 = 正面（`A1` / `B2`）侧，负 = 背面。
     *
     * 用水平投影算：门是立式的，人站着走，垂直分量不改变"在门的哪一边"。
     *
     * @param door 门位姿
     * @param pointXZ 眼睛的水平位置（米）
     */
    fun signedFrontOffsetM(door: DoorPose, pointXZ: HorizontalPoint): Double {
        val eye = pointXZ - door.centerM
        val front = door.frontDirection
        return eye.xM * front.xM + eye.zM * front.zM
    }

    /**
     * 判断观察者在门的哪一侧，**带消抖**。
     *
     * 规则：`|offset| ≤ hysteresis` 时保持上一次判定（`previous`），否则按符号。
     * `previous = null`（首次）时按符号给出 —— 首帧不许沿用不存在的状态。
     *
     * @param door 门位姿
     * @param pointXZ 眼睛的水平位置（米）
     * @param previous 上一次判定（`null` = 还没有）
     * @param hysteresisM 消抖半径（米，默认 [FACE_SIDE_HYSTERESIS_M]）
     */
    fun faceSideOf(
        door: DoorPose,
        pointXZ: HorizontalPoint,
        previous: DoorFaceSide?,
        hysteresisM: Double = FACE_SIDE_HYSTERESIS_M,
    ): DoorFaceSide {
        val offset = signedFrontOffsetM(door, pointXZ)
        if (abs(offset) <= hysteresisM && previous != null) return previous
        return if (offset >= 0.0) DoorFaceSide.FRONT else DoorFaceSide.BACK
    }

    /**
     * `A2` 侧（门背面）能不能绕过去站人。
     *
     * ## 为什么不能只量"离船体多远"
     *
     * 舱外门**就在机腹下方**（`P3` 已证：门框投影矩形内净空 `2.6754 m ≥ 2.2 m`）。
     * 用 `EgressPlacement.hullBoxDistance` 判会读到 `0`（人在船体投影内），把"站得下"误判成
     * "站不下" —— 这与 BUG-0186 把全船最低点当成舱口净空是同一个错误形态。
     * 所以这里的判据是**竖直净空**（人头顶到机腹有多少），几何由调用方注入。
     *
     * @param door 门位姿
     * @param clearanceAboveM 门后探针点上方的机腹净空（米）；`null` = 没有几何来源
     * @param requiredClearanceM 判"站得下"的净空下限（米）
     */
    fun a2Reachability(
        door: DoorPose,
        clearanceAboveM: Double?,
        requiredClearanceM: Double = A2_REQUIRED_CLEARANCE_M,
    ): A2Reachability {
        val behind = door.centerM + door.backDirection * A2_PROBE_DISTANCE_M
        // 拿不到几何：按"可达"处理并写明来源，画面不会因为一个探测失败而少一扇门
        if (clearanceAboveM == null) {
            return A2Reachability(
                reachable = true,
                behindPoint = behind,
                clearanceM = null,
                reason = "净空未量到（无几何来源），按可达处理",
            )
        }
        val reachable = clearanceAboveM >= requiredClearanceM
        val reason =
            if (reachable) {
                String.format(Locale.US, "净空 %.4fm ≥ %.2fm", clearanceAboveM, requiredClearanceM)
            } else {
                String.format(Locale.US, "净空 %.4fm < %.2fm，绕不过去", clearanceAboveM, requiredClearanceM)
            }
        return A2Reachability(
            reachable = reachable,
            behindPoint = behind,
            clearanceM = clearanceAboveM,
            reason = reason,
        )
    }

    /**
     * 门侧梁外沿到最近遮挡的水平余量（米）：绕过去时身体要过得去。
     *
     * @param lateralFreeM 门侧梁外沿到最近遮挡（墙 / 船体立柱）的水平距离（米）
     * @param shoulderHalfWidthM 肩半宽（米，默认 `0.35`：`0.7 m` 肩宽的一半）
     */
    fun walkAroundLateralGapM(
        lateralFreeM: Double,
        shoulderHalfWidthM: Double = 0.35,
    ): Double = max(lateralFreeM, 0.0) - 2.0 * shoulderHalfWidthM

    /**
     * 一行日志：门位姿 + 分侧判据都要能落进 `adb logcat -s SpaceTraveler`。
     *
     * 形如 `门 中心=(0.00,1.20) 地面Y=3.450 偏航=180.0° 正面=(0.00,1.00)`。
     *
     * @param name 门的名字（`舱内门` / `舱外门`）
     * @param door 门位姿
     */
    fun describe(name: String, door: DoorPose): String =
        String.format(
            Locale.US,
            "%s 中心=%s 地面Y=%.3f 偏航=%.1f° 正面=%s",
            name,
            door.centerM.describe(),
            door.floorYM,
            Math.toDegrees(door.yawRadians.toDouble()),
            door.frontDirection.describe(),
        )

    /** 玩家朝向退化时的兜底前向（Stage `−Z`，与 `PortalPlacement.DEFAULT_FORWARD` 同向）。 */
    val DEFAULT_FORWARD: HorizontalPoint = HorizontalPoint(xM = 0.0, zM = -1.0)
}
