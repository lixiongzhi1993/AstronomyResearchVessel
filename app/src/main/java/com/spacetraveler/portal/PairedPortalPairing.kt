package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import java.util.Locale
import kotlin.math.abs

/**
 * 一扇门与"穿过去之后你站在哪"之间的**可断言关系**（R1 配对不变式的一半）。
 *
 * ## 为什么要它，而不是把两扇门塞进一个对象
 *
 * 两扇门**不可能**落在同一个坐标系里：
 * - 舱内门由"玩家脚下 + 玩家朝向"给出（房间 Stage 坐标）；
 * - 舱外门由"出舱点 + 船头朝向 + 地形接触面"给出（出舱后的地表 Stage 坐标，
 *   中间还隔着一次世界平移）。
 *
 * 房间与飞船出舱口之间**没有标定过的几何映射**，所以任何"用一个 `data class` 同时持有
 * 两个位姿"的写法都会被迫假装它们在同一个坐标里 —— 读数一旦对上就再也看不出是巧合还是构造。
 *
 * R1 真正可执行的含义是**关系**：每扇门都精确地立在"它的落点"正前方 `d` 米、
 * 正面朝落点。两半各自在自己的坐标系里成立，合起来就保证"穿过这扇，正对着那扇"。
 * 见 [`plans/2026-12-01-paired-portal-completion-plan.md`](../../../../docs/plans/2026-12-01-paired-portal-completion-plan.md) §7。
 *
 * ## 坐标系
 *
 * [door] / [anchorM] 都是**同一侧**的 Stage 水平坐标（米）；本类不跨 Stage 计算。
 *
 * @param name 日志里的门名（`舱内门` / `舱外门`）
 * @param door 门的位姿（米 / 弧度）
 * @param anchorM 穿过去之后站的那个点（舱内 = 玩家脚下；舱外 = 出舱点）
 * @param expectedDistanceM 门框中心到落点的**应有**水平距离（米）
 * @param signedOffsetM 实测有符号距离（沿门正面法线，米）：正 = 落点在正面侧
 * @param lateralOffsetM 实测横向偏差（沿门平面方向，米；理想为 0）
 * @param anchorSide 落点落在门的哪一侧（应恒为 `FRONT`）
 */
data class DoorAnchorPairing(
    val name: String,
    val door: DoorPose,
    val anchorM: HorizontalPoint,
    val expectedDistanceM: Double,
    val signedOffsetM: Double,
    val lateralOffsetM: Double,
    val anchorSide: DoorFaceSide,
) {
    /** 距离是否等于应有值（米，容差见 [PairedPortalPairing.DISTANCE_TOLERANCE_M]）。 */
    val distanceOk: Boolean
        get() = abs(signedOffsetM - expectedDistanceM) <= PairedPortalPairing.DISTANCE_TOLERANCE_M

    /** 横向是否没有偏（米）。 */
    val centered: Boolean
        get() = abs(lateralOffsetM) <= PairedPortalPairing.LATERAL_TOLERANCE_M

    /** 落点是否在门的正面侧（`A1` / `B2` 那一侧）。 */
    val facingOk: Boolean get() = anchorSide == DoorFaceSide.FRONT

    /** 三条一起成立才算配对成立。 */
    val ok: Boolean get() = distanceOk && centered && facingOk

    /**
     * 一行日志：把"为什么成立 / 不成立"写全，`door status` 直接打印它。
     *
     * 形如 `舱内门 落点=(0.00,0.00) 有符号=+1.200/应+1.200m 横向=+0.000m 侧=FRONT 配对=成立`。
     */
    fun describe(): String =
        String.format(
            Locale.US,
            "%s 落点=%s 有符号=%+.3f/应%.3fm 横向=%+.3fm 侧=%s 配对=%s",
            name,
            anchorM.describe(),
            signedOffsetM,
            expectedDistanceM,
            lateralOffsetM,
            anchorSide,
            if (ok) "成立" else "不成立",
        )
}

/**
 * R1 配对的**纯判据**（不 import 平台 SDK，JVM 可测）。
 *
 * 只做一件事：把"门 + 落点"量成 [DoorAnchorPairing]，并给出成立与否。
 * 建实体、摆位、算偏航仍然在 [`PairedPortalModel`] 里 —— 这里不重复那些公式，
 * 免得"派生"与"判据"变成两份会漂的实现。
 */
