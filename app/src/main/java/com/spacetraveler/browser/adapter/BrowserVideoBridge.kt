package com.spacetraveler.browser.adapter

import android.util.Log
import org.mozilla.gecko.util.GeckoBundle
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import com.spacetraveler.browser.BrowserVideoReport

/**
 * 内置视频探测扩展的**装配处**：装扩展、接原生消息、把消息派给当前引擎。
 *
 * ## 为什么是单例
 *
 * 扩展挂在 `GeckoRuntime` 上（进程一份），而消息的接收方是"当前打开的那个浏览器会话"。
 * 所以这里存一张**进程级的派发表**，由 `GeckoBrowserEngine` 在创建时登记、销毁时注销。
 *
 * ## 为什么不把消息直接给 Compose
 *
 * 领域层（`com.spacetraveler.browser`）不认得 Gecko 类型。这一层负责两件事：
 * 1. 平台对象（`GeckoBundle`）→ 纯 `Map`；
 * 2. 纯 `Map` → [BrowserVideoReport]（解析失败只记日志，不抛）。
 *
 * 于是"消息怎么解析"可以在 JVM 上测（`BrowserVideoReport.fromWire`），
 * 这一层只剩不可测的胶水。
 */
object BrowserVideoBridge {

    private const val TAG = "SpaceTraveler"

    /** 扩展在 APK 里的位置（`assets/` 在 `resource://android/` 下的固定映射）。 */
    private const val EXTENSION_URI = "resource://android/assets/browser/extension/"

    /** 扩展 id，必须与 `manifest.json` 的 `browser_specific_settings.gecko.id` 一致。 */
    private const val EXTENSION_ID = "spacetraveler-video@local"

    /** 原生消息的应用名，必须与 `background.js` 的 `sendNativeMessage(...)` 一致。 */
    private const val NATIVE_APP = "spacetraveler"

    /** 日志里最多打几条探测消息（每 800 ms 一条，全打会刷屏）。 */
    private const val MESSAGE_LOG_LIMIT = 6

    /** 当前登记的接收者（同一时刻只会有一个浏览器窗口）。 */
    @Volatile
    private var sink: ((BrowserVideoReport) -> Unit)? = null

    /** 已装好的扩展；`null` = 还没装或安装失败。 */
    @Volatile
    private var extension: WebExtension? = null

    /** 扩展是否已就绪（内容脚本从这一刻起才会被注入到新加载的文档）。 */
    @Volatile
    private var ready: Boolean = false

    /** 就绪时要通知一次的回调（引擎用它决定要不要重载"抢跑"的页面）。 */
    @Volatile
    private var onReady: (() -> Unit)? = null

    /**
     * 登记接收者。
     *
     * @param target 收到探测结果时调用；传 `null` 表示这一层不再关心（引擎销毁）
     */
    fun setSink(target: ((BrowserVideoReport) -> Unit)?) {
        sink = target
    }

    /**
     * 登记"扩展就绪"回调（只保留一个：同一时刻只有一个浏览器窗口）。
     *
     * 用途见 `GeckoBrowserEngine.reloadIfLoadedBeforeExtensionReady`：扩展装好之前加载的
     * 文档里没有内容脚本，只能重载一次才有视频按钮。
     */
    fun setOnReady(callback: (() -> Unit)?) {
        onReady = callback
    }

    /** 扩展是否已就绪。 */
    fun isReady(): Boolean = ready

    /**
     * 装内置扩展（幂等：同一个运行时只装一次）。
     *
     * 失败**不阻断**浏览器：没有扩展就没有视频浮层按钮，网页本身仍能正常浏览。
     *
     * @param runtime 已经初始化好的运行时
     */
    fun ensureInstalled(runtime: GeckoRuntime) {
        if (extension != null) return
        runtime.webExtensionController
            .ensureBuiltIn(EXTENSION_URI, EXTENSION_ID)
            .accept(
                { installed ->
                    if (installed == null) {
                        Log.w(TAG, "BROWSER: 视频探测扩展未装上（ensureBuiltIn 返回 null）")
                        return@accept
                    }
                    extension = installed
                    installed.setMessageDelegate(DELEGATE, NATIVE_APP)
                    ready = true
                    Log.i(TAG, "BROWSER: 视频探测扩展已就绪 ${installed.id}")
                    // 回调只该触发一次；先置空再调用，避免重入（回调里会 reload 页面）。
                    val listener = onReady
                    onReady = null
                    listener?.invoke()
                },
                { error ->
                    // 常见原因：assets 路径写错 / manifest 不合法。日志给出足够定位的信息。
                    Log.w(TAG, "BROWSER: 视频探测扩展安装失败 -> ${error?.message}")
                },
            )
    }

