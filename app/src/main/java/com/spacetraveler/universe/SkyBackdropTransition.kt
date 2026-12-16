package com.spacetraveler.universe

import kotlin.math.min

/**
 * 天空背景「换剖面」的**五态切换机**（纯逻辑，无 SDK 依赖，可单测）。
 *
 * ## 它解决的问题
 *
 * 窗外的天是「底图 + 星点源 + 深空源」三者共用一个赤道坐标系拼出来的，换一个星系必须
 * **三层同时换**（见 `docs/design/sky-backdrop-and-approach.md` §1.2）。而底图是几十 MB 的
 * 不透明大图，换上去的那一帧会出现「旧图 / 新图 / 黑屏」的可见中间态 —— 所以只能**藏**：
 * 用一块加法闪光壳把窗面盖住 → 等新资产注册好 → 在盖满的那一帧换 → 揭开。
 *
 * ## 状态机（与本类字段一一对应）
 *
 * ```
 * Idle ──request()──▶ CoverRise(0.12 s)
 *                        └─▶ WaitAssets(≤ 1.5 s)
 *                                ├─资产就绪─▶ Swap(同一帧) ─▶ CoverFall(0.18 s) ─▶ Idle
 *                                └─超时────▶ 放弃本次切换 ─▶ CoverFall(0.18 s) ─▶ Idle
 * ```
 *
 * `Swap` **不占时间**：它只活在一次 [tick] 里，因此不做成枚举成员，而是由
 * [SkyBackdropTick.swapNow] 报出来（枚举里放一个永远不会被观察到的值，只会误导下一个读代码的人）。
 *
 * ## 为什么盖满之前不许换
 *
 * 换底图的那一帧，材质的 baseColorTexture 从旧图指向新图。若此时闪光壳没盖满，
 * 玩家会看到**同一帧里**天空内容突变（星点位置跳、银河带走形）。0.12 s 的上升沿是
 * 人眼还能读成「过曝一下」的最短时长；更短会被读成掉帧而不是闪光。
 *
 * ## 为什么等待必须有上限
 *
 * 底图解码 + GPU 注册失败过（`INVALID_CONTENT` / `NO_MEMORY`，KB C30）。没有上限的话
 * 一次失败就把玩家永久关在闪光壳后面。超时后**放弃本次切换**（保持旧天空）而不是
 * 「换个黑屏」—— 保持旧内容永远比露出空气好。
 *
 * 线程约束：所有方法都必须在**同一个线程**调用（组合根在主线程的帧循环里推进它）。
 */
class SkyBackdropTransition {

    /** 当前所处阶段；只会是四个**可持续**的态，`Swap` 由一次 tick 报出。 */
    var phase: SkyBackdropPhase = SkyBackdropPhase.IDLE
        private set

    /** 当前闪光壳的不透明度（0–1）；调用方把它写给壳的材质。 */
    var coverOpacity: Float = 0f
        private set

    /** 是否正在切换中（盖满等待 / 上升 / 下降都算）。 */
    val isBusy: Boolean
        get() = phase != SkyBackdropPhase.IDLE

    /** 上升沿已走过的秒数（只在 [SkyBackdropPhase.COVER_RISE] 有意义）。 */
    private var riseElapsedSeconds = 0f

    /** 等资产已走过的秒数（只在 [SkyBackdropPhase.WAIT_ASSETS] 有意义）。 */
    private var waitElapsedSeconds = 0f

    /** 下降沿已走过的秒数（只在 [SkyBackdropPhase.COVER_FALL] 有意义）。 */
    private var fallElapsedSeconds = 0f

    /**
     * 请求一次背景切换：从 [SkyBackdropPhase.IDLE] 起步，把壳抬起来。
     *
     * @return true = 已受理，调用方随后在每帧 [tick] 里等 `swapNow`；
     *   false = 上一次切换还没走完（**不排队**：连续两次换背景没有意义，
     *   而且第二次的资产可能已经过期）
     */
    fun request(initialCover: Float = 0f): Boolean {
        if (isBusy) return false
        phase = SkyBackdropPhase.COVER_RISE
        // 抵达白闪可能已盖满。交接时沿用亮度，避免先暗一帧又重新闪白。
        coverOpacity = if (initialCover.isFinite()) initialCover.coerceIn(0f, 1f) else 0f
        riseElapsedSeconds = coverOpacity * COVER_RISE_SECONDS
        waitElapsedSeconds = 0f
        fallElapsedSeconds = 0f
        return true
    }

    /**
     * 主动中止本次切换（舞台被拆掉、或调用方发现请求已失效）。
     *
     * 与前一次请求一样**立即**回到 [SkyBackdropPhase.IDLE]，闪光壳归零：
     * 中止意味着「不会有 swap 了」，留着盖子只会把玩家关在白屏后面。
     *
     * @return 之前是否真的在切换中（false = 本来就在 Idle，什么都没做）
     */
    fun cancel(): Boolean {
        if (!isBusy) return false
        phase = SkyBackdropPhase.IDLE
        coverOpacity = 0f
        riseElapsedSeconds = 0f
        waitElapsedSeconds = 0f
        fallElapsedSeconds = 0f
        return true
    }

