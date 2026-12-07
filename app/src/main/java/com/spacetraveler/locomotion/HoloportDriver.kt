package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import kotlin.math.abs

/** 地表移动的三个阶段（`design/avatar-and-locomotion.md` §2.3.3）。 */
enum class HoloportPhase {
    /** 没推杆：形象跟着玩家身体（身体走），速度为 0。 */
    IDLE,

    /**
     * 正在瞄准并朝落点走（设计里的 `AIM` 与 `WALK` 合成一段）。
     *
     * 为什么合成一段：两者是**同时**发生的（推着杆就一直在瞄准 + 一直在走），
     * 拆成两个阶段会出现"瞄准时不走 / 走时不能改落点"的假限制。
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
 * @param deltaSeconds 本帧时长（秒）；非正 / 非有限时按 0 处理（不推进）
 * @param headGround 头显的水平位置（玩家脚下，米）
 * @param headYawRadians 头部偏航（弧度）：身体走时是形象朝向，全息移动时是推杆方位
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
 * @param avatarGround 形象根的水平位置（米）
 * @param avatarYawRadians 形象朝向（弧度，绕 +Y）
 * @param avatarSpeedMps 形象本帧的水平速度（米/秒，给动画播放速率用）。
 *   `AIM` 时是摇杆走的速度（斜坡到走速 / 跑速）；`IDLE` 时是**头显位移折出的步速**
 *   （无腿部追踪时脚的迈步只能靠它，见 `HeadMotionSampler`）；`SETTLE` 那一帧为 0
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
 * 摇杆走（Holoport）的 `AIM → SETTLE` 状态机（纯 Kotlin，无 SDK）。
 *
 * ## 为什么"对齐"是移动世界
 *
 * 平台没有相机控制权（设计 §1）。玩家松杆时"视野瞬移到形象处"只能等价实现成
 * **把世界平移 `Δ = 玩家脚下 − 形象位置`**：世界动 Δ，形象在 Stage 里的位置就变成玩家脚下，
 * 观感与 VRChat 把玩家挪过去一致。平移**一次性、不插值**（插值等于让世界滑过去，更晕）。
 *
 * ## 身体走与摇杆走怎么共存
 *
 * `IDLE` 时形象根 = 头显水平位置（身体走：世界不动，人真的在走）；
 * 一旦推杆，形象改由本状态机驱动走远；松杆对齐后两者重新重合。
 * 所以**只有一个形象位置**，不存两份。
 *
 * ## 线程与所有权限定
 *
 * 本类是**可变状态**的单写者（组合根每帧调一次 [advance]）。
 * 不要把同一个实例共享给多个模块；需要读状态就取返回的 [HoloportStep]。
 *
 * @param initialAvatarGround 初始形象位置（米）；默认原点
 */
class HoloportDriver(
    initialAvatarGround: HorizontalPoint = HorizontalPoint.ORIGIN,
) {

    /** 形象当前水平位置（米，世界水平坐标）。 */
    var avatarGround: HorizontalPoint = initialAvatarGround
        private set

    /** 形象当前朝向（弧度，绕 +Y）。 */
    var avatarYawRadians: Float = 0f
        private set

    /** 上一次输出的速度（米/秒）：起步 / 停下按加速度斜坡，不瞬间变速。 */
    private var speedMps: Double = 0.0

    /**
     * **身体走**（`IDLE`）时的步速估计：由头显水平位移折出来（米/秒）。
     *
     * 无腿部追踪时，脚的迈步只能靠这个数驱动（见 [HeadMotionSampler] 的类注释）。
     * 摇杆走（`AIM`）不用它：那段速度由落点距离与档位决定，与头部晃动无关。
     */
    private val headMotion: HeadMotionSampler = HeadMotionSampler()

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
        val dt = sanitizedDelta(input.deltaSeconds)
        val aiming = input.stickMagnitude.isFinite() &&
            input.stickMagnitude > Holoport.DEADZONE

        if (!aiming) {
            if (wasAiming) {
                // 松杆边沿：只在这一帧产出世界平移
                val step = settleToPlayer(input, dt)
                wasAiming = false
                return step
            }
            // 身体走：形象跟头显水平位置，朝向跟头部偏航；
            // 步速由头显位移折出来 —— 不打球杆时玩家真的在房间里迈步，脚要跟着迈（VRChat 同款）
            avatarGround = input.headGround
            avatarYawRadians = input.headYawRadians
            speedMps = headMotion.advance(input.headGround, dt)
            return HoloportStep(
                phase = HoloportPhase.IDLE,
                avatarGround = avatarGround,
                avatarYawRadians = avatarYawRadians,
                avatarSpeedMps = speedMps,
                aim = HoloportAimResult.Idle,
                worldShift = null,
                settleRefusal = HoloportSettleRefusal.NONE,
            )
        }

        val fromIdle = !wasAiming
        wasAiming = true
        // 从身体走切到摇杆走：把步速估计清零，否则下次回到 IDLE 会先继承一个陈旧速度
        // （表现为"站住了但脚还在迈半步"）
        if (fromIdle) headMotion.reset()
        avatarYawRadians = input.headYawRadians
        if (fromIdle || aimInputChanged(input)) {
            // 起推或推杆实质变化：从形象当前位置重新量落点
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
        val landing = aim?.landing
        if (landing == null) {
            // 落点被拒：不移动、速度直接归零（速度为 0 才不会再"原地滑步"）
            speedMps = 0.0
        } else {
            val remaining = (landing - avatarGround).lengthM
            if (remaining <= Holoport.ARRIVE_EPS_M) {
                // 到点：站住（继续 AIM，允许玩家改推杆再走一次）
                avatarGround = landing
                speedMps = 0.0
            } else {
                val target = if (anchoredStickMagnitude >= RUN_STICK_THRESHOLD) {
                    RUN_SPEED_MPS
                } else {
                    WALK_SPEED_MPS
                }
                speedMps = rampSpeed(targetMps = target, dt = dt)
                val travel = (speedMps * dt).coerceAtMost(remaining)
                avatarGround = avatarGround + (landing - avatarGround) * (travel / remaining)
            }
        }
        return HoloportStep(
            phase = HoloportPhase.AIM,
            avatarGround = avatarGround,
            avatarYawRadians = avatarYawRadians,
            avatarSpeedMps = speedMps,
            aim = aimResult,
            worldShift = null,
            settleRefusal = HoloportSettleRefusal.NONE,
        )
    }

    /**
     * 松杆对齐：算一次世界平移，并把形象摆回玩家脚下。
     *
     * 拒绝条件只有一条：`enforceRoomCenterLimit` 且玩家离房间中心 >
     * [ROOM_CENTER_MAX_OFFSET_M]（设计 §2.3.3）。它只对**舱内**成立：那里玩家被真实墙体
     * 框住，对齐到"贴墙的位置"会把世界挪进墙里。出舱地表是整片星球，没有墙，也没有
     * 让玩家真的走过去的必要（平台的全景球只有约 1.5 m），所以 Stage 侧传
     * `enforceRoomCenterLimit = false`。
     * 拒绝时**不写世界**、形象留在原地（玩家得先回到房间中央再推一次杆）。
     */
    private fun settleToPlayer(input: HoloportInput, dt: Double): HoloportStep {
        speedMps = rampSpeed(targetMps = 0.0, dt = dt)
        val playerOffset = input.headGround.distanceTo(input.roomCenter)
        val refusal =
            if (input.enforceRoomCenterLimit && playerOffset > ROOM_CENTER_MAX_OFFSET_M) {
                HoloportSettleRefusal.ROOM_TOO_FAR
            } else {
                HoloportSettleRefusal.NONE
            }
        val shift =
            if (refusal == HoloportSettleRefusal.NONE) {
                input.headGround - avatarGround
            } else {
                null
            }
        if (shift != null) avatarGround = input.headGround
        avatarYawRadians = input.headYawRadians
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
     * 视为"没动"，否则每帧微抖都会重新锚定，等于回到"一直走"的行为。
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

    /** 按加速度把速度斜坡推到目标值（米/秒）。 */
    private fun rampSpeed(targetMps: Double, dt: Double): Double {
        if (dt <= 0.0) return speedMps
        val maxDelta = ACCEL_MPS2 * dt
        val delta = (targetMps - speedMps).coerceIn(-maxDelta, maxDelta)
        speedMps += delta
        if (abs(speedMps) < 1e-6) speedMps = 0.0
        return speedMps
    }

    /**
     * 外部强制把形象放到某点（出舱落地 / 重进地表时用）。
     *
     * 与 [advance] 不同：这是一次**摆位**，调用方必须先确认真实世界也摆到了同一处
     * （地表世界锚定），否则会出现"形象在别处、脚下没有地"。
     */
    fun resetAvatar(newGround: HorizontalPoint, yawRadians: Float = 0f) {
        avatarGround = newGround
        avatarYawRadians = yawRadians
        speedMps = 0.0
        wasAiming = false
        aimAnchor = newGround
        cachedAim = null
        // 摆位不是"走路"：不清的话下一帧会把这一整段跳当成人一步迈过去的位移
        headMotion.reset()
    }

    private fun sanitizedDelta(seconds: Double): Double {
        if (!seconds.isFinite() || seconds <= 0.0) return 0.0
        // 单帧上限 0.2 s：切 Stage / 后台恢复后的长帧不该让形象"瞬移"一大段
        return seconds.coerceAtMost(MAX_STEP_SECONDS)
    }

    companion object {
        /** 身体走的基准速度（米/秒）：`Walk` 片段的基准步速。 */
        const val WALK_SPEED_MPS: Double = 1.4

        /** 推杆过 [RUN_STICK_THRESHOLD] 时的速度（米/秒）：`Run` 片段的基准步速。 */
        const val RUN_SPEED_MPS: Double = 3.2

        /** 走 / 跑的分界推杆量（0…1）。 */
        const val RUN_STICK_THRESHOLD: Float = 0.85f

        /** 速度斜坡的加速度（米/秒²）：0.23 s 从静止到走速，不会滑步。 */
        const val ACCEL_MPS2: Double = 6.0

        /**
         * 松杆对齐时允许的玩家离房间中心距离（米），**只对 `enforceRoomCenterLimit = true` 成立**。
         *
         * 1.2 m：真实房间 2–4 m，超过一半半径就说明玩家快贴墙了；
         * 此时允许对齐会把世界挪到"人站在墙里"的位置（设计 §2.3.3 的舒适度项）。
         * 出舱地表没有墙，Stage 侧关掉这条限制（`SurfaceWorldRig`）。
         */
        const val ROOM_CENTER_MAX_OFFSET_M: Double = 1.2

        /** 单帧时长上限（秒）：挡住切 Stage / 后台恢复后的长帧。 */
        const val MAX_STEP_SECONDS: Double = 0.2

        /** 推杆量变化超过它才重新锚定落点（0…1）：滤掉摇杆噪声，避免"帧帧重锚 = 一直走"。 */
        const val AIM_MAGNITUDE_EPS: Float = 0.10f

        /** 推杆方位变化超过它才重新锚定落点（弧度）：约 3°，小于头部自然晃动幅度的一半。 */
        const val AIM_YAW_EPS_RADIANS: Float = 0.0524f

        /** 2π（弧度）：最短夹角换算用。 */
        private const val TWO_PI_RADIANS: Float = (2.0 * kotlin.math.PI).toFloat()

        /** π（弧度）：最短夹角换算用。 */
        private const val PI_RADIANS: Float = kotlin.math.PI.toFloat()
    }
}
