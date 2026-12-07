package com.spacetraveler.browser.adapter

import android.util.Log
import com.pico.spatial.core.ecs.resource.SurfaceRenderTexture
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession

/**
 * 网页引擎的**唯一持有者**：一个 `GeckoSession` + 一张渲染目标。
 *
 * ## 为什么不用 `GeckoView` 控件
 *
 * `GeckoView` 是 `android.widget.FrameLayout`，只认它自己的 `SurfaceView`。本项目在
 * `com.pico.spatial.ui` 下画界面（`androidx.compose.ui` 被排除），没有 `AndroidView`
 * 互操作，塞不进一个原生控件。所以走**无控件路径**：
 *
 * ```
 * SurfaceRenderTexture.acquireSurface()  →  GeckoDisplay.surfaceChanged(SurfaceInfo)
 *          ↑                                          │
 *    VideoMaterial.bindSurfaceRenderTexture(...)  ←  Gecko 把页面画进这张 Surface
 * ```
 *
 * 平台把这张纹理贴在 `VideoComponent` 的网格上，于是"网页"就是窗口里的一块 3D 面。
 *
 * ## 与本项目其它模块的边界
 *
 * 只做"引擎侧面"：会话、渲染目标、导航。**不**知道窗口、不建网格、不画界面
 * （分别归 `BrowserQuadRig` / `BrowserScreenPage`）。所以删掉浏览器 UI，
 * 这个类仍然只是"一个能画页面的引擎"。
 *
 * ## 线程
 *
 * - `GeckoSession` 的 `open` / `loadUri` / `setActive` 必须在主线程调。
 * - `GeckoRuntime` 由 [BrowserEngineHost] 做**应用级单例**：它内部启动 Gecko 进程，
 *   一个进程一份即可；本类 [dispose] 只销毁会话，不动 runtime。
 */
class GeckoBrowserEngine(private val runtime: GeckoRuntime) {

    /**
     * 网页会话：从窗口打开活到窗口关闭。
     *
     * 内容进程被系统回收后**整个换掉**（见 [recreateSessionThenReload]）：Gecko 136 的
     * 会话在内容进程死后不会自己恢复，`loadUri` / `reload` 都停在 1%，只有新会话能用。
     */
    private var session: GeckoSession = createSession()

    /** 渲染入口；`acquireDisplay()` 拿到，[dispose] 时还回去。 */
    private var display: GeckoDisplay? = null

    /** 已经绑定的 Surface（同一张 surface 重复 `surfaceChanged` 只是改尺寸）。 */
    private var boundSurface: android.view.Surface? = null

    /** 当前 Surface 来自哪张纹理；换纹理时必须重新 `acquireSurface`。 */
    private var boundTexture: SurfaceRenderTexture? = null

    /** 当前视口像素尺寸；`0` = 还没绑。 */
    private var viewportWidthPx: Int = 0
    private var viewportHeightPx: Int = 0

    /**
     * 最近一次交给引擎加载的地址（`null` = 还没加载过任何页面）。
     *
     * 只用来判断"扩展就绪时要不要重载"：见 [reloadIfLoadedBeforeExtensionReady]。
     */
    private var lastLoadedUrl: String? = null

    /**
     * 最近一次**因用户导航**加载时快照里的代数（`-1` = 还没加载过）。
     *
     * 与 [lastLoadedUrl] 一起构成"这一页已经加载过"的判据：窗口重挂（Stage 切换）时
     * 页面层会再跑一次加载 effect，这一对值没变就跳过，页面状态才保得住。
     */
    private var lastLoadedGeneration: Int = -1

    /**
     * 内容进程丢失后已经自动重载过几次。
     *
     * 只在 [onPageStop] 成功时清零。设上限是因为"内容进程一起来就被 ANR 杀掉"时
     * 无限重载只会把日志刷满、并且永远停在 1% —— 那种情况要让用户看到一行说明。
     */
    private var recoveryAttempts: Int = 0

    /** 自动重载用的主线程定时器；[dispose] 时清空，避免关窗后还去碰已关闭的会话。 */
    private val recoveryHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * 会话内容进程当前是否可信。
     *
     * 置 `false` 的两种情形：内容进程崩溃 / 被回收，或加载看门狗超时。
     * 为 `false` 时 `loadUri` 不会再发给这个会话（Gecko 136 的死会话不会自愈），
     * 而是先 [recreateSessionThenReload] 换一个新会话。
     */
    private var sessionHealthy: Boolean = true

