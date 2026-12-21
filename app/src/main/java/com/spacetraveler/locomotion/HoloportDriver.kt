package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import kotlin.math.abs

/** 地表移动的三个阶段（`design/avatar-and-locomotion.md` §2.3.3，2026-12-12 改为指点瞬移）。 */
enum class HoloportPhase {
    /** 没推杆：玩家（= 形象）就在头显脚下，不移动。 */
    IDLE,

    /**
     * 正在瞄准（**指点瞬移**）：只画落点弧与落点圈，落点记下但玩家原地不动。
     *
     * 2026-12-12 起没有"走过去"这一环：形象模型已删除，松杆那一帧直接世界平移
     * 到落点（见 [HoloportDriver.settleToPlayer] 与 `docs/changes/2026-12-12-*`）。
     */
    AIM,

    /** 本帧松杆：执行一次世界平移（只在这一帧出现）。 */
    SETTLE,
}

/** 松杆对齐被拒绝的原因。 */
enum class HoloportSettleRefusal {
    /** 没有拒绝。 */
    NONE,

    /** 玩家离房间中心太远（`> ROOM_CENTER_MAX_OFFSET_M`），拒绝本次对齐。 */
    ROOM_TOO_FAR,
}

/**
 * 一帧的输入（全部是**世界水平坐标**，米）。
 *
 * @param deltaSeconds 本帧时长（秒）；**指点瞬移后不再参与积分**，仅保留以兼容既有调用方
 * @param headGround 头显的水平位置（玩家脚下，米）
 * @param headYawRadians 头部偏航（弧度）：指点瞬移时的推杆方位
 * @param stickMagnitude 摇杆量（0…1）
 * @param roomCenter 房间中心（米）：对齐时"玩家离中心太远"的判据
 * @param enforceRoomCenterLimit 对齐时是否执行"离房间中心不得超过
 *   [HoloportDriver.ROOM_CENTER_MAX_OFFSET_M]"这条限制。舱内 `true`；**出舱地表传 `false`**
 *   —— 平台的全景边界（沉浸空间约 1.5 m 的物理球）不是应用能取消的，所以地表的口径是
 *   "玩家不必真的走，世界动"，对齐因此不该再因为玩家离中心远而被拒绝
 *   （`design/avatar-and-locomotion.md` §2.3.3，`design/egress.md` §7）。
 */
data class HoloportInput(
    val deltaSeconds: Double,
    val headGround: HorizontalPoint,
    val headYawRadians: Float,
    val stickMagnitude: Float,
    val roomCenter: HorizontalPoint,
    val enforceRoomCenterLimit: Boolean = true,
)

/**
 * 一帧的输出（**只读数据**，由组合根决定谁写 ECS）。
 *
 * @param phase 本帧所处阶段
 * @param avatarGround 玩家根的水平位置（米）；`SETTLE` 那一帧 = 落点（供世界平移判据用）
 * @param avatarYawRadians 玩家朝向（弧度，绕 +Y）
 * @param avatarSpeedMps 恒为 0（形象模型已删，没有迈步动画要驱动）
 * @param aim 本帧的瞄准结果（`Idle` = 没推杆）
 * @param worldShift 本帧要执行的**一次性世界平移**（米）；`null` = 不平移
 * @param settleRefusal 松杆对齐被拒绝的原因（`NONE` = 没拒绝）
 */
data class HoloportStep(
    val phase: HoloportPhase,
    val avatarGround: HorizontalPoint,
    val avatarYawRadians: Float,
    val avatarSpeedMps: Double,
    val aim: HoloportAimResult,
    val worldShift: HorizontalPoint?,
    val settleRefusal: HoloportSettleRefusal,
)

/**
 * 地表移动（**指点瞬移**）的 `AIM → SETTLE` 状态机（纯 Kotlin，无 SDK）。
 *
 * ## 为什么"对齐"是移动世界
 *
 * 平台没有相机控制权（设计 §1）。玩家松杆 / 确认手势时"视野瞬移到落点"只能等价实现成
 * **把世界平移 `Δ = 玩家脚下 − 落点`**：世界动 Δ，落点在 Stage 里的位置就变成玩家脚下。
 * 平移**一次性、不插值**（插值等于让世界滑过去，更晕）。
 *
 * ## 2026-12-12 起没有"走过去"
 *
 * 形象模型已删除（`docs/changes/2026-12-12-*`），移动从"形象走过去再对齐"改成
 * **指点瞬移**：瞄准阶段只画落点弧 + 落点圈，落点记下但玩家原地不动；
 * 松杆 / 确认那一帧直接把世界平移到落点（`shift = 玩家脚下 − 落点`，`isTeleport = true`）。
 *
 * ## 线程与所有权限定
 *
 * 本类是**可变状态**的单写者（组合根每帧调一次 [advance]）。
 * 不要把同一个实例共享给多个模块；需要读状态就取返回的 [HoloportStep]。
 *
 * @param initialAvatarGround 初始玩家位置（米）；默认原点
 */
