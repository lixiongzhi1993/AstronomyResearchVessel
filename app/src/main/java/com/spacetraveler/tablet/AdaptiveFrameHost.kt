package com.spacetraveler.tablet

import com.spacetraveler.browser.adapter.BrowserWindowOwner
import com.spacetraveler.frame.FrameContext
import com.spacetraveler.frame.FrameScheduler
import com.spacetraveler.frame.FrameTask
import com.spacetraveler.warp.WarpLocation

/**
 * 组合根与自适应调度器之间的**唯一句柄**。
 *
 * ## 为什么要有这一层（而不是让组合根直接调 [FrameScheduler]）
 *
 * `PortholeEditorHost` 已经是 2.6 万行的巨类，而它与调度的接触面只有四处：
 * 每帧发布一次上下文、问一次星图该不该重投影、读一次「是否超预算」、接两条调试指令。
 * 直接调会带进 3 条 import 与 1 个专属于星图的字段；收进本类之后组合根只多 1 个字段，
 * 且**这四处判据都能在 JVM 里单测**（不需要起 Stage、不需要模拟器）。
 *
 * ## 它持有什么状态
 *
 * 只有一份：上一次星图看到的位置层级（[lastStarMapLocation]）。
 * 其余全部转发给进程级 [FrameScheduler] —— 帧时间、压力、放行时刻的唯一写者仍然是
 * 帧循环里的 `beginFrame`，本类**不写**任何调度状态，只读。
 *
 * ## 线程约束
 *
 * 只在主线程（组合根帧循环 + 调试指令执行）使用，不加锁。
 * [FrameScheduler] 内部自带锁，供调试线程读快照。
 */
class AdaptiveFrameHost(
    /**
     * 上下文发布出口（默认打到进程级调度器）。
     *
     * 抽成参数是为了能在 JVM 里注入一个假出口：`starMapRefreshDue` 的"抵达必刷、
     * 且不消耗节拍额度"这条规则只能靠"数一数节拍被问了几次"来锁。
     */
    private val publishContextSink: (FrameContext) -> Unit = FrameScheduler::setContext,
    /** 节拍闸（默认打到进程级调度器）。 */
    private val admitCadence: (FrameTask) -> Boolean = FrameScheduler::admit,
) {

    /**
     * 上一帧星图看到的位置层级；`null` = 还没发布过（首帧必须刷新）。
     *
     * 为什么需要它：`FrameTask.STAR_MAP_REFRESH` 在压力下会抽帧，但**换层级那一帧**
     * （跃迁抵达 / 读档 / 传送）一定要重投影 —— 否则玩家会看到"已经到站、星图还停在
     * 上一层级"的错误画面（原则 2 的连续性）。[WarpLocation] 是 data class，相等即"没换"。
     */
    private var lastStarMapLocation: WarpLocation? = null
    private var curtainUploaded = false
    private var dustDeferred = false

    fun noteCurtainUpload() {
        curtainUploaded = true
    }

    /** 只将常规重烘与高负载下的水幕上载错开一帧。强制刷新和孔径越界仍由星尘层优先处理。 */
    fun allowRoutineDustBake(underPressure: Boolean = overBudget): Boolean {
        dustDeferred = underPressure && curtainUploaded && !dustDeferred
        return !dustDeferred
    }

    /**
     * 发布本帧上下文（**必须在无人机 / 望远镜之后、各段渲染之前调用一次**）。
     *
     * @param gazeWindowCount 本帧 A 档（注视区）舷窗数；> 0 表示玩家真的在看窗外
     * @param telescopeFrozen 望远镜已冻结（眼距超出可观察距离）
     * @param warpInTransit 跃迁途中
     */
    fun publishContext(
        gazeWindowCount: Int,
        telescopeFrozen: Boolean,
        warpInTransit: Boolean,
    ) {
        // 浏览器是否占住视野由窗口宿主自己答（`BrowserWindowOwner.occupiesView`）：
        // 平台不给窗口位姿，所以只能到「开着 / 挂上了」这一级（见 `FrameContext` 的说明）
        curtainUploaded = false
        publishContextSink(
            FrameContext(
                browserWindowOpen = BrowserWindowOwner.occupiesView,
                gazeWindowCount = gazeWindowCount,
                telescopeFrozen = telescopeFrozen,
                warpInTransit = warpInTransit,
            ),
        )
    }

    /**
     * 全息星图这一帧该不该重投影沙盘。
     *
     * 两条放行理由（或）：**换层级了**（事件驱动，必须刷新）或**节拍到了**（压力闸放行）。
     * 换层级时不问节拍 —— 那是"事件"，不该消耗节拍额度（否则抵达那一帧刷完，
     * 紧接着的几帧会被自己刚消耗掉的额度挡住，看起来像"抵达后星图卡了一下"）。
     *
     * @param location 本帧的位置层级；`null` = 还没有会话，按"要刷"处理
     * @return true = 这一帧要重投影
     */
    fun starMapRefreshDue(location: WarpLocation?): Boolean {
        if (location == null) return true
        val changed = lastStarMapLocation != location
        lastStarMapLocation = location
        return changed || admitCadence(FrameTask.STAR_MAP_REFRESH)
    }

    /**
     * 现在是否已超预算（供 `RenderTierPump` 的 `budgetCeiling` 用）。
     *
     * 这一路信号此前**从未被赋值**，于是天体七档分级对真实帧时间完全无感。
     */
    val overBudget: Boolean
        get() = FrameScheduler.overBudget

    /** 打开 / 关掉自适应调度（`perf degrade on|off`）。 */
    fun setEnabled(enabled: Boolean) = FrameScheduler.setEnabled(enabled)

    /** 自适应调度的多行读数（`perf degrade`）。 */
    fun describe(): String = FrameScheduler.describe()

    /**
     * 清空压力统计（`perf degrade reset`）。
     *
     * 压力是指数平滑的，换机位后上一段场景会把 EMA 拖住几十帧；A/B 两臂必须从同一起点开始，
     * 否则读数比较的是"上一段场景的余温"。开关状态不动。
     */
    fun resetPressure() = FrameScheduler.reset()

    /** 清空位置记忆（切场景 / 读档）：下一帧必须重投影一次。 */
    fun reset() {
        lastStarMapLocation = null
        curtainUploaded = false
        dustDeferred = false
    }
}
