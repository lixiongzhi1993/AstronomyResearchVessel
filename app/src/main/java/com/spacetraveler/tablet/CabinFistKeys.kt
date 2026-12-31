package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureEvidence
import com.spacetraveler.avatar.gesture.HandGestureTracker
import com.spacetraveler.gesture.GripHold
import com.spacetraveler.gesture.HandGripSignal
import com.spacetraveler.gesture.HandGripSignalReader
import com.spacetraveler.gesture.HandPinchSignalReader
import com.spacetraveler.gesture.HoldState
import com.spacetraveler.gesture.PinchHold
import com.spacetraveler.interaction.resolveHandController
import com.spacetraveler.math.Vec3

/**
 * 舱内**抓握键**的每侧握拳状态（组合根只留一个 `val` 字段）。
 *
 * ## 为什么每侧一个去抖器
 *
 * 抓握规范只有一种手势：手保持握拳。望远镜是**双手**设备（左手 / 右手都能握镜筒、
 * 握支架屏），若全局只留一个布尔，就只能在"右手是拳"与"左手是拳"之间挑一个，
 * 另一只手必然退回平台强度（见 [`com.spacetraveler.interaction.GripKeySemantics`] 的注释）。
 *
 * 所以每只手一个 [HandGestureTracker]（进入 3 帧 / 退出 2 帧），两侧互不影响；
 * 剑指 / 捏合仍然只认**主手**（右手优先，只有一只手时按右手语义），
 * 因为那是单手势命令，不该被两只手各触发一次。
 *
 * ## 为什么单独一个类而不是几个字段塞进组合根
 *
 * `HostBudgetRules` 锁着组合根的可变字段数（375 → 373，本轮把两个状态搬到这里）。
 * 这几个量没有一个是"谁在装配世界层"的职责，搬出来之后还多了 JVM 用例的面。
 */
