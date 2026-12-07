package com.spacetraveler.browser

import com.spacetraveler.media.MediaProjection

/**
 * 网页里检测到的一段视频**能不能被我们接管**，以及不能时的原因。
 *
 * 这个判定必须显式、可测：界面要据此决定"显示按钮"还是"显示一句原因"，
 * 而不是等用户点了没反应再来猜。
 */
enum class WebVideoTakeover {

    /** 有可直连的媒体地址，能交给我们的播放器。 */
    SUPPORTED,

    /** 源是 `blob:`：由页面用 MSE 拼接（多数流媒体站的常规形态），我们取不到可播地址。 */
    BLOB_SOURCE,

    /** 拿不到源地址（`<video>` 有画面但没有 `currentSrc`，常见于画布里合成的情况）。 */
    NO_SOURCE,

    /** 源是 `data:`：整段视频被内联进页面，引擎自己播得动，但平台播放器收不了这种地址。 */
    INLINE_DATA,

    /** 其它协议（自定义 scheme / 不认得的 scheme）。 */
    UNKNOWN_SCHEME,
}

/**
 * 视频在页面里的位置，坐标是**视口比例**（0..1）：左上角 + 宽高。
 *
 * 用比例而不是像素，是因为两侧的像素口径不同：内容脚本只知道 CSS 像素，
 * 宿主只知道自己的纹理像素（受 `devicePixelRatio` 与纹理宽度上限影响）。
 * 归一化之后宿主只需乘以自己的四边形尺寸，就能把浮层按钮贴到视频边上。
 *
 * 取值可能略微超出 0..1（视频被裁到视口外），使用方自行 clamp。
 */
data class WebVideoFrame(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    /** 太小的框（缩略图 / 1 px 广告）不值得贴按钮。 */
    val isUsable: Boolean
        get() = width > MIN_SIZE && height > MIN_SIZE

    private companion object {
        /** 小于视口 8% 的框：按钮会盖住视频本身，且说明它多半是预览位。 */
        const val MIN_SIZE = 0.08f
    }
}

/**
 * 网页里被检测到的一个视频，以及接管所需的全部信息。
 *
 * ## 它从哪来
 *
 * 内置扩展的内容脚本（`assets/browser/extension/content.js`）扫描页面里的 `<video>`，
 * 经后台脚本 `runtime.sendNativeMessage` 报给宿主；宿主侧由 `BrowserVideoBridge`
 * 转成不依赖平台的纯数据 —— 于是"能不能接管"可以在 JVM 上断言。
 *
 * ⚠️ GeckoView 136 的 `GeckoSession.MediaDelegate` 只有 `onRecordingStatusChanged`，
 * **没有** `onMediaAdd`（那是更新版本的 API）。所以探测必须靠扩展，不能等引擎回调。
 *
 * ## 为什么需要它（为什么不直接抓网页画面）
 *
 * 网页的像素属于引擎自己的 Surface，平台没有"往别人 Surface 里插一层"的合成入口；
 * 而 3D / 180° / 全景需要**逐眼**取半幅 + 球面投影，这是 `VideoMaterial` 的能力。
 * 所以正确形态是：页面负责发现（给地址），我们负责投影（用地址重新播一遍）。
 *
 * @param sourceUrl 页面给出的媒体地址；`null` = 页面没给
 * @param widthPx 视频像素宽（`0` = 元数据还没到）
 * @param heightPx 视频像素高（同上）
 * @param durationMs 时长毫秒（`0` = 未知，可能是直播流）
 * @param hasVideoTrack 是否含视频轨（false 一般是纯音频，不提供投影按钮）
 */
