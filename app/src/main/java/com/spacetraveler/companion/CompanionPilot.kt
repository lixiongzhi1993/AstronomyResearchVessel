package com.spacetraveler.companion

import com.spacetraveler.math.Vec3

/**
 * 一帧要写进实体层的东西（**纯数据**，调用方只需要照着写四元数 / 播片段 / 显隐）。
 *
 * @param positionM 鸟身位置（米，Stage）
 * @param yawRadians 面向（弧度，绕 +Y；**已含**悬停微动，不含资产朝向补偿）
 * @param clip 该播的片段
 * @param clipRate 片段播放速率（倍）
 * @param visibility 显隐程度 0–1：0 = 完全隐藏（不写显隐以外的任何东西也没关系）
 * @param settled 是否已到位停稳（给诊断日志与"能不能收翅"用）
 */
data class CompanionFrame(
    val positionM: Vec3,
    val yawRadians: Float,
    val clip: CompanionClip,
    val clipRate: Float,
    val visibility: Float,
    val settled: Boolean,
) {
    /** 是否应当显示（`visibility > 0`）。 */
    val visible: Boolean get() = visibility > 0.001f
}

/**
 * 蜂鸟的**行为编排**（纯 Kotlin，零 SDK）：模式 → 目标点 → 弹簧推进 → 片段。
 *
 * ## 为什么单独一层
 *
 * 运动学（[CompanionFlight] / [CompanionHover]）是"给定目标怎么飞"，本类回答
 * "这一帧的目标应该是哪"：跟谁、滞后多久、悬停还是栖停、什么时候淡入淡出。
 * 两层分开后，调手感（[CompanionSpec]）与调行为（本类）互不牵连，
 * 而且整条链路都能在 JVM 上跑 60 Hz 循环测（见 `CompanionPilotTest`）。
 *
 * ## 状态只有这几样
 *
 * 位置、速度、偏航、眼位滞后值、模式、模式切换后的秒数 —— 都在这里，
 * **唯一写者**是本类；适配层只读 [CompanionFrame]（`modular-decoupling.mdc` §三）。
 *
 * 外部目标可通过 [airspace] 绕过墙面、场景网格和舱内物体。途经绕行点时不收翅。
 *
 * @param initialMode 起始模式；默认 [CompanionMode.OFF]（不可见、停在待机位）
 */
class CompanionPilot(initialMode: CompanionMode = CompanionMode.OFF) {

    /** 当前模式（只能通过 [request] 改，便于记"切换时刻"）。 */
    var mode: CompanionMode = initialMode
        private set

    /** 自召唤以来的秒数（悬停微动的相位来源）。 */
    private var elapsedSeconds: Float = 0f

    /** 上一帧的位置与速度。 */
    private var motion: CompanionMotion = CompanionMotion.at(Vec3.ZERO)

    /** 当前偏航（弧度，绕 +Y）。 */
    private var yawRadians: Float = 0f

    /** 平滑后的眼位（跟头用）；`null` = 还没有第一帧 */
    private var laggedEyeM: Vec3? = null

    /** 模式切换后经过的秒数（淡入淡出用）。 */
    private var modeSeconds: Float = 0f

    /** 是否已经收到过第一帧（没有眼位之前什么都不算）。 */
    private var started: Boolean = false

    /** 是否被召唤过（没有它时"待机"必须是完全不可见，而不是淡出到一半）。 */
    private var summoned: Boolean = false

    /**
     * 一次性外部目标（飞向世界某点）；`null` = 目标仍按模式算。
     *
     * 这是「命令」与「运动学」之间的唯一接口：`过来` / `去那边` / `来吃饭`
     * 都只**设置一个点**，位移照样由 [CompanionFlight] 逐帧积分 —— 没有任何一处写坐标。
     */
    private var destinationM: Vec3? = null
    internal var airspace: CompanionAirspace? = null
    private var bend: Vec3? = null
    private var plannedEnd: Vec3? = null
    private var retrySeconds = 0f
    private var waitingForRoute = false

