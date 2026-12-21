package com.spacetraveler.surface

/**
 * 一扇窗这一帧"有没有东西可画"的读数（T1 → T2 交接判据的输入）。
 *
 * ## 为什么需要显式三态，而不是一个 `hasTexture`
 *
 * 旧判据是 `skyRigs.all { it.surface?.slot?.hasTexture ?: true }`
 * （[BUG-0157](../docs/bugs/BUG-0157-surface-handover-black-frame.md) 的根因）。
 * 那个 `?: true` 把"这扇窗**还没有**四边形"当成"已就绪"：
 * 三扇窗里有一扇的贴图还没建出来（首次进带 0.8–0.9 s），另外两扇已就绪 ⇒
 * `all` 立刻为真 ⇒ 球面代理开始淡出，而那一扇窗背后什么都没有 ⇒ **全黑空窗**。
 *
 * 三态把"未就绪"与"本来就不用画"分开：休眠窗（Portal 关 / 换玻璃）永远不显示窗面，
 * 它不该拖住接管；而"该画却还没画出来"必须拖住。
 *
 * @param windowId 窗的调试编号（与 `SkyRig.windowId` 同一个）
 * @param dormant 这一帧这扇窗是不是休眠档（Portal 关 / 已换玻璃 ⇒ 画出来也看不见）
 * @param gpuSurfaceAlive 这扇窗的 GPU 着色器窗面是否已建件并摆位
 * @param cpuTextureReady 这扇窗的 CPU 贴图是否属于**当前这颗天体**
 */
data class WindowContentState(
    val windowId: Long,
    val dormant: Boolean,
    val gpuSurfaceAlive: Boolean,
    val cpuTextureReady: Boolean,
) {
    /**
     * 这一帧这扇窗能不能显示"新内容"。
     *
     * 休眠窗恒为 `true`（它不参与可见性）；其余情况要么 GPU 窗面活着，要么 CPU 贴图就绪。
     */
    val ready: Boolean get() = dormant || gpuSurfaceAlive || cpuTextureReady
}

/**
 * 接管判定的三种结果。
 *
 * 分成三种而不是一个布尔，是为了让日志能说清"为什么还没接管"——
 * 这类问题的现场只有日志（KB C20：空间层截图不可靠），一个 `false` 读不出原因。
 */
enum class T2TakeoverVerdict {
    /** 全部该画的窗都有内容，且确认帧数够了：可以宣布 T2 接管。 */
    TAKE_OVER,

    /** 还有窗没内容：继续让 T1 球面代理画（**不许**开始淡出，否则露出空窗）。 */
    WAIT_WINDOWS_NOT_READY,

    /** 内容齐了，但还没连续确认够帧数：再等一帧（防"首帧还没被合成器显示"）。 */
    WAIT_NOT_CONFIRMED,

    /**
     * **接管之后**又有窗连续 [T2TakeoverGate.RELEASE_CONFIRM_FRAMES] 帧失去内容：
     * 必须把 T2 收回、让 T1 球面代理重新画。
     *
     * 为什么需要这一档：接管是"粘住"的（`surfaceViewBodyLabel` 一旦写上，球面代理就一直被跳过）。
     * 若接管之后某扇窗的 GPU 窗面塌掉 / 贴图被作废（窗口被拖动后重建、着色器降级回 CPU 时
     * 贴图还没画出来），那扇窗背后**什么都没有**，而代理又不会回来 ⇒ 同一类黑窗
     * （[BUG-0157](../docs/bugs/BUG-0157-surface-handover-black-frame.md) 根因 D 的镜像情形）。
     * 判定放在这里、而不是让调用方自己数帧，是为了让"什么时候必须退回"只有一处实现。
     */
    RELEASE_TO_PROXY,
}

/**
 * 一次判定结果（含可读原因，日志与单测共用同一份口径）。
 *
 * @param verdict 判定
 * @param readyWindows 已就绪的窗数
 * @param totalWindows 参与判据的窗数（休眠窗也算在总数里，但恒为就绪）
 * @param confirmedFrames 本次判定时已经连续确认的帧数
 * @param requiredFrames 需要连续确认的帧数
 */