class CabinFistKeys(
    /** 秒级单调时钟（可注入：JVM 用例用假时钟推进，产品用 `System.nanoTime`）。 */
    private val clockSeconds: () -> Double = { System.nanoTime() * NANOS_TO_SECONDS },
) {

    /** 右手（主手）的握拳去抖器。 */
    private val rightTracker = HandGestureTracker()

    /** 左手的握拳去抖器；没有左手数据时恒为 [HandGesture.NONE]。 */
    private val leftTracker = HandGestureTracker()

    /**
     * 右手本帧是否稳定握拳（抓握键）。
     *
     * **按真实侧别命名**：只有左手时这里必须是 `false`，否则控制手会永远停在右手，
     * 左手抓不到任何东西（`isFist(HandSide.RIGHT)` 的语义就靠这条成立）。
     *
     * 带**双阈值滞回 + 丢帧容忍**（见 [GripHold]）：真机握拳会在 FIST 与手枪指向之间
     * 闪 50–250 ms，不保持就会"抓住 → 放开 → 再抓住"，推杆推一半被打断。
     */
    var rightFist: Boolean = false
        private set

    /**
     * 主手本帧是否稳定**捏合**（R13 驾驶组件跟手放置的确认手势）。
     *
     * 主手 = 右手；只有左手时按左手语义（与"单手势命令不能因为换手就丢掉"一致）。
     * 与 [rightFist] 一样是**去抖后**的语义：捏合上升沿当帧确认放置，
     * 抖动不能连着确认两次（那会放下两套三件套）。
     *
     * ## 2026-12-11 修正：两只手都算
     *
     * 真机实测玩家**两只手都用**（`both_hands`）。旧口径"只认右手"的直接后果是：
     * 右手在视野里、玩家用左手掐捏点唱片 → 这里恒 `false`，唱片机永远收不到捏合，
     * 观感就是"怎么捏都没反应"。现在 [primaryPinch] = **任意一侧**稳定捏合，
     * 位置由 [gestureHand] 给出（谁捏用谁的手），两只手各管一件事。
     */
    var primaryPinch: Boolean = false
        private set

    /** 右手本帧是否稳定捏合。 */
    var rightPinch: Boolean = false
        private set

    /** 左手本帧是否稳定捏合。 */
    var leftPinch: Boolean = false
        private set

    /** 本帧正在捏合的那只手；`null` = 两只手都没捏。 */
    var pinchSide: HandSide? = null
        private set

    /** 左手本帧是否稳定握拳（抓握键）；松手保持与右手同一口径。 */
    var leftFist: Boolean = false
        private set

    /**
     * 本帧的**控制手**：同一时刻只有这一只手的拳能驱动抓握（交接 §3.4 单手只能抓一件）。
     *
     * `null` = 两只手都没握拳。仲裁规则见 [resolveHandController]。
     */
    var controllerSide: HandSide? = null
        private set

    /** 本帧是否有可用的抓握键（= 控制手存在）。抓握类一律读它，不要读 `rightFist`。 */
    val controllerFist: Boolean
        get() = controllerSide != null

    /**
     * 本帧是否**发生了控制手接管**（另一只手抢走了抓握权）。
     *
     * 抓握状态机必须在这一帧松开：物体跟随的是"上一只手的掌心偏移"，
     * 换手后掌心位置差十几厘米，不松开就会看到物体瞬移一下再被重新抓住。
     */
    var controllerHandoff: Boolean = false
        private set

    /**
     * 抓握键（给抓握状态机用的那一个读数）= 有控制手 **且** 这一帧没有换手。
     *
     * 分开暴露 [controllerFist] 与 [controllerHandoff] 而不是在这里直接减掉换手，
     * 是为了让日志与调试读数能区分"没握拳"和"换手了"。
     */
    val grabKey: Boolean
        get() = controllerSide != null && !controllerHandoff

    /** 上一帧打过的日志状态（只在翻转时打，避免逐帧刷屏）。 */
    private var rightLogged: Boolean = false
    private var lastRight: HandFrame? = null
    private var lastLeft: HandFrame? = null
    private var musicSide: HandSide? = null

    /** 手追断流后 SDK 可能回退到手柄腕点。腕点不能充当手指松开或拖动位置。 */
    fun cabinFrames(frames: List<HandFrame>): List<HandFrame> =
        if (frames.firstOrNull()?.source == HandSource.CONTROLLER && (controllerFist || primaryPinch)) emptyList() else frames

    /** 松手帧也必须取原手，避免另一只手仍在视野时把丢手误读成放下唱片。 */
    fun musicHand(hands: List<HandFrame>, holding: Boolean): HandFrame? {
        if (holding) return gripFrames(hands).firstOrNull { it.side == musicSide }
        val hand = if (grabKey) grabHand(hands) else gestureHand(hands)
        musicSide = hand?.side
        return hand
    }

    /** 仅向抓握通道补齐短时缺帧，点击、剑指等通道不得消费历史帧。 */
    fun gripFrames(hands: List<HandFrame>): List<HandFrame> {
        var frames = hands
        lastRight?.let { if (hands.none { h -> h.side == HandSide.RIGHT }) frames = frames + it }
        lastLeft?.let { if (hands.none { h -> h.side == HandSide.LEFT }) frames = frames + it }
        return frames
    }

    // 平台捏合强度有时滞留在高位。明确握拳时禁止新捏合，已有捏合等拳形稳定再结束。
    private fun pinchState(
        previous: HoldState, frame: HandFrame?, raw: HandGesture, stable: HandGesture, now: Double,
    ): HoldState {
        if (raw == HandGesture.FIST && (!previous.held || stable == HandGesture.FIST)) return HoldState()
        val signal = HandPinchSignalReader.of(frame)
        val open = raw == HandGesture.OPEN_PALM && signal.tipToTipM >= PinchHold.GEOMETRY_EXIT_DISTANCE_M
        return PinchHold.next(previous, if (open) signal.copy(platformStrength = 0f) else signal, now).state
    }
    private var leftLogged: Boolean = false

    /**
     * 右手握拳的**持续状态**（双阈值滞回 + 丢帧容忍，见 [GripHold]）。
     *
     * 2026-12-11 之前这里是"松手保持截止时刻"（`rightHoldUntil`）：只兜住退出侧，
     * 进入侧仍是分类器的单阈值，抖一帧就是"根本没抓住"。
     */
    private var rightFistState: HoldState = HoldState()

    /** 左手握拳的持续状态（与右手同一口径）。 */
    private var leftFistState: HoldState = HoldState()

    /**
     * 右手的捏合持续状态（双阈值滞回 + 丢帧容忍，见 [PinchHold]）。
     *
     * 为什么不用 `HandGestureTracker` 的分类结果直接当捏合键：分类是**单阈值**的，
     * 真机上捏合比值会在 0.45 附近逐帧穿越，于是"捏住"会在帧间反复成立与失效。
     * 铃铛这类"捏着拖动"的东西一旦失效一帧就会掉回北极（2026-12-11 用户报）。
     */
    private var rightPinchState: HoldState = HoldState()

    /** 左手的捏合持续状态。 */
    private var leftPinchState: HoldState = HoldState()

    /**
     * 吃一帧手部数据。
     *
     * @param rightFrame 右手这一帧；`null` = 这一帧没有右手数据
     * @param leftFrame 左手这一帧；`null` = 这一帧没有左手数据
     * @return **主手**的稳定手势（剑指 / 捏合等单手势命令的消费者用这一个）。
     *   主手 = 右手，没有右手时退回到左手（与"只有一只手时按右手语义"一致）。
     */
    fun update(rightFrame: HandFrame?, leftFrame: HandFrame?, retaining: Boolean = true): HandGesture {
        if (rightFrame?.source == HandSource.CONTROLLER || leftFrame?.source == HandSource.CONTROLLER) {
            rightFist = (rightFrame?.gripAmount ?: 0f) >= .5f
            leftFist = (leftFrame?.gripAmount ?: 0f) >= .5f
            rightPinch = rightFrame?.controllerTrigger == true
            leftPinch = leftFrame?.controllerTrigger == true
            primaryPinch = rightPinch || leftPinch
            pinchSide = when {
                rightPinch -> HandSide.RIGHT
                leftPinch -> HandSide.LEFT
                else -> null
            }
            lastRight = rightFrame?.takeIf { rightFist }
            lastLeft = leftFrame?.takeIf { leftFist }
            val ownership = resolveHandController(previous = controllerSide, rightFist = rightFist,
                leftFist = leftFist, rightUsable = lastRight != null, leftUsable = lastLeft != null)
            controllerHandoff = ownership.handoff
            controllerSide = ownership.controller
            return when {
                primaryPinch -> HandGesture.PINCH
                controllerFist -> HandGesture.FIST
                else -> HandGesture.NONE
            }
        }
        val rightGesture = rightTracker.update(rightFrame)
        val leftGesture = leftTracker.update(leftFrame)
        // 主手手势：右优先；只有左手时退回左手（单手势命令不能因为换手就丢掉）
        val primaryGesture = if (rightFrame != null) rightGesture else leftGesture
        val now = clockSeconds()
        // 捏合：**每侧都认**（2026-12-11 修正，see `primaryPinch`）。旧口径只认主手，
        // 右手在视野里时左手掐捏永远不生效 —— 真机玩家是两只手一起用的。
        // 2026-12-11 二次修正：捏合不再直接用分类器的瞬时结果，改走 [PinchHold]
        // （双阈值滞回 + 200/300 ms 丢帧容忍）。单阈值会让"捏住拖动"每隔几帧掉一次。
        rightPinchState = pinchState(rightPinchState, rightFrame, rightTracker.evidence.gesture, rightGesture, now)
        leftPinchState = pinchState(leftPinchState, leftFrame, leftTracker.evidence.gesture, leftGesture, now)
        rightPinch = rightPinchState.held
        leftPinch = leftPinchState.held
        primaryPinch = rightPinch || leftPinch
        pinchSide =
            when {
                rightPinch -> HandSide.RIGHT
                leftPinch -> HandSide.LEFT
                else -> null
            }
        // 握拳：2026-12-11 起与捏合**同一套口径**（双阈值滞回 + 丢帧容忍，见 [GripHold]）。
        // 旧的"单阈值 + 0.25 s 松手保持"只兜住退出侧，进入侧抖一帧就根本没抓住。
        // 进入 / 保持看的是四指蜷起的**根数**（连续量），单帧二值只当进入的严格闸。
        // 同侧捏合成立时立刻挡掉握拳（同一次手势只允许一个语义）。
        rightFistState =
            GripHold
                .next(rightFistState, gripSignalOf(rightTracker.evidence, rightPinch), now)
                .state
        leftFistState =
            GripHold
                .next(leftFistState, gripSignalOf(leftTracker.evidence, leftPinch), now)
                .state
        // 宽限只用于续握。未占用物体时，残留的半拳和失踪帧不能发起新抓取。
        rightFist = rightFistState.held && (retaining || rightTracker.evidence.gesture == HandGesture.FIST)
        leftFist = leftFistState.held && (retaining || leftTracker.evidence.gesture == HandGesture.FIST)
        lastRight = if (rightFist) rightFrame ?: lastRight else null
        lastLeft = if (leftFist) leftFrame ?: lastLeft else null
        // 每侧按**真实侧别**判断握拳：只有左手时 `rightFist` 必须是 false，
        // 不能算成"右手握着"（否则控制手会永远停在右手，左手抓不到任何东西）。
        val ownership =
            resolveHandController(
                previous = controllerSide,
                rightFist = rightFist,
                leftFist = leftFist,
                rightUsable = lastRight != null,
                leftUsable = lastLeft != null,
            )
        if (ownership.handoff) Log.i(TAG_CABIN_FIST, "CABIN-HAND: ${ownership.reason}")
        controllerHandoff = ownership.handoff
        controllerSide = ownership.controller
        logEdge(side = HandSide.RIGHT, held = rightFist, logged = rightLogged).let { rightLogged = it }
        logEdge(side = HandSide.LEFT, held = leftFist, logged = leftLogged).let { leftLogged = it }
        // 稳定捏合优先于分类器的瞬时结果：两边不一致时以 [PinchHold] 为准，
        // 否则"捏着拖动"会在 tracker 判 NEUTRAL 的那些帧里被调用方当成没捏。
        return if (primaryPinch) HandGesture.PINCH else primaryGesture
    }

    /**
     * 某一侧这一帧是否在握拳（抓握键）。
     *
     * @param side 哪只手
     * @return 该侧稳定握拳 = 抓握键按下
     */
    fun isFist(side: HandSide): Boolean = if (side == HandSide.LEFT) leftFist else rightFist

    /** 拖动只跟起手那侧。另一只手仍捏合时也不能接管。 */
    fun heldPinchPoint(side: HandSide, hands: List<HandFrame>): Vec3? {
        val held = if (side == HandSide.LEFT) leftPinch else rightPinch
        return if (held) hands.firstOrNull { it.side == side }?.pinchPointM else null
    }

    /**
     * 本帧的**抓握手**：控制手优先，没有控制手时退回右优先 / 唯一的那只手。
     *
     * 为什么放在这里而不是各抓握调用点：抓握手必须与 [controllerSide] 来自同一份仲裁，
     * 调用点自己挑手就会与"谁是控制手"漂移（换手后掌心取错手 = 判据差一只手）。
     * 换手当帧返回 `null`：物体跟随的是"上一只手的掌心偏移"，换手后掌心差十几厘米，
     * 不松开就会看到物体瞬移一下（下一帧重新建抓握偏移即可）。
     *
     * @param hands 本帧手部缓存（调用方一帧只采一次）
     * @return 参与抓握的手；换手帧 / 本帧没有手数据时为 `null`
     */
    fun grabHand(hands: List<HandFrame>): HandFrame? {
        if (controllerHandoff) return null
        if (controllerSide == HandSide.RIGHT) return lastRight
        if (controllerSide == HandSide.LEFT) return lastLeft
        return hands.firstOrNull { it.side == HandSide.RIGHT }
            ?: hands.firstOrNull()
    }

    /**
     * 本帧**正在做手势**的那只手：捏合优先，其次抓握控制手，最后右优先 / 唯一的那只。
     *
     * ## 为什么不能直接用 [grabHand]
     *
     * 两只手同时出现时，[grabHand] 的兜底是"右优先"。玩家用**左手**掐捏点唱片、
     * 右手垂在身侧时，`grabHand` 会把右手交出去，而 [primaryPinch] 说的是"有人捏了" ——
     * 于是判定点用了右手的位置、手势用了左手的标志，判定必然落空。
     * 捏合这类**由手形发起**的手势必须"谁捏用谁的手"。
     *
     * @param hands 本帧手部缓存（调用方一帧只采一次）
     * @return 该把手势对应的手；本帧没有手数据时为 `null`
     */
    fun gestureHand(hands: List<HandFrame>): HandFrame? {
        pinchSide?.let { side -> hands.firstOrNull { it.side == side }?.let { return it } }
        return grabHand(hands)
    }

    /** 手部追踪整段不可用 / 拆舞台：下一次必须重新连续确认。 */
    fun reset() {
        lastRight = null
        lastLeft = null
        musicSide = null
        rightTracker.reset()
        leftTracker.reset()
        rightFistState = HoldState()
        leftFistState = HoldState()
        rightPinchState = HoldState()
        leftPinchState = HoldState()
        rightFist = false
        leftFist = false
        primaryPinch = false
        rightPinch = false
        leftPinch = false
        pinchSide = null
        controllerSide = null
        controllerHandoff = false
        rightLogged = false
        leftLogged = false
    }

    /**
     * 握拳状态的边沿日志（验收判据：真机日志里必须能看到"握拳开始 / 结束"）。
     *
     * @return 记下来的新状态（调用方存回自己的字段）
     */
    private fun logEdge(side: HandSide, held: Boolean, logged: Boolean): Boolean {
        if (held == logged) return logged
        val sideName = if (side == HandSide.LEFT) "左手" else "右手"
        Log.i(
            TAG_CABIN_FIST,
            "CABIN-HAND: 握拳${if (held) "开始（抓握）" else "结束"} · $sideName",
        )
        return held
    }
}

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler`）。 */
private const val TAG_CABIN_FIST = "SpaceTraveler"

/**
 * 把某一侧这一帧的抓握证据转成 [GripHold] 要的连续量。
 *
 * 只在这一侧**没有**稳定捏合时才算握拳：同一次手形只允许一个语义，
 * 否则"捏着铃铛同时把推杆抓住"。
 *
 * @param evidence 该侧这一帧的证据（**没有手数据时为 `null`**）；`null` 交 [GripHold]
 *   按"这一帧没看到手"处理，由丢帧容忍决定要不要松手
 * @param pinchHeld 该侧这一帧是否稳定捏合
 * @return 给 [GripHold.next] 的信号；捏合成立时显式标记为被其它手势挡住
 */
private fun gripSignalOf(
    evidence: HandGestureEvidence,
    pinchHeld: Boolean,
): HandGripSignal {
    val base = HandGripSignalReader.of(evidence)
    return if (pinchHeld) base.copy(blockedByOtherGesture = true) else base
}
