package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.hud.adapter.TriggerClickOutcome

/**
 * 舱内**手势 → 点击 → 认领**的计数表（纯计数，无 SDK、JVM 可测）。
 *
 * ## 为什么需要它（2026-12-09 用户实测）
 *
 * 用户报告：「做了很多手势操作，但大多数无效；一开始好用，很快就失灵」。
 * 这种描述可以被拆成**四种完全不同的故障**，而它们看起来一样（手捏了，没反应）：
 *
 * | 故障 | 本类里对应的读数 |
 * | --- | --- |
 * | 平台根本没给手（遮挡 / 暗光 / 追踪掉） | `framesEmpty` 涨、`framesWithHand` 不涨 |
 * | 平台给了手，但我们的分类器判不出捏合 | `systemPinchFrames` 涨、`rawPinchFrames` 不涨 |
 * | 判出了捏合，但被剑指互斥 / 排队吞掉 | 手势进入数涨、`injected` 不涨（`swordSuppressed` 涨） |
 * | 注入了点击，但没有消费者认领 / 认领后无目标 | `injected` 涨、`claimed` 不跟（`drops` 说明原因） |
 *
 * 所以这一份计数不是"性能指标"，而是**判据表**：每一档都能指到一个数，
 * 避免再用「感觉不灵敏」去猜根因（`first-principles.mdc` 要求结论能指到证据）。
 *
 * ## 口径
 *
 * - `frames*` / `*Frames` 按**采样次数**算（`sampleCabinHand` 一帧一次），不是墙钟；
 * - `injected` 与 `claimed` 是**同一次点击**的两个阶段，响应率 = `claimed / injected`；
 * - `drops` 里既有"认领后无目标"（点空白）也有"没人认领就过期"，两者对玩家都是"没反应"，
 *   但修法完全不同，所以必须分开记（键名就是原因）。
 *
 * ## 线程
 *
 * 只在帧循环（渲染线程）上调用，非线程安全。
 */
class CabinGestureStats {

    /** 采样到的帧数（`sampleCabinHand` 调用次数）。 */
    var sampledFrames: Int = 0
        private set

    /** 采样到至少一只手的帧数。 */
    var framesWithHand: Int = 0
        private set

    /** 采样结果为空（没有手 / 没有手柄）的帧数。 */
    var framesEmpty: Int = 0
        private set

    /**
     * 平台自报"正在捏合"的帧数（`HandFrame.gripAmount >= [SYSTEM_PINCH_THRESHOLD]`）。
     *
     * 手部追踪来源里 `gripAmount` 是平台给的捏合强度。它涨而 [rawPinchFrames] 不涨，
     * 说明**我们的几何判据**没判出来（阈值 / 关节缺失），不是平台没看到捏合。
     */
    var systemPinchFrames: Int = 0
        private set

    /** 我们的分类器判出原始捏合（未去抖）的帧数。 */
    var rawPinchFrames: Int = 0
        private set

    /** 稳定手势**进入**次数，按手势分（"做了多少次手势"就是它）。 */
    private val gestureEntries: MutableMap<HandGesture, Int> = LinkedHashMap()

    /** 当前稳定捏合已连续保持的帧数与历史最长值（查"捏合卡住不松开"）。 */
    private var pinchHoldFrames: Int = 0
    var longestPinchHoldFrames: Int = 0
        private set

    /** 因剑指互斥被压掉的捏合上升沿次数（"同一次手势只允许一个语义"）。 */
    var swordSuppressed: Int = 0
        private set

    /** 真正写进点击通道的次数（`flushHandClick` 的 `injectClick`）。 */
    var injected: Int = 0
        private set

    /** 有消费者取走点击的次数。 */
    var claimed: Int = 0
        private set

    /** 认领者分布（键 = 认领标签，值是次数）。 */
    private val claims: MutableMap<String, Int> = LinkedHashMap()

