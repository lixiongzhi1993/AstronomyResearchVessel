package com.spacetraveler.hud.adapter

import android.util.Log
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.interaction.ClickKind
import com.spacetraveler.interaction.ControllerActions
import com.spacetraveler.interaction.PadFrame
import com.spacetraveler.interaction.PadReading
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.math.Vec3

/**
 * 从 PSP 接收双手动作，和 HandPoseSource 选出的同帧腕部位姿合并。
 * 只认有动作、有追踪的手柄，裸模拟器静止占位位姿不能抢走眼动。
 * 按下时锁存扳机边沿，保持握持电平。主线程在 sample 选定交互手后再分发。
 * 位置、射线在本类内保留 Stage 坐标，组合根统一换算到房间。
 */
class ControllerRaySource {

    /** 平台的手柄追踪提供者。只在 [start] 成功后读数据。 */
    internal val provider = ControllerTrackingProvider()

    /** 是否已启动；`stop()` 之后置回 false，可重复启动。 */
    private var started = false

    /** 是否打过"首次拿到手柄位姿"的日志（只打一次，避免逐帧刷屏）。 */
    private var loggedFirstPose = false

    /** 扳机是否处于"按下未消费"状态；由回调写、由 [consumeTriggerClick] 读并清。 */
    @Volatile private var triggerClickPending = false

    /**
     * 点击槽的**结局观测钩子**（诊断用；默认 `null` = 不观测）。
     *
     * 为什么放在这里而不是让计数类直接读字段：谁认领了这次点击、它有没有过期，
     * 只有这个类知道（字段是 `@Volatile` 私有）。产品侧的计数表只需要"发生了什么"，
     * 不需要认识这个类的内部状态 —— 组合根把两边接起来即可。
     */
    var outcomeObserver: ((TriggerClickOutcome, String) -> Unit)? = null

    /**
     * 当前帧序号；由 [beginFrame] 每帧 +1。
     *
     * 0 = 还没有人调过 [beginFrame]（例如播放器模块自己 new 的那一份），
     * 此时不启用"帧内有效"口径，保持旧的纯年龄判据。
     */
    private var frameSerial: Long = 0

    /**
     * 当前待消费点击是**哪一帧注入**的；-1 = 不是自建注入（真实扳机回调 / 无点击）。
     *
     * 2026-12-09（BUG-0326）：自建手势的点击在**帧首**注入，而 `ST/updateHud` 在**帧末**消费。
     * 重帧（星图 / 建窗 / 装望远镜，实测可到 1 s 以上）里，按墙钟年龄判 0.25 s 会把
     * 每一次帧内的点击都当成过期丢掉 —— 表现为"手势一开始好用，场景一重就失灵"。
     * 所以自建注入改为**帧内一律有效**：跨帧的陈旧点击由 [beginFrame] 清掉。
     */
    private var injectedFrame: Long = -1

    /** 未使用帧序号的场景保留点击的墙钟过期时间。 */
    @Volatile private var triggerClickAtSeconds = 0.0

    /** 手眼与手柄模式分别由 InputSourceSwitch.PRODUCT 和 CONTROLLERS 筛选。 */
    @Volatile private var triggerClickKind: ClickKind = ClickKind.RAY_PINCH

    private val actions = ControllerActions()
    internal val probe = ControllerProbe(actions)
    internal var pads = PadFrame()
        private set
    internal var switched = false
        private set

    private fun com.pico.spatial.tracking.controller.ControllerAction.reading(): PadReading {
        val stick = thumbstickValue
        return PadReading(
            stick?.x ?: 0f, stick?.y ?: 0f, aButtonPressed, triggerPressed, gripPressed,
            xPressed = xButtonPressed, yPressed = yButtonPressed, bPressed = bButtonPressed,
            stickPressed = thumbstickPressed, triggerValue = triggerValue,
        )
    }

    /** Stage 的 Y/B 重复返回只在有驾驶输入的短窗口内生效。 */
    internal fun mappedBackPending() = pads.flightEnabled && actions.mappedBackPending()

