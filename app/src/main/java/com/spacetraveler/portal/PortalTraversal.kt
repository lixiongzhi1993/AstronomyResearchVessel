package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import java.util.Locale
import kotlin.math.abs

/**
 * 眼睛相对**一扇门**的一帧采样（米）。
 *
 * 三个量各自回答一个问题：
 * - [frontOffsetM]：在门的**哪一侧**（带符号）。门是立式的，水平投影就够，垂直分量不参与换侧。
 * - [lateralM]：偏离门框中心多少（带符号，无方向含义）。判断"是从门洞里过去的，还是从门框旁边绕过去的"。
 * - [heightAboveFloorM]：眼睛比门底面高多少。用来判"跨平面那一下是不是落在净开口的高度范围里"。
 *
 * 为什么不存成 `Vec3`：舱内 / 舱外的眼位来源不同（舱内是头姿、舱外是头姿 + 世界平移），
 * 统一成"相对门的三个标量"之后，判定逻辑与坐标系解耦，JVM 直接可测。
 *
 * @param frontOffsetM 带符号距离（米）：正 = 正面侧（`A1` / `B2`），负 = 背面侧
 * @param lateralM 面内横向偏移（米，带符号；绝对值超过净开口半宽即"不在门洞里"）
 * @param heightAboveFloorM 眼睛离门底面的高度（米）
 */
data class DoorFrameSample(
    val frontOffsetM: Double,
    val lateralM: Double,
    val heightAboveFloorM: Double,
)

/**
 * 一次"跨过门平面"的性质。
 *
 * 区分 [THROUGH] 与 [AROUND] 是 R4 的硬要求：从门**旁边**绕到背面看是合法的观察
 * （`A2` 侧透明），不能触发传送；只有从**净开口**里穿过去才传送（R3 / R5）。
 */
enum class DoorTraversal {
    /** 这一帧没有跨越门平面（或在消抖带里来回）。 */
    NONE,

    /** 从净开口里穿过：`A1 → B2` 或 `B2 → A1`，应当传送。 */
    THROUGH,

    /** 从门框旁边绕过：只换观察侧，**不传送**。 */
    AROUND,
}

/**
 * "有没有穿过这扇门"的**纯判定**（不 import 平台 SDK，JVM 直接钉住）。
 *
 * ## 为什么不用物理碰撞
 *
 * 平台没有相机控制权（`docs/plans/2026-11-30-paired-portal-verification.md` §0.4）：
 * 舱内玩家在真实房间里走，舱外玩家的"前进"是世界平移（人不动）。
 * 两条路径都没有可靠的碰撞体，所以判定只认一件事：**虚拟眼位是否跨过了门平面**，
 * 且跨越点是否落在净开口矩形内。
 *
 * ## 为什么要插值
 *
 * 一帧可以跨很远（`SETTLE` 的一次性平移上限 8 m）。用"跨完之后的那一刻"判是否在门洞里，
 * 会把"从门洞里跑过去"误判成"绕过门框"（跑到门洞外了）。所以取
 * `t = prev / (prev − cur)` 那个瞬间的横向 / 高度位置来判断 —— 那才是人穿过门平面的位置。
 *
 * @see PairedPortalModel.OPENING_WIDTH_M
 */
object PortalTraversal {

    /**
     * 跨越门平面的一瞬间，允许的横向余量（米）。
     *
     * `0.0`：严格按净开口 `1.190 m` 判。侧梁宽 `0.255 m`，一点余量都不留给"擦着门框过去"，
     * 因为擦着门框过去本来就会撞上侧梁（真实世界里人过不去），传送没有道理。
     */
    const val APERTURE_LATERAL_MARGIN_M: Double = 0.0

    /**
     * 跨越门平面的一瞬间，允许的高度余量（米）。
     *
     * `0.0`：严格按 `[门槛 0.124, 门槛 + 净开口 1.911]` 判。低头弯腰钻过去（眼高 ~1.0 m）
     * 仍然在范围内；但"从门框上方飞过去"（眼高 > 2.035 m）不传送 —— 那是穿墙。
     */
    const val APERTURE_HEIGHT_MARGIN_M: Double = 0.0