object PairedPortalPairing {

    /**
     * 距离容差（米）：`1e-5 m`（10 µm）。
     *
     * 依据：偏航是 `Float`，在 `6.28 rad` 处的 ulp ≈ `4.8e-7 rad`，乘最大门距 `2.0 m`
     * 得到约 `1e-6 m` 的表示误差；留 10 倍余量取 `1e-5`。它**远小于**任何有意义的设计偏差
     * （厘米级），所以能拦住"距离改了 1 cm""门转反了"这类真实错误。
     */
    const val DISTANCE_TOLERANCE_M: Double = 1e-5

    /** 横向容差（米）：同上（同一个 `Float` 偏航误差来源）。 */
    const val LATERAL_TOLERANCE_M: Double = 1e-5

    /**
     * 舱内门那一半：门在玩家正前方 [expectedDistanceM]，正面朝玩家、横向不偏。
     *
     * **`expectedDistanceM` 必须由调用方传**，不能用 `CABIN_DOOR_DISTANCE_M` 当默认值：
     * 舱内门的落点会被地板边界夹取（`PortalPlacement.defaultSpot`），靠墙时实际距离
     * 就是小于 `1.2 m` 的。用常量当期望值会把"正常夹取"误报成"配对不成立"。
     * 这里锁的是"门的实际距离 = 这次摆放意图的距离"，不是"距离必须 1.2"。
     *
     * @param door 舱内门位姿（房间 Stage 坐标）
     * @param playerFloorM 玩家脚下（米，水平投影）
     * @param expectedDistanceM 本次摆放的**实际**水平距离（米，来自 `PortalPlacement` 的落点）
     */
    fun cabin(
        door: DoorPose,
        playerFloorM: HorizontalPoint,
        expectedDistanceM: Double,
    ): DoorAnchorPairing = measure("舱内门", door, playerFloorM, expectedDistanceM)

    /**
     * 舱外门那一半：门在出舱点前方 [expectedDistanceM]，正面朝出舱点。
     *
     * @param door 舱外门位姿（地表 Stage 坐标）
     * @param egressPointM 出舱点（米，水平；世界平移后 Stage 坐标）
     * @param expectedDistanceM 应有距离（米，默认 [`PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M`]）
     */
    fun exterior(
        door: DoorPose,
        egressPointM: HorizontalPoint,
        expectedDistanceM: Double = PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M,
    ): DoorAnchorPairing = measure("舱外门", door, egressPointM, expectedDistanceM)

    /**
     * 量一次：沿正面法线的有符号距离 + 沿门平面的横向偏差 + 落点在哪一侧。
     *
     * @param name 门名（只用于日志）
     * @param door 门位姿
     * @param anchorM 落点（同一坐标系）
     * @param expectedDistanceM 应有距离（米）
     */
    private fun measure(
        name: String,
        door: DoorPose,
        anchorM: HorizontalPoint,
        expectedDistanceM: Double,
    ): DoorAnchorPairing {
        val offset = anchorM - door.centerM
        val front = door.frontDirection
        // 沿门平面的单位向量（水平面内的法线转 90°）；取哪一个方向都行，这里只关心绝对值
        val alongPlane = HorizontalPoint(xM = 0.0 - front.zM, zM = front.xM)
        return DoorAnchorPairing(
            name = name,
            door = door,
            anchorM = anchorM,
            expectedDistanceM = expectedDistanceM,
            signedOffsetM = offset.xM * front.xM + offset.zM * front.zM,
            lateralOffsetM = offset.xM * alongPlane.xM + offset.zM * alongPlane.zM,
            // 落点恰在门平面上（退化）时 `faceSideOf` 按 offset ≥ 0 判 FRONT；
            // 这里不用消抖：配对判据看的是构造值，不吃上一帧状态。
            anchorSide =
                PairedPortalModel.faceSideOf(
                    door = door,
                    pointXZ = anchorM,
                    previous = null,
                    hysteresisM = 0.0,
                ),
        )
    }
}