    /** 处于 VR 手柄操作时，B/Y 只交给游戏，保留真正的系统返回。 */
    internal fun gameBackPending() = pads.connected &&
        (pads.left?.yPressed == true || pads.right?.bPressed == true || actions.mappedBackPending())

    @Volatile private var lastNativeActionNs = 0L

    internal fun trackingStatus(): String {
        val t = lastNativeActionNs
        val ageMs = if (t == 0L) -1L else (System.nanoTime() - t) / 1_000_000
        return runCatching {
            "tracking=${provider.state}/${provider.supportState} actionAgeMs=$ageMs probe=${probe.enabled}"
        }.getOrDefault("tracking=unavailable")
    }

    private val actionListener =
        object : ControllerTrackingProvider.ControllerActionListener {
            override fun onControllerAction(data: ControllerActionData) {
                if (!probe.enabled) {
                    lastNativeActionNs = System.nanoTime()
                    actions.accept(data.left?.reading(), data.right?.reading())
                }
            }
        }

    /**
     * 启动手柄追踪。
     *
     * @return 是否启动成功；失败时 [currentRay] 恒为 `null`（调用方退回注视）
     */
    fun start(): Boolean {
        if (started) return true
        return runCatching {
                Log.i(TAG_CTRL_RAY, "CTRL-RAY: supportState=${provider.supportState}")
                val result = provider.start()
                provider.addControllerActionListener(actionListener)
                started = true
                Log.i(TAG_CTRL_RAY, "CTRL-RAY: start=$result state=${provider.state}")
                true
            }
            .onFailure { Log.w(TAG_CTRL_RAY, "CTRL-RAY: 启动失败 -> ${it.javaClass.name}: ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 读本帧交互手的射线。扳机或握持键的上升沿决定左右手。
     *
     * @return 射线（起点 = 手柄位置、方向 = 手柄前向）；没启动、平台没给数据或位姿退化时返回 `null`。
     *   注意模拟器会返回一条**静态**射线（KB C37），所以"能拿到"不等于"玩家在动"。
     */
    fun currentRay(): HudPointer? {
        val hand = framePoses.firstOrNull { (it.hand == ControllerHandPose.Hand.LEFT) == pads.fromLeft } ?: return null
        val originM = hand.positionM
        val direction = hand.forward
        if (direction == Vec3.ZERO) return null
        if (!loggedFirstPose) {
            loggedFirstPose = true
            Log.i(
                TAG_CTRL_RAY,
                "CTRL-RAY: ${hand.hand} 起点=${originM.describe()} 方向=${direction.describe()}（按 Stage 坐标解释）",
            )
        }
        return HudPointer(originM = originM, direction = direction)
    }

    /**
     * 读**双手**的位姿与握持状态（星图手势用）。
     *
     * [currentRay] 只返回交互手的射线。这里包含两只手的
     * 位置 + 朝向，因为"抓住三维物体拖拽 / 扭转 / 双手捏合"需要手在世界里的摆放。
     *
     * ## 平台事实
     *
     * 模拟器恒不返回左手（KB C15），右手是静态占位位姿（KB C37）⇒ 模拟器上
     * 拿到的列表永远只有右手、且不会动 ⇒ 手势链路在模拟器上**无法验证**，
     * 只能验"没有输入时不乱动"。真机待测。
     *
     * @return 有数据的那些手；未启动 / 平台没给数据时是空列表
     */
    fun currentHandPoses(): List<ControllerHandPose> = framePoses

    private var framePoses = emptyList<ControllerHandPose>()

    /** One authority decision per frame for wrists, buttons, ray and flight. Convert Stage exactly once at the host. */
    internal fun sample(frames: List<HandFrame>, inWindows: Boolean, gamepadMode: Boolean = false): List<HandFrame> {
        val simulated = probe.frames()
        val samples = simulated ?: frames
        val hands = samples.any { it.source != HandSource.CONTROLLER }
        val was = pads.connected
        val live = simulated != null || (!hands && samples.isNotEmpty() && started && runCatching {
            provider.state == DataProvider.State.STARTED && provider.supportState == DataProvider.SupportState.SUPPORTED
        }.getOrDefault(false))
        pads = actions.take(
            live && samples.any { it.side == HandSide.LEFT && it.wrist != null },
            live && samples.any { it.side == HandSide.RIGHT && it.wrist != null },
            hands, inWindows, holdProbe = simulated != null,
        )
        switched = pads.connected != was
        if (switched) {
            triggerClickPending = false
            Log.i(TAG_CTRL_RAY, "CTRL: source=" + if (pads.connected) "controllers" else "hands/idle")
        }
        val captured = inWindows && gamepadMode && pads.connected
        if (captured) triggerClickPending = false
        else if (pads.triggerDown) injectClick(ClickKind.RAY_PINCH)
        if (!pads.connected) {
            framePoses = emptyList()
            return if (hands) samples else emptyList()
        }
        val result = samples.mapNotNull { frame ->
            val input = (if (frame.side == HandSide.LEFT) pads.left else pads.right) ?: return@mapNotNull null
            frame.copy(gripAmount = if (!captured && input.grip) 1f else 0f, controllerTrigger = !captured && input.trigger)
        }
        framePoses = result.mapNotNull { frame ->
            val wrist = frame.wrist ?: return@mapNotNull null
            ControllerHandPose(
                if (frame.side == HandSide.LEFT) ControllerHandPose.Hand.LEFT else ControllerHandPose.Hand.RIGHT,
                wrist.positionM, wrist.rotation.rotate(Vec3.FORWARD).normalized(), wrist.rotation.rotate(Vec3.UP).normalized(),
                frame.gripAmount >= .5f,
            )
        }
        return result
    }

    /**
     * 帧首调用一次：推进帧序号，并清掉**上一帧注入、没人认领**的点击。
     *
     * 清掉是必须的：自建注入的点击只在"为它排队的那一帧"有意义（`ST/updateHud` 在帧末消费）。
     * 留到下一帧就等于"玩家几秒前的捏合现在才生效"，即幽灵点击。
     */
    fun beginFrame() {
        frameSerial += 1
        if (!triggerClickPending) return
        // 跨帧的自建点击在这里作废；判定口径与消费侧共用同一个纯函数。
        val lifetime =
            triggerClickLifetime(
                hasClick = true,
                injectedFrame = injectedFrame,
                currentFrame = frameSerial,
                ageSeconds = 0.0,
                maxAgeSeconds = TRIGGER_CLICK_MAX_AGE_SECONDS,
            )
        if (lifetime != TriggerClickLifetime.EXPIRE) return
        triggerClickPending = false
        injectedFrame = -1
        outcomeObserver?.invoke(TriggerClickOutcome.EXPIRED, UNNAMED_CLAIM)
    }
    /**
     * 调试注入一次"扳机点击"（`hud click`）。
     *
     * ## 为什么需要
     *
     * 模拟器**不派发扳机**（`hud item` 的说明与 KB C37 都写过），所以产品的点击链路
     * （hud-4 行点击、行缝宽容点击、布置确认）在模拟器上原本没有任何入口，
     * 只能靠调试指令直接改状态 —— 那验不到"点击 → 判定"这一段。
     *
     * 这里只写"有一次待消费的按下"，与真实回调写的是同一对字段，
     * 所以消费侧（`consumeTriggerClickKind`）走的是**完全同一条**产品路径。
     * 顺序与回调一致：先写类型与时刻、再置标志（读方看到 `true` 时前两者一定已写好）。
     *
     * @param kind 这次点击申报的交互源类型。默认 `RAY_PINCH`（真的是扳机）；
     *   手部捏合应传 [ClickKind.DIRECT_PINCH]，调试通道传 [ClickKind.GAZE_PINCH]
     *   —— 白名单按类型判，申报错了就会被当成"被关闭的源"丢掉
     */
    fun injectClick(kind: ClickKind = ClickKind.RAY_PINCH) {
        noteOverwriteIfPending()
        triggerClickKind = kind
        triggerClickAtSeconds = System.nanoTime() * NANOS_TO_SECONDS
        // 只有帧循环真的在推进时才启用"帧内有效"口径（见 [injectedFrame]）；
        // 独立使用这个类的模块（例如播放器）保持旧的纯年龄判据。
        injectedFrame = if (frameSerial > 0L) frameSerial else -1
        triggerClickPending = true
        outcomeObserver?.invoke(TriggerClickOutcome.INJECTED, UNNAMED_CLAIM)
    }

    /**
     * 槽里已有未消费点击、且马上要被新点击覆盖时记一笔（`OVERWRITTEN`）。
     *
     * 深度 1 槽是刻意的（输入缓冲的通行结论：同一动作连按用 last-writer-wins），
     * 但"覆盖"必须留下证据 —— 否则"连捏两下只生效一次"在计数表里看起来像没发生。
     * 只观测、不改行为：[triggerClickPending] 由调用方随后照常置 `true`。
     */
    private fun noteOverwriteIfPending() {
        if (triggerClickPending) {
            outcomeObserver?.invoke(TriggerClickOutcome.OVERWRITTEN, UNNAMED_CLAIM)
        }
    }

    /**
     * 取走一次点击并给出它的**交互源类型**（读后清）。
     *
     * 消费侧必须按类型过 [com.spacetraveler.interaction.InputSourceSwitch]：
     * 白名单是对"平台派发的哪一种交互"的产品口径，自建输入（手部捏合 / 调试注入）
     * 也要如实申报自己属于哪一类，否则会被当成手柄扳机一起拒掉。
     *
     * @param maxAgeSeconds 允许的最长滞留时间（秒），见 [consumeTriggerClick]
     * @param claim 谁会认领这一下（诊断标签；同一帧里可能有多个消费者竞争，标签决定归因）
     * @return 点击的类型；没有点击 / 已过期时为 `null`
     */
    fun consumeTriggerClickKind(
        maxAgeSeconds: Double = TRIGGER_CLICK_MAX_AGE_SECONDS,
        claim: String = UNNAMED_CLAIM,
    ): ClickKind? {
        if (!triggerClickPending) return null
        val ageSeconds = System.nanoTime() * NANOS_TO_SECONDS - triggerClickAtSeconds
        val lifetime =
            triggerClickLifetime(
                hasClick = true,
                injectedFrame = injectedFrame,
                currentFrame = frameSerial,
                ageSeconds = ageSeconds,
                maxAgeSeconds = maxAgeSeconds,
            )
        triggerClickPending = false
        injectedFrame = -1
        when (lifetime) {
            TriggerClickLifetime.NONE,
            TriggerClickLifetime.EXPIRE -> {
                outcomeObserver?.invoke(TriggerClickOutcome.EXPIRED, claim)
                return null
            }
            // 本帧注入、但帧太长已经超过墙钟年龄：按帧内口径仍然有效（旧口径会丢）。
            TriggerClickLifetime.LATE_ACCEPT ->
                outcomeObserver?.invoke(TriggerClickOutcome.LATE_ACCEPTED, claim)
            TriggerClickLifetime.ACCEPT -> Unit
        }
        outcomeObserver?.invoke(TriggerClickOutcome.CLAIMED, claim)
        return triggerClickKind
    }

    /**
     * 取走一次扳机点击（读后清）。
     *
     * ## 为什么要过期
     *
     * 扳机按下的语义是"**现在**要做什么"，不是"队列里攒着一件事"。没人在按下的那一帧
     * 认领它，就说明这次按下不属于任何功能（例如收起态下玩家并没有指向 HUD），
     * 此时应当作废。否则它会一直挂着，等玩家十几秒后指到 HUD 才突然展开面板 —— 看起来
     * 像"面板自己跳出来"。
     *
     * 过期判定放在读侧而不是写侧，是因为写侧（SDK 回调线程）不知道业务帧的节奏；
     * 读侧每帧调一次，顺手把旧点击清掉，代价是 O(1)。
     *
     * 口径见 `docs/changes/2026-11-13-hud-trigger-claim.md`。
     *
     * @param maxAgeSeconds 允许的最长滞留时间（秒）。默认 [TRIGGER_CLICK_MAX_AGE_SECONDS]，
     *   约等于"同一次扣扳机动作"的时长上界；大于它的一律当作过期、直接丢弃
     * @return 自上次调用以来是否按过扳机**且**这次按下还没过期
     */
    fun consumeTriggerClick(
        maxAgeSeconds: Double = TRIGGER_CLICK_MAX_AGE_SECONDS,
        claim: String = UNNAMED_CLAIM,
    ): Boolean = consumeTriggerClickKind(maxAgeSeconds, claim) != null

    /**
     * 握持键当前是否按住。
     *
     * @return `true` = 按住；没有握持输入（模拟器 / 从未收到握持事件）时恒为 `false`
     */
    fun gripHeld(): Boolean = pads.aiming?.grip == true

    /**
     * 交互手的扳机电平供拖动使用，点击另由 [consumeTriggerClick] 只消费一次。
     */
    fun triggerHeld(): Boolean = pads.aiming?.trigger == true

    /** 有对应动作和腕位姿才接受松握持。 */
    fun gripSignalSeen(): Boolean = pads.connected

    /** 停止追踪。**幂等**；不调用会一直占着追踪会话。 */
    fun stop() {
        lastNativeActionNs = 0L
        actions.reset()
        pads = PadFrame()
        framePoses = emptyList()
        triggerClickPending = false
        if (!started) return
        started = false
        runCatching { provider.removeControllerActionListener(actionListener) }
        runCatching { provider.stop() }
            .onFailure { Log.w(TAG_CTRL_RAY, "CTRL-RAY: 停止失败 -> ${it.message}") }
    }
}

/** 手柄局部的射线方向（Stage 约定下 `−Z`；SDK 的 `Vector3.FORWARD` 是 `+Z`，别混）。 */
data class ControllerHandPose(
    val hand: Hand,
    val positionM: Vec3,
    val forward: Vec3,
    val up: Vec3,
    val gripHeld: Boolean,
) {

    /** 哪只手。 */
    enum class Hand { LEFT, RIGHT }
}

/**
 * 点击槽的一次结局（只用于诊断计数，不改变任何行为）。
 *
 * @property INJECTED 自建输入（手部捏合 / 调试注入）写进通道
 * @property CLAIMED 被某个消费者取走
 * @property EXPIRED 没人认领就过期（跨帧陈货，或真实扳机超过 0.25 s）
 * @property LATE_ACCEPTED 本帧内已超过年龄上限，但按帧内口径仍然有效（旧口径会丢）
 * @property OVERWRITTEN 槽里还没人认领的旧点击被新点击顶掉（深度 1 槽的固有代价，记账用）
 */
enum class TriggerClickOutcome {
    INJECTED,
    CLAIMED,
    EXPIRED,
    LATE_ACCEPTED,
    OVERWRITTEN,
}

/** 没标注认领者的点击（过期 / 注入两个阶段不需要标签）。 */
private const val UNNAMED_CLAIM = "未标注"

/** 纳秒 → 秒。手柄回调给的时刻与业务帧同一时钟（`System.nanoTime()`），不需要再校正。 */
private const val NANOS_TO_SECONDS = 1e-9

/**
 * 一次未认领的扳机点击最多滞留多久（秒）。
 *
 * 0.25 s ≈ 60 Hz 下 15 帧、72 Hz 下 18 帧：足够让同一帧链路上的多个消费者依次尝试认领
 * （输入注入、调试开关、业务逻辑），又短到"玩家先按、几秒后才指到 HUD"不会被当成同一次操作。
 * 调大 → 更容易出现"没指就按、指上了才炸"的幽灵点击；调小 → 高延迟设备上点击被吞。
 */
private const val TRIGGER_CLICK_MAX_AGE_SECONDS = 0.25

private const val TAG_CTRL_RAY = "SpaceTraveler"
