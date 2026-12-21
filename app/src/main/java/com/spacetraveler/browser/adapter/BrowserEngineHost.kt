package com.spacetraveler.browser.adapter

import android.content.Context
import android.util.Log
import org.mozilla.geckoview.BuildConfig
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/**
 * `GeckoRuntime` 的**应用级单例**（进程内只有一份）。
 *
 * ## 为什么必须单例
 *
 * `GeckoRuntime.create(context)` 会启动并持有一个 Gecko 内容进程。多建一份 =
 * 多一个进程 + 多一份 profile 目录锁（第二份还会直接抛 "another instance is running"）。
 * 而窗口是可以关掉再打开的，所以运行时归**进程**、不归窗口：本类只提供
 * [runtime] / [ensureStarted]，窗口关闭时谁都不销毁它。
 *
 * ## 首次使用才初始化（懒）
 *
 * Gecko 冷启要几秒，启动应用时就把整个引擎拉起来会拖慢"进舱"体验。
 * 所以只在**第一次打开浏览器窗口**时初始化，之后复用。
 */
object BrowserEngineHost {

    /** 初始化完成的运行时；`null` = 还没人用过浏览器。 */
    @Volatile
    private var runtime: GeckoRuntime? = null

    /**
     * 取运行时（首次调用会初始化）。
     *
     * @param context 任意 `Context`（内部只用 `applicationContext`）
     * @return 运行时；初始化失败返回 `null`（调用方显示"引擎不可用"而不是崩溃）
     */
    @Synchronized
    fun ensureStarted(context: Context): GeckoRuntime? {
        runtime?.let { return it }
        val app = context.applicationContext
        // 先写 profile 里的启动期偏好（软件 WebRender），再创建运行时：
        // gfx 偏好只在图形栈初始化时读一次，晚于这个点写就无效（见 [GeckoProfilePrefs]）。
        if (isX86Emulator()) GeckoProfilePrefs.prepare(app)
        return runCatching {
                GeckoRuntime.create(
                    app,
                    GeckoRuntimeSettings.Builder()
                        // 关掉远程调试端口：模拟器/真机上开 9222 会让 Gecko 多起一段
                        // 网络监听，而我们没有远程调试的需求（要调试时再临时打开）。
                        .remoteDebuggingEnabled(false)
                        .javaScriptEnabled(true)
                        // 离屏纹理宽度最高 1440 px，避免再次按头显密度折算成窄屏。
                        .displayDensityOverride(1f)
                        .automaticFontSizeAdjustment(false)
                        .fontSizeFactor(1f)
                        // 页面 `console.log` 转进 logcat（`GeckoConsole`）。内容脚本发的
                        // `[SVT] ...` 标记靠它可见 —— 这是"脚本注入成功没有"的唯一证据。
                        // 只在可调试包里开启，正式包里不让每个站点的日志刷进日志缓冲。
                        .consoleOutput(isDebuggable(app))
                        .build(),
                )
            }
            .onFailure { Log.w(TAG, "BROWSER: GeckoRuntime 初始化失败 -> ${it.message}", it) }
            .getOrNull()
            ?.also {
                runtime = it
                if (isX86Emulator()) {
                    preferSoftwareWebRender()
                    // 模拟器的 GLES 编码器会在网页预解码阶段崩溃，留给用户播放或沉浸接管时再解码。
                    it.webExtensionController.ensureBuiltIn(
                        "resource://android/assets/browser/emulator/",
                        "spacetraveler-preload@local",
                    ).accept(
                        { installed -> Log.i(TAG, "BROWSER: 模拟器延后预载扩展 ${installed?.id}") },
                        { error -> Log.w(TAG, "BROWSER: 延后预载不可用", error) },
                    )
                }
                Log.i(TAG, "BROWSER: GeckoRuntime 已就绪 GeckoView ${BuildConfig.MOZ_APP_VERSION}")
            }
    }

