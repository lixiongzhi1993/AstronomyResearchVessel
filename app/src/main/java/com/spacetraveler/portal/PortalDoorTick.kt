package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import kotlin.math.abs

/**
 * 一帧"门怎么判"的结论：采样 + 穿行 + 观察侧，三件事一起给出。
 *
 * 分开存三份会让两扇门（舱内 / 舱外）各写一遍同样的三行，然后其中一扇先漂。
 *
 * @param sample 本帧相对门的采样（[PortalTraversal.sampleOf] 的结果）
 * @param traversal 本帧有没有跨过门平面（[DoorTraversal.NONE] = 没跨）
 * @param side 本帧的观察侧（带消抖，[PairedPortalModel.faceSideOf] 的结果）
 * @param towardBack `true` = 跨平面的方向是**正面 → 背面**（`A1 → B2` / `B2 → A2`）
 * @param anchor 下一帧判跨越用的**锚点**，见下方说明；调用方必须存它而不是 [sample]
 */
data class DoorTickResult(
    val sample: DoorFrameSample,
    val traversal: DoorTraversal,
    val side: DoorFaceSide,
    val towardBack: Boolean,
    /**
     * 下一帧的"上一次采样"。
     *
     * ## 为什么不能直接把 [sample] 当上一帧（BUG-0240）
     *
     * 跨越判定要求"上一帧明确在某一侧"（[PortalTraversal.between] 第 2 条：`|from| > 消抖带`），
     * 否则站在门平面上的毫米级抖动就会判成穿越。但如果每帧都拿**紧邻上一帧**当输入，
     * 以 1.2 m/s、60 fps 走路时每帧只前进 2 cm，必然有一帧落在 `±2 cm` 的消抖带里 ——
     * 那一帧之后的跨越永远判不出来，玩家走出去却没有传送。
     *
     * 所以锚点只在**离开消抖带**时才更新：带内那几帧沿用更早的锚点，
     * 于是"正面锚点 → 背面采样"这一步仍然成立，而"停在带里抖动"永远出不了带、也就永远不传送。
     */
    val anchor: DoorFrameSample?,
)


/**
 * 一扇门的**每帧判定**（纯函数，零 SDK、JVM 可测）。
 *
 * ## 为什么要把这一帧的判定收在一处
 *
 * 舱内门与舱外门是**同一套规则**的两个实例（方案 §4.1 / §4.3）：
 * 同一条闭环判据、同一个消抖半径、同一个净开口矩形。两处各写一份的下场是
 * "舱外门能用消抖、舱内门忘了加"，而症状（站着不动被传送）只在其中一扇上出现。
 *
 * ## 它不做什么
 *
 * 不碰实体、不切 Stage、不写材质。调用方拿 [DoorTickResult] 自己决定：
 * `traversal == THROUGH && towardBack` ⇒ 发穿行请求；其余只按 [DoorTickResult.side] 换呈现。
 *
 * @see PortalTraversal
 * @see PairedPortalModel.faceSideOf
 */
object PortalDoorTick {

    /**
     * 算本帧的三件事。
     *
     * @param previous 上一次**锚点**采样；`null` = 首帧 / 刚重摆（此时一定没有跨越）
     * @param eyeXZ 眼睛的水平位置（米，Stage 坐标）
     * @param eyeYM 眼睛的高度（米，Stage 坐标）
     * @param pose 门位姿（米，Stage 坐标）
     * @param previousSide 上一次的观察侧（消抖用；`null` = 还没有）
     */
    fun step(
        previous: DoorFrameSample?,
        eyeXZ: HorizontalPoint,
        eyeYM: Double,
        pose: DoorPose,
        previousSide: DoorFaceSide?,
    ): DoorTickResult {
        val current = PortalTraversal.sampleOf(door = pose, eyeXZ = eyeXZ, eyeYM = eyeYM)
        val traversal =
            if (previous == null) {
                DoorTraversal.NONE
            } else {
                PortalTraversal.between(previous = previous, current = current)
            }
        return DoorTickResult(
            sample = current,
            traversal = traversal,
            side = PairedPortalModel.faceSideOf(door = pose, pointXZ = eyeXZ, previous = previousSide),
            // 只有"正面 → 背面"那一个方向才传送（方案 §4.1 的 R5）：
            // 背面 → 正面 是"从门外走回门里"，人本来就停在门这一侧，不该被送回另一端。
            towardBack = previous != null && previous.frontOffsetM > 0.0 && current.frontOffsetM < 0.0,
            // 锚点只在离开消抖带时前移（见 [DoorTickResult.anchor]）：带内几帧沿用更早的锚点，
            // 否则"每帧 2 cm 的走路"必然有一帧落在带里，跨越会被吞掉（BUG-0240）。
            anchor =
                if (abs(current.frontOffsetM) > PairedPortalModel.FACE_SIDE_HYSTERESIS_M) current else previous,
        )
    }
}