    /**
     * 眼位对门的采样。
     *
     * 横向轴取 `frontDirection` 逆时针转 90°：`(−f.z, f.x)`。只有绝对值有意义
     * （门没有"左半边""右半边"之分），但保留符号便于日志定位。
     *
     * @param door 门位姿（米，Stage 坐标）
     * @param eyeXZ 眼睛的水平位置（米，Stage 坐标）
     * @param eyeYM 眼睛的高度（米，Stage 的 Y）
     */
    fun sampleOf(door: DoorPose, eyeXZ: HorizontalPoint, eyeYM: Double): DoorFrameSample {
        val relative = eyeXZ - door.centerM
        val front = door.frontDirection
        val lateralAxis = HorizontalPoint(xM = 0.0 - front.zM, zM = front.xM)
        return DoorFrameSample(
            frontOffsetM = relative.xM * front.xM + relative.zM * front.zM,
            lateralM = relative.xM * lateralAxis.xM + relative.zM * lateralAxis.zM,
            heightAboveFloorM = eyeYM - door.floorYM,
        )
    }

    /**
     * 两次采样之间有没有跨过门平面，以及是不是从净开口里过的。
     *
     * 判据顺序：
     * 1. 任一采样非有限 ⇒ [DoorTraversal.NONE]（拿不到头姿时不动，见 §4 的"不猜"纪律）；
     * 2. 上一帧落在消抖带内（`|from| ≤ hysteresisM`）⇒ [DoorTraversal.NONE]；
     * 3. 两侧符号相同（含恰好为 0）⇒ [DoorTraversal.NONE]；
     * 4. 插值出跨越瞬间的横向 / 高度，落在净开口内 ⇒ [DoorTraversal.THROUGH]，否则 [DoorTraversal.AROUND]。
     *
     * ## 为什么必须有第 2 条（2026-12-01 模拟器实测踩到）
     *
     * 眼位停**在**门平面上时，头部毫米级抖动就会来回变号。实测日志：
     * `偏移 −0.016→+0.000`、`+0.067→−0.000` 连续两次 `THROUGH`，
     * 玩家只是抬了个头就被传送回舱 —— 判定把"抖动"当成了"穿过"。
     * 所以要求**上一帧明确在某一侧**（超出消抖带）才允许判跨越；
     * 消抖半径与观察侧判定共用 [PairedPortalModel.FACE_SIDE_HYSTERESIS_M]，
     * 两处口径不一致会出现"已经换侧但不传送"或反之。
     *
     * 代价：**首帧**就停在消抖带里（±2 cm）时不判跨越。
     * 这比"站着不动被传送"好得多：前者是站在门框正中那 4 cm 的极端站位，后者是日常抖动。
     *
     * ## 2026-12-02 修正：`previous` 必须是"锚点"，不是紧邻上一帧（BUG-0240）
     *
     * 上面那条代价原本按"恰好停在带里"估的，实际不是"恰好"：以 1.2 m/s、60 fps 走路
     * 每帧前进 2 cm，`±2 cm` 的带必然被某一帧命中 ⇒ 只要调用方把**紧邻上一帧**传进来，
     * 绝大多数正常走路都会漏掉一次传送。修法在调用方：`PortalDoorTick` 只把**出了带**的
     * 采样当锚点（`DoorTickResult.anchor`），带内几帧沿用更早的锚点，
     * 于是"正面锚点 → 背面采样"这一步稳定成立，而停在带里抖动永远出不了带、也就永远不传送。
     *
     * ## 为什么 `to` 可以落在带内
     *
     * 人是连续走的，跨越那一帧的落点常常就在平面附近（`−0.000`）。只在 `from` 侧要求出带，
     * 否则慢速走过去（每帧 0.5 cm）会永远判不出来。
     *
     * @param previous 上一次**锚点**采样（[PortalDoorTick] 保证它已离开消抖带）
     * @param current 本帧采样
     * @param apertureHalfWidthM 净开口半宽（米），默认按资产实测值
     * @param thresholdHeightM 门槛高度（米），默认按资产实测值
     * @param openingHeightM 净开口高度（米），默认按资产实测值
     * @param hysteresisM 判跨越所需的"先前离平面距离"下限（米）
     */
    fun between(
        previous: DoorFrameSample,
        current: DoorFrameSample,
        apertureHalfWidthM: Double = PairedPortalModel.OPENING_WIDTH_M / 2.0,
        thresholdHeightM: Double = PairedPortalModel.THRESHOLD_HEIGHT_M,
        openingHeightM: Double = PairedPortalModel.OPENING_HEIGHT_M,
        hysteresisM: Double = PairedPortalModel.FACE_SIDE_HYSTERESIS_M,
    ): DoorTraversal {
        if (!previous.isFinite() || !current.isFinite()) return DoorTraversal.NONE
        val from = previous.frontOffsetM
        val to = current.frontOffsetM
        // 上一帧就在平面上 / 贴着平面：抖动不算跨越
        if (abs(from) <= hysteresisM) return DoorTraversal.NONE
        // 同侧（含恰好压平面）⇒ 没有跨越
        if (from > 0.0 && to > 0.0) return DoorTraversal.NONE
        if (from < 0.0 && to < 0.0) return DoorTraversal.NONE
        if (to == 0.0) return DoorTraversal.NONE

        // from 与 to 异号：跨越点 = prev + t · (cur − prev)，t 由正面偏移的零点给出
        val span = from - to
        val t = if (abs(span) < DEGENERATE_SPAN_M) 0.0 else from / span
        val lateralAtCrossing = previous.lateralM + t * (current.lateralM - previous.lateralM)
        val heightAtCrossing =
            previous.heightAboveFloorM + t * (current.heightAboveFloorM - previous.heightAboveFloorM)

        val lateralLimit = apertureHalfWidthM + APERTURE_LATERAL_MARGIN_M
        val heightLow = thresholdHeightM - APERTURE_HEIGHT_MARGIN_M
        val heightHigh = thresholdHeightM + openingHeightM + APERTURE_HEIGHT_MARGIN_M
        val insideLateral = abs(lateralAtCrossing) <= lateralLimit
        val insideHeight = heightAtCrossing >= heightLow && heightAtCrossing <= heightHigh
        return if (insideLateral && insideHeight) DoorTraversal.THROUGH else DoorTraversal.AROUND
    }

