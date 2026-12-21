package com.spacetraveler.navsphere

import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.interaction.GrabMode
import com.spacetraveler.interaction.GrabOffer
import com.spacetraveler.interaction.GrabRotation
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 锚点模型的**手抓握**：自锁定（握拳 3 s）+ 跟手平移 + 跟手腕旋转，不可见则不可操作。
 *
 * ## 用户要求（2026-12-08）
 *
 * 1. 锚点模型在**可见**状态下属于**自锁定握持**（与舱内家具同一条语义）；
 * 2. **不可见则不可操作**（不命中、不充能、不抓住）；
 * 3. 抓住之后跟着手腕转，旋转按 [GrabRotation.STEP_DEGREES] = 1° 步进量化。
 *
 * ## 与 [NavAnchorDrag] 分工（不是替代）
 *
 * | 输入 | 用哪个 | 判据 |
 * | --- | --- | --- |
 * | 手部追踪（掌心 + 腕姿态） | **本类** | 掌心球与模型 12 cm 球相交，握拳 3 s 自锁定 |
 * | 手柄射线（无手部数据时） | [NavAnchorDrag] | 射线夹角 6° 容差，握持键当帧拖 |
 *
 * 两条都要遵守"可见才可抓"：手柄那条在 [anchorGripAllowed] 里判，本类在
 * [update] 的 `anchorVisible` 里判 —— 收起模型之后，任何输入都不该改飞船姿态。
 *
 * ## 为什么抓握点用球而不是网格
 *
 * 模型全长 9.5 cm（`ShipAnchorModelSpec.TARGET_LENGTH_M`），12 cm 的球把机身、
 * 机翼与 1–2 cm 的手位抖动都包住；用网格求交在手部追踪的噪声下会变成"抓得住 / 抓不住"
 * 随机跳。判据与舱内抓握同一口径（手球半径 5.5 cm + 物体半尺寸 + 余量）。
 *
 * ## 线程
 *
 * 只在帧循环里调；所有时间由调用方传入（可重放，JVM 可测）。
 *
 * @param grabRadiusM 抓握判定半径（米）：掌心到模型中心的距离 ≤ 它即算"手贴住了"
 */