class HoloportDriver(
    initialAvatarGround: HorizontalPoint = HorizontalPoint.ORIGIN,
) {

    /** 玩家当前水平位置（米，世界水平坐标）；指点瞬移后 = 落点，`IDLE` 时 = 头显脚下。 */
    var avatarGround: HorizontalPoint = initialAvatarGround
        private set

    /** 形象当前朝向（弧度，绕 +Y）。 */
    var avatarYawRadians: Float = 0f
        private set

    /**
     * 本次瞄准锁定的落点（米，世界水平坐标）；`null` = 没有可落点。
     *
     * 指点瞬移**不再走过去**：瞄准阶段形象（= 玩家）原地不动，落点只记不追，
     * 松杆 / 确认那一帧由 [settleToPlayer] 一次性世界平移过去（与 `avatar travel` 同一条路径）。
     */
    private var teleportTarget: HorizontalPoint? = null

    /** 上一帧是否在瞄准：用来判"松杆"这个**边沿**（不是电平）。 */
    private var wasAiming: Boolean = false

    /**
     * 本次瞄准的**起点**（米，世界水平坐标）：落点从这里沿推杆方位量出去。
     *
     * 为什么要有它：落点若每帧都从"形象当前位置"量，形象往前走一步、落点也往前挪一步，
     * 形象会一直走、永远到不了落点（一次推杆变成一个无上限的持续行走）。
     * 锚定之后"一次推杆 = 一次跳"，形象走到落点就停住（设计 §2.3.3「到落点 0.05 m 内停住」）。
     * 推杆方位或推杆量发生实质变化时重新锚定到形象当前位置（见 [aimInputChanged]）。
     */
    private var aimAnchor: HorizontalPoint = HorizontalPoint.ORIGIN

    /** 上一次锚定时的推杆量（0…1）：判"推杆量变没变"。 */
    private var anchoredStickMagnitude: Float = 0f

    /** 上一次锚定时的推杆方位（弧度，绕 +Y）：判"方向转没转"。 */
    private var anchoredYawRadians: Float = 0f

    /**
     * 本次锚定下算出的瞄准结果（**缓存**，不是每帧重算）。
     *
     * 锚点与推杆输入都没变时落点也不会变（地形是静态的），所以每帧只需复用。
     * 这不是提前优化：一次解算要沿射线采 32 个点、每点算一次法线（≈ 4 次高度场求值），
     * 每帧重算会给 72 Hz 预算塞进一百多次程序化地形求值（设计 §7 V4 就是担心这个）。
     */
    private var cachedAim: HoloportAimResult? = null

    /**
     * 推进一帧。
     *
     * @param input 本帧输入
     * @param sampler 地面采样（落点解算用）
     * @return 本帧的只读结果
     */
    fun advance(input: HoloportInput, sampler: GroundSampler): HoloportStep {
        val aiming = input.stickMagnitude.isFinite() &&
            input.stickMagnitude > Holoport.DEADZONE

        if (!aiming) {
            if (wasAiming) {
                // 松杆边沿：只在这一帧产出世界平移（指点瞬移）
                val step = settleToPlayer(input)
                wasAiming = false
                return step
            }
            // 没在瞄准：玩家（= 形象）就在头显脚下，没有迈步动画要驱动
            avatarGround = input.headGround
            avatarYawRadians = input.headYawRadians
            return HoloportStep(
                phase = HoloportPhase.IDLE,
                avatarGround = avatarGround,
                avatarYawRadians = avatarYawRadians,
                avatarSpeedMps = 0.0,
                aim = HoloportAimResult.Idle,
                worldShift = null,
                settleRefusal = HoloportSettleRefusal.NONE,
            )
        }

        val fromIdle = !wasAiming
        wasAiming = true
        avatarYawRadians = input.headYawRadians
        if (fromIdle || aimInputChanged(input)) {
            // 起推或推杆实质变化：从玩家当前位置重新量落点
            aimAnchor = avatarGround
            anchoredStickMagnitude = input.stickMagnitude
            anchoredYawRadians = input.headYawRadians
            cachedAim = null
        }
        val aimResult =
            cachedAim
                ?: Holoport.resolveAim(
                    origin = aimAnchor,
                    yawRadians = input.headYawRadians,
                    stickMagnitude = input.stickMagnitude,
                    sampler = sampler,
                ).also { cachedAim = it }
        val aim = (aimResult as? HoloportAimResult.Aim)?.aim
        // 指点瞬移：落点只记不追。形象原地不动，松杆那一帧才世界平移过去。
        teleportTarget = aim?.landing
        return HoloportStep(
            phase = HoloportPhase.AIM,
            avatarGround = avatarGround,
            avatarYawRadians = avatarYawRadians,
            avatarSpeedMps = 0.0,
            aim = aimResult,
            worldShift = null,
            settleRefusal = HoloportSettleRefusal.NONE,
        )
    }

    /**
     * 松杆 / 确认：算一次世界平移，把落点搬到玩家脚下（指点瞬移）。
     *
     * 拒绝条件只有一条：`enforceRoomCenterLimit` 且玩家离房间中心 >
     * [ROOM_CENTER_MAX_OFFSET_M]（设计 §2.3.3）。它只对**舱内**成立：那里玩家被真实墙体
     * 框住，对齐到"贴墙的位置"会把世界挪进墙里。出舱地表是整片星球，没有墙，也没有
     * 让玩家真的走过去的必要（平台的全景球只有约 1.5 m），所以 Stage 侧传
     * `enforceRoomCenterLimit = false`。
     * 拒绝时**不写世界**、玩家留在原地。
     */
    private fun settleToPlayer(input: HoloportInput): HoloportStep {
        val playerOffset = input.headGround.distanceTo(input.roomCenter)
        val refusal =
            if (input.enforceRoomCenterLimit && playerOffset > ROOM_CENTER_MAX_OFFSET_M) {
                HoloportSettleRefusal.ROOM_TOO_FAR
            } else {
                HoloportSettleRefusal.NONE
            }
        // 指点瞬移：世界平移量 = 玩家脚下 − 落点（与 `avatar travel` 同一条式子）。
        val target = teleportTarget ?: avatarGround
        val shift =
            if (refusal == HoloportSettleRefusal.NONE) {
                input.headGround - target
            } else {
                null
            }
        avatarYawRadians = input.headYawRadians
        // 瞬移后玩家（= 形象）落在落点；锚点跟落点，下一次瞄准从新位置量出去。
        // 拒绝时不平移：形象留在玩家脚下（内部状态本就没被改），返回的 avatarGround 必须如实反映。
        if (shift != null) {
            avatarGround = target
            aimAnchor = target
        }
        teleportTarget = null
        cachedAim = null
        return HoloportStep(
            phase = HoloportPhase.SETTLE,
            avatarGround = avatarGround,
            avatarYawRadians = avatarYawRadians,
            avatarSpeedMps = 0.0,
            aim = HoloportAimResult.Idle,
            worldShift = shift,
            settleRefusal = refusal,
        )
    }

    /**
     * 推杆输入相对上次锚定是否发生了**实质**变化（要重新量落点）。
     *
     * 阈值是为了滤掉摇杆噪声：`AIM_MAGNITUDE_EPS` 之内、`AIM_YAW_EPS_RADIANS` 之内
     * 视为"没动"，否则每帧微抖都会重新锚定，等于"落点一直追着手指跳"。
     */
    private fun aimInputChanged(input: HoloportInput): Boolean {
        if (abs(input.stickMagnitude - anchoredStickMagnitude) > AIM_MAGNITUDE_EPS) return true
        return angleDeltaRadians(input.headYawRadians, anchoredYawRadians) > AIM_YAW_EPS_RADIANS
    }

    /** 两个偏航角之间的最短夹角（弧度，0…π）：绕过 ±π 时不会误判成"转了 2π"。 */
    private fun angleDeltaRadians(a: Float, b: Float): Float {
        if (!a.isFinite() || !b.isFinite()) return 0f
        var delta = (a - b) % TWO_PI_RADIANS
        if (delta > PI_RADIANS) delta -= TWO_PI_RADIANS
        if (delta < -PI_RADIANS) delta += TWO_PI_RADIANS
        return abs(delta)
    }

    /**
     * 外部强制把玩家放到某点（出舱落地 / 重进地表 / 调试平移时用）。
     *
     * 与 [advance] 不同：这是一次**摆位**，调用方必须先确认真实世界也摆到了同一处
     * （地表世界锚定），否则会出现"玩家在别处、脚下没有地"。
     */
    fun resetAvatar(newGround: HorizontalPoint, yawRadians: Float = 0f) {
        avatarGround = newGround
        avatarYawRadians = yawRadians
        wasAiming = false
        aimAnchor = newGround
        teleportTarget = null
        cachedAim = null
    }

    companion object {
        /**
         * 松杆对齐时允许的玩家离房间中心距离（米），**只对 `enforceRoomCenterLimit = true` 成立**。
         *
         * 1.2 m：真实房间 2–4 m，超过一半半径就说明玩家快贴墙了；
         * 此时允许对齐会把世界挪到"人站在墙里"的位置（设计 §2.3.3 的舒适度项）。
         * 出舱地表没有墙，Stage 侧关掉这条限制（`SurfaceWorldRig`）。
         */
        const val ROOM_CENTER_MAX_OFFSET_M: Double = 1.2

        /** 推杆量变化超过它才重新锚定落点（0…1）：滤掉摇杆噪声，避免"帧帧重锚"。 */
        const val AIM_MAGNITUDE_EPS: Float = 0.10f

        /** 推杆方位变化超过它才重新锚定落点（弧度）：约 3°，小于头部自然晃动幅度的一半。 */
        const val AIM_YAW_EPS_RADIANS: Float = 0.0524f

        /** 2π（弧度）：最短夹角换算用。 */
        private const val TWO_PI_RADIANS: Float = (2.0 * kotlin.math.PI).toFloat()

        /** π（弧度）：最短夹角换算用。 */
        private const val PI_RADIANS: Float = kotlin.math.PI.toFloat()
    }
}