    /** 点击被丢掉的次数（键 = 原因）。 */
    var dropped: Int = 0
        private set
    private val drops: MutableMap<String, Int> = LinkedHashMap()

    /**
     * 本帧内已经超过点击年龄上限、但按**帧内有效**口径仍被接受的次数。
     *
     * 这一项是 2026-12-09 的实测判据：`ST/updateHud` 排在帧末，重帧（星图 / 建窗 / 装望远镜）
     * 超过 250 ms 时，帧首注入的点击会在同一帧里"超龄"。旧口径会把它们当过期丢掉，
     * 表现为"手势一开始好用、场景一重就失灵"。这一项涨 = 那条路径真的在丢点击。
     */
    var lateWithinFrame: Int = 0
        private set

    /** 平台自己派发的点击次数（眼追捏合 / 指尖戳，不经过我们的手部关节）。 */
    var platformTaps: Int = 0
        private set

    /** 平台点击里有实际动作的次数（其余是"点了空白"）。 */
    var platformTapActions: Int = 0
        private set

    /** 上一次周期日志输出的时刻（纳秒）；0 = 还没打过。 */
    private var lastTickNanos: Long = 0L

    /** 上一次周期日志输出时的累计注入 + 丢弃 + 手势进入数（判"这一窗口有没有活动"）。 */
    private var lastTickActivity: Int = 0

    /** 周期日志间隔（秒）。5 s 足够让真机测试时看清趋势，又不会把日志刷满。 */
    private val tickIntervalNanos: Long = (TICK_INTERVAL_SECONDS * 1_000_000_000.0).toLong()

    /**
     * 吃一次手部采样。
     *
     * @param frames 本帧采样结果；空列表 = 这一帧没有手
     */
    fun onHandSample(frames: List<HandFrame>) {
        sampledFrames += 1
        if (frames.isEmpty()) {
            framesEmpty += 1
            return
        }
        framesWithHand += 1
        val systemPinching =
            frames.any {
                it.source == HandSource.HAND_TRACKING && it.gripAmount >= SYSTEM_PINCH_THRESHOLD
            }
        if (systemPinching) systemPinchFrames += 1
    }

    /**
     * 吃一次**原始**手势（未去抖）。
     *
     * @param raw 本帧分类结果
     */
    fun onRawGesture(raw: HandGesture) {
        if (raw == HandGesture.PINCH) rawPinchFrames += 1
    }

    /**
     * 吃一次**稳定**手势（去抖后）；只在手势变化时记一次进入。
     *
     * @param stable 本帧稳定手势
     */
    fun onStableGesture(stable: HandGesture) {
        if (stable == lastStableGesture) {
            if (stable == HandGesture.PINCH) {
                pinchHoldFrames += 1
                if (pinchHoldFrames > longestPinchHoldFrames) longestPinchHoldFrames = pinchHoldFrames
                if (pinchHoldFrames == FROZEN_PINCH_WARN_FRAMES) {
                    Log.w(
                        TAG_CABIN_GESTURE,
                        "CABIN-GESTURE: 捏合已连续成立 $pinchHoldFrames 帧（约 " +
                            "${"%.1f".format(pinchHoldFrames * FRAME_SECONDS_ASSUMED)} s）—— " +
                            "若玩家早已松手，说明手部数据冻结 / 捏合未松开，后续上升沿都会被吃掉",
                    )
                }
            }
            return
        }
        lastStableGesture = stable
        pinchHoldFrames = if (stable == HandGesture.PINCH) 1 else 0
        // NONE 不是"一次操作"，不进表（否则每松开一次都算一次手势）
        if (stable != HandGesture.NONE) {
            gestureEntries[stable] = (gestureEntries[stable] ?: 0) + 1
        }
    }

    /** 记一次"捏合被剑指互斥压掉"。 */
    fun onSwordSuppressed() {
        swordSuppressed += 1
    }

    /** 记一次点击真正写进通道。 */
    fun onInject() {
        injected += 1
    }