    /**
     * 看门狗代号：每次 [armLoadWatchdog] +1，旧任务醒来发现代号变了就自己退出。
     *
     * 用代号而不是 `removeCallbacks`：会话重建时 `recoveryHandler` 上的任务不好一一对应，
     * 代号只增不减、判断无副作用。
     */
    private var loadWatchdogToken: Int = 0


    /** 能不能后退 / 前进（引擎给的，界面据此置灰按钮）。 */
    var canGoBack: Boolean = false
        private set

    /** 能不能前进。 */
    var canGoForward: Boolean = false
        private set

    /** 页面状态观察者（界面用）。 */
    var observer: Observer? = null

    /**
     * 界面要看的页面状态回调。全部在主线程，且都是 `default`：
     * 实现方只覆写自己关心的那几条。
     */
    interface Observer {
        /** 主框架地址变了（重定向也算）。 */
        fun onLocationChanged(url: String) = Unit

        /** 加载进度 0..100。 */
        fun onProgress(progress: Int) = Unit

        /** 后退 / 前进能力变化。 */
        fun onNavigationCapabilityChanged(canBack: Boolean, canForward: Boolean) = Unit

        /** 页面里的媒体开始 / 结束。**没有源地址**（KB §9.2），只当"这个页面在播"的补漏信号。 */
        fun onMediaActive(active: Boolean) = Unit

        /**
         * 内置扩展上报的探测结果（页面上最值得接管的那个视频 + 它在视口里的位置）。
         *
         * 与 [onMediaActive] 的分工：这一条带地址（能点按钮），[onMediaActive] 只是
         * "有东西在放"的布尔信号（引擎原生回调，不需要扩展）。
         */
        fun onVideoReport(report: com.spacetraveler.browser.BrowserVideoReport) = Unit

        /** 页面崩了 / 被要求关闭。界面据此显示可重试的错误态。 */
        fun onPageCrashed(reason: String) = Unit
    }

    init {
        // 视频探测扩展：装一次（进程级），消息派到本会话的观察者。
        // 没有这条通道就**没有视频浮层按钮** —— 136 版引擎的媒体回调不带源地址。
        BrowserVideoBridge.setSink { report -> observer?.onVideoReport(report) }
        // 扩展就绪前加载的文档里没有内容脚本，只能重载一次（见 [reloadIfLoadedBeforeExtensionReady]）。
        BrowserVideoBridge.setOnReady { reloadIfLoadedBeforeExtensionReady() }
        BrowserVideoBridge.ensureInstalled(runtime)
    }

    /**
     * 造一个会话并接好全部委托。
     *
     * 委托集合与"会话"是一体的：内容进程死后换会话，必须把同一套回调重新挂上，
     * 否则界面收不到进度、视频探测也断了。所以建会话与挂委托写在同一个函数里，
     * 不在构造器里堆一遍、恢复路径里再堆一遍。
     *
     * @return 已经 `open(runtime)` 的会话；调用方负责替换 [session]
     */
    private fun createSession(): GeckoSession {
        val created =
            GeckoSession(
                GeckoSessionSettings.Builder()
                    // 手机形态 UA + 移动视口：这块屏的物理尺寸与平板接近，移动版排版更容易一屏装下。
                    // 桌面 UA 会让不少站点返回不能缩放的大页面（窗口里只看到左上角一块）。
                    .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                    .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
                    .allowJavascript(true)
                    .build(),
            )
        created.open(runtime)
        created.progressDelegate =
            object : GeckoSession.ProgressDelegate {
                override fun onPageStart(session: GeckoSession, url: String) {
                    // 文档已经开始加载 ⇒ 内容进程是活的，看门狗不用再等。
                    disarmLoadWatchdog()
                    observer?.onProgress(0)
                }

                override fun onPageStop(session: GeckoSession, success: Boolean) {
                    disarmLoadWatchdog()
                    if (!success) return
                    // 一页真的加载完了 ⇒ 内容进程是健康的，之前的自动重载额度可以归还。
                    recoveryAttempts = 0
                    sessionHealthy = true
                    observer?.onProgress(100)
                }

                override fun onProgressChange(session: GeckoSession, progress: Int) {
                    disarmLoadWatchdog()
                    observer?.onProgress(progress)
                }
            }
        created.navigationDelegate =
            object : GeckoSession.NavigationDelegate {
                override fun onLocationChange(
                    session: GeckoSession,
                    url: String?,
                    perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                    hasUserGesture: Boolean,
                ) {
                    // GeckoView 136 的签名是 `(session, @Nullable url, @NonNull perms, @NonNull Boolean)`。
                    // 地址可能为空（about:blank 早期阶段），空串交给界面当作"无地址"。
                    observer?.onLocationChanged(url.orEmpty())
                }

                override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                    this@GeckoBrowserEngine.canGoBack = canGoBack
                    observer?.onNavigationCapabilityChanged(canGoBack, this@GeckoBrowserEngine.canGoForward)
                }

                override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                    this@GeckoBrowserEngine.canGoForward = canGoForward
                    observer?.onNavigationCapabilityChanged(this@GeckoBrowserEngine.canGoBack, canGoForward)
                }

