package com.spacetraveler.hud.adapter

import android.util.Log
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.interaction.ClickKind
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.rotateVector
import com.spacetraveler.platform.toVec3

/**
 * 手柄射线的**适配层**（唯一 import `com.pico.spatial.tracking.controller.*` 的地方）。
 *
 * ## 为什么需要它
 *
 * 用户 2026-11-03：「面板需要增加手柄点击交互」。注视（头朝向）与手柄射线都是
 * "一条指向"，命中判定只认 [HudPointer]（见 `hud/HudDeckInput.kt`），
 * 所以这里只做一件事：**把右手柄的位姿翻译成一条射线**，业务侧不碰 SDK。
 *
 * ## 平台事实（不要当成已验证）
 *
 * | 项 | 实测/文档 | 档位 |
 * | --- | --- | --- |
 * | `ControllerTrackingProvider()` 可构造、`start()` 成功 | KB 06 §6（模拟器） | 模拟器已验证 |
 * | `latestData.left` 有值 | 模拟器恒为 `null`（KB C15） | 模拟器已验证（为 null） |
 * | `latestData.right` 有值 | 模拟器给的是**静态占位位姿**（KB C37），角度固定、不随输入变化 | 模拟器已验证 |
 * | 扳机事件在 `right` 非空时是否有载荷 | 未测 | **未验证** |
 * | 真机上右手柄位姿 / 扳机可用 | 未实测 | **未验证** |
 *
 * 所以模拟器里这个适配层**会**返回一条射线，但方向永远指向同一个方位（≈ +38° / −12°）：
 * 「手柄优先」的产品逻辑在其中会一直压过注视，验注视要走 `hud pointer gaze` 调试开关。
 * 真机拿不到位姿时才退回注视（这条 `null` 分支模拟器走不到，只能单测）。
 *
 * ## 坐标系
 *
 * 手柄 `position` 按 Stage 坐标（米）解释；`rotation` 是"手柄局部 → 世界"的四元数，
 * 局部 **−Z** 是射线方向（与头显同一约定，见 `HmdPoseSource`）。
 *
 * ## 扳机与握持
 *
 * 扳机按下会被记成一次"待消费的点击"（[consumeTriggerClick]），由组合根每帧取一次。
 * 这次点击**带有效期**：没人认领就作废，不会被后来的一次指向"捡起来"执行。
 * 握持键的**按下 / 松开**各记一次"待消费的边沿"（[consumeGripEdge]），同样由组合根消费。
 * 为什么不在适配层直接触发业务：回调线程不确定，业务状态只在帧循环里改（单一所有者）。
 *
 * 握持的语义（BUG-0022）：中央球是"把手"，**按住握持才拖、松开握持就放手**。
 * 在握持边沿到达之前 [gripHeld] 恒为 `false`，业务侧必须把"从没收到过握持事件"
 * 当成"这个输入源没有握持能力"（模拟器就是这种情况，KB 05 C37），
 * 否则"松握持 = 放手"会在第一帧就把每一次抓取都放掉。
 */
class ControllerRaySource {

    /** 平台的手柄追踪提供者。只在 [start] 成功后读数据。 */
    private val provider = ControllerTrackingProvider()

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

    /**
     * 这次未消费的扳机按下发生在什么时候（`System.nanoTime()` 换算成秒）。
     *
     * 为什么需要它：扳机不是"按了就必须有人响应"的事件，而是**本帧的意图**。
     * 如果一次按下当时没有消费者（例如收起态下玩家并没指向 HUD），它就该过期作废，
     * 而不是留在队列里等玩家几秒后恰好指到 HUD 时才突然生效。
     * 口径见 `docs/changes/2026-11-13-hud-trigger-claim.md`。
     */
    @Volatile private var triggerClickAtSeconds = 0.0