    /**
     * 记一次点击被某个消费者认领。
     *
     * @param label 消费者名（HUD / 出舱弹窗 / 望远镜 / 沉浸星图 …）
     */
    fun onClaim(label: String) {
        claimed += 1
        claims[label] = (claims[label] ?: 0) + 1
    }

    /**
     * 记一次点击被丢弃。
     *
     * @param reason 原因（"HUD无目标" / "过期未认领" / "源开关拒绝/DIRECT_PINCH" …）
     */
    fun onDrop(reason: String) {
        dropped += 1
        drops[reason] = (drops[reason] ?: 0) + 1
    }

    /** 记一次"本帧内超龄但按帧内口径仍接受"。 */
    fun onLateWithinFrame() {
        lateWithinFrame += 1
    }

    /**
     * 记一次平台点击的结局。
     *
     * @param acted `true` = 这次平台点击真的触发了动作
     */
    fun onPlatformTap(acted: Boolean) {
        platformTaps += 1
        if (acted) platformTapActions += 1
    }

    /**
     * 接点击槽的结局（由 `ControllerRaySource` 的观测钩子调）。
     *
     * @param outcome 结局
     * @param label 认领者标签（过期 / 超龄时是"当时想认领的人"）
     */
    fun onClickOutcome(outcome: TriggerClickOutcome, label: String) {
        when (outcome) {
            TriggerClickOutcome.INJECTED -> onInject()
            TriggerClickOutcome.CLAIMED -> onClaim(label)
            TriggerClickOutcome.EXPIRED -> onDrop("过期未认领")
            TriggerClickOutcome.LATE_ACCEPTED -> onLateWithinFrame()
            // 新点击顶掉了槽里还没人认领的旧点击：这是"连捏两下只生效一次"的唯一证据。
            TriggerClickOutcome.OVERWRITTEN -> onDrop("被新点击顶掉")
        }
    }

    /**
     * 周期输出一行（每 [TICK_INTERVAL_SECONDS] 秒，且这一窗口里确有活动）。
     *
     * 每帧调一次即可（`flushHandClick` 是帧首）。
     */
    fun tick() {
        val now = System.nanoTime()
        if (lastTickNanos == 0L) {
            lastTickNanos = now
            return
        }
        if (now - lastTickNanos < tickIntervalNanos) return
        lastTickNanos = now
        val activity = injected + dropped + gestureEntries.values.sum()
        if (activity == lastTickActivity) return
        lastTickActivity = activity
        Log.i(TAG_CABIN_GESTURE, "CABIN-GESTURE: ${summaryLine()}")
    }

    /** 一行读数（日志 / `avatar gesture status` 共用）。 */
    fun summaryLine(): String {
        val gestureText =
            GESTURES_OF_INTEREST.joinToString(" ") { gesture ->
                "${shortName(gesture)}=${gestureEntries[gesture] ?: 0}"
            }
        val claimText = claims.entries.joinToString(" ") { "${it.key}=${it.value}" }.ifEmpty { "无" }
        val dropText = drops.entries.joinToString(" ") { "${it.key}=${it.value}" }.ifEmpty { "无" }
        return "手势 $gestureText" +
            " · 手帧=$sampledFrames（有手=$framesWithHand 空=$framesEmpty" +
            " 系统捏合帧=$systemPinchFrames 判出捏合帧=$rawPinchFrames 最长捏合=$longestPinchHoldFrames 帧）" +
            " · 注入=$injected 认领=$claimed（$claimText）丢弃=$dropped（$dropText）" +
            " · 响应率=${percent(responseRate)} 有效率=${percent(effectiveRate)}" +
            " · 平台点击=$platformTaps 有动作=$platformTapActions" +
            " · 剑指压制=$swordSuppressed 本帧超龄=$lateWithinFrame"
    }

    /** 响应率 = 被认领 / 注入（0…1；没有注入时为 0）。 */
    val responseRate: Float
        get() = if (injected <= 0) 0f else claimed.toFloat() / injected