data class T2TakeoverDecision(
    val verdict: T2TakeoverVerdict,
    val readyWindows: Int,
    val totalWindows: Int,
    val confirmedFrames: Int,
    val requiredFrames: Int,
) {
    /** 这一帧能不能宣布 T2 接管。 */
    val takenOver: Boolean get() = verdict == T2TakeoverVerdict.TAKE_OVER

    /**
     * 这一帧是不是"必须把 T2 收回、让代理重新画"。
     *
     * 调用方收到 `true` 时要做两件事：清掉接管天体 label（代理才会重新画），
     * 以及 [T2TakeoverGate.reset]（下一次接管要重新确认，不许沿用旧帧数）。
     */
    val released: Boolean get() = verdict == T2TakeoverVerdict.RELEASE_TO_PROXY

    /** 日志 / `status` 读数用的一行原因。 */
    fun describe(): String =
        when (verdict) {
            T2TakeoverVerdict.TAKE_OVER -> "接管（就绪 $readyWindows/$totalWindows，确认 $confirmedFrames 帧）"
            T2TakeoverVerdict.WAIT_WINDOWS_NOT_READY ->
                "等待（就绪 $readyWindows/$totalWindows：还有窗没有内容，代理继续画）"
            T2TakeoverVerdict.WAIT_NOT_CONFIRMED ->
                "等待（内容已齐 $readyWindows/$totalWindows，确认 $confirmedFrames/$requiredFrames 帧）"
            T2TakeoverVerdict.RELEASE_TO_PROXY ->
                "退回代理（就绪 $readyWindows/$totalWindows：接管后有窗失去内容）"
        }
}

/**
 * 纯判定：给定这一帧每扇窗的内容状态与确认帧数，能不能把 T1 交给 T2。
 *
 * ## 判据顺序（顺序有意义的）
 *
 * 1. **先看内容**：只要还有一扇该画的窗没有内容，无论确认了多少帧都不接管。
 *    （内容不全时接管 = 那扇窗背后没有东西 ⇒ 黑窗，正是要修的现象。）
 * 2. **再看确认帧数**：内容齐了也要连续 [requiredFrames] 帧。
 *    GPU 窗面刚 `show()` 的那一帧不一定已经被合成器显示；多等一帧的代价是 16–50 ms，
 *    而少等一帧的代价是"代理已经淡走、窗面还没出来"的一条黑缝。
 *
 * @param states 本帧所有窗的内容状态
 * @param confirmedFrames 到上一帧为止已连续确认的帧数
 * @param requiredFrames 需要连续确认的帧数（≥ 1；1 = 不等）
 */
fun t2TakeoverDecision(
    states: List<WindowContentState>,
    confirmedFrames: Int,
    requiredFrames: Int,
): T2TakeoverDecision {
    val total = states.size
    val ready = states.count { it.ready }
    val required = requiredFrames.coerceAtLeast(1)
    // 这一帧是否"内容齐"（空列表 = 没有窗面，按就绪处理：调用方此时本来就不该走这条链）
    val allReady = total == 0 || ready == total
    val frames = if (allReady) confirmedFrames else 0
    val verdict =
        when {
            !allReady -> T2TakeoverVerdict.WAIT_WINDOWS_NOT_READY
            frames < required -> T2TakeoverVerdict.WAIT_NOT_CONFIRMED
            else -> T2TakeoverVerdict.TAKE_OVER
        }
    return T2TakeoverDecision(
        verdict = verdict,
        readyWindows = ready,
        totalWindows = total,
        confirmedFrames = frames,
        requiredFrames = required,
    )
}

