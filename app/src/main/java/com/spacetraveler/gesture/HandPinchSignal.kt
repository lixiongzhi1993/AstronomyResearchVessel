package com.spacetraveler.gesture

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandSource

/**
 * 一只手的**捏合信号**（纯数据，米）。
 *
 * ## 为什么单独一个信号类型
 *
 * 「捏没捏」有两条互相独立的信息来源，可靠性不同：
 *
 * 1. **平台捏合强度** `pinchValue ∈ (0, 1]`（`docs/pico-cli-corpus/.../spatial-sdk_tracking_hand-tracking.md`
 *    §"Get pinch and aim data"）：运行时会话自己算好的连续量，`0` = 没捏、`1` = 捏满。
 *    `HandPoseSource.frameOf` 把它放进 [HandFrame.gripAmount]。
 * 2. **几何距离**：拇指尖 ↔ 食指尖的距离，用掌宽归一化（`HandGestureClassifier` 的口径）。
 *    平台不给 `pinchValue` 时（手柄、调试注入、`isReady=false`）只能靠它。
 *
 * 把两者收进一个不可变快照，判定层就不必到处 `if (source == ...)`。
 *
 * @param valid 本帧是否有可用的捏合信息（没有手 / 关节不全 / 既无平台值又无几何时为 `false`）
 * @param platformStrength 平台捏合强度 `0..1`；`0` = 平台没给
 * @param tipToTipM 拇指尖 ↔ 食指尖距离（米）；几何不可用时为 `NaN`
 * @param palmWidthM 掌宽（米，食指掌骨 ↔ 小指掌骨）；几何不可用时为 `NaN`
 */
data class HandPinchSignal(
    val valid: Boolean = false,
    val platformStrength: Float = 0f,
    val tipToTipM: Float = Float.NaN,
    val palmWidthM: Float = Float.NaN,
) {
    /** 归一化捏合比值 `tipToTip / 掌宽`；几何不可用时为 `NaN`。 */
    val ratio: Float
        get() = if (palmWidthM.isFinite() && palmWidthM >= MIN_PALM_WIDTH_M) tipToTipM / palmWidthM else Float.NaN

    /** 是否有可用的几何读数（决定能否走几何滞回）。 */
    val hasGeometry: Boolean
        get() = valid && ratio.isFinite() && tipToTipM.isFinite()

    companion object {
        /**
         * 掌宽下限（米）：与 `HandGestureClassifier.MIN_PALM_WIDTH_M` 同值。
         *
         * 低于 2 cm 只可能是关节退化 / 追踪抖动（成年人的食指掌骨到小指掌骨 ≈ 7–9 cm），
         * 拿它当归一化分母会把比值放大成假捏合。
         */
        const val MIN_PALM_WIDTH_M: Float = 0.02f
    }
}

/**
 * [HandPinchSignal] 的读取入口（纯函数，无 SDK）。
 *
 * 阈值与 `HandGestureClassifier` 的 `PINCH_MAX_RATIO` / `PINCH_MAX_DISTANCE_M` 同一口径：
 * 捏合"成立"只有一处定义，这里只负责把原始读数拿出来给 [PinchHold] 做时序稳定。
 */
object HandPinchSignalReader {

    /** 掌宽下限（米）：权威定义在 [HandPinchSignal.MIN_PALM_WIDTH_M]，这里只是转发，避免两处各写一份。 */
    const val MIN_PALM_WIDTH_M: Float = HandPinchSignal.MIN_PALM_WIDTH_M

    /**
     * 读一帧手的捏合信号。
     *
     * @param frame 这一帧的手；`null` = 没有手
     * @return 见 [HandPinchSignal]；拿不到任何一路信息时 `valid = false`
     */
    fun of(frame: HandFrame?): HandPinchSignal {
        if (frame == null) return HandPinchSignal()
        // 只有手部追踪路径把 `pinchValue` 放进 [HandFrame.gripAmount]（见 `HandPoseSource.frameOf`）。
        // 手柄的同名字段是**握持强度**，绝不能当捏合强度用（否则一握扳机就"捏住"了）。
        val platform = if (frame.source == HandSource.HAND_TRACKING) frame.gripAmount else 0f
        val strength = if (platform.isFinite() && platform > 0f) platform else 0f

        val thumbTip = frame.joints[HandJointKind.THUMB_TIP]?.positionM
        val indexTip = frame.joints[HandJointKind.INDEX_TIP]?.positionM
        val indexMetacarpal = frame.joints[HandJointKind.INDEX_METACARPAL]?.positionM
        val littleMetacarpal = frame.joints[HandJointKind.LITTLE_METACARPAL]?.positionM

        val distance = if (thumbTip != null && indexTip != null) (thumbTip - indexTip).length() else Float.NaN
        val width =
            if (indexMetacarpal != null && littleMetacarpal != null) {
                (indexMetacarpal - littleMetacarpal).length()
            } else {
                Float.NaN
            }
        val geometryUsable = distance.isFinite() && width.isFinite() && width >= MIN_PALM_WIDTH_M

        return HandPinchSignal(
            valid = strength > 0f || geometryUsable,
            platformStrength = strength,
            tipToTipM = if (geometryUsable) distance else Float.NaN,
            palmWidthM = if (geometryUsable) width else Float.NaN,
        )
    }
}
