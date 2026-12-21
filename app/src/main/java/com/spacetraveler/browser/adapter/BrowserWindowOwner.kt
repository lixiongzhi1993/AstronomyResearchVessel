package com.spacetraveler.browser.adapter

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.spacetraveler.browser.BrowserMode
import com.spacetraveler.browser.BrowserSessionState
import com.spacetraveler.browser.BrowserVideoReport

/**
 * 浏览器窗口的**进程级所有者**：会话状态 + 网页引擎，活过窗口的重建。
 *
 * ## 为什么不能把状态放在窗口组合里
 *
 * 窗口（`MediaPanelSpec.WINDOW_ID`）长在 Stage 的组合树里。进入 180°/360° 沉浸播放要
 * `closeStage()`（平台同一时刻只允许一个 Stage，ADR-0004 C2），那棵树连同窗口一起销毁；
 * 返回时重开 Stage，窗口是**新的一份组合**。
 *
 * 2026-12-07 模拟器实测：状态放在窗口里时，每次从沉浸返回都会新建 `BrowserSessionState`
 * 与 `GeckoSession`，页面被重新加载（`BROWSER: loadUri` 紧跟 `MEDIA-STAGE: 已打开 UniverseStage`），
 * 用户看到的是"回来以后页面从头加载"，而且这次重载正好撞上场景重建，把模拟器 GL 编码器
 * 压到栈溢出（`libGLESv2_enc.so gfxcpp_preprocess`）。用户的要求是"返回不丢列表或页面状态"，
 * 所以状态必须活过窗口。
 *
 * ## 生命周期
 *
 * | 事件 | 动作 |
 * | --- | --- |
 * | 窗口第一次组合 | [attach]：建引擎（若还没有）、装观察者、登记调试后门 |
 * | 切换形态（网页 ↔ 播放器 / 首页） | 不动：只由页面层摘/挂渲染目标 |
 * | 窗口组合被销毁（Stage 切换 / 关窗） | 页面层 [GeckoBrowserEngine.detachSurface]；随后 [scheduleIdleDispose] |
 * | 60 s 内窗口重新组合 | 取消销毁，会话原样复用（页面不重载） |
 * | 超时仍未回来 / 进程退出 | [disposeNow] 释放会话（runtime 留着） |
 *
 * ## 唯一写者
 *
 * [state] 仍由 `BrowserSessionState` 独占写；本对象只持有引用并负责把引擎回调接到它上面。
 * 引擎归本对象所有，窗口层只借来用，**不得** dispose。
 */
object BrowserWindowOwner {

    private const val TAG = "SpaceTraveler"

    /**
     * 关窗后引擎保留多久。
     *
     * 只用来覆盖"进沉浸 → 返回"这一段：实测这一段约 2–6 s（关 Stage + 重开 + 重建场景）。
     * 60 s 足够覆盖慢场景，又不至于让一个关掉的窗口把 Gecko 会话（约百 MB）挂一整天。
     */
    private const val IDLE_DISPOSE_DELAY_MS = 60_000L

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 浏览器会话状态；进程级唯一，窗口重建不清空（网址 / 标签 / 播放来源都在这里）。 */
    val state: BrowserSessionState = BrowserSessionState()

    /** 当前引擎；`null` = 还没建或已被空闲回收。只在主线程读写。 */
    private var engine: GeckoBrowserEngine? = null

    /**
     * 浏览器窗口现在**挂在场景里**（组合树里有一份）。
     *
     * 与 [engine] 分开：从沉浸播放返回时窗口要重新组合，而引擎一直在。
     * `@Volatile` 因为帧循环（Stage 线程）会读、窗口组合（主线程）会写。
     */
    @Volatile
    private var windowAttached: Boolean = false

    /**
     * 浏览器是不是**正在占着玩家的视野**（供自适应调度判「窗外还需不需要全精度」）。
     *
     * ## 四种形态为什么不是同一个答案
     *
     * | 形态 | 占视野 | 为什么 |
     * | --- | --- | --- |
     * | [BrowserMode.PLAYER] | 是 | 沉浸播放时 Stage 都关了，但它正盖满整个视野 |
     * | [BrowserMode.WEB] / [BrowserMode.HUB] | **挂着才算** | 窗口关掉后会话还在（60 s 保留期），不判"挂着"就会一直误降 |
     * | [BrowserMode.HOME] | 否 | 首页是"准备做事"的状态，玩家多半马上要关掉或点开一页 |
     *
     * 这条判据只到"有没有盖住视野"这一级，判不出"盖住了多少"：
     * `WindowContainerParamsUpdater` 只有 4 个 setter，拿不到窗口位姿。
     * 真正的兜底在帧循环那边 —— 玩家一转头看舷窗，`gazeWindowCount > 0` 立刻解除降档。
     */
    val occupiesView: Boolean
        get() =
            when (state.snapshot.mode) {
                // 沉浸播放：窗口随 Stage 一起被关掉，但它就是玩家眼前的全部内容
                BrowserMode.PLAYER -> true
                // 网页 / 流媒体页：只有窗口真的挂在场景里才算占视野
                BrowserMode.WEB, BrowserMode.HUB -> windowAttached
                BrowserMode.HOME -> false
            }

