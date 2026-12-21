package com.spacetraveler.browser.adapter

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Gecko **启动期偏好**：必须在 `GeckoRuntime.create` 之前落进 profile 的 `user.js`。
 *
 * ## 为什么不能用 `GeckoView:SetDefaultPrefs`（原来的写法）
 *
 * 那条通道在 Gecko 起来之后才生效，改的是**默认分支**。页面级偏好（例如
 * `webgl.disabled`）确实能赶上，但 **gfx 偏好已经读过了**：`gfx.webrender.software`
 * 只在 Gecko 初始化图形栈时读一次，之后再写不产生任何效果（2026-12-07 实测：
 * 用运行时通道写它，第二次加载页面照样在模拟器的 GL 编码器里崩）。
 *
 * `GeckoRuntimeSettings` 没有"任意偏好"的口子（只有 `Pref` 白名单），
 * 所以唯一能在图形栈初始化前生效的入口就是 profile 目录里的 `user.js`
 * （Gecko 启动时在 prefs 初始化阶段读它，早于 gfx 配置解析）。
 *
 * ## 为什么需要改渲染器（实测依据）
 *
 * 加载带 `<video>` 的页面时，进程被 `SIGSEGV` 打死：
 *
 * ```
 * Fatal signal 11 ... in tid 24278 (Renderer)
 *   #00 libGLESv2_enc.so (gfxstream_glcpp_preprocess+47)
 *   #01 libGLESv2_enc.so (GL2Encoder::s_glShaderSource+2509)
 * ```
 *
 * 崩在**模拟器的 GL 编码器**（把 guest 的 `glShaderSource` 转给宿主时预处理源码越界），
 * 不是 Gecko 的算法。把 WebRender 换成软件光栅（SWGL）、并关掉"软件合成仍用 GL"
 * （`gfx.webrender.software.opengl`）之后，**主进程**不再做 GL 绘制，也就不会再被它打死。
 *
 * 注意：这不等于"崩溃消失"。2026-12-07 实测：每加载一次带 `<video>` 的页面，
 * `com.spacetraveler:gpu` 辅助进程仍会在同一个编码器函数里崩一次（视频帧上传走 GL），
 * 由 Gecko 自行重拉；主进程存活、页面加载成功（3/3）。真正致命的只是主进程那一版。
 * 另测：把 `media.gpu-process-decoder` / `media.hardware-video-decoding.enabled`
 * 关掉**并不能**减少这次崩溃，反而会削弱网页视频解码，故不设。
 *
 * ## 只在模拟器上开
 *
 * SWGL 是 CPU 光栅，1440×762 的页面合成在真机的 Adreno 上没必要付这个代价。
 * 真机 GPU 驱动不存在这条编码器缺陷，保持 GPU 路径。
 *
 * ## 为什么自己写 `profiles.ini`
 *
 * 首次安装时 profile 目录还不存在（Gecko 会用一个随机名创建）。为了让**第一次**
 * 打开浏览器就吃到软件渲染，本类先把 `profiles.ini` 指到一个固定目录
 * （`mozilla/spacetraveler.default`）并写好 `user.js`；之后每次启动都从
 * `profiles.ini` 里读回同一个目录，幂等。
 */
internal object GeckoProfilePrefs {

    /** 固定的 profile 目录名（相对 `files/mozilla/`）。用固定名是为了"第一次就生效"。 */
    private const val PROFILE_DIR_NAME = "spacetraveler.default"

    /** Gecko 用来记住"用哪个 profile"的文件。 */
    private const val PROFILES_INI = "profiles.ini"

    /** Gecko 每次启动都会读的偏好文件（优先级高于 `prefs.js`）。 */
    private const val USER_JS = "user.js"

    /**
     * 要写进去的偏好。**值一律是 bool**（`user_pref(name, true)` 的 JSON 形态）。
     *
     * - `gfx.webrender.software`：软件 WebRender。Gecko 136 没有别的合成器可选，
     *   这个偏好把光栅化换到 CPU，绕开模拟器的 GL 编码器缺陷。
     * - `webgl.disabled`：页面里的 WebGL 也走 guest GL，同一条缺陷路径；本产品不需要
     *   网页 3D 内容（3D 视频由我们自己的播放器接管），关掉它就是关掉一条崩溃来源。
     */
    private val PREFS: List<Pair<String, Boolean>> =
        listOf(
            "gfx.webrender.software" to true,
            // **关键**：软件 WebRender 默认仍用 GL 做合成（`software.opengl` 默认开），
            // 于是主进程照样调 `glShaderSource`、照样崩在模拟器的编码器里
            // （2026-12-07 实测：只设上面那条时主进程仍被 gfxstream_glcpp_preprocess 打死）。
            // 关掉它，主进程才是纯 CPU 路径（`:gpu` 辅助进程的视频帧上传仍会崩，不致命）。
            "gfx.webrender.software.opengl" to false,
            // 页面里的 WebGL 也走 GL：模拟器上同样会触发那条编码器缺陷，且本产品不需要
            // 网页 3D 内容（3D 视频由我们自己的播放器接管），关掉它就是关掉一条崩溃来源。
            "webgl.disabled" to true,
        )

