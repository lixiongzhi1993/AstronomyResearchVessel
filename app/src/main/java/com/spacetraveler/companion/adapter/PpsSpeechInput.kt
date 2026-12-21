package com.spacetraveler.companion.adapter

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.pico.pps.sdk.speech.ISpeechClient
import com.pico.pps.sdk.speech.PicoSpeechClient
import com.pico.pps.sdk.speech.listener.SpeechListener
import com.pico.pps.sdk.speech.model.SpeechAsrError
import com.pico.pps.sdk.speech.model.SpeechAsrResult
import com.spacetraveler.companion.CompanionSpeechEvent
import com.spacetraveler.companion.CompanionSpeechInput
import com.spacetraveler.companion.CompanionSpeechPolicy

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SPEECH = "SpaceTraveler"

/**
 * 用 **PICO 平台服务（PPS）语音识别**把麦克风语音变成文本
 * （`com.pico.pps:platform-service-speech`，官方《语音转文字》）。
 *
 * ## 为什么从系统 `SpeechRecognizer` 换到这里（2026-12-14 真机实测）
 *
 * PICO OS 6.3.1 的默认识别服务是 Qualcomm 的
 * `com.qualcomm.qti.voiceai.speech/.SpeechRecognitionService`。它**不是**通用 AOSP 实现：
 * 它对上层只暴露标准 `RecognitionService`，内部却把活儿交给 `ASRModuleForDSP`，
 * 要求调用方自带 DSP 模型文件（`android.speech.extra.EXTRA_ASR_MODEL_FILE` 等私有 extra）。
 * 我们不传，于是每次开麦都在 HAL 上失败：
 *
 * ```text
 * W System.err: android.os.ServiceSpecificException: INVALID (code -1)
 * W System.err:   at vendor.qti.hardware.qasr.IQasr$Stub$Proxy.initSession(IQasr.java:236)
 * E ASRModuleForDSP: Hal service init session fail!
 * W SpaceTraveler: BIRD-STT: 识别错误 4（server）识别服务出错
 * ```
 *
 * 连续 9 次之后 [SystemSpeechInput] 按设计停麦 —— 玩家说「啾啾过来」时链路已经死了，
 * 所以"语音指令无效"。
 *
 * PPS 这条通道是 PICO 官方给第三方应用的口子：ASR 引擎**跑在系统 Matrix 应用里**
 * （`com.bytedance.pico.matrix.speech.AsrEngineSingleton`，本机核实：`/system/app/Matrix/Matrix.apk`
 * 7.6.8 里含该类），我们只是通过 Matrix PSF 拿一份配置、把麦克风音频与结果接上。
 *
 * ## 链路（本类负责的就是这四步）
 *
 * 1. `PicoSpeechClient.getSportClient(context)` 拿 `ISpeechClient`；
 * 2. `setAsrResultCallback(...)` **必须早于** [ISpeechClient.initAsrEngine] —— 初始化结果是异步回的；
 * 3. `initAsrEngine(application)` → PSF 向 `com.bytedance.matrix.action.config` 要 `asr` 配置
 *    （含 token / host / path）→ 反射进 Matrix 的 `AsrEngineSingleton.initEngine(...)`；
 *    回调 `onSpeechInitResult(result, errMsg)`，`result == 0` 才算就绪；
 * 4. `startAsr(autoStop, maxDurationSeconds, realtime)` 开一次"会话"，结果从
 *    `onSpeechMessage` 回来（`getFinal() == false` 是中间结果）。
 *
 * ## 平台硬约束（官方文档，实测见下）
 *
 * | 约束 | 本类的处理 |
 * | --- | --- |
 * | 单句最长 **60 s** | 主动在 [WATCHDOG_RESTART_SECONDS] 秒重启，不撞上限 |
 * | 需要 `android.permission.RECORD_AUDIO` | [MicrophoneAccess] 统一申请与轮询 |
 * | 需要 `pvr.app.id`（开发者平台按应用分配） | 清单里写；读不到时只记日志继续试（Matrix 可能按包名下发） |
 * | 只支持真机（模拟器没有 Matrix 语音服务） | 初始化失败就上报 [CompanionSpeechEvent.Failure]，由上层切通道 |
 *
 * ## 线程
 *
 * `ISpeechClient` 的调用与回调都在主线程（PSF 用 `Looper.getMainLooper()` 的 Handler 回消息）。
 * 本类对外方法可以在任意线程调（内部 post 到主线程），[onEvent] 一律在主线程发出。
 *
 * ## 失败形态
 *
 * | 情况 | 上报 code | 重开 |
 * | --- | --- | --- |
 * | 缺 `RECORD_AUDIO` | `permission` | ❌（等授权后自动开） |
 * | 没有 Application 上下文 | `no_application` | ❌ |
 * | 初始化返回非 0 / 抛异常 | `init_<n>` / `init_exception` | ❌（说明 Matrix 或 APP ID 有问题） |
 * | 初始化超时（[INIT_TIMEOUT_MS] 没回调） | `init_timeout` / `init_timeout_no_app_id` | ❌ |
 * | `startAsr` 返回非 0 | `start_<n>` | ✅ |
 * | 引擎上报错误 | `pps_<n>` | ✅（连续 [MAX_CONSECUTIVE_FAILURES] 次后停） |
 * | 引擎回「这一段没有语音」（[CompanionSpeechPolicy.ASR_ERROR_NO_SPEECH]） | 不上报（只记静音读数） | ✅（静音不是失败，见 BUG-0391） |
 *
 * @param context 应用上下文（只用来拿 Application / 读清单；不持有 Activity）
 * @param onEvent 事件出口（主线程）
 */