/**
 * T1 → T2 交接门（带状态：连续确认了几帧）。
 *
 * ## 为什么要有状态而不是纯函数直接判
 *
 * "连续确认"必须跨帧记住；而**记忆属于谁**是个设计问题：
 * 记忆属于"这一天体的这一段交接"，所以 [reset] 由组合根在换天体 / 退出窗面时调用。
 * 门自己不读时钟、不读 SDK 状态，只吃 [WindowContentState] —— 于是能在 JVM 单测里
 * 逐帧喂状态，复现"三扇窗里有一扇晚到"这种现场很难等到的时序。
 *
 * 线程：只由渲染主线程调用（与 `showSurfaceView` 同一条）。
 *
 * @param requiredConfirmFrames 内容齐之后还要连续确认几帧才接管。2 = 多等一帧。
 */
class T2TakeoverGate(private val requiredConfirmFrames: Int = REQUIRED_CONFIRM_FRAMES) {

    /** 到目前为止连续多少帧"内容齐"。内容一缺立刻归零。 */
    var confirmedFrames: Int = 0
        private set

    /**
     * 是否已经宣布过 T2 接管（接管之后仍逐帧复查，见 [T2TakeoverVerdict.RELEASE_TO_PROXY]）。
     *
     * 只由 [decide] / [reset] 写。为什么需要记住"接管过"：接管前缺内容只是"再等等"，
     * 接管后缺内容意味着**窗外已经没有东西在画**，必须主动退回代理。
     */
    var takeOverActive: Boolean = false
        private set

    /**
     * 接管之后连续多少帧"还有窗没内容"。
     *
     * 只由 [decide] 写。要连续够 [RELEASE_CONFIRM_FRAMES] 帧才退回，是因为单帧的
     * "没内容"可能是正常的抖动（窗口刚被拖动、这一帧的 GPU 分支被降级），
     * 立刻退回会在"代理淡入 / 窗面回来"之间反复横跳 —— 那比黑一帧更明显。
     */
    var notReadyFramesSinceTakeOver: Int = 0
        private set

    /**
     * 推进一帧并给出判定。
     *
     * 计数语义：本帧先按"内容齐不齐"更新连续帧数，再用更新后的数判定 ——
     * 于是 [T2TakeoverDecision.confirmedFrames] 表示"含这一帧在内已连续确认几帧"，
     * 与日志里读到的数一致（旧写法用上一帧的数，日志会差一帧，排查时容易误判）。
     *
     * @param states 本帧所有窗的内容状态
     * @return 判定（含可读原因）
     */
    fun decide(states: List<WindowContentState>): T2TakeoverDecision {
        val cap = requiredConfirmFrames.coerceAtLeast(1)
        val total = states.size
        val ready = states.count { it.ready }
        val allReady = states.isEmpty() || ready == total
        // ---- 已接管：逐帧复查，连续缺内容够帧数就退回代理 ----
        if (takeOverActive) {
            if (allReady) {
                notReadyFramesSinceTakeOver = 0
                return T2TakeoverDecision(
                    verdict = T2TakeoverVerdict.TAKE_OVER,
                    readyWindows = ready,
                    totalWindows = total,
                    confirmedFrames = minOf(confirmedFrames, cap),
                    requiredFrames = cap,
                )
            }
            notReadyFramesSinceTakeOver++
            confirmedFrames = 0
            if (notReadyFramesSinceTakeOver >= RELEASE_CONFIRM_FRAMES) {
                takeOverActive = false
                notReadyFramesSinceTakeOver = 0
                return T2TakeoverDecision(
                    verdict = T2TakeoverVerdict.RELEASE_TO_PROXY,
                    readyWindows = ready,
                    totalWindows = total,
                    confirmedFrames = 0,
                    requiredFrames = cap,
                )
            }
            return T2TakeoverDecision(
                verdict = T2TakeoverVerdict.WAIT_WINDOWS_NOT_READY,
                readyWindows = ready,
                totalWindows = total,
                confirmedFrames = 0,
                requiredFrames = cap,
            )
        }
        // 确认帧数**封顶**在 required：接管之后它不再增长。
        // 不封顶的后果是读数每帧都变 ⇒ `logT2TakeoverIfChanged` 每帧打一行（实测 2152 行 / 112 s），
        // 把真正的换带日志整段淹掉 —— 这条日志的用途恰恰是"事后对账"。
        val candidate = if (allReady) minOf(confirmedFrames + 1, cap) else 0
        val decision = t2TakeoverDecision(states, candidate, requiredConfirmFrames)
        confirmedFrames = candidate
        if (decision.takenOver) takeOverActive = true
        return decision
    }