    /**
     * **第二道保险**：把模拟器上要关的页面级偏好再用运行期通道写一遍。
     *
     * ## 为什么这只是保险，不是主通道
     *
     * `GeckoView:SetDefaultPrefs` 在 Gecko 起来之后才生效（改的是默认分支），
     * 所以它改不到 `gfx.webrender.software` 这种"图形栈初始化时只读一次"的偏好
     * （2026-12-07 实测：只走这条通道时，第二次加载带 `<video>` 的页面照样崩在
     * `libGLESv2_enc.so` 的 `glShaderSource` 里）。
     * 真正让软件 WebRender 生效的是 [GeckoProfilePrefs] 写的 `user.js`。
     *
     * 这条仍然保留的原因只有一个：profile 写入可能失败（只读目录 / 解析不到 profile），
     * 那时至少让 `webgl.disabled` 这层页面级防护还在，而不是两层都没有。
     *
     * 崩溃链与取舍见 [GeckoProfilePrefs] 的类注释。
     */
    private fun preferSoftwareWebRender() {
        val prefs =
            org.mozilla.gecko.util.GeckoBundle().apply {
                // 软件 WebRender：WebRender 保留（Gecko 136 没有别的合成器），但光栅化走 CPU。
                putBoolean("gfx.webrender.software", true)
                // 页面里的 WebGL 也走 GL：模拟器上同样会触发那条编码器缺陷，且本产品不需要
                // 网页 3D 内容（3D 视频是我们自己的播放器做的）。关掉它就是关掉一条崩溃来源。
                putBoolean("webgl.disabled", true)
            }
        runCatching {
                org.mozilla.gecko.EventDispatcher.getInstance()
                    .dispatch("GeckoView:SetDefaultPrefs", prefs)
            }
            .onFailure { Log.w(TAG, "BROWSER: 写 Gecko 偏好失败 -> ${it.message}") }
            .onSuccess { Log.i(TAG, "BROWSER: 运行期偏好已写入（软件 WebRender / 关 WebGL）") }
    }

    /** 是否初始化过（用于界面提示"引擎还没起来"）。 */
    fun isStarted(): Boolean = runtime != null

    /**
     * **预热**：把 `GeckoRuntime` 与视频探测扩展提前装好。
     *
     * ## 为什么必须在用户打开浏览器之前做
     *
     * 内容脚本只注入到"扩展已就绪之后加载的文档"。实测（模拟器冷启）`ensureBuiltIn`
     * 要约 30 s，而用户点开浏览器后通常几秒内就会导航 —— 那个页面永远探测不到视频
     * （2026-12-07 实测：`[SVT] entry` 出现在扩展就绪之后的第二次加载）。
     * 舱内场景装配期间顺手预热，用户真正打开浏览器时扩展已经就绪。
     *
     * 幂等：重复调用只是再走一次 `ensureStarted`，不会多建运行时。
     */
    fun prewarm(context: Context) {
        val started = ensureStarted(context) ?: return
        BrowserVideoBridge.ensureInstalled(started)
    }

    /**
     * 当前是不是 **x86 模拟器**（决定要不要换成软件 WebRender）。
     *
     * PICO 真机（Space Pro）是 arm64；本项目能跑到的 x86 环境只有 PICO Emulator。
     * 用 ABI 判定而不是 `Build.FINGERPRINT` 字符串：ABI 是"这台机器真的跑在什么 CPU 上"，
     * 而 fingerprint 的写法各版本模拟器不一致。真机上 SWGL 会让整页合成掉到 CPU，
     * 没必要为此付代价 —— 真机没有 gfxstream 那条编码器缺陷。
     */
    private fun isX86Emulator(): Boolean =
        android.os.Build.SUPPORTED_ABIS.any { it.startsWith("x86") }

    /**
     * 当前包是不是可调试包。
     *
     * 不用 `BuildConfig.DEBUG`：本模块没开 `buildFeatures.buildConfig`，
     * 那个类根本不存在（编译期 Unresolved reference）。清单里的 `debuggable`
     * 标志同样准确，且不需要改构建配置。
     */
    private fun isDebuggable(context: Context): Boolean =
        (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private const val TAG = "SpaceTraveler"
}
