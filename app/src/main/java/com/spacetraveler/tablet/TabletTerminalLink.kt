package com.spacetraveler.tablet

import android.util.Log

/**
 * 「打开平板终端」的**跨容器请求通道**。
 *
 * ## 为什么需要一个进程内通道
 *
 * 按钮在默认 `WindowContainer`（`content/HomePage.kt`），平板在 `Stage`
 * （`content/UniverseStage.kt`）。两者是**两个独立的 Compose 树**，
 * 没有共同的可组合父节点可以挂状态；平台也没有提供"给 Stage 传参数并打开"的公开入口。
 *
 * 所以这里用一个**单一用途、类型化**的注册表：
 *
 * - Stage 侧在组合好之后 [register] 一个处理器；
 * - 默认窗口侧点按钮时 [requestShow]；
 * - Stage 还没起来时请求先挂起（[pending]），等 [register] 时立刻补发一次。
 *
 * 这不是"万能事件总线"：只有一个事件、一个处理器、没有负载。
 * 有意不把它做成 `object AppState { var ... }` 那种什么都往里塞的单例。
 *
 * 线程约定：只在主线程调用（Compose 点击与 Stage 组合都在主线程）。
 */
object TabletTerminalLink {

    /** 当前 Stage 侧处理器；`null` = Stage 还没组合好。 */
    private var handler: (() -> Unit)? = null

    /** 是否有"还没被消费"的请求。Stage 起来之前点的按钮都记在这里。 */
    private var pending = false

    /**
     * 注册处理器（Stage 侧调用）。
     *
     * 若此前已有挂起的请求，立刻补发一次 —— 用户点了按钮才等 Stage 起来的那 1–2 s 里，
     * 请求不能丢。
     *
     * @param onRequest 把平板搬到玩家附近；必须能在主线程同步执行
     */
    fun register(onRequest: () -> Unit) {
        handler = onRequest
        if (pending) {
            pending = false
            Log.i(TAG_TABLET_LINK, "TABLET-TERMINAL: 消费挂起请求（Stage 已就绪）")
            onRequest()
        }
    }

    /**
     * 注销处理器（Stage 拆除时调用）。
     *
     * 用引用比较而不是无条件置空：万一旧 Stage 的 `onDispose` 晚于新 Stage 的注册，
     * 无条件置空会把新处理器一起清掉。
     *
     * @param onRequest 之前 [register] 进去的同一个实例
     */
    fun unregister(onRequest: () -> Unit) {
        if (handler === onRequest) handler = null
    }

    /** 请求"显示 / 刷新平板终端"。Stage 未就绪时挂起。 */
    fun requestShow() {
        val current = handler
        if (current != null) {
            current()
            return
        }
        pending = true
        Log.i(TAG_TABLET_LINK, "TABLET-TERMINAL: Stage 未就绪，请求已挂起")
    }
}

private const val TAG_TABLET_LINK = "SpaceTraveler"
