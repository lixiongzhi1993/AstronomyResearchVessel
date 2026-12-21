package com.spacetraveler.browser

import com.spacetraveler.media.MediaProjection

/**
 * 浏览器窗口当前显示的是**哪一页**。
 *
 * 四种形态共用一个窗口（`WindowContainer`），因为用户要的是"展开在眼前的浏览器窗口"，
 * 而不是四个各自漂浮的窗口。
 */
enum class BrowserMode {

    /** 首页：地址栏 + 标签行 + 快捷卡片（原生 Compose，不是网页）。 */
    HOME,

    /** 正在看网页：3D 四边形上是引擎画出来的页面。 */
    WEB,

    /** 「流媒体播放」：本机视频 + SMB + WebDAV 的列表（原生 Compose）。 */
    HUB,

    /** 播放器：接管了一个网页视频 / 本地视频，画面归 `MediaScreenPage`。 */
    PLAYER,
}

/**
 * 一次"把这个视频交给空间播放器"的请求。
 *
 * ## 为什么要有这个中间对象
 *
 * 网页里点一下按钮，要跨过三层：扩展的内容脚本 → 原生消息 → 浏览器页面 → 播放器。
 * 中间任何一层都不该直接摸播放器（那是 `MediaPlayerRig` 的唯一职责），
 * 所以只传一个**纯数据请求**，由 `BrowserHostPage` 在最外层决定"切到播放器形态"。
 *
 * @param url 可直连的媒体地址（`WebVideoTakeover.SUPPORTED` 才允许走到这里）
 * @param projection 用户点的那个按钮对应的投影
 * @param title 给读数看的短名（网页标题或文件名，可为空）
 */
data class BrowserPlaybackRequest(
    val url: String,
    val projection: MediaProjection,
    val title: String,
)

/**
 * 浏览器窗口的**唯一状态**（不可变快照 + 纯转移）。
 *
 * ## 为什么单独一层
 *
 * 地址栏、标签行、前进后退、网页地址、视频浮层按钮、播放器切换 —— 这些状态互相牵连
 * （例如"换页要清掉上一页的视频按钮"），散在 Compose 里必然出现互相矛盾的中间态。
 * 这里把它们收成一份快照，每条转移都是纯函数，于是可以直接 JVM 断言。
 *
 * ## 不做什么
 *
 * 不碰引擎、不碰播放器、不碰平台：真正的副作用由 `BrowserScreenPage` / `BrowserHostPage`
 * 读快照后执行（"唯一写者 + 读快照"）。所以删掉适配层，这个类仍可编译、仍可测。
 *
 * @param mode 当前形态（见 [BrowserMode]）
 * @param addressText 地址栏里的文本（用户正在输入的内容；导航后回显目标地址）
 * @param currentUrl 当前网页地址（首页 / 流媒体页为 `null`）
 * @param userTiles 用户自己加的标签（固定第一位不在里面）
 * @param history 前进后退栈
 * @param progress 加载进度 0..100
 * @param pageTitle 页面标题（136 版引擎不给标题，当前由扩展或地址兜底）
 * @param offers 当前页面里检测到的视频（最新的在前）
 * @param mediaActive 引擎报告"页面有媒体在播"（浮层按钮缺席时的补漏信号）
 * @param notice 一行给用户看的说明（不能接管的原因 / 加载失败 / 引擎不可用）
 * @param playback 播放器形态要播的东西（`null` = 不在播）
 * @param loadGeneration 每提交一次导航就 +1；页面层据此决定"要不要再喂一次地址"
 */