    private fun steer(space: CompanionAirspace, end: Vec3, dt: Float): CompanionMotion {
        val from = motion.positionM
        retrySeconds -= dt
        val previous = plannedEnd
        if (previous == null || end.distanceTo(previous) > .12f || retrySeconds <= 0f ||
            bend?.distanceTo(from)?.let { it < .06f } == true) {
            plannedEnd = end
            val via = space.via(from, end)
            waitingForRoute = via == null
            bend = via?.takeUnless { it == end }
            retrySeconds = .30f
        }
        if (waitingForRoute) return CompanionMotion.at(from)
        val next = CompanionFlight.step(motion, bend ?: end, dt.coerceAtMost(.05f))
        // 弹簧带有惯性，实际步进也要检查。玩家靠近或扫描更新时允许先脱离重叠。
        if (!space.clear(from, next.positionM) && !space.blocked(from)) {
            plannedEnd = null
            return CompanionMotion.at(from)
        }
        return next
    }

    /** 到位后是否该收翅栖停（落桌 / 落杆 / 落花）。 */
    private var destinationLanding: Boolean = false

    /** 到位时朝向的看点（栖停时看玩家 / 看花心）；`null` = 看玩家眼睛。 */
    private var destinationLookAtM: Vec3? = null

    /** 当前是否有外部目标（诊断 / 状态行用）。 */
    val hasDestination: Boolean get() = destinationM != null

    /** 外部目标是否要求"到位后收翅"。 */
    val destinationIsLanding: Boolean get() = destinationLanding

    /**
     * 给一个外部目标点（`过来` / `去那边` / `来吃饭` 共用）。
     *
     * @param pointM 目标点（米，Stage）
     * @param landing `true` = 到位后收翅栖停（落桌面 / 落杆 / 落花）
     * @param lookAtM 到位时的朝向看点；`null` = 看玩家
     */
    fun flyTo(pointM: Vec3, landing: Boolean, lookAtM: Vec3? = null) {
        destinationM = pointM
        destinationLanding = landing
        destinationLookAtM = lookAtM
        summoned = true
        if (mode == CompanionMode.OFF) modeSeconds = 0f
        mode = CompanionMode.LEAD
    }

    /** 清掉外部目标（回到按模式飞行）。 */
    fun clearDestination() {
        if (destinationM == null && !destinationLanding) return
        destinationM = null
        destinationLanding = false
        destinationLookAtM = null
        mode = CompanionMode.HOVER.takeIf { summoned } ?: CompanionMode.OFF
        modeSeconds = 0f
    }

    /**
     * 请求切换模式。
     *
     * 同模式重复请求**不重置**计时：每帧都调一次的调用方不会因此永远停在淡入的第 0 帧。
     *
     * @param next 新模式
     */
    fun request(next: CompanionMode) {
        if (next == mode) return
        mode = next
        modeSeconds = 0f
        // 切模式 = 放弃上一条"飞向某点"的临时任务：否则 `过来` 之后叫它栖停，
        // 它会继续飞到上一个目标（模式名对了、位置却在别处的典型形态）。
        destinationM = null
        destinationLanding = false
        destinationLookAtM = null
        if (next != CompanionMode.OFF) {
            elapsedSeconds = 0f
            summoned = true
        }
    }

