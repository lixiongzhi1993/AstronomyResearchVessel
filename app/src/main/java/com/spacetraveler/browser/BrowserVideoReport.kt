package com.spacetraveler.browser

/**
 * 内置扩展上报的**一帧探测结果**（纯数据，可 JVM 断言）。
 *
 * ## 为什么走 `Map` 而不是 `JSONObject`
 *
 * 单位测试里 `android.jar` 的方法一律返回默认值（`returnDefaultValues = true`），
 * `JSONObject.getString(...)` 在 JVM 上会拿到 `null`，于是"解析"这条最该被测的逻辑
 * 反而测不了。所以适配层先把平台对象摊成 `Map<String, Any?>`，本类只吃 `Map`。
 *
 * ## 容错口径
 *
 * 扩展与宿主是**两套独立演进**的东西（扩展能单独更新），所以这里对字段一律宽容：
 * 缺字段用默认值、类型不对就当缺失。唯一不肯放过的是"没有任何可用信息"——
 * 那种情况返回 `null`，让上层保持上一帧而不是清空。
 *
 * @param pageUrl 上报时页面的地址（顶层框架的 `location.href`）
 * @param mediaActive 页面里是否有视频正在播（浮层缺席时的补漏信号）
 * @param item 最值得接管的那一个视频；`null` = 这一帧没找到视频
 */
data class BrowserVideoReport(
    val pageUrl: String?,
    val mediaActive: Boolean,
    val item: BrowserVideoItem?,
) {

    /** 转成可接管的视频描述；没有视频时 `null`。 */
    fun toOffer(): WebVideoOffer? =
        item?.let { found ->
            WebVideoOffer(
                sourceUrl = found.sourceUrl,
                widthPx = found.widthPx,
                heightPx = found.heightPx,
                durationMs = found.durationMs,
                hasVideoTrack = true,
                frame = found.frame,
            )
        }

    /**
     * 这条上报是否属于当前页。
     *
     * 为什么要卡一道：扩展每 800 ms 报一次，导航到新页的瞬间可能收到**上一条**页面的
     * 探测结果 —— 不拦就会在新页面上显示"上一页视频"的按钮，点了播的是旧视频。
     *
     * 只比 **origin**（`scheme://host`）而不是整条 URL：重定向会换路径与查询串，
     * 卡太死会把自己的报告全部丢掉。跨站重定向时丢掉一条也无所谓 ——
     * 新页面下一次上报（≤800 ms）会带着自己的 origin 回来，自愈。
     */
    fun matchesPage(currentUrl: String?): Boolean {
        val reported = pageUrl ?: return true
        val current = currentUrl ?: return true
        return originOf(reported) == originOf(current)
    }

    companion object {

        /** 扩展消息的版本标记字段名（见 `content.js` 的 `spoVideo: 1`）。 */
        private const val KEY_VERSION = "spoVideo"

        /** 支持的消息版本；不认得的版本一律忽略（避免新版扩展把旧宿主带崩）。 */
        private const val SUPPORTED_VERSION = 1

        /**
         * 取地址的 origin（`scheme://host:port`）；没有 `scheme://` 的（`about:blank` 等）
         * 退化成"去掉查询串的整条地址"。
         */
        private fun originOf(url: String): String {
            val schemeEnd = url.indexOf("://")
            if (schemeEnd <= 0) return url.substringBefore('?').substringBefore('#')
            val authorityStart = schemeEnd + 3
            val slash = url.indexOf('/', authorityStart)
            return if (slash < 0) url else url.substring(0, slash)
        }

        /**
         * 解析一条原生消息。
         *
         * @param wire 适配层摊平的字段表
         * @return 解析结果；不是本扩展的消息、或版本不认得时 `null`
         */
        fun fromWire(wire: Map<String, Any?>): BrowserVideoReport? {
            if (toInt(wire[KEY_VERSION]) != SUPPORTED_VERSION) return null
            val itemMap = wire["item"] as? Map<*, *>
            val item = itemMap?.let { BrowserVideoItem.fromWire(it) }
            return BrowserVideoReport(
                pageUrl = (wire["pageUrl"] as? String)?.takeIf { it.isNotBlank() },
                mediaActive = wire["mediaActive"] as? Boolean ?: false,
                item = item,
            )
        }

        /** 数值字段统一收口：`Double` / `Int` / `Long` / 数字字符串都能读。 */
        internal fun toInt(value: Any?): Int? =
            when (value) {
                is Number -> value.toInt()
                is String -> value.toDoubleOrNull()?.toInt()
                else -> null
            }

        /** 同上，浮点版。 */
        internal fun toFloat(value: Any?): Float? =
            when (value) {
                is Number -> value.toFloat()
                is String -> value.toDoubleOrNull()?.toFloat()
                else -> null
            }
    }
}

/**
 * 一条视频的探测信息。
 *
 * @param sourceUrl 页面给出的媒体地址（`currentSrc`）；空串按"没给"处理
 * @param widthPx 视频像素宽（`0` = 元数据未到）
 * @param heightPx 视频像素高
 * @param durationMs 时长毫秒（`0` = 未知，可能是直播）
 * @param frame 视频在视口里的位置（比例坐标）
 * @param playing 是否正在播
 */
data class BrowserVideoItem(
    val sourceUrl: String?,
    val widthPx: Int,
    val heightPx: Int,
    val durationMs: Long,
    val frame: WebVideoFrame?,
    val playing: Boolean,
) {

    companion object {

        /** 从摊平的字段表解析一条视频；任何字段缺失都用默认值。 */
        fun fromWire(raw: Map<*, *>): BrowserVideoItem {
            val left = BrowserVideoReport.toFloat(raw["left"])
            val top = BrowserVideoReport.toFloat(raw["top"])
            val frameWidth = BrowserVideoReport.toFloat(raw["frameWidth"])
            val frameHeight = BrowserVideoReport.toFloat(raw["frameHeight"])
            val frame =
                if (left != null && top != null && frameWidth != null && frameHeight != null) {
                    WebVideoFrame(left = left, top = top, width = frameWidth, height = frameHeight)
                } else {
                    null
                }
            // 秒 → 毫秒：扩展报的是 `video.duration`（秒，Double）。
            val durationSeconds = BrowserVideoReport.toFloat(raw["duration"]) ?: 0f
            return BrowserVideoItem(
                sourceUrl = (raw["src"] as? String)?.takeIf { it.isNotBlank() },
                widthPx = BrowserVideoReport.toInt(raw["width"])?.coerceAtLeast(0) ?: 0,
                heightPx = BrowserVideoReport.toInt(raw["height"])?.coerceAtLeast(0) ?: 0,
                durationMs =
                    if (durationSeconds.isFinite() && durationSeconds > 0f) {
                        (durationSeconds * 1000f).toLong()
                    } else {
                        0L
                    },
                frame = frame,
                playing = raw["playing"] as? Boolean ?: false,
            )
        }
    }
}