class PpsSpeechInput(
    private val context: Context,
    private val onEvent: (CompanionSpeechEvent) -> Unit,
) : CompanionSpeechInput {

    /** 主线程 Handler：初始化、开麦、重启、看门狗都排在这里。 */
    private val handler = Handler(Looper.getMainLooper())

    /**
     * PPS 客户端。
     *
     * **进程内只应有一个**：`ISpeechClient` 的监听器是 SDK 里的静态字段，
     * 第二个实例建出来会把第一个的监听器覆盖掉（`setAsrResultCallback` 写的就是它）。
     * 所以本类只在 [start] 时建一次，[stop] 时连引擎一起卸掉。
     */
    private var client: ISpeechClient? = null

    /** 是否处于"应该在听"（[start] 之后、[stop] 之前）。回调只在它为真时驱动行为。 */
    private var running = false

    /** `initAsrEngine` 是否已经成功（`onSpeechInitResult(0, …)`）。 */
    private var engineReady = false

    /** 当前是否有一个"会话"开着（[ISpeechClient.startAsr] 成功且还没收尾）。 */
    private var sessionOpen = false

    /** 是否已经申请过麦克风权限（避免每次 `start` 都弹一次）。 */
    private var permissionAsked = false

    /** 最终结果条数（状态读数）。 */
    private var finalCount = 0

    /** 中间结果条数（状态读数；判断"引擎到底在不在出结果"）。 */
    private var partialCount = 0

    /** 失败次数（状态读数）。 */
    private var failureCount = 0

    /** 连续无结果的失败次数；超过 [MAX_CONSECUTIVE_FAILURES] 停麦。 */
    private var consecutiveFailures = 0

    /** 静音窗口条数（状态读数：PPS 回「这一段没有语音」的次数，**不计入失败**）。 */
    private var silenceCount = 0

    /** 上一条最终文本与它的时刻（单调钟，秒），用于去重。 */
    private var lastFinalText: String? = null
    private var lastFinalAtSeconds: Float = 0f

    /** 上一条中间文本（同一句会重复上报，只在变化时打日志）。 */
    private var lastPartialText: String = ""

    /** 一行状态（`bird mic status` 用）。 */
    private var status: String = "未启动"

    /** 看门狗：到 [WATCHDOG_RESTART_SECONDS] 主动收会话再开，避免撞 60 s 上限。 */
    private val watchdogRunnable = Runnable { restartOnMain("看门狗 ${WATCHDOG_RESTART_SECONDS}s") }

    /** 初始化超时检查：`initAsrEngine` 迟迟不回调时别让上层以为"在听"。 */
    private val initTimeoutRunnable =
        Runnable {
            if (running && !engineReady) {
                failureCount++
                status = "初始化超时"
                // 空 APP ID 是最常见、也最容易确认的前提缺失（SDK 只读清单、没有回退），
                // 所以把它单独点出来，否则超时这一行与"配置错"分不开。
                val appIdMissing = pvrAppId().isNullOrBlank()
                val hint =
                    if (appIdMissing) {
                        "清单里 pvr.app.id 为空（PICO 开发者平台未配 APP ID），"
                    } else {
                        ""
                    }
                Log.w(
                    TAG_SPEECH,
                    "BIRD-STT: PPS 初始化超时（${INIT_TIMEOUT_MS} ms 没回调）；${hint}" +
                        "PPS-SDK 侧的失败原因见同一串日志里的「PPS-SDK」行",
                )
                onEvent(
                    CompanionSpeechEvent.Failure(
                        code = if (appIdMissing) "init_timeout_no_app_id" else "init_timeout",
                        message =
                            "${hint}PPS initAsrEngine 在 ${INIT_TIMEOUT_MS} ms 内没有回调" +
                                "（Matrix 服务 / APP ID / 网络）；注意 SDK 的配置失败不会回调上层",
                    ),
                )
            }
        }

    override fun start() {
        runOnMain { startOnMain() }
    }

    override fun stop() {
        runOnMain { stopOnMain() }
    }

    override fun statusLine(): String =
        "STT：引擎=PPS 状态=$status 在听=${if (running && engineReady) "是" else "否"} " +
            "最终=$finalCount 中间=$partialCount 静音=$silenceCount 失败=$failureCount " +
            "appId=${pvrAppId() ?: "（缺失）"}"

    // ---- 主线程实现 ---------------------------------------------------------

    /** [start] 的主线程体：权限 → 建客户端 → 注册监听 → 初始化引擎。 */
    private fun startOnMain() {
        if (running) return
        if (!MicrophoneAccess.granted(context)) {
            status = "缺录音权限"
            failureCount++
            onEvent(
                CompanionSpeechEvent.Failure(
                    code = "permission",
                    message = "没有 android.permission.RECORD_AUDIO（申请中，授权后自动开麦）",
                ),
            )
            if (!permissionAsked) {
                permissionAsked = true
                MicrophoneAccess.request(context)
            }
            // 授权弹窗的结果不回本类：轮询权限位，拿到就自己重进 startOnMain
            MicrophoneAccess.await(context, handler) { startOnMain() }
            return
        }
        // 引擎初始化与 STARTS 都在主线程：PSF 的回调也回主线程，状态机不必加锁
        running = true
        status = "初始化中"
        val application = context.applicationContext as? Application
        if (application == null) {
            failureCount++
            running = false
            status = "没有 Application"
            onEvent(
                CompanionSpeechEvent.Failure(
                    code = "no_application",
                    message = "PPS initAsrEngine 需要 Application 上下文",
                ),
            )
            return
        }
        val current = client ?: createClient()
        if (current == null) {
            running = false
            status = "建客户端失败"
            onEvent(
                CompanionSpeechEvent.Failure(
                    code = "create_failed",
                    message = "PicoSpeechClient.getSportClient 失败（看日志）",
                ),
            )
            return
        }
        client = current
        // 监听器必须先注册：initAsrEngine 的结果是异步回调回来的
        current.setAsrResultCallback(listener)
        // 引擎已经就绪就直接开麦，**不要**再 initAsrEngine：PPS 对同一个已初始化的引擎再调
        // 一次会回 `-1`（真机 2026-12-14 实测）。"连续失败停麦"之后引擎仍留在进程里，
        // 于是第二次 `bird mic on` 会一直失败到重启应用为止（见 BUG-0391）。
        if (engineReady) {
            Log.i(TAG_SPEECH, "BIRD-STT: 引擎已就绪（跳过重复 initAsrEngine），直接开麦")
            startListeningOnMain()
            return
        }
        val appId = pvrAppId()
        Log.i(
            TAG_SPEECH,
            "BIRD-STT: PPS 初始化 appId=${appId ?: "（缺失 pvr.app.id）"} " +
                "（矩阵配置 → asr → initEngine）",
        )
        if (appId.isNullOrBlank()) {
            Log.w(
                TAG_SPEECH,
                "BIRD-STT: 清单里没有 pvr.app.id ⇒ get_platform_configuration 会带空 APP ID，" +
                    "配置失败时 SDK 不回调上层（只有 PPS-SDK 行能看到原因）",
            )
        }
        runCatching { current.initAsrEngine(application) }
            .onFailure { throwable ->
                failureCount++
                running = false
                status = "初始化异常"
                Log.w(TAG_SPEECH, "BIRD-STT: PPS initAsrEngine 抛异常：$throwable")
                onEvent(
                    CompanionSpeechEvent.Failure(
                        code = "init_exception",
                        message = "initAsrEngine 抛异常：$throwable",
                    ),
                )
            }
        handler.postDelayed(initTimeoutRunnable, INIT_TIMEOUT_MS)
    }

    /** 建 PPS 客户端；失败只记日志并返回 `null`（不抛给调用方）。 */
    private fun createClient(): ISpeechClient? =
        try {
            PicoSpeechClient.getSportClient(context)
        } catch (throwable: Throwable) {
            Log.w(TAG_SPEECH, "BIRD-STT: PicoSpeechClient.getSportClient 失败：$throwable")
            null
        }

    /** 初始化成功后开一次会话（引擎已就绪才动手）。 */
    private fun startListeningOnMain() {
        if (!running || !engineReady) return
        val current = client ?: return
        handler.removeCallbacks(watchdogRunnable)
        val code =
            try {
                current.startAsr(AUTO_STOP, MAX_SENTENCE_SECONDS, REALTIME_PARTIAL)
            } catch (throwable: Throwable) {
                Log.w(TAG_SPEECH, "BIRD-STT: PPS startAsr 抛异常：$throwable")
                -1
            }
        if (code == SUCCESS) {
            sessionOpen = true
            status = "在听"
            Log.i(TAG_SPEECH, "BIRD-STT: PPS 开麦（startAsr=$code）")
            handler.postDelayed(watchdogRunnable, WATCHDOG_RESTART_SECONDS * 1000L)
        } else {
            sessionOpen = false
            failureCount++
            consecutiveFailures++
            status = "开麦失败($code)"
            Log.w(TAG_SPEECH, "BIRD-STT: PPS startAsr 返回 $code")
            onEvent(
                CompanionSpeechEvent.Failure(
                    code = "start_$code",
                    message = "startAsr 返回 $code（引擎没就绪 / 上一轮还没收尾）",
                ),
            )
            // 和识别错误同一条刹车：否则 0.3 s 一次的重开会永远刷下去（日志刷屏 + 白耗电）
            if (consecutiveFailures > MAX_CONSECUTIVE_FAILURES) {
                running = false
                status = "连续失败已停(start_$code)"
                Log.w(
                    TAG_SPEECH,
                    "BIRD-STT: PPS 连续 $consecutiveFailures 次开麦失败（最后一次 $code），停止重开；用 bird mic on 再试",
                )
                return
            }
            scheduleRestart()
        }
    }

    /** [stop] 的主线程体：收会话 → 卸引擎 → 清掉所有待执行任务。 */
    private fun stopOnMain() {
        running = false
        handler.removeCallbacksAndMessages(null)
        closeSession("停麦")
        client?.let { current ->
            runCatching { current.unInitAsrEngine() }
                .onFailure { Log.w(TAG_SPEECH, "BIRD-STT: unInitAsrEngine 抛异常：$it") }
        }
        client = null
        engineReady = false
        if (status != "缺录音权限") status = "已关"
        Log.i(TAG_SPEECH, "BIRD-STT: PPS 已停麦（${statusLine()}）")
    }

    /**
     * 收掉当前会话（幂等）。
     *
     * 为什么每次重启都先 `stopAsr`：引擎在"结果已出但内部还没收尾"时再 `startAsr`
     * 会返回非 0；先停再开是官方示例的同一条顺序。
     *
     * @param reason 日志原因（人读：看门狗 / 结果收尾 / 错误重开 / 停麦）
     */
    private fun closeSession(reason: String) {
        handler.removeCallbacks(watchdogRunnable)
        if (!sessionOpen) return
        runCatching { client?.stopAsr() }
        sessionOpen = false
        Log.i(TAG_SPEECH, "BIRD-STT: PPS 收会话（$reason）")
    }

    /** 排队一次重开（[stop] 之后不会执行）。 */
    private fun scheduleRestart() {
        if (!running) return
        val gapMs = (CompanionSpeechPolicy.RESTART_GAP_SECONDS * 1000f).toLong()
        handler.postDelayed({ startListeningOnMain() }, gapMs)
    }

    /** 收会话 + 排队重开（看门狗与错误路径共用）。 */
    private fun restartOnMain(reason: String) {
        if (!running) return
        closeSession(reason)
        scheduleRestart()
    }

    /** PPS 回调（SDK 内部用主线程 Handler 回，所以这里直接改状态）。 */
    private val listener =
        object : SpeechListener {
            override fun onSpeechInitResult(result: Int, errMsg: String?) {
                handler.removeCallbacks(initTimeoutRunnable)
                if (result == SUCCESS) {
                    engineReady = true
                    status = "在听"
                    Log.i(TAG_SPEECH, "BIRD-STT: PPS 引擎就绪（init=$result）")
                    onEvent(CompanionSpeechEvent.Ready("PICO PPS（Matrix asr）"))
                    startListeningOnMain()
                } else {
                    engineReady = false
                    failureCount++
                    status = "初始化失败($result)"
                    Log.w(TAG_SPEECH, "BIRD-STT: PPS 初始化失败 result=$result errMsg=$errMsg")
                    onEvent(
                        CompanionSpeechEvent.Failure(
                            code = "init_$result",
                            message = "PPS 引擎初始化失败（$result）：${errMsg ?: "无说明"}",
                        ),
                    )
                }
            }

            override fun onSpeechMessage(result: SpeechAsrResult?) {
                if (result == null) return
                handleMessage(result)
            }

            override fun onSpeechError(error: SpeechAsrError?) {
                val code = error?.code ?: -1
                val message = error?.message ?: "（没有说明）"
                // 静音窗口不是失败：10 s 会话里没人说话，PPS 一定回 1013；玩家随后开口仍能识别。
                // 记成失败会让"安静一分半"直接停麦（真机 2026-12-14 实测连坐 9 次 1013 → 停麦，BUG-0391）。
                if (CompanionSpeechPolicy.isSilenceError(code)) {
                    silenceCount++
                    status = "静音（没听到语音）"
                    Log.i(TAG_SPEECH, "BIRD-STT: PPS 静音窗口结束（$code — $message），接着听")
                    restartOnMain("静音收尾 pps_$code")
                    return
                }
                failureCount++
                consecutiveFailures++
                status = "错误 pps_$code"
                Log.w(TAG_SPEECH, "BIRD-STT: PPS 识别错误 $code — $message")
                onEvent(CompanionSpeechEvent.Failure("pps_$code", message))
                if (consecutiveFailures > MAX_CONSECUTIVE_FAILURES) {
                    running = false
                    status = "连续失败已停(pps_$code)"
                    Log.w(
                        TAG_SPEECH,
                        "BIRD-STT: PPS 连续 $consecutiveFailures 次失败（最后一次 $code），停止重开；用 bird mic on 再试",
                    )
                    return
                }
                restartOnMain("错误收尾 pps_$code")
            }
        }

    /**
     * 处理一条识别结果。
     *
     * `getFinal() == false` 是**中间结果**：只打日志，不驱动行为
     * （半句话解析不出命令，还会在日志里制造"说了没反应"的假象，见 [CompanionSpeechEvent] 的注释）。
     */
    private fun handleMessage(result: SpeechAsrResult) {
        val text = result.getText()?.trim().orEmpty()
        val isFinal = result.getFinal() == true
        if (!CompanionSpeechPolicy.isUsefulTranscript(text)) {
            // 空文本：这一轮确实没人说话（PPS 会给空串）。最终结果时重开，中间结果忽略
            if (isFinal) {
                status = "空结果"
                restartOnMain("空结果")
            }
            return
        }
        if (!isFinal) {
            consecutiveFailures = 0
            if (text == lastPartialText) return
            lastPartialText = text
            partialCount++
            onEvent(CompanionSpeechEvent.Partial(text))
            return
        }
        // 有最终结果就说明链路是通的，把"连续失败"清零
        consecutiveFailures = 0
        val nowSeconds = SystemClock.elapsedRealtime() / 1000f
        val duplicate =
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = lastFinalText,
                previousAgeSeconds = nowSeconds - lastFinalAtSeconds,
                currentText = text,
            )
        if (duplicate) {
            Log.i(TAG_SPEECH, "BIRD-STT: 丢弃重复的最终文本「$text」")
            restartOnMain("重复结果")
            return
        }
        lastFinalText = text
        lastFinalAtSeconds = nowSeconds
        finalCount++
        status = "在听"
        onEvent(CompanionSpeechEvent.Final(text))
        restartOnMain("结果收尾")
    }

    /** 保证在主线程执行。 */
    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    /**
     * 读清单里的 `pvr.app.id`（PICO 开发者平台给本应用分配的 ID）。
     *
     * PPS 把这份 ID 塞进 `get_platform_configuration` 请求换 asr 配置
     * （反编译核实：`SpeechClientImpl.GetConfigurationResponseRx` → `PPSSdkCore.getCurrentAppId`
     * → `Builder.appId(...)`）。**取不到时没有回退**：`AppUtils.getAppIdFromManifest`
     * 只读清单 meta-data，返回空串就原样发出去，不会用包名兜底。
     *
     * 所以空值是一条**硬前提缺失**，不是"也许能用"：真实值要去 PICO 开发者平台
     * 「我的应用 → 概览 → 平台服务 / API 测试」抄 APP ID，写进 `local.properties` 的
     * `pvr.app.id`（`app/build.gradle.kts` 会把它填进清单）。
     * 本方法只用于日志与状态读数，不据此拒绝启动 —— 拒绝启动的话，
     * "到底是不是因为没 ID" 就永远没有实测答案。
     */
    private fun pvrAppId(): String? =
        try {
            val info =
                context.packageManager.getApplicationInfo(
                    context.packageName,
                    PackageManager.GET_META_DATA,
                )
            info.metaData?.getString(PVR_APP_ID_KEY)
        } catch (throwable: Throwable) {
            Log.w(TAG_SPEECH, "BIRD-STT: 读 $PVR_APP_ID_KEY 失败：$throwable")
            null
        }

    companion object {

        /** PPS 的"成功"返回值（初始化与 `startAsr` 共用；非 0 一律按失败处理）。 */
        const val SUCCESS: Int = 0

        /**
         * 是否让引擎在静音后自动收会话（`startAsr` 第 1 个参数）。
         *
         * 取 `true`：一条命令说完就该收尾，否则它会把后续房间里的闲聊也送进云端。
         */
        const val AUTO_STOP: Boolean = true

        /**
         * 单次会话的 VAD 上限（秒）。
         *
         * 60 是**平台硬上限**（官方文档）；本类不等它到点 ——
         * [WATCHDOG_RESTART_SECONDS] 会提前主动收会话。
         */
        const val MAX_SENTENCE_SECONDS: Int = 60

        /**
         * 主动重启时刻（秒）。
         *
         * 取 55：比 60 s 上限早 5 s。5 s 留给"最后一段语音出最终结果 + 引擎收尾"，
         * 避免在被截断的那一刻收会话而丢掉半句话。
         */
        const val WATCHDOG_RESTART_SECONDS: Long = 55L

        /**
         * 是否要中间结果（`startAsr` 第 3 个参数）。
         *
         * 取 `true`：中间结果只用于日志（观察"引擎到底听没听到"），
         * 真机调不出来时它是唯一能证明麦克风有声音的证据。
         */
        const val REALTIME_PARTIAL: Boolean = true

        /**
         * 初始化回调的上限（毫秒）。
         *
         * 取 20 s：`initAsrEngine` 要走一次 Matrix 配置请求（可能联网）+ 反射初始化引擎，
         * 真机首包实测量级是秒级；20 s 没回来就不该再让玩家空等。
         */
        const val INIT_TIMEOUT_MS: Long = 20_000L

        /**
         * 连续失败多少次就停麦（与系统通道同一口径）。
         *
         * 取 8：按 0.3 s 一次重开算约 2.4 s 连续失败；正常"没听清"不会连续 8 次。
         */
        const val MAX_CONSECUTIVE_FAILURES: Int = 8

        /** 清单里 PICO 应用 ID 的键名（官方文档《语音转文字》）。 */
        const val PVR_APP_ID_KEY: String = "pvr.app.id"
    }
}
