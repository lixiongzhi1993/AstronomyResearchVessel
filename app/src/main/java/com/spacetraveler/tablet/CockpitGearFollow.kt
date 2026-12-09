package com.spacetraveler.tablet

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.math.Vec3
import com.spacetraveler.placement.PlacementSolver

/**
 * hud-4「驾驶组件」的**跟手放置**（用户 2026-12-08 第 4 条）。
 *
 * ## 口径（用户原话）
 *
 * > 「驾驶组件放出时的 mesh 不随眼追放置在地面，而是跟随玩家右手，
 * > 在玩家右手前方 20 cm 距离处跟随右手移动，玩家掐指时放在对应的空间位置」
 *
 * 所以这里的中心**不是**射线与地面的交点：
 *
 * | 量 | 取值 |
 * | --- | --- |
 * | 中心 | 右手掌心 + 手前方向 × [followDistanceM]（初值 0.20 m） |
 * | 高度 | 玩家手抬多高就在多高，**不贴地** |
 * | 确认 | 捏合**上升沿**当帧确认；持续捏着不重复确认 |
 *
 * ## 与其他放置路径的分工
 *
 * 只有 `HudInventoryItem.COCKPIT_GEAR` 走这条；其他物品仍走 `PlacementSolver` 的抛物线。
 * 这条路径**不产生** `PlacementSolve`（没有落点求交），所以确认时用的是本类给的
 * [Step.centerM]，而不是 `hudPlacementSolve.positionM`。
 *
 * ## 合法性只判"够得着"
 *
 * 中心到眼位的距离必须落在 [PlacementSolver.MIN_REACH_M]..[PlacementSolver.MAX_REACH_M]。
 * 不判家具重叠 —— 与 `PlacementSolver` 的既有口径一致（那份注释写明它不查家具）。
 * 越界时虚影转红且**拒绝确认**（不把"拒绝"翻译成"放到最近合法处"，那会骗玩家）。
 *
 * ## "手前方向"怎么取
 *
 * 用几何：`中指指尖 − 掌心`，退化到 `食指指尖 − 掌心`，两者都没有就算作"手部不可用"。
 * 不直接信平台四元数：手部关节四元数的"前向轴"没有官方约定，
 * 真机上若发现虚影跑到手背侧，**先看这一条**，不要在口诀上打补丁。
 *
 * 线程：只在帧循环主线程调用（与 `sampleCabinHand` 同线程，无锁）。
 *
 * @param followDistanceM 虚影中心到掌心的距离（米）；20 cm 是用户给的初值，
 *   手感不对时**只调这一个常量**，不要顺手改判据
 * @param minReachM 最近可放置距离（米），默认沿用 [PlacementSolver.MIN_REACH_M]
 * @param maxReachM 最远可放置距离（米），默认沿用 [PlacementSolver.MAX_REACH_M]
 */
