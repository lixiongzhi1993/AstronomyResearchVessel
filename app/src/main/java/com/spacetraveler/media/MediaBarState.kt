package com.spacetraveler.media

/**
 * 播放控制条的**显隐状态机**（纯逻辑，JVM 可测）。
 *
 * ## 为什么单独一个类
 *
 * "什么时候该收起"是这类播放器最容易做错的一处：收早了玩家找不到控制条，
 * 收晚了控制条一直挡着画面。把它写成纯状态机，就能用一串时间步进断言，
 * 而不是靠截图肉眼看"大概没收"。
 *
 * ## 规则（与调研口径一致）
 *
 * | 情况 | 行为 |
 * | --- | --- |
 * | 点击空白处 / 扳机点击画面 | 切换（显示 ↔ 隐藏） |
 * | 刚召唤 | 重置倒计时 |
 * | 指针停在控制条上 | **不收起**（visionOS 的做法：正看着它时不该消失） |
 * | 正在拖进度条 | **不收起** |
 * | 暂停 / 出错 / 未播 | **不收起**（否则玩家没法按播放） |
 * | 播放中且无人理 | [autoHideSeconds] 后收起 |
 *
 * @param autoHideSeconds 播放中自动收起时间（秒）；沉浸与窗口用不同档
 */
class MediaBarState(
    private val autoHideSeconds: Float = MediaBarSpec.AUTO_HIDE_SECONDS,
    private val onVisibilityChanged: (Boolean) -> Unit = {},
) {

    /** 控制条当前是否可见。 */
    var visible: Boolean = false
        private set(value) {
            if (value == field) return
            field = value
            onVisibilityChanged(value)
        }

    /** 最近一次被召唤的时刻是否还没被"首次提示"消费（进入沉浸先亮一次用）。 */
    var firstShowRemainingSeconds: Float = 0f
        private set

    /** 静止累计时长（秒）：只在"播放中且无人理"时推进。 */
    var idleSeconds: Float = 0f
        private set

    /** 是否曾经显示过（诊断用：区分"从没召唤"与"召唤后收起了"）。 */
    var everShown: Boolean = false
        private set

    /** 本次显示期间被自动收起的次数（诊断用）。 */
    var autoHideCount: Int = 0
        private set

    /** 召唤（若已可见则只重置倒计时）。 */
    fun summon() {
        visible = true
        everShown = true
        idleSeconds = 0f
    }

    /** 进入沉浸时的"先亮一下"：亮 [MediaBarSpec.FIRST_SHOW_SECONDS] 秒再自动收。 */
    fun showWelcome() {
        summon()
        firstShowRemainingSeconds = MediaBarSpec.FIRST_SHOW_SECONDS
    }

    /** 立即收起。 */
    fun dismiss() {
        if (!visible) return
        visible = false
        idleSeconds = 0f
        firstShowRemainingSeconds = 0f
    }

    /**
     * 切换显隐。
     *
     * @return 切换后是否可见
     */
    fun toggle(): Boolean {
        if (visible) dismiss() else summon()
        return visible
    }

    /**
     * 有交互发生（点了一下按钮 / 拖动结束）：把倒计时归零，但**不改显隐**。
     *
     * 按下按钮之后立刻开始计 4 s，而不是"点完就收"——否则玩家还没看清结果条就没了。
     */
    fun keepAlive() {
        idleSeconds = 0f
    }

    /**
     * 推进一帧。
     *
     * @param deltaSeconds 距上一帧的秒数（`<= 0` 视为 0）
     * @param pointerOnBar 本帧射线是否停在控制条上
     * @param draggingTrack 本帧是否正在拖进度条
     * @param playing 是否处于"正在播放"（暂停 / 首帧前 / 出错都为 `false`）
     * @return 本帧可见性是否发生变化
     */
    fun tick(
        deltaSeconds: Float,
        pointerOnBar: Boolean,
        draggingTrack: Boolean,
        playing: Boolean,
    ): Boolean {
        val delta = deltaSeconds.coerceAtLeast(0f)
        if (!visible) return false
        if (firstShowRemainingSeconds > 0f) {
            firstShowRemainingSeconds = (firstShowRemainingSeconds - delta).coerceAtLeast(0f)
            // 首次提示是"告诉玩家这里能点"，不是一条常驻条：亮满就收，不再另等 4 s
            idleSeconds = 0f
            if (firstShowRemainingSeconds > 0f) return false
            visible = false
            autoHideCount += 1
            return true
        }
        // 指着它、拖着进度、或者没在播：都保持可见
        if (pointerOnBar || draggingTrack || !playing) {
            idleSeconds = 0f
            return false
        }
        idleSeconds += delta
        if (idleSeconds < autoHideSeconds) return false
        visible = false
        idleSeconds = 0f
        autoHideCount += 1
        return true
    }

    /** 一行读数（日志 / 调试通道用）。 */
    fun statusLine(): String =
        "控制条=${if (visible) "显示" else "收起"} 静止=${"%.1f".format(idleSeconds)}s " +
            "自动收起=$autoHideCount 首次提示=${"%.1f".format(firstShowRemainingSeconds)}s"
}