    /** 原生消息接收器：摊平字段后交给纯解析函数。 */
    private val DELEGATE =
        object : WebExtension.MessageDelegate {
            /** 已经打印过几条消息：只打前几条，防止每 800 ms 刷屏。 */
            private var loggedCount: Int = 0

            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender,
            ): org.mozilla.geckoview.GeckoResult<Any>? {
                val wire = flatten(message)
                val report = runCatching { BrowserVideoReport.fromWire(wire) }.getOrNull()
                if (loggedCount < MESSAGE_LOG_LIMIT) {
                    loggedCount++
                    // 有这条日志才能分辨两种"没有按钮"：消息根本不来（扩展/原生通道问题），
                    // 还是来了但解析不出（字段格式问题）。
                    Log.i(
                        TAG,
                        "BROWSER: 探测消息#$loggedCount app=$nativeApp 类型=${message?.javaClass?.simpleName} " +
                            "字段=${wire.keys} 解析=${report != null}",
                    )
                }
                if (report == null) {
                    // 不是本扩展的消息 / 版本不认得：静默丢弃，别把日志刷满（每 800 ms 一条）。
                    return null
                }
                sink?.invoke(report)
                // 返回 null = 不同步回消息正文；内容脚本不需要答复。
                return null
            }

            override fun onConnect(port: WebExtension.Port) {
                // 本扩展只用 sendMessage / sendNativeMessage，不开长连接。
            }
        }

    /**
     * 把平台消息对象摊平成 `Map<String, Any?>`（嵌套 bundle / JSON 对象也摊平）。
     *
     * GeckoView 136 实测把扩展的消息交给 `MessageDelegate` 时是
     * **`org.json.JSONObject`**（不是 `GeckoBundle`）—— 只认 `GeckoBundle` 会让
     * 每条消息都摊成空表，表现为日志里 `字段=[] 解析=false`
     * （2026-12-07 实测，见 `docs/knowledge-base/pico-spatial-runtime/07-window-and-video.md`）。
     * 两种都支持，谁先出现都不影响。
     */
    internal fun flatten(message: Any?): Map<String, Any?> =
        when (message) {
            is GeckoBundle -> flattenBundle(message)
            is org.json.JSONObject -> flattenJson(message)
            is Map<*, *> -> message.entries.associate { (key, value) -> key.toString() to flattenValue(value) }
            else -> emptyMap()
        }

    /** 单个 JSON 对象的摊平（见 [flatten]）。 */
    private fun flattenJson(json: org.json.JSONObject): Map<String, Any?> {
        val keys = json.keys()
        val result = LinkedHashMap<String, Any?>()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = flattenValue(json.opt(key))
        }
        return result
    }

    /** 单个 bundle 的摊平（见 [flatten]）。 */
    private fun flattenBundle(bundle: GeckoBundle): Map<String, Any?> {
        val keys = bundle.keys() ?: return emptyMap()
        val result = LinkedHashMap<String, Any?>(keys.size)
        keys.forEach { key -> result[key] = flattenValue(bundle.get(key)) }
        return result
    }

    /** 嵌套值：bundle / JSON 对象继续摊平，数组逐项摊平，其余原样带回。 */
    private fun flattenValue(value: Any?): Any? =
        when (value) {
            is GeckoBundle -> flattenBundle(value)
            is org.json.JSONObject -> flattenJson(value)
            is org.json.JSONArray -> (0 until value.length()).map { flattenValue(value.opt(it)) }
            is Array<*> -> value.map { flattenValue(it) }
            else -> value
        }
}