    /**
     * 在 `GeckoRuntime.create` **之前**调用。
     *
     * 只做文件写入，不碰 Gecko：失败时打一行日志并继续（最坏情况是退回 GPU 路径，
     * 也就是加这个类之前的行为），不阻断浏览器启动。
     */
    fun prepare(context: Context) {
        runCatching {
                val mozillaDir = File(context.filesDir, "mozilla")
                val profileDir = ensureProfileDir(mozillaDir)
                writeUserJs(profileDir)
                Log.i(TAG, "BROWSER: Gecko 启动期偏好已就绪 profile=${profileDir.name}")
            }
            .onFailure { Log.w(TAG, "BROWSER: 写 Gecko 启动期偏好失败 -> ${it.message}") }
    }

    /**
     * 找到（必要时创建）profile 目录。
     *
     * 先读 `profiles.ini` 里 `Default=1` 那条的 `Path=`；没有就建一个固定名的目录
     * 并把 `profiles.ini` 写成 Gecko 认的格式（`IsRelative=1` + `StartWithLastProfile=1`）。
     *
     * @return profile 目录（保证存在）
     */
    private fun ensureProfileDir(mozillaDir: File): File {
        val existing = readDefaultProfilePath(mozillaDir)
        if (existing != null) {
            return File(mozillaDir, existing).apply { mkdirs() }
        }
        val created = File(mozillaDir, PROFILE_DIR_NAME).apply { mkdirs() }
        File(mozillaDir, PROFILES_INI).writeText(
            """
            [Profile0]
            Name=default
            IsRelative=1
            Path=$PROFILE_DIR_NAME
            Default=1

            [General]
            StartWithLastProfile=1
            Version=2

            """.trimIndent(),
        )
        return created
    }

    /**
     * 从 `profiles.ini` 里取**默认** profile 的相对路径。
     *
     * 逐段解析，只认 `Default=1` 那一段的 `Path=`；没有就返回 `null`
     * （交给 [ensureProfileDir] 建一个新的）。刻意写得朴素 —— 这个文件是
     * Gecko 自己生成的两段式 ini，没有转义与嵌套。
     */
    private fun readDefaultProfilePath(mozillaDir: File): String? {
        val ini = File(mozillaDir, PROFILES_INI)
        if (!ini.isFile) return null
        var sectionIsDefault = false
        var sectionPath: String? = null
        var result: String? = null
        ini.readLines().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("[") -> {
                    // 进入新的一段：先把上一段的结果结算掉。
                    if (sectionIsDefault && sectionPath != null) result = sectionPath
                    sectionIsDefault = false
                    sectionPath = null
                }
                line.equals("Default=1", ignoreCase = true) -> sectionIsDefault = true
                line.startsWith("Path=", ignoreCase = true) -> sectionPath = line.substringAfter('=').trim()
            }
        }
        if (sectionIsDefault && sectionPath != null) result = sectionPath
        return result?.takeIf { it.isNotEmpty() }
    }

    /**
     * 写 `user.js`：本类管的偏好**覆盖**写，其它行原样保留。
     *
     * 为什么不整份重写：那个文件里可能有将来调试时手工加的行，抹掉会让人莫名其妙。
     * 为什么本类偏好必须覆盖：它们是崩溃规避，必须以代码里的值为准。
     */
    private fun writeUserJs(profileDir: File) {
        val userJs = File(profileDir, USER_JS)
        val ourKeys = PREFS.map { it.first }.toSet()
        val kept =
            if (userJs.isFile) {
                userJs.readLines().filterNot { line ->
                    ourKeys.any { key -> line.contains("user_pref(\"$key\"") }
                }
            } else {
                emptyList()
            }
        val ours = PREFS.map { (name, value) -> "user_pref(\"$name\", $value);" }
        userJs.writeText((ours + kept.filter { it.isNotBlank() }).joinToString("\n", postfix = "\n"))
    }

    private const val TAG = "SpaceTraveler"
}