    /**
     * 一行日志：把"为什么判成穿过 / 绕过"写全（验收要 grep 这一串）。
     *
     * 形如 `穿门 THROUGH 横向=0.031m/限0.595m 高度=1.602m/限0.124..2.035m 偏移 +0.842→−0.158m`。
     *
     * @param result 本帧判定
     * @param previous 上一帧采样
     * @param current 本帧采样
     * @param apertureHalfWidthM 净开口半宽（米）
     */
    fun describe(
        result: DoorTraversal,
        previous: DoorFrameSample,
        current: DoorFrameSample,
        apertureHalfWidthM: Double = PairedPortalModel.OPENING_WIDTH_M / 2.0,
    ): String {
        val from = previous.frontOffsetM
        val to = current.frontOffsetM
        val span = from - to
        val t = if (abs(span) < DEGENERATE_SPAN_M) 0.0 else from / span
        val lateral = previous.lateralM + t * (current.lateralM - previous.lateralM)
        val height =
            previous.heightAboveFloorM + t * (current.heightAboveFloorM - previous.heightAboveFloorM)
        return String.format(
            Locale.ROOT,
            "穿门 %s 横向=%.3fm/限%.3fm 高度=%.3fm/限%.3f..%.3fm 偏移 %+.3f→%+.3fm",
            result.name,
            lateral,
            apertureHalfWidthM,
            height,
            PairedPortalModel.THRESHOLD_HEIGHT_M,
            PairedPortalModel.THRESHOLD_HEIGHT_M + PairedPortalModel.OPENING_HEIGHT_M,
            from,
            to,
        )
    }

    /**
     * 三个采样量是否都是有限值。
     *
     * 头姿可能给出 `NaN`（平台在追踪丢失时会这样，见 `HmdPoseSource` 的降级口径）；
     * 拿 `NaN` 参与比较全是 `false`，不先筛掉会静默判成 `NONE` 而且日志里看不出原因。
     */
    private fun DoorFrameSample.isFinite(): Boolean =
        frontOffsetM.isFinite() && lateralM.isFinite() && heightAboveFloorM.isFinite()

    /** 前后两帧正面偏移之差的下限（米）：小于它就是"没动"，插值权重无意义。 */
    private const val DEGENERATE_SPAN_M: Double = 1e-9
}