    /** 忘掉已确认的帧数与接管状态（换天体 / 退出窗面 / 世界重建时调用）。 */
    fun reset() {
        confirmedFrames = 0
        takeOverActive = false
        notReadyFramesSinceTakeOver = 0
    }

    companion object {
        /**
         * 内容齐之后还要连续确认的帧数：**2**。
         *
         * 为什么不是 1：GPU 窗面在 `show()` 的那一帧才被挂进场景，合成器可能要到下一帧
         * 才把它画出来；而 1 帧的代价只有 16–50 ms（模拟器 20–30 fps 时更短），
         * 少等这一帧的代价是"代理已经淡走、窗面还没出现"的一条黑缝，
         * 玩家读到的是"黑屏一下"（BUG-0157）。
         *
         * 为什么不更大：代理的淡出本身有 0.45 s（`CrossBandFade`），
         * 真正的交叉淡入由它提供；这里只需要保证"宣布接管时窗面确实已经在画"。
         */
        const val REQUIRED_CONFIRM_FRAMES: Int = 2

        /**
         * 接管之后连续多少帧"还有窗没内容"才退回代理：**3**。
         *
         * 为什么不是 1：窗口拖动 / GPU→CPU 降级这类抖动会让单帧读不到内容，
         * 一帧就退回会让代理与窗面反复横跳（比黑一帧更刺眼）。
         * 为什么不是更多：模拟器 20–30 fps 下 3 帧约 100–150 ms，
         * 已接近人眼对"闪一下"的容忍下限；再久玩家就会看到一块空窗。
         */
        const val RELEASE_CONFIRM_FRAMES: Int = 3
    }
}

/**
 * 窗心处的**太阳高度余弦**（>0 = 白天侧，<0 = 夜面）。
 *
 * [BUG-0157](../docs/bugs/BUG-0157-surface-handover-black-frame.md) §5 要求：
 * "录像里的黑到底是夜面（真实）还是首帧退化（缺陷），必须用 `光向·视线` 读数区分"。
 * 这个数就是那条读数：它是**纯几何**推出来的，不依赖任何像素回读。
 *
 * @param sunX/Y/Z 指向主星的单位方向（与 `centerX/Y/Z` 同一个坐标系）
 * @param centerX/Y/Z 窗心方向的单位向量（同一个坐标系）
 * @return 余弦（-1..1）；任一输入非有限时返回 [Double.NaN]（"不知道"，日志里必须显示出来）
 */
fun sunElevationCos(
    sunX: Double,
    sunY: Double,
    sunZ: Double,
    centerX: Double,
    centerY: Double,
    centerZ: Double,
): Double {
    val dot = sunX * centerX + sunY * centerY + sunZ * centerZ
    if (!dot.isFinite()) return Double.NaN
    return dot.coerceIn(-1.0, 1.0)
}

/**
 * 这个余弦对应的"夜面"判据：**< -0.20**。
 *
 * -0.20 的依据：太阳高度角约 -11.5°，在民用暮光（-6°）之后、天文暮光（-18°）之前 ——
 * 地表已经明显暗，但天空还有余光。用 -0.2 而不是 0 是因为晨昏线附近的地表本来就很暗，
 * 把它算成"夜面"会让"黑帧"永远有借口；而更负的阈值会让真正的黎明被判成退化帧。
 */
fun isNightSide(sunElevationCosValue: Double): Boolean =
    sunElevationCosValue.isFinite() && sunElevationCosValue < NIGHT_SIDE_COS

/** 夜面判据（太阳高度余弦上限）。见 [isNightSide]。 */
const val NIGHT_SIDE_COS: Double = -0.20