class CockpitGearFollow(
    private val followDistanceM: Float = FOLLOW_DISTANCE_M,
    private val minReachM: Float = PlacementSolver.MIN_REACH_M,
    private val maxReachM: Float = PlacementSolver.MAX_REACH_M,
) {

    /**
     * 一帧的跟手结果。
     *
     * @param centerM 虚影中心（Stage 米）；`null` = 手部不可用，调用方**必须**退回射线落点
     * @param valid 是否允许确认（够得着）
     * @param confirmed 本帧是否为"捏合上升沿 + 合法" ⇒ 调用方当帧确认放置
     * @param note 给人看的降级 / 拒绝原因；空串 = 正常。调用方在**变化时**才打日志
     */
    data class Step(
        val centerM: Vec3?,
        val valid: Boolean,
        val confirmed: Boolean,
        val note: String,
    )

    /** 上一帧是否捏着（边沿判定用）；只在 [update] 与 [reset] 里写。 */
    private var pinchHeld: Boolean = false

    /**
     * 最近一帧的**合法**中心（Stage 米）；`null` = 还没算过 / 手部不可用 / 越界。
     *
     * 确认放置时用它当落点（没有 `PlacementSolve` 可读）。越界时也置 `null`：
     * 那样确认会被拒（见 [note]），而不是悄悄放到别处。
     */
    var centerM: Vec3? = null
        private set

    /** 最近一帧的降级 / 拒绝原因；空串 = 正常。调用方在**变化时**才打日志。 */
    var note: String = ""
        private set

    /** 上一次被调用方取走打印的 [note]（节流用；不持有任何场景状态）。 */
    private var lastLoggedNote: String = ""

    /**
     * 吃一帧手部数据。
     *
     * @param hand 右手这一帧（没有右手数据时由调用方传 `null`，**不要**拿左手冒充）
     * @param pinch 主手这一帧是否稳定捏合（去抖后的语义，见 `CabinFistKeys`）
     * @param eyeM 眼位（Stage 米），只用于"够得着"判断
     * @return 本帧结果；中心为 `null` 时调用方必须退回射线放置
     */
    fun update(hand: HandFrame?, pinch: Boolean, eyeM: Vec3): Step {
        val rising = pinch && !pinchHeld
        pinchHeld = pinch
        val palm = hand?.palmM
        if (palm == null) {
            centerM = null
            note = NO_HAND_NOTE
            return Step(centerM = null, valid = false, confirmed = false, note = NO_HAND_NOTE)
        }
        val forward =
            handForward(hand, palm)
                ?: run {
                    centerM = null
                    note = NO_FORWARD_NOTE
                    return Step(centerM = null, valid = false, confirmed = false, note = NO_FORWARD_NOTE)
                }
        val center = palm + forward * followDistanceM
        val distanceM = (center - eyeM).length()
        val valid = distanceM >= minReachM && distanceM <= maxReachM
        val message =
            if (valid) {
                ""
            } else {
                "超出可放置距离：${"%.2f".format(distanceM)} m" +
                    "（允许 ${"%.2f".format(minReachM)}–${"%.2f".format(maxReachM)} m）"
            }
        // 越界时中心也置空：确认会被拒（见 `note`），不把"拒绝"翻译成"放到最近合法处"
        centerM = if (valid) center else null
        note = message
        // 越界时即使捏合也不确认：宁可让玩家挪一下手，也不要放到他没看中的位置
        return Step(centerM = centerM, valid = valid, confirmed = rising && valid, note = message)
    }

    /** 退出布置模式 / 手部追踪中断：下一次捏合必须重新判定上升沿。 */
    fun reset() {
        pinchHeld = false
        centerM = null
        note = ""
        lastLoggedNote = ""
    }

    /**
     * 取一次"该打印的降级读数"：内容变化时返回新值，没变化返回 `null`。
     *
     * 为什么放在这里而不是组合根：节流需要"上一次打了什么"，那是本类状态；
     * 组合根只该拿到"要打的一行"。同理本类**不 import `android.util.Log`** ——
     * 日志在组合根打，判定逻辑才能离线单测。
     */
    fun consumeNoteLog(): String? {
        if (note == lastLoggedNote) return null
        lastLoggedNote = note
        return note
    }

    companion object {

        /**
         * 虚影中心到掌心的距离（米）。
         *
         * 0.20 m 是用户 2026-12-08 给的初值（"右手前方 20cm"）；手感不对时只调这一个值。
         */
        const val FOLLOW_DISTANCE_M: Float = 0.20f

        /** 手部不可用时的降级读数（真机判据：日志里要能看见它，否则玩家以为按了没反应）。 */
        const val NO_HAND_NOTE: String = "手部不可用 → 退回射线落点"

        /** 有掌心但求不出手前方向时的降级读数。 */
        const val NO_FORWARD_NOTE: String = "手前方向求不出 → 退回射线落点"

        /**
         * 手前方向（单位向量，Stage 米制）：中指指尖 → 食指指尖 → `null`。
         *
         * @param hand 这一帧的手
         * @param palmM 掌心（Stage 米，已由 [HandFrame.palmM] 求得）
         * @return 单位方向；两个指尖都缺、或与掌心重合时返回 `null`
         */
        fun handForward(hand: HandFrame, palmM: Vec3): Vec3? {
            val tipM =
                hand.joints[HandJointKind.MIDDLE_TIP]?.positionM
                    ?: hand.joints[HandJointKind.INDEX_TIP]?.positionM
                    ?: return null
            val delta = tipM - palmM
            // 指尖与掌心重合（截断 / 坏帧）时方向不可信：返回 null，由调用方退回射线
            if (delta.length() < FORWARD_EPSILON) return null
            return delta.normalized()
        }

        /** 指尖到掌心距离的下限（米）：成年手指至少 5 cm，2 cm 以下只可能是坏数据。 */
        private const val FORWARD_EPSILON: Float = 0.02f
    }
}
