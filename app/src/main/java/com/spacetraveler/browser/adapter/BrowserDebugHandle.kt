package com.spacetraveler.browser.adapter

import android.util.Log
import com.spacetraveler.browser.BrowserSessionState
import com.spacetraveler.media.adapter.parseProjection

/**
 * 浏览器窗口的**调试后门**：让脚本能导航、读状态、发起接管。
 *
 * ## 为什么必须有它
 *
 * 产品入口是"点平板上的多媒体浏览器图标 → 窗口展开 → 在地址栏敲字 → 点视频按钮"。
 * 而这块屏是空间里的 3D 面，`adb shell input tap` 打不进去（KB C13 实测）。
 * 没有这个后门，模拟器里只能验到"窗口开出来了"，验不到"网页画出来了、视频检测到了、
 * 能被 180° / 全景接管"——那正是这次要验的三件事。
 *
 * ## 边界（与 `first-principles` §四一致）
 *
 * 只调**产品路径上的同一组接口**：`BrowserSessionState.submitAddress` /
 * `requestPlayback` 与 `GeckoBrowserEngine.loadUri`。不摆位、不改投影、
 * 不替用户挑片（`play` 用的是扩展已经检测到的那一条）。
 *
 * 线程：只允许在主线程调用（调试指令在帧循环里执行）；`GeckoSession` 也要求主线程。
 */
object BrowserDebugHandle {

    /** 当前打开的浏览器状态；`null` = 窗口没开。 */
    @Volatile
    private var state: BrowserSessionState? = null

    /** 当前打开的引擎；`null` = 窗口没开或引擎不可用。 */
    @Volatile
    private var engine: GeckoBrowserEngine? = null

    /**
     * 窗口组合时登记（`BrowserHostPage` 调用）。
     *
     * 同一个快照在多次重组里会重复调用，这里只覆盖引用，不产生副作用。
     */
    fun attach(state: BrowserSessionState, engine: GeckoBrowserEngine?) {
        this.state = state
        this.engine = engine
    }

    /** 窗口关闭时注销（同一个 `state` 才清，避免关旧窗时把新窗的登记抹掉）。 */
    fun detach(state: BrowserSessionState) {
        if (this.state === state) {
            this.state = null
            engine = null
        }
    }

    /**
     * 执行一条调试动作。
     *
     * @param action `nav` / `state` / `play` / `home` / `hub`
     * @param argument `nav` 是地址；`play` 是投影（序号或名字，见 `parseProjection`）
     * @return 一行给人看的结果（失败时以"失败："开头）
     */
    fun command(action: String, argument: String?): String {
        val current = state ?: return "失败：浏览器窗口没打开（先 media open）"
        return when (action) {
            "state" -> {
                val snapshot = current.snapshot
                val offers = snapshot.offers
                val first = offers.firstOrNull()
                "browser state：${current.readout()} " +
                    "可接管=${snapshot.takeableOffers.size} " +
                    "首条=${first?.sourceUrl ?: "-"} " +
                    "位置=${first?.frame ?: "-"} " +
                    "在播=${snapshot.mediaActive}"
            }
            "nav" -> {
                val target = argument?.trim().orEmpty()
                if (target.isEmpty()) return "失败：nav 需要地址（如 http://10.0.2.2:8000/page.html）"
                // 只改状态：真正的 `loadUri` 由页面层的 `LaunchedEffect(currentUrl, loadGeneration)`
                // 统一发出。两边都调会让同一次导航加载两遍（第二次把进度打回 0%）。
                val url = current.submitAddress(target)
                    ?: return "失败：地址解析不出来（$target）"
                "browser nav：已请求加载 $url"
            }
            "home" -> {
                current.goHome()
                "browser home：已回首页"
            }
            "hub" -> {
                current.openHub()
                "browser hub：已打开「流媒体播放」"
            }
            "back" -> {
                // 与窗口里「← 返回浏览」同一个入口（`BrowserSessionState.leavePlayer`）：
                // 只改形态、不重新加载，用来验"返回浏览不丢页面状态"。
                current.leavePlayer()
                "browser back：已回到 ${current.readout()}"
            }
            "play" -> {
                val projection = parseProjection(argument)
                    ?: return "失败：投影参数不认识（$argument）；可用 平面 / 左右 / 上下 / 180 / 180 3D / 360 或 0..5"
                val offer = current.snapshot.takeableOffers.firstOrNull()
                    ?: return "失败：当前页面没有可接管的视频（等扩展上报，或页面里没有 <video>）"
                val request = current.requestPlayback(offer, projection)
                    ?: return "失败：接管被拒绝（${offer.blockReason ?: "不可接管"}）"
                "browser play：已请求 ${request.projection.logName} 播放 ${request.title}"
            }
            "pixels" -> {
                val attached = engine ?: return "失败：引擎不可用"
                attached.probePixels()
            }
            else -> "失败：不认识的动作「$action」；可用 nav / state / play / home / hub / back / pixels"
        }
    }

    /** 窗口是否打开（调试指令据此给出更准的提示）。 */
    fun isAttached(): Boolean = state != null
}