data class WebVideoOffer(
    val sourceUrl: String?,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val durationMs: Long = 0L,
    val hasVideoTrack: Boolean = true,
    val frame: WebVideoFrame? = null,
) {

    /** 接管判定（见 [WebVideoTakeover]）。 */
    val takeover: WebVideoTakeover
        get() {
            val url = sourceUrl?.trim()
            if (url.isNullOrEmpty()) return WebVideoTakeover.NO_SOURCE
            val lower = url.lowercase()
            return when {
                lower.startsWith("blob:") -> WebVideoTakeover.BLOB_SOURCE
                lower.startsWith("data:") -> WebVideoTakeover.INLINE_DATA
                PLAYABLE_SCHEMES.any { lower.startsWith(it) } -> WebVideoTakeover.SUPPORTED
                else -> WebVideoTakeover.UNKNOWN_SCHEME
            }
        }

    /** 能不能点 3D / 180° / 全景（纯音频不给投影入口）。 */
    val canTakeOver: Boolean
        get() = hasVideoTrack && takeover == WebVideoTakeover.SUPPORTED

    /** 面板宽高比；尺寸未知时退回 16:9，避免除零与"一条线"的网格。 */
    val aspect: Float
        get() =
            if (widthPx > 0 && heightPx > 0) widthPx.toFloat() / heightPx.toFloat()
            else DEFAULT_ASPECT

    /**
     * 给用户看的一句话原因（能接管时为空）。
     *
     * 写清"为什么不能"而不是"失败了"：这三类原因都不在我们这一侧，
     * 用户知道之后才不会再点第二次。
     */
    val blockReason: String?
        get() =
            when (takeover) {
                WebVideoTakeover.SUPPORTED -> null
                WebVideoTakeover.BLOB_SOURCE ->
                    "这段视频由网页自行拼接（blob:），无法交给空间播放器；可在页面里正常观看"
                WebVideoTakeover.NO_SOURCE ->
                    "没拿到这段视频的地址；可在页面里正常观看"
                WebVideoTakeover.INLINE_DATA ->
                    "视频被内联在网页里（data:），空间播放器收不了这种地址"
                WebVideoTakeover.UNKNOWN_SCHEME ->
                    "这段视频的地址不是常见协议，空间播放器打不开"
            }

    /**
     * 按地址里的线索**猜**一个合适的投影，作为按钮的默认选中项。
     *
     * 这是从 Wolvic 那套约定借来的：文件名里带 `180` / `360` / `sbs` / `tb` / `lr` 时，
     * 播放器可以先把投影预选好，用户不用在六个按钮里试。猜错也只是默认值，
     * 用户仍可以自己换 —— 所以这里**只做提示，不做门禁**。
     */
    val suggestedProjection: MediaProjection
        get() {
            val url = sourceUrl?.lowercase().orEmpty()
            val is180 = url.contains("180")
            val is360 = url.contains("360")
            val isSbs = url.contains("sbs") || url.contains("lr") || url.contains("left-right")
            val isTb = url.contains("tb") || url.contains("top-bottom") || url.contains("over-under")
            return when {
                is360 -> MediaProjection.PANORAMA_360
                is180 && isSbs -> MediaProjection.PANORAMA_180_SBS
                is180 -> MediaProjection.PANORAMA_180
                isSbs -> MediaProjection.FLAT_SBS
                isTb -> MediaProjection.FLAT_TB
                else -> MediaProjection.FLAT_MONO
            }
        }

    /**
     * 给界面看的短名字。
     *
     * 取地址最后一段并去掉查询串：网页视频的 `currentSrc` 常带签名与时戳
     * （`...?Expires=...&Signature=...`），整串显示出来既难看也泄露不了什么，
     * 但会挤掉按钮行。取不到时退回"网页视频"。
     */
    val displayName: String
        get() {
            val path = sourceUrl?.substringBefore('?')?.substringBefore('#').orEmpty()
            val last = path.trimEnd('/').substringAfterLast('/')
            return if (last.isBlank()) "网页视频" else last
        }

    private companion object {
        /** 平台播放器（`CypressMediaPlayer.setDataSource(String)`）能直接打开的协议。 */
        val PLAYABLE_SCHEMES: List<String> =
            listOf("http://", "https://", "file://", "content://")

        /** 尺寸未知时的兜底宽高比。 */
        const val DEFAULT_ASPECT: Float = 16f / 9f
    }
}