    /**
     * 这次未消费点击的**交互源类型**（平台口径）。
     *
     * 为什么必须带类型：产品对点击源有白名单（`InputSourceSwitch` 只放行
     * 眼手协同 / 近场直接捏合 / 指尖戳），而手柄扳机（`RAY_PINCH`）默认不在里面。
     * 之前自建手势（真实手部捏合）也写进同一个槽却不带类型，消费侧只能按
     * `RAY_PINCH` 判 ⇒ **一捏合就被白名单拒掉**，表现为"捏合多次无反应"
     * （2026-12-09 真机：5 次捏合 → 5 行「手柄扳机被源开关拒绝」，零动作）。
     *
     * 写侧语义：真实手柄扳机回调写 [ClickKind.RAY_PINCH]；手部捏合注入写
     * [ClickKind.DIRECT_PINCH]；调试注入写 [ClickKind.GAZE_PINCH]（与
     * `InputSourceSwitch` 注释里"调试注入用 GAZE_PINCH"的约定一致）。
     */
    @Volatile private var triggerClickKind: ClickKind = ClickKind.RAY_PINCH

    /**
     * 握持键当前是否按住；由回调写、由 [gripHeld] 读。
     *
     * 只在**收到过握持事件之后**才有意义（见 [gripSignalSeen]）：模拟器根本不派发握持事件，
     * 此时它恒为 `false`，业务侧必须读 [gripSignalSeen] 来区分"没按住"与"没有这个输入"。
     */
    @Volatile private var gripHeldNow = false

    /** 是否收到过任何一次握持事件（= 这个输入源有握持能力）。 */
    @Volatile private var gripSignalSeen = false

    /**
     * 右手扳机当前是否按住；由回调写、由 [triggerHeld] 读。
     *
     * 与 [triggerClickPending] 不同：那个只记"按下"这一次点击，这个是持续状态。
     * 回调在按下与松开时都会派发，所以可以直接当拖动会话的开关。
     */
    @Volatile private var rightTriggerHeldNow = false

    /**
     * **左手**握持键当前是否按住。
     *
     * 与 [gripHeldNow] 分开：双手捏合需要两只手各自的握持状态，而模拟器恒不返回左手
     * （KB C15）—— 此时它永远是 `false`，双手手势自然退化成单手 / 不生效。
     */
    @Volatile private var leftGripHeldNow = false