    /**
     * 推进一帧。
     *
     * 一个 tick 里可能发生**多次**瞬时转移（例如「上升刚好走完，而资产早就就绪」），
     * 所以内部是一个有上限的小循环：`Swap` 必须在那一帧就报出去，不能拖到下一帧
     * （拖一帧就是「盖满了却还没换」的白屏多停一帧）。
     *
     * @param deltaSeconds 本帧秒数；非有限值或负值按 0 处理（首帧 / 时钟异常不会卡死）
     * @param assetsReady 新资产是否已经注册完成（贴图可用、星表已解析）
     * @return 本帧的状态、壳的不透明度、以及两个**一次性**事件
     */
    fun tick(deltaSeconds: Float, assetsReady: Boolean): SkyBackdropTick {
        var remaining = if (deltaSeconds.isFinite() && deltaSeconds > 0f) deltaSeconds else 0f
        var swapNow = false
        var abandoned = false

        var steps = 0
        while (steps++ < MAX_TRANSITIONS_PER_TICK) {
            when (phase) {
                SkyBackdropPhase.IDLE -> break

                SkyBackdropPhase.COVER_RISE -> {
                    val needed = COVER_RISE_SECONDS - riseElapsedSeconds
                    val used = min(remaining, needed)
                    riseElapsedSeconds += used
                    remaining -= used
                    // 判"这一段走完了没"用 `used ` 与 `needed` 比，不用 `riseElapsed == 0.12`：
                    // 浮点累加几乎永远不会精确落在 0.12 上（实测差一个 ulp 就永远盖不满）
                    if (used < needed) break
                    phase = SkyBackdropPhase.WAIT_ASSETS
                    waitElapsedSeconds = 0f
                }

                SkyBackdropPhase.WAIT_ASSETS -> {
                    if (assetsReady) {
                        // 这一帧就是 Swap：调用方在 swapNow 时立刻换材质/换源，壳仍是满的
                        swapNow = true
                        phase = SkyBackdropPhase.COVER_FALL
                        fallElapsedSeconds = 0f
                        // 揭盖从**下一帧**开始：本帧剩下的时间不再消耗，
                        // 否则 swapNow 那一帧报出的不透明度会略小于 1（"盖满才换"就成了近似）
                        remaining = 0f
                    } else {
                        waitElapsedSeconds += remaining
                        remaining = 0f
                        if (waitElapsedSeconds < WAIT_ASSETS_TIMEOUT_SECONDS) break
                        // 超时放弃：保持旧天空，只把壳降下去
                        abandoned = true
                        phase = SkyBackdropPhase.COVER_FALL
                        fallElapsedSeconds = 0f
                    }
                }

                SkyBackdropPhase.COVER_FALL -> {
                    val needed = COVER_FALL_SECONDS - fallElapsedSeconds
                    val used = min(remaining, needed)
                    fallElapsedSeconds += used
                    remaining -= used
                    if (used < needed) break
                    phase = SkyBackdropPhase.IDLE
                }
            }
        }

        coverOpacity =
            when (phase) {
                SkyBackdropPhase.IDLE -> 0f
                SkyBackdropPhase.COVER_RISE -> riseElapsedSeconds / COVER_RISE_SECONDS
                // 等资产期间必须**一直盖满**：这正是不露中间态的窗口
                SkyBackdropPhase.WAIT_ASSETS -> 1f
                SkyBackdropPhase.COVER_FALL -> 1f - fallElapsedSeconds / COVER_FALL_SECONDS
            }.coerceIn(0f, 1f)

        return SkyBackdropTick(
            phase = phase,
            coverOpacity = coverOpacity,
            swapNow = swapNow,
            abandoned = abandoned,
        )
    }
}

/**
 * 切换机一帧的结果。
 *
 * @param phase 本帧结束时所处阶段
 * @param coverOpacity 闪光壳不透明度（0 = 不可见，1 = 全白盖满）
 * @param swapNow **本帧**要执行切换（只会在最多次出现一次，这一帧壳是满的）
 * @param abandoned **本帧**因资产超时而放弃切换（与 [swapNow] 互斥）
 */
data class SkyBackdropTick(
    val phase: SkyBackdropPhase,
    val coverOpacity: Float,
    val swapNow: Boolean,
    val abandoned: Boolean,
)

/** 切换机可持续的四个阶段（`Swap` 是瞬时事件，见 [SkyBackdropTick.swapNow]）。 */
enum class SkyBackdropPhase {
    /** 空闲：没有切换在进行，闪光壳不可见。 */
    IDLE,

    /** 上升沿：闪光壳 0 → 1。 */
    COVER_RISE,

    /** 盖满等资产：闪光壳保持 1，最长 [WAIT_ASSETS_TIMEOUT_SECONDS]。 */
    WAIT_ASSETS,

    /** 下降沿：闪光壳 1 → 0（切换已完成，或已放弃）。 */
    COVER_FALL,
}

/**
 * 闪光壳上升沿（秒）。
 *
 * 0.12 s ≈ 7 帧（60 Hz）：短到可以读成"过曝一下"，长到不像掉帧 ——
 * 单帧纯色闪会被读成丢帧（`docs/design/sky-backdrop-and-approach.md` §1.3）。
 */
const val COVER_RISE_SECONDS: Float = 0.12f

/**
 * 闪光壳下降沿（秒）。
 *
 * 0.18 s 比上升略长：亮起来是"突然"、暗下去是"眼睛在适应"，
 * 反过来（快灭慢亮）会让人觉得窗被一块板挡住了。
 */
const val COVER_FALL_SECONDS: Float = 0.18f

/**
 * 等新资产的最长秒数。
 *
 * 2K 底图解码 + 注册实测在 1 s 量级，取 1.5 s 留一倍余量；超过就放弃本次切换，
 * 宁可让玩家继续看旧天空，也不把窗留在白屏上。
 */
const val WAIT_ASSETS_TIMEOUT_SECONDS: Float = 1.5f

/**
 * 一次 [SkyBackdropTransition.tick] 内最多走几次瞬时转移。
 *
 * 正常最多 3 次（Rise→Wait→Fall），留 4 是给"资产已就绪且时间跨越多段"的极端帧。
 * 有上限是为了让实现错误表现为"卡住一帧"而不是死循环。
 */
private const val MAX_TRANSITIONS_PER_TICK = 4