    /** 已排队的空闲销毁任务（重新 attach 时取消）。 */
    private var idleDispose: Runnable? = null

    /**
     * 窗口组合时调用：确保引擎存在并装好观察者，登记调试后门。
     *
     * 可重入（每次窗口组合都会调）：已经有机票就直接复用，不会重建会话。
     *
     * @param context 用来惰性初始化 `GeckoRuntime`（应用级单例，见 [BrowserEngineHost]）
     * @return 引擎；`null` = GeckoRuntime 起不来（调用方据此显示错误，不是黑屏）
     */
    fun attach(context: Context): GeckoBrowserEngine? {
        cancelIdleDispose()
        // 窗口又挂上来了：自适应调度的"浏览器占视野"判据从这一刻起生效
        windowAttached = true
        engine?.let { existing ->
            BrowserDebugHandle.attach(state, existing)
            return existing
        }
        val runtime = BrowserEngineHost.ensureStarted(context) ?: return null
        val created = GeckoBrowserEngine(runtime)
        created.observer =
            object : GeckoBrowserEngine.Observer {
                override fun onLocationChanged(url: String) {
                    state.onLocationChanged(url)
                }

                override fun onNavigationCapabilityChanged(canBack: Boolean, canForward: Boolean) {
                    state.onNavigationCapabilityChanged(canBack, canForward)
                }

                override fun onProgress(progress: Int) {
                    state.onProgress(progress)
                }

                override fun onMediaActive(active: Boolean) {
                    state.onMediaActive(active)
                }

                override fun onVideoReport(report: BrowserVideoReport) {
                    // 只认当前页上报（防止导航瞬间把上一页的视频按钮画到新页面上）。
                    if (!report.matchesPage(state.snapshot.currentUrl)) return
                    state.onOffersChanged(listOfNotNull(report.toOffer()))
                    // 扩展说"在播"就当在播；说"没在播"不反向清掉引擎的信号：
                    // 页面上可能有引擎能听到、扩展没扫到的媒体（如 WebAudio）。
                    if (report.mediaActive) state.onMediaActive(true)
                }

                override fun onPageCrashed(reason: String) {
                    state.onEngineProblem("网页中断：$reason（可在地址栏重新打开）")
                }
            }
        engine = created
        // 调试后门跟着引擎走：窗口被 Stage 切换拆掉时，`media browser` 仍能读到状态
        // （这轮验证需要"播放中 / 返回后"都能读），所以登记放在所有者这一层。
        BrowserDebugHandle.attach(state, created)
        Log.i(TAG, "BROWSER: 浏览器所有者已持有引擎（窗口重挂不重建会话）")
        return created
    }

    /** 窗口组合被销毁：停掉后台活动，给引擎一个保留期，超时才真正释放。 */
    fun scheduleIdleDispose(reason: String) {
        windowAttached = false
        engine?.setActive(false)
        cancelIdleDispose()
        val task = Runnable {
            Log.i(TAG, "BROWSER: 空闲保留超时（$reason），释放浏览器引擎与会话")
            disposeNow()
        }
        idleDispose = task
        mainHandler.postDelayed(task, IDLE_DISPOSE_DELAY_MS)
    }

    /** 立即释放（进程退出 / 空闲超时）。之后下一次窗口组合会重新建会话。 */
    fun disposeNow() {
        cancelIdleDispose()
        engine?.detachSurface()
        engine?.dispose()
        engine = null
        BrowserDebugHandle.detach(state)
        // 状态保留：网址与标签仍然有效，重开会话后重新加载当前页即可。
        // 不在这里 `state.goHome()` —— 用户"关掉窗口再打开"期望回到上次的页面。
    }

    /** 引擎是否已经建好（调试 / 读数用）。 */
    fun engineOrNull(): GeckoBrowserEngine? = engine

    private fun cancelIdleDispose() {
        idleDispose?.let { mainHandler.removeCallbacks(it) }
        idleDispose = null
    }
}