data class BrowserSnapshot(
    val mode: BrowserMode = BrowserMode.HOME,
    val addressText: String = "",
    val currentUrl: String? = null,
    val userTiles: List<BrowserTile> = emptyList(),
    val history: BrowserHistory = BrowserHistory(),
    val progress: Int = 100,
    val pageTitle: String = "",
    val offers: List<WebVideoOffer> = emptyList(),
    val mediaActive: Boolean = false,
    val notice: String? = null,
    val playback: BrowserPlaybackRequest? = null,
    val loadGeneration: Int = 0,
    /**
     * 浏览器导航条 / 标签行是否可见。
     *
     * `false` = **影院模式**：整条 chrome 收起，网页占满整块窗口。
     * 为什么放在快照而不是窗口内的局部状态：进 180°/360° 沉浸要关 Stage，
     * 窗口是新的一份组合；放在这里才能"回来还是影院态"，也让调试通道读得到
     * （空间窗口截图抓不到 2D 层，KB C20）。
     */
    val chromeVisible: Boolean = true,
    val engineBack: Boolean? = null,
    val engineForward: Boolean? = null,
    val lastWebUrl: String? = null,
) {

    /** 首页标签行（固定第一位永远是「流媒体播放」）。 */
    val tiles: List<BrowserTile>
        get() = BrowserHomeTiles.normalize(userTiles)

    /** 能不能后退。 */
    val canGoBack: Boolean
        get() = engineBack ?: history.canGoBack

    /** 能不能前进。 */
    val canGoForward: Boolean
        get() = engineForward ?: history.canGoForward

    /** 正在加载（进度条只在加载时出现）。 */
    val isLoading: Boolean
        get() = progress in 1..99

    /** 当前页里**能接管**的视频（浮层按钮只给这几条）。 */
    val takeableOffers: List<WebVideoOffer>
        get() = offers.filter { it.canTakeOver }

    /** 有没有"检测到视频但不能接管"的（用来显示一行原因）。 */
    val blockedOffer: WebVideoOffer?
        get() = offers.firstOrNull { !it.canTakeOver && it.hasVideoTrack }
}

/**
 * 浏览器状态的**唯一写者**：界面意图与引擎回调都只经过这里。
 *
 * 线程约束：只在主线程调用（Compose 事件与 Gecko 委托都在主线程）。
 */
class BrowserSessionState {

    /** 当前快照；每次转移后重建（不可变，界面按引用比较重组）。 */
    var snapshot: BrowserSnapshot = BrowserSnapshot()
        private set

    /** 快照变化的监听器（只读订阅）。 */
    private val listeners = LinkedHashSet<(BrowserSnapshot) -> Unit>()

    /** 登记监听器（重复登记只留一份）。 */
    fun addListener(listener: (BrowserSnapshot) -> Unit) {
        listeners.add(listener)
    }