class NavAnchorHandGrab(
    private val grabRadiusM: Float = DEFAULT_GRAB_RADIUS_M,
) {

    /**
     * 一帧的结果。
     *
     * @param pose 本帧**拖动后**的新位姿；`null` = 没在拖动（保持传入位姿）
     * @param justGrabbed 本帧刚满 3 s 抓住
     * @param justReleased 本帧刚松手（物体停在被放下的位姿）
     * @param progress 自锁定进度 `0..1`
     */
    data class Step(
        val pose: ShipAnchorPose? = null,
        val justGrabbed: Boolean = false,
        val justReleased: Boolean = false,
        val progress: Float = 0f,
    )

    /** 抓握状态机（3 s 计时与"同一部位才继续"的规则只有 [GrabHold] 一份）。 */
    private val hold = GrabHold()

    /** 抓起那一刻的位姿（旋转增量与位移都相对它算，避免逐帧累积漂移）。 */
    private var startPose: ShipAnchorPose? = null

    /** 抓起那一刻的掌心位置（米）；`null` = 那一帧没有手位（退化时按零偏移处理）。 */
    private var startHandM: Vec3? = null

    /** 抓起那一刻的手腕姿态；`null` = 那一帧没有旋转数据（只平移）。 */
    private var startHandQuat: FlightQuat? = null

    /** 抓起瞬间"模型中心 − 掌心"的偏移（米）：跟手时保持不变，模型不跳。 */
    private var handOffsetM: Vec3 = Vec3.ZERO

    /** 本帧是否正抓着（`true` 时组合根把 [Step.pose] 写回飞行会话）。 */
    var grabbed: Boolean = false
        private set

    /** 本帧掌心到模型中心的距离（米）；`NaN` = 本帧没算（不可见 / 没有手）——影子仲裁用。 */
    private var lastGapM: Float = Float.NaN

    /** 本帧判定真正用过的壳（球，半径 = 抓握半径）；`null` = 本帧没判。 */
    private var lastShell: GrabShell.Sphere? = null

    /**
     * 推进一帧。
     *
     * @param pose 锚点当前位姿（拖动前）
     * @param anchorVisible 模型是否可见；`false` = 立刻放下且不接受新的抓握
     * @param handM 本帧**掌心**位置（米，Stage）；`null` = 没有手部数据
     * @param handQuat 本帧**手腕**姿态（局部 → 世界）；`null` = 没有旋转数据
     * @param gripHeld 本帧是否保持握拳（调用方负责并入"飞船停稳 / 中央球没被抢"）
     * @param nowSeconds 单调时钟（秒）
     * @return 见 [Step]
     */
    /**
     * 锚点这一件的房间平移。`null` = 不平移。
     *
     * 距离和跟手用同一个点，抓住那一帧模型才不会跳。
     */
    var handAdjust: ((String, Vec3) -> Vec3)? = null

    fun update(
        pose: ShipAnchorPose,
        anchorVisible: Boolean,
        handM: Vec3?,
        handQuat: FlightQuat?,
        gripHeld: Boolean,
        nowSeconds: Double,
        ownerPartId: String? = null,
    ): Step {
        val adjustedHandM = handM?.let { raw -> handAdjust?.invoke(GrabCatalog.navAnchor.id, raw) ?: raw }
        // 不可见 = 不可操作：先松手，再让状态机看到"没有目标 / 没有握拳"。
        // 顺序很重要：先松手才能把 `lockedPartId` 清掉，避免"隐藏再显示"时还停在已抓住状态。
        if (!anchorVisible) {
            lastGapM = Float.NaN
            lastShell = null
            val released = grabbed
            release()
            return Step(justReleased = released)
        }
        val gapM = if (adjustedHandM == null) Float.NaN else (pose.positionM - adjustedHandM).length()
        lastGapM = gapM
        // 判定体积 = 以模型中心为心、抓握半径为半径的球（判据是"掌心进入它"）。
        // 可视化层直接画它，与判定用的是同一份几何。
        lastShell = if (gapM.isNaN()) null else GrabShell.Sphere(pose.positionM, grabRadiusM)
        val hit = !gapM.isNaN() && gapM <= grabRadiusM
        val hitPartId = if (hit) PART_ID else null
        val state = hold.update(hitPartId, gripHeld, nowSeconds, ownerPartId, handM)
        when (state.phase) {
            GrabHold.Phase.GRABBED -> {
                val start = startPose
                if (start == null) {
                    // 刚好满 3 s：记下起点。位置 / 姿态都相对这一刻算。
                    startPose = pose
                    startHandM = adjustedHandM
                    startHandQuat = handQuat
                    handOffsetM =
                        if (adjustedHandM == null) {
                            Vec3.ZERO
                        } else {
                            pose.positionM - adjustedHandM
                        }
                    grabbed = true
                    return Step(pose = pose, justGrabbed = true)
                }
                val newPosition =
                    if (adjustedHandM == null) {
                        pose.positionM
                    } else {
                        adjustedHandM + handOffsetM
                    }
                // 手部旋转缺失时保持**当前**姿态（不是起点姿态）：中途丢一帧不该把模型拧回去
                val newAttitude =
                    GrabRotation.following(start.attitude, startHandQuat, handQuat)
                        ?: pose.attitude
                val dragged = ShipAnchorPose(positionM = newPosition, attitude = newAttitude)
                lastShell = GrabShell.Sphere(newPosition, grabRadiusM)
                return Step(pose = dragged)
            }
            GrabHold.Phase.IDLE,
            GrabHold.Phase.CHARGING,
            -> {
                val released = grabbed
                if (released) {
                    // 松手 = 锁定在放下的位姿；本地记忆清掉（状态机自己记 lockedPartId）
                    clearGrabMemory()
                }
                return Step(justReleased = released, progress = state.progress)
            }
        }
    }

    /** 立刻放下（切场景 / 收起模型 / 调试松手）：物体停在被放下的位姿。 */
    fun release() {
        hold.release()
        clearGrabMemory()
    }

    /** 本帧是否在充能 / 已经抓住（组合根用它避免与手柄射线路径同时写姿态）。 */
    fun isBusy(): Boolean {
        val phase = hold.state().phase
        return phase == GrabHold.Phase.CHARGING || phase == GrabHold.Phase.GRABBED
    }

    /** 自锁定进度 `0..1`（调试读数用）。 */
    fun progress(): Float = hold.state().progress

    val charge: GrabHold.Charge? get() = hold.charge

    /** 当前蓄力 / 抓住的部位 id（`null` = 手上没东西）；影子仲裁用它判"连续性"。 */
    fun activePartId(): String? = hold.state().partId

    /**
     * 本帧判定真正用过的壳（`grab volume on` 的可视化层只读）。
     *
     * @param partId 部位 id；只认 `nav.anchor`
     */
    fun debugShells(partId: String?): List<GrabShell> =
        if (partId == PART_ID) listOfNotNull(lastShell) else emptyList()

    /**
     * 影子仲裁候选（`docs/design/interaction-arbitration.md` §8 P0）：只读本帧算过的球心距离，
     * 不推进状态机；不可见 / 没有手时为 `null`。
     */
    fun snapshotOffer(): GrabOffer? {
        val gap = lastGapM
        if (gap.isNaN()) return null
        return GrabOffer(
            partId = PART_ID,
            moduleId = MODULE_ID,
            gapM = gap,
            insideReach = gap <= grabRadiusM,
        )
    }

    /** 清掉"抓在手上"的本地记忆（状态机由 [hold] 自己管）。 */
    private fun clearGrabMemory() {
        grabbed = false
        startPose = null
        startHandM = null
        startHandQuat = null
        handOffsetM = Vec3.ZERO
    }

    companion object {

        /**
         * 抓握部位 id：登记在 `GrabCatalog` 里，状态机靠它取到 [GrabMode.SELF_LOCKING]。
         *
         * 不在 `GrabCatalog.all` 里也能工作（[GrabHold] 按 id 查语义），
         * 但登记之后"哪些部位是自锁定"这件事仍然只有一个数据源。
         */
        const val PART_ID: String = "nav.anchor"

        /**
         * 抓握判定半径（米）：掌心到模型中心。
         *
         * 模型全长 9.5 cm、翼展 7.7 cm（`ShipAnchorModelSpec.TARGET_LENGTH_M`），
         * 手球半径 5.5 cm；12 cm = 手球 + 模型半长 + 约 2.5 cm 余量。
         * 与舱内家具的 [com.spacetraveler.interaction.GRAB_SHELL_SLACK_M] 同量级，
         * 伸手过去"摸到机身"就抓得住，不需要精确戳中心。
         */
        const val DEFAULT_GRAB_RADIUS_M: Float = 0.12f

        /** 自锁定确认时长（秒）：与 [GrabCatalog.SELF_LOCK_SECONDS] 同一个产品值。 */
        val SELF_LOCK_SECONDS: Double = GrabCatalog.SELF_LOCK_SECONDS

        /** 仲裁候选的模块标识（影子探针按它分组，不参与排序）。 */
        const val MODULE_ID: String = "nav.anchor"
    }
}