    /** 扳机动作监听器；`stop()` 时要用同一个实例摘掉。 */
    private val actionListener =
        object : ControllerTrackingProvider.ControllerActionListener {
            override fun onControllerAction(data: ControllerActionData) {
                val right = data.right
                if (right?.triggerPressed == true) {
                    // 先记时刻再置标志：读方看到 true 时时间戳一定已经写好（都是 volatile 写）
                    noteOverwriteIfPending()
                    triggerClickKind = ClickKind.RAY_PINCH
                    triggerClickAtSeconds = System.nanoTime() * NANOS_TO_SECONDS
                    triggerClickPending = true
                }
                // 握持是"按住才拖"的会话开关（BUG-0022）：按下与松开都要记，不能只记按下
                right?.let { action ->
                    gripHeldNow = action.gripPressed
                    rightTriggerHeldNow = action.triggerPressed
                    gripSignalSeen = true
                }
                // 左手单独记：双手捏合要用两只手各自的握持状态（模拟器恒为 null，KB C15）
                data.left?.let { action ->
                    leftGripHeldNow = action.gripPressed
                    gripSignalSeen = true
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
                started = true
                provider.addControllerActionListener(actionListener)
                Log.i(TAG_CTRL_RAY, "CTRL-RAY: start=$result state=${provider.state}")
                true
            }
            .onFailure { Log.w(TAG_CTRL_RAY, "CTRL-RAY: 启动失败 -> ${it.javaClass.name}: ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 读一次右手柄射线。
     *
     * @return 射线（起点 = 手柄位置、方向 = 手柄前向）；没启动、平台没给数据或位姿退化时返回 `null`。
     *   注意模拟器会返回一条**静态**射线（KB C37），所以"能拿到"不等于"玩家在动"。
     */
    fun currentRay(): HudPointer? {
        if (!started) return null
        val data = runCatching { provider.latestData }.getOrNull() ?: return null
        val pose = data.right ?: return null
        val originM = pose.position.toVec3()
        val directionWorld: Vector3 = rotateVector(pose.rotation, LOCAL_FORWARD)
        val direction = directionWorld.toVec3().normalized()
        if (direction == Vec3.ZERO) return null
        if (!loggedFirstPose) {
            loggedFirstPose = true
            Log.i(
                TAG_CTRL_RAY,
                "CTRL-RAY: 右手 起点=${originM.describe()} 方向=${direction.describe()}（按 Stage 坐标解释）",
            )
        }
        return HudPointer(originM = originM, direction = direction)
    }

    /**
     * 读**双手**的位姿与握持状态（星图手势用）。
     *
     * 与 [currentRay] 的区别：那个只给右手的一条射线（HUD 指向），这个给两只手的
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
    fun currentHandPoses(): List<ControllerHandPose> {
        if (!started) return emptyList()
        val data = runCatching { provider.latestData }.getOrNull() ?: return emptyList()
        val hands = ArrayList<ControllerHandPose>(2)
        data.right?.let {
            hands += handPoseOf(ControllerHandPose.Hand.RIGHT, it.position, it.rotation, gripHeldNow)
        }
        data.left?.let {
            hands += handPoseOf(ControllerHandPose.Hand.LEFT, it.position, it.rotation, leftGripHeldNow)
        }
        return hands
    }

    /** 一只手的 SDK 位姿 → 项目自己的 [ControllerHandPose]（Stage 坐标，米）。 */
    private fun handPoseOf(
        hand: ControllerHandPose.Hand,
        position: Vector3,
        rotation: Quat,
        gripHeld: Boolean,
    ): ControllerHandPose {
        val forward = rotateVector(rotation, LOCAL_FORWARD).toVec3().normalized()
        val up = rotateVector(rotation, LOCAL_UP).toVec3().normalized()
        return ControllerHandPose(
            hand = hand,
            positionM = position.toVec3(),
            forward = forward,
            up = up,
            gripHeld = gripHeld,
        )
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
    fun gripHeld(): Boolean = gripHeldNow

    /**
     * 右手扳机**当前是否按住**（不是"点击"）。
     *
     * 与 [consumeTriggerClick] 的分工：点击是"本帧的意图"（HUD 用来展开 / 锁定），
     * 按住是"一段拖动会话"（望远镜支架屏的三块刻度需要持续按住滑）。
     * 直接从 SDK 最新数据读，不缓存：释放事件少一次回调也不会让拖动卡住。
     */
    fun triggerHeld(): Boolean = rightTriggerHeldNow

    /**
     * 这个输入源是否**真的**有握持能力（收到过任何一次握持事件）。
     *
     * 分开暴露的理由：`gripHeld() == false` 既可能是"玩家松开了"，也可能是"这个来源
     * 根本没有握持事件"（模拟器，KB 05 C37）。业务侧只有看到 `true` 才允许把
     * "松握持"当成放手信号，否则第一次抓球就会被立刻放掉。
     */
    fun gripSignalSeen(): Boolean = gripSignalSeen

    /** 停止追踪。**幂等**；不调用会一直占着追踪会话。 */
    fun stop() {
        if (!started) return
        started = false
        runCatching { provider.removeControllerActionListener(actionListener) }
        runCatching { provider.stop() }
            .onFailure { Log.w(TAG_CTRL_RAY, "CTRL-RAY: 停止失败 -> ${it.message}") }
    }
}

/** 手柄局部的射线方向（Stage 约定下 `−Z`；SDK 的 `Vector3.FORWARD` 是 `+Z`，别混）。 */
private val LOCAL_FORWARD = Vector3(0f, 0f, -1f)

/** 手柄局部的上方向（Stage 约定下 +Y），用来算手腕扭转。 */
private val LOCAL_UP = Vector3(0f, 1f, 0f)

/**
 * 一只手的位姿（Stage 坐标，米）+ 握持状态。**不含任何星图语义**。
 *
 * 放在 HUD 适配层而不是星图包：星图的手势判定是纯函数（`StarMapGesture`），
 * 组合根负责把"手柄"翻译成它认识的输入（`modular-decoupling.mdc` §四）。
 *
 * @param hand 左手 / 右手
 * @param positionM 手的位置（Stage 米）
 * @param forward 手的前向（单位向量）
 * @param up 手的上方向（单位向量）。与 [forward] 正交，用来算手腕扭转
 * @param gripHeld 握持键是否按住。**没收到过握持事件时为 `false`**（见 `gripSignalSeen`）
 */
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
