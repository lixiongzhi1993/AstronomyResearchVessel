package com.spacetraveler.surface

/**
 * **跨带交叉淡化**的一路透明度斜坡（纯逻辑，JVM 可单测）。
 *
 * ## 解决什么
 *
 * 天体细节按半角分带加载：T0 贴片 → T1 球面代理 → T2 窗面 → T3 地形。
 * 2026-11-18 之前每一带都是"到角就整层换掉"，于是玩家看到**一次明显的画面突变**
 * （用户原话：「飞船飞行一段距离，球体模型表现突变一次」）。
 * 本类把"换层"变成"旧层淡出 + 新层淡入"，两层在同一帧里共画一段时间。
 *
 * ## 为什么是时间斜坡，不是角度斜坡
 *
 * - 角度斜坡在边界上会随抖动来回闪（半角每帧都在变，滞回只能挡住"来回换带"，
 *   挡不住"停在边界附近时 alpha 每帧小抖动"）；
 * - 时间是单调的：一次真实的进带只跑一次斜坡，帧率再低也只是斜坡步长大一点；
 * - `deltaSeconds` 由调用方给，本类不读时钟 —— 这样单测能直接把时间推到位。
 *
 * 不要改成"每帧固定步长"：帧率 10 Hz 与 90 Hz 下同样的步长会得到 9 倍速差。
 *
 * ## 边界行为（必须写清，调用方依赖）
 *
 * - 初始 alpha = 0（新层第一帧**不可见**，先画出来再淡入，避免首帧闪一下满强度）；
 * - `advance` 的 `deltaSeconds` 非有限值或负数按 0 处理（时钟跳变不该把斜坡推飞）；
 * - 单帧步长上限 [MAX_STEP_SECONDS]：卡顿 3 s 之后不该"一帧走完整条斜坡"，
 *   否则恢复的第一帧仍是突变（只是从另一头突变）。
 *
 * @param rampSeconds 从 0 到 1 需要的秒数。0.4–0.6 s 在 60 Hz 下约 24–36 帧，
 *   足够盖住"层切换"的硬边；超过 1 s 会被读成"半透明鬼影"（用户会报告"叠影"）
 */
class CrossBandFade(private val rampSeconds: Float = DEFAULT_RAMP_SECONDS) {

    init {
        require(rampSeconds > 0f) { "淡化时长必须 > 0 秒，收到 $rampSeconds" }
    }

    /** 本路当前透明度（0 = 完全不出，1 = 满强度）。读的人**只应**用它来决定可见性/材质。 */
    var alpha: Float = 0f
        private set

    /** 目标值（0 或 1；中间值只用于"停在半透明"的调试档）。 */
    private var target: Float = 0f

    /**
     * 设目标值。与当前 alpha 相同时什么都不做（幂等，每帧调用不会重启斜坡）。
     *
     * @param value 目标透明度，会被夹到 `[0, 1]`
     */
    fun aimAt(value: Float) {
        target = value.coerceIn(0f, 1f)
    }

    /**
     * 立刻跳到目标值（`snapAt` 之后再 `advance` 不会产生斜坡）。
     *
     * 用在"这一层根本不该被看见"的场合：换天体、撤贴地所有权、建件失败。
     * 那些场合画一帧半透明反而会露出底下的星空。
     *
     * @param value 目标透明度，会被夹到 `[0, 1]`
     */
    fun snapTo(value: Float) {
        target = value.coerceIn(0f, 1f)
        alpha = target
    }

    /**
     * 推进 `deltaSeconds`，返回推进后的 alpha。
     *
     * @param deltaSeconds 距上一帧的秒数（≤0 / 非有限值按 0 处理）
     * @return [alpha] 的新值
     */
    fun advance(deltaSeconds: Float): Float {
        val step = usableDelta(deltaSeconds)
        if (step <= 0f) return alpha
        val remaining = target - alpha
        if (remaining == 0f) return alpha
        val amount = step / rampSeconds
        alpha =
            if (remaining > 0f) {
                (alpha + amount).coerceAtMost(target)
            } else {
                (alpha - amount).coerceAtLeast(target)
            }
        return alpha
    }

    /** 斜坡是否已停住（= alpha 已到目标）。调用方可据此省掉每帧的材质写入。 */
    val isSettled: Boolean get() = alpha == target

    /** 是否还该把这一层画出来。低于 [VISIBLE_EPSILON] 时留着只会多一次绘制。 */
    val isVisible: Boolean get() = alpha > VISIBLE_EPSILON

    /** 把调用方给的 dt 变成可用的步长：非有限 / 负数 → 0，过大 → 截到 [MAX_STEP_SECONDS]。 */
    private fun usableDelta(deltaSeconds: Float): Float =
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0f) 0f else deltaSeconds.coerceAtMost(MAX_STEP_SECONDS)

    companion object {
        /** 默认斜坡时长（秒）：0.45 s ≈ 60 Hz 下 27 帧，盖住层切换又不至于像"叠影"。 */
        const val DEFAULT_RAMP_SECONDS = 0.45f

        /**
         * 单帧步长上限（秒）。
         *
         * 0.15 s ≈ 6.7 Hz：比这更长的帧本身已经不连贯，斜坡再按真实 dt 走就会"一帧跳完"，
         * 恢复的第一帧仍然是突变。截断后最坏情况下斜坡被拉长到几帧，观感上更连续。
         */
        const val MAX_STEP_SECONDS = 0.15f

        /** 可见判据阈值：低于它就不再绘制（1/255 是 8 位色深能分辨的最小步长）。 */
        const val VISIBLE_EPSILON = 1f / 255f
    }
}