    /** 注销监听器（与 [addListener] 成对）。 */
    fun removeListener(listener: (BrowserSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    /**
     * 地址栏输入（只改文本，不导航）。
     *
     * 会置"用户正在改地址"标记：之后引擎回报的地址不会覆盖用户输入
     * （否则页面加载完成的一瞬间会把半句话吞掉）。
     *
     * @param text 用户正在敲的内容
     */
    fun setAddressText(text: String) {
        addressEditedByUser = true
        publish(snapshot.copy(addressText = text))
    }

    /** 用户是否正在编辑地址栏（引擎回调据此决定要不要回写地址）。 */
    private var addressEditedByUser: Boolean = false

    /**
     * 从哪一页进入播放器。
     *
     * "返回浏览"要回到**用户点视频的那一页**：网页里的视频回网页，本机 / 网络磁盘里的
     * 视频回「流媒体播放」页。只记在快照里会多一个字段、且与 `playback` 的语义重叠，
     * 所以留在写者内部（它不影响界面渲染，只影响一次返回跳转）。
     */
    private var playbackOrigin: BrowserMode = BrowserMode.WEB

    /**
     * 提交地址栏：解析成网址或搜索，并把模式切到 [BrowserMode.WEB]。
     *
     * @return 要交给引擎的 URL；输入为空白时 `null`（保持当前页，不改模式）
     */
    fun submitAddress(raw: String, searchTemplate: String = DEFAULT_SEARCH_TEMPLATE): String? {
        val resolved = resolveBrowserAddress(raw, searchTemplate) ?: return null
        addressEditedByUser = false
        return navigateTo(resolved.url, resolved.label)
    }

    /**
     * 打开一个网址（标签 / 快捷卡片 / 扩展回调都走这里）。
     *
     * @param url 目标地址
     * @param label 地址栏回显用的文本（默认就是 url）
     * @return 要交给引擎的 URL
     */
    fun navigateTo(url: String, label: String = url): String {
        addressEditedByUser = false
        publish(
            snapshot.copy(
                mode = BrowserMode.WEB,
                addressText = label,
                currentUrl = url,
                lastWebUrl = url,
                // 页面层按这一对 (currentUrl, loadGeneration) 加载：只比 URL 的话，
                // "重新打开同一个地址"不会触发加载（用户点两次同一个标签就没反应）。
                loadGeneration = snapshot.loadGeneration + 1,
                history = snapshot.history.push(url),
                progress = 1,
                pageTitle = "",
                // 换页就清掉上一页的视频：留着会让"上一页的按钮"停在新页面上（点了播的是旧视频）。
                offers = emptyList(),
                mediaActive = false,
                notice = null,
            ),
        )
        return url
    }

    /**
     * 点一个首页标签 / 快捷卡片。
     *
     * 固定第一位是 [BrowserTileTarget.Streaming]，走 [openHub]；其余是普通网址。
     *
     * @return 需要引擎加载的 URL；打开的是内置页时 `null`
     */
    fun openTile(tile: BrowserTile): String? =
        when (val target = tile.target) {
            BrowserTileTarget.Streaming -> {
                openHub()
                null
            }
            is BrowserTileTarget.Web -> navigateTo(target.url, tile.label)
        }

    /** 回到首页（不销毁会话：再前进还能回来）。 */
    fun goHome() {
        publish(
            snapshot.copy(
                mode = BrowserMode.HOME,
                addressText = "",
                currentUrl = null,
                offers = emptyList(),
                mediaActive = false,
                notice = null,
                progress = 100,
            ),
        )
    }

    /** 打开「流媒体播放」页。 */
    fun openHub() {
        publish(
            snapshot.copy(
                mode = BrowserMode.HUB,
                addressText = "",
                currentUrl = null,
                offers = emptyList(),
                mediaActive = false,
                notice = null,
                progress = 100,
            ),
        )
    }

    /**
     * 加一个用户标签。
     *
     * 固定位不能被占用：`id` 撞 `streaming` 时拒绝并给一行说明（不是静默失败）。
     *
     * @return 是否真的加上了
     */
    fun addTile(tile: BrowserTile): Boolean {
        if (!isTitleAcceptable(tile)) return false
        val next = BrowserHomeTiles.withAdded(snapshot.userTiles, tile).drop(1)
        val added = next.size > snapshot.userTiles.size
        publish(snapshot.copy(userTiles = next))
        return added
    }

    /** 删除一个用户标签（固定位删不掉）。 */
    fun removeTile(id: String) {
        publish(
            snapshot.copy(userTiles = BrowserHomeTiles.without(snapshot.userTiles, id).drop(1)),
        )
    }

    /** 引擎报告地址变化（重定向也算）。 */
    fun onLocationChanged(url: String) {
        // Gecko 的会话 `open()` 之后会自己报一次 `about:blank`（那时还没人导航）。
        // 这条**不能**回写：它会把"刚提交、正在加载"的地址覆盖掉，页面层的
        // `LaunchedEffect(currentUrl)` 再拿这个地址去加载，实测表现为
        // 「导航到目标页 → 1% → 忽然变成 about:blank 100%」。
        // 空会话与用户显式打开 about:blank 的区别不必区分：后者本来就没什么可看的。
        if (url == "about:blank" && snapshot.currentUrl != "about:blank") return
        // 引擎自己的历史与我们的 `BrowserHistory` 是两条线；这里只同步地址栏显示与当前页。
        // 用户正在改地址时**不回写**，否则加载完成的一瞬间会把半句输入吞掉。
        val address = if (addressEditedByUser) snapshot.addressText else url
        publish(snapshot.copy(currentUrl = url, addressText = address, lastWebUrl = url))
    }

    /** 站内链接与浏览器历史跳转由 Gecko 管理。 */
    fun onNavigationCapabilityChanged(back: Boolean, forward: Boolean) {
        publish(snapshot.copy(engineBack = back, engineForward = forward))
    }

    /** 引擎报告加载进度。 */
    fun onProgress(progress: Int) {
        val clamped = progress.coerceIn(0, 100)
        // 加载完成说明引擎活着：把"网页中断：网页进程被系统回收"这类**引擎问题**的说明清掉，
        // 否则自动恢复成功后顶栏还挂着一条已经失效的提示，用户会以为页面没好。
        // 其他说明（不可接管的理由等）本来就是瞬时提示，被页尾的 100% 顺带收掉不影响理解。
        val notice = if (clamped == 100) null else snapshot.notice
        publish(snapshot.copy(progress = clamped, notice = notice))
    }

    /**
     * 引擎报告页面里的视频列表（扩展内容脚本上报）。
     *
     * 只保留**可接管**的与**有原因**的：同一个源重复上报时去重（扩展每秒扫一次，
     * 不去重会让浮层按钮列表每秒重建）。
     */
    fun onOffersChanged(offers: List<WebVideoOffer>) {
        val deduped = LinkedHashMap<String, WebVideoOffer>()
        offers.forEach { offer ->
            val key = offer.sourceUrl ?: return@forEach
            deduped.putIfAbsent(key, offer)
        }
        val next = deduped.values.toList()
        if (next == snapshot.offers) return
        publish(snapshot.copy(offers = next))
    }

    /** 引擎报告"页面有媒体在播"。 */
    fun onMediaActive(active: Boolean) {
        if (active == snapshot.mediaActive) return
        publish(snapshot.copy(mediaActive = active))
    }

    /** 写一行给用户看的说明（`null` = 清掉）。 */
    fun setNotice(notice: String?) {
        if (notice == snapshot.notice) return
        publish(snapshot.copy(notice = notice))
    }

    /**
     * 用户在浮层上点了某个投影：请求接管这段视频。
     *
     * 不可接管的视频**不产生请求**（界面不该给按钮，但这里再兜一次）。
     *
     * @return 生成的请求；不成立时 `null`
     */
    fun requestPlayback(offer: WebVideoOffer, projection: MediaProjection): BrowserPlaybackRequest? {
        if (!offer.canTakeOver) {
            setNotice(offer.blockReason)
            return null
        }
        val url = offer.sourceUrl ?: return null
        val request = BrowserPlaybackRequest(url = url, projection = projection, title = offer.displayName)
        playbackOrigin = BrowserMode.WEB
        publish(snapshot.copy(mode = BrowserMode.PLAYER, playback = request, notice = null))
        return request
    }

    /** 打开本机 / 网络视频（「流媒体播放」页里点一行）。 */
    fun requestPlayback(url: String, projection: MediaProjection, title: String) {
        playbackOrigin = BrowserMode.HUB
        publish(
            snapshot.copy(
                mode = BrowserMode.PLAYER,
                playback = BrowserPlaybackRequest(url = url, projection = projection, title = title),
                notice = null,
            ),
        )
    }

    /** 播放器回到浏览器（用户按"返回浏览"）：回到点视频的那一页，而不是永远回首页。 */
    fun leavePlayer() {
        publish(snapshot.copy(mode = playbackOrigin, playback = null, notice = null))
    }

    /** 引擎不可用 / 页面崩溃：留在当前形态，但把原因写清楚。 */
    fun onEngineProblem(reason: String) {
        publish(snapshot.copy(notice = reason, progress = 100))
    }

    /**
     * 影院模式开关（导航条 + 标签行收起 / 恢复）。
     *
     * 唯一写者仍是本类；界面只发意图。放这里而不用窗口内 `remember`，
     * 是因为沉浸往返会重建窗口组合，局部状态会让"回来以后导航条自己冒出来"。
     *
     * @param visible `true` = 显示导航（退出影院），`false` = 收起（进入影院）
     */
    fun setChromeVisible(visible: Boolean) {
        if (snapshot.chromeVisible == visible) return
        publish(snapshot.copy(chromeVisible = visible))
    }

    /** 读一行摘要（调试读数用）。 */
    fun readout(): String {
        val s = snapshot
        val resume =
            when (s.mode) {
                BrowserMode.HOME -> "首页"
                BrowserMode.HUB -> "流媒体页"
                BrowserMode.WEB -> "网页 ${s.currentUrl ?: "-"}"
                BrowserMode.PLAYER -> "播放器 ${s.playback?.title ?: "-"}"
            }
        return "模式=$resume 进度=${s.progress}% 标签=${s.tiles.size} 视频=${s.offers.size}" +
            // 影院态 = 导航条与标签行收起（只留网页）：这是唯一能在调试回执里读到的判据
            // （空间窗口截图抓不到 2D 层，KB C20）。
            " 导航=${if (s.chromeVisible) "显示" else "收起(影院)"}" +
            (s.notice?.let { " 说明=$it" } ?: "")
    }

    private fun isTitleAcceptable(tile: BrowserTile): Boolean =
        tile.id.isNotBlank() && tile.label.isNotBlank() && tile.id != BrowserHomeTiles.STREAMING_ID

    private fun publish(next: BrowserSnapshot) {
        if (next == snapshot) return
        snapshot = next
        listeners.toList().forEach { it(next) }
    }
}
