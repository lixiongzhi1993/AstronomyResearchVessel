package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureTracker
import com.spacetraveler.interaction.resolveHandController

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
     * 带**松手保持**（见 [RELEASE_HOLD_SECONDS]）：真机握拳会在 FIST 与手枪指向之间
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
     */
    var primaryPinch: Boolean = false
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
    private var leftLogged: Boolean = false

    /**
     * 右手握拳的**保持截止时刻**（秒，同一时钟）：`now < rightHoldUntil` 视为仍握着。
     * 见 [RELEASE_HOLD_SECONDS]。
     */
    private var rightHoldUntil: Double = 0.0

    /** 左手握拳的保持截止时刻（秒）。 */
    private var leftHoldUntil: Double = 0.0

    /**
     * 吃一帧手部数据。
     *
     * @param rightFrame 右手这一帧；`null` = 这一帧没有右手数据
     * @param leftFrame 左手这一帧；`null` = 这一帧没有左手数据
     * @return **主手**的稳定手势（剑指 / 捏合等单手势命令的消费者用这一个）。
     *   主手 = 右手，没有右手时退回到左手（与"只有一只手时按右手语义"一致）。
     */
    fun update(rightFrame: HandFrame?, leftFrame: HandFrame?): HandGesture {
        val rightGesture = rightTracker.update(rightFrame)
        val leftGesture = leftTracker.update(leftFrame)
        // 主手手势：右优先；只有左手时退回左手（单手势命令不能因为换手就丢掉）
        val primaryGesture = if (rightFrame != null) rightGesture else leftGesture
        // 握拳带**松手保持**：真机握拳会在 FIST / 手枪指向之间闪（某根手指一帧判成 NEUTRAL），
        // 直接跟随会让推杆"推一半被放开、再抓住时起点重算"。按住时间而不是帧数：
        // 本机实测合成手帧只有 ~24 fps，按帧算会把 0.25 s 放大成 0.75 s。
        val now = clockSeconds()
        if (rightGesture == HandGesture.FIST) rightHoldUntil = now + RELEASE_HOLD_SECONDS
        if (leftGesture == HandGesture.FIST) leftHoldUntil = now + RELEASE_HOLD_SECONDS
        rightFist = now < rightHoldUntil
        leftFist = now < leftHoldUntil
        // 捏合只认主手（单手势命令），且必须与剑指互斥 —— 后者由调用方用
        // `cabinSword.suppressesPointer` 再筛一次，这里只报分类结果
        primaryPinch = primaryGesture == HandGesture.PINCH
        // 每侧按**真实侧别**判断握拳：只有左手时 `rightFist` 必须是 false，
        // 不能算成"右手握着"（否则控制手会永远停在右手，左手抓不到任何东西）。
        val ownership =
            resolveHandController(
                previous = controllerSide,
                rightFist = rightFist,
                leftFist = leftFist,
                rightUsable = rightFrame != null,
                leftUsable = leftFrame != null,
            )
        if (ownership.handoff) Log.i(TAG_CABIN_FIST, "CABIN-HAND: ${ownership.reason}")
        controllerHandoff = ownership.handoff
        controllerSide = ownership.controller
        logEdge(side = HandSide.RIGHT, held = rightFist, logged = rightLogged).let { rightLogged = it }
        logEdge(side = HandSide.LEFT, held = leftFist, logged = leftLogged).let { leftLogged = it }
        return primaryGesture
    }

    /**
     * 某一侧这一帧是否在握拳（抓握键）。
     *
     * @param side 哪只手
     * @return 该侧稳定握拳 = 抓握键按下
     */
    fun isFist(side: HandSide): Boolean = if (side == HandSide.LEFT) leftFist else rightFist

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
        return hands.firstOrNull { it.side == controllerSide }
            ?: hands.firstOrNull { it.side == HandSide.RIGHT }
            ?: hands.firstOrNull()
    }

    /** 手部追踪整段不可用 / 拆舞台：下一次必须重新连续确认。 */
    fun reset() {
        rightTracker.reset()
        leftTracker.reset()
        rightHoldUntil = 0.0
        leftHoldUntil = 0.0
        rightFist = false
        leftFist = false
        primaryPinch = false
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
 * 握拳松手前的**保持时长**（秒）。
 *
 * ## 为什么必须有（2026-12-09 真机）
 *
 * 真机的握拳在分类器上不是连续的：四指里任意一根一帧判成 NEUTRAL，手势就从 FIST
 * 掉成手枪指向 / 无手势，日志里 `握拳开始 → 握拳结束` 相隔 50–250 ms 反复出现
 * （`CABIN-GESTURE` 窗口：3 s 里 8 次握拳进入）。抓握键直接跟它走，后果是
 * `抓住 throttle.lever → 放开 → 抓住`：推杆推到一半输入清零、再抓时起点重算，
 * 玩家感受就是"推杆推不动 / 抓不牢"。
 *
 * ## 为什么用时间而不是帧数
 *
 * 本机实测**合成手帧只有约 24 fps**（`CABIN-GESTURE` 的 手帧计数 / 窗口秒数），
 * 18 帧会变成 0.75 s —— 松手明显发粘。0.25 s 与帧率无关，抖动窗口上界正好覆盖。
 */
private const val RELEASE_HOLD_SECONDS: Double = 0.25