    /**
     * 推进一帧。
     *
     * @param dtSeconds 帧间隔（秒）；≤ 0 时原样返回上一帧（暂停帧不该让鸟漂）
     * @param eyeM 玩家眼睛位置（米，Stage）
     * @param forward 视线前向（不必归一；退化时按 Stage 正前方）
     * @param up 世界上方向（通常 +Y；退化时按 +Y）
     * @return 这一帧要写进实体层的数据
     */
    fun advance(dtSeconds: Float, eyeM: Vec3, forward: Vec3, up: Vec3 = Vec3.UP): CompanionFrame {
        val unitForward = if (forward.lengthSquared() < 1e-6f) Vec3.FORWARD else forward.normalized()
        val unitUp = if (up.lengthSquared() < 1e-6f) Vec3.UP else up.normalized()
        if (!started) {
            // 第一帧：直接出现在待机位，避免从 Stage 原点（玩家脚下）飞上来
            motion = CompanionMotion.at(CompanionHover.parkPoint(eyeM, unitForward, unitUp))
            laggedEyeM = eyeM
            started = true
        }
        if (dtSeconds > 0f) {
            elapsedSeconds += dtSeconds
            modeSeconds += dtSeconds
            val lag = lagSecondsFor(mode)
            laggedEyeM = CompanionHover.smooth(laggedEyeM, eyeM, dtSeconds, lag)
        }
        val anchorEye = laggedEyeM ?: eyeM
        val rawTarget = destinationM ?: targetFor(mode, anchorEye, unitForward, unitUp)
        val target = CompanionFlight.keepOutOfHead(rawTarget, eyeM)
        val nextMotion =
            if (dtSeconds > 0f) {
                airspace?.let { steer(it, target, dtSeconds) }
                    ?: CompanionFlight.step(motion, target, dtSeconds)
            } else {
                motion
            }
        motion = nextMotion
        val settled = CompanionFlight.arrived(nextMotion, target) && airspace?.blocked(target) != true

        // 朝向：看得见的时候看玩家；看不见的时候朝视线前方（下次淡入时不用先转 180°）。
        // 有外部目标时额外两条：飞行中看速度方向（"飞行方向与鸟的朝向对应"），
        // 到位且给了看点（花心 / 落点）就看它 —— 落花上还在看玩家会像"侧着身子吸蜜"。
        val flying = nextMotion.velocityMps.length() >= CompanionSpec.HOVER_SPEED_THRESHOLD_MPS
        val desiredYaw =
            when {
                flying && destinationM != null ->
                    CompanionFlight.yawLookingAt(nextMotion.positionM, nextMotion.positionM + nextMotion.velocityMps)
                destinationM != null && (settled || !destinationLanding) ->
                    CompanionFlight.yawLookingAt(nextMotion.positionM, destinationLookAtM ?: eyeM)
                isActive() ->
                    CompanionFlight.yawLookingAt(nextMotion.positionM, eyeM) +
                        if (settled) CompanionHover.bobYaw(elapsedSeconds) else 0f
                else -> CompanionFlight.yawLookingAt(nextMotion.positionM, nextMotion.positionM + unitForward)
            }
        if (dtSeconds > 0f) {
            yawRadians = CompanionFlight.yawTowards(yawRadians, desiredYaw, dtSeconds)
        }

        // 抖动只在"停稳 + 看得见 + 非栖停"时叠：飞的时候再叠就是叠加噪声
        val landedOnDestination = destinationM != null && destinationLanding && settled
        val bob =
            if (settled && isActive() && mode != CompanionMode.PERCH && !landedOnDestination) {
                CompanionHover.bobOffset(elapsedSeconds, unitUp, CompanionHover.rightOf(unitForward, unitUp))
            } else {
                Vec3.ZERO
            }
        val clipMode =
            if (landedOnDestination) CompanionMode.PERCH else mode
        val choice = CompanionClips.forMotion(clipMode, nextMotion.velocityMps.length(), settled)
        return CompanionFrame(
            positionM = nextMotion.positionM + bob,
            yawRadians = yawRadians,
            clip = choice.clip,
            clipRate = choice.rate,
            visibility = visibility(),
            settled = settled,
        )
    }

    /** 模式是不是"在场"（看得见、可以说话）。 */
    fun isActive(): Boolean = mode != CompanionMode.OFF

    /** 跟头的时间常数：待机 / 栖停也跟，但更慢（不在玩家脸前抢注意力）。 */
    private fun lagSecondsFor(mode: CompanionMode): Float =
        when (mode) {
            CompanionMode.FOLLOW -> CompanionSpec.FOLLOW_LAG_SECONDS
            CompanionMode.OFF, CompanionMode.PERCH -> CompanionSpec.HOVER_LAG_SECONDS * 2f
            CompanionMode.HOVER, CompanionMode.LEAD -> CompanionSpec.HOVER_LAG_SECONDS
        }

    /** 按模式算目标点（未做头部禁区推出）。 */
    private fun targetFor(mode: CompanionMode, eyeM: Vec3, forward: Vec3, up: Vec3): Vec3 =
        when (mode) {
            CompanionMode.HOVER, CompanionMode.FOLLOW ->
                CompanionHover.hoverPoint(eyeM, forward, up)
            CompanionMode.LEAD ->
                CompanionHover.hoverPoint(eyeM, forward, up) +
                    forward * CompanionSpec.LEAD_EXTRA_FORWARD_M
            // 本轮没有固定栖点：栖停与待机同点，只是栖停时可见、播收翅
            CompanionMode.PERCH, CompanionMode.OFF ->
                CompanionHover.parkPoint(eyeM, forward, up)
        }

    /** 显隐程度：在场时淡入、收起时先淡出再隐藏；从没被召唤过时恒为 0。 */
    private fun visibility(): Float =
        when {
            !summoned -> 0f
            isActive() -> CompanionFlight.smoothAlpha(modeSeconds, CompanionSpec.FADE_SECONDS)
            else -> 1f - CompanionFlight.smoothAlpha(modeSeconds, CompanionSpec.HIDE_DELAY_SECONDS)
        }
}