    /**
     * 有效率 = （被认领 - 认领后无目标）/ 注入。
     *
     * "认领后无目标"是玩家视角的"没反应"，但与"没人认领就过期"的修法不同，
     * 所以两个比率都报，不合并成一个。
     */
    val effectiveRate: Float
        get() {
            if (injected <= 0) return 0f
            val noTarget =
                drops.entries
                    .filter { entry ->
                        entry.key in NO_TARGET_DROP_REASONS || entry.key.startsWith(SOURCE_REJECT_PREFIX)
                    }
                    .sumOf { it.value }
            return (claimed - noTarget).coerceAtLeast(0).toFloat() / injected
        }

    /** 清空全部计数（`avatar gesture reset` / 换 Stage 时用）。 */
    fun reset() {
        sampledFrames = 0
        framesWithHand = 0
        framesEmpty = 0
        systemPinchFrames = 0
        rawPinchFrames = 0
        gestureEntries.clear()
        lastStableGesture = HandGesture.NONE
        pinchHoldFrames = 0
        longestPinchHoldFrames = 0
        swordSuppressed = 0
        injected = 0
        claimed = 0
        claims.clear()
        dropped = 0
        drops.clear()
        lateWithinFrame = 0
        platformTaps = 0
        platformTapActions = 0
        lastTickActivity = 0
    }

    /** 上一帧的稳定手势（进入边沿判定用）。 */
    private var lastStableGesture: HandGesture = HandGesture.NONE

    /** 手势名的短标签（日志里不写枚举全名，省宽度）。 */
    private fun shortName(gesture: HandGesture): String =
        when (gesture) {
            HandGesture.PINCH -> "捏合"
            HandGesture.FIST -> "握拳"
            HandGesture.SWORD -> "剑指"
            HandGesture.GUN_AIM -> "手枪指向"
            HandGesture.GUN_CONFIRM -> "手枪确认"
            HandGesture.OPEN_PALM -> "张掌"
            HandGesture.NONE -> "无"
        }

    /** 比率 → 百分比文本。 */
    private fun percent(value: Float): String = "${(value * 100f).toInt()}%"

    private companion object {
        /** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler`）。 */
        const val TAG_CABIN_GESTURE = "SpaceTraveler"

        /** 周期日志间隔（秒）。 */
        const val TICK_INTERVAL_SECONDS = 5.0

        /** 平台捏合强度判"正在捏"的阈值（与旧左手抓握口径一致）。 */
        const val SYSTEM_PINCH_THRESHOLD = 0.5f

        /**
         * 捏合连续成立多少帧就警告一次（约 2 s @ 72 Hz）。
         *
         * 阈值取 2 s：真人捏住一次点击动作不会超过 1 s，超过 2 s 仍成立基本只有两种可能 ——
         * 玩家真的长按，或手部数据冻结在最后一帧（后者会让后续上升沿全部消失）。
         */
        const val FROZEN_PINCH_WARN_FRAMES = 144

        /** 假设帧率（只用于把帧数翻成人读数，不参与任何判定）。 */
        const val FRAME_SECONDS_ASSUMED = 1.0 / 72.0

        /** 摘要里固定列出的手势（顺序即优先级）。 */
        val GESTURES_OF_INTEREST =
            listOf(
                HandGesture.PINCH,
                HandGesture.FIST,
                HandGesture.SWORD,
                HandGesture.GUN_AIM,
                HandGesture.GUN_CONFIRM,
                HandGesture.OPEN_PALM,
            )

        /** 玩家视角"点了没反应"的丢弃原因（有效率要把它们减掉）。 */
        val NO_TARGET_DROP_REASONS = listOf("HUD无目标", "出舱弹窗面板外")

        /** 源开关拒绝的丢弃原因前缀（同样是"认领了但没有有效动作"）。 */
        const val SOURCE_REJECT_PREFIX = "源开关拒绝"
    }
}