                override fun onLoadError(
                    session: GeckoSession,
                    uri: String?,
                    error: org.mozilla.geckoview.WebRequestError,
                ): org.mozilla.geckoview.GeckoResult<String>? {
                    // 返回 null = 让 Gecko 显示它自己的错误页；我们只把日志留清楚。
                    // 不拦成空白页：断网时"引擎错误页"比"一块黑"更容易判断是谁的问题。
                    Log.w(
                        TAG,
                        "BROWSER: 加载失败 uri=$uri code=${error.code} category=${error.category}",
                    )
                    return null
                }
            }
        created.contentDelegate =
            object : GeckoSession.ContentDelegate {
                override fun onTitleChange(session: GeckoSession, title: String?) {
                    // 标题是**纯 JS 通道**的信号：内容脚本在页面里改 `document.title`，
                    // 这里就能看到。扩展的原生消息链路没通时，用它区分"页面没跑起来"
                    // 与"消息没送出来"，不必再靠猜。
                    Log.i(TAG, "BROWSER: 页面标题 ${title.orEmpty().take(160)}")
                }

                override fun onCrash(session: GeckoSession) {
                    Log.w(TAG, "BROWSER: 内容进程崩溃")
                    recoverAfterContentProcessLoss("网页进程崩溃")
                }

                override fun onKill(session: GeckoSession) {
                    Log.w(TAG, "BROWSER: 内容进程被系统回收")
                    recoverAfterContentProcessLoss("网页进程被系统回收")
                }
            }
        // 媒体信号：136 版 `MediaSession.Delegate` 能告诉我们"页面上有媒体在播"，
        // 但 `Metadata` 里没有源地址（KB §9.2）⇒ 只用来在浮层按钮缺席时提示"这个页面在播"。
        created.mediaSessionDelegate =
            object : MediaSession.Delegate {
                override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
                    observer?.onMediaActive(true)
                }

                override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                    observer?.onMediaActive(false)
                }
            }
        return created
    }

    /**
     * 把页面渲染到平台上的一块纹理。
     *
     * @param texture 平台纹理（`SurfaceRenderTexture`），由 [BrowserQuadRig] 建
     * @param widthPx 视口宽（像素）
     * @param heightPx 视口高（像素）
     */
    fun bindSurface(texture: SurfaceRenderTexture, widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        // 同一张 Surface + 同一尺寸 = 什么都没变：直接返回。
        //
        // 为什么必须在这里挡：`attachQuad` 在每帧重组里都会调本方法，而每次
        // `surfaceChanged` 都会让 Gecko 重建合成器（含重新编译整套 WebRender 着色器）。
        // 2026-12-07 实测：不挡时日志里每秒一条「已绑定渲染目标 1440x762」，随后
        // 主进程在 `libGLESv2_enc.so (s_glShaderSource)` 里 SIGSEGV（模拟器 GL 编码器
        // 预处理着色器时栈溢出）。合成器每秒重建一次 = 把这个栈溢出概率放大到必现。
        val sameTarget =
            display != null &&
                boundSurface != null &&
                boundTexture === texture &&
                widthPx == viewportWidthPx &&
                heightPx == viewportHeightPx
        if (sameTarget) return
        viewportWidthPx = widthPx
        viewportHeightPx = heightPx
        val target =
            display
                ?: runCatching { session.acquireDisplay() }
                    .onFailure { Log.w(TAG, "BROWSER: acquireDisplay 失败 -> ${it.message}") }
                    .getOrNull()
                ?: return
        display = target
        // 纹理换了（窗口重新进入 / 缩放重建了 `SurfaceRenderTexture`）：旧 Surface 已经没用了，
        // 不还回去会让 Gecko 继续往一张被 close 的纹理里画。
        val previous = boundSurface
        if (previous != null && boundTexture !== texture) {
            runCatching { target.surfaceDestroyed() }
            runCatching { previous.release() }
            boundSurface = null
        }
        val surface =
            boundSurface
                ?: runCatching { texture.acquireSurface() }
                    .onFailure { Log.w(TAG, "BROWSER: acquireSurface 失败 -> ${it.message}") }
                    .getOrNull()
                ?: return
        boundSurface = surface
        boundTexture = texture
        runCatching {
                target.surfaceChanged(
                    GeckoDisplay.SurfaceInfo.Builder(surface).size(widthPx, heightPx).build(),
                )
            }
            .onFailure { Log.w(TAG, "BROWSER: surfaceChanged 失败 -> ${it.message}") }
            .onSuccess { Log.i(TAG, "BROWSER: 已绑定渲染目标 ${widthPx}x${heightPx}") }
    }

    /**
     * 视口尺寸变化（窗口被缩放 / 布局重排）。
     *
     * 不变就不动：每次重组都调 `surfaceChanged` 会让 Gecko 反复重建合成器。
     */
    fun resizeViewport(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        if (widthPx == viewportWidthPx && heightPx == viewportHeightPx) return
        viewportWidthPx = widthPx
        viewportHeightPx = heightPx
        val surface = boundSurface ?: return
        val target = display ?: return
        runCatching {
                target.surfaceChanged(
                    GeckoDisplay.SurfaceInfo.Builder(surface).size(widthPx, heightPx).build(),
                )
            }
            .onFailure { Log.w(TAG, "BROWSER: 改视口失败 -> ${it.message}") }
    }

    /** 打开一个地址。 */
    fun loadUri(url: String) {
        Log.i(TAG, "BROWSER: loadUri $url")
        lastLoadedUrl = url
        runCatching { session.loadUri(url) }
            .onFailure { Log.w(TAG, "BROWSER: loadUri 失败 -> ${it.message}") }
        armLoadWatchdog(url)
    }

    /**
     * 只在"这一代还没加载过这个地址"时加载。
     *
     * 页面层的 `LaunchedEffect` 会在窗口重挂时再跑一次（Stage 切换 / 形态切换）。如果地址与
     * 加载代都没变，说明**会话里已经是这一页**，再发一次 `loadUri` 会把页面从头加载、
     * 丢掉滚动位置与页面内状态（用户反馈的"返回浏览以后页面重来一遍"）。
     *
     * 引擎内部的两次重载（扩展就绪 / 内容进程恢复）不改这里记的地址与代数：
     * 它们重载的是同一页，重挂时不应该再加载一遍。
     *
     * @param url 快照里的当前地址
     * @param generation 快照里的加载代（用户每提交一次地址 +1）
     */
    fun loadIfNeeded(url: String, generation: Int) {
        if (url == lastLoadedUrl && generation == lastLoadedGeneration) {
            Log.i(TAG, "BROWSER: 同一地址同一代，跳过重复加载（窗口重挂）")
            return
        }
        lastLoadedUrl = url
        lastLoadedGeneration = generation
        if (!sessionHealthy) {
            // 上一次加载把内容进程弄死了（看门狗判定的"启动超时"也可能发生在这里）：
            // 死会话不会自愈，必须先换一个，否则这一步会静默失败、界面永远黑着。
            Log.i(TAG, "BROWSER: 会话已判死，重建后再加载（'$url'）")
            recoverBackHistory()
            recreateSessionThenReload(url)
            return
        }
        Log.i(TAG, "BROWSER: loadUri $url")
        runCatching { session.loadUri(url) }
            .onFailure { Log.w(TAG, "BROWSER: loadUri 失败 -> ${it.message}") }
        armLoadWatchdog(url)
    }

    /**
     * 给这次加载装一个看门狗：`LOAD_WATCHDOG_MS` 内一条进度回调都没来，就判定内容进程没起来。
     *
     * ## 为什么必须有它
     *
     * 2026-12-07 模拟器实测：`com.spacetraveler:tabXX` 在**冷启**时被系统判 ANR 杀掉
     *（`failed to complete startup`，`bg anr`）。这次死亡发生在会话与内容进程握手之前，
     * `ContentDelegate.onKill` / `onCrash` **都不会回调** —— 只靠委托，界面就停在"进度=100%、
     * 视频=0、像素全黑"，日志里连一条错误都没有。
     *
     * 判据就是"一条进度回调都没来"：`onPageStart` 只在文档开始加载时发，内容进程活着
     * 就一定会发；没发说明文档根本没被加载。
     */
    private fun armLoadWatchdog(url: String) {
        val token = ++loadWatchdogToken
        recoveryHandler.postDelayed(
            {
                if (token != loadWatchdogToken) return@postDelayed
                Log.w(TAG, "BROWSER: ${LOAD_WATCHDOG_MS}ms 内没有任何加载进度 -> 内容进程没起来（'$url'）")
                sessionHealthy = false
                recoverAfterContentProcessLoss("网页进程没有响应（启动超时）")
            },
            LOAD_WATCHDOG_MS,
        )
    }

    /** 收到任何加载进度回调就撤销看门狗（换代即可让旧任务失效）。 */
    private fun disarmLoadWatchdog() {
        loadWatchdogToken++
    }

    /**
     * 视频探测扩展就绪时，把"抢跑"加载的页面重载一次。
     *
     * 内容脚本只对**加载时**存在的扩展注入。扩展装好之前加载完的文档里没有脚本，
     * 这个页面就不会有任何视频浮层按钮，只有重载才能补上。进程内只发生一次
     * （`onReady` 回调只触发一次），并且只对"已经打开过网页"的会话做 ——
     * 停在首页时不需要（下一次导航自然带脚本）。
     */
    private fun reloadIfLoadedBeforeExtensionReady() {
        val url = lastLoadedUrl ?: return
        if (url == "about:blank") return
        Log.i(TAG, "BROWSER: 扩展就绪晚于页面加载，重载一次以注入探测脚本 -> $url")
        reload()
    }

    /** 重新加载当前页。 */
    fun reload() {
        runCatching { session.reload() }
    }

    /**
     * 内容进程丢了（崩溃 / 被系统回收）之后的恢复动作：**换一个新会话再加载一次**。
     *
     * ## 为什么不能只 `reload()`
     *
     * 2026-12-07 模拟器实测：内容进程被杀之后，会话停在 `进度=1%`，**再发同一条
     * `loadUri` / `reload` 也不会自己恢复**（只有关窗重开才有一个干净会话）。
     * 用户看到的是"网页一直白屏"，而不是一条能操作的错误。
     *
     * ## 为什么要重建会话，而不是只做提示
     *
     * 重载走的是已死的 `GeckoSession`，Gecko 136 不会替它换一个新内容进程。
     * 所以这里把旧会话关掉、按 [createSession] 造一个新的、把同一张 Surface
     * 重新绑到新 display 上，再加载原地址。绑 Surface 失败只会让画面全黑，
     * 但界面上的错误态仍在，用户还能重试 —— 比停在 1% 不可操作要好。
     *
     * [MAX_RECOVERY_ATTEMPTS] 次都失败就把原因交给界面。
     *
     * @param reason 给用户看的原因（"网页进程被系统回收" / "网页进程崩溃"）
     */
    private fun recoverAfterContentProcessLoss(reason: String) {
        observer?.onPageCrashed(reason)
        // 会话从此不可信：即便下面因为次数用尽不再自动重载，下次用户导航也必须换新会话。
        sessionHealthy = false
        val url = lastLoadedUrl ?: return
        if (url == "about:blank") return
        if (recoveryAttempts >= MAX_RECOVERY_ATTEMPTS) {
            Log.w(TAG, "BROWSER: 内容进程第 ${recoveryAttempts + 1} 次丢失，停止自动重载")
            return
        }
        recoveryAttempts += 1
        Log.i(
            TAG,
            "BROWSER: 内容进程丢失（$reason），${RECOVERY_DELAY_MS}ms 后重建会话并重新加载（第 $recoveryAttempts 次）",
        )
        recoveryHandler.postDelayed(
            {
                // 会话可能已经被关窗释放；`dispose` 会清掉队列，这里再兜一次。
                recreateSessionThenReload(url)
            },
            RECOVERY_DELAY_MS,
        )
    }

    /**
     * 关掉死会话、换新会话、重绑渲染目标、重新加载地址。
     *
     * 顺序不能换：先把旧 display 从旧会话上摘下来（`surfaceDestroyed` + `releaseDisplay`），
     * 再关旧会话；否则旧会话关闭时会连带销毁我们还要复用的那张 Surface。
     *
     * @param url 要重新加载的地址（[lastLoadedUrl]，非空）
     */
    private fun recreateSessionThenReload(url: String) {
        Log.i(TAG, "BROWSER: 重建网页会话以从内容进程丢失中恢复 -> $url")
        val previousSession = session
        val previousDisplay = display
        if (previousDisplay != null) {
            runCatching { previousDisplay.surfaceDestroyed() }
            runCatching { previousSession.releaseDisplay(previousDisplay) }
        }
        display = null
        runCatching { previousSession.setActive(false) }
        runCatching { previousSession.close() }

        session = createSession()
        // 同一张 Surface + 同一尺寸重新绑一次：新 display 还不知道这张 Surface。
        val surface = boundSurface
        val widthPx = viewportWidthPx
        val heightPx = viewportHeightPx
        if (surface != null && widthPx > 0 && heightPx > 0) {
            runCatching {
                    val target = session.acquireDisplay()
                    display = target
                    target.surfaceChanged(
                        GeckoDisplay.SurfaceInfo.Builder(surface).size(widthPx, heightPx).build(),
                    )
                }
                .onFailure { Log.w(TAG, "BROWSER: 重建会话后重绑渲染目标失败 -> ${it.message}") }
        }
        recoverBackHistory()
        // 新会话视为健康：下面这一枪如果还是起不来，看门狗会再把它判死一次。
        sessionHealthy = true
        runCatching { session.loadUri(url) }
            .onFailure { Log.w(TAG, "BROWSER: 重建会话后 loadUri 失败 -> ${it.message}") }
        armLoadWatchdog(url)
    }

    /**
     * 让界面知道"恢复后没有历史"。
     *
     * 新会话的历史是空的，而旧会话的 `canGoBack` 可能还留在 `true`；不推一次，
     * 顶栏的返回键会亮着但点了没反应。
     */
    private fun recoverBackHistory() {
        canGoBack = false
        canGoForward = false
        observer?.onNavigationCapabilityChanged(false, false)
    }

    /** 引擎视角的后退（与 `BrowserHistory` 那条用户可见历史是两件事）。 */
    fun goBack() {
        runCatching { session.goBack() }
    }

    /** 引擎视角的前进。 */
    fun goForward() {
        runCatching { session.goForward() }
    }

    /** 会话活跃状态：窗口隐藏/关闭时置 false（别让后台页继续跑动画与音频）。 */
    fun setActive(active: Boolean) {
        runCatching { session.setActive(active) }
    }

    /**
     * 触摸 / 滚动转发入口（给 `BrowserInputBridge` 用）。
     *
     * Gecko 的 `PanZoomController` 要的是**视口像素坐标**的 `MotionEvent`，
     * 调用方负责把 Compose 的本地坐标换算过来。
     */
    fun panZoomController(): org.mozilla.geckoview.PanZoomController? =
        runCatching { session.panZoomController }.getOrNull()

    /** 视口宽（像素）；没绑过为 0。 */
    fun viewportWidth(): Int = viewportWidthPx

    /** 视口高（像素）；没绑过为 0。 */
    fun viewportHeight(): Int = viewportHeightPx

    /**
     * 把**引擎合成结果**读成一组读数，用来回答"网页到底画出来没有"。
     *
     * ## 为什么需要它
     *
     * 模拟器的 `screencap` 抓不到空间层（KB C20 实测：窗口 / 平板在截图里完全不出现），
     * 所以"窗口里那块网页面黑不黑"没有任何图像证据。这里直接向 Gecko 要它自己合成的
     * 那一帧，把采样点的颜色与平均亮度打进日志 —— 页面渲染、白底、蓝顶栏都会体现在读数上。
     *
     * 异步：`capturePixels()` 返回 `GeckoResult`，结果到达时才写日志。
     *
     * @return 一行给人看的结果（具体的像素读数在日志 `BROWSER: 页面像素` 里）
     */
    fun probePixels(): String {
        val target = display ?: return "失败：引擎还没绑渲染目标（先切到网页模式）"
        val capture =
            runCatching { target.capturePixels() }
                .onFailure { Log.w(TAG, "BROWSER: capturePixels 调用失败 -> ${it.message}") }
                .getOrNull()
                ?: return "失败：capturePixels 不可用"
        capture.accept(
            { bitmap ->
                if (bitmap == null) {
                    Log.w(TAG, "BROWSER: 页面像素 = 空（合成器没给出帧）")
                    return@accept
                }
                Log.i(TAG, "BROWSER: 页面像素 ${describePixels(bitmap)}")
            },
            { error -> Log.w(TAG, "BROWSER: 页面像素读取失败 -> ${error?.message}") },
        )
        return "browser pixels：已请求一帧（读数见日志 BROWSER: 页面像素）"
    }

    /**
     * 把一帧采样成一行读数。
     *
     * 只取 16×9 个格心的颜色与整帧平均亮度：目的是判断"有没有画"，不是做画质评估，
     * 逐像素统计会在一次调试里刷出几十 MB 日志。
     */
    private fun describePixels(bitmap: android.graphics.Bitmap): String {
        val columns = 16
        val rows = 9
        var sum = 0L
        var count = 0
        val samples = StringBuilder()
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val x = ((column + 0.5f) * bitmap.width / columns).toInt().coerceIn(0, bitmap.width - 1)
                val y = ((row + 0.5f) * bitmap.height / rows).toInt().coerceIn(0, bitmap.height - 1)
                val color = bitmap.getPixel(x, y)
                val luminance =
                    (((color shr 16) and 0xFF) * 299 + ((color shr 8) and 0xFF) * 587 + (color and 0xFF) * 114) / 1000
                sum += luminance
                count++
                // 只把"亮格"记下来：全黑的格子没有信息量，写出来只会淹没真正画出来的那块。
                if (luminance > 24) samples.append("($column,$row)=$luminance ")
            }
        }
        val mean = if (count == 0) 0 else sum / count
        return "尺寸=${bitmap.width}x${bitmap.height} 平均亮度=$mean 亮格=${samples.ifEmpty { "无" }}"
    }

    /**
     * 摘掉渲染目标，**会话留着**。
     *
     * 窗口组合被拆掉（Stage 切换去放 180°/360°、或切到播放器形态）时调用：四边形连同纹理
     * 一起要释放了，Gecko 不能再往那张 Surface 里画。再次显示时 [bindSurface] 会拿到新纹理
     * 重新 `surfaceChanged`，而页面本身（DOM / 滚动位置 / JS 状态）保留在会话里。
     *
     * 顺序：先 `surfaceDestroyed` 让 Gecko 松手，再还回去引用；不能反过来。
     */
    fun detachSurface() {
        val target = display ?: return
        runCatching { target.surfaceDestroyed() }
        runCatching { session.releaseDisplay(target) }
        display = null
        boundSurface?.let { runCatching { it.release() } }
        boundSurface = null
        boundTexture = null
        Log.i(TAG, "BROWSER: 已摘掉渲染目标（会话保留）")
    }

    /** 窗口关闭：还引用、停会话。**不**销毁 `GeckoRuntime`（应用级单例）。 */
    fun dispose() {
        // 先摘掉消息接收者：会话关掉之后再到的探测结果不该再往界面里写。
        BrowserVideoBridge.setSink(null)
        BrowserVideoBridge.setOnReady(null)
        recoveryHandler.removeCallbacksAndMessages(null)
        runCatching { session.setActive(false) }
        runCatching { display?.surfaceDestroyed() }
        display?.let { runCatching { session.releaseDisplay(it) } }
        display = null
        boundSurface?.let { runCatching { it.release() } }
        boundSurface = null
        boundTexture = null
        runCatching { session.close() }
        Log.i(TAG, "BROWSER: 网页会话已关闭")
    }

    private companion object {
        const val TAG = "SpaceTraveler"

        /** 内容进程丢失后最多自动重载几次（超过就交给界面说明，不无限刷日志）。 */
        const val MAX_RECOVERY_ATTEMPTS = 2

        /** 自动重载延迟：给系统回收内容进程的收尾留一帧以上的时间（实测 400ms 足够）。 */
        const val RECOVERY_DELAY_MS = 400L

        /**
         * 加载看门狗窗口（毫秒）。
         *
         * 8 s：内容进程冷启在模拟器上实测 5–10 s（更慢时说明它已被 ANR 判死）。
         * 取值小于系统 ANR 超时（约 30 s），这样才能在用户察觉"卡住了"之前自动换会话；
         * 又不至于把"慢但会到"的页面误判成死。
         */
        const val LOAD_WATCHDOG_MS = 8_000L
    }
}
